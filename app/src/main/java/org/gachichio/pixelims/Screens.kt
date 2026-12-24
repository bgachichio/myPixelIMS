@file:OptIn(ExperimentalMaterial3Api::class)

package org.gachichio.pixelims

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import android.telephony.CarrierConfigManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gachichio.pixelims.core.Allowlist
import org.gachichio.pixelims.core.ApplyEvent
import org.gachichio.pixelims.core.BrokerContract
import org.gachichio.pixelims.core.BrokerRequest
import org.gachichio.pixelims.core.Controls
import org.gachichio.pixelims.core.FiveG
import org.gachichio.pixelims.core.Masker
import org.gachichio.pixelims.core.Outcome
import org.gachichio.pixelims.core.SafetyNet
import org.gachichio.pixelims.core.Selection
import org.gachichio.pixelims.core.Toggle
import org.gachichio.pixelims.privileged.ShizukuGate

// ---------------------------------------------------------------------------------------------
// Router
// ---------------------------------------------------------------------------------------------

@Composable
fun Screens(route: Route, go: (Route) -> Unit, back: () -> Unit, askPermissions: () -> Unit, finishSetup: () -> Unit) {
    val context = LocalContext.current
    val run = Model.run
    val undone = Model.undone
    // The leaving screen keeps drawing its last state while it fades, instead of going blank.
    val held = remember { Held() }
    run?.let { held.run = it }
    undone?.let { held.undone = it }
    val key: Any =
        when {
            // Wherever the check was started from, its screen and then its reason show at once.
            run != null && route != Route.Setup -> "run"

            undone != null && route != Route.Setup -> "undone"

            else -> route
        }
    // Home's chosen SIM lives here, not in Home, so it survives every trip away and back; a run
    // brings Home back on the SIM it ran on.
    var homeSim by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(run?.subId) { run?.subId?.let { homeSim = it } }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Back closes an open drawer first, instead of leaving the screen behind it.
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    // The run and Undone screens sit over the route stack: Back must not pop it unseen (or close the app).
    // On Undone, Back is OK; on a running check it does nothing, the check carries on.
    BackHandler(enabled = key == "undone") {
        Store.dismissUndone()
        Model.refreshAsync(context)
    }
    BackHandler(enabled = key == "run") {}
    var review by rememberSaveable(stateSaver = RequestSaver) { mutableStateOf<BrokerRequest?>(null) }

    ModalNavigationDrawer(
        drawerState = drawer,
        // No drawer over a check or its result: its items would change the route hidden underneath.
        gesturesEnabled = key is Route && route != Route.Setup,
        drawerContent = {
            ModalDrawerSheet {
                // It scrolls: in landscape its items would otherwise be squeezed to nothing.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.statusBarsPadding().padding(top = 16.dp))
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(24.dp, 8.dp))

                    val ctx = LocalContext.current

                    @Composable
                    fun Item(label: String, r: Route?, onClick: () -> Unit = { r?.let { go(it) } }) = NavigationDrawerItem(
                        label = { Text(label) },
                        selected = r != null && route == r,
                        onClick = {
                            scope.launch { drawer.close() }
                            onClick()
                        },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    Item(stringResource(R.string.nav_home), Route.Home)
                    Model.sims.forEach { s -> Item(stringResource(R.string.nav_sim, simName(s.info)), Route.SimSettings(s.info.subId)) }
                    Item(stringResource(R.string.nav_health), Route.Health)
                    Item(stringResource(R.string.nav_settings), Route.Settings)
                    Item(stringResource(R.string.nav_support), Route.Support)
                    Item(stringResource(R.string.nav_github), null) { openUrl(ctx, REPO_URL) }
                    SignOff(Modifier.padding(24.dp).navigationBarsPadding())
                }
            }
        }
    ) {
        AnimatedContent(
            targetState = key,
            // Both screens are part-faded mid-change; this keeps the window colour (the phone's
            // theme, not the in-app one) from showing through when the two differ.
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            transitionSpec = {
                // Deeper screens come in from the right; going back, the shallower one from the left.
                val dir = if (depth(targetState) >= depth(initialState)) 1 else -1
                (
                    fadeIn(tween(Motion.SCREEN_MS, easing = Motion.decelerate)) +
                        slideInHorizontally(tween(Motion.SCREEN_MS, easing = Motion.decelerate)) { dir * it / 10 }
                    ) togetherWith
                    (
                        fadeOut(tween(Motion.SCREEN_MS / 2)) +
                            slideOutHorizontally(tween(Motion.SCREEN_MS, easing = Motion.standard)) { -dir * it / 20 }
                        )
            },
            label = "screen"
        ) { k ->
            val menu: () -> Unit = { scope.launch { drawer.open() } }
            when (k) {
                "run" -> (Model.run ?: held.run)?.let { ApplyingScreen(it) }
                "undone" -> (Model.undone ?: held.undone)?.let { UndoneScreen(it.subId, it.reason) }
                Route.Setup -> SetupScreen(askPermissions, finishSetup)
                Route.Home -> HomeScreen(menu, go, homeSim, { homeSim = it }) { review = it }
                is Route.SimSettings -> SimSettingsScreen(k.subId, back) { review = it }
                Route.Health -> HealthScreen(back)
                Route.Settings -> SettingsScreen(back)
                Route.Support -> SupportScreen(back)
            }
        }
    }
    review?.let { r -> ReviewSheet(r, onDismiss = { review = null }) }
}

/** The open review sheet, kept as the broker's own arguments, so rotation does not drop it. */
private val RequestSaver =
    Saver<BrokerRequest?, String>(
        save = { r -> r?.let { BrokerContract.encode(it).entries.joinToString("&") { (k, v) -> "$k=$v" } } },
        restore = { s -> BrokerContract.parse(s.split("&").associate { it.substringBefore("=") to it.substringAfter("=") }) }
    )

/** The last run and rollback shown, kept outside state: written during composition, read on exit. */
private class Held {
    var run: RunState? = null
    var undone: ApplyEvent? = null
}

/**
 * A bottom sheet is its own window, so the activity's filterTouchesWhenObscured does not reach it.
 * This sets it on the sheet's window too: an overlay app cannot steer a tap onto Apply (M7 row 8, T28).
 */
@Composable
private fun FilterObscuredTouches() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.filterTouchesWhenObscured = true
        view.rootView.filterTouchesWhenObscured = true
        onDispose { }
    }
}

private fun depth(key: Any): Int = when (key) {
    Route.Setup, Route.Home -> 0
    "run", "undone" -> 2
    else -> 1
}

// ---------------------------------------------------------------------------------------------
// Building blocks
// ---------------------------------------------------------------------------------------------

@Composable
private fun Page(
    title: String,
    onMenu: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    bottom: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Top for the status bar; sides for the camera cut-out and a side navigation bar in landscape.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                onBack != null -> IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.a_back)) }
                onMenu != null -> IconButton(onClick = onMenu) { Icon(painterResource(R.drawable.ic_menu), stringResource(R.string.a_menu)) }
                else -> Spacer(Modifier.width(16.dp))
            }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
            onSettings?.let { IconButton(onClick = it) { Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.nav_settings)) } }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = {
                content()
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        )
        bottom?.let { Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) { it() } }
            ?: Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun Card(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    val inner: @Composable () -> Unit = { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content) }
    // Surface's own onClick clips the ripple to the rounded corners; a clickable modifier drew it square.
    if (onClick != null) {
        Surface(onClick = onClick, shape = shape, color = color, modifier = modifier.fillMaxWidth().semantics { role = Role.Button }, content = inner)
    } else {
        Surface(shape = shape, color = color, modifier = modifier.fillMaxWidth(), content = inner)
    }
}

/** Android's own haptic ticks, the ones Pixel's Settings uses; silent when the phone's touch feedback is off. */
private fun View.buzz(kind: Int) {
    performHapticFeedback(kind)
}

@Composable
private fun Tag(text: String, fg: Color, bg: Color) {
    Text(
        text,
        color = fg,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

@Composable
private fun statusColours(s: SimStatus): Pair<Color, Color> {
    val t = LocalTones.current
    val c = MaterialTheme.colorScheme
    return when (s) {
        SimStatus.CHECKED -> t.teal to c.primaryContainer
        SimStatus.ACTIVE, SimStatus.APPLYING, SimStatus.UNDOING, SimStatus.WAITING -> t.amber to t.amberC
        SimStatus.ROLLED_BACK, SimStatus.OWED -> t.coral to t.coralC
        SimStatus.STOCK -> c.onSurfaceVariant to c.surfaceContainerHighest
    }
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = align,
    modifier = modifier
)

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Section(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(top = 12.dp, start = 4.dp).semantics { heading() }
)

@Composable
private fun Primary(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(text) }

@Composable
fun SignOff(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Text(
        stringResource(R.string.signoff),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        // 16 + 16 dp around a 16 sp line: a 48 dp touch target.
        modifier = modifier.fillMaxWidth().clickable(role = Role.Button) { openUrl(ctx, AUTHOR_URL) }.padding(horizontal = 8.dp, vertical = 16.dp)
    )
}

/** The status ring: one arc for progress, one quiet pulse on success (motion table). */
@Composable
private fun Ring(progress: Float, colour: Color, pulse: Boolean, center: @Composable () -> Unit) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val sweep by animateFloatAsState(progress, tween(600, easing = Motion.decelerate), label = "ring")
    val arc by animateColorAsState(colour, tween(600, easing = Motion.decelerate), label = "ringColour")
    // A short landscape screen keeps the headline and steps in view.
    val ring = if (LocalConfiguration.current.screenHeightDp < 480) 112.dp else 168.dp
    val scale = remember { Animatable(1f) }
    // Once, at the moment it passes: not again on every return to Home (motion table: "500 ms, once").
    var was by remember { mutableStateOf(pulse) }
    LaunchedEffect(pulse) {
        if (pulse && !was) {
            scale.animateTo(1.06f, tween(180, easing = Motion.standard))
            scale.animateTo(1f, tween(320, easing = Motion.decelerate))
        }
        was = pulse
    }
    // Read in the draw phase, so the pulse redraws one layer instead of recomposing every frame.
    Box(
        Modifier.size(ring).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 10.dp.toPx()
            drawCircle(track, style = Stroke(w))
            drawArc(arc, -90f, 360f * sweep, false, style = Stroke(w, cap = StrokeCap.Round))
        }
        center()
    }
}

// ---------------------------------------------------------------------------------------------
// Setup: four steps, once (mock-up screen 1)
// ---------------------------------------------------------------------------------------------

@Composable
private fun SetupScreen(askPermissions: () -> Unit, finish: () -> Unit) {
    val ctx = LocalContext.current
    val shizuku = Model.shizuku
    val installed = shizuku != ShizukuGate.Status.NOT_INSTALLED
    val running = installed && shizuku != ShizukuGate.Status.NOT_RUNNING
    val allowed = shizuku == ShizukuGate.Status.READY || shizuku == ShizukuGate.Status.CERT_MISMATCH
    val perms = RUNTIME_PERMISSIONS.all { it in Model.granted }
    var asked by rememberSaveable { mutableStateOf(false) }
    Page(stringResource(R.string.app_name), bottom = {
        Primary(stringResource(R.string.setup_done), enabled = allowed && perms, onClick = finish)
    }) {
        Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 8.dp))
        Body(stringResource(R.string.setup_sub))
        SetupStep(1, stringResource(R.string.setup_1), stringResource(R.string.setup_1_h), installed, stringResource(R.string.b_missing_a)) {
            openUrl(ctx, SHIZUKU_GET)
        }
        SetupStep(2, stringResource(R.string.setup_2), stringResource(R.string.setup_2_h), running, stringResource(R.string.b_stopped_a)) { openShizuku(ctx) }
        SetupStep(3, stringResource(R.string.setup_3), stringResource(R.string.setup_3_h), allowed, stringResource(R.string.b_perm_a)) {
            askShizuku(ctx)
        }
        SetupStep(4, stringResource(R.string.setup_4), stringResource(R.string.setup_4_h), perms, stringResource(R.string.setup_4_a)) {
            // Once Android stops showing the dialog (denied twice), only app settings can grant it.
            val activity = ctx as? Activity
            val missing = RUNTIME_PERMISSIONS.filterNot { it in Model.granted }
            if (asked && activity != null && missing.none { activity.shouldShowRequestPermissionRationale(it) }) {
                openAppSettings(ctx)
            } else {
                asked = true
                askPermissions()
            }
        }
        // Read with the rest on each return to the app, so the button goes once it is granted.
        if (perms && !Model.fullScreenOk) {
            TextButton(onClick = {
                try {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${ctx.packageName}".toUri()))
                } catch (_: ActivityNotFoundException) {
                    openAppSettings(ctx)
                }
            }) { Text(stringResource(R.string.setup_fsi)) }
        }
        Card(color = MaterialTheme.colorScheme.surfaceContainer) {
            Body(stringResource(R.string.setup_promise))
        }
    }
}

@Composable
private fun SetupStep(n: Int, title: String, hint: String, done: Boolean, action: String, onAction: () -> Unit) {
    val c = MaterialTheme.colorScheme
    BadgeRow(title, hint, if (done) c.primary else c.surfaceContainerHighest, top = true, below = {
        if (!done) TextButton(onClick = onAction, modifier = Modifier.padding(top = 2.dp)) { Text(action) }
    }) {
        if (done) Mark(R.drawable.ic_check, stringResource(R.string.a_done), c.onPrimary) else Text("$n", fontFamily = FontFamily.Monospace)
    }
}

/** One row of a list: a round badge, then a title over a hint (setup, applying and health). */
@Composable
private fun BadgeRow(
    title: String,
    hint: String,
    bg: Color,
    size: Dp = 32.dp,
    top: Boolean = false,
    state: String? = null,
    below: @Composable () -> Unit = {},
    badge: @Composable () -> Unit
) {
    Card {
        // [state] is read out with the row ("In progress", "Needs attention"), so it never rests on colour alone.
        val said = if (state == null) Modifier else Modifier.semantics(mergeDescendants = true) { stateDescription = state }
        Row(said, verticalAlignment = if (top) Alignment.Top else Alignment.CenterVertically) {
            Box(Modifier.size(size).background(bg, CircleShape), contentAlignment = Alignment.Center) { badge() }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Title(title)
                Body(hint)
                below()
            }
        }
    }
}

@Composable
private fun Mark(icon: Int, label: String?, tint: Color, size: Dp = 18.dp) = Icon(painterResource(icon), label, tint = tint, modifier = Modifier.size(size))

/** The centred top of Home, Applying and Undone: the ring, then the headline. */
@Composable
private fun Hero(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content)

@Composable
private fun Headline(text: String, top: Dp = 10.dp, live: Boolean = false) = Text(
    text,
    style = MaterialTheme.typography.headlineLarge,
    textAlign = TextAlign.Center,
    // [live]: TalkBack reads each change without a touch (the Applying screen's progress and result).
    modifier = Modifier.padding(top = top).then(if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
)

/** A bottom sheet with the app's padding; [guard] refuses taps through an overlay (T28). */
@Composable
private fun Sheet(onDismiss: () -> Unit, guard: Boolean = false, scroll: Boolean = false, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // A button closes the sheet with its slide-down, the same as a swipe, then dismisses it. While it
    // slides, its buttons take no more taps, so a double tap cannot report or undo twice.
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch { state.hide() }.invokeOnCompletion { onDismiss() }
        }
    }
    val inert =
        if (!closing) {
            Modifier
        } else {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
            }
        }
    // The sheet is its own window, which drops the in-app text size: carry it over.
    val density = LocalDensity.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        if (guard) FilterObscuredTouches()
        CompositionLocalProvider(LocalDensity provides density) {
            Column(
                Modifier
                    .padding(horizontal = 24.dp)
                    .navigationBarsPadding()
                    .then(inert)
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) { content(close) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Home (mock-up screen 2), with the Blocked card (F5-8)
// ---------------------------------------------------------------------------------------------

@Composable
private fun HomeScreen(menu: () -> Unit, go: (Route) -> Unit, current: Int, select: (Int) -> Unit, review: (BrokerRequest) -> Unit) {
    val ctx = LocalContext.current
    val sims = Model.sims
    val sim = sims.firstOrNull { it.info.subId == current } ?: sims.firstOrNull()
    var callCheck by rememberSaveable { mutableStateOf(false) }
    val blocked = Model.blocked(ctx)

    Page(stringResource(R.string.app_name), onMenu = menu, onSettings = { go(Route.Settings) }) {
        if (sims.size > 1) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                sims.forEachIndexed { i, s ->
                    SegmentedButton(
                        selected = s == sim,
                        onClick = { select(s.info.subId) },
                        shape = SegmentedButtonDefaults.itemShape(i, sims.size)
                    ) { Text(simName(s.info), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        if (sim == null) {
            Card {
                Title(stringResource(R.string.home_no_sim))
                Body(stringResource(R.string.home_no_sim_h))
            }
        } else {
            val (fg, bg) = statusColours(sim.status)
            Hero {
                val progress =
                    when (sim.status) {
                        SimStatus.CHECKED -> 1f
                        SimStatus.ACTIVE -> 0.75f
                        SimStatus.OWED -> 0.25f
                        else -> 0f
                    }
                key(sim.info.subId) {
                    Ring(progress, fg, pulse = sim.status == SimStatus.CHECKED) {
                        Icon(painterResource(R.drawable.ic_call), null, tint = fg, modifier = Modifier.size(44.dp))
                    }
                }
                Spacer(Modifier.padding(top = 12.dp))
                // Where the headline already says the status, the tag would repeat it: say it once.
                val saidByHeadline = setOf(SimStatus.OWED, SimStatus.UNDOING, SimStatus.CHECKED, SimStatus.WAITING)
                if (sim.status !in saidByHeadline) Tag(stringResource(Text.status(sim.status)), fg, bg)
                Headline(
                    stringResource(
                        when (sim.status) {
                            SimStatus.ACTIVE, SimStatus.CHECKED -> R.string.home_on
                            SimStatus.OWED -> R.string.s_owed
                            SimStatus.WAITING -> R.string.home_waiting
                            SimStatus.UNDOING -> R.string.s_undoing
                            else -> R.string.home_off
                        }
                    ),
                    live = true
                )
                Body(
                    stringResource(
                        when (sim.status) {
                            SimStatus.ACTIVE -> R.string.home_on_active
                            SimStatus.CHECKED -> R.string.home_on_checked
                            SimStatus.OWED -> R.string.home_owed_h
                            SimStatus.WAITING -> R.string.home_waiting_h
                            SimStatus.UNDOING -> R.string.u_undoing_h
                            else -> R.string.home_off_h
                        }
                    ),
                    Modifier.padding(top = 4.dp),
                    TextAlign.Center
                )
            }
            // The SIM on screen that owes a clear already says so, with its own button: no second card.
            blocked?.takeUnless { it == Blocked.CLEAR_OWED && sim.status == SimStatus.OWED }?.let { BlockedCard(it) }
            val preset = sim.info.preset
            when (sim.status) {
                SimStatus.STOCK ->
                    if (preset != null) {
                        Primary(stringResource(R.string.home_apply, preset.carrier), enabled = blocked == null) {
                            review(BrokerRequest.ApplyPreset(sim.info.subId, preset.id))
                        }
                    } else {
                        Primary(stringResource(R.string.home_choose), enabled = blocked == null) { go(Route.SimSettings(sim.info.subId)) }
                    }

                SimStatus.ACTIVE -> Primary(stringResource(R.string.home_check)) { callCheck = true }

                SimStatus.WAITING -> Primary(stringResource(R.string.home_turn_back), enabled = blocked == null) { startReapplyByTap(ctx) }

                // The clear is owed: try it again as soon as Shizuku is back, instead of only a restart.
                // With Shizuku stopped, the same button opens Shizuku first.
                SimStatus.OWED -> Primary(stringResource(R.string.home_retry_undo), enabled = !Model.inCall) { retryOwedUndo(ctx) }

                SimStatus.CHECKED ->
                    OutlinedButton(onClick = { go(Route.SimSettings(sim.info.subId)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(stringResource(R.string.home_change))
                    }

                else -> Unit
            }
            if (sim.status == SimStatus.ACTIVE || sim.status == SimStatus.CHECKED) {
                // Undo only ever goes back to stock, so a closed route or missing calling access never blocks it.
                val undoOk = blocked == null || blocked == Blocked.ROUTE_CLOSED || blocked == Blocked.CALL_PERMISSION
                // Through the review sheet, as in SIM settings: one mis-tap never drops a checked set.
                TextButton(onClick = { review(BrokerRequest.Clear(sim.info.subId)) }, enabled = undoOk, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.home_undo))
                }
            }
        }
        Section(stringResource(R.string.home_sims))
        sims.forEach { s ->
            val (fg, bg) = statusColours(s.status)
            Card(onClick = { go(Route.SimSettings(s.info.subId)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Title(stringResource(R.string.home_sim_row, s.info.carrier, if (s.info.embedded) "eSIM" else "SIM ${s.info.slot + 1}"))
                        Body(
                            s.info.preset?.let { p -> stringResource(R.string.home_preset_ready, features(p.selection)) }
                                ?: stringResource(R.string.home_no_preset)
                        )
                    }
                    Tag(stringResource(Text.status(s.status)), fg, bg)
                }
            }
        }
        TextButton(onClick = { go(Route.Health) }, modifier = Modifier.fillMaxWidth()) {
            val todo = healthTodo()
            Text(if (todo == 0) stringResource(R.string.home_health_ok) else stringResource(R.string.home_health_todo, todo))
        }
        SignOff()
    }
    if (callCheck && sim != null) CallCheckSheet(sim.info.subId) { callCheck = false }
}

/** A preset's features for Home's ready line; the USSD check is not a feature. */
@Composable
private fun features(s: Selection): String = plainWords(s.copy(toggles = s.toggles - Toggle.USSD_CS)).joinToString(", ")

/** Shizuku's dialog, or Shizuku itself when the dialog cannot show (denied for good, or stopped). */
private fun askShizuku(ctx: Context) {
    if (!ShizukuGate.requestPermission { Model.refreshAsync(ctx) }) openShizuku(ctx)
}

private fun blockedAction(ctx: Context, b: Blocked) {
    when (b) {
        Blocked.SHIZUKU_MISSING -> openUrl(ctx, SHIZUKU_GET)
        Blocked.SHIZUKU_STOPPED -> openShizuku(ctx)
        Blocked.SHIZUKU_PERMISSION -> askShizuku(ctx)
        Blocked.PHONE_PERMISSION, Blocked.CALL_PERMISSION -> openAppSettings(ctx)
        Blocked.CERT_MISMATCH -> openUrl(ctx, "$REPO_URL/issues")
        Blocked.ROUTE_CLOSED -> openUrl(ctx, "$REPO_URL/releases")
        Blocked.IN_CALL -> Model.refreshAsync(ctx)
        Blocked.CLEAR_OWED -> retryOwedUndo(ctx)
    }
}

/** Why Apply cannot run, with the one action that fixes it (Home and SIM settings). */
@Composable
private fun BlockedCard(b: Blocked) {
    val ctx = LocalContext.current
    val (t, a) = Text.blocked(b)
    Card(color = LocalTones.current.coralC) {
        Text(stringResource(t), style = MaterialTheme.typography.titleMedium, color = LocalTones.current.coral)
        // Coral on the coral card: primary there falls below 4.5:1 in the light theme.
        TextButton(onClick = { blockedAction(ctx, b) }) { Text(stringResource(a), color = LocalTones.current.coral) }
    }
}

/** A SIM's name; when two SIMs share a carrier, with its slot, so neither can be mistaken. */
@Composable
private fun simName(info: SimInfo): String {
    val twin = Model.sims.count { it.info.carrier == info.carrier } > 1
    return if (!twin) info.carrier else stringResource(R.string.home_sim_row, info.carrier, if (info.embedded) "eSIM" else "SIM ${info.slot + 1}")
}

/** The owed card's button: try the undo again when Shizuku is up, otherwise open Shizuku first. */
private fun retryOwedUndo(ctx: Context) {
    if (Model.shizuku != ShizukuGate.Status.READY) return openShizuku(ctx)
    startRetryOwed(ctx)
}

private fun healthTodo(): Int {
    val active = Model.sims.count { it.status == SimStatus.ACTIVE }
    return active + (if (Model.debugOn) 1 else 0) + Model.foreignApps.size + (if (Model.alertsOn) 0 else 1)
}

// ---------------------------------------------------------------------------------------------
// Review sheet: generated from the same table the broker uses (S4-9)
// ---------------------------------------------------------------------------------------------

@Composable
private fun ReviewSheet(request: BrokerRequest, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val sim = Model.sims.firstOrNull { it.info.subId == request.subId }?.info
    if (sim == null) {
        // Before the first read (after the process was killed) there are no SIMs yet: wait, don't drop it.
        if (Model.loaded) LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val selection = BrokerContract.selection(request)
    val keys = BrokerContract.keysToWrite(request)
    val live by produceState<PersistableBundle?>(null, request) {
        value = withContext(Dispatchers.IO) { Phone.liveConfig(ctx, request.subId, *keys.keys.toTypedArray()) }
    }
    val view = LocalView.current
    var technical by rememberSaveable { mutableStateOf(false) }
    Sheet(onDismiss, guard = true, scroll = true) { close ->
        val title =
            if (selection == null) {
                stringResource(R.string.r_clear_title, sim.carrier)
            } else {
                pluralStringResource(R.plurals.r_title, keys.size, keys.size, sim.carrier)
            }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Body(stringResource(R.string.r_sub, sim.mccMnc.take(3) + "-" + sim.mccMnc.drop(3)))
        if (selection == null) {
            Body(stringResource(R.string.r_clear_h))
        } else {
            Section(stringResource(R.string.r_on_after))
            plainWords(selection).forEach { name ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_check), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        // Every key that is written stays one tap away, generated from the broker's own table (S4-9).
        if (keys.isNotEmpty()) {
            TextButton(onClick = { technical = !technical }) {
                Text(stringResource(if (technical) R.string.r_tech_hide else R.string.r_tech_show))
            }
        }
        if (technical) {
            keys.forEach { (k, v) ->
                @Suppress("DEPRECATION")
                val before = live?.get(k)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(k, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    Text("${show(before)} → ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(show(v), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        val code = sim.checkCode
        Card(color = MaterialTheme.colorScheme.surfaceContainer) {
            Body(if (code != null) stringResource(R.string.r_ussd, code) else stringResource(R.string.r_no_ussd))
            Body(stringResource(R.string.r_not_written))
            Body(stringResource(R.string.r_112))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            OutlinedButton(onClick = close, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = {
                    view.buzz(HapticFeedbackConstants.CONFIRM)
                    startApply(ctx, request)
                    close()
                },
                // Never over a run or an undo already going (one in the background included). Blocked stops
                // an Apply, never an undo (Home's rule: a closed route or no call access never blocks undo).
                enabled = Model.run == null && Model.sims.none { it.status == SimStatus.UNDOING } && (selection == null || Model.blocked(ctx) == null),
                modifier = Modifier.weight(1f).heightIn(min = 52.dp)
            ) { Text(if (selection == null) stringResource(R.string.r_clear) else stringResource(R.string.r_apply)) }
        }
    }
}

/** The controls a selection leaves on, in the words the SIM settings screen uses. */
@Composable
private fun plainWords(s: Selection): List<String> = Toggle.entries.filter { it in s.toggles }.map { stringResource(Text.toggle(it)) } +
    listOfNotNull(if (s.fiveG != FiveG.CARRIER_DEFAULT) stringResource(R.string.c_5g) else null)

private fun show(v: Any?): String = when (v) {
    null -> "-"
    is IntArray -> v.joinToString(",", "[", "]")
    is Boolean -> if (v) "on" else "off"
    else -> v.toString()
}

// ---------------------------------------------------------------------------------------------
// Applying (screen 4): 90 s for steps 1 to 3, then Brian's own check with no timer
// ---------------------------------------------------------------------------------------------

@Composable
private fun ApplyingScreen(run: RunState) {
    val ctx = LocalContext.current
    val sim = Model.sims.firstOrNull { it.info.subId == run.subId }?.info

    fun remaining() = (Motion.DEADLINE_S - ((android.os.SystemClock.elapsedRealtime() - run.startedAt) / 1000).toInt()).coerceAtLeast(0)
    // Refused before its first write: nothing changed, and the clock has nothing left to count.
    val unwritten = run.finished == null && run.write == StepState.FAILED && run.note != null
    var left by remember(run.startedAt) { mutableIntStateOf(remaining()) }
    LaunchedEffect(run.startedAt, run.finished, unwritten) {
        while (run.finished == null && !unwritten && left > 0) {
            left = remaining()
            delay(1_000)
        }
    }
    val passed = run.finished == SafetyNet.Verdict.Pass
    val failed = run.finished is SafetyNet.Verdict.Fail || unwritten
    // A re-apply nobody started passes without asking for anything: no "Your turn", no buzz.
    val yourTurn = passed && !run.auto
    val view = LocalView.current
    var seen by remember(run.startedAt) { mutableStateOf(run.finished) }
    LaunchedEffect(run.finished) {
        if (run.finished != seen && !run.auto) view.buzz(if (passed) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
        seen = run.finished
    }
    val done = listOf(run.write, run.register, run.ussd).count { it == StepState.PASSED || it == StepState.SKIPPED }
    val tones = LocalTones.current
    Page(stringResource(R.string.app_name), bottom = {
        when {
            passed && run.auto -> Unit

            passed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The new state lands first, then the run screen goes: Home never shows a stale frame.
                Primary(stringResource(R.string.a_all_worked)) {
                    Store.setChecked(run.subId)
                    Model.refreshAsync(ctx) { Model.clearRun(run.startedAt) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = {
                            Model.clearRun(run.startedAt)
                            reportFailed(ctx, run.subId)
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.a_failed), textAlign = TextAlign.Center) }
                    TextButton(onClick = { Model.clearRun(run.startedAt) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.a_later))
                    }
                }
            }

            // Clear, then read: the read must not see the run, or Home stays on Applying.
            unwritten -> Primary(stringResource(R.string.ok)) {
                Model.clearRun(run.startedAt)
                Model.refreshAsync(ctx)
            }

            // A failed check is being put back to stock; the Undone screen follows when it lands.
            failed -> Primary(stringResource(R.string.ok)) { Model.refreshAsync(ctx) { Model.clearRun(run.startedAt) } }

            // Past the deadline with no result (the engine is busy or failed): never leave Brian stuck here.
            left == 0 -> Primary(stringResource(R.string.ok)) { Model.refreshAsync(ctx) { Model.clearRun(run.startedAt) } }

            else -> Unit
        }
    }) {
        Hero {
            Ring(
                if (passed) 0.75f else done / 4f,
                when {
                    passed -> MaterialTheme.colorScheme.primary
                    failed -> tones.coral
                    else -> tones.amber
                },
                pulse = passed
            ) {
                Text(
                    if (passed || failed) "$done/4" else "%d:%02d".format(left / 60, left % 60),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            Headline(
                stringResource(
                    when {
                        yourTurn -> R.string.ap_your_turn
                        passed -> R.string.ap_back_on
                        unwritten -> R.string.ap_nothing
                        failed -> R.string.ap_undoing
                        else -> R.string.ap_title
                    }
                ),
                top = 12.dp,
                live = true
            )
            Body(
                when {
                    yourTurn -> stringResource(R.string.ap_passed_h)
                    passed -> stringResource(R.string.ap_back_on_h)
                    unwritten -> stringResource(R.string.ap_nothing_h)
                    failed -> stringResource(R.string.ap_undoing_h)
                    else -> pluralStringResource(R.plurals.ap_sub, Motion.DEADLINE_S, Motion.DEADLINE_S)
                },
                align = TextAlign.Center
            )
        }
        Step(1, stringResource(R.string.ap_1), stringResource(R.string.ap_1_h), run.write)
        Step(2, stringResource(R.string.ap_2), stringResource(R.string.ap_2_h), run.register)
        Step(
            3,
            stringResource(R.string.ap_3),
            sim?.checkCode?.let { stringResource(R.string.ap_3_h, it) } ?: stringResource(R.string.ap_3_skip),
            run.ussd
        )
        Step(4, stringResource(R.string.ap_your_turn), stringResource(R.string.ap_4_h), if (passed) StepState.RUNNING else StepState.WAITING)
        run.note?.let { Card(color = tones.coralC) { Body(brokerNote(it)) } }
    }
}

@Composable
private fun brokerNote(code: String): String = stringResource(
    when (code) {
        org.gachichio.pixelims.privileged.BrokerInstrumentation.ERR_IN_CALL -> R.string.note_in_call
        org.gachichio.pixelims.privileged.BrokerInstrumentation.ERR_ECBM -> R.string.note_ecbm
        else -> if (code.startsWith("route closed")) R.string.note_route else R.string.note_failed
    }
)

@Composable
private fun Step(n: Int, title: String, hint: String, state: StepState) {
    val c = MaterialTheme.colorScheme
    val tones = LocalTones.current
    val (bg, fg) =
        when (state) {
            StepState.PASSED, StepState.SKIPPED -> c.primary to c.onPrimary
            StepState.FAILED -> tones.coral to c.surface
            StepState.RUNNING -> tones.amberC to tones.amber
            StepState.WAITING -> c.surfaceContainerHighest to c.onSurfaceVariant
        }
    val said =
        stringResource(
            when (state) {
                StepState.PASSED, StepState.SKIPPED -> R.string.a_done
                StepState.FAILED -> R.string.a_failed_step
                StepState.RUNNING -> R.string.a_running
                StepState.WAITING -> R.string.a_waiting
            }
        )
    BadgeRow(title, hint, bg, state = said) {
        when (state) {
            // The row says its state (above), so the mark itself stays silent.
            StepState.PASSED, StepState.SKIPPED -> Mark(R.drawable.ic_check, null, fg)

            StepState.FAILED -> Mark(R.drawable.ic_close, null, fg)

            else -> Text("$n", color = fg, fontFamily = FontFamily.Monospace)
        }
    }
}

/** Step 4 from Home: the same three answers as on the Applying screen. */
@Composable
private fun CallCheckSheet(subId: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    Sheet(onDismiss, guard = true) { close ->
        Text(stringResource(R.string.ap_your_turn), style = MaterialTheme.typography.headlineSmall)
        Body(stringResource(R.string.ap_your_turn_h))
        Primary(stringResource(R.string.a_all_worked)) {
            Store.setChecked(subId)
            Model.refreshAsync(ctx)
            close()
        }
        OutlinedButton(
            onClick = {
                reportFailed(ctx, subId)
                close()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text(stringResource(R.string.a_failed)) }
        TextButton(onClick = close, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) { Text(stringResource(R.string.a_later)) }
    }
}

// ---------------------------------------------------------------------------------------------
// Undone (screen 6)
// ---------------------------------------------------------------------------------------------

@Composable
private fun UndoneScreen(subId: Int, reason: String) {
    val ctx = LocalContext.current
    val tones = LocalTones.current
    val sim = Model.sims.firstOrNull { it.info.subId == subId }
    val carrier = sim?.info?.carrier.orEmpty()
    // "Back to stock" only once the clear has landed: while it runs, or if it could not, say so.
    val (title, sub) =
        when (sim?.status) {
            SimStatus.UNDOING -> R.string.s_undoing to R.string.u_undoing_h
            SimStatus.OWED -> R.string.s_owed to R.string.home_owed_h
            else -> R.string.u_title to R.string.u_sub
        }
    Page(stringResource(R.string.app_name), bottom = {
        Primary(stringResource(R.string.ok)) {
            Store.dismissUndone()
            Model.refreshAsync(ctx)
        }
    }) {
        Hero {
            Ring(1f, tones.coral, pulse = false) { Icon(painterResource(R.drawable.ic_back), null, tint = tones.coral, modifier = Modifier.size(44.dp)) }
            Spacer(Modifier.padding(top = 12.dp))
            // While undoing or owed, the headline says so: no tag repeating it.
            if (sim?.status != SimStatus.UNDOING && sim?.status != SimStatus.OWED) Tag(stringResource(R.string.s_undone), tones.coral, tones.coralC)
            Headline(stringResource(title), live = true)
            Body(stringResource(sub), Modifier.padding(top = 4.dp), TextAlign.Center)
        }
        Card {
            Title(stringResource(R.string.u_why))
            Body(Text.reasonOf(reason)?.let { stringResource(it) } ?: reason)
            Body(carrier)
        }
        Card {
            Title(stringResource(R.string.u_next))
            Body(stringResource(R.string.u_next_h))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// SIM settings (screen 7): 5 controls on one card; video waits for 4G calling
// ---------------------------------------------------------------------------------------------

private val CALLING = listOf(Toggle.VOLTE, Toggle.VIDEO, Toggle.WIFI_CALLING)

/** Turning a parent off turns its dependants off with it. */
private fun normalise(s: Selection): Selection {
    var t = s.toggles
    repeat(Toggle.entries.size) { t = t.filter { Controls.parentOn(it, s.copy(toggles = t)) }.toSet() }
    return s.copy(toggles = t)
}

@Composable
private fun SimSettingsScreen(subId: Int, back: () -> Unit, review: (BrokerRequest) -> Unit) {
    val ctx = LocalContext.current
    val sim = Model.sims.firstOrNull { it.info.subId == subId }?.info
    if (sim == null) {
        Page(stringResource(R.string.sim_none_title), onBack = back) { Body(stringResource(R.string.home_no_sim_h)) }
        return
    }
    val stored = remember(subId, Model.sims) { Store.stored(subId)?.takeIf { sim.matches(it) } }
    val initial = stored?.let { BrokerContract.selection(it.request) } ?: Selection(emptySet())
    val preset = sim.preset
    var sel by rememberSaveable(subId, initial, stateSaver = SelectionSaver) { mutableStateOf(initial) }
    val changed = sel != initial
    val lockedUssd = preset != null

    Page(stringResource(R.string.sim_title, simName(sim)), onBack = back, bottom = {
        AnimatedVisibility(changed, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.inverseSurface) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val n = Toggle.entries.count { (it in sel.toggles) != (it in initial.toggles) } + if (sel.fiveG != initial.fiveG) 1 else 0
                    Text(
                        stringResource(R.string.sim_changed, n),
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            review(if (sel.isEmpty) BrokerRequest.Clear(subId) else BrokerRequest.ApplyMask(subId, Controls.encode(sel)))
                        },
                        enabled = Model.blocked(ctx) == null,
                        // On the inverse bar the default disabled colours vanish: these stay visible.
                        colors =
                            ButtonDefaults.buttonColors(
                                disabledContainerColor = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.12f),
                                disabledContentColor = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.6f)
                            ),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) { Text(stringResource(R.string.sim_review)) }
                }
            }
        }
    }) {
        Body(
            preset?.let { stringResource(R.string.sim_preset, it.carrier) } ?: stringResource(R.string.sim_no_preset)
        )
        Model.blocked(ctx)?.let { BlockedCard(it) }
        if (preset != null && sel != preset.selection) {
            FilledTonalButton(onClick = { sel = preset.selection }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sim_use_preset)) }
        }
        Section(stringResource(R.string.sim_main))
        Card {
            CALLING.forEach { t ->
                ToggleRow(t, sel, locked = false) { on ->
                    sel = normalise(
                        sel.copy(toggles = if (on) sel.toggles + t else sel.toggles - t).let { s ->
                            if (t == Toggle.VOLTE && on && lockedUssd) s.copy(toggles = s.toggles + Toggle.USSD_CS) else s
                        }
                    )
                }
            }
            SwitchRow(stringResource(R.string.c_5g), stringResource(R.string.h_5g), on = sel.fiveG == FiveG.NSA, enabled = true) { on ->
                sel = sel.copy(fiveG = if (on) FiveG.NSA else FiveG.CARRIER_DEFAULT)
            }
            ToggleRow(Toggle.USSD_CS, sel, locked = lockedUssd && Toggle.VOLTE in sel.toggles) { on ->
                sel = sel.copy(toggles = if (on) sel.toggles + Toggle.USSD_CS else sel.toggles - Toggle.USSD_CS)
            }
        }
        if (stored != null) {
            TextButton(onClick = { review(BrokerRequest.Clear(subId)) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sim_undo_all)) }
        }
    }
}

/** The SIM-settings draft as its control mask, so rotation or a theme switch keeps unsaved edits. */
private val SelectionSaver = Saver<Selection, Int>(save = { Controls.encode(it) }, restore = { Controls.decode(it) })

@Composable
private fun ToggleRow(t: Toggle, sel: Selection, locked: Boolean, onChange: (Boolean) -> Unit) {
    val enabled = !locked && Controls.parentOn(t, sel)
    SwitchRow(
        stringResource(Text.toggle(t)),
        stringResource(if (locked) R.string.h_locked else Text.toggleHint(t)),
        on = t in sel.toggles,
        enabled = enabled,
        dimmed = !enabled && !locked,
        onChange = onChange
    )
}

/** One switch with its title and hint; the whole row is the touch target. */
@Composable
private fun SwitchRow(title: String, hint: String, on: Boolean, enabled: Boolean, dimmed: Boolean = false, onChange: (Boolean) -> Unit) {
    val view = LocalView.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            // toggleable, not clickable: TalkBack then says "on" or "off" for the whole row.
            .toggleable(value = on, enabled = enabled, role = Role.Switch) {
                view.buzz(if (on) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.TOGGLE_ON)
                onChange(it)
            }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            Body(hint)
        }
        Switch(checked = on, onCheckedChange = null, enabled = enabled)
    }
}

// ---------------------------------------------------------------------------------------------
// Health (screen 8): what was checked, and what is not tested
// ---------------------------------------------------------------------------------------------

@Composable
private fun HealthScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    var preview by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            val text = preview
            preview = null
            if (uri != null && text != null) {
                scope.launch {
                    // A full disk or a provider that refuses says so, instead of crashing or saying nothing.
                    val saved =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } != null
                            }.getOrDefault(false)
                        }
                    toast(ctx, if (saved) R.string.he_saved else R.string.he_save_failed)
                }
            }
        }
    val events = Model.events
    val sims = Model.sims
    Page(stringResource(R.string.nav_health), onBack = back) {
        Section(stringResource(R.string.he_checked))
        sims.forEach { s ->
            // A later rollback or undo ends what an earlier pass said.
            val last = Outcome.lastCheck(events, s.info.subId)
            val passed = Outcome.passed(last)
            val at = last?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.atMs)) }
            HealthRow(
                stringResource(R.string.he_ims, s.info.carrier),
                when {
                    at == null -> stringResource(R.string.he_never)
                    passed -> stringResource(R.string.he_last, at)
                    else -> stringResource(R.string.he_ended, at)
                },
                // An undo Brian asked for is neutral; a rollback is not.
                ok =
                    when {
                        passed -> true
                        last?.outcome == Outcome.UNDONE -> null
                        else -> false
                    }
            )
        }
        sims.filter { it.status == SimStatus.ACTIVE }.forEach {
            HealthRow(stringResource(R.string.he_call_check, it.info.carrier), stringResource(R.string.he_call_check_h), ok = false)
        }
        // The rollback alert and the owed alarm are how the app tells Brian it acted: say when they cannot reach him.
        HealthRow(
            stringResource(R.string.he_alerts),
            stringResource(if (Model.alertsOn) R.string.he_alerts_on else R.string.he_alerts_off),
            ok = Model.alertsOn
        )
        HealthRow(
            stringResource(R.string.he_debug),
            stringResource(if (Model.debugOn) R.string.he_debug_on else R.string.he_debug_off),
            ok = !Model.debugOn
        )
        val foreign = Model.foreignApps
        HealthRow(
            stringResource(R.string.he_foreign),
            if (foreign.isEmpty()) stringResource(R.string.he_foreign_none) else stringResource(R.string.he_foreign_some, foreign.joinToString()),
            ok = foreign.isEmpty()
        )
        HealthRow(
            stringResource(R.string.he_reapply),
            stringResource(if (Store.reapply) R.string.he_reapply_on else R.string.he_debug_off),
            ok = if (Store.reapply) true else null
        )

        Section(stringResource(R.string.he_not_tested))
        sims.forEach { s ->
            var read by remember(s.info.subId, events) { mutableStateOf(false) }
            val cfg by produceState<PersistableBundle?>(null, s.info.subId, events) {
                value =
                    withContext(Dispatchers.IO) {
                        Phone.liveConfig(
                            ctx,
                            s.info.subId,
                            CarrierConfigManager.KEY_CARRIER_USE_IMS_FIRST_FOR_EMERGENCY_BOOL,
                            CarrierConfigManager.ImsSms.KEY_SMS_OVER_IMS_SUPPORTED_BOOL
                        )
                    }
                read = true
            }
            val imsFirst = cfg?.getBoolean(CarrierConfigManager.KEY_CARRIER_USE_IMS_FIRST_FOR_EMERGENCY_BOOL)
            val smsIms = cfg?.getBoolean(CarrierConfigManager.ImsSms.KEY_SMS_OVER_IMS_SUPPORTED_BOOL)
            HealthRow(
                stringResource(R.string.he_112, s.info.carrier),
                stringResource(
                    when (imsFirst) {
                        null -> if (read) R.string.he_unread else R.string.he_reading
                        true -> R.string.he_112_ims
                        false -> R.string.he_112_cs
                    }
                ),
                ok = null
            )
            HealthRow(
                stringResource(R.string.he_sms, s.info.carrier),
                stringResource(
                    when (smsIms) {
                        null -> if (read) R.string.he_unread else R.string.he_reading
                        true -> R.string.he_sms_ims
                        false -> R.string.he_sms_cs
                    }
                ),
                ok = null
            )
        }
        HealthRow(stringResource(R.string.he_rcs), stringResource(R.string.he_rcs_h), ok = null)
        OutlinedButton(
            onClick = { scope.launch { preview = withContext(Dispatchers.IO) { report(ctx) } } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Text(stringResource(R.string.he_report))
        }
    }
    preview?.let { text ->
        Sheet({ preview = null }, scroll = true) {
            Text(stringResource(R.string.he_preview), style = MaterialTheme.typography.headlineSmall)
            Body(stringResource(R.string.he_preview_h))
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Text(
                    text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(12.dp).heightIn(max = 320.dp).verticalScroll(rememberScrollState())
                )
            }
            Primary(stringResource(R.string.he_save)) { save.launch("mypixelims-report.txt") }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
    }
}

@Composable
private fun HealthRow(title: String, hint: String, ok: Boolean?) {
    val c = MaterialTheme.colorScheme
    val (bg, icon) =
        when (ok) {
            true -> c.primary to R.drawable.ic_check
            false -> LocalTones.current.amber to R.drawable.ic_warn
            null -> c.surfaceContainerHighest to R.drawable.ic_info
        }
    val said =
        stringResource(
            when (ok) {
                true -> R.string.ok
                false -> R.string.a_attention
                null -> R.string.a_info
            }
        )
    BadgeRow(title, hint, bg, size = 28.dp, state = said) { Mark(icon, null, if (ok == null) c.onSurfaceVariant else c.surface, 16.dp) }
}

/** The diagnostics report: app-side reads only, masked by pattern, previewed before it is saved (T20). */
private fun report(ctx: Context): String {
    val b = StringBuilder()
    b.appendLine("myPixelIMS ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    b.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), patch ${Build.VERSION.SECURITY_PATCH}, ${Build.MODEL}")
    b.appendLine("Shizuku: ${Model.shizuku}")
    Model.sims.forEach { s ->
        b.appendLine("SIM slot ${s.info.slot + 1}: ${s.info.carrier} ${s.info.mccMnc} ${s.status}")
        val live = Phone.liveConfig(ctx, s.info.subId, *Allowlist.KEYS.keys.toTypedArray())
        Allowlist.KEYS.keys.forEach { k ->
            @Suppress("DEPRECATION")
            b.appendLine("  $k = ${show(live?.get(k))}")
        }
    }
    Store.lastHelperProblem?.let { b.appendLine("Last helper problem: $it") }
    b.appendLine("History (outcome, reason, detail):")
    Model.events.takeLast(20).forEach {
        val detail = if (it.detail.isEmpty()) "" else ", ${it.detail}"
        b.appendLine("  ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.atMs))} sub ${it.subId}: ${it.outcome}, ${it.reason}$detail")
    }
    return Masker.mask(b.toString())
}

// ---------------------------------------------------------------------------------------------
// Settings (screen 9) and Support (screen 10)
// ---------------------------------------------------------------------------------------------

@Composable
private fun SettingsScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    var reapply by remember { mutableStateOf(Store.reapply) }
    Page(stringResource(R.string.nav_settings), onBack = back) {
        Section(stringResource(R.string.st_look))
        Card {
            Title(stringResource(R.string.st_theme))
            val themes = listOf(R.string.st_auto, R.string.st_light, R.string.st_dark)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                themes.forEachIndexed { i, label ->
                    SegmentedButton(selected = UiPrefs.theme == i, onClick = {
                        Store.theme = i
                        UiPrefs.theme = i
                        applyNightMode(ctx, i)
                    }, shape = SegmentedButtonDefaults.itemShape(i, themes.size)) { Text(stringResource(label)) }
                }
            }
            Title(stringResource(R.string.st_text))
            val scales = listOf(0.9375f, 1f, 1.125f, 1.25f)
            val names = listOf(R.string.st_text_s, R.string.st_text_m, R.string.st_text_l, R.string.st_text_xl)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                scales.forEachIndexed { i, f ->
                    // The sample "A" is visual only; TalkBack reads the size's name.
                    val name = stringResource(names[i])
                    SegmentedButton(
                        selected = UiPrefs.fontScale == f,
                        onClick = {
                            Store.fontScale = f
                            UiPrefs.fontScale = f
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, scales.size),
                        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = name }
                    ) { Text("A", fontSize = (12 + i * 3).sp, modifier = Modifier.clearAndSetSemantics {}) }
                }
            }
        }
        Section(stringResource(R.string.st_behaviour))
        Card {
            SwitchRow(stringResource(R.string.he_reapply), stringResource(R.string.st_reapply_h), on = reapply, enabled = true) { on ->
                reapply = on
                Store.reapply = on
            }
        }
        Section(stringResource(R.string.st_about))
        Card {
            Body(stringResource(R.string.st_version, BuildConfig.VERSION_NAME))
            Body(stringResource(R.string.st_fingerprint))
            val fingerprint by produceState("", ctx) { value = withContext(Dispatchers.IO) { ownFingerprint(ctx) } }
            Text(fingerprint, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Body(stringResource(R.string.st_credit))
            TextButton(onClick = { openUrl(ctx, REPO_URL) }) { Text(stringResource(R.string.nav_github)) }
        }
        SignOff()
    }
}

@Composable
private fun SupportScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    Page(stringResource(R.string.nav_support), onBack = back) {
        Body(stringResource(R.string.sp_sub))
        Card(onClick = { openUrl(ctx, PAYSTACK_URL) }) {
            Title(stringResource(R.string.sp_paystack))
            Body(stringResource(R.string.sp_paystack_h))
        }
        Card {
            Title(stringResource(R.string.sp_lightning))
            Text(LIGHTNING, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            CopyOrOpen("Lightning", LIGHTNING, "lightning:$LIGHTNING")
        }
        Card {
            Title(stringResource(R.string.sp_bitcoin))
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Text(BITCOIN, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
            CopyOrOpen("Bitcoin", BITCOIN, "bitcoin:$BITCOIN")
        }
        SignOff()
    }
}

/** Copy, or open a wallet app; with no wallet installed it copies instead of crashing. */
@Composable
private fun CopyOrOpen(label: String, address: String, uri: String) {
    val ctx = LocalContext.current
    val copyName = stringResource(R.string.sp_copy_named, label)
    val openName = stringResource(R.string.sp_wallet_named, label)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Android 13+ confirms a copy itself, so no toast here. Each button is named with its address
        // kind, so a screen reader's list never reads "Copy, Copy".
        FilledTonalButton(onClick = { copy(ctx, label, address) }, modifier = Modifier.weight(1f).semantics { contentDescription = copyName }) {
            Text(stringResource(R.string.sp_copy), textAlign = TextAlign.Center)
        }
        OutlinedButton(
            onClick = {
                if (!openUrl(ctx, uri)) {
                    copy(ctx, label, address)
                    toast(ctx, R.string.sp_no_wallet)
                }
            },
            modifier = Modifier.weight(1f).semantics { contentDescription = openName }
        ) { Text(stringResource(R.string.sp_wallet), textAlign = TextAlign.Center) }
    }
}
