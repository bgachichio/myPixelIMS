package org.gachichio.pixelims.core

import org.gachichio.pixelims.core.SafetyNet.Reason

/** History outcomes, shared by the app's store and the decisions below. */
object Outcome {
    const val ACTIVE = "active"
    const val ROLLED_BACK = "rolled back"
    const val REAPPLIED = "re-applied"
    const val UNDONE = "undone"
    const val DAILY_OK = "daily check passed"

    /** Outcomes that end what a SIM's earlier rollback said. */
    private val SUPERSEDE = setOf(ACTIVE, REAPPLIED, UNDONE)
    private val CHECKS = setOf(ACTIVE, REAPPLIED, DAILY_OK)

    /**
     * The last rollback after the dismissed one that no later apply or undo on the same SIM has ended.
     * [seenAtMs] is the dismissed rollback's own time stamp: rollbacks listed after it are new, whatever
     * the clock said. When it is not in the list (an older install stored the time of the tap), the
     * time stamps decide.
     */
    fun pendingRollback(events: List<ApplyEvent>, seenAtMs: Long): ApplyEvent? {
        val cut = events.indexOfLast { it.outcome == ROLLED_BACK && it.atMs == seenAtMs }
        return events
            .withIndex()
            .lastOrNull { (i, e) ->
                e.outcome == ROLLED_BACK &&
                    (if (cut >= 0) i > cut else e.atMs > seenAtMs) &&
                    events.drop(i + 1).none { it.subId == e.subId && it.outcome in SUPERSEDE }
            }?.value
    }

    /** A SIM's latest check or rollback, for Health: a pass only while nothing undid it since. */
    fun lastCheck(events: List<ApplyEvent>, subId: Int): ApplyEvent? =
        events.lastOrNull { it.subId == subId && (it.outcome in CHECKS || it.outcome == ROLLED_BACK || it.outcome == UNDONE) }

    fun passed(e: ApplyEvent?): Boolean = e != null && e.outcome in CHECKS
}

/**
 * The engine's decisions, as pure functions the JVM tests reach. The app reads the phone and
 * the store, passes what it read here, and does what comes back.
 */
object Decisions {
    /** TelephonyManager.NETWORK_TYPE_UNKNOWN and NETWORK_TYPE_IWLAN. */
    const val NETWORK_UNKNOWN = 0
    const val NETWORK_IWLAN = 18

    /**
     * Cellular service a check can rely on. Wi-Fi calling alone (IWLAN) does not count: the USSD
     * check goes over the cellular radio, so it would fail and roll back a set that works.
     */
    fun inService(airplane: Boolean, voiceInService: Boolean, dataNetworkType: Int): Boolean =
        !airplane && (voiceInService || (dataNetworkType != NETWORK_UNKNOWN && dataNetworkType != NETWORK_IWLAN))

    /** What one stored set needs during a re-apply. */
    enum class ReapplyStep {
        /** The SIM still owes a clear: that comes first. */
        OWED,

        /** The SIM is out or switched off: the set waits for it, nothing to report. */
        ABSENT,

        /** Not yet loaded, the cap reached, no Shizuku, a call or no service: try later. */
        LATER,

        /** A fully loaded SIM that is not the one the set was made for: delete the set. */
        OTHER_SIM,

        /** Already live: nothing to do. */
        LIVE,
        APPLY
    }

    data class SimView(val matches: Boolean, val loaded: Boolean)

    fun reapplyStep(
        owed: Boolean,
        sim: SimView?,
        live: Boolean,
        guardAllows: Boolean,
        byTap: Boolean,
        shizukuReady: Boolean,
        inCall: Boolean,
        inService: Boolean
    ): ReapplyStep = when {
        owed -> ReapplyStep.OWED
        sim == null -> ReapplyStep.ABSENT
        !sim.matches && !sim.loaded -> ReapplyStep.LATER
        !sim.matches -> ReapplyStep.OTHER_SIM
        live -> ReapplyStep.LIVE
        !byTap && !guardAllows -> ReapplyStep.LATER
        !shizukuReady || inCall || !inService -> ReapplyStep.LATER
        else -> ReapplyStep.APPLY
    }

    /** Automatic re-apply failures in a row, across restarts, after which a set is deleted. */
    const val MAX_REAPPLY_FAILURES = 3

    /**
     * Whether a failed check keeps the stored set. A stopped job proved nothing. An automatic
     * re-apply of a set that [passedBefore] keeps it when the failure says nothing about the set:
     * IMS slow to come back after a restart (not registered, or unknown), or a broker failure that
     * is [transientBroker] (a call, emergency callback mode, a hang, a lost result). That holds
     * for [MAX_REAPPLY_FAILURES] failures in a row across restarts. A USSD failure is the "calls are
     * broken" signal and always deletes, as do Brian's own Apply or tap, his report, the daily
     * check's two failures, and any set that never passed its checks.
     */
    fun keepStored(automatic: Boolean, reason: Reason, failuresInARow: Int, passedBefore: Boolean, transientBroker: Boolean = false): Boolean {
        if (reason == Reason.STOPPED) return true
        if (!automatic || !passedBefore || failuresInARow >= MAX_REAPPLY_FAILURES) return false
        return reason == Reason.IMS_NOT_REGISTERED || reason == Reason.COULD_NOT_VERIFY || (reason == Reason.BROKER_FAILED && transientBroker)
    }

    /** A daily check failure older than this is not "the one before": two failures must be close together. */
    const val DAILY_PAIR_MS = 6 * 60 * 60_000L

    /** Failures that still count before today's check: the stored one only if it is recent. */
    fun dailyFailuresBefore(stored: Int, firstFailedAtMs: Long, nowMs: Long): Int = if (stored > 0 && nowMs - firstFailedAtMs in 0..DAILY_PAIR_MS) stored else 0

    /** Whether the phone restarted since [lastBoot]. An unknown count (0) proves nothing, so owed clears stay owed. */
    fun restarted(lastBoot: Int, boot: Int): Boolean = lastBoot > 0 && boot > 0 && boot != lastBoot

    /** What an owed clear does now. */
    enum class OwedStep { STOP, SKIP, CLEAR }

    fun owedStep(shizukuReady: Boolean, simPresent: Boolean): OwedStep = when {
        !shizukuReady -> OwedStep.STOP
        !simPresent -> OwedStep.SKIP
        else -> OwedStep.CLEAR
    }

    /** A carrier-config change or app update: is there work for the re-apply job (sets to restore, or a clear owed)? */
    fun configChangeNeedsJob(sinceOwnWriteMs: Long, reapplyOn: Boolean, anyStored: Boolean, anyOwed: Boolean): Boolean =
        sinceOwnWriteMs >= SafetyNet.OWN_WRITE_QUIET_MS && (anyOwed || (reapplyOn && anyStored))
}
