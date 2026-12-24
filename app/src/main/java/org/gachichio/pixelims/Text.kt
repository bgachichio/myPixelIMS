package org.gachichio.pixelims

import org.gachichio.pixelims.core.SafetyNet.Reason
import org.gachichio.pixelims.core.Toggle

/** Enum -> string resource, in one place. */
object Text {
    fun reason(r: Reason) = when (r) {
        Reason.IMS_NOT_REGISTERED -> R.string.reason_ims
        Reason.COULD_NOT_VERIFY -> R.string.reason_unknown
        Reason.USSD_FAILED -> R.string.reason_ussd
        Reason.DEADLINE -> R.string.reason_deadline
        Reason.BROKER_FAILED -> R.string.reason_broker
        Reason.STOPPED -> R.string.reason_stopped
        Reason.USER_REPORTED -> R.string.reason_user
        Reason.DAILY_CHECK_FAILED -> R.string.reason_daily
    }

    fun reasonOf(name: String) = Reason.entries.firstOrNull { it.name == name }?.let(::reason)

    fun toggle(t: Toggle) = when (t) {
        Toggle.VOLTE -> R.string.c_volte
        Toggle.VIDEO -> R.string.c_video
        Toggle.WIFI_CALLING -> R.string.c_wfc
        Toggle.USSD_CS -> R.string.c_ussd
    }

    fun toggleHint(t: Toggle) = when (t) {
        Toggle.VOLTE -> R.string.h_volte
        Toggle.VIDEO -> R.string.h_video
        Toggle.WIFI_CALLING -> R.string.h_wfc
        Toggle.USSD_CS -> R.string.h_ussd
    }

    fun blocked(b: Blocked) = when (b) {
        Blocked.SHIZUKU_MISSING -> R.string.b_missing to R.string.b_missing_a
        Blocked.SHIZUKU_STOPPED -> R.string.b_stopped to R.string.b_stopped_a
        Blocked.SHIZUKU_PERMISSION -> R.string.b_perm to R.string.b_perm_a
        Blocked.CERT_MISMATCH -> R.string.b_cert to R.string.b_cert_a
        Blocked.PHONE_PERMISSION -> R.string.b_phone to R.string.b_phone_a
        Blocked.CALL_PERMISSION -> R.string.b_call to R.string.b_phone_a
        Blocked.ROUTE_CLOSED -> R.string.b_route to R.string.b_route_a
        Blocked.IN_CALL -> R.string.b_incall to R.string.b_incall_a
        Blocked.CLEAR_OWED -> R.string.b_owed to R.string.b_owed_a
    }

    fun status(s: SimStatus) = when (s) {
        SimStatus.STOCK -> R.string.s_stock
        SimStatus.APPLYING -> R.string.s_applying
        SimStatus.ACTIVE -> R.string.s_active
        SimStatus.CHECKED -> R.string.s_checked
        SimStatus.ROLLED_BACK -> R.string.s_undone
        SimStatus.UNDOING -> R.string.s_undoing
        SimStatus.OWED -> R.string.s_owed
        SimStatus.WAITING -> R.string.s_waiting
    }
}
