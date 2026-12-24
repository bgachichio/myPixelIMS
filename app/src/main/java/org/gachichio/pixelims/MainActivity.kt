package org.gachichio.pixelims

import android.Manifest
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.core.net.toUri
import java.security.MessageDigest
import org.gachichio.pixelims.core.BrokerContract
import org.gachichio.pixelims.core.BrokerRequest
import org.gachichio.pixelims.privileged.ShizukuGate

sealed interface Route {
    data object Setup : Route

    data object Home : Route

    data class SimSettings(val subId: Int) : Route

    data object Health : Route

    data object Settings : Route

    data object Support : Route

    /** One word per route, so the back stack survives rotation, a theme switch and process death. */
    val key: String
        get() = when (this) {
            Setup -> "setup"
            Home -> "home"
            is SimSettings -> "sim:$subId"
            Health -> "health"
            Settings -> "settings"
            Support -> "support"
        }

    companion object {
        fun of(key: String): Route? = when {
            key.startsWith("sim:") -> key.removePrefix("sim:").toIntOrNull()?.let(::SimSettings)
            else -> listOf(Setup, Home, Health, Settings, Support).firstOrNull { it.key == key }
        }

        val StackSaver =
            listSaver<SnapshotStateList<Route>, String>(
                save = { stack -> stack.map { it.key } },
                restore = { keys -> keys.mapNotNull(::of).ifEmpty { listOf(Home) }.toMutableStateList() }
            )
    }
}

/** Settings the UI must redraw on: theme and text size (designer §12). */
object UiPrefs {
    var theme by mutableIntStateOf(0)
    var fontScale by mutableStateOf(1f)

    fun load() {
        theme = Store.theme
        fontScale = Store.fontScale
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        UiPrefs.load()
        // An overlay app cannot steer a tap onto Apply or Undo (M7 row 8, T28).
        window.decorView.filterTouchesWhenObscured = true
        // A partly covering overlay still gets touches through: hide other apps' overlays instead.
        window.setHideOverlayWindows(true)
        setContent {
            // System bar icons follow the in-app theme, not only the phone's (designer §12).
            val dark = UiPrefs.theme == 2 || (UiPrefs.theme == 0 && isSystemInDarkTheme())
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    SystemBarStyle.auto(NAV_LIGHT_SCRIM, NAV_DARK_SCRIM) { dark }
                )
                onDispose {}
            }
            PimsTheme(UiPrefs.theme, UiPrefs.fontScale) { AppRoot() }
        }
        holdFirstFrame()
        // After process death Android re-delivers the first intent; its tap was already handled.
        if (savedInstanceState == null) handle(intent)
    }

    private companion object {
        // The scrims enableEdgeToEdge() uses by default, for three-button navigation.
        val NAV_LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        val NAV_DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
        const val FIRST_FRAME_MAX_MS = 1_000L
    }

    /**
     * Keeps the system splash up until the first read lands, so Home never draws empty; never past
     * one second, so a slow binder (the phone process just after boot) cannot hold the app shut.
     */
    private fun holdFirstFrame() {
        if (Model.loaded) return
        val content = findViewById<View>(android.R.id.content)
        val until = SystemClock.uptimeMillis() + FIRST_FRAME_MAX_MS
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!Model.loaded && SystemClock.uptimeMillis() < until) return false
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
            }
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // A route failure may have been passing; let Brian try again on each visit.
        Model.markRouteClosed(false)
        Model.refreshAsync(this)
    }

    /**
     * "Tap to turn HD calls back on": the visible activity may start the foreground check. Only
     * through the non-exported ReapplyTap alias, which no other app can reach (an extra on the
     * exported launcher entry would be anyone's to send).
     */
    private fun handle(intent: Intent?) {
        // Reopened from Recents, the task replays the tap's intent: that is not a tap.
        val replayed = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (intent?.component?.className == Notifier.REAPPLY_TAP && !replayed) {
            intent.component = ComponentName(this, MainActivity::class.java)
            Notifier.cancelTapToRestore(this)
            startReapplyByTap(this)
        }
    }
}

/**
 * Starts a check run for [request] in the foreground service and shows the Applying screen at once.
 * "Undo all" and an all-off selection are a clear: that is an undo, with nothing to check or store.
 */
fun startApply(context: Context, request: BrokerRequest) {
    if (request is BrokerRequest.Clear) return startUndo(context, request.subId)
    Model.startRun(request.subId)
    VerifyService.start(context, VerifyService.ACTION_APPLY, BrokerContract.encode(request))
}

/** Undo now shows as Undoing at once, so a second tap has nothing to press. */
fun startUndo(context: Context, subId: Int) {
    Model.markClearing(subId, true)
    Model.refreshAsync(context)
    VerifyService.start(context, VerifyService.ACTION_UNDO, mapOf(BrokerContract.ARG_SUB to subId.toString()))
}

/**
 * The splash and window background follow the in-app theme too (they read the app's night mode,
 * not Compose): 0 auto, 1 light, 2 dark.
 */
fun applyNightMode(context: Context, theme: Int) {
    val mode =
        when (theme) {
            1 -> UiModeManager.MODE_NIGHT_NO
            2 -> UiModeManager.MODE_NIGHT_YES
            else -> UiModeManager.MODE_NIGHT_AUTO
        }
    context.getSystemService(UiModeManager::class.java).setApplicationNightMode(mode)
}

/** "Try undoing again": retries the owed clears without deleting a set kept for its re-apply. */
fun startRetryOwed(context: Context) {
    Model.sims.filter { it.status == SimStatus.OWED }.forEach { Model.markClearing(it.info.subId, true) }
    Model.refreshAsync(context)
    VerifyService.start(context, VerifyService.ACTION_RETRY_OWED)
}

fun startReapplyByTap(context: Context) = VerifyService.start(context, VerifyService.ACTION_REAPPLY, mapOf(VerifyService.ARG_TAP to "1"))

/** "Something failed": shows Undoing at once, as Undo does, so Home never shows the change as on. */
fun reportFailed(context: Context, subId: Int) {
    Model.markClearing(subId, true)
    Model.refreshAsync(context)
    VerifyService.start(context, VerifyService.ACTION_REPORT_FAILED, mapOf(BrokerContract.ARG_SUB to subId.toString()))
}

/** Opens [url] in whatever app handles it. False when none does (a lightning: link with no wallet installed). */
fun openUrl(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

fun toast(context: Context, @StringRes text: Int) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

fun copy(context: Context, label: String, text: String) =
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))

fun openAppSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
)

fun openShizuku(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(ShizukuGate.SHIZUKU_PACKAGE)
    if (launch != null) context.startActivity(launch) else openUrl(context, SHIZUKU_GET)
}

/** SHA-256 of this install's own signing certificate, shown in About "for updates" (M7 row 7). */
fun ownFingerprint(context: Context): String = context.packageManager
    .getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    .signingInfo
    ?.apkContentsSigners
    ?.firstOrNull()
    ?.toByteArray()
    ?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString(":") { b -> "%02X".format(b) } }
    .orEmpty()

// GitHub, not Play: the Play listing has lagged behind 13.6.0 (May 2025), the release that adds Android 16
// QPR1 support and starting without root on a trusted Wi-Fi network, which setup step 2 relies on.
const val SHIZUKU_GET = "https://github.com/RikkaApps/Shizuku/releases/latest"
const val REPO_URL = "https://github.com/bgachichio/myPixelIMS"
const val AUTHOR_URL = "https://x.com/b_gachichio"
const val PAYSTACK_URL = "https://paystack.shop/pay/gachichio"
const val LIGHTNING = "gachichio@walletofsatoshi.com"
const val BITCOIN = "bc1ptrd8ykgu046nkwjml4kvtke0vz6ga0cmhccmgkpspwuswrasjspqq6yfu6"

/** The permissions Setup step 4 asks for (F5-8). */
val RUNTIME_PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS)

@Composable
fun AppRoot() {
    val stack = rememberSaveable(saver = Route.StackSaver) { mutableStateListOf(if (Store.setupDone) Route.Home else Route.Setup) }
    // The permission dialog pauses the activity, so onResume already reads the answer.
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    fun go(r: Route) {
        when {
            r == Route.Home -> {
                stack.clear()
                stack.add(Route.Home)
            }

            stack.last() != r -> stack.add(r) // the drawer's current item is not stacked twice
        }
    }
    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }

    Screens(
        route = stack.last(),
        go = ::go,
        back = { if (stack.size > 1) stack.removeAt(stack.lastIndex) },
        askPermissions = { permissions.launch(RUNTIME_PERMISSIONS) },
        finishSetup = {
            Store.setupDone = true
            stack.clear()
            stack.add(Route.Home)
        }
    )
}
