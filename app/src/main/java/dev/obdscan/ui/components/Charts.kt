package dev.obdscan.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.obdscan.data.Units
import dev.obdscan.obd.Pid
import dev.obdscan.obd.Sample
import dev.obdscan.ui.theme.Bad
import java.util.Locale

/** Metric value as text (reports, AI prompts). Use [show] / [shownUnit] on screen. */
fun Pid.format(v: Double?): String = formatWithRange(v, max)

private fun formatWithRange(v: Double?, max: Double): String = when {
    v == null -> "—"
    max >= 1000 -> String.format(Locale.US, "%.0f", v)
    max <= 2 -> String.format(Locale.US, "%.2f", v)
    else -> String.format(Locale.US, "%.1f", v)
}

/** Value as shown on screen, in the unit system chosen in Settings. */
fun Pid.show(v: Double?): String =
    formatWithRange(v?.let { Units.convert(it, unit).first }, Units.convert(max, unit).first)

/** Unit label matching [show]. */
val Pid.shownUnit: String get() = Units.unit(unit)

/** Rolling line chart; newest sample at the right edge, auto-scaled Y. */
@Composable
fun LineChart(
    samples: List<Sample>,
    windowMs: Long,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        for (i in 0..3) {
            val y = size.height * i / 3f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        if (samples.size < 2) return@Canvas
        val now = samples.last().t
        var lo = samples.minOf { it.v }
        var hi = samples.maxOf { it.v }
        if (hi - lo < 1e-6) { lo -= 1; hi += 1 }
        val pad = (hi - lo) * 0.1
        lo -= pad; hi += pad

        val line = Path()
        var firstX = 0f
        var lastX = 0f
        samples.forEachIndexed { i, s ->
            val x = size.width * (1f - (now - s.t).toFloat() / windowMs)
            val y = size.height * (1f - ((s.v - lo) / (hi - lo)).toFloat())
            if (i == 0) { line.moveTo(x, y); firstX = x } else line.lineTo(x, y)
            lastX = x
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(lastX, size.height); lineTo(firstX, size.height); close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** 240° arc gauge. Turns red above 85 % of the PID's range. */
@Composable
fun Gauge(value: Double?, pid: Pid, modifier: Modifier = Modifier) {
    val frac = value?.let { ((it - pid.min) / (pid.max - pid.min)).coerceIn(0.0, 1.0).toFloat() } ?: 0f
    val animated by animateFloatAsState(frac, label = "gauge")
    val track = MaterialTheme.colorScheme.outlineVariant
    val color = if (frac > 0.85f) Bad else MaterialTheme.colorScheme.primary
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val stroke = 12.dp.toPx()
            val topLeft = Offset(stroke / 2, stroke / 2)
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 150f, 240f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            if (animated > 0f) drawArc(color, 150f, 240f * animated, false, topLeft, arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(pid.show(value), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(pid.shownUnit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(pid.short, style = MaterialTheme.typography.labelMedium)
        }
    }
}
