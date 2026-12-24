package org.gachichio.pixelims.privileged

import android.app.IActivityManager
import android.app.IInstrumentationWatcher
import android.app.UiAutomationConnection
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.os.ServiceManager
import android.util.Log
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import org.gachichio.pixelims.core.BrokerContract
import org.gachichio.pixelims.core.SafetyNet

/**
 * Shizuku UserService (from Pixel IMS `PrivilegedService`, GPL-3.0). Shizuku runs it as the
 * shell uid with `daemon(false)`. It has 3 fixed methods and exits itself after 120 s whatever
 * happens, so a forgotten binding cannot leave shell code running (M3, T25).
 */
class PrivilegedService(private val context: Context) : IPrivilegedService.Stub() {
    init {
        Thread({
            Thread.sleep(SafetyNet.SERVICE_MAX_MS)
            Log.i(TAG, "Self-exit after ${SafetyNet.SERVICE_MAX_MS / 1000} s")
            exitProcess(0)
        }, "pims-self-exit").apply { isDaemon = true }.start()
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun startBroker(args: Bundle, watcher: IBinder?): String? {
        val map = args.keySet().associateWith { args.getString(it) }
        val request = BrokerContract.parse(map) ?: return BrokerInstrumentation.ERR_BAD_ARGS.also { Log.w(TAG, "startBroker: bad arguments") }
        // No SIM check here: this shell process has no telephony service manager on Android 17
        // (SubscriptionManager throws a NullPointerException), so the broker checks the SIM
        // itself, inside the app, before it writes anything (as-built D18).
        return try {
            val am = IActivityManager.Stub.asInterface(ServiceManager.getService(Context.ACTIVITY_SERVICE))
            // The connection lives in this shell process, so AMS lets the broker adopt shell permissions.
            val started =
                am.startInstrumentation(
                    ComponentName(context.packageName, BrokerInstrumentation::class.java.name),
                    null,
                    INSTR_FLAG_NO_RESTART,
                    Bundle().apply { BrokerContract.encode(request).forEach { (k, v) -> putString(k, v) } },
                    watcher?.let { IInstrumentationWatcher.Stub.asInterface(it) },
                    UiAutomationConnection(),
                    context.applicationInfo.uid / PER_USER_RANGE,
                    null
                )
            if (started) {
                Log.i(TAG, "broker started for subId ${request.subId}")
                null
            } else {
                Log.w(TAG, "startInstrumentation returned false")
                "startInstrumentation returned false"
            }
        } catch (e: Throwable) {
            Log.e(TAG, "startBroker failed", e)
            if (e is SecurityException || e is LinkageError) "route closed: ${e.javaClass.simpleName}" else "helper error: ${e.javaClass.simpleName}"
        }
    }

    /** By subId only; an inactive subId reads as not registered, never as another SIM's state. */
    override fun readImsState(subId: Int): Int {
        if (subId < 0) return IMS_UNKNOWN
        return try {
            val telephony = ServiceManager.getService(Context.TELEPHONY_SERVICE) ?: return IMS_UNKNOWN
            val proxy =
                Class
                    .forName("com.android.internal.telephony.ITelephony\$Stub")
                    .getMethod("asInterface", IBinder::class.java)
                    .invoke(null, telephony) ?: return IMS_UNKNOWN
            // By subId: a slot passed here reports the other SIM (Pixel IMS Moder.kt, F5-1).
            val registered =
                listOf("isImsRegisteredForSubscriber", "isImsRegistered").firstNotNullOfOrNull { name ->
                    proxy.javaClass.methods
                        .firstOrNull { it.name == name && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) }
                        ?.invoke(proxy, subId) as Boolean?
                }
            when (registered) {
                true -> 1
                false -> 0
                null -> IMS_UNKNOWN
            }
        } catch (e: Throwable) {
            Log.w(TAG, "readImsState failed", e)
            IMS_UNKNOWN
        }
    }

    override fun debugOff(): Boolean = try {
        val p = ProcessBuilder("/system/bin/settings", "put", "global", "adb_wifi_enabled", "0").start()
        if (p.waitFor(10, TimeUnit.SECONDS)) {
            p.exitValue() == 0
        } else {
            p.destroy()
            false
        }
    } catch (e: Exception) {
        Log.w(TAG, "debugOff failed", e)
        false
    }

    private companion object {
        const val TAG = "pims.UserService"
        const val INSTR_FLAG_NO_RESTART = 8 // ActivityManager.INSTR_FLAG_NO_RESTART, API 31+
        const val PER_USER_RANGE = 100_000 // UserHandle.PER_USER_RANGE
        const val IMS_UNKNOWN = -1
    }
}
