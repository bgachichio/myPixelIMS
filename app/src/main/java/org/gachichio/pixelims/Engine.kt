package org.gachichio.pixelims

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.util.Log
import java.util.concurrent.Executors
import org.gachichio.pixelims.core.ApplyEvent
import org.gachichio.pixelims.core.BrokerRequest
import org.gachichio.pixelims.core.Decisions
import org.gachichio.pixelims.core.Decisions.ReapplyStep
import org.gachichio.pixelims.core.Outcome
import org.gachichio.pixelims.core.ReapplyGuard
import org.gachichio.pixelims.core.SafetyNet
import org.gachichio.pixelims.core.SafetyNet.Ims
import org.gachichio.pixelims.core.SafetyNet.Reason
import org.gachichio.pixelims.core.SafetyNet.Verdict
import org.gachichio.pixelims.core.StoredApply
import org.gachichio.pixelims.privileged.BrokerRunner
import org.gachichio.pixelims.privileged.IPrivilegedService
import org.gachichio.pixelims.privileged.ShizukuGate

/**
 * The safety net (build sheet M4, M6 I1 and I2, M8). Every write goes Apply -> IMS read ->
 * USSD check -> verdict, all inside one 90 s deadline, and every failure ends at the carrier's
 * stock config with the stored set deleted first. Blocking: runs on its own single worker, from
 * the Verify foreground service or a job, never on the main thread.
 */
object Engine {
    private const val TAG = "pims.Engine"
    private const val HANGUP_POLL_MS = 2_000L
    private const val RETRY_FIRST_MS = 10_000L
    private const val RETRY_MAX_MS = 60_000L
    private const val RETRY_TRIES = 12
    private const val SHIZUKU_WAIT_MS = 100_000L

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "pims-engine") }

    fun submit(task: () -> Unit) = worker.execute {
        try {
            task()
        } catch (e: Exception) {
            Log.e(TAG, "engine task failed", e)
        } catch (e: LinkageError) {
            // A hidden class out of reach must not kill the process, or every retry would crash again.
            Log.e(TAG, "engine task failed: hidden API out of reach", e)
        }
    }

    enum class Trigger { USER, REAPPLY }

    /**
     * Applies [request] to one SIM and verifies it. Returns the verdict (null: nothing was written).
     * [stopped] turns true when the job that started this run is stopped: the run stops checking and
     * goes to rollback (F5-2). It belongs to that run alone, so a stopped job never cuts short a run
     * the user started. [automatic]: no one asked for this run (a tap on "Turn HD calls back on" is
     * a REAPPLY that Brian asked for, so it is not automatic).
     */
    fun apply(
        context: Context,
        request: BrokerRequest,
        trigger: Trigger,
        automatic: Boolean = trigger == Trigger.REAPPLY,
        stopped: () -> Boolean = { false }
    ): Verdict? {
        val sim = Phone.sim(context, request.subId)
        // Without calling access the balance check cannot run, so the write would always roll back.
        if (sim == null || (sim.checkCode != null && !Phone.canCall(context))) {
            val why = if (sim == null) "SIM ${request.subId} is not active" else "no calling access"
            Log.w(TAG, "apply skipped: $why")
            // Only Brian's own run has a screen to explain it; a background one never touches his.
            if (trigger == Trigger.USER) endUnwritten(trigger, why)
            Model.refresh(context)
            return null
        }
        val t0 = SystemClock.elapsedRealtime()
        val token = t0
        Model.startRun(sim.subId, token, auto = trigger == Trigger.REAPPLY)
        Model.refresh(context)

        fun elapsed() = SystemClock.elapsedRealtime() - t0

        var wrote = false
        var transientBroker = false
        var clearAfter = false
        var unverifiable = false
        var detail = ""
        val record = StoredApply(sim.subId, sim.carrierId, sim.mccMnc, request, System.currentTimeMillis())
        Log.i(TAG, "apply start: subId ${sim.subId}, ${request.javaClass.simpleName}, trigger $trigger")
        // The 90 s clock runs on while a sleeping CPU stands still, so the check holds a wake lock.
        val verdict: Verdict? =
            awake(context) {
                ShizukuGate.withService(context) { svc ->
                    Store.markOwnWrite()
                    // If the app dies before the verdict, the next start owes this SIM a clear.
                    Store.markInFlight(sim.subId)
                    ReapplyJob.armWatchdog(context)
                    val result = BrokerRunner.run(svc, request)
                    val error = result.error
                    if (error != null) {
                        Log.w(TAG, "broker refused (touched=${result.touched}): $error")
                        detail = "broker: $error"
                        Store.lastHelperProblem = detail
                        if (BrokerRunner.isRouteClosed(error)) Model.markRouteClosed(true)
                        // Refused before its first write: nothing changed, so there is nothing to undo.
                        if (!result.touched) {
                            Model.updateRun(token) { it.copy(write = StepState.FAILED, note = error) }
                            return@withService null
                        }
                        // The broker clears before it writes, so a late failure may have cleared a previous apply.
                        wrote = true
                        transientBroker = BrokerRunner.isTransient(error)
                        Model.updateRun(token) { it.copy(write = StepState.FAILED) }
                        return@withService Verdict.Fail(Reason.BROKER_FAILED)
                    }
                    wrote = true
                    Model.markRouteClosed(false)
                    // A change the app cannot remember could never be undone or re-applied, so it does not stay.
                    if (!Store.saveStored(record)) {
                        return@withService Verdict.Fail(Reason.COULD_NOT_VERIFY)
                    }
                    Model.updateRun(token) { it.copy(write = StepState.PASSED, register = StepState.RUNNING) }

                    val ims = pollIms(svc, sim.subId, t0, stopped)
                    Model.updateRun(token) { it.copy(register = if (ims == Ims.REGISTERED) StepState.PASSED else StepState.FAILED) }
                    val ussd: Boolean? =
                        if (ims != Ims.REGISTERED || stopped()) {
                            null
                        } else {
                            val code = sim.checkCode
                            if (code == null) {
                                Model.updateRun(token) { it.copy(ussd = StepState.SKIPPED) }
                                null
                            } else {
                                Model.updateRun(token) { it.copy(ussd = StepState.RUNNING) }

                                // Null: the check could not run (no calling access, telephony refused). That proves
                                // nothing either way, so it is "could not verify", never a pass and never "calls broken".
                                // A call or no cellular service also proves nothing: the code cannot run then.
                                fun noRoute() = Phone.inCall(context) || !Phone.inService(context, sim.subId)
                                val answered = if (noRoute()) null else Phone.ussdAnswers(context, sim.subId, code, SafetyNet.ussdBudget(elapsed()))
                                Model.updateRun(token) { it.copy(ussd = if (answered == true) StepState.PASSED else StepState.FAILED) }
                                if (answered == null || (answered == false && noRoute())) unverifiable = true
                                answered ?: false
                            }
                        }
                    when {
                        stopped() -> Verdict.Fail(Reason.STOPPED)

                        unverifiable -> Verdict.Fail(Reason.COULD_NOT_VERIFY)

                        // A pass must find its own values live: a phone process that restarted mid-check
                        // registers and answers on its stock settings.
                        else -> SafetyNet.verdict(ims, ussd, elapsed()).let { v ->
                            if (v == Verdict.Pass && !Phone.overridesLive(context, record)) Verdict.Fail(Reason.COULD_NOT_VERIFY) else v
                        }
                    }
                }
            }

        if (verdict == null) {
            val why = ShizukuGate.lastFailure ?: detail.ifEmpty { "no verdict" }
            Log.w(TAG, "apply ended without a verdict (wrote=$wrote): $why")
            if (ShizukuGate.lastFailure != null) Store.lastHelperProblem = why
            if (detail.isEmpty()) detail = why
        }
        val outcome = verdict ?: if (wrote) Verdict.Fail(Reason.COULD_NOT_VERIFY) else null
        Log.i(TAG, "apply outcome: $outcome after ${elapsed()} ms")
        when (outcome) {
            null -> endUnwritten(trigger, detail, token)

            Verdict.Pass -> {
                Store.addEvent(
                    ApplyEvent(
                        System.currentTimeMillis(),
                        sim.subId,
                        if (trigger == Trigger.USER) Outcome.ACTIVE else Outcome.REAPPLIED,
                        "checks passed"
                    )
                )
                Store.setDailyFailures(sim.subId, 0)
                Store.setReapplyFailures(sim.subId, 0)
                Store.setVerified(sim.subId)
                DailyCheckJob.schedule(context)
                Model.updateRun(token) { it.copy(finished = outcome) }
                if (trigger == Trigger.REAPPLY) {
                    // Nobody started this run on screen, so it leaves no screen behind (once the new state is in).
                    Notifier.reapplied(context, sim)
                    clearAfter = true
                }
            }

            is Verdict.Fail -> {
                Model.updateRun(token) { it.copy(finished = outcome) }
                // Undo it now; keep the set when the failure says nothing about it (Decisions.keepStored).
                // A stopped job proved nothing, so it does not count toward deleting the set.
                val counts = automatic && outcome.reason != Reason.STOPPED
                val failures = Store.reapplyFailures(sim.subId) + if (counts) 1 else 0
                val keep = Decisions.keepStored(automatic, outcome.reason, failures, Store.isVerified(sim.subId), transientBroker)
                if (keep && counts) Store.setReapplyFailures(sim.subId, failures)
                // The clear runs past the check's own wake lock (a boot re-apply waits for Shizuku first).
                awake(context) { rollback(context, sim.subId, outcome.reason, detail, keepStored = keep) }
                // The Undone screen takes over and says why (mock-up screen 6).
                Model.clearRun(token)
            }
        }
        Store.clearInFlight()
        ReapplyJob.disarmWatchdog(context)
        Model.refresh(context)
        if (clearAfter) Model.clearRun(token)
        return outcome
    }

    private fun <T> awake(context: Context, block: () -> T): T {
        val lock = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pims:check")
        lock.acquire(SafetyNet.SERVICE_MAX_MS)
        return try {
            block()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    /**
     * Nothing was written. A run Brian started stays on screen with the reason and an OK button,
     * so a refused Apply never just vanishes; a background run leaves no screen behind.
     */
    private fun endUnwritten(trigger: Trigger, why: String, token: Long? = null) = if (trigger == Trigger.USER) {
        Model.updateRun(token) { it.copy(write = StepState.FAILED, note = it.note ?: why) }
    } else {
        Model.clearRun(token)
    }

    /**
     * Polls IMS registration by subId every 5 s, up to 60 s, never past the deadline. The first read
     * waits one poll: right after the reset the old registration may not have dropped yet, and a
     * read then would pass a set that never registers.
     */
    private fun pollIms(svc: IPrivilegedService, subId: Int, t0: Long, stopped: () -> Boolean): Ims {
        var last = Ims.UNKNOWN
        Thread.sleep(SafetyNet.IMS_POLL_MS)
        while (!stopped()) {
            val elapsed = SystemClock.elapsedRealtime() - t0
            last =
                when (svc.readImsState(subId)) {
                    1 -> return Ims.REGISTERED
                    0 -> Ims.NOT_REGISTERED
                    else -> Ims.UNKNOWN
                }
            if (elapsed + SafetyNet.IMS_POLL_MS > SafetyNet.IMS_WINDOW_MS) break
            Thread.sleep(SafetyNet.IMS_POLL_MS)
        }
        return last
    }

    /**
     * Back to stock for one SIM: owed marker, delete the stored set, then a CLEAR through the
     * broker. A call blocks the clear; the run waits for hang-up (under a timed wake lock) and clears within
     * one poll of it (F5-4). With Shizuku gone the marker stays and Brian is told how to undo by hand.
     */
    fun rollback(context: Context, subId: Int, reason: Reason, detail: String = "", keepStored: Boolean = false) {
        Log.w(TAG, "rollback subId $subId: $reason $detail".trim())
        Model.markClearing(subId, true)
        Store.markOwed(subId)
        if (!keepStored) Store.deleteStored(subId)
        Store.addEvent(ApplyEvent(System.currentTimeMillis(), subId, Outcome.ROLLED_BACK, reason.name, detail))
        if (settle(context, subId)) Notifier.rolledBack(context, subId, reason)
    }

    /** Undo on one SIM, by Brian's tap (also "Try again" on a SIM still owed): a rollback without the alert. */
    fun undo(context: Context, subId: Int) {
        Model.markClearing(subId, true)
        Store.markOwed(subId)
        Store.deleteStored(subId)
        Store.addEvent(ApplyEvent(System.currentTimeMillis(), subId, Outcome.UNDONE, "by tap"))
        settle(context, subId)
    }

    /** Just after boot Shizuku may still be starting: waits up to [SHIZUKU_WAIT_MS] for it. */
    fun awaitShizuku(context: Context, maxMs: Long = SHIZUKU_WAIT_MS) {
        val until = SystemClock.elapsedRealtime() + maxMs
        while (ShizukuGate.status(context) != ShizukuGate.Status.READY && SystemClock.elapsedRealtime() < until) Thread.sleep(HANGUP_POLL_MS)
    }

    /** Clears a SIM the app still owes a clear (F5-5), when Shizuku is back. No new history line. */
    fun retryOwed(context: Context) {
        for (subId in Store.owed()) {
            // A SIM that is out has nothing live to clear; its clear waits for it.
            when (Decisions.owedStep(ShizukuGate.status(context) == ShizukuGate.Status.READY, Phone.sim(context, subId) != null)) {
                Decisions.OwedStep.STOP -> return

                Decisions.OwedStep.SKIP -> continue

                Decisions.OwedStep.CLEAR -> {
                    Model.markClearing(subId, true)
                    settle(context, subId)
                }
            }
        }
    }

    /** Runs the clear and settles the owed marker and its alarm. True when the SIM is back to stock. */
    private fun settle(context: Context, subId: Int): Boolean {
        val cleared =
            try {
                clear(context, subId)
            } finally {
                Model.markClearing(subId, false)
            }
        if (cleared) {
            Log.i(TAG, "subId $subId: cleared")
            Store.clearOwed(subId)
            if (Store.owed().isEmpty()) Notifier.cancelOwed(context)
        } else {
            Notifier.clearOwed(context)
        }
        Model.refresh(context)
        return cleared
    }

    /**
     * Sends CLEAR until it lands. A call waits for hang-up and retries at once. Emergency callback
     * mode, or a call the app cannot see, retries on a backoff (10 s doubling to 60 s, about 10 min
     * in all), never in a tight loop. False: Shizuku is gone or the clear failed, so it is owed.
     */
    private fun clear(context: Context, subId: Int): Boolean {
        var wait = RETRY_FIRST_MS
        repeat(RETRY_TRIES) {
            // Its own CARRIER_CONFIG_CHANGED must not start another round (a failing clear would loop).
            Store.markOwnWrite()
            val result = ShizukuGate.withService(context) { BrokerRunner.run(it, BrokerRequest.Clear(subId)) }
            val error = result?.error
            when {
                result == null -> {
                    val why = ShizukuGate.lastFailure ?: "Shizuku not available"
                    Log.e(TAG, "clear owed: $why")
                    Store.lastHelperProblem = "clear: $why"
                    return false
                }

                error == null -> return true

                BrokerRunner.isCallBlocked(error) -> {
                    Model.refresh(context)
                    if (Phone.inCall(context)) {
                        while (Phone.inCall(context)) Thread.sleep(HANGUP_POLL_MS)
                    } else {
                        Thread.sleep(wait)
                        wait = (wait * 2).coerceAtMost(RETRY_MAX_MS)
                    }
                }

                else -> {
                    Log.e(TAG, "clear failed: $error")
                    Store.lastHelperProblem = "clear: $error"
                    return false
                }
            }
        }
        Log.e(TAG, "clear owed: still blocked after $RETRY_TRIES tries")
        return false
    }

    /** True when a stored set for an inserted, matching SIM is not live: there is work to re-apply. */
    fun needsReapply(context: Context): Boolean {
        if (!Store.reapply) return false
        val owed = Store.owed()
        return Store.allStored().any { stored ->
            stored.subId !in owed &&
                Phone.sim(context, stored.subId)?.matches(stored) == true &&
                !Phone.overridesLive(context, stored)
        }
    }

    /**
     * Re-applies every stored set the phone lost (reboot, phone-process restart), at most 3 times
     * per boot per SIM. Returns true when nothing is left to do; false leaves the tap notice up.
     * [byTap]: Brian tapped "Turn HD calls back on", so neither the setting nor the automatic cap
     * stands in the way of what he asked for.
     */
    fun reapplyAll(context: Context, waitForShizuku: Boolean, byTap: Boolean = false, stopped: () -> Boolean = { false }): Boolean {
        if (!Store.reapply && !byTap) return true
        // Without the phone permission no SIM can be read or matched, and nothing is deleted.
        if (!Phone.canReadPhone(context)) return false
        if (waitForShizuku) awaitShizuku(context)
        var allDone = true
        var passed = false
        val boot = Store.bootCount(context)
        for (stored in Store.allStored()) {
            // Turned off while this waited for Shizuku: what Brian set now stands.
            if (!byTap && !Store.reapply) break
            val sim = Phone.sim(context, stored.subId)
            val now = SystemClock.elapsedRealtime()
            val guard = sim?.let { Store.guard(it.subId) }
            val step =
                Decisions.reapplyStep(
                    owed = stored.subId in Store.owed(),
                    sim = sim?.let { Decisions.SimView(it.matches(stored), it.carrierId != TelephonyManager.UNKNOWN_CARRIER_ID && it.mccMnc.isNotEmpty()) },
                    live = sim != null && sim.matches(stored) && Phone.overridesLive(context, stored),
                    guardAllows = ReapplyGuard.mayReapply(guard, boot, now),
                    byTap = byTap,
                    shizukuReady = ShizukuGate.status(context) == ShizukuGate.Status.READY,
                    inCall = Phone.inCall(context),
                    inService = sim != null && Phone.inService(context, sim.subId)
                )
            when (step) {
                ReapplyStep.ABSENT, ReapplyStep.LIVE -> Unit

                // Its clear comes first (retryOwed); until it lands, the set is not back and the notice stays.
                ReapplyStep.OWED -> allDone = false

                ReapplyStep.LATER -> {
                    Log.i(TAG, "subId ${stored.subId}: not now (not loaded, cap reached, no Shizuku, a call or no service)")
                    allDone = false
                }

                ReapplyStep.OTHER_SIM -> {
                    // Never apply a set to another SIM. If its values are still live, clear them, so the
                    // screen's "Stock" is true; either way the history says why the set went.
                    Log.i(TAG, "subId ${stored.subId} now holds another SIM: its stored set is deleted")
                    val live = Phone.overridesLive(context, stored)
                    Store.deleteStored(stored.subId)
                    Store.addEvent(ApplyEvent(System.currentTimeMillis(), stored.subId, Outcome.UNDONE, "another SIM"))
                    // Without Shizuku nothing can be cleared, and a restart clears it anyway: no owed alarm.
                    if (live && ShizukuGate.status(context) == ShizukuGate.Status.READY) {
                        Model.markClearing(stored.subId, true)
                        Store.markOwed(stored.subId)
                        if (!settle(context, stored.subId)) allDone = false
                    }
                }

                ReapplyStep.APPLY -> {
                    Store.saveGuard(stored.subId, ReapplyGuard.next(guard, boot, now))
                    if (stopped()) return false
                    val outcome = apply(context, stored.request, Trigger.REAPPLY, automatic = !byTap, stopped = stopped)
                    if (outcome == Verdict.Pass) passed = true
                    // Not applied, stopped, or failed with the set kept for another try: the notice stays.
                    if (outcome != Verdict.Pass && (outcome == null || Store.stored(stored.subId) != null)) allDone = false
                }
            }
        }
        // Once every SIM had its turn: a Shizuku that falls with wireless debugging must not cost
        // the other SIM's re-apply (C4-6).
        if (passed) {
            val off = ShizukuGate.withService(context) { it.debugOff() }
            if (off != true) Log.w(TAG, "wireless debugging may still be on")
        }
        Model.refresh(context)
        return allDone
    }

    /** Daily USSD check (S4-8): idle and no call; one failure retries in 15 min, two roll back. */
    fun dailyCheck(context: Context): Boolean {
        var retry = false
        for (stored in Store.allStored()) {
            val sim = Phone.sim(context, stored.subId) ?: continue
            val code = sim.checkCode ?: continue
            if (!Phone.overridesLive(context, stored)) continue
            if (Phone.inCall(context)) return true
            // No answer in airplane mode or out of coverage says nothing about the settings.
            if (!Phone.inService(context, sim.subId)) continue
            val answered = Phone.ussdAnswers(context, sim.subId, code, SafetyNet.USSD_TIMEOUT_MS) ?: continue
            val now = System.currentTimeMillis()
            val before = Decisions.dailyFailuresBefore(Store.dailyFailures(sim.subId), Store.dailyFailedAt(sim.subId), now)
            when (SafetyNet.daily(answered, before)) {
                SafetyNet.DailyAction.OK -> {
                    Store.setDailyFailures(sim.subId, 0)
                    Store.addEvent(ApplyEvent(System.currentTimeMillis(), sim.subId, Outcome.DAILY_OK, code))
                }

                SafetyNet.DailyAction.RETRY_LATER -> {
                    Store.setDailyFailures(sim.subId, 1, now)
                    retry = true
                }

                SafetyNet.DailyAction.ROLL_BACK -> {
                    Store.setDailyFailures(sim.subId, 0)
                    rollback(context, sim.subId, Reason.DAILY_CHECK_FAILED)
                }
            }
        }
        return retry
    }
}
