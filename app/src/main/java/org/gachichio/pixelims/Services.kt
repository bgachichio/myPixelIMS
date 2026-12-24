package org.gachichio.pixelims

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.telephony.CarrierConfigManager
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.gachichio.pixelims.core.BrokerContract
import org.gachichio.pixelims.core.Decisions
import org.gachichio.pixelims.core.SafetyNet
import org.gachichio.pixelims.privileged.ShizukuGate

class PixelImsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Store.recoverInFlight()
        Store.recoverUnreadable()
        Store.settleRestart(this)
        applyNightMode(this, Store.theme)
        ShizukuGate.init(BuildConfig.VERSION_CODE, BuildConfig.DEBUG)
        Notifier.channels(this)
        // Shizuku arriving late (Wi-Fi joined after boot) re-applies, and pays any owed clear,
        // through an expedited job (I2, M4 "Owed -> Stock").
        ShizukuGate.watch {
            Model.refreshAsync(this) {
                if (Store.owed().isNotEmpty() || (Store.reapply && Store.allStored().isNotEmpty())) ReapplyJob.schedule(this)
            }
        }
    }
}

/**
 * Keeps the process alive with the screen off while a check runs (M6 I1). Started by the UI on
 * Apply, or from BOOT_COMPLETED for the re-apply; one partial wake lock, 120 s at most.
 */
class VerifyService : Service() {
    /** Tasks queued on the engine; the service leaves the foreground only when the last ends. */
    private val pending = AtomicInteger()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val undoing = action == ACTION_UNDO || action == ACTION_REPORT_FAILED || action == ACTION_RETRY_OWED
        startForeground(Notifier.RUN_ID, Notifier.running(this, undoing), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pims:check")
        val args = intent?.extras?.let { e -> e.keySet().associateWith { e.getString(it) } }
        pending.incrementAndGet()
        Engine.submit {
            lock.acquire(SafetyNet.SERVICE_MAX_MS)
            try {
                when (action) {
                    ACTION_APPLY ->
                        BrokerContract.parse(args.orEmpty())?.let { Engine.apply(this, it, Engine.Trigger.USER) } ?: Model.clearRun()

                    ACTION_UNDO -> args?.get(BrokerContract.ARG_SUB)?.toIntOrNull()?.let { Engine.undo(this, it) }

                    ACTION_REPORT_FAILED ->
                        args?.get(BrokerContract.ARG_SUB)?.toIntOrNull()?.let { Engine.rollback(this, it, SafetyNet.Reason.USER_REPORTED) }

                    // An owed clear comes first (once Shizuku is up), so a tapped re-apply never leaves one behind.
                    ACTION_REAPPLY -> {
                        Engine.awaitShizuku(this)
                        Engine.retryOwed(this)
                        if (!Engine.reapplyAll(this, waitForShizuku = false, byTap = args?.get(ARG_TAP) == "1")) Notifier.tapToRestore(this)
                    }

                    // "Try undoing again": clears what is owed, and keeps a set kept for its re-apply. The
                    // screen marked every owed SIM as undoing; whatever retryOwed could not reach is unmarked.
                    ACTION_RETRY_OWED ->
                        try {
                            Engine.retryOwed(this)
                        } finally {
                            Model.sims.forEach { Model.markClearing(it.info.subId, false) }
                            Model.refresh(this)
                        }
                }
            } finally {
                if (lock.isHeld) lock.release()
                if (pending.decrementAndGet() == 0) stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        const val ACTION_APPLY = "org.gachichio.pixelims.APPLY"
        const val ACTION_UNDO = "org.gachichio.pixelims.UNDO"
        const val ACTION_REPORT_FAILED = "org.gachichio.pixelims.REPORT_FAILED"
        const val ACTION_REAPPLY = "org.gachichio.pixelims.REAPPLY"
        const val ACTION_RETRY_OWED = "org.gachichio.pixelims.RETRY_OWED"

        /** On ACTION_REAPPLY: Brian asked for it, by the Home button or the notice. */
        const val ARG_TAP = "pims_tap"

        fun start(context: Context, action: String, args: Map<String, String> = emptyMap()) {
            val i = Intent(context, VerifyService::class.java).setAction(action)
            args.forEach { (k, v) -> i.putExtra(k, v) }
            context.startForegroundService(i)
        }
    }
}

/**
 * Late triggers: an expedited job, which posts its notice before writing (S4-13, F5-2). It posts
 * nothing when every stored set is already live, so a cold start never flashes a notice.
 */
class ReapplyJob : JobService() {
    /** The running run's own stop flag, set by onStopJob, so a later run never inherits it. */
    @Volatile private var current: AtomicBoolean? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (params.jobId == WATCHDOG_ID) return watchdog(params)
        val stopped = AtomicBoolean(false)
        current = stopped
        running = true
        rerun = false
        Engine.submit {
            try {
                // A job stopped while it queued behind another run does nothing.
                if (stopped.get()) return@submit
                Engine.retryOwed(this)
                if (!Engine.needsReapply(this)) return@submit
                Notifier.tapToRestore(this)
                val done = Engine.reapplyAll(this, waitForShizuku = false) { stopped.get() }
                if (done && Store.allStored().all { s -> Phone.sim(this, s.subId) == null || Phone.overridesLive(this, s) }) {
                    Notifier.cancelTapToRestore(this)
                }
            } finally {
                running = false
                jobFinished(params, false)
                // A change that arrived while this ran (another SIM loading) gets its own run. jobFinished
                // lands later, so this job still reads as pending: schedule over it (its work is done).
                if (rerun) {
                    rerun = false
                    getSystemService(JobScheduler::class.java).schedule(job(this))
                }
            }
        }
        return true
    }

    /**
     * The app died mid-check (a crash or a low-memory kill), so nobody checked its write. Starting the
     * process ran recoverInFlight, which made it an owed clear: pay it now, or say it is owed.
     */
    private fun watchdog(params: JobParameters): Boolean {
        Engine.submit {
            try {
                // A fresh process gets Shizuku's binder a moment after it starts.
                Engine.awaitShizuku(this, WATCHDOG_SHIZUKU_MS)
                Engine.retryOwed(this)
                if (Store.owed().isNotEmpty()) Notifier.clearOwed(this)
                Model.refresh(this)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    /** Stopped before a verdict: the running check undoes its write, keeps the set, and the notice stays. */
    override fun onStopJob(params: JobParameters): Boolean {
        if (params.jobId != WATCHDOG_ID) current?.set(true)
        return false
    }

    companion object {
        private const val ID = 1
        private const val WATCHDOG_ID = 4
        private const val WATCHDOG_MS = 150_000L
        private const val WATCHDOG_SHIZUKU_MS = 30_000L

        @Volatile private var running = false

        @Volatile private var rerun = false

        private fun job(context: Context) = JobInfo.Builder(ID, ComponentName(context, ReapplyJob::class.java)).setExpedited(true).build()

        /** Armed while a write is unchecked; it fires only if the check never disarms it. */
        fun armWatchdog(context: Context) {
            val info = JobInfo.Builder(WATCHDOG_ID, ComponentName(context, ReapplyJob::class.java)).setMinimumLatency(WATCHDOG_MS).build()
            context.getSystemService(JobScheduler::class.java).schedule(info)
        }

        fun disarmWatchdog(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(WATCHDOG_ID)

        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java)
            // Scheduling over a pending or running job would stop the check it is running; a running
            // one runs again when it ends instead.
            if (js.getPendingJob(ID) != null) {
                if (running) rerun = true
                return
            }
            if (js.schedule(job(context)) != JobScheduler.RESULT_SUCCESS) {
                Notifier.tapToRestore(context) // refused: the notice alone, nothing written
            }
        }
    }
}

/** Daily USSD check (T35): platform JobScheduler, device idle only; a failure retries in 15 min. */
class DailyCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Engine.submit {
            try {
                if (Engine.dailyCheck(this)) scheduleRetry(this)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val DAILY_ID = 2
        private const val RETRY_ID = 3

        fun schedule(context: Context) {
            val job =
                JobInfo
                    .Builder(DAILY_ID, ComponentName(context, DailyCheckJob::class.java))
                    .setPeriodic(24 * 60 * 60_000L)
                    .setRequiresDeviceIdle(true)
                    .setPersisted(true)
                    .build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }

        private fun scheduleRetry(context: Context) {
            val job =
                JobInfo
                    .Builder(RETRY_ID, ComponentName(context, DailyCheckJob::class.java))
                    .setMinimumLatency(SafetyNet.DAILY_RETRY_MS)
                    .setRequiresDeviceIdle(true)
                    .build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}

/**
 * Exported component 4 of 4. Acts only on its 3 actions and drops any other intent before it
 * counts against anything (T15). Re-applies a stored request only; it carries no arguments.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                // Not proof of a restart: Android also sends this to a force-stopped app when it is next
                // opened. PixelImsApp settles a real one from the boot count (Store.settleRestart).
                if (Store.reapply && Store.allStored().isNotEmpty()) {
                    VerifyService.start(context, VerifyService.ACTION_REAPPLY)
                }
                if (Store.allStored().isNotEmpty()) DailyCheckJob.schedule(context)
            }

            // A SIM coming back or the app updated: restore sets, and pay a clear still owed.
            Intent.ACTION_MY_PACKAGE_REPLACED, CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED -> {
                if (Decisions.configChangeNeedsJob(Store.sinceOwnWriteMs(), Store.reapply, Store.allStored().isNotEmpty(), Store.owed().isNotEmpty())) {
                    ReapplyJob.schedule(context)
                }
            }

            else -> Log.w("pims.Boot", "dropped intent with action ${intent.action}")
        }
    }
}

/** Quick Settings tile: status only, opens the app; it has no action of its own (M7 row 8). */
class StatusTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        Model.refreshAsync(this) {
            // An undo running or owed leaves the change live: never "Stock" until it has landed.
            val pending = Model.sims.firstOrNull { it.status == SimStatus.UNDOING || it.status == SimStatus.OWED || it.status == SimStatus.APPLYING }?.status
            val on = pending != null || Model.sims.any { it.status == SimStatus.ACTIVE || it.status == SimStatus.CHECKED }
            qsTile?.apply {
                state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                subtitle = getString(pending?.let { Text.status(it) } ?: if (on) R.string.tile_on else R.string.s_stock)
                updateTile()
            }
        }
    }

    override fun onClick() {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startActivityAndCollapse(pi)
    }
}

object Notifier {
    const val RUN_ID = 10
    private const val TAP_ID = 11
    private const val ALERT_ID = 12
    private const val STATUS_ID = 13
    private const val OWED_ID = 14
    private const val CH_RUN = "run"
    const val CH_ALERT = "alerts"
    private const val CH_STATUS = "status"
    const val REAPPLY_TAP = "org.gachichio.pixelims.ReapplyTap"

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_RUN, context.getString(R.string.ch_run), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CH_ALERT, context.getString(R.string.ch_alert), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CH_STATUS, context.getString(R.string.ch_status), NotificationManager.IMPORTANCE_DEFAULT)
            )
        )
    }

    private fun open(context: Context, reapply: Boolean = false) = PendingIntent.getActivity(
        context,
        if (reapply) 1 else 0,
        // The re-apply goes through the non-exported alias, which MainActivity checks before it acts.
        Intent().setClassName(context, if (reapply) REAPPLY_TAP else MainActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun base(context: Context, channel: String, title: Int, text: String) = Notification
        .Builder(context, channel)
        .setSmallIcon(R.drawable.ic_stat)
        .setContentTitle(context.getString(title))
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(open(context))
        .setAutoCancel(true)
        // Carrier name and state only, nothing private: readable on the lock screen, where an owed undo matters most.
        .setVisibility(Notification.VISIBILITY_PUBLIC)

    private fun post(context: Context, id: Int, n: Notification) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.areNotificationsEnabled()) nm.notify(id, n)
    }

    /** The foreground notice: a check (with its 90 s promise), or an undo, which makes no such promise. */
    fun running(context: Context, undoing: Boolean = false): Notification = if (undoing) {
        base(context, CH_RUN, R.string.n_undo_title, context.getString(R.string.u_undoing_h)).setOngoing(true).setAutoCancel(false).build()
    } else {
        base(context, CH_RUN, R.string.n_run_title, context.getString(R.string.n_run_text)).setOngoing(true).setAutoCancel(false).build()
    }

    fun reapplied(context: Context, sim: SimInfo) =
        post(context, STATUS_ID, base(context, CH_STATUS, R.string.n_back_title, context.getString(R.string.n_back_text, sim.carrier)).build())

    fun tapToRestore(context: Context) = post(
        context,
        TAP_ID,
        base(context, CH_STATUS, R.string.n_tap_title, context.getString(R.string.n_tap_text))
            .setContentIntent(open(context, reapply = true))
            .build()
    )

    fun cancelTapToRestore(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(TAP_ID)

    fun rolledBack(context: Context, subId: Int, reason: SafetyNet.Reason) {
        val carrier = Phone.sim(context, subId)?.carrier.orEmpty()
        post(
            context,
            ALERT_ID,
            base(context, CH_ALERT, R.string.n_undone_title, context.getString(R.string.n_undone_text, carrier, context.getString(Text.reason(reason)))).build()
        )
    }

    /**
     * A clear could not run: full-screen alert where allowed, else a high-priority one. Its own id,
     * so another SIM's "undone" alert never hides it; it rings once and goes when the clear lands.
     */
    fun clearOwed(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val b =
            base(context, CH_ALERT, R.string.n_owed_title, context.getString(R.string.n_owed_text))
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_ALARM)
        if (nm.canUseFullScreenIntent()) b.setFullScreenIntent(open(context), true)
        post(context, OWED_ID, b.build())
    }

    fun cancelOwed(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(OWED_ID)
}
