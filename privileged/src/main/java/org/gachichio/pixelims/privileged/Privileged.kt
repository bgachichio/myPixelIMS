package org.gachichio.pixelims.privileged

import android.app.Activity
import android.app.IInstrumentationWatcher
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.gachichio.pixelims.core.BrokerContract
import org.gachichio.pixelims.core.BrokerRequest
import org.gachichio.pixelims.core.SafetyNet
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku

/**
 * The app's only door to Shizuku (build sheet M3). Everything that can reach the shell grant
 * lives in this module; the rest of the app sees [ShizukuGate] and [IPrivilegedService] only.
 */
object ShizukuGate {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val TAG = "pims.Gate"
    private const val REQUEST_CODE = 7101
    private const val BIND_TIMEOUT_MS = 10_000L

    /**
     * SHA-256 of RikkaApps' Shizuku signing certificate. Read from Brian's installed Shizuku at
     * T0 (`apksigner verify --print-certs`) and pinned before release; scripts/sign-and-publish.sh
     * refuses to sign while it is empty. Advisory only: it proves the package, not the binder (M7 row 2).
     */
    const val SHIZUKU_CERT_SHA256 = ""

    enum class Status { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, CERT_MISMATCH, READY }

    @Volatile private var versionCode = 1

    @Volatile private var debuggable = false

    /** Call once from Application.onCreate: hidden-API exemptions and the UserService version. */
    fun init(appVersionCode: Int, isDebuggable: Boolean) {
        versionCode = appVersionCode
        debuggable = isDebuggable
        // Exactly 4 prefixes (T31).
        HiddenApiBypass.addHiddenApiExemptions(
            "Landroid/app/",
            "Landroid/os/ServiceManager",
            "Landroid/telephony/",
            "Lcom/android/internal/telephony/"
        )
    }

    fun status(context: Context): Status {
        val installed =
            try {
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        if (!installed) return Status.NOT_INSTALLED
        // Shizuku rethrows a dead binder as a RuntimeException; a server that dies mid-check is "not running".
        val granted =
            try {
                if (!Shizuku.pingBinder() || Shizuku.isPreV11()) return Status.NOT_RUNNING
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            } catch (e: RuntimeException) {
                Log.w(TAG, "Shizuku died during the status check", e)
                return Status.NOT_RUNNING
            }
        if (!granted) return Status.NO_PERMISSION
        if (SHIZUKU_CERT_SHA256.isNotEmpty() && normalise(certificateSha256(context)) != normalise(SHIZUKU_CERT_SHA256)) return Status.CERT_MISMATCH
        return Status.READY
    }

    @Volatile private var pending: Shizuku.OnRequestPermissionResultListener? = null

    /**
     * Shows Shizuku's own dialog. False when no dialog can show: Shizuku is not running, or the
     * user chose "Deny" with "don't ask again", which only Shizuku's app can undo. The caller then
     * opens Shizuku. One listener at a time, so repeated taps never stack callbacks.
     */
    fun requestPermission(onResult: (Boolean) -> Unit): Boolean = try {
        if (!Shizuku.pingBinder() || Shizuku.shouldShowRequestPermissionRationale()) {
            false
        } else {
            pending?.let { Shizuku.removeRequestPermissionResultListener(it) }
            val listener =
                object : Shizuku.OnRequestPermissionResultListener {
                    override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                        if (requestCode != REQUEST_CODE) return
                        Shizuku.removeRequestPermissionResultListener(this)
                        if (pending === this) pending = null
                        onResult(grantResult == PackageManager.PERMISSION_GRANTED)
                    }
                }
            pending = listener
            Shizuku.addRequestPermissionResultListener(listener)
            Shizuku.requestPermission(REQUEST_CODE)
            true
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "permission request failed", e)
        false
    }

    /** Calls [onChange] whenever Shizuku starts or stops, so the UI and the re-applier can react. */
    fun watch(onChange: () -> Unit) {
        Shizuku.addBinderReceivedListenerSticky { onChange() }
        Shizuku.addBinderDeadListener { onChange() }
    }

    /** apksigner prints lower case with no colons; About shows upper case with colons. Compare either. */
    private fun normalise(hex: String?): String = hex.orEmpty().replace(":", "").lowercase()

    fun certificateSha256(context: Context): String? = try {
        val info = context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES)
        info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()?.let { bytes ->
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * Binds the UserService for one check run and hands it to [block], then unbinds and removes
     * it. Blocking: call off the main thread. Null when Shizuku is not ready or the bind timed out.
     */
    fun <T> withService(context: Context, block: (IPrivilegedService) -> T): T? {
        if (status(context) != Status.READY) return null
        val latch = CountDownLatch(1)
        var service: IPrivilegedService? = null
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    if (binder != null && binder.pingBinder()) service = IPrivilegedService.Stub.asInterface(binder)
                    latch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    service = null
                }
            }
        val args =
            Shizuku
                .UserServiceArgs(ComponentName(context.packageName, PrivilegedService::class.java.name))
                .daemon(false)
                .processNameSuffix("privileged")
                .debuggable(debuggable)
                .version(versionCode)
        return try {
            Shizuku.bindUserService(args, connection)
            latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            service?.let(block)
        } catch (e: Exception) {
            Log.w(TAG, "UserService run failed", e)
            null
        } finally {
            try {
                Shizuku.unbindUserService(args, connection, true)
            } catch (e: Exception) {
                Log.w(TAG, "unbind failed", e)
            }
        }
    }
}

/** Runs one broker request at a time and waits for its result (from Pixel IMS `BrokerRunner`, GPL-3.0). */
object BrokerRunner {
    private val lock = Any()

    /** Null on success, else the broker's error code (see [BrokerInstrumentation] constants). Blocking. */
    fun run(service: IPrivilegedService, request: BrokerRequest): String? = synchronized(lock) {
        val latch = CountDownLatch(1)
        var error: String? = "no result from the broker"
        val watcher =
            object : IInstrumentationWatcher.Stub() {
                override fun instrumentationStatus(name: ComponentName?, resultCode: Int, results: Bundle?) = Unit

                override fun instrumentationFinished(name: ComponentName?, resultCode: Int, results: Bundle?) {
                    error =
                        if (resultCode == Activity.RESULT_OK) {
                            null
                        } else {
                            results?.getString(BrokerContract.RESULT_ERROR) ?: results?.getString("shortMsg") ?: "broker result $resultCode"
                        }
                    latch.countDown()
                }
            }
        val args = Bundle().apply { BrokerContract.encode(request).forEach { (k, v) -> putString(k, v) } }
        service.startBroker(args, watcher.asBinder())?.let { return it }
        if (!latch.await(SafetyNet.BROKER_MAX_MS + 5_000, TimeUnit.MILLISECONDS)) return "no result from the broker"
        error
    }

    fun isCallBlocked(error: String?): Boolean = error == BrokerInstrumentation.ERR_IN_CALL || error == BrokerInstrumentation.ERR_ECBM

    fun isRouteClosed(error: String?): Boolean = error?.startsWith("route closed") == true
}
