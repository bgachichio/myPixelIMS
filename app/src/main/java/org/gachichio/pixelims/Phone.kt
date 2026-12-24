package org.gachichio.pixelims

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.CarrierConfigManager
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.gachichio.pixelims.core.BrokerContract
import org.gachichio.pixelims.core.Decisions
import org.gachichio.pixelims.core.Preset
import org.gachichio.pixelims.core.Presets
import org.gachichio.pixelims.core.StoredApply

/** A SIM as the app sees it: matched by subId + carrierId + MCC/MNC, never by ICCID (M5). */
data class SimInfo(val subId: Int, val slot: Int, val carrierId: Int, val mccMnc: String, val carrier: String, val embedded: Boolean) {
    val preset: Preset? get() = Presets.forNetwork(mccMnc)
    val checkCode: String? get() = Presets.checkCodeFor(mccMnc)

    fun matches(s: StoredApply) = s.matches(subId, carrierId, mccMnc)
}

/** Reads the phone with the app's own runtime permissions only; nothing here uses shell identity. */
object Phone {
    fun granted(context: Context, permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun canReadPhone(context: Context) = granted(context, Manifest.permission.READ_PHONE_STATE)

    fun canCall(context: Context) = granted(context, Manifest.permission.CALL_PHONE)

    @SuppressLint("MissingPermission")
    fun sims(context: Context): List<SimInfo> {
        if (!canReadPhone(context)) return emptyList()
        val sm = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        return sm.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }.map {
            SimInfo(
                subId = it.subscriptionId,
                slot = it.simSlotIndex,
                carrierId = it.carrierId,
                mccMnc = "${it.mccString.orEmpty()}${it.mncString.orEmpty()}",
                carrier = it.carrierName?.toString()?.takeIf { n -> n.isNotBlank() } ?: it.displayName?.toString().orEmpty(),
                embedded = it.isEmbedded
            )
        }
    }

    fun sim(context: Context, subId: Int): SimInfo? = sims(context).firstOrNull { it.subId == subId }

    /**
     * False in airplane mode or out of coverage. A check run there would fail for the radio's sake,
     * not the settings', and roll back a set that works (night-time airplane mode, a basement).
     */
    @SuppressLint("MissingPermission")
    fun inService(context: Context, subId: Int): Boolean {
        if (Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1) return false
        if (!canReadPhone(context)) return false
        val tm = context.getSystemService(TelephonyManager::class.java).createForSubscriptionId(subId)
        val voice = tm.getServiceState(TelephonyManager.INCLUDE_LOCATION_DATA_NONE)?.state
        return Decisions.inService(airplane = false, voiceInService = voice == ServiceState.STATE_IN_SERVICE, dataNetworkType = tm.dataNetworkType)
    }

    @SuppressLint("MissingPermission")
    fun inCall(context: Context): Boolean = canReadPhone(context) && context.getSystemService(TelecomManager::class.java).isInCall

    /** Live carrier config values, readable with READ_PHONE_STATE. */
    @SuppressLint("MissingPermission")
    fun liveConfig(context: Context, subId: Int, vararg keys: String) =
        if (!canReadPhone(context)) null else context.getSystemService(CarrierConfigManager::class.java)?.getConfigForSubId(subId, *keys)

    /** True when every key the stored request writes holds its value right now. */
    fun overridesLive(context: Context, stored: StoredApply): Boolean {
        val keys = BrokerContract.keysToWrite(stored.request)
        val live = liveConfig(context, stored.subId, *keys.keys.toTypedArray()) ?: return false
        return keys.all { (k, v) ->
            @Suppress("DEPRECATION")
            val now = live.get(k)
            if (v is IntArray && now is IntArray) v.contentEquals(now) else v == now
        }
    }

    private val ussdThread by lazy { HandlerThread("pims-ussd").apply { start() } }

    /**
     * Dials the network's free check code and reports only whether it answered (the reply text
     * is dropped at once, M5). Null when the app may not dial (CALL_PHONE denied).
     */
    @SuppressLint("MissingPermission")
    fun ussdAnswers(context: Context, subId: Int, code: String, timeoutMs: Long): Boolean? {
        if (!granted(context, Manifest.permission.CALL_PHONE)) return null
        if (timeoutMs <= 0) return false
        val latch = CountDownLatch(1)
        var answered = false
        val tm = context.getSystemService(TelephonyManager::class.java).createForSubscriptionId(subId)
        // Telephony can refuse the request outright (busy, a SIM change): that is "could not check", not "no answer".
        try {
            tm.sendUssdRequest(
                code,
                object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(telephonyManager: TelephonyManager, request: String, response: CharSequence) {
                        answered = true
                        latch.countDown()
                    }

                    override fun onReceiveUssdResponseFailed(telephonyManager: TelephonyManager, request: String, failureCode: Int) = latch.countDown()
                },
                Handler(ussdThread.looper)
            )
        } catch (e: RuntimeException) {
            Log.w("pims.Phone", "USSD request refused", e)
            return null
        }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        return answered
    }

    /** Known foreign carrier apps that can push their own config (T12); package visibility by name only. */
    val FOREIGN_CARRIER_APPS = listOf("com.verizon.mips.services", "com.verizon.obdm", "com.tmobile.pr.adapt", "com.tmobile.rsuapp")

    fun foreignCarrierApps(context: Context): List<String> = FOREIGN_CARRIER_APPS.filter {
        try {
            context.packageManager.getPackageInfo(it, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun wirelessDebuggingOn(context: Context): Boolean = Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
}
