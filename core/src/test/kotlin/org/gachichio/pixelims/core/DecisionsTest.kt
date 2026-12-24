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

    @Test fun noRadioIsNotInService() =
        assertFalse(Decisions.inService(airplane = false, voiceInService = false, dataNetworkType = Decisions.NETWORK_UNKNOWN))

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
    @Test fun aStoppedJobAlwaysKeepsTheSet() {
        assertTrue(Decisions.keepStored(automatic = false, reason = Reason.STOPPED, triesLeft = false))
        assertTrue(Decisions.keepStored(automatic = true, reason = Reason.STOPPED, triesLeft = false))
    }

    @Test fun aSlowModemAfterRestartKeepsTheSetWhileTriesRemain() {
        listOf(Reason.IMS_NOT_REGISTERED, Reason.USSD_FAILED, Reason.COULD_NOT_VERIFY, Reason.BROKER_FAILED, Reason.DEADLINE).forEach {
            assertTrue(it.name, Decisions.keepStored(automatic = true, reason = it, triesLeft = true))
            assertFalse(it.name, Decisions.keepStored(automatic = true, reason = it, triesLeft = false))
        }
    }

    @Test fun brianOwnApplyReportAndDailyFailuresDelete() {
        assertFalse(Decisions.keepStored(automatic = false, reason = Reason.IMS_NOT_REGISTERED, triesLeft = true))
        assertFalse(Decisions.keepStored(automatic = true, reason = Reason.USER_REPORTED, triesLeft = true))
        assertFalse(Decisions.keepStored(automatic = true, reason = Reason.DAILY_CHECK_FAILED, triesLeft = true))
    }

    /** A restart: the first two re-applies fail on a slow modem, the third passes, and the set survives. */
    @Test fun restartScenarioSurvivesTwoSlowFailures() {
        var guard: ReapplyGuard.State? = null
        var stored = true
        val results = listOf(false, false, true)
        var now = 0L
        for (passed in results) {
            assertTrue(stored)
            assertTrue(ReapplyGuard.mayReapply(guard, 7, now))
            guard = ReapplyGuard.next(guard, 7, now)
            if (!passed) stored = Decisions.keepStored(true, Reason.IMS_NOT_REGISTERED, guard.attempts < ReapplyGuard.MAX_ATTEMPTS_PER_BOOT)
            now += ReapplyGuard.MIN_INTERVAL_MS
        }
        assertTrue(stored)
    }

    /** A set that never registers is tried 3 times in a boot, then deleted: no endless loop. */
    @Test fun aSetThatNeverWorksIsDeletedAfterTheThirdTry() {
        var guard: ReapplyGuard.State? = null
        var stored = true
        var now = 0L
        var tries = 0
        while (stored && ReapplyGuard.mayReapply(guard, 7, now)) {
            guard = ReapplyGuard.next(guard, 7, now)
            tries++
            stored = Decisions.keepStored(true, Reason.IMS_NOT_REGISTERED, guard.attempts < ReapplyGuard.MAX_ATTEMPTS_PER_BOOT)
            now += ReapplyGuard.MIN_INTERVAL_MS
        }
        assertEquals(3, tries)
        assertFalse(stored)
    }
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

    @Test fun healthShowsNoPassAfterARollback() {
        val events = listOf(e(1, 1, Outcome.ACTIVE), e(2, 1, Outcome.DAILY_OK), e(3, 1, Outcome.ROLLED_BACK))
        assertFalse(Outcome.passed(Outcome.lastCheck(events, 1)))
        assertTrue(Outcome.passed(Outcome.lastCheck(events + e(4, 1, Outcome.REAPPLIED), 1)))
        assertNull(Outcome.lastCheck(events, 2))
    }
}
