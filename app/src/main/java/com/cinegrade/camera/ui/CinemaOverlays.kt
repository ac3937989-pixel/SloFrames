package com.cinegrade.camera.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinegrade.camera.device.FaceTrackerHelper
import com.cinegrade.camera.device.TrackedFaceBox
import kotlin.math.roundToInt

@Composable
fun SimpleCameraOverlays(
    showGrid: Boolean,
    focusPoint: Offset?,
    showFocusOverlay: Boolean,
    focusConfirmed: Boolean,
    isFocusLocked: Boolean,
    trackedFaces: List<TrackedFaceBox>,
    onToggleFocusLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    var boxW by remember { mutableFloatStateOf(1080f) }
    var boxH by remember { mutableFloatStateOf(2000f) }

    val primaryFace = trackedFaces.firstOrNull { it.isPrimary } ?: trackedFaces.firstOrNull()
    val hasPrimaryFace = primaryFace != null

    val animSpec = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    val smoothLeft by animateFloatAsState(primaryFace?.leftNorm ?: 0f, animSpec, label = "faceL")
    val smoothTop by animateFloatAsState(primaryFace?.topNorm ?: 0f, animSpec, label = "faceT")
    val smoothRight by animateFloatAsState(primaryFace?.rightNorm ?: 0f, animSpec, label = "faceR")
    val smoothBottom by animateFloatAsState(primaryFace?.bottomNorm ?: 0f, animSpec, label = "faceB")

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged {
                boxW = it.width.toFloat().coerceAtLeast(300f)
                boxH = it.height.toFloat().coerceAtLeast(400f)
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            if (showGrid) {
                val gridColor = Color.White.copy(alpha = 0.20f)
                val stroke = 0.75.dp.toPx()
                drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), stroke)
                drawLine(gridColor, Offset(2f * w / 3f, 0f), Offset(2f * w / 3f, h), stroke)
                drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), stroke)
                drawLine(gridColor, Offset(0f, 2f * h / 3f), Offset(w, 2f * h / 3f), stroke)
            }

            // Face tracking brackets (subtle iPhone gold, only on confirmed faces)
            if (hasPrimaryFace && primaryFace != null) {
                val (sx1, sy1) = FaceTrackerHelper.mapNormToScreen(
                    smoothLeft, smoothTop, primaryFace.imageAspect, w, h
                )
                val (sx2, sy2) = FaceTrackerHelper.mapNormToScreen(
                    smoothRight, smoothBottom, primaryFace.imageAspect, w, h
                )
                val primaryColor = Color(0xB8FFD60A)
                drawCornerBrackets(sx1, sy1, sx2, sy2, primaryColor, 1.5.dp.toPx())

                trackedFaces.filter { it !== primaryFace }.forEach { face ->
                    val (fx1, fy1) = FaceTrackerHelper.mapNormToScreen(
                        face.leftNorm, face.topNorm, face.imageAspect, w, h
                    )
                    val (fx2, fy2) = FaceTrackerHelper.mapNormToScreen(
                        face.rightNorm, face.bottomNorm, face.imageAspect, w, h
                    )
                    drawCornerBrackets(fx1, fy1, fx2, fy2, Color(0x70FFD60A), 1.1.dp.toPx())
                }
            }

            // Clean iPhone-style translucent focus square (auto-hides cleanly)
            if (focusPoint != null && showFocusOverlay) {
                val reticleColor = when {
                    isFocusLocked -> Color(0xCCFFD60A)
                    focusConfirmed -> Color(0xCCFFD60A)
                    else -> Color(0xB8FFFFFF)
                }
                val boxSize = 62.dp.toPx()
                val half = boxSize / 2f
                val topLeft = Offset(focusPoint.x - half, focusPoint.y - half)
                drawRoundRect(
                    color = reticleColor,
                    topLeft = topLeft,
                    size = Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    style = Stroke(width = 1.3.dp.toPx())
                )
                // Inner subtle corner ticks (iPhone style)
                val tick = 5.dp.toPx()
                drawLine(reticleColor, Offset(focusPoint.x, topLeft.y), Offset(focusPoint.x, topLeft.y + tick), 1.2.dp.toPx())
                drawLine(reticleColor, Offset(focusPoint.x, topLeft.y + boxSize), Offset(focusPoint.x, topLeft.y + boxSize - tick), 1.2.dp.toPx())
                drawLine(reticleColor, Offset(topLeft.x, focusPoint.y), Offset(topLeft.x + tick, focusPoint.y), 1.2.dp.toPx())
                drawLine(reticleColor, Offset(topLeft.x + boxSize, focusPoint.y), Offset(topLeft.x + boxSize - tick, focusPoint.y), 1.2.dp.toPx())
            }
        }

        // Translucent frosted glass AF/AE badge that auto-hides after focus locks
        AnimatedVisibility(
            visible = focusPoint != null && showFocusOverlay,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val pt = focusPoint ?: Offset.Zero
            Row(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (pt.x - 115f).roundToInt().coerceIn(20, (boxW - 240f).roundToInt().coerceAtLeast(20)),
                            y = (pt.y + 108f).roundToInt().coerceIn(140, (boxH - 140f).roundToInt().coerceAtLeast(140))
                        )
                    }
                    .clip(CircleShape)
                    .background(Color(0x4D000000))
                    .border(
                        width = 0.6.dp,
                        color = if (isFocusLocked) Color(0x99FFD60A) else Color(0x55FFFFFF),
                        shape = CircleShape
                    )
                    .clickable(onClick = onToggleFocusLock)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isFocusLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = "Focus Lock",
                    tint = if (isFocusLocked) Color(0xFFFFD60A) else Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(11.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (isFocusLocked) "AE/AF LOCK" else "Lock",
                    color = if (isFocusLocked) Color(0xFFFFD60A) else Color.White.copy(alpha = 0.9f),
                    fontSize = 10.sp,
                    letterSpacing = 0.4.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

private fun DrawScope.drawCornerBrackets(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    color: Color,
    strokeWidth: Float
) {
    val w = (right - left).coerceAtLeast(24f)
    val h = (bottom - top).coerceAtLeast(24f)
    val arm = (minOf(w, h) * 0.22f).coerceIn(10.dp.toPx(), 24.dp.toPx())

    drawLine(color, Offset(left, top), Offset(left + arm, top), strokeWidth)
    drawLine(color, Offset(left, top), Offset(left, top + arm), strokeWidth)
    drawLine(color, Offset(right, top), Offset(right - arm, top), strokeWidth)
    drawLine(color, Offset(right, top), Offset(right, top + arm), strokeWidth)
    drawLine(color, Offset(left, bottom), Offset(left + arm, bottom), strokeWidth)
    drawLine(color, Offset(left, bottom), Offset(left, bottom - arm), strokeWidth)
    drawLine(color, Offset(right, bottom), Offset(right - arm, bottom), strokeWidth)
    drawLine(color, Offset(right, bottom), Offset(right, bottom - arm), strokeWidth)
}
