package org.gachichio.pixelims.core

/**
 * The 11 controls (build sheet §6): ten switches and one three-state 5G control. Each owns a
 * fixed key set, so a user never sets a key on its own, and the review sheet, the broker and the
 * stored record all read the same table (S4-9).
 */
enum class Toggle(val bit: Int, val values: Map<String, Any>) {
    VOLTE(
        0,
        mapOf(
            "carrier_volte_available_bool" to true,
            "editable_enhanced_4g_lte_bool" to true,
            "enhanced_4g_lte_on_by_default_bool" to true,
            "carrier_volte_provisioning_required_bool" to false
        )
    ),
    VIDEO(1, mapOf("carrier_vt_available_bool" to true)),
    VONR(2, mapOf("vonr_enabled_bool" to true, "vonr_setting_visibility_bool" to true)),
    WIFI_CALLING(
        3,
        mapOf(
            "carrier_wfc_ims_available_bool" to true,
            "editable_wfc_mode_bool" to true,
            "carrier_default_wfc_ims_enabled_bool" to true,
            "carrier_wfc_supports_wifi_only_bool" to true,
            "show_wifi_calling_icon_in_status_bar_bool" to true
        )
    ),
    WIFI_CALLING_ABROAD(
        4,
        mapOf("carrier_default_wfc_ims_roaming_enabled_bool" to true, "editable_wfc_roaming_mode_bool" to true)
    ),
    BACKUP_CALLING(5, mapOf("carrier_cross_sim_ims_available_bool" to true)),
    CALL_FORWARDING_4G(6, mapOf("carrier_supports_ss_over_ut_bool" to true)),
    LTE_PLUS_ICON(7, mapOf("hide_lte_plus_data_icon_bool" to false, "lte_plus_threshold_bandwidth_khz_int" to 0)),
    SHOW_4G(8, mapOf("show_4g_for_lte_data_icon_bool" to true, "always_show_data_rat_icon_bool" to true)),
    USSD_CS(9, mapOf("carrier_ussd_method_int" to 2))
}

/** 5G is one control because NSA and SA both write the same key. */
enum class FiveG(val code: Int, val availabilities: IntArray?) {
    /** Writes nothing: the carrier's own setting stays. */
    CARRIER_DEFAULT(0, null),
    NSA(1, intArrayOf(1)),
    NSA_SA(2, intArrayOf(1, 2))
}

data class Selection(val toggles: Set<Toggle>, val fiveG: FiveG = FiveG.CARRIER_DEFAULT) {
    val isEmpty: Boolean get() = toggles.isEmpty() && fiveG == FiveG.CARRIER_DEFAULT

    /** Null when every switch's parent is on; otherwise the first switch that is not allowed. */
    fun unmetDependency(): Toggle? = toggles.firstOrNull { !Controls.parentOn(it, this) }

    /** Number of user-facing controls this selection changes (switches plus 5G when set). */
    val controlCount: Int get() = toggles.size + if (fiveG == FiveG.CARRIER_DEFAULT) 0 else 1
}

object Controls {
    const val STATUS_KEY = "show_ims_registration_status_bool"
    private const val FIVE_G_SHIFT = 10
    private const val TOGGLE_BITS = (1 shl FIVE_G_SHIFT) - 1
    const val MAX_MASK = (2 shl FIVE_G_SHIFT) or TOGGLE_BITS

    /** VoNR needs 5G SA; Wi-Fi calling abroad needs Wi-Fi calling; video, backup calling and call forwarding need 4G calling. */
    fun parentOn(toggle: Toggle, s: Selection): Boolean = when (toggle) {
        Toggle.VONR -> s.fiveG == FiveG.NSA_SA
        Toggle.WIFI_CALLING_ABROAD -> Toggle.WIFI_CALLING in s.toggles
        Toggle.VIDEO, Toggle.BACKUP_CALLING, Toggle.CALL_FORWARDING_4G -> Toggle.VOLTE in s.toggles
        else -> true
    }

    fun encode(s: Selection): Int = s.toggles.fold(s.fiveG.code shl FIVE_G_SHIFT) { m, t -> m or (1 shl t.bit) }

    /** Null for any mask a real Selection cannot produce (unknown bits, 5G code 3, a broken dependency). */
    fun decode(mask: Int): Selection? {
        if (mask < 0 || mask > MAX_MASK) return null
        val five = FiveG.entries.firstOrNull { it.code == mask shr FIVE_G_SHIFT } ?: return null
        val toggles = Toggle.entries.filter { mask and (1 shl it.bit) != 0 }.toSet()
        val bitsUsed = toggles.fold(0) { m, t -> m or (1 shl t.bit) }
        if (bitsUsed != mask and TOGGLE_BITS) return null
        return Selection(toggles, five).takeIf { it.unmetDependency() == null }
    }

    /**
     * The exact keys a selection writes, in table order. Any non-empty selection also turns on
     * the IMS status row in Android's own Settings (C4-8). Empty selection = empty map.
     */
    fun keys(s: Selection): Map<String, Any> {
        if (s.isEmpty) return emptyMap()
        val out = LinkedHashMap<String, Any>()
        Toggle.entries.filter { it in s.toggles }.forEach { out.putAll(it.values) }
        s.fiveG.availabilities?.let { out["carrier_nr_availabilities_int_array"] = it }
        out[STATUS_KEY] = true
        return out
    }
}
