package dev.obdscan.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/** The blur source behind floating chrome (tab bar, buttons). Null = no backdrop blur available here. */
val LocalHaze = compositionLocalOf<HazeState?> { null }

val GlassShape = RoundedCornerShape(26.dp)

/** Specular rim: bright where light hits the top edge, fading out towards the bottom. */
private fun rim(g: GlassColors, tint: Color?) = Brush.verticalGradient(
    listOf(tint?.copy(alpha = 0.8f) ?: g.edge, g.edgeDim, tint?.copy(alpha = 0.3f) ?: g.edgeBottom))

/** Body: a little brighter at the top, like light passing through thick glass. */
private fun body(g: GlassColors, tint: Color?, strong: Boolean) = Brush.verticalGradient(
    if (tint != null) (if (g.dark) listOf(tint.copy(alpha = 0.45f), tint.copy(alpha = 0.24f))
        else listOf(tint.copy(alpha = 0.32f), tint.copy(alpha = 0.18f)))
    else if (strong) listOf(g.strongTop, g.strongBottom)
    else listOf(g.fillTop, g.fillBottom))

/**
 * Glass look without blur – for panels that sit on the (already soft) background. Cheap enough
 * for every card in a list.
 */
@Composable
@ReadOnlyComposable
fun Modifier.glass(shape: Shape = GlassShape, tint: Color? = null, strong: Boolean = false, rimWidth: Dp = 1.dp): Modifier {
    val g = LocalGlass.current
    return this.clip(shape).background(body(g, tint, strong), shape).border(rimWidth, rim(g, tint), shape)
}

/**
 * Frosted glass with real backdrop blur – for chrome floating over scrolling content
 * (tab bar, floating buttons). Falls back to [glass] when no blur source is around.
 */
@Composable
fun Modifier.frosted(shape: Shape = GlassShape, tint: Color? = null): Modifier {
    val haze = LocalHaze.current ?: return glass(shape, tint, strong = true)
    val g = LocalGlass.current
    return this.clip(shape)
        .hazeEffect(haze, HazeStyle(
            backgroundColor = g.ink,
            tint = HazeTint(tint?.copy(alpha = if (g.dark) 0.45f else 0.3f) ?: g.hazeTint),
            blurRadius = 28.dp,
            noiseFactor = 0.06f,
        ))
        .background(body(g, tint, strong = true), shape)
        .border(1.dp, rim(g, tint), shape)
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    shape: Shape = GlassShape,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.glass(shape, tint).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content)
}

/**
 * Ink background with soft coloured light – the thing the glass refracts. Everything inside
 * [content] is also the blur source for [frosted] chrome laid over it.
 */
@Composable
fun GlassBackground(
    modifier: Modifier = Modifier,
    /** Floating chrome (tab bar, buttons): drawn above the content and blurring it. */
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val haze = remember { HazeState() }
    CompositionLocalProvider(LocalHaze provides haze) {
        val g = LocalGlass.current
        Box(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(g.inkTop, g.ink)))) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) {
                Glow(Modifier.fillMaxSize())
                content()
            }
            overlay()
        }
    }
}

/** Room scrolling content leaves at the bottom: the gesture bar plus the floating Connect button. */
val BottomBarSpace = 100.dp

/** The coloured light behind everything. */
@Composable
fun Glow(modifier: Modifier) {
  val k = LocalGlass.current.glow
  Canvas(modifier) {
    fun blob(c: Color, x: Float, y: Float, r: Float, a: Float) = drawCircle(
        Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * 0.35f), Color.Transparent),
            center = Offset(size.width * x, size.height * y), radius = size.minDimension * r),
        radius = size.minDimension * r, center = Offset(size.width * x, size.height * y))
    blob(Color(0xFFFF9A55), 0.95f, 0.02f, 1.0f, 0.55f * k)
    blob(Color(0xFF8C8CFF), -0.05f, 0.40f, 0.95f, 0.45f * k)
    blob(Color(0xFF3FE0D0), 0.90f, 0.90f, 0.85f, 0.38f * k)
  }
}
