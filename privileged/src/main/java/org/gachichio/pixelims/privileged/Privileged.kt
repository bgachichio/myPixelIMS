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
    private const val BIND_TRIES = 2
    private const val GONE_WAIT_MS = 3_000L
    private const val GONE_POLL_MS = 50L
    private const val SETTLE_MS = 300L
    private const val ROOT_UID = 0
    private const val SHELL_UID = 2000

    /**
     * SHA-256 of RikkaApps' Shizuku signing certificate. Read from Brian's installed Shizuku at
     * T0 (`apksigner verify --print-certs`) and pinned before release; scripts/sign-and-publish.sh
     * refuses to sign while it is empty. Advisory only: it proves the package, not the binder (M7 row 2).
     */
    const val SHIZUKU_CERT_SHA256 = "268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30"

    enum class Status { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, CERT_MISMATCH, READY }

    @Volatile private var versionCode = 1

    @Volatile private var debuggable = false

    /** Call once from Application.onCreate: hidden-API exemptions and the UserService version. */
    fun init(appVersionCode: Int, isDebuggable: Boolean) {
        versionCode = appVersionCode
        debuggable = isDebuggable
        // Exactly 4 prefixes (T31). In this process the only hidden android.app class is the watcher stub;
        // IActivityManager and UiAutomationConnection run in the Shizuku helper, which needs no exemption.
        HiddenApiBypass.addHiddenApiExemptions(
            "Landroid/app/IInstrumentationWatcher",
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
                // A server running as anything but root or shell is not the Shizuku the app was built for.
                // -1: not known yet (attach still in flight, or no permission); only a known wrong uid counts.
                val uid = Shizuku.getUid()
                if (uid >= 0 && uid != ROOT_UID && uid != SHELL_UID) return Status.CERT_MISMATCH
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

    /** Why the last [withService] returned null, for the log, the history and the report. */
    @Volatile var lastFailure: String? = null
        private set

    /**
     * Binds the UserService for one check run and hands it to [block], then unbinds and removes
     * it. Blocking: call off the main thread. Null when Shizuku is not ready or the helper never
     * answered; [lastFailure] says which. Unbinding waits until the old helper has exited, so a
     * bind straight after (a rollback's clear) gets a fresh helper instead of losing its answer.
     */
    fun <T> withService(context: Context, block: (IPrivilegedService) -> T): T? {
        repeat(BIND_TRIES) { attempt ->
            // Checked before every try: a Shizuku that died during the first wait is not tried again.
            val status = status(context)
            if (status != Status.READY) return fail("Shizuku is $status")
            when (val bound = bindOnce(context, block)) {
                is Bound.Done -> {
                    lastFailure = null
                    return bound.value
                }

                is Bound.Failed -> return fail(bound.why)

                Bound.TimedOut -> {
                    Log.w(TAG, "helper did not answer within ${BIND_TIMEOUT_MS / 1000} s (try ${attempt + 1} of $BIND_TRIES)")
                    // The silent helper's binder never arrived, so give Shizuku time to drop it before the next bind (D19).
                    if (attempt < BIND_TRIES - 1) Thread.sleep(GONE_WAIT_MS)
                }
            }
        }
        return fail("the helper did not answer within ${BIND_TIMEOUT_MS / 1000} s, twice")
    }

    private fun fail(why: String): Nothing? {
        Log.w(TAG, "no helper: $why")
        lastFailure = why
        return null
    }

    private sealed interface Bound<out T> {
        data class Done<T>(val value: T) : Bound<T>

        data class Failed(val why: String) : Bound<Nothing>

        data object TimedOut : Bound<Nothing>
    }

    private fun <T> bindOnce(context: Context, block: (IPrivilegedService) -> T): Bound<T> {
        val latch = CountDownLatch(1)
        var service: IPrivilegedService? = null
        var binder: IBinder? = null
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, b: IBinder?) {
                    if (b != null && b.pingBinder()) {
                        binder = b
                        service = IPrivilegedService.Stub.asInterface(b)
                    } else {
                        Log.w(TAG, "helper connected with a dead binder")
                    }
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
            if (!latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return Bound.TimedOut
            val svc = service ?: return Bound.Failed("the helper connected but was not usable")
            // The app's own check code is not Shizuku: its failures get their own words.
            try {
                Bound.Done(block(svc))
            } catch (e: Exception) {
                Log.w(TAG, "check run failed", e)
                Bound.Failed("the check failed: ${e.javaClass.simpleName}")
            } catch (e: LinkageError) {
                // A hidden class Android 17 no longer lets the app reach (the watcher stub): a closed route, not a crash.
                Log.e(TAG, "hidden API missing", e)
                Bound.Failed("route closed: ${e.javaClass.simpleName}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "UserService run failed", e)
            Bound.Failed("Shizuku refused the helper: ${e.javaClass.simpleName}")
        } finally {
            try {
                Shizuku.unbindUserService(args, connection, true)
            } catch (e: Exception) {
                Log.w(TAG, "unbind failed", e)
            }
            awaitGone(binder)
        }
    }

    /** Waits (at most 3 s) until the removed helper's binder is dead, then lets Shizuku settle. */
    private fun awaitGone(binder: IBinder?) {
        if (binder == null) return
        val until = System.currentTimeMillis() + GONE_WAIT_MS
        while (binder.isBinderAlive && System.currentTimeMillis() < until) Thread.sleep(GONE_POLL_MS)
        if (binder.isBinderAlive) Log.w(TAG, "helper still alive ${GONE_WAIT_MS / 1000} s after removal") else Thread.sleep(SETTLE_MS)
    }
}

/**
 * One broker run: [error] is null on success, else the broker's error code (see [BrokerInstrumentation]).
 * [touched] is false only when the run failed before its first write, so there is nothing to undo.
 */
data class BrokerResult(val error: String?, val touched: Boolean)

/**
 * The broker's result arrives here, called only by the framework's Stub.onTransact. A named class so
 * proguard-rules.pro can keep it by name: R8 cannot see the hidden superclass, so a rule on
 * "extends" matches nothing, and checks.sh asserts the method survives in the release APK.
 */
class BrokerWatcher : IInstrumentationWatcher.Stub() {
    val latch = CountDownLatch(1)

    @Volatile var result = BrokerResult(BrokerRunner.NO_RESULT, true)
        private set

    override fun instrumentationStatus(name: ComponentName?, resultCode: Int, results: Bundle?) = Unit

    override fun instrumentationFinished(name: ComponentName?, resultCode: Int, results: Bundle?) {
        result =
            if (resultCode == Activity.RESULT_OK) {
                BrokerResult(null, true)
            } else {
                BrokerResult(
                    results?.getString(BrokerContract.RESULT_ERROR) ?: results?.getString("shortMsg") ?: "broker result $resultCode",
                    results?.getBoolean(BrokerContract.RESULT_TOUCHED, true) ?: true
                )
            }
        latch.countDown()
    }
}

/** Runs one broker request and waits for its result (from Pixel IMS `BrokerRunner`, GPL-3.0). */
object BrokerRunner {
    /** Blocking; callers are on the engine's single worker, so runs never overlap. */
    fun run(service: IPrivilegedService, request: BrokerRequest): BrokerResult {
        val watcher = BrokerWatcher()
        val args = Bundle().apply { BrokerContract.encode(request).forEach { (k, v) -> putString(k, v) } }
        // The helper refuses before the broker even starts, so nothing was written.
        service.startBroker(args, watcher.asBinder())?.let { return BrokerResult(it, false) }
        if (!watcher.latch.await(SafetyNet.BROKER_MAX_MS + 5_000, TimeUnit.MILLISECONDS)) return BrokerResult(BrokerRunner.NO_RESULT, true)
        return watcher.result
    }

    const val NO_RESULT = "no result from the broker"

    fun isCallBlocked(error: String?): Boolean = error == BrokerInstrumentation.ERR_IN_CALL || error == BrokerInstrumentation.ERR_ECBM

    /** A failure that says nothing about the request: a call, emergency callback mode, a hang or a lost result. */
    fun isTransient(error: String?): Boolean = isCallBlocked(error) || error == BrokerInstrumentation.ERR_TIMEOUT || error == NO_RESULT

    fun isRouteClosed(error: String?): Boolean = error?.startsWith("route closed") == true
}
