package org.gachichio.pixelims.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AllowlistTest {
    @Test fun exactly13Keys() = assertEquals(13, Allowlist.KEYS.size)

    @Test fun noAllowedKeyHasABlockedName() = Allowlist.KEYS.keys.forEach { assertFalse(it, Allowlist.isBlockedName(it)) }

    @Test fun t5RejectsUnknownAndBlockedKeys() {
        listOf("carrier_ussd_method_x", "emergency_domain_int", "sms_over_ims_bool", "allow_adding_apns_bool", Allowlist.NEVER, "ims.ims_user_agent_string")
            .forEach { assertNotNull(it, Allowlist.reject(it, true)) }
    }

    @Test fun t5UssdOnlyTwo() {
        assertNull(Allowlist.reject("carrier_ussd_method_int", 2))
        listOf(0, 1, 3, -1).forEach { assertNotNull(Allowlist.reject("carrier_ussd_method_int", it)) }
    }

    @Test fun t5RangesAndTypes() {
        assertNotNull(Allowlist.reject("carrier_nr_availabilities_int_array", intArrayOf()))
        assertNotNull(Allowlist.reject("carrier_nr_availabilities_int_array", intArrayOf(1, 3)))
        assertNotNull(Allowlist.reject("carrier_nr_availabilities_int_array", intArrayOf(1, 1)))
        assertNotNull(Allowlist.reject("carrier_nr_availabilities_int_array", intArrayOf(1, 2)))
        assertNull(Allowlist.reject("carrier_nr_availabilities_int_array", intArrayOf(1)))
        assertNotNull(Allowlist.reject("carrier_volte_available_bool", "true"))
        assertNotNull(Allowlist.reject("carrier_volte_available_bool", null))
    }
}

class ControlsTest {
    private fun all() = sequence {
        for (m in 0..Controls.MAX_MASK) Controls.decode(m)?.let { yield(it) }
    }

    @Test fun fiveControlsWrite12KeysPlusStatus() {
        assertEquals(4, Toggle.entries.size)
        val keys = Toggle.entries.flatMap { it.values.keys } + "carrier_nr_availabilities_int_array"
        assertEquals(12, keys.toSet().size)
        assertEquals(Allowlist.KEYS.keys, (keys + Controls.STATUS_KEY).toSet())
    }

    @Test fun t36EverySelectionWritesOnlyAllowedKeys() = all().forEach { assertTrue(Allowlist.rejectAll(Controls.keys(it)).isEmpty()) }

    @Test fun t36MaskRoundTrips() = all().forEach { assertEquals(it, Controls.decode(Controls.encode(it))) }

    @Test fun t36EachSwitchOwnsItsKeys() {
        val base = Selection(setOf(Toggle.VOLTE), FiveG.NSA)
        val withVideo = base.copy(toggles = base.toggles + Toggle.VIDEO)
        val diff = Controls.keys(withVideo).keys - Controls.keys(base).keys
        assertEquals(setOf("carrier_vt_available_bool"), diff)
    }

    @Test fun t36DependenciesEnforced() {
        assertNull(Controls.decode(Controls.encode(Selection(setOf(Toggle.VIDEO)))))
        assertNotNull(Controls.decode(Controls.encode(Selection(setOf(Toggle.VIDEO, Toggle.VOLTE)))))
        assertNotNull(Controls.decode(Controls.encode(Selection(setOf(Toggle.WIFI_CALLING)))))
    }

    @Test fun cutControlsRefused() {
        // Bits 2 and 4 to 8 and 5G code 2 (SA) belonged to controls cut on 2026-12-16 (D14).
        (listOf(2, 4, 5, 6, 7, 8).map { 1 or (1 shl it) } + (2 shl 10)).forEach { assertNull(Controls.decode(it)) }
    }

    @Test fun carrierDefault5GWritesNothing() = assertFalse(Controls.keys(Selection(setOf(Toggle.VOLTE))).containsKey("carrier_nr_availabilities_int_array"))

    @Test fun badMasksRefused() {
        listOf(-1, Controls.MAX_MASK + 1, 3 shl 10, 1 shl 15).forEach { assertNull(Controls.decode(it)) }
    }
}

class PresetTest {
    @Test fun safaricomWrites8Keys() = assertEquals(8, Controls.keys(Presets.SAFARICOM.selection).size)

    @Test fun airtelWrites7Keys() = assertEquals(7, Controls.keys(Presets.AIRTEL.selection).size)

    @Test fun t5EveryOfferedPresetHasACheckCodeAndUssdTwo() = Presets.ALL.forEach {
        assertTrue(it.checkCode.matches(Regex("\\*\\d+#")))
        assertEquals(2, Controls.keys(it.selection)["carrier_ussd_method_int"])
    }

    @Test fun airtelHiddenUntilT0() = assertEquals(Presets.AIRTEL_CODE_CONFIRMED, Presets.byId("kenya-airtel") != null)

    @Test fun telkomNotOffered() = assertNull(Presets.forNetwork("63907"))
}

class BrokerContractTest {
    @Test fun roundTrip() {
        listOf(
            BrokerRequest.ApplyPreset(3, "kenya-safaricom"),
            BrokerRequest.ApplyMask(3, Controls.encode(Presets.SAFARICOM.selection)),
            BrokerRequest.Clear(3)
        ).forEach { assertEquals(it, BrokerContract.parse(BrokerContract.encode(it))) }
    }

    @Test fun t16ForgedArgumentsRefused() {
        val s = BrokerContract.ARG_SUB
        listOf(
            emptyMap(),
            mapOf(s to "3"),
            mapOf(s to "x", BrokerContract.ARG_CLEAR to "1"),
            mapOf(s to "-2", BrokerContract.ARG_CLEAR to "1"),
            mapOf(s to "3", BrokerContract.ARG_PRESET to "kenya-telkom"),
            mapOf(s to "3", BrokerContract.ARG_MASK to "99999"),
            mapOf(s to "3", BrokerContract.ARG_CLEAR to "true"),
            mapOf(s to "3", BrokerContract.ARG_CLEAR to "1", BrokerContract.ARG_PRESET to "kenya-safaricom"),
            mapOf(s to "3", "carrier_ussd_method_int" to "0"),
            mapOf(s to 3, BrokerContract.ARG_CLEAR to "1"),
            mapOf(s to "03", BrokerContract.ARG_CLEAR to "1"),
            mapOf(s to "+3", BrokerContract.ARG_CLEAR to "1"),
            mapOf(s to "3", BrokerContract.ARG_MASK to "0"),
            mapOf(s to "3", BrokerContract.ARG_MASK to "+" + Controls.encode(Presets.SAFARICOM.selection))
        ).forEach { assertNull(it.toString(), BrokerContract.parse(it)) }
    }

    @Test fun clearWritesNothing() = assertTrue(BrokerContract.keysToWrite(BrokerRequest.Clear(1)).isEmpty())
}

class SafetyNetTest {
    @Test fun unknownRollsBack() = assertEquals(
        SafetyNet.Verdict.Fail(SafetyNet.Reason.COULD_NOT_VERIFY),
        SafetyNet.verdict(SafetyNet.Ims.UNKNOWN, true, 10_000)
    )

    @Test fun ussdFailRollsBack() = assertEquals(
        SafetyNet.Verdict.Fail(SafetyNet.Reason.USSD_FAILED),
        SafetyNet.verdict(SafetyNet.Ims.REGISTERED, false, 10_000)
    )

    @Test fun notRegisteredRollsBackEvenIfUssdAnswered() = assertEquals(
        SafetyNet.Verdict.Fail(SafetyNet.Reason.IMS_NOT_REGISTERED),
        SafetyNet.verdict(SafetyNet.Ims.NOT_REGISTERED, true, 10_000)
    )

    @Test fun deadlineBoundaryStillPasses() = assertEquals(SafetyNet.Verdict.Pass, SafetyNet.verdict(SafetyNet.Ims.REGISTERED, true, SafetyNet.DEADLINE_MS))

    @Test fun deadlineWins() = assertEquals(
        SafetyNet.Verdict.Fail(SafetyNet.Reason.DEADLINE),
        SafetyNet.verdict(SafetyNet.Ims.REGISTERED, true, SafetyNet.DEADLINE_MS + 1)
    )

    @Test fun passWithoutCheckCodeIsImsOnly() = assertEquals(SafetyNet.Verdict.Pass, SafetyNet.verdict(SafetyNet.Ims.REGISTERED, null, 10_000))

    @Test fun ussdBudgetNeverPassesDeadline() {
        assertEquals(20_000, SafetyNet.ussdBudget(0))
        assertEquals(5_000, SafetyNet.ussdBudget(85_000))
        assertEquals(0, SafetyNet.ussdBudget(95_000))
    }

    @Test fun dailyTwoFailuresRollBack() {
        assertEquals(SafetyNet.DailyAction.RETRY_LATER, SafetyNet.daily(false, 0))
        assertEquals(SafetyNet.DailyAction.ROLL_BACK, SafetyNet.daily(false, 1))
        assertEquals(SafetyNet.DailyAction.OK, SafetyNet.daily(true, 1))
    }

    @Test fun reapplyWaits30SecondsBetweenTries() {
        val s = ReapplyGuard.next(null, 7, 1_000)
        assertFalse(ReapplyGuard.mayReapply(s, 7, 1_000 + ReapplyGuard.MIN_INTERVAL_MS - 1))
        assertTrue(ReapplyGuard.mayReapply(s, 7, 1_000 + ReapplyGuard.MIN_INTERVAL_MS))
    }

    @Test fun reapplyCapIsThreePerBoot() {
        var s: ReapplyGuard.State? = null
        var t = 0L
        repeat(3) {
            assertTrue(ReapplyGuard.mayReapply(s, 7, t))
            s = ReapplyGuard.next(s, 7, t)
            t += ReapplyGuard.MIN_INTERVAL_MS
        }
        assertFalse(ReapplyGuard.mayReapply(s, 7, t))
        assertTrue(ReapplyGuard.mayReapply(s, 8, 0))
    }
}

class RecordsTest {
    @Test fun storedRoundTrip() {
        val r = StoredApply(3, 1911, "63902", BrokerRequest.ApplyPreset(3, "kenya-safaricom"), 42)
        assertEquals(r, StoredApply.decode(r.encode()))
    }

    @Test fun tamperedStoredRefused() {
        listOf(
            "v1\t3\t1911\t63902\tkeys\tcarrier_ussd_method_int=0\t42",
            "v1\t3\t1911\t63902\tmask\t99999\t42",
            "v1\t3\t1911\t63902\tpreset\tkenya-telkom\t42",
            "v2\t3\t1911\t63902\tpreset\tkenya-safaricom\t42",
            "v1\t3\t1911\tICCID\tpreset\tkenya-safaricom\t42"
        ).forEach { assertNull(it, StoredApply.decode(it)) }
    }

    @Test fun t20MaskerRemovesIdentifiers() {
        val raw = "IMSI 639020123456789 ICCID 8925402012345678901 IMEI 35-123456-789012-3 +254 712 345 678 0712345678 balance KES 1,234.50 Ksh500"
        val masked = Masker.mask(raw)
        assertFalse(masked, Regex("\\d{7,}").containsMatchIn(masked.replace(Regex("[\\s-]"), "")))
        assertFalse(masked, masked.contains("1,234"))
        assertFalse(masked, masked.contains("500"))
    }

    @Test fun eventRoundTrip() {
        val e = ApplyEvent(1, 2, "rolled back", "USSD_FAILED")
        assertEquals(e, ApplyEvent.decode(e.encode()))
    }

    @Test fun eventDetailRoundTripOneLine() {
        val e = ApplyEvent(1, 2, "rolled back", "BROKER_FAILED", "broker: subscription\tnot\nactive")
        val back = ApplyEvent.decode(e.encode())!!
        assertEquals("broker: subscription not active", back.detail)
        assertEquals("BROKER_FAILED", back.reason)
        assertEquals(ApplyEvent.DETAIL_MAX, ApplyEvent.clean("x".repeat(500)).length)
        assertEquals(null, ApplyEvent.decode("1\t2\t3"))
    }
}
