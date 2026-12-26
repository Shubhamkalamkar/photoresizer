package com.shubham.photoresizer.feature.resize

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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shubham.photoresizer.core.common.format.UnitFormatter
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.validation.InputValidators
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
import com.shubham.photoresizer.core.designsystem.components.QuickChipOption
import com.shubham.photoresizer.core.designsystem.components.QuickPresetChipRow
import com.shubham.photoresizer.core.designsystem.components.UnitNumberField
import com.shubham.photoresizer.core.designsystem.components.VerificationBanner
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums
import com.shubham.photoresizer.core.image.model.ResamplingMode
import com.shubham.photoresizer.core.image.model.ResizeConfig
import com.shubham.photoresizer.core.image.resize.ResizeStage
import com.shubham.photoresizer.core.media.picker.PhotoPickerRequests

@Composable
fun ResizeScreen(
    viewModel: ResizeViewModel,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingSafMimeType by remember { mutableStateOf("image/jpeg") }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = PhotoPickerRequests.singleImageContract(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImagePicked(uri.toString())
        }
    }

    val safSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(pendingSafMimeType),
    ) { uri ->
        if (uri != null) {
            viewModel.onSafDocumentChosen(uri.toString())
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ResizeEffect.LaunchSafSave -> {
                    pendingSafMimeType = effect.mimeType
                    safSaveLauncher.launch(effect.suggestedName)
                }
                is ResizeEffect.LaunchShareSheet -> {
                    try {
                        context.startActivity(effect.intent)
                    } catch (_: ActivityNotFoundException) {
                        snackbarHostState.showSnackbar(context.getString(R.string.resize_toast_share_failed))
                    }
                }
                is ResizeEffect.ShowMessage -> {
                    val resId = when (effect.key) {
                        ResizeToastKey.SAVED_TO_GALLERY -> R.string.resize_toast_saved_gallery
                        ResizeToastKey.SAVED_VIA_SAF -> R.string.resize_toast_saved_saf
                        ResizeToastKey.SAVE_FAILED -> R.string.resize_toast_save_failed
                        ResizeToastKey.SHARE_FAILED -> R.string.resize_toast_share_failed
                        ResizeToastKey.CANCELLED -> R.string.resize_toast_cancelled
                    }
                    snackbarHostState.showSnackbar(context.getString(resId))
                }
                ResizeEffect.NavigateBack -> onNavigateBack()
            }
        }
    }

    BackHandler { viewModel.onNavigateBackRequested() }

    if (state.showDiscardDialog) {
        ConfirmDiscardDialog(
            title = stringResource(R.string.resize_discard_title),
            message = stringResource(R.string.resize_discard_message),
            confirmLabel = stringResource(R.string.resize_discard_confirm),
            onConfirm = viewModel::onConfirmDiscard,
            onDismiss = viewModel::onDismissDiscardDialog,
        )
    }

    val phase = state.phase
    if (phase is ResizePhase.Processing || phase is ResizePhase.Cancelling) {
        val stageText = if (phase is ResizePhase.Processing) {
            stringResource(stageLabelRes(phase.stage))
        } else {
            stringResource(R.string.resize_stage_preparing)
        }
        ProcessingDialog(
            stageLabel = stageText,
            detailText = stringResource(R.string.resize_processing_hint),
            isCancelling = phase is ResizePhase.Cancelling,
            onCancel = viewModel::onCancelProcessing,
        )
    }

    AppScaffold(
        title = stringResource(R.string.resize_screen_title),
        onNavigateBack = viewModel::onNavigateBackRequested,
        snackbarHostState = snackbarHostState,
        bottomBar = when (phase) {
            is ResizePhase.Configuring -> {
                {
                    Button(
                        onClick = viewModel::onStartResize,
                        enabled = state.canProcess,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.resize_action_process),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            is ResizePhase.VerifiedResult -> {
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
                                Icon(
                                    painter = painterResource(DsR.drawable.ic_save),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (state.supportsDirectGallerySave) {
                                        stringResource(R.string.resize_action_save)
                                    } else {
                                        stringResource(R.string.resize_action_save_as)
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
                                Icon(
                                    painter = painterResource(DsR.drawable.ic_share),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.resize_action_share))
                            }
                        }
                        if (state.supportsDirectGallerySave) {
                            TextButton(
                                onClick = viewModel::onSaveAsClicked,
                                enabled = !state.isSavingOrSharing,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    painter = painterResource(DsR.drawable.ic_folder),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.resize_action_save_as_folder))
                            }
                        }
                    }
                }
            }
            else -> null
        },
    ) { innerPadding ->
        when (phase) {
            ResizePhase.Idle -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    EmptyStateView(
                        title = stringResource(R.string.resize_pick_title),
                        message = stringResource(R.string.resize_pick_subtitle),
                        iconRes = DsR.drawable.ic_resize,
                        actionLabel = stringResource(R.string.resize_action_pick),
                        onActionClick = { imagePickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                    )
                }
            }

            ResizePhase.LoadingMetadata -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(Spacing.sm))
                        Text(
                            text = stringResource(R.string.resize_loading_metadata),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            is ResizePhase.Error -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    ErrorStateView(
                        title = stringResource(R.string.resize_error_title),
                        message = stringResource(errorMessageRes(phase.messageKey)),
                        retryLabel = stringResource(R.string.resize_action_pick_another),
                        onRetry = { imagePickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                    )
                }
            }

            is ResizePhase.Configuring,
            is ResizePhase.Processing,
            is ResizePhase.Cancelling,
            -> {
                ResizeConfigureContent(
                    state = state,
                    onChangeImage = { imagePickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                    onWidthChanged = viewModel::onWidthChanged,
                    onHeightChanged = viewModel::onHeightChanged,
                    onToggleAspectLock = viewModel::onToggleAspectLock,
                    onApplyScalePercent = viewModel::onApplyScalePercent,
                    onApplyLongestEdge = viewModel::onApplyLongestEdge,
                    onFormatChanged = viewModel::onFormatChanged,
                    onQualityChanged = viewModel::onQualityChanged,
                    onResamplingModeChanged = viewModel::onResamplingModeChanged,
                    onPaddingColorChanged = viewModel::onPaddingColorChanged,
                    modifier = Modifier.padding(innerPadding),
                )
            }

            is ResizePhase.VerifiedResult -> {
                ResizeResultContent(
                    state = state,
                    result = phase,
                    onEditAgain = viewModel::onEditAgain,
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
    }
}

@Composable
private fun ResizeConfigureContent(
    state: ResizeUiState,
    onChangeImage: () -> Unit,
    onWidthChanged: (String) -> Unit,
    onHeightChanged: (String) -> Unit,
    onToggleAspectLock: () -> Unit,
    onApplyScalePercent: (Int) -> Unit,
    onApplyLongestEdge: (Int) -> Unit,
    onFormatChanged: (ImageFormat) -> Unit,
    onQualityChanged: (Int) -> Unit,
    onResamplingModeChanged: (ResamplingMode) -> Unit,
    onPaddingColorChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val meta = state.sourceMetadata ?: return
    val sizeText = UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard)
    val dimText = UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx)
    val formatText = meta.detectedFormat?.displayName ?: meta.mimeType

    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.md),
    ) {
        ImageSourceSummaryCard(
            displayName = meta.displayName,
            metadataSummary = "$dimText • $sizeText • $formatText",
            onChangeImage = onChangeImage,
            thumbnailContent = state.sourceThumbnail?.let { thumb ->
                {
                    Image(
                        bitmap = thumb,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            },
        )

        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                text = stringResource(R.string.resize_section_dimensions),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                UnitNumberField(
                    value = state.widthText,
                    onValueChange = onWidthChanged,
                    label = stringResource(R.string.resize_label_width),
                    unitSuffix = "px",
                    errorText = state.widthError?.let { stringResource(validationErrorRes(it)) },
                    modifier = Modifier.weight(1f),
                )
                val lockDesc = stringResource(
                    if (state.keepAspectRatio) R.string.resize_cd_aspect_locked else R.string.resize_cd_aspect_unlocked,
                )
                IconButton(
                    onClick = onToggleAspectLock,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(48.dp)
                        .semantics { stateDescription = lockDesc },
                ) {
                    Icon(
                        painter = painterResource(
                            if (state.keepAspectRatio) DsR.drawable.ic_lock else DsR.drawable.ic_lock_open,
                        ),
                        contentDescription = stringResource(R.string.resize_cd_toggle_aspect_lock),
                        tint = if (state.keepAspectRatio) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                UnitNumberField(
                    value = state.heightText,
                    onValueChange = onHeightChanged,
                    label = stringResource(R.string.resize_label_height),
                    unitSuffix = "px",
                    errorText = state.heightError?.let { stringResource(validationErrorRes(it)) },
                    modifier = Modifier.weight(1f),
                )
            }

            if (state.showStretchWarning) {
                VerificationBanner(
                    title = stringResource(R.string.resize_stretch_warning_title),
                    message = stringResource(R.string.resize_stretch_warning_message),
                    tone = BannerTone.WARNING,
                )
            }

            val quickOptions = remember {
                listOf(
                    QuickChipOption("pct_50", "50%"),
                    QuickChipOption("pct_75", "75%"),
                    QuickChipOption("edge_1080", "1080 px"),
                    QuickChipOption("edge_1280", "1280 px"),
                    QuickChipOption("edge_1920", "1920 px"),
                )
            }
            QuickPresetChipRow(
                options = quickOptions,
                selectedValue = null,
                onSelect = { key ->
                    when (key) {
                        "pct_50" -> onApplyScalePercent(50)
                        "pct_75" -> onApplyScalePercent(75)
                        "edge_1080" -> onApplyLongestEdge(1080)
                        "edge_1280" -> onApplyLongestEdge(1280)
                        "edge_1920" -> onApplyLongestEdge(1920)
                    }
                },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                text = stringResource(R.string.resize_section_format),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                ImageFormat.entries.forEach { format ->
                    FilterChip(
                        selected = format == state.outputFormat,
                        onClick = { onFormatChanged(format) },
                        label = { Text(format.displayName) },
                    )
                }
            }

            if (state.outputFormat.supportsLossyQuality) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.resize_label_quality),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "${state.quality}%",
                        style = MaterialTheme.typography.titleSmall.tabularNums(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = state.quality.toFloat(),
                    onValueChange = { onQualityChanged(it.toInt()) },
                    valueRange = 10f..100f,
                )
            } else {
                Text(
                    text = stringResource(R.string.resize_png_lossless_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (meta.hasAlpha && state.outputFormat == ImageFormat.JPEG) {
                Text(
                    text = stringResource(R.string.resize_alpha_flatten_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ColorSwatchCircle(
                        colorArgb = ResizeConfig.WHITE_ARGB,
                        label = stringResource(R.string.resize_bg_white),
                        selected = state.paddingColorArgb == ResizeConfig.WHITE_ARGB,
                        onClick = { onPaddingColorChanged(ResizeConfig.WHITE_ARGB) },
                    )
                    ColorSwatchCircle(
                        colorArgb = ResizeConfig.LIGHT_GRAY_ARGB,
                        label = stringResource(R.string.resize_bg_gray),
                        selected = state.paddingColorArgb == ResizeConfig.LIGHT_GRAY_ARGB,
                        onClick = { onPaddingColorChanged(ResizeConfig.LIGHT_GRAY_ARGB) },
                    )
                    ColorSwatchCircle(
                        colorArgb = ResizeConfig.BLACK_ARGB,
                        label = stringResource(R.string.resize_bg_black),
                        selected = state.paddingColorArgb == ResizeConfig.BLACK_ARGB,
                        onClick = { onPaddingColorChanged(ResizeConfig.BLACK_ARGB) },
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                text = stringResource(R.string.resize_section_resampling),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FilterChip(
                    selected = state.resamplingMode == ResamplingMode.HIGH_QUALITY,
                    onClick = { onResamplingModeChanged(ResamplingMode.HIGH_QUALITY) },
                    label = { Text(stringResource(R.string.resize_resampling_high_quality)) },
                )
                FilterChip(
                    selected = state.resamplingMode == ResamplingMode.STANDARD,
                    onClick = { onResamplingModeChanged(ResamplingMode.STANDARD) },
                    label = { Text(stringResource(R.string.resize_resampling_standard)) },
                )
            }
        }

        Spacer(modifier = Modifier.height(Spacing.xs))
    }
}

@Composable
private fun ResizeResultContent(
    state: ResizeUiState,
    result: ResizePhase.VerifiedResult,
    onEditAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val output = result.output
    val receipt = output.receipt
    val meta = output.originalMetadata
    val deltaText = UnitFormatter.formatSizeChangePercent(meta.byteSize, receipt.actualBytes)

    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.md),
    ) {
        VerificationBanner(
            title = if (result.isSaved) {
                stringResource(R.string.resize_result_saved_title)
            } else {
                stringResource(R.string.resize_result_verified_title)
            },
            message = stringResource(
                R.string.resize_result_verified_message,
                UnitFormatter.formatBytes(receipt.actualBytes, state.kbUnitStandard),
                UnitFormatter.formatDimensions(receipt.widthPx, receipt.heightPx),
            ),
            tone = BannerTone.SUCCESS,
        )

        BeforeAfterPreview(
            originalBitmap = state.previewOriginal,
            outputBitmap = state.previewOutput,
            showCheckerboard = output.outputSpec.expectedFormat.supportsTransparency,
        )

        MetricComparisonCard(
            rows = listOf(
                ComparisonMetricRow(
                    label = stringResource(R.string.resize_metric_size),
                    originalValue = UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard),
                    outputValue = UnitFormatter.formatBytes(receipt.actualBytes, state.kbUnitStandard),
                    highlightPositive = receipt.actualBytes < meta.byteSize,
                ),
                ComparisonMetricRow(
                    label = stringResource(R.string.resize_metric_dimensions),
                    originalValue = UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx),
                    outputValue = UnitFormatter.formatDimensions(receipt.widthPx, receipt.heightPx),
                ),
                ComparisonMetricRow(
                    label = stringResource(R.string.resize_metric_format),
                    originalValue = meta.detectedFormat?.displayName ?: meta.mimeType,
                    outputValue = output.outputSpec.expectedFormat.displayName,
                ),
            ),
            deltaBadge = if (receipt.actualBytes < meta.byteSize) {
                stringResource(R.string.resize_metric_delta_badge, deltaText)
            } else {
                null
            },
        )

        OutlinedButton(
            onClick = onEditAgain,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.resize_action_adjust))
        }
    }
}

@Composable
private fun ColorSwatchCircle(
    colorArgb: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        border = BorderStroke(
            width = if (selected) 3.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        ),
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

private fun stageLabelRes(stage: ResizeStage): Int =
    when (stage) {
        ResizeStage.PREPARING -> R.string.resize_stage_preparing
        ResizeStage.DECODING -> R.string.resize_stage_decoding
        ResizeStage.RESIZING -> R.string.resize_stage_resizing
        ResizeStage.ENCODING -> R.string.resize_stage_encoding
        ResizeStage.VERIFYING -> R.string.resize_stage_verifying
    }

private fun validationErrorRes(reason: InputValidators.ValidationReason): Int =
    when (reason) {
        InputValidators.ValidationReason.EMPTY_VALUE -> R.string.resize_val_empty
        InputValidators.ValidationReason.NOT_A_NUMBER -> R.string.resize_val_not_number
        InputValidators.ValidationReason.TOO_SMALL -> R.string.resize_val_too_small
        InputValidators.ValidationReason.TOO_LARGE -> R.string.resize_val_too_large
        InputValidators.ValidationReason.EXCEEDS_MAX_PIXELS -> R.string.resize_val_max_pixels
    }

private fun errorMessageRes(key: ResizeErrorKey): Int =
    when (key) {
        ResizeErrorKey.PERMISSION_REVOKED -> R.string.resize_err_permission
        ResizeErrorKey.UNSUPPORTED_FORMAT -> R.string.resize_err_unsupported
        ResizeErrorKey.CORRUPTED_FILE -> R.string.resize_err_corrupted
        ResizeErrorKey.EMPTY_FILE -> R.string.resize_err_empty
        ResizeErrorKey.INSUFFICIENT_STORAGE -> R.string.resize_err_storage
        ResizeErrorKey.OUT_OF_MEMORY -> R.string.resize_err_oom
        ResizeErrorKey.EXCEEDS_PIXEL_LIMIT -> R.string.resize_val_max_pixels
        ResizeErrorKey.VERIFICATION_FAILED -> R.string.resize_err_verification
        ResizeErrorKey.SAVE_FAILED -> R.string.resize_toast_save_failed
        ResizeErrorKey.SHARE_FAILED -> R.string.resize_toast_share_failed
        ResizeErrorKey.GENERIC -> R.string.resize_err_generic
    }
