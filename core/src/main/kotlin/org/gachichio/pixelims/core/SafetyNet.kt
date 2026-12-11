package org.gachichio.pixelims.core

/** Timings and verdict rules of the safety net (build sheet M4, M6 I1, M8, M9). */
object SafetyNet {
    const val DEADLINE_MS = 90_000L
    const val IMS_POLL_MS = 5_000L
    const val IMS_WINDOW_MS = 60_000L
    const val USSD_TIMEOUT_MS = 20_000L
    const val BROKER_MAX_MS = 10_000L
    const val SERVICE_MAX_MS = 120_000L
    const val HANGUP_GRACE_MS = 15_000L
    const val OWN_WRITE_QUIET_MS = 30_000L
    const val DAILY_RETRY_MS = 15 * 60_000L

    enum class Ims { REGISTERED, NOT_REGISTERED, UNKNOWN }

    enum class Reason {
        IMS_NOT_REGISTERED,
        COULD_NOT_VERIFY,
        USSD_FAILED,
        DEADLINE,
        BROKER_FAILED,
        ROUTE_CLOSED,
        USER_REPORTED,
        DAILY_CHECK_FAILED
    }

    sealed interface Verdict {
        data object Pass : Verdict

        data class Fail(val reason: Reason) : Verdict
    }

    /**
     * The verdict once polling has ended. "Unknown" counts as failed (S4-4). A null USSD result
     * means the network has no check code: the verdict is IMS only and the UI says so.
     */
    fun verdict(ims: Ims, ussdAnswered: Boolean?, elapsedMs: Long): Verdict = when {
        elapsedMs > DEADLINE_MS -> Verdict.Fail(Reason.DEADLINE)
        ims == Ims.UNKNOWN -> Verdict.Fail(Reason.COULD_NOT_VERIFY)
        ims == Ims.NOT_REGISTERED -> Verdict.Fail(Reason.IMS_NOT_REGISTERED)
        ussdAnswered == false -> Verdict.Fail(Reason.USSD_FAILED)
        else -> Verdict.Pass
    }

    /** Time left for the USSD check so the whole check still ends by [DEADLINE_MS]. */
    fun ussdBudget(elapsedMs: Long): Long = minOf(USSD_TIMEOUT_MS, DEADLINE_MS - elapsedMs).coerceAtLeast(0)

    enum class DailyAction { OK, RETRY_LATER, ROLL_BACK }

    /** Daily USSD check (S4-8): one failure retries after 15 minutes, two in a row roll back. */
    fun daily(answered: Boolean, failuresBefore: Int): DailyAction = when {
        answered -> DailyAction.OK
        failuresBefore >= 1 -> DailyAction.ROLL_BACK
        else -> DailyAction.RETRY_LATER
    }
}

/**
 * Bounds automatic re-applies of one subscription (from Pixel IMS `ReapplyGuard`, GPL-3.0):
 * at most 3 per boot, 30 s apart, so an override that never sticks cannot loop.
 */
object ReapplyGuard {
    const val MIN_INTERVAL_MS = 30_000L
    const val MAX_ATTEMPTS_PER_BOOT = 3

    data class State(val bootCount: Int, val attempts: Int, val lastAttemptAt: Long)

    fun mayReapply(previous: State?, bootCount: Int, now: Long): Boolean {
        if (previous == null || previous.bootCount != bootCount) return true
        if (previous.attempts >= MAX_ATTEMPTS_PER_BOOT) return false
        return now < previous.lastAttemptAt || now - previous.lastAttemptAt >= MIN_INTERVAL_MS
    }

    fun next(previous: State?, bootCount: Int, now: Long): State {
        val attempts = if (previous == null || previous.bootCount != bootCount) 0 else previous.attempts
        return State(bootCount, attempts + 1, now)
    }
}
