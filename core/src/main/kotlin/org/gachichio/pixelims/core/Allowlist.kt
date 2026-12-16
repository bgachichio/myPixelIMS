package org.gachichio.pixelims.core

/**
 * The only carrier config keys myPixelIMS can ever write (build sheet M5, cut to 13 on
 * 2026-12-16, as-built D14), each typed and range-checked. The broker checks every write against this list on every path, so a
 * forged argument, a tampered stored file or a future preset typo writes nothing.
 */
object Allowlist {
    enum class Kind { BOOL, INT, INT_ARRAY }

    class Key(val name: String, val kind: Kind, private val inRange: (Any) -> Boolean = { true }) {
        fun accepts(value: Any): Boolean = when (kind) {
            Kind.BOOL -> value is Boolean
            Kind.INT -> value is Int && inRange(value)
            Kind.INT_ARRAY -> value is IntArray && inRange(value)
        }
    }

    /** Any key containing one of these is refused, even if a later list adds it (M5). */
    val BLOCKED_PARTS = listOf("emergency", "ecbm", "sms", "mms", "apn", "carrier_app", "privilege", "certificate")

    /** Refused by name: it hides Android's own 4G calling switch, Brian's way out. */
    const val NEVER = "hide_enhanced_4g_lte_bool"

    private fun bool(name: String) = Key(name, Kind.BOOL)

    val KEYS: Map<String, Key> =
        listOf(
            bool("carrier_volte_available_bool"),
            bool("editable_enhanced_4g_lte_bool"),
            bool("enhanced_4g_lte_on_by_default_bool"),
            bool("carrier_volte_provisioning_required_bool"),
            bool("carrier_vt_available_bool"),
            bool("carrier_wfc_ims_available_bool"),
            bool("editable_wfc_mode_bool"),
            bool("carrier_default_wfc_ims_enabled_bool"),
            // Exactly [1], NSA: the only 5G Kenyan networks run today (SA cut, as-built D14).
            Key("carrier_nr_availabilities_int_array", Kind.INT_ARRAY) { v -> v is IntArray && v.contentEquals(intArrayOf(1)) },
            // 2 = CS only. 0 is the default under which Pixel IMS #517 failed, so it proves nothing (C4-5).
            Key("carrier_ussd_method_int", Kind.INT) { it == 2 },
            bool("show_ims_registration_status_bool"),
            bool("carrier_wfc_supports_wifi_only_bool"),
            bool("show_wifi_calling_icon_in_status_bar_bool")
        ).associateBy { it.name }

    fun isBlockedName(key: String): Boolean = key == NEVER || BLOCKED_PARTS.any { key.contains(it) }

    /** Null when [key] may be written with [value]; otherwise the reason it may not. */
    fun reject(key: String, value: Any?): String? {
        if (isBlockedName(key)) return "blocked key $key"
        val allowed = KEYS[key] ?: return "key $key is not on the allowlist"
        if (value == null || !allowed.accepts(value)) return "value for $key is out of range"
        return null
    }

    /** Every reason [values] may not be written; empty means all of it may. */
    fun rejectAll(values: Map<String, Any?>): List<String> = values.mapNotNull { (k, v) -> reject(k, v) }
}
