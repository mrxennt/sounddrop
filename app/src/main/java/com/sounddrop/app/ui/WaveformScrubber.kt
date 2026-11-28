package com.sounddrop.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * A waveform you can scrub: tap to jump, drag to seek. Falls back to a plain
 * line until the amplitude contour has been generated.
 */
@Composable
fun WaveformScrubber(
    peaks: IntArray?,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    var width by remember { mutableIntStateOf(1) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }

    val progress = (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    val playedColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    // The played bars run from the accent into the secondary hue, left to right.
    val playedBrush = Brush.horizontalGradient(
        listOf(
            playedColor,
            lerp(playedColor, MaterialTheme.colorScheme.secondary, 0.55f)
        )
    )

    Box(
        modifier
            .fillMaxWidth()
            .height(38.dp)
            .pointerInput(safeDuration) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                    onSeek((fraction * safeDuration).toLong())
                }
            }
            .pointerInput(safeDuration) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        val current = dragFraction ?: progress
                        dragFraction = (current + amount / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragFraction?.let { onSeek((it * safeDuration).toLong()) }
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            width = size.width.toInt()
            val bars = peaks
            if (bars == null || bars.isEmpty()) {
                drawLine(
                    color = trackColor,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 3.dp.toPx()
                )
                val x = size.width * (dragFraction ?: progress)
                drawCircle(playedColor, radius = 5.dp.toPx(), center = Offset(x, size.height / 2f))
                return@Canvas
            }

            val shown = dragFraction ?: progress
            val slot = size.width / bars.size
            val barWidth = (slot * 0.62f).coerceAtLeast(0.7f)
            bars.forEachIndexed { index, peak ->
                val fraction = peak / 100f
                val height = (fraction * size.height).coerceAtLeast(2.dp.toPx())
                val x = index * slot + (slot - barWidth) / 2f
                drawRoundRect(
                    brush = if (index.toFloat() / bars.size <= shown) playedBrush
                    else SolidColor(trackColor),
                    topLeft = Offset(x, (size.height - height) / 2f),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }
        }
    }
}
