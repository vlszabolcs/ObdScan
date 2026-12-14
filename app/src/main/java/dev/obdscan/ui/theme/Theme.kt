package dev.obdscan.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.view.WindowCompat
import android.app.Activity
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Brand
val Orange = Color(0xFFFF8A3D)
/** Orange for text and lines on the light background (plain orange is too faint there). */
val OrangeDeep = Color(0xFFE0661A)
val Amber = Color(0xFFFFC857)
val Good = Color(0xFF5BD69A)
val Bad = Color(0xFFFF6B6B)

/** Everything that differs between the light and the dark look of the glass UI. */
data class GlassColors(
    val dark: Boolean,
    val ink: Color,            // background, bottom
    val inkTop: Color,         // background, top
    val text: Color,
    val textDim: Color,        // secondary text, still clearly readable
    val fillTop: Color, val fillBottom: Color,             // card body
    val strongTop: Color, val strongBottom: Color,         // pressed / selected
    val edge: Color, val edgeDim: Color, val edgeBottom: Color,  // rim
    val hazeTint: Color,       // frosted chrome
    val glow: Float,           // strength of the coloured light behind everything
)

val DarkGlass = GlassColors(
    dark = true,
    // Classic dark: black background, flat neutral-grey panels, no coloured light.
    ink = Color.Black, inkTop = Color.Black,
    text = Color.White, textDim = Color(0xFFB3B3B8),
    fillTop = Color(0x1FFFFFFF), fillBottom = Color(0x1FFFFFFF),
    strongTop = Color(0x33FFFFFF), strongBottom = Color(0x33FFFFFF),
    edge = Color(0x1FFFFFFF), edgeDim = Color(0x1FFFFFFF), edgeBottom = Color(0x1FFFFFFF),
    hazeTint = Color(0xCC1C1C1E),
    glow = 0f,
)

val LightGlass = GlassColors(
    dark = false,
    ink = Color(0xFFDCE3EF), inkTop = Color(0xFFF4F6FA),
    text = Color(0xFF172033), textDim = Color(0xFF4B566C),
    fillTop = Color(0xA6FFFFFF), fillBottom = Color(0x73FFFFFF),
    strongTop = Color(0xE6FFFFFF), strongBottom = Color(0xB3FFFFFF),
    edge = Color(0xFFFFFFFF), edgeDim = Color(0x1A1B2540), edgeBottom = Color(0x261B2540),
    hazeTint = Color(0x99FFFFFF),
    glow = 0.55f,
)

val LocalGlass = staticCompositionLocalOf { DarkGlass }

/** Secondary text colour of the current theme. */
val TextDim: Color @Composable @ReadOnlyComposable get() = LocalGlass.current.textDim
val Ink: Color @Composable @ReadOnlyComposable get() = LocalGlass.current.ink

private fun scheme(g: GlassColors) = if (g.dark) darkColorScheme(
    primary = Orange,
    onPrimary = Color(0xFF1A0E05),
    primaryContainer = Color(0x33FF8A3D),
    onPrimaryContainer = Orange,
    secondary = Amber,
    onSecondary = Color.Black,
    secondaryContainer = g.strongTop,     // selected chips / segmented buttons
    onSecondaryContainer = Color.White,
    background = g.ink,
    onBackground = Color.White,
    surface = g.ink,
    onSurface = Color.White,
    surfaceVariant = g.fillBottom,
    onSurfaceVariant = g.textDim,
    // Material containers become glass: cards translucent, sheets/dialogs a solid panel.
    surfaceContainerLowest = Color.Transparent,
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1F1F21),
    surfaceContainerHigh = Color(0xFF2A2A2C),
    surfaceContainerHighest = g.fillBottom,
    inverseSurface = Color(0xFFEDEDED),
    inverseOnSurface = g.ink,
    outline = Color(0x80FFFFFF),
    outlineVariant = Color(0x33FFFFFF),
    error = Bad,
    scrim = Color(0x99000000),
) else lightColorScheme(
    primary = OrangeDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0x33FF8A3D),
    onPrimaryContainer = Color(0xFF8A3A00),
    secondary = Color(0xFFB7791F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFFFFF),
    onSecondaryContainer = g.text,
    background = g.ink,
    onBackground = g.text,
    surface = g.ink,
    onSurface = g.text,
    surfaceVariant = g.fillBottom,
    onSurfaceVariant = g.textDim,
    surfaceContainerLowest = Color.Transparent,
    surfaceContainerLow = Color(0xFFF2F4F9),
    surfaceContainer = Color(0xFFF5F7FB),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE6EAF2),
    inverseSurface = Color(0xFF263048),
    inverseOnSurface = Color.White,
    outline = Color(0x66172033),
    outlineVariant = Color(0x26172033),
    error = Color(0xFFD64545),
    scrim = Color(0x66000000),
)

private val base = Typography()
private fun TextStyle.light(weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) =
    copy(fontWeight = weight, letterSpacing = tracking.sp)

/** Minimal type: large light numbers and titles, quiet labels. */
private val type = Typography(
    displayLarge = base.displayLarge.light(FontWeight.Normal),
    displayMedium = base.displayMedium.light(FontWeight.Normal),
    displaySmall = base.displaySmall.light(FontWeight.Normal),
    headlineLarge = base.headlineLarge.light(FontWeight.Medium),
    headlineMedium = base.headlineMedium.light(FontWeight.Medium),
    headlineSmall = base.headlineSmall.light(FontWeight.Medium),
    titleLarge = base.titleLarge.light(FontWeight.Medium),
    titleMedium = base.titleMedium.light(FontWeight.Medium),
    titleSmall = base.titleSmall.light(FontWeight.Medium),
    bodyLarge = base.bodyLarge.light(),
    bodyMedium = base.bodyMedium.light(),
    bodySmall = base.bodySmall.light(tracking = 0.2f),
    labelLarge = base.labelLarge.light(FontWeight.Medium, 0.3f),
    labelMedium = base.labelMedium.light(FontWeight.SemiBold, 0.4f),
    labelSmall = base.labelSmall.light(FontWeight.Medium, 0.6f),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** [dark] null = follow the phone's setting. */
@Composable
fun ObdTheme(dark: Boolean? = null, content: @Composable () -> Unit) {
    val isDark = dark ?: isSystemInDarkTheme()
    val g = if (isDark) DarkGlass else LightGlass
    // Status and navigation bar icons: light icons on the dark theme, dark icons on the light one.
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }
    MaterialTheme(colorScheme = scheme(g), typography = type, shapes = shapes) {
        // The glass background isn't a Surface, so without this, plain Text would default to black.
        CompositionLocalProvider(LocalGlass provides g, LocalContentColor provides g.text, content = content)
    }
}
