package com.shubham.photoresizer.feature.edit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shubham.photoresizer.core.image.edit.NormalizedRect
import kotlin.math.hypot
import kotlin.math.min

private enum class DragTarget {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE,
}

@Composable
fun InteractiveCropCanvas(
    previewBitmap: ImageBitmap,
    cropRect: NormalizedRect,
    onCropRectChanged: (NormalizedRect) -> Unit,
    modifier: Modifier = Modifier,
    onCropDragStarted: () -> Unit = {},
) {
    val latestCrop by rememberUpdatedState(cropRect)
    val latestOnChange by rememberUpdatedState(onCropRectChanged)
    val latestOnDragStart by rememberUpdatedState(onCropDragStarted)
    var activeDrag by remember { mutableStateOf<DragTarget?>(null) }
    val handleRadiusPx = with(LocalDensity.current) { 32.dp.toPx() }
    val borderColor = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(300.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.88f)),
    ) {
        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val bmpW = previewBitmap.width.toFloat().coerceAtLeast(1f)
        val bmpH = previewBitmap.height.toFloat().coerceAtLeast(1f)

        val fitScale = min(boxW / bmpW, boxH / bmpH)
        val drawW = bmpW * fitScale
        val drawH = bmpH * fitScale
        val offsetX = (boxW - drawW) / 2f
        val offsetY = (boxH - drawH) / 2f

        Image(
            bitmap = previewBitmap,
            contentDescription = stringResource(R.string.edit_cd_crop_preview),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(drawW, drawH, offsetX, offsetY) {
                    detectDragGestures(
                        onDragStart = { point ->
                            val l = offsetX + latestCrop.left * drawW
                            val t = offsetY + latestCrop.top * drawH
                            val r = offsetX + latestCrop.right * drawW
                            val b = offsetY + latestCrop.bottom * drawH
                            activeDrag = when {
                                hypot(point.x - l, point.y - t) <= handleRadiusPx -> DragTarget.TOP_LEFT
                                hypot(point.x - r, point.y - t) <= handleRadiusPx -> DragTarget.TOP_RIGHT
                                hypot(point.x - l, point.y - b) <= handleRadiusPx -> DragTarget.BOTTOM_LEFT
                                hypot(point.x - r, point.y - b) <= handleRadiusPx -> DragTarget.BOTTOM_RIGHT
                                point.x in l..r && point.y in t..b -> DragTarget.MOVE
                                else -> null
                            }
                            if (activeDrag != null) {
                                latestOnDragStart()
                            }
                        },
                        onDragEnd = { activeDrag = null },
                        onDragCancel = { activeDrag = null },
                        onDrag = { change, dragAmount ->
                            val target = activeDrag ?: return@detectDragGestures
                            change.consume()
                            val dx = dragAmount.x / drawW
                            val dy = dragAmount.y / drawH
                            val cur = latestCrop
                            val next = when (target) {
                                DragTarget.TOP_LEFT -> cur.copy(left = cur.left + dx, top = cur.top + dy).clamped()
                                DragTarget.TOP_RIGHT -> cur.copy(right = cur.right + dx, top = cur.top + dy).clamped()
                                DragTarget.BOTTOM_LEFT -> cur.copy(left = cur.left + dx, bottom = cur.bottom + dy).clamped()
                                DragTarget.BOTTOM_RIGHT -> cur.copy(right = cur.right + dx, bottom = cur.bottom + dy).clamped()
                                DragTarget.MOVE -> {
                                    val width = cur.width
                                    val height = cur.height
                                    val newL = (cur.left + dx).coerceIn(0f, 1f - width)
                                    val newT = (cur.top + dy).coerceIn(0f, 1f - height)
                                    NormalizedRect(newL, newT, newL + width, newT + height)
                                }
                            }
                            latestOnChange(next)
                        },
                    )
                },
        ) {
            val l = offsetX + cropRect.left * drawW
            val t = offsetY + cropRect.top * drawH
            val r = offsetX + cropRect.right * drawW
            val b = offsetY + cropRect.bottom * drawH
            val cropW = r - l
            val cropH = b - t

            // Dim areas outside the crop selection inside the drawn image bounds.
            val maskColor = Color.Black.copy(alpha = 0.55f)
            drawRect(maskColor, Offset(offsetX, offsetY), Size(drawW, (t - offsetY).coerceAtLeast(0f)))
            drawRect(maskColor, Offset(offsetX, b), Size(drawW, (offsetY + drawH - b).coerceAtLeast(0f)))
            drawRect(maskColor, Offset(offsetX, t), Size((l - offsetX).coerceAtLeast(0f), cropH))
            drawRect(maskColor, Offset(r, t), Size((offsetX + drawW - r).coerceAtLeast(0f), cropH))

            // Crop frame border
            drawRect(
                color = Color.White,
                topLeft = Offset(l, t),
                size = Size(cropW, cropH),
                style = Stroke(width = 2.dp.toPx()),
            )

            // Subtle rule-of-thirds guides
            val guideColor = Color.White.copy(alpha = 0.45f)
            val guideStroke = 1.dp.toPx()
            drawLine(guideColor, Offset(l + cropW / 3f, t), Offset(l + cropW / 3f, b), guideStroke)
            drawLine(guideColor, Offset(l + (cropW * 2f) / 3f, t), Offset(l + (cropW * 2f) / 3f, b), guideStroke)
            drawLine(guideColor, Offset(l, t + cropH / 3f), Offset(r, t + cropH / 3f), guideStroke)
            drawLine(guideColor, Offset(l, t + (cropH * 2f) / 3f), Offset(r, t + (cropH * 2f) / 3f), guideStroke)

            // Corner handles
            val handleLen = 18.dp.toPx()
            val handleStroke = 4.dp.toPx()
            drawLine(borderColor, Offset(l, t), Offset(l + handleLen, t), handleStroke)
            drawLine(borderColor, Offset(l, t), Offset(l, t + handleLen), handleStroke)
            drawLine(borderColor, Offset(r, t), Offset(r - handleLen, t), handleStroke)
            drawLine(borderColor, Offset(r, t), Offset(r, t + handleLen), handleStroke)
            drawLine(borderColor, Offset(l, b), Offset(l + handleLen, b), handleStroke)
            drawLine(borderColor, Offset(l, b), Offset(l, b - handleLen), handleStroke)
            drawLine(borderColor, Offset(r, b), Offset(r - handleLen, b), handleStroke)
            drawLine(borderColor, Offset(r, b), Offset(r, b - handleLen), handleStroke)
        }
    }
}
