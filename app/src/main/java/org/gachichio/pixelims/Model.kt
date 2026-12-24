package org.gachichio.pixelims

import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import org.gachichio.pixelims.core.ApplyEvent
import org.gachichio.pixelims.core.SafetyNet
import org.gachichio.pixelims.privileged.ShizukuGate

/** One SIM's place in the build sheet's M4 state machine. */
enum class SimStatus { STOCK, APPLYING, ACTIVE, CHECKED, ROLLED_BACK, UNDOING, OWED, WAITING }

data class Sim(val info: SimInfo, val status: SimStatus)

enum class StepState { WAITING, RUNNING, PASSED, FAILED, SKIPPED }

/** The live check run the Applying screen draws. */
data class RunState(
    val subId: Int,
    val startedAt: Long,
    val write: StepState = StepState.RUNNING,
    val register: StepState = StepState.WAITING,
    val ussd: StepState = StepState.WAITING,
    val finished: SafetyNet.Verdict? = null,
    val note: String? = null,
    /** A re-apply nobody started on screen: it never asks for the call check. */
    val auto: Boolean = false
)

/** Why Apply cannot run right now (mock-up v4 "Blocked" card, F5-8). Null when nothing blocks. */
enum class Blocked { SHIZUKU_MISSING, SHIZUKU_STOPPED, SHIZUKU_PERMISSION, CERT_MISMATCH, PHONE_PERMISSION, CALL_PERMISSION, ROUTE_CLOSED, IN_CALL, CLEAR_OWED }

/**
 * Process-wide state, observed by Compose and updated by the UI, the Verify service and the jobs.
 * Writes are posted to the main thread, so Compose always reads a consistent snapshot.
 */
object Model {
    private val main = Handler(Looper.getMainLooper())

    /** Binder and disk reads for the UI happen here, never on the main thread (frame pacing). */
    private val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "pims-reader") }

    var sims by mutableStateOf(emptyList<Sim>())
        private set
    var shizuku by mutableStateOf(ShizukuGate.Status.NOT_INSTALLED)
        private set
    var run by mutableStateOf<RunState?>(null)
        private set
    var events by mutableStateOf(emptyList<ApplyEvent>())
        private set
    var routeClosed by mutableStateOf(false)
        private set
    var inCall by mutableStateOf(false)
        private set

    /** The last rollback Brian has not seen yet: the Undone screen. */
    var undone by mutableStateOf<ApplyEvent?>(null)
        private set

    /** Health items outside the SIMs: wireless debugging left on, plus each foreign carrier app. */
    var debugOn by mutableStateOf(false)
        private set
    var foreignApps by mutableStateOf(emptyList<String>())
        private set

    /** Runtime permissions granted, so Setup redraws when Brian returns from app settings. */
    var granted by mutableStateOf(emptySet<String>())
        private set

    /** Alerts can reach Brian (notifications on, the alert channel not silenced); full-screen alerts allowed. */
    var alertsOn by mutableStateOf(true)
        private set
    var fullScreenOk by mutableStateOf(true)
        private set

    /** False until the first read lands; the activity holds its first frame until then. */
    var loaded by mutableStateOf(false)
        private set

    /** SIMs whose clear is running now: Undoing, not Owed, until the clear has had its chance. */
    private val clearing = ConcurrentHashMap.newKeySet<Int>()

    fun markClearing(subId: Int, on: Boolean) {
        if (on) clearing.add(subId) else clearing.remove(subId)
    }

    fun onMain(block: () -> Unit) = if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block).let { }

    /** Each read takes a number; a read that lands after a newer one is dropped (two threads refresh). */
    private val reads = AtomicLong()
    private var shown = 0L

    /** Re-reads SIMs, Shizuku and stored state. Cheap: no shell call. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        val read = reads.incrementAndGet()
        val owed = Store.owed()
        val running = run?.takeIf { it.finished == null }?.subId
        val undone = Store.pendingUndone()
        val list =
            Phone.sims(app).map { info ->
                val stored = Store.stored(info.subId)?.takeIf { info.matches(it) }
                val status =
                    when {
                        info.subId in clearing -> SimStatus.UNDOING
                        info.subId in owed -> SimStatus.OWED
                        info.subId == running -> SimStatus.APPLYING
                        undone?.subId == info.subId -> SimStatus.ROLLED_BACK
                        stored != null && Phone.overridesLive(app, stored) -> if (Store.isChecked(info.subId)) SimStatus.CHECKED else SimStatus.ACTIVE
                        stored != null -> SimStatus.WAITING
                        else -> SimStatus.STOCK
                    }
                Sim(info, status)
            }
        val gate = ShizukuGate.status(app)
        val call = Phone.inCall(app)
        val ev = Store.events()
        val debug = Phone.wirelessDebuggingOn(app)
        val foreign = Phone.foreignCarrierApps(app)
        val perms = RUNTIME_PERMISSIONS.filter { Phone.granted(app, it) }.toSet()
        val nm = app.getSystemService(NotificationManager::class.java)
        val alerts = nm.areNotificationsEnabled() && nm.getNotificationChannel(Notifier.CH_ALERT)?.importance != NotificationManager.IMPORTANCE_NONE
        val fullScreen = nm.canUseFullScreenIntent()
        onMain {
            if (read < shown) return@onMain
            shown = read
            alertsOn = alerts
            fullScreenOk = fullScreen
            sims = list
            shizuku = gate
            inCall = call
            events = ev
            this.undone = undone
            debugOn = debug
            foreignApps = foreign
            granted = perms
            loaded = true
        }
    }

    /** [refresh] off the main thread; [then] runs on the main thread once the new state is in. */
    fun refreshAsync(context: Context, then: (() -> Unit)? = null) {
        val app = context.applicationContext
        reader.execute {
            try {
                refresh(app)
            } catch (e: Exception) {
                Log.e("pims.Model", "refresh failed", e)
            } finally {
                onMain { loaded = true } // never hold the first frame on a failed read
                then?.let { main.post(it) }
            }
        }
    }

    fun blocked(context: Context): Blocked? {
        val app = context.applicationContext
        return when {
            sims.any { it.status == SimStatus.OWED } -> Blocked.CLEAR_OWED
            !Phone.canReadPhone(app) -> Blocked.PHONE_PERMISSION
            sims.any { it.info.checkCode != null } && !Phone.canCall(app) -> Blocked.CALL_PERMISSION
            shizuku == ShizukuGate.Status.NOT_INSTALLED -> Blocked.SHIZUKU_MISSING
            shizuku == ShizukuGate.Status.NOT_RUNNING -> Blocked.SHIZUKU_STOPPED
            shizuku == ShizukuGate.Status.NO_PERMISSION -> Blocked.SHIZUKU_PERMISSION
            shizuku == ShizukuGate.Status.CERT_MISMATCH -> Blocked.CERT_MISMATCH
            routeClosed -> Blocked.ROUTE_CLOSED
            inCall -> Blocked.IN_CALL
            else -> null
        }
    }

    /**
     * A run is known by its start time. A background re-apply never takes over a run Brian started
     * (queued, or waiting on "All worked"): it runs without a screen instead.
     */
    fun startRun(subId: Int, startedAt: Long = SystemClock.elapsedRealtime(), auto: Boolean = false) = onMain {
        if (auto && run?.auto == false) return@onMain
        run = RunState(subId, startedAt, auto = auto)
    }

    /** [token]: the run's start time; a change for another run is dropped. Null: whatever run shows. */
    fun updateRun(token: Long? = null, change: (RunState) -> RunState) = onMain {
        val current = run ?: return@onMain
        if (token == null || current.startedAt == token) run = change(current)
    }

    fun clearRun(token: Long? = null) = onMain { if (token == null || run?.startedAt == token) run = null }

    fun markRouteClosed(closed: Boolean) = onMain { routeClosed = closed }
}
