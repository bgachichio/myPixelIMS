package org.gachichio.pixelims

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import org.gachichio.pixelims.core.ApplyEvent
import org.gachichio.pixelims.core.BrokerRequest
import org.gachichio.pixelims.core.ReapplyGuard
import org.gachichio.pixelims.core.SafetyNet
import org.gachichio.pixelims.core.SafetyNet.Ims
import org.gachichio.pixelims.core.SafetyNet.Reason
import org.gachichio.pixelims.core.SafetyNet.Verdict
import org.gachichio.pixelims.core.StoredApply
import org.gachichio.pixelims.privileged.BrokerInstrumentation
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
        }
    }

    enum class Trigger { USER, REAPPLY }

    /**
     * Applies [request] to one SIM and verifies it. Returns the verdict (null: nothing was written).
     * [stopped] turns true when the job that started this run is stopped: the run stops checking and
     * goes to rollback (F5-2). It belongs to that run alone, so a stopped job never cuts short a run
     * the user started.
     */
    fun apply(context: Context, request: BrokerRequest, trigger: Trigger, stopped: () -> Boolean = { false }): Verdict? {
        val sim = Phone.sim(context, request.subId)
        // Without calling access the balance check cannot run, so the write would always roll back.
        if (sim == null || (sim.checkCode != null && !Phone.canCall(context))) {
            Model.clearRun()
            Model.refresh(context)
            return null
        }
        Model.startRun(sim.subId)
        Model.refresh(context)
        val t0 = SystemClock.elapsedRealtime()

        fun elapsed() = SystemClock.elapsedRealtime() - t0

        var wrote = false
        var detail = ""
        Log.i(TAG, "apply start: subId ${sim.subId}, ${request.javaClass.simpleName}, trigger $trigger")
        val verdict: Verdict? =
            ShizukuGate.withService(context) { svc ->
                Store.markOwnWrite()
                val error = BrokerRunner.run(svc, request)
                if (error != null) {
                    Log.w(TAG, "broker refused: $error")
                    detail = "broker: $error"
                    Store.lastHelperProblem = detail
                    if (BrokerRunner.isRouteClosed(error)) Model.markRouteClosed(true)
                    Model.updateRun { it.copy(write = StepState.FAILED, note = error) }
                    // The broker clears before it writes, so a late failure may have cleared a previous apply.
                    val nothingWritten = BrokerRunner.isCallBlocked(error) || error == BrokerInstrumentation.ERR_BAD_ARGS
                    return@withService if (nothingWritten) null else Verdict.Fail(Reason.BROKER_FAILED)
                }
                wrote = true
                Model.markRouteClosed(false)
                Store.saveStored(StoredApply(sim.subId, sim.carrierId, sim.mccMnc, request, System.currentTimeMillis()))
                Model.updateRun { it.copy(write = StepState.PASSED, register = StepState.RUNNING) }

                val ims = pollIms(svc, sim.subId, t0, stopped)
                Model.updateRun { it.copy(register = if (ims == Ims.REGISTERED) StepState.PASSED else StepState.FAILED) }
                val ussd: Boolean? =
                    if (ims != Ims.REGISTERED || stopped()) {
                        null
                    } else {
                        val code = sim.checkCode
                        if (code == null) {
                            Model.updateRun { it.copy(ussd = StepState.SKIPPED) }
                            null
                        } else {
                            Model.updateRun { it.copy(ussd = StepState.RUNNING) }
                            val answered = Phone.ussdAnswers(context, sim.subId, code, SafetyNet.ussdBudget(elapsed())) ?: false
                            Model.updateRun { it.copy(ussd = if (answered) StepState.PASSED else StepState.FAILED) }
                            answered
                        }
                    }
                val v = if (stopped()) Verdict.Fail(Reason.DEADLINE) else SafetyNet.verdict(ims, ussd, elapsed())
                if (v == Verdict.Pass && trigger == Trigger.REAPPLY) svc.debugOff()
                v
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
            null -> {
                Notifier.cancelRun(context)
                Model.clearRun()
            }

            Verdict.Pass -> {
                Store.addEvent(
                    ApplyEvent(
                        System.currentTimeMillis(),
                        sim.subId,
                        if (trigger == Trigger.USER) Store.OUTCOME_ACTIVE else Store.OUTCOME_REAPPLIED,
                        "checks passed"
                    )
                )
                Store.setDailyFailures(sim.subId, 0)
                DailyCheckJob.schedule(context)
                if (trigger == Trigger.REAPPLY) {
                    // Nobody started this run on screen, so it leaves no screen behind.
                    Notifier.reapplied(context, sim)
                    Model.clearRun()
                } else {
                    Model.updateRun { it.copy(finished = outcome) }
                }
            }

            is Verdict.Fail -> {
                Model.updateRun { it.copy(finished = outcome) }
                rollback(context, sim.subId, outcome.reason, detail)
                // The Undone screen takes over and says why (mock-up screen 6).
                Model.clearRun()
            }
        }
        Model.refresh(context)
        return outcome
    }

    /** Polls IMS registration by subId every 5 s, up to 60 s, never past the deadline. */
    private fun pollIms(svc: IPrivilegedService, subId: Int, t0: Long, stopped: () -> Boolean): Ims {
        var last = Ims.UNKNOWN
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
     * broker. A call blocks the clear; the run waits for hang-up (no wake lock) and clears within
     * 15 s of it (F5-4). With Shizuku gone the marker stays and Brian is told how to undo by hand.
     */
    fun rollback(context: Context, subId: Int, reason: Reason, detail: String = "") {
        Log.w(TAG, "rollback subId $subId: $reason ${detail.ifEmpty { "" }}".trim())
        Store.markOwed(subId)
        Store.deleteStored(subId)
        Store.addEvent(ApplyEvent(System.currentTimeMillis(), subId, Store.OUTCOME_ROLLED_BACK, reason.name, detail))
        if (clear(context, subId)) {
            Log.i(TAG, "rollback subId $subId: cleared")
            Store.clearOwed(subId)
            Notifier.rolledBack(context, subId, reason)
        } else {
            Notifier.clearOwed(context)
        }
        Model.refresh(context)
    }

    /** Undo on one SIM, by Brian's tap: same path as a rollback, without the alert. */
    fun undo(context: Context, subId: Int) {
        Store.markOwed(subId)
        Store.deleteStored(subId)
        Store.addEvent(ApplyEvent(System.currentTimeMillis(), subId, Store.OUTCOME_UNDONE, "by tap"))
        if (clear(context, subId)) Store.clearOwed(subId) else Notifier.clearOwed(context)
        Model.refresh(context)
    }

    /**
     * Sends CLEAR until it lands. A call waits for hang-up and retries at once. Emergency callback
     * mode, or a call the app cannot see, retries on a backoff (10 s doubling to 60 s, about 10 min
     * in all), never in a tight loop. False: Shizuku is gone or the clear failed, so it is owed.
     */
    private fun clear(context: Context, subId: Int): Boolean {
        var wait = RETRY_FIRST_MS
        repeat(RETRY_TRIES) {
            val error = ShizukuGate.withService(context) { BrokerRunner.run(it, BrokerRequest.Clear(subId)) ?: OK }
            when {
                error == null -> {
                    val why = ShizukuGate.lastFailure ?: "Shizuku not available"
                    Log.e(TAG, "clear owed: $why")
                    Store.lastHelperProblem = "clear: $why"
                    return false
                }

                error == OK -> return true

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
     * per boot per SIM. Returns true when nothing is left to do.
     */
    fun reapplyAll(context: Context, waitForShizuku: Boolean, stopped: () -> Boolean = { false }): Boolean {
        if (!Store.reapply) return true
        if (waitForShizuku) {
            val until = SystemClock.elapsedRealtime() + SHIZUKU_WAIT_MS
            while (ShizukuGate.status(context) != ShizukuGate.Status.READY && SystemClock.elapsedRealtime() < until) Thread.sleep(HANGUP_POLL_MS)
        }
        var allDone = true
        val boot = Store.bootCount(context)
        for (stored in Store.allStored()) {
            if (stored.subId in Store.owed()) continue
            val sim = Phone.sim(context, stored.subId)
            if (sim == null || !sim.matches(stored)) {
                Store.deleteStored(stored.subId) // the SIM changed: never apply a set to another SIM
                continue
            }
            if (Phone.overridesLive(context, stored)) continue
            val guard = Store.guard(sim.subId)
            val now = SystemClock.elapsedRealtime()
            if (!ReapplyGuard.mayReapply(guard, boot, now)) continue
            if (ShizukuGate.status(context) != ShizukuGate.Status.READY || Phone.inCall(context)) {
                allDone = false
                continue
            }
            Store.saveGuard(sim.subId, ReapplyGuard.next(guard, boot, now))
            if (stopped()) return false
            if (apply(context, stored.request, Trigger.REAPPLY, stopped) == null) allDone = false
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
            val answered = Phone.ussdAnswers(context, sim.subId, code, SafetyNet.USSD_TIMEOUT_MS) ?: continue
            when (SafetyNet.daily(answered, Store.dailyFailures(sim.subId))) {
                SafetyNet.DailyAction.OK -> {
                    Store.setDailyFailures(sim.subId, 0)
                    Store.addEvent(ApplyEvent(System.currentTimeMillis(), sim.subId, Store.OUTCOME_DAILY_OK, code))
                }

                SafetyNet.DailyAction.RETRY_LATER -> {
                    Store.setDailyFailures(sim.subId, 1)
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

    private const val OK = "ok"
}
