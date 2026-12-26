package com.shubham.photoresizer.feature.convert

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shubham.photoresizer.core.common.format.UnitFormatter
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.designsystem.R as DsR
import com.shubham.photoresizer.core.designsystem.components.AppScaffold
import com.shubham.photoresizer.core.designsystem.components.BannerTone
import com.shubham.photoresizer.core.designsystem.components.BeforeAfterPreview
import com.shubham.photoresizer.core.designsystem.components.ComparisonMetricRow
import com.shubham.photoresizer.core.designsystem.components.ConfirmDiscardDialog
import com.shubham.photoresizer.core.designsystem.components.EmptyStateView
import com.shubham.photoresizer.core.designsystem.components.ErrorStateView
import com.shubham.photoresizer.core.designsystem.components.ImageSourceSummaryCard
import com.shubham.photoresizer.core.designsystem.components.MetricComparisonCard
import com.shubham.photoresizer.core.designsystem.components.ProcessingDialog
import com.shubham.photoresizer.core.designsystem.components.VerificationBanner
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums
import com.shubham.photoresizer.core.image.convert.ConvertStage
import com.shubham.photoresizer.core.image.model.ResizeConfig
import com.shubham.photoresizer.core.media.picker.PhotoPickerRequests

@Composable
fun ConvertScreen(
    viewModel: ConvertViewModel,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingSafMimeType by remember { mutableStateOf("image/jpeg") }

    val pickerLauncher = rememberLauncherForActivityResult(PhotoPickerRequests.singleImageContract()) { uri ->
        if (uri != null) viewModel.onImagePicked(uri.toString())
    }
    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(pendingSafMimeType)) { uri ->
        if (uri != null) viewModel.onSafDocumentChosen(uri.toString())
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ConvertEffect.LaunchSafSave -> {
                    pendingSafMimeType = effect.mimeType
                    safLauncher.launch(effect.suggestedName)
                }
                is ConvertEffect.LaunchShareSheet -> {
                    try {
                        context.startActivity(effect.intent)
                    } catch (_: ActivityNotFoundException) {
                        snackbarHostState.showSnackbar(context.getString(R.string.convert_toast_share_failed))
                    }
                }
                is ConvertEffect.ShowMessage -> {
                    val res = when (effect.key) {
                        ConvertToastKey.SAVED_TO_GALLERY -> R.string.convert_toast_saved_gallery
                        ConvertToastKey.SAVED_VIA_SAF -> R.string.convert_toast_saved_saf
                        ConvertToastKey.SAVE_FAILED -> R.string.convert_toast_save_failed
                        ConvertToastKey.SHARE_FAILED -> R.string.convert_toast_share_failed
                        ConvertToastKey.CANCELLED -> R.string.convert_toast_cancelled
                    }
                    snackbarHostState.showSnackbar(context.getString(res))
                }
                ConvertEffect.NavigateBack -> onNavigateBack()
            }
        }
    }

    BackHandler { viewModel.onNavigateBackRequested() }

    if (state.showDiscardDialog) {
        ConfirmDiscardDialog(
            title = stringResource(R.string.convert_discard_title),
            message = stringResource(R.string.convert_discard_message),
            confirmLabel = stringResource(R.string.convert_discard_confirm),
            onConfirm = viewModel::onConfirmDiscard,
            onDismiss = viewModel::onDismissDiscardDialog,
        )
    }

    val phase = state.phase
    if (phase is ConvertPhase.Processing || phase is ConvertPhase.Cancelling) {
        val stage = (phase as? ConvertPhase.Processing)?.stage ?: ConvertStage.PREPARING
        ProcessingDialog(
            stageLabel = stringResource(stageRes(stage)),
            isCancelling = phase is ConvertPhase.Cancelling,
            onCancel = viewModel::onCancelProcessing,
        )
    }

    AppScaffold(
        title = stringResource(R.string.convert_screen_title),
        onNavigateBack = viewModel::onNavigateBackRequested,
        snackbarHostState = snackbarHostState,
        bottomBar = when (phase) {
            is ConvertPhase.Configuring -> {
                {
                    Button(
                        onClick = viewModel::onStartConvert,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(stringResource(R.string.convert_action_process, state.targetFormat.displayName))
                    }
                }
            }
            is ConvertPhase.VerifiedResult -> {
                {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Button(
                                onClick = viewModel::onSavePrimaryClicked,
                                enabled = !state.isSavingOrSharing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Icon(painterResource(DsR.drawable.ic_save), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (state.supportsDirectGallerySave) {
                                        stringResource(R.string.convert_action_save)
                                    } else {
                                        stringResource(R.string.convert_action_save_as)
                                    },
                                )
                            }
                            OutlinedButton(
                                onClick = viewModel::onShareClicked,
                                enabled = !state.isSavingOrSharing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                Icon(painterResource(DsR.drawable.ic_share), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.convert_action_share))
                            }
                        }
                        if (state.supportsDirectGallerySave) {
                            TextButton(
                                onClick = viewModel::onSaveAsClicked,
                                enabled = !state.isSavingOrSharing,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(painterResource(DsR.drawable.ic_folder), null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.convert_action_save_as_folder))
                            }
                        }
                    }
                }
            }
            else -> null
        },
    ) { innerPadding ->
        when (phase) {
            ConvertPhase.Idle -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                EmptyStateView(
                    title = stringResource(R.string.convert_pick_title),
                    message = stringResource(R.string.convert_pick_subtitle),
                    iconRes = DsR.drawable.ic_convert,
                    actionLabel = stringResource(R.string.convert_action_pick),
                    onActionClick = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                )
            }

            ConvertPhase.LoadingMetadata -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                CircularProgressIndicator()
            }

            is ConvertPhase.Error -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                ErrorStateView(
                    title = stringResource(R.string.convert_error_title),
                    message = stringResource(errorRes(phase.errorKey)),
                    retryLabel = stringResource(R.string.convert_action_pick_another),
                    onRetry = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                )
            }

            is ConvertPhase.Configuring,
            is ConvertPhase.Processing,
            is ConvertPhase.Cancelling,
            -> {
                val meta = state.sourceMetadata ?: return@AppScaffold
                Column(
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(Spacing.md),
                ) {
                    ImageSourceSummaryCard(
                        displayName = meta.displayName,
                        metadataSummary = "${UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx)} • ${UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard)} • ${meta.detectedFormat?.displayName ?: meta.mimeType}",
                        onChangeImage = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                        thumbnailContent = state.sourceThumbnail?.let { thumb ->
                            {
                                Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        },
                    )

                    Text(stringResource(R.string.convert_section_target), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        ImageFormat.entries.forEach { format ->
                            FilterChip(
                                selected = format == state.targetFormat,
                                onClick = { viewModel.onFormatSelected(format) },
                                label = { Text(format.displayName) },
                            )
                        }
                    }

                    if (meta.hasAlpha) {
                        if (state.targetFormat == ImageFormat.JPEG) {
                            VerificationBanner(
                                title = stringResource(R.string.convert_alpha_flatten_title),
                                message = stringResource(R.string.convert_alpha_flatten_desc),
                                tone = BannerTone.INFO,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                ConvertBgSwatch(ResizeConfig.WHITE_ARGB, stringResource(R.string.convert_bg_white), state.jpegBackgroundColorArgb == ResizeConfig.WHITE_ARGB) {
                                    viewModel.onJpegBackgroundChanged(ResizeConfig.WHITE_ARGB)
                                }
                                ConvertBgSwatch(ResizeConfig.LIGHT_GRAY_ARGB, stringResource(R.string.convert_bg_gray), state.jpegBackgroundColorArgb == ResizeConfig.LIGHT_GRAY_ARGB) {
                                    viewModel.onJpegBackgroundChanged(ResizeConfig.LIGHT_GRAY_ARGB)
                                }
                                ConvertBgSwatch(ResizeConfig.BLACK_ARGB, stringResource(R.string.convert_bg_black), state.jpegBackgroundColorArgb == ResizeConfig.BLACK_ARGB) {
                                    viewModel.onJpegBackgroundChanged(ResizeConfig.BLACK_ARGB)
                                }
                            }
                        } else {
                            VerificationBanner(
                                title = stringResource(R.string.convert_alpha_preserved_title),
                                message = stringResource(R.string.convert_alpha_preserved_desc, state.targetFormat.displayName),
                                tone = BannerTone.SUCCESS,
                            )
                        }
                    }

                    if (state.targetFormat == ImageFormat.WEBP && state.supportsLosslessWebp) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.convert_webp_lossless_title), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        stringResource(R.string.convert_webp_lossless_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(Spacing.sm))
                                Switch(checked = state.losslessWebp, onCheckedChange = viewModel::onLosslessWebpChanged)
                            }
                        }
                    }

                    val showQualitySlider = state.targetFormat.supportsLossyQuality &&
                        !(state.targetFormat == ImageFormat.WEBP && state.supportsLosslessWebp && state.losslessWebp)
                    if (showQualitySlider) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.convert_label_quality), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${state.quality}%",
                                style = MaterialTheme.typography.titleSmall.tabularNums(),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = state.quality.toFloat(),
                            onValueChange = { viewModel.onQualityChanged(it.toInt()) },
                            valueRange = 10f..100f,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.convert_lossless_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            is ConvertPhase.VerifiedResult -> {
                val out = phase.output
                val receipt = out.receipt
                val meta = out.originalMetadata
                val delta = UnitFormatter.formatSizeChangePercent(meta.byteSize, receipt.actualBytes)

                Column(
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(Spacing.md),
                ) {
                    VerificationBanner(
                        title = stringResource(
                            if (phase.isSaved) R.string.convert_result_saved_title else R.string.convert_result_verified_title,
                        ),
                        message = stringResource(
                            R.string.convert_result_verified_msg,
                            out.outputSpec.expectedFormat.displayName,
                            UnitFormatter.formatBytes(receipt.actualBytes, state.kbUnitStandard),
                        ),
                        tone = BannerTone.SUCCESS,
                    )
                    BeforeAfterPreview(
                        originalBitmap = state.previewOriginal,
                        outputBitmap = state.previewOutput,
                        showCheckerboard = meta.hasAlpha || out.outputSpec.expectedFormat.supportsTransparency,
                    )
                    MetricComparisonCard(
                        rows = listOf(
                            ComparisonMetricRow(
                                label = stringResource(R.string.convert_metric_format),
                                originalValue = meta.detectedFormat?.displayName ?: meta.mimeType,
                                outputValue = out.outputSpec.expectedFormat.displayName,
                            ),
                            ComparisonMetricRow(
                                label = stringResource(R.string.convert_metric_size),
                                originalValue = UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard),
                                outputValue = UnitFormatter.formatBytes(receipt.actualBytes, state.kbUnitStandard),
                                highlightPositive = receipt.actualBytes < meta.byteSize,
                            ),
                            ComparisonMetricRow(
                                label = stringResource(R.string.convert_metric_dimensions),
                                originalValue = UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx),
                                outputValue = UnitFormatter.formatDimensions(receipt.widthPx, receipt.heightPx),
                            ),
                        ),
                        deltaBadge = if (receipt.actualBytes < meta.byteSize) {
                            stringResource(R.string.convert_metric_delta_badge, delta)
                        } else {
                            null
                        },
                    )
                    OutlinedButton(onClick = viewModel::onAdjustSettings, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.convert_action_adjust))
                    }
                }
            }
        }
    }
}

@Composable
private fun ConvertBgSwatch(
    colorArgb: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.RadioButton
                contentDescription = label
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
                .clip(CircleShape)
                .background(Color(colorArgb)),
        )
    }
}

private fun stageRes(stage: ConvertStage): Int =
    when (stage) {
        ConvertStage.PREPARING -> R.string.convert_stage_preparing
        ConvertStage.DECODING -> R.string.convert_stage_decoding
        ConvertStage.CONVERTING -> R.string.convert_stage_converting
        ConvertStage.VERIFYING -> R.string.convert_stage_verifying
    }

private fun errorRes(key: ConvertErrorKey): Int =
    when (key) {
        ConvertErrorKey.PERMISSION_REVOKED -> R.string.convert_err_permission
        ConvertErrorKey.UNSUPPORTED_FORMAT -> R.string.convert_err_unsupported
        ConvertErrorKey.CORRUPTED_FILE -> R.string.convert_err_corrupted
        ConvertErrorKey.EMPTY_FILE -> R.string.convert_err_empty
        ConvertErrorKey.INSUFFICIENT_STORAGE -> R.string.convert_err_storage
        ConvertErrorKey.OUT_OF_MEMORY -> R.string.convert_err_oom
        ConvertErrorKey.VERIFICATION_FAILED -> R.string.convert_err_verification
        ConvertErrorKey.GENERIC -> R.string.convert_err_generic
    }
