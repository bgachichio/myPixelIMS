package org.gachichio.pixelims.core

/**
 * What the app stores per SIM so it can re-apply after a restart (build sheet M5). The SIM is
 * matched by subId + carrierId + MCC/MNC, never by ICCID or any other identifier. The record
 * holds a broker request, not keys, so a tampered file can only name what the broker already
 * allows, and it is parsed through [BrokerContract.parse] again on every load.
 */
data class StoredApply(val subId: Int, val carrierId: Int, val mccMnc: String, val request: BrokerRequest, val appliedAtMs: Long) {
    fun encode(): String {
        val (kind, value) =
            when (request) {
                is BrokerRequest.ApplyPreset -> "preset" to request.presetId
                is BrokerRequest.ApplyMask -> "mask" to request.mask.toString()
                is BrokerRequest.Clear -> error("a clear is never stored")
            }
        return listOf("v1", subId, carrierId, mccMnc, kind, value, appliedAtMs).joinToString("\t")
    }

    fun matches(subId: Int, carrierId: Int, mccMnc: String): Boolean = this.subId == subId && this.carrierId == carrierId && this.mccMnc == mccMnc

    companion object {
        fun decode(text: String): StoredApply? {
            val p = text.trim().split("\t")
            if (p.size != 7 || p[0] != "v1") return null
            val sub = p[1].toIntOrNull() ?: return null
            val carrier = p[2].toIntOrNull() ?: return null
            if (!p[3].matches(Regex("\\d{5,6}"))) return null
            val args =
                when (p[4]) {
                    "preset" -> mapOf(BrokerContract.ARG_SUB to p[1], BrokerContract.ARG_PRESET to p[5])
                    "mask" -> mapOf(BrokerContract.ARG_SUB to p[1], BrokerContract.ARG_MASK to p[5])
                    else -> return null
                }
            val request = BrokerContract.parse(args) ?: return null
            val at = p[6].toLongOrNull() ?: return null
            return StoredApply(sub, carrier, p[3], request, at)
        }
    }
}

/** One line of the last-50 history: outcome and reason only, never a USSD reply (M5). */
data class ApplyEvent(val atMs: Long, val subId: Int, val outcome: String, val reason: String, val detail: String = "") {
    /** Four fields, or five when there is a detail (the helper's own words, one line). */
    fun encode(): String = "$atMs\t$subId\t$outcome\t$reason" + if (detail.isEmpty()) "" else "\t${clean(detail)}"

    companion object {
        const val KEEP = 50
        const val DETAIL_MAX = 200

        fun clean(text: String): String = text.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(DETAIL_MAX)

        fun decode(line: String): ApplyEvent? {
            val p = line.split("\t")
            if (p.size != 4 && p.size != 5) return null
            return ApplyEvent(p[0].toLongOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2], p[3], p.getOrElse(4) { "" })
        }
    }
}

/**
 * Masks identifiers in a shared report (T20): any run of 7 or more digits (IMSI, ICCID, IMEI,
 * phone numbers, with or without + and separators) and any balance-like amount after "KES"/"Ksh".
 * Pattern only: the report never makes a privileged read.
 */
object Masker {
    private val digits = Regex("\\+?\\d(?:[\\s-]?\\d){6,}")
    private val money = Regex("(?i)\\b(kes|ksh|kshs)\\.?\\s?[\\d,]+(?:\\.\\d+)?")

    fun mask(text: String): String = money.replace(digits.replace(text, "[hidden]"), "[amount hidden]")
}
