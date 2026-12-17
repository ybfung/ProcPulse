package com.example.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.example.R
import com.example.model.TelemetryPoint
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import kotlin.math.max

@Composable
fun DualTelemetryWaveformChart(
    history: List<TelemetryPoint>,
    modifier: Modifier = Modifier
) {
    val telemetryColors = LocalTelemetryColors.current
    val cpuColor = telemetryColors.cpuAccent
    val ramColor = telemetryColors.ramAccent
    val gridColor = telemetryColors.chartGrid

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        for (step in 1..3) {
            val y = h * (step / 4f)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
        }

        if (history.size < 2) {
            val singleCpu = history.firstOrNull()?.cpuPercent ?: 0f
            val y = h - (singleCpu.coerceIn(0f, 100f) / 100f) * (h * 0.88f) - h * 0.06f
            drawCircle(color = cpuColor, radius = 4.dp.toPx(), center = Offset(w * 0.5f, y))
            return@Canvas
        }

        fun buildSeriesPaths(values: List<Float>): Pair<Path, Path> {
            val linePath = Path()
            val fillPath = Path()
            val dx = w / (values.size - 1).coerceAtLeast(1)

            values.forEachIndexed { idx, v ->
                val x = idx * dx
                val norm = (v.coerceIn(0f, 100f) / 100f)
                val y = h - norm * (h * 0.86f) - h * 0.07f
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    val prevX = (idx - 1) * dx
                    val prevNorm = (values[idx - 1].coerceIn(0f, 100f) / 100f)
                    val prevY = h - prevNorm * (h * 0.86f) - h * 0.07f
                    val midX = (prevX + x) / 2f
                    linePath.cubicTo(midX, prevY, midX, y, x, y)
                    fillPath.cubicTo(midX, prevY, midX, y, x, y)
                }
                if (idx == values.lastIndex) {
                    fillPath.lineTo(x, h)
                    fillPath.close()
                }
            }
            return linePath to fillPath
        }

        val ramValues = history.map { it.ramPercent }
        val (ramLine, ramFill) = buildSeriesPaths(ramValues)
        drawPath(
            path = ramFill,
            brush = Brush.verticalGradient(
                colors = listOf(ramColor.copy(alpha = 0.20f), Color.Transparent),
                startY = 0f,
                endY = h
            )
        )
        drawPath(
            path = ramLine,
            color = ramColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        val cpuValues = history.map { it.cpuPercent }
        val (cpuLine, cpuFill) = buildSeriesPaths(cpuValues)
        drawPath(
            path = cpuFill,
            brush = Brush.verticalGradient(
                colors = listOf(cpuColor.copy(alpha = 0.28f), Color.Transparent),
                startY = 0f,
                endY = h
            )
        )
        drawPath(
            path = cpuLine,
            color = cpuColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Highlight latest CPU point
        val lastCpu = cpuValues.last().coerceIn(0f, 100f)
        val lastY = h - (lastCpu / 100f) * (h * 0.86f) - h * 0.07f
        drawCircle(color = cpuColor.copy(alpha = 0.30f), radius = 7.dp.toPx(), center = Offset(w, lastY))
        drawCircle(color = cpuColor, radius = 3.5.dp.toPx(), center = Offset(w, lastY))
    }
}

@Composable
fun SingleMetricHistoryChart(
    values: List<Float>,
    lineColor: Color,
    maxScale: Float,
    modifier: Modifier = Modifier
) {
    val gridColor = LocalTelemetryColors.current.chartGrid
    val safeMax = max(maxScale, 1f)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        for (step in 1..3) {
            val y = h * (step / 4f)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
        }

        if (values.isEmpty()) return@Canvas

        if (values.size == 1) {
            val norm = (values.first() / safeMax).coerceIn(0f, 1f)
            val y = h - norm * (h * 0.84f) - h * 0.08f
            drawLine(
                color = lineColor.copy(alpha = 0.55f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 2.dp.toPx()
            )
            drawCircle(color = lineColor, radius = 4.dp.toPx(), center = Offset(w * 0.5f, y))
            return@Canvas
        }

        val linePath = Path()
        val fillPath = Path()
        val dx = w / (values.size - 1).coerceAtLeast(1)

        values.forEachIndexed { idx, value ->
            val x = idx * dx
            val norm = (value / safeMax).coerceIn(0f, 1f)
            val y = h - norm * (h * 0.84f) - h * 0.08f
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                val prevX = (idx - 1) * dx
                val prevNorm = (values[idx - 1] / safeMax).coerceIn(0f, 1f)
                val prevY = h - prevNorm * (h * 0.84f) - h * 0.08f
                val midX = (prevX + x) / 2f
                linePath.cubicTo(midX, prevY, midX, y, x, y)
                fillPath.cubicTo(midX, prevY, midX, y, x, y)
            }
            if (idx == values.lastIndex) {
                fillPath.lineTo(x, h)
                fillPath.close()
            }
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.30f), Color.Transparent),
                startY = 0f,
                endY = h
            )
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        val lastNorm = (values.last() / safeMax).coerceIn(0f, 1f)
        val lastY = h - lastNorm * (h * 0.84f) - h * 0.08f
        drawCircle(color = lineColor.copy(alpha = 0.28f), radius = 7.dp.toPx(), center = Offset(w, lastY))
        drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = Offset(w, lastY))
    }
}

@Composable
fun ArcTelemetryGauge(
    progress: Float,
    valueText: String,
    labelText: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    gaugeSize: Dp = 86.dp
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val clamped = progress.coerceIn(0f, 1f)

    Box(
        modifier = modifier.size(gaugeSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 7.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            drawArc(
                color = trackColor,
                startAngle = 140f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = accentColor,
                startAngle = 140f,
                sweepAngle = 260f * clamped,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AppIconBadge(
    drawable: Drawable?,
    appName: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(drawable) {
        drawable?.let {
            runCatching { it.toBitmap(width = 96, height = 96).asImageBitmap() }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(R.string.cd_app_icon),
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        val letter = appName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = letter,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
fun BatteryDrainTrendChart(
    history: List<com.example.model.BatteryTrendPoint>,
    drainPercentPerHour: Float?,
    isCharging: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val gridColor = LocalTelemetryColors.current.chartGrid

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val dashGrid = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        for (step in 1..3) {
            val y = h * (step / 4f)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashGrid
            )
        }

        if (history.isEmpty()) return@Canvas

        // Left 68% = observed battery % history; right 32% = projected 1-hour drain/charge trend slope
        val splitX = w * 0.68f
        val levels = history.map { it.batteryPercent.toFloat().coerceIn(0f, 100f) }

        fun levelToY(lvl: Float): Float {
            return h - (lvl.coerceIn(0f, 100f) / 100f) * (h * 0.84f) - h * 0.08f
        }

        val linePath = Path()
        val fillPath = Path()
        if (levels.size == 1) {
            val y = levelToY(levels.first())
            linePath.moveTo(0f, y)
            linePath.lineTo(splitX, y)
            fillPath.moveTo(0f, h)
            fillPath.lineTo(0f, y)
            fillPath.lineTo(splitX, y)
            fillPath.lineTo(splitX, h)
            fillPath.close()
        } else {
            val dx = splitX / (levels.size - 1).coerceAtLeast(1)
            levels.forEachIndexed { idx, lvl ->
                val x = idx * dx
                val y = levelToY(lvl)
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    val prevX = (idx - 1) * dx
                    val prevY = levelToY(levels[idx - 1])
                    val midX = (prevX + x) / 2f
                    linePath.cubicTo(midX, prevY, midX, y, x, y)
                    fillPath.cubicTo(midX, prevY, midX, y, x, y)
                }
                if (idx == levels.lastIndex) {
                    fillPath.lineTo(x, h)
                    fillPath.close()
                }
            }
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent),
                startY = 0f,
                endY = h
            )
        )
        drawPath(
            path = linePath,
            color = accentColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Vertical "NOW" separator
        val lastLevel = levels.last()
        val nowY = levelToY(lastLevel)
        drawLine(
            color = accentColor.copy(alpha = 0.35f),
            start = Offset(splitX, 0f),
            end = Offset(splitX, h),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dashGrid
        )

        // Projected trajectory over next ~2 hours based on live drain rate or charging state
        val projectedDelta = when {
            isCharging -> 20f
            drainPercentPerHour != null -> -(drainPercentPerHour * 2f)
            else -> -8f
        }
        val projectedEndLevel = (lastLevel + projectedDelta).coerceIn(0f, 100f)
        val endY = levelToY(projectedEndLevel)

        val projDash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        drawLine(
            color = accentColor.copy(alpha = 0.75f),
            start = Offset(splitX, nowY),
            end = Offset(w, endY),
            strokeWidth = 2.dp.toPx(),
            pathEffect = projDash,
            cap = StrokeCap.Round
        )

        // Current reading dot
        drawCircle(color = accentColor.copy(alpha = 0.28f), radius = 7.dp.toPx(), center = Offset(splitX, nowY))
        drawCircle(color = accentColor, radius = 3.5.dp.toPx(), center = Offset(splitX, nowY))
    }
}

