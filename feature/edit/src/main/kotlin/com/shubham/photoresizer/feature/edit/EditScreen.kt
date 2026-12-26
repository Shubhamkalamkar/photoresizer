package com.shubham.photoresizer.feature.edit

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import com.shubham.photoresizer.core.designsystem.components.MetricComparisonCard
import com.shubham.photoresizer.core.designsystem.components.ProcessingDialog
import com.shubham.photoresizer.core.designsystem.components.VerificationBanner
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums
import com.shubham.photoresizer.core.image.edit.CropAspectRatio
import com.shubham.photoresizer.core.image.edit.EditStage
import com.shubham.photoresizer.core.media.picker.PhotoPickerRequests

@Composable
fun EditScreen(
    viewModel: EditViewModel,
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
                is EditEffect.LaunchSafSave -> {
                    pendingSafMimeType = effect.mimeType
                    safLauncher.launch(effect.suggestedName)
                }
                is EditEffect.LaunchShareSheet -> {
                    try {
                        context.startActivity(effect.intent)
                    } catch (_: ActivityNotFoundException) {
                        snackbarHostState.showSnackbar(context.getString(R.string.edit_toast_share_failed))
                    }
                }
                is EditEffect.ShowMessage -> {
                    val res = when (effect.key) {
                        EditToastKey.SAVED_TO_GALLERY -> R.string.edit_toast_saved_gallery
                        EditToastKey.SAVED_VIA_SAF -> R.string.edit_toast_saved_saf
                        EditToastKey.SAVE_FAILED -> R.string.edit_toast_save_failed
                        EditToastKey.SHARE_FAILED -> R.string.edit_toast_share_failed
                        EditToastKey.CANCELLED -> R.string.edit_toast_cancelled
                    }
                    snackbarHostState.showSnackbar(context.getString(res))
                }
                EditEffect.NavigateBack -> onNavigateBack()
            }
        }
    }

    BackHandler { viewModel.onNavigateBackRequested() }

    if (state.showDiscardDialog) {
        ConfirmDiscardDialog(
            title = stringResource(R.string.edit_discard_title),
            message = stringResource(R.string.edit_discard_message),
            confirmLabel = stringResource(R.string.edit_discard_confirm),
            onConfirm = viewModel::onConfirmDiscard,
            onDismiss = viewModel::onDismissDiscardDialog,
        )
    }

    val phase = state.phase
    if (phase is EditPhase.Processing || phase is EditPhase.Cancelling) {
        val stage = (phase as? EditPhase.Processing)?.stage ?: EditStage.PREPARING
        ProcessingDialog(
            stageLabel = stringResource(stageRes(stage)),
            isCancelling = phase is EditPhase.Cancelling,
            onCancel = viewModel::onCancelProcessing,
        )
    }

    AppScaffold(
        title = stringResource(R.string.edit_screen_title),
        onNavigateBack = viewModel::onNavigateBackRequested,
        snackbarHostState = snackbarHostState,
        actions = {
            if (phase is EditPhase.Configuring) {
                IconButton(onClick = viewModel::onUndo, enabled = state.session.canUndo) {
                    Icon(painterResource(DsR.drawable.ic_undo), contentDescription = stringResource(R.string.edit_cd_undo))
                }
                IconButton(onClick = viewModel::onReset, enabled = state.session.hasChanges) {
                    Icon(painterResource(DsR.drawable.ic_reset), contentDescription = stringResource(R.string.edit_cd_reset))
                }
            }
        },
        bottomBar = when (phase) {
            is EditPhase.Configuring -> {
                {
                    Button(
                        onClick = viewModel::onApplyEdits,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(stringResource(R.string.edit_action_apply))
                    }
                }
            }
            is EditPhase.VerifiedResult -> {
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
                                        stringResource(R.string.edit_action_save)
                                    } else {
                                        stringResource(R.string.edit_action_save_as)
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
                                Text(stringResource(R.string.edit_action_share))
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
                                Text(stringResource(R.string.edit_action_save_as_folder))
                            }
                        }
                    }
                }
            }
            else -> null
        },
    ) { innerPadding ->
        when (phase) {
            EditPhase.Idle -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                EmptyStateView(
                    title = stringResource(R.string.edit_pick_title),
                    message = stringResource(R.string.edit_pick_subtitle),
                    iconRes = DsR.drawable.ic_crop,
                    actionLabel = stringResource(R.string.edit_action_pick),
                    onActionClick = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                )
            }

            EditPhase.LoadingMetadata -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                CircularProgressIndicator()
            }

            is EditPhase.Error -> Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                ErrorStateView(
                    title = stringResource(R.string.edit_error_title),
                    message = stringResource(errorRes(phase.errorKey)),
                    retryLabel = stringResource(R.string.edit_action_pick_another),
                    onRetry = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                )
            }

            is EditPhase.Configuring,
            is EditPhase.Processing,
            is EditPhase.Cancelling,
            -> {
                val preview = state.transformedPreview
                val predicted = state.predictedOutputDimensions
                Column(
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(Spacing.md),
                ) {
                    if (preview != null) {
                        InteractiveCropCanvas(
                            previewBitmap = preview,
                            cropRect = state.cropRect,
                            onCropDragStarted = viewModel::onCropDragStarted,
                            onCropRectChanged = viewModel::onCropRectChanged,
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                        ) { CircularProgressIndicator() }
                    }

                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (predicted != null) {
                            Text(
                                text = stringResource(
                                    R.string.edit_predicted_output,
                                    UnitFormatter.formatDimensions(predicted.first, predicted.second),
                                ),
                                style = MaterialTheme.typography.labelLarge.tabularNums(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) }) {
                            Text(stringResource(R.string.edit_action_change_photo))
                        }
                    }

                    Text(stringResource(R.string.edit_section_aspect_ratio), style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        items(CropAspectRatio.entries) { ratio ->
                            FilterChip(
                                selected = ratio == state.session.aspectRatio,
                                onClick = { viewModel.onSelectAspectRatio(ratio) },
                                label = {
                                    Text(
                                        if (ratio == CropAspectRatio.FREE) stringResource(R.string.edit_ratio_free) else ratio.label,
                                    )
                                },
                            )
                        }
                    }

                    Text(stringResource(R.string.edit_section_rotate_flip), style = MaterialTheme.typography.titleMedium)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Spacing.xs),
                        ) {
                            TransformIconButton(DsR.drawable.ic_rotate_left, stringResource(R.string.edit_cd_rotate_left), viewModel::onRotateLeft)
                            TransformIconButton(DsR.drawable.ic_rotate_right, stringResource(R.string.edit_cd_rotate_right), viewModel::onRotateRight)
                            TransformIconButton(DsR.drawable.ic_flip_h, stringResource(R.string.edit_cd_flip_h), viewModel::onFlipHorizontal)
                            TransformIconButton(DsR.drawable.ic_flip_v, stringResource(R.string.edit_cd_flip_v), viewModel::onFlipVertical)
                        }
                    }

                    Text(stringResource(R.string.edit_section_export), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        ImageFormat.entries.forEach { format ->
                            FilterChip(
                                selected = format == state.outputFormat,
                                onClick = { viewModel.onFormatChanged(format) },
                                label = { Text(format.displayName) },
                            )
                        }
                    }
                    if (state.outputFormat.supportsLossyQuality) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.edit_label_quality), style = MaterialTheme.typography.bodyMedium)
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
                    }
                }
            }

            is EditPhase.VerifiedResult -> {
                val out = phase.output
                val receipt = out.receipt
                val meta = out.originalMetadata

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
                            if (phase.isSaved) R.string.edit_result_saved_title else R.string.edit_result_verified_title,
                        ),
                        message = stringResource(
                            R.string.edit_result_verified_msg,
                            UnitFormatter.formatDimensions(receipt.widthPx, receipt.heightPx),
                            UnitFormatter.formatBytes(receipt.actualBytes, state.kbUnitStandard),
                        ),
                        tone = BannerTone.SUCCESS,
                    )
                    BeforeAfterPreview(
                        originalBitmap = state.previewOriginal,
                        outputBitmap = state.previewOutput,
                        showCheckerboard = out.outputSpec.expectedFormat.supportsTransparency,
                    )
                    MetricComparisonCard(
                        rows = listOf(
                            ComparisonMetricRow(
                                label = stringResource(R.string.edit_metric_dimensions),
                                originalValue = UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx),
                                outputValue = UnitFormatter.formatDimensions(receipt.widthPx, receipt.heightPx),
                            ),
                            ComparisonMetricRow(
                                label = stringResource(R.string.edit_metric_size),
                                originalValue = UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard),
                                outputValue = UnitFormatter.formatBytes(receipt.actualBytes, state.kbUnitStandard),
                                highlightPositive = receipt.actualBytes < meta.byteSize,
                            ),
                            ComparisonMetricRow(
                                label = stringResource(R.string.edit_metric_format),
                                originalValue = meta.detectedFormat?.displayName ?: meta.mimeType,
                                outputValue = out.outputSpec.expectedFormat.displayName,
                            ),
                        ),
                    )
                    OutlinedButton(onClick = viewModel::onEditAgain, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.edit_action_adjust))
                    }
                }
            }
        }
    }
}

@Composable
private fun TransformIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

private fun stageRes(stage: EditStage): Int =
    when (stage) {
        EditStage.PREPARING -> R.string.edit_stage_preparing
        EditStage.DECODING -> R.string.edit_stage_decoding
        EditStage.APPLYING_EDITS -> R.string.edit_stage_applying
        EditStage.ENCODING -> R.string.edit_stage_encoding
        EditStage.VERIFYING -> R.string.edit_stage_verifying
    }

private fun errorRes(key: EditErrorKey): Int =
    when (key) {
        EditErrorKey.PERMISSION_REVOKED -> R.string.edit_err_permission
        EditErrorKey.UNSUPPORTED_FORMAT -> R.string.edit_err_unsupported
        EditErrorKey.CORRUPTED_FILE -> R.string.edit_err_corrupted
        EditErrorKey.EMPTY_FILE -> R.string.edit_err_empty
        EditErrorKey.INSUFFICIENT_STORAGE -> R.string.edit_err_storage
        EditErrorKey.OUT_OF_MEMORY -> R.string.edit_err_oom
        EditErrorKey.VERIFICATION_FAILED -> R.string.edit_err_verification
        EditErrorKey.GENERIC -> R.string.edit_err_generic
    }
