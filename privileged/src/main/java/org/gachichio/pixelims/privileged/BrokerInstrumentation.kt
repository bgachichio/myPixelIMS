package org.gachichio.pixelims.privileged

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.os.Bundle
import android.os.PersistableBundle
import android.os.ServiceManager
import android.telecom.TelecomManager
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import com.android.internal.telephony.ITelephony
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.atomic.AtomicBoolean
import org.gachichio.pixelims.core.BrokerContract
import org.gachichio.pixelims.core.SafetyNet

/**
 * The one place that writes carrier config (from Pixel IMS `BrokerInstrumentation`, GPL-3.0).
 *
 * Started by [PrivilegedService] with `INSTR_FLAG_NO_RESTART`, so it runs inside the already
 * running app process and the safety net survives. It adopts exactly 2 shell permissions
 * (uid-wide, for at most 10 s), refuses to write during a call or emergency callback mode,
 * clears this SIM's overrides, writes the allowlisted keys of one request (never persistent),
 * resets IMS on that SIM's slot and drops the identity. Upstream's
 * legacy delegate-identity fallback is deleted (M7 row 3).
 */
class BrokerInstrumentation : Instrumentation() {
    private var args: Bundle? = null
    private val done = AtomicBoolean(false)

    /** Set just before the first write: a failure before it changed nothing, so nothing needs undoing. */
    @Volatile private var touched = false

    @Volatile private var automation: UiAutomation? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        args = arguments
        start() // onStart runs on the instrumentation thread, off the app's main thread.
    }

    override fun onStart() {
        super.onStart()
        startWatchdog()
        val outcome =
            try {
                run(args)
            } catch (e: Exception) {
                Log.e(TAG, "broker failed", e)
                // Only a refusal that will happen again closes the route; anything else may pass.
                val cause = (e as? InvocationTargetException)?.targetException ?: e
                when (cause) {
                    is SecurityException, is NoSuchMethodException -> "route closed: ${cause.javaClass.simpleName}"
                    else -> "broker error: ${cause.javaClass.simpleName}"
                }
            } catch (e: LinkageError) {
                Log.e(TAG, "hidden API missing", e)
                "route closed: ${e.javaClass.simpleName}"
            } finally {
                dropIdentity()
            }
        complete(outcome)
    }

    /** Null on success, else an error code [BrokerRunner] maps to a reason. */
    private fun run(arguments: Bundle?): String? {
        val map = arguments?.keySet()?.associateWith { arguments.getString(it) } ?: return ERR_BAD_ARGS
        val request = BrokerContract.parse(map) ?: return ERR_BAD_ARGS
        val keys = BrokerContract.keysToWrite(request)
        val ctx = targetContext

        val ui = connectUiAutomation() ?: return "route closed: no UiAutomation"
        automation = ui
        ui.adoptShellPermissionIdentity(Manifest.permission.MODIFY_PHONE_STATE, READ_PRIVILEGED_PHONE_STATE)

        val subs = ctx.getSystemService(SubscriptionManager::class.java)
        if (subs.getActiveSubscriptionInfo(request.subId) == null) return ERR_SUB_INACTIVE
        val slot = SubscriptionManager.getSlotIndex(request.subId)
        if (slot < 0) return ERR_SUB_INACTIVE

        // A failed read is a refusal: no write without knowing there is no call and no ECBM (T39).
        if (ctx.getSystemService(TelecomManager::class.java).isInCall) return ERR_IN_CALL
        val tm = ctx.getSystemService(TelephonyManager::class.java).createForSubscriptionId(request.subId)
        val ecbm = TelephonyManager::class.java.getMethod("getEmergencyCallbackMode").invoke(tm) as Boolean
        if (ecbm) return ERR_ECBM

        val ccm = ctx.getSystemService(CarrierConfigManager::class.java)
        val override =
            CarrierConfigManager::class.java.getMethod(
                "overrideConfig",
                Int::class.javaPrimitiveType,
                PersistableBundle::class.java,
                Boolean::class.javaPrimitiveType
            )
        // overrideConfig merges, so every run clears this SIM first, then writes the request's keys.
        // After the watchdog has answered, a late thread writes nothing more (the app has moved on).
        if (done.get()) return ERR_TIMEOUT
        touched = true
        try {
            override.invoke(ccm, request.subId, null, false)
        } catch (e: InvocationTargetException) {
            // A permission refusal of the first write changed nothing, so there is nothing to undo.
            if (e.targetException is SecurityException) touched = false
            throw e
        }
        if (done.get()) return ERR_TIMEOUT
        if (keys.isNotEmpty()) override.invoke(ccm, request.subId, toBundle(keys), false)

        if (done.get()) return ERR_TIMEOUT
        // A call (an emergency call too) that began during the writes keeps its IMS: no reset under it.
        // The new values still land; the IMS check decides whether they registered.
        val ecbmNow = TelephonyManager::class.java.getMethod("getEmergencyCallbackMode").invoke(tm) as Boolean
        if (ctx.getSystemService(TelecomManager::class.java).isInCall || ecbmNow) {
            Log.w(TAG, "call began during the write: IMS reset skipped")
            return null
        }
        ITelephony.Stub.asInterface(ServiceManager.getService("phone")).resetIms(slot)
        Log.i(TAG, "wrote ${keys.size} keys on subId ${request.subId}")
        return null
    }

    private fun connectUiAutomation(): UiAutomation? {
        val flags = UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES or UiAutomation.FLAG_DONT_USE_ACCESSIBILITY
        repeat(UI_ATTEMPTS) {
            try {
                getUiAutomation(flags)?.let { return it }
            } catch (e: RuntimeException) {
                Log.w(TAG, "getUiAutomation failed", e)
            }
            Thread.sleep(UI_RETRY_MS)
        }
        return null
    }

    /** At 10 s a hung run loses its identity and finishes; the process (and the safety net) lives on. */
    private fun startWatchdog() {
        Thread({
            Thread.sleep(SafetyNet.BROKER_MAX_MS)
            if (!done.get()) {
                Log.e(TAG, "broker hung: dropping identity at 10 s")
                dropIdentity()
                complete(ERR_TIMEOUT)
            }
        }, "pims-broker-watchdog").apply { isDaemon = true }.start()
    }

    private fun dropIdentity() {
        try {
            automation?.dropShellPermissionIdentity()
        } catch (e: Exception) {
            Log.w(TAG, "dropShellPermissionIdentity failed", e)
        }
    }

    private fun complete(error: String?) {
        if (!done.compareAndSet(false, true)) return
        val results = Bundle()
        if (error == null) {
            finish(Activity.RESULT_OK, results)
        } else {
            results.putString(BrokerContract.RESULT_ERROR, error)
            // A hung run may still be inside a write, so a timeout always counts as touched.
            results.putBoolean(BrokerContract.RESULT_TOUCHED, touched || error == ERR_TIMEOUT)
            finish(Activity.RESULT_CANCELED, results)
        }
    }

    private fun toBundle(keys: Map<String, Any>): PersistableBundle = PersistableBundle().apply {
        keys.forEach { (k, v) ->
            when (v) {
                is Boolean -> putBoolean(k, v)
                is Int -> putInt(k, v)
                is IntArray -> putIntArray(k, v)
                else -> error("unsupported type for $k")
            }
        }
    }

    companion object {
        private const val TAG = "pims.Broker"
        private const val UI_ATTEMPTS = 5
        private const val UI_RETRY_MS = 500L
        private const val READ_PRIVILEGED_PHONE_STATE = "android.permission.READ_PRIVILEGED_PHONE_STATE"
        const val ERR_BAD_ARGS = "bad arguments"
        const val ERR_SUB_INACTIVE = "subscription not active"
        const val ERR_IN_CALL = "call active"
        const val ERR_ECBM = "emergency callback mode"
        const val ERR_TIMEOUT = "broker timed out"
    }
}
