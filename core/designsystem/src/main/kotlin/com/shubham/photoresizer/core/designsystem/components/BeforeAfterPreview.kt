package com.shubham.photoresizer.core.designsystem.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.shubham.photoresizer.core.designsystem.R
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums
import kotlin.math.roundToInt

private enum class PreviewMode {
    SPLIT,
    ORIGINAL,
    OUTPUT,
}

@Composable
fun BeforeAfterPreview(
    originalBitmap: ImageBitmap?,
    outputBitmap: ImageBitmap?,
    modifier: Modifier = Modifier,
    showCheckerboard: Boolean = false,
) {
    var mode by remember { mutableStateOf(PreviewMode.OUTPUT) }
    var splitFraction by remember { mutableFloatStateOf(0.5f) }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(Spacing.sm)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(
                    selected = mode == PreviewMode.OUTPUT,
                    onClick = { mode = PreviewMode.OUTPUT },
                    label = { Text(stringResource(R.string.ds_label_output)) },
                )
                FilterChip(
                    selected = mode == PreviewMode.ORIGINAL,
                    onClick = { mode = PreviewMode.ORIGINAL },
                    label = { Text(stringResource(R.string.ds_label_original)) },
                )
                FilterChip(
                    selected = mode == PreviewMode.SPLIT,
                    onClick = { mode = PreviewMode.SPLIT },
                    label = { Text(stringResource(R.string.ds_preview_split)) },
                    enabled = originalBitmap != null && outputBitmap != null,
                )
            }

            Spacer(modifier = Modifier.height(Spacing.xs))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(14.dp)),
            ) {
                if (showCheckerboard) {
                    TransparencyCheckerboard(modifier = Modifier.fillMaxSize())
                }

                when {
                    outputBitmap == null && originalBitmap == null -> {
                        CircularProgressIndicator()
                    }
                    mode == PreviewMode.ORIGINAL && originalBitmap != null -> {
                        Image(
                            bitmap = originalBitmap,
                            contentDescription = stringResource(R.string.ds_cd_preview_original),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    mode == PreviewMode.SPLIT && originalBitmap != null && outputBitmap != null -> {
                        val dividerColor = MaterialTheme.colorScheme.primary
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                bitmap = outputBitmap,
                                contentDescription = stringResource(R.string.ds_cd_preview_output),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Image(
                                bitmap = originalBitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .drawWithContent {
                                        val splitX = size.width * splitFraction
                                        clipRect(right = splitX) {
                                            this@drawWithContent.drawContent()
                                        }
                                        drawLine(
                                            color = dividerColor,
                                            start = Offset(splitX, 0f),
                                            end = Offset(splitX, size.height),
                                            strokeWidth = 3.dp.toPx(),
                                        )
                                    },
                            )
                            PreviewCornerLabel(
                                text = stringResource(R.string.ds_label_original),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp),
                            )
                            PreviewCornerLabel(
                                text = stringResource(R.string.ds_label_output),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp),
                            )
                        }
                    }
                    else -> {
                        val display = outputBitmap ?: originalBitmap
                        if (display != null) {
                            Image(
                                bitmap = display,
                                contentDescription = stringResource(R.string.ds_cd_preview_output),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }

            if (mode == PreviewMode.SPLIT && originalBitmap != null && outputBitmap != null) {
                val pct = (splitFraction * 100f).roundToInt()
                val stateDesc = stringResource(R.string.ds_preview_split_state, pct)
                Spacer(modifier = Modifier.height(Spacing.xxs))
                Slider(
                    value = splitFraction,
                    onValueChange = { splitFraction = it },
                    valueRange = 0.05f..0.95f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { stateDescription = stateDesc },
                )
                Text(
                    text = stateDesc,
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun PreviewCornerLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.62f),
        contentColor = Color.White,
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun TransparencyCheckerboard(modifier: Modifier = Modifier) {
    val lightCell = MaterialTheme.colorScheme.surfaceContainerLow
    val darkCell = MaterialTheme.colorScheme.surfaceContainerHigh
    Canvas(modifier = modifier) {
        val cellPx = 12.dp.toPx()
        val cols = (size.width / cellPx).toInt() + 1
        val rows = (size.height / cellPx).toInt() + 1
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                drawRect(
                    color = if ((r + c) % 2 == 0) lightCell else darkCell,
                    topLeft = Offset(c * cellPx, r * cellPx),
                    size = Size(cellPx, cellPx),
                )
            }
        }
    }
}
