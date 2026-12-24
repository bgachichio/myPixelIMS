package org.gachichio.pixelims.core

import org.gachichio.pixelims.core.Decisions.OwedStep
import org.gachichio.pixelims.core.Decisions.ReapplyStep
import org.gachichio.pixelims.core.Decisions.SimView
import org.gachichio.pixelims.core.SafetyNet.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverageTest {
    private val lte = 13

    @Test fun airplaneIsNeverInService() = assertFalse(Decisions.inService(airplane = true, voiceInService = true, dataNetworkType = lte))

    @Test fun wifiCallingAloneIsNotCellularService() =
        assertFalse(Decisions.inService(airplane = false, voiceInService = false, dataNetworkType = Decisions.NETWORK_IWLAN))

    @Test fun noRadioIsNotInService() = assertFalse(Decisions.inService(airplane = false, voiceInService = false, dataNetworkType = Decisions.NETWORK_UNKNOWN))

    @Test fun cellularVoiceOrDataIsInService() {
        assertTrue(Decisions.inService(airplane = false, voiceInService = true, dataNetworkType = Decisions.NETWORK_UNKNOWN))
        assertTrue(Decisions.inService(airplane = false, voiceInService = false, dataNetworkType = lte))
    }
}

class ReapplyStepTest {
    private val ours = SimView(matches = true, loaded = true)

    private fun step(
        owed: Boolean = false,
        sim: SimView? = ours,
        live: Boolean = false,
        guardAllows: Boolean = true,
        byTap: Boolean = false,
        shizukuReady: Boolean = true,
        inCall: Boolean = false,
        inService: Boolean = true
    ) = Decisions.reapplyStep(owed, sim, live, guardAllows, byTap, shizukuReady, inCall, inService)

    @Test fun readyAndLostApplies() = assertEquals(ReapplyStep.APPLY, step())

    @Test fun anOwedClearComesFirst() = assertEquals(ReapplyStep.OWED, step(owed = true))

    @Test fun simOutOrOffKeepsTheSetQuietly() = assertEquals(ReapplyStep.ABSENT, step(sim = null))

    @Test fun simNotYetLoadedWaitsNeverDeletes() = assertEquals(ReapplyStep.LATER, step(sim = SimView(matches = false, loaded = false)))

    @Test fun anotherLoadedSimDeletesTheSet() = assertEquals(ReapplyStep.OTHER_SIM, step(sim = SimView(matches = false, loaded = true)))

    @Test fun alreadyLiveDoesNothing() = assertEquals(ReapplyStep.LIVE, step(live = true))

    @Test fun capReachedWaitsUnlessBrianTapped() {
        assertEquals(ReapplyStep.LATER, step(guardAllows = false))
        assertEquals(ReapplyStep.APPLY, step(guardAllows = false, byTap = true))
    }

    @Test fun shizukuLateACallOrNoServiceWaitEvenByTap() {
        listOf(step(shizukuReady = false), step(inCall = true), step(inService = false), step(inService = false, byTap = true))
            .forEach { assertEquals(ReapplyStep.LATER, it) }
    }
}

class KeepStoredTest {
    private val max = Decisions.MAX_REAPPLY_FAILURES

    private fun keep(automatic: Boolean = true, reason: Reason, failures: Int = 1, passedBefore: Boolean = true, transientBroker: Boolean = false) =
        Decisions.keepStored(automatic, reason, failures, passedBefore, transientBroker)

    @Test fun aStoppedJobAlwaysKeepsTheSet() {
        assertTrue(keep(automatic = false, reason = Reason.STOPPED, failures = 0, passedBefore = false))
        assertTrue(keep(reason = Reason.STOPPED, failures = max))
    }

    @Test fun slowImsAfterRestartKeepsTheSetUntilTheThirdFailureInARow() {
        listOf(Reason.IMS_NOT_REGISTERED, Reason.COULD_NOT_VERIFY).forEach {
            assertTrue(it.name, keep(reason = it, failures = max - 1))
            assertFalse(it.name, keep(reason = it, failures = max))
        }
    }

    @Test fun aTransientBrokerFailureKeepsTheSetAPermanentOneDeletes() {
        assertTrue(keep(reason = Reason.BROKER_FAILED, transientBroker = true))
        assertFalse(keep(reason = Reason.BROKER_FAILED, transientBroker = false))
    }

    @Test fun aSetThatNeverPassedIsNeverKept() = assertFalse(keep(reason = Reason.IMS_NOT_REGISTERED, passedBefore = false))

    @Test fun aFailedBalanceCheckReportOrDailyFailureAlwaysDeletes() {
        listOf(Reason.USSD_FAILED, Reason.DEADLINE, Reason.USER_REPORTED, Reason.DAILY_CHECK_FAILED).forEach {
            assertFalse(it.name, keep(reason = it, transientBroker = true))
        }
    }

    @Test fun brianOwnApplyOrTapDeletes() = assertFalse(keep(automatic = false, reason = Reason.IMS_NOT_REGISTERED, failures = 0))

    /** Restarts: IMS is slow twice, then registers, and the set survives with its count back at 0. */
    @Test fun restartScenarioSurvivesTwoSlowStarts() {
        var fails = 0
        var stored = true
        for (passed in listOf(false, false, true)) {
            assertTrue(stored)
            if (passed) {
                fails = 0
            } else {
                fails++
                stored = keep(reason = Reason.IMS_NOT_REGISTERED, failures = fails)
            }
        }
        assertTrue(stored)
        assertEquals(0, fails)
    }

    /** A set that never registers, one try per restart: deleted at the third restart, never looping. */
    @Test fun aSetThatNeverRegistersIsDeletedAtTheThirdRestart() {
        var fails = 0
        var stored = true
        var restarts = 0
        while (stored) {
            restarts++
            fails++
            stored = keep(reason = Reason.IMS_NOT_REGISTERED, failures = fails)
        }
        assertEquals(max, restarts)
    }
}

class DailyPairTest {
    private val hour = 60 * 60_000L

    @Test fun aRecentFailureCounts() = assertEquals(1, Decisions.dailyFailuresBefore(1, 10 * hour, 10 * hour + 15 * 60_000L))

    @Test fun anOldFailureIsForgotten() = assertEquals(0, Decisions.dailyFailuresBefore(1, 10 * hour, 10 * hour + Decisions.DAILY_PAIR_MS + 1))

    @Test fun aClockThatWentBackForgetsIt() = assertEquals(0, Decisions.dailyFailuresBefore(1, 10 * hour, 9 * hour))

    @Test fun noFailureIsNoFailure() = assertEquals(0, Decisions.dailyFailuresBefore(0, 0, 10 * hour))
}

class OwedTest {
    @Test fun noShizukuStopsTheRound() = assertEquals(OwedStep.STOP, Decisions.owedStep(shizukuReady = false, simPresent = true))

    @Test fun aSimThatIsOutWaits() = assertEquals(OwedStep.SKIP, Decisions.owedStep(shizukuReady = true, simPresent = false))

    @Test fun shizukuAndSimClear() = assertEquals(OwedStep.CLEAR, Decisions.owedStep(shizukuReady = true, simPresent = true))

    @Test fun ownWriteIsIgnoredForThirtySeconds() =
        assertFalse(Decisions.configChangeNeedsJob(SafetyNet.OWN_WRITE_QUIET_MS - 1, reapplyOn = true, anyStored = true, anyOwed = true))

    @Test fun anOwedClearSchedulesTheJobEvenWithReapplyOffAndNothingStored() =
        assertTrue(Decisions.configChangeNeedsJob(Long.MAX_VALUE, reapplyOn = false, anyStored = false, anyOwed = true))

    @Test fun storedSetsScheduleOnlyWithReapplyOn() {
        assertTrue(Decisions.configChangeNeedsJob(Long.MAX_VALUE, reapplyOn = true, anyStored = true, anyOwed = false))
        assertFalse(Decisions.configChangeNeedsJob(Long.MAX_VALUE, reapplyOn = false, anyStored = true, anyOwed = false))
        assertFalse(Decisions.configChangeNeedsJob(Long.MAX_VALUE, reapplyOn = true, anyStored = false, anyOwed = false))
    }
}

class RestartTest {
    /** Android sends BOOT_COMPLETED to a force-stopped app when it is next opened (T0 step 10, 2026-12-24). */
    @Test fun onlyANewBootCountIsARestart() {
        assertFalse(Decisions.restarted(lastBoot = 52, boot = 52))
        assertTrue(Decisions.restarted(lastBoot = 52, boot = 53))
        assertFalse(Decisions.restarted(lastBoot = 0, boot = 53))
        assertFalse(Decisions.restarted(lastBoot = 52, boot = 0))
    }
}

class HistoryTest {
    private fun e(at: Long, sub: Int, outcome: String) = ApplyEvent(at, sub, outcome, "r")

    @Test fun otherSimsDailyPassDoesNotHideARollback() {
        val events = listOf(e(1, 1, Outcome.ACTIVE), e(2, 1, Outcome.ROLLED_BACK), e(3, 2, Outcome.DAILY_OK))
        assertEquals(2L, Outcome.pendingRollback(events, 0)?.atMs)
    }

    @Test fun aLaterApplyOrUndoOnTheSameSimEndsIt() {
        assertNull(Outcome.pendingRollback(listOf(e(2, 1, Outcome.ROLLED_BACK), e(3, 1, Outcome.ACTIVE)), 0))
        assertNull(Outcome.pendingRollback(listOf(e(2, 1, Outcome.ROLLED_BACK), e(3, 1, Outcome.UNDONE)), 0))
    }

    @Test fun aDismissedRollbackStaysDismissed() = assertNull(Outcome.pendingRollback(listOf(e(2, 1, Outcome.ROLLED_BACK)), 2))

    /** The clock went back after the dismissed rollback: a newer rollback still shows, the old one never. */
    @Test fun aRollbackAfterTheDismissedOneShowsWhateverTheClock() {
        val events = listOf(e(100, 1, Outcome.ROLLED_BACK), e(50, 1, Outcome.ROLLED_BACK))
        assertEquals(50L, Outcome.pendingRollback(events, 100)?.atMs)
        assertNull(Outcome.pendingRollback(events, 50))
    }

    @Test fun healthShowsNoPassAfterARollback() {
        val events = listOf(e(1, 1, Outcome.ACTIVE), e(2, 1, Outcome.DAILY_OK), e(3, 1, Outcome.ROLLED_BACK))
        assertFalse(Outcome.passed(Outcome.lastCheck(events, 1)))
        assertTrue(Outcome.passed(Outcome.lastCheck(events + e(4, 1, Outcome.REAPPLIED), 1)))
        assertNull(Outcome.lastCheck(events, 2))
    }
}
