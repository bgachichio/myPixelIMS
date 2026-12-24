package org.gachichio.pixelims

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import org.gachichio.pixelims.core.SafetyNet

/**
 * Status colours beyond Material's roles (mock-up v4): amber for "check calls", coral for undone.
 * [teal] is the Checked colour: in light mode a shade deeper than the brand teal, because #007F6E on its
 * container is 4.07:1 and the tag text needs 4.5:1 (#007666 is 4.59:1).
 */
@Immutable
data class Tones(val amber: Color, val amberC: Color, val coral: Color, val coralC: Color, val teal: Color)

private val LightTones = Tones(Color(0xFF7A4F00), Color(0xFFFFE7BF), Color(0xFFB4232A), Color(0xFFFFDAD7), Color(0xFF007666))
private val DarkTones = Tones(Color(0xFFFFC46B), Color(0xFF4A3300), Color(0xFFFF9A93), Color(0xFF5C1418), Color(0xFF52E0C4))

val LocalTones = staticCompositionLocalOf { LightTones }

private val Light: ColorScheme =
    lightColorScheme(
        primary = Color(0xFF007F6E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFC9F2E9),
        onPrimaryContainer = Color(0xFF00332C),
        // Tonal buttons, selected segments and drawer items: the brand teal, not Material's baseline lavender.
        secondary = Color(0xFF007F6E),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFC9F2E9),
        onSecondaryContainer = Color(0xFF00332C),
        inverseSurface = Color(0xFF12152A),
        inverseOnSurface = Color(0xFFEEF0F8),
        inversePrimary = Color(0xFF52E0C4),
        surfaceVariant = Color(0xFFE2E5EF),
        background = Color(0xFFF5F6FA),
        onBackground = Color(0xFF12152A),
        surface = Color(0xFFF5F6FA),
        onSurface = Color(0xFF12152A),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color.White,
        surfaceContainer = Color(0xFFECEEF5),
        surfaceContainerHigh = Color(0xFFECEEF5),
        surfaceContainerHighest = Color(0xFFE2E5EF),
        onSurfaceVariant = Color(0xFF4A5070),
        outline = Color(0xFF8A90AA),
        outlineVariant = Color(0xFFD8DCE8),
        error = Color(0xFFB4232A),
        errorContainer = Color(0xFFFFDAD7)
    )

private val Dark: ColorScheme =
    darkColorScheme(
        primary = Color(0xFF52E0C4),
        onPrimary = Color(0xFF00382F),
        primaryContainer = Color(0xFF0F4A40),
        onPrimaryContainer = Color(0xFFC9F2E9),
        secondary = Color(0xFF52E0C4),
        onSecondary = Color(0xFF00382F),
        secondaryContainer = Color(0xFF0F4A40),
        onSecondaryContainer = Color(0xFFC9F2E9),
        inverseSurface = Color(0xFFEEF0F8),
        inverseOnSurface = Color(0xFF12152A),
        inversePrimary = Color(0xFF007F6E),
        surfaceVariant = Color(0xFF272E46),
        background = Color(0xFF0C1020),
        onBackground = Color(0xFFEEF0F8),
        surface = Color(0xFF0C1020),
        onSurface = Color(0xFFEEF0F8),
        surfaceContainerLowest = Color(0xFF151A2D),
        surfaceContainerLow = Color(0xFF151A2D),
        surfaceContainer = Color(0xFF1E2438),
        surfaceContainerHigh = Color(0xFF1E2438),
        surfaceContainerHighest = Color(0xFF272E46),
        onSurfaceVariant = Color(0xFFA9B0C8),
        outline = Color(0xFF6A7290),
        outlineVariant = Color(0xFF2C3350),
        error = Color(0xFFFF9A93),
        errorContainer = Color(0xFF5C1418)
    )

/** Mono for the narrative headline, the system face for everything else (designer §1.1). */
private val Type =
    Typography().let { t ->
        val mono = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal, letterSpacing = 0.sp)
        t.copy(
            headlineLarge = t.headlineLarge.merge(mono).copy(fontSize = 28.sp, lineHeight = 34.sp),
            headlineSmall = t.headlineSmall.merge(mono).copy(fontSize = 22.sp, lineHeight = 28.sp)
        )
    }

/** Motion tokens (mock-up v4): screens 300 ms; Compose follows "Remove animations". */
object Motion {
    val standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    const val SCREEN_MS = 300
    const val DEADLINE_S = (SafetyNet.DEADLINE_MS / 1000).toInt()
}

/**
 * The in-app text size on top of Android's own. Scales sp before Android converts it, so the phone's
 * non-linear curve for large font sizes (Android 14+) still applies: a plain Density(d, fontScale)
 * would drop that curve and grow headlines linearly, up to 2.5 times at the largest settings.
 */
private class ScaledDensity(private val base: Density, private val scale: Float) : Density {
    override val density: Float get() = base.density
    override val fontScale: Float get() = base.fontScale * scale

    override fun TextUnit.toDp(): Dp = with(base) { (this@toDp * scale).toDp() }

    override fun Dp.toSp(): TextUnit = with(base) { (this@toSp / scale).toSp() }
}

@Composable
fun PimsTheme(theme: Int, fontScale: Float, content: @Composable () -> Unit) {
    val dark = theme == 2 || (theme == 0 && isSystemInDarkTheme())
    val base = LocalDensity.current
    val density = remember(base, fontScale) { if (fontScale == 1f) base else ScaledDensity(base, fontScale) }
    CompositionLocalProvider(
        LocalTones provides if (dark) DarkTones else LightTones,
        LocalDensity provides density
    ) {
        val colours = if (dark) Dark else Light
        MaterialTheme(colorScheme = colours, typography = Type) {
            // Text and icons outside a Surface take LocalContentColor, which defaults to black; with no
            // root Surface that left the top bar and headlines near-black in dark mode (T0 2026-12-17).
            CompositionLocalProvider(LocalContentColor provides colours.onBackground, content = content)
        }
    }
}
