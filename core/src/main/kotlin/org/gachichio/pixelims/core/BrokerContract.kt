package org.gachichio.pixelims.core

/**
 * What the broker may be asked to do (build sheet M7 row 1): a subId plus exactly one of a
 * preset id, a control mask or CLEAR. Never a key list. Arguments travel as strings (the
 * same type `am instrument -e` produces), and anything else aborts with 0 writes (T16).
 */
sealed interface BrokerRequest {
    val subId: Int

    data class ApplyPreset(override val subId: Int, val presetId: String) : BrokerRequest

    data class ApplyMask(override val subId: Int, val mask: Int) : BrokerRequest

    data class Clear(override val subId: Int) : BrokerRequest
}

object BrokerContract {
    const val ARG_SUB = "pims_sub"
    const val ARG_PRESET = "pims_preset"
    const val ARG_MASK = "pims_mask"
    const val ARG_CLEAR = "pims_clear"
    const val RESULT_ERROR = "pims_error"

    /** False in a failed result when the broker stopped before its first write: nothing changed. */
    const val RESULT_TOUCHED = "pims_touched"

    fun encode(r: BrokerRequest): Map<String, String> = when (r) {
        is BrokerRequest.ApplyPreset -> mapOf(ARG_SUB to r.subId.toString(), ARG_PRESET to r.presetId)
        is BrokerRequest.ApplyMask -> mapOf(ARG_SUB to r.subId.toString(), ARG_MASK to r.mask.toString())
        is BrokerRequest.Clear -> mapOf(ARG_SUB to r.subId.toString(), ARG_CLEAR to "1")
    }

    /** Null for anything [encode] could not have produced. */
    fun parse(args: Map<String, Any?>): BrokerRequest? {
        val raw = args[ARG_SUB] as? String
        // Canonical digits only ("3", never "03" or "+3"), as encode writes them.
        val sub = raw?.toIntOrNull()?.takeIf { it >= 0 && it.toString() == raw } ?: return null
        val rest = args.keys - ARG_SUB
        if (rest.size != 1) return null
        val value = args[rest.single()] as? String ?: return null
        return when (rest.single()) {
            ARG_PRESET -> Presets.byId(value)?.let { BrokerRequest.ApplyPreset(sub, it.id) }

            // An empty selection is a clear, never a mask that writes nothing and always reads as live.
            ARG_MASK ->
                value.toIntOrNull()?.takeIf { it != 0 && it.toString() == value && Controls.decode(it) != null }?.let { BrokerRequest.ApplyMask(sub, it) }

            ARG_CLEAR -> if (value == "1") BrokerRequest.Clear(sub) else null

            else -> null
        }
    }

    /** The selection a request applies, or null for [BrokerRequest.Clear]. */
    fun selection(r: BrokerRequest): Selection? = when (r) {
        is BrokerRequest.ApplyPreset -> Presets.byId(r.presetId)?.selection
        is BrokerRequest.ApplyMask -> Controls.decode(r.mask)
        is BrokerRequest.Clear -> null
    }

    /**
     * The keys the broker writes after its clear, already checked against the allowlist.
     * Empty map = clear only. Throws if the table ever produced a key the allowlist refuses.
     */
    fun keysToWrite(r: BrokerRequest): Map<String, Any> {
        val keys = selection(r)?.let(Controls::keys) ?: emptyMap()
        val rejected = Allowlist.rejectAll(keys)
        require(rejected.isEmpty()) { rejected.joinToString() }
        return keys
    }
}
