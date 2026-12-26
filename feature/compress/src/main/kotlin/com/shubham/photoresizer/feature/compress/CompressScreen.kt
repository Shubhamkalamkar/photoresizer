package com.shubham.photoresizer.feature.compress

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
import com.shubham.photoresizer.core.common.validation.InputValidators
import com.shubham.photoresizer.core.designsystem.R as DsR
import com.shubham.photoresizer.core.designsystem.components.AppScaffold
import com.shubham.photoresizer.core.designsystem.components.BannerTone
import com.shubham.photoresizer.core.designsystem.components.BeforeAfterPreview
import com.shubham.photoresizer.core.designsystem.components.ComparisonMetricRow
import com.shubham.photoresizer.core.designsystem.components.ConfirmDiscardDialog
import com.shubham.photoresizer.core.designsystem.components.ContextualInfoSheet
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
import com.shubham.photoresizer.core.image.compress.CompressionOutcomeType
import com.shubham.photoresizer.core.image.compress.CompressionStage
import com.shubham.photoresizer.core.image.compress.TargetNotReachedReason
import com.shubham.photoresizer.core.image.model.ResizeConfig
import com.shubham.photoresizer.core.media.picker.PhotoPickerRequests

@Composable
fun CompressScreen(
    viewModel: CompressViewModel,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingSafMimeType by remember { mutableStateOf("image/jpeg") }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = PhotoPickerRequests.singleImageContract(),
    ) { uri ->
        if (uri != null) {
            viewModel.onImagePicked(uri.toString())
        }
    }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(pendingSafMimeType),
    ) { uri ->
        if (uri != null) {
            viewModel.onSafDocumentChosen(uri.toString())
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is CompressEffect.LaunchSafSave -> {
                    pendingSafMimeType = effect.mimeType
                    safLauncher.launch(effect.suggestedName)
                }
                is CompressEffect.LaunchShareSheet -> {
                    try {
                        context.startActivity(effect.intent)
                    } catch (_: ActivityNotFoundException) {
                        snackbarHostState.showSnackbar(context.getString(R.string.compress_toast_share_failed))
                    }
                }
                is CompressEffect.ShowMessage -> {
                    val resId = when (effect.key) {
                        CompressToastKey.SAVED_TO_GALLERY -> R.string.compress_toast_saved_gallery
                        CompressToastKey.SAVED_VIA_SAF -> R.string.compress_toast_saved_saf
                        CompressToastKey.SAVE_FAILED -> R.string.compress_toast_save_failed
                        CompressToastKey.SHARE_FAILED -> R.string.compress_toast_share_failed
                        CompressToastKey.CANCELLED -> R.string.compress_toast_cancelled
                    }
                    snackbarHostState.showSnackbar(context.getString(resId))
                }
                CompressEffect.NavigateBack -> onNavigateBack()
            }
        }
    }

    BackHandler { viewModel.onNavigateBackRequested() }

    if (state.showDiscardDialog) {
        ConfirmDiscardDialog(
            title = stringResource(R.string.compress_discard_title),
            message = stringResource(R.string.compress_discard_message),
            confirmLabel = stringResource(R.string.compress_discard_confirm),
            onConfirm = viewModel::onConfirmDiscard,
            onDismiss = viewModel::onDismissDiscardDialog,
        )
    }

    if (state.showKbInfoSheet) {
        ContextualInfoSheet(
            title = stringResource(R.string.compress_kb_info_title),
            body = stringResource(R.string.compress_kb_info_body),
            onDismiss = { viewModel.onToggleKbInfoSheet(false) },
        )
    }

    val phase = state.phase
    if (phase is CompressPhase.Processing || phase is CompressPhase.Cancelling) {
        val progressInfo = (phase as? CompressPhase.Processing)?.progress
        val detail = progressInfo?.let { info ->
            val measured = info.lastMeasuredBytes
            if (info.stage == CompressionStage.SEARCHING && info.attemptIndex > 0 && measured != null) {
                stringResource(
                    R.string.compress_attempt_detail,
                    info.attemptIndex,
                    UnitFormatter.formatBytes(measured, state.kbUnitStandard),
                )
            } else {
                stringResource(R.string.compress_processing_hint)
            }
        } ?: stringResource(R.string.compress_processing_hint)

        ProcessingDialog(
            stageLabel = stringResource(stageLabelRes(progressInfo?.stage ?: CompressionStage.PREPARING)),
            detailText = detail,
            isCancelling = phase is CompressPhase.Cancelling,
            onCancel = viewModel::onCancelProcessing,
        )
    }

    AppScaffold(
        title = stringResource(R.string.compress_screen_title),
        onNavigateBack = viewModel::onNavigateBackRequested,
        snackbarHostState = snackbarHostState,
        actions = {
            IconButton(onClick = { viewModel.onToggleKbInfoSheet(true) }) {
                Icon(
                    painter = painterResource(DsR.drawable.ic_info),
                    contentDescription = stringResource(R.string.compress_cd_kb_info),
                )
            }
        },
        bottomBar = when (phase) {
            is CompressPhase.Configuring -> {
                {
                    Button(
                        onClick = viewModel::onStartCompression,
                        enabled = state.canProcess,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.compress_action_process),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            is CompressPhase.VerifiedResult -> {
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
                                        stringResource(R.string.compress_action_save)
                                    } else {
                                        stringResource(R.string.compress_action_save_as)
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
                                Text(text = stringResource(R.string.compress_action_share))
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
                                Text(text = stringResource(R.string.compress_action_save_as_folder))
                            }
                        }
                    }
                }
            }
            else -> null
        },
    ) { innerPadding ->
        when (phase) {
            CompressPhase.Idle -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    EmptyStateView(
                        title = stringResource(R.string.compress_pick_title),
                        message = stringResource(R.string.compress_pick_subtitle),
                        iconRes = DsR.drawable.ic_compress,
                        actionLabel = stringResource(R.string.compress_action_pick),
                        onActionClick = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                    )
                }
            }

            CompressPhase.LoadingMetadata -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(Spacing.sm))
                        Text(text = stringResource(R.string.compress_loading_metadata))
                    }
                }
            }

            is CompressPhase.Error -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    ErrorStateView(
                        title = stringResource(R.string.compress_error_title),
                        message = stringResource(errorMessageRes(phase.errorKey)),
                        retryLabel = stringResource(R.string.compress_action_pick_another),
                        onRetry = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                    )
                }
            }

            is CompressPhase.Configuring,
            is CompressPhase.Processing,
            is CompressPhase.Cancelling,
            -> {
                CompressConfigureContent(
                    state = state,
                    onChangeImage = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                    onModeChanged = viewModel::onModeChanged,
                    onTargetValueChanged = viewModel::onTargetValueChanged,
                    onUnitToggle = viewModel::onUnitToggle,
                    onQuickTargetSelected = viewModel::onQuickTargetSelected,
                    onQualityPercentChanged = viewModel::onQualityPercentChanged,
                    onMinQualityChanged = viewModel::onMinQualityChanged,
                    onAllowDimensionReductionChanged = viewModel::onAllowDimensionReductionChanged,
                    onFormatChanged = viewModel::onFormatChanged,
                    onJpegBackgroundChanged = viewModel::onJpegBackgroundChanged,
                    modifier = Modifier.padding(innerPadding),
                )
            }

            is CompressPhase.VerifiedResult -> {
                CompressResultContent(
                    state = state,
                    phase = phase,
                    onAdjustSettings = viewModel::onAdjustSettings,
                    onRetryWithFormat = viewModel::onRetryWithFormat,
                    onRetryWithDimensionReduction = viewModel::onRetryWithDimensionReduction,
                    modifier = Modifier.padding(innerPadding),
                )
            }
        }
    }
}

@Composable
private fun CompressConfigureContent(
    state: CompressUiState,
    onChangeImage: () -> Unit,
    onModeChanged: (CompressUiMode) -> Unit,
    onTargetValueChanged: (String) -> Unit,
    onUnitToggle: (Boolean) -> Unit,
    onQuickTargetSelected: (String, Boolean) -> Unit,
    onQualityPercentChanged: (Int) -> Unit,
    onMinQualityChanged: (Int) -> Unit,
    onAllowDimensionReductionChanged: (Boolean) -> Unit,
    onFormatChanged: (ImageFormat) -> Unit,
    onJpegBackgroundChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val meta = state.sourceMetadata ?: return
    val sizeText = UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard)
    val dimText = UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx)
    val fmtText = meta.detectedFormat?.displayName ?: meta.mimeType

    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.md),
    ) {
        ImageSourceSummaryCard(
            displayName = meta.displayName,
            metadataSummary = "$dimText • $sizeText • $fmtText",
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

        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            FilterChip(
                selected = state.mode == CompressUiMode.TARGET_SIZE,
                onClick = { onModeChanged(CompressUiMode.TARGET_SIZE) },
                label = { Text(stringResource(R.string.compress_mode_target_size)) },
            )
            FilterChip(
                selected = state.mode == CompressUiMode.QUALITY_PERCENT,
                onClick = { onModeChanged(CompressUiMode.QUALITY_PERCENT) },
                label = { Text(stringResource(R.string.compress_mode_quality)) },
            )
        }

        if (state.mode == CompressUiMode.TARGET_SIZE) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    text = stringResource(R.string.compress_section_target),
                    style = MaterialTheme.typography.titleMedium,
                )
                val quickPresets = remember {
                    listOf(
                        QuickChipOption("20_KB", "20 KB"),
                        QuickChipOption("50_KB", "50 KB"),
                        QuickChipOption("100_KB", "100 KB"),
                        QuickChipOption("200_KB", "200 KB"),
                        QuickChipOption("500_KB", "500 KB"),
                        QuickChipOption("1_MB", "1 MB"),
                    )
                }
                val selectedChipKey = "${state.targetValueText}_${if (state.isMegabytes) "MB" else "KB"}"
                QuickPresetChipRow(
                    options = quickPresets,
                    selectedValue = selectedChipKey,
                    onSelect = { key ->
                        val parts = key.split("_")
                        onQuickTargetSelected(parts[0], parts[1] == "MB")
                    },
                )

                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    UnitNumberField(
                        value = state.targetValueText,
                        onValueChange = onTargetValueChanged,
                        label = stringResource(R.string.compress_label_max_size),
                        unitSuffix = if (state.isMegabytes) "MB" else "KB",
                        decimal = true,
                        errorText = state.targetError?.let { stringResource(validationErrorRes(it)) },
                        modifier = Modifier.weight(1f),
                    )
                    Column(modifier = Modifier.padding(top = 6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(
                                selected = !state.isMegabytes,
                                onClick = { onUnitToggle(false) },
                                label = { Text("KB") },
                            )
                            FilterChip(
                                selected = state.isMegabytes,
                                onClick = { onUnitToggle(true) },
                                label = { Text("MB") },
                            )
                        }
                    }
                }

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
                            Text(
                                text = stringResource(R.string.compress_toggle_downscale_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.compress_toggle_downscale_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(Spacing.sm))
                        Switch(
                            checked = state.allowDimensionReduction,
                            onCheckedChange = onAllowDimensionReductionChanged,
                        )
                    }
                }

                if (state.outputFormat.supportsLossyQuality) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.compress_label_min_quality),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "${state.minQuality}%",
                            style = MaterialTheme.typography.titleSmall.tabularNums(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = state.minQuality.toFloat(),
                        onValueChange = { onMinQualityChanged(it.toInt()) },
                        valueRange = 10f..75f,
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.compress_label_quality),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${state.qualityPercent}%",
                        style = MaterialTheme.typography.titleMedium.tabularNums(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = state.qualityPercent.toFloat(),
                    onValueChange = { onQualityPercentChanged(it.toInt()) },
                    valueRange = 10f..100f,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(
                text = stringResource(R.string.compress_section_format),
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

            if (state.showPngLosslessWarning) {
                VerificationBanner(
                    title = stringResource(R.string.compress_png_warning_title),
                    message = stringResource(R.string.compress_png_warning_message),
                    tone = BannerTone.WARNING,
                    actionLabel = stringResource(R.string.compress_action_switch_jpeg),
                    onActionClick = { onFormatChanged(ImageFormat.JPEG) },
                )
            }

            if (meta.hasAlpha && state.outputFormat == ImageFormat.JPEG) {
                Text(
                    text = stringResource(R.string.compress_alpha_flatten_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    BgSwatch(ResizeConfig.WHITE_ARGB, stringResource(R.string.compress_bg_white), state.jpegBackgroundColorArgb == ResizeConfig.WHITE_ARGB) {
                        onJpegBackgroundChanged(ResizeConfig.WHITE_ARGB)
                    }
                    BgSwatch(ResizeConfig.LIGHT_GRAY_ARGB, stringResource(R.string.compress_bg_gray), state.jpegBackgroundColorArgb == ResizeConfig.LIGHT_GRAY_ARGB) {
                        onJpegBackgroundChanged(ResizeConfig.LIGHT_GRAY_ARGB)
                    }
                    BgSwatch(ResizeConfig.BLACK_ARGB, stringResource(R.string.compress_bg_black), state.jpegBackgroundColorArgb == ResizeConfig.BLACK_ARGB) {
                        onJpegBackgroundChanged(ResizeConfig.BLACK_ARGB)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompressResultContent(
    state: CompressUiState,
    phase: CompressPhase.VerifiedResult,
    onAdjustSettings: () -> Unit,
    onRetryWithFormat: (ImageFormat) -> Unit,
    onRetryWithDimensionReduction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val result = phase.result
    val output = result.output
    val receipt = output.receipt
    val meta = output.originalMetadata
    val actualText = UnitFormatter.formatBytes(receipt.actualBytes, state.kbUnitStandard)
    val targetText = result.targetBytes?.let { UnitFormatter.formatBytes(it, state.kbUnitStandard) }
    val deltaText = UnitFormatter.formatSizeChangePercent(meta.byteSize, receipt.actualBytes)

    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.md),
    ) {
        when (result.outcome) {
            CompressionOutcomeType.ACHIEVED -> {
                val message = if (targetText != null) {
                    if (result.dimensionsReduced) {
                        stringResource(R.string.compress_result_achieved_scaled_msg, actualText, targetText, result.qualityUsed)
                    } else {
                        stringResource(R.string.compress_result_achieved_msg, actualText, targetText, result.qualityUsed)
                    }
                } else {
                    stringResource(R.string.compress_result_quality_msg, actualText, result.qualityUsed)
                }
                VerificationBanner(
                    title = if (phase.isSaved) {
                        stringResource(R.string.compress_result_saved_title)
                    } else {
                        stringResource(R.string.compress_result_achieved_title)
                    },
                    message = message,
                    tone = BannerTone.SUCCESS,
                )
            }

            CompressionOutcomeType.ALREADY_UNDER_TARGET -> {
                VerificationBanner(
                    title = stringResource(R.string.compress_result_under_title),
                    message = stringResource(
                        R.string.compress_result_under_msg,
                        actualText,
                        targetText.orEmpty(),
                    ),
                    tone = BannerTone.INFO,
                )
            }

            CompressionOutcomeType.TARGET_NOT_REACHED -> {
                val reasonMsg = when (result.notReachedReason) {
                    TargetNotReachedReason.LOSSLESS_FORMAT -> R.string.compress_reason_lossless
                    TargetNotReachedReason.QUALITY_FLOOR_REACHED -> R.string.compress_reason_quality_floor
                    TargetNotReachedReason.DIMENSION_FLOOR_REACHED -> R.string.compress_reason_dim_floor
                    TargetNotReachedReason.ATTEMPT_BUDGET_REACHED -> R.string.compress_reason_budget
                    TargetNotReachedReason.TIME_BUDGET_REACHED -> R.string.compress_reason_budget
                    null -> R.string.compress_reason_quality_floor
                }
                VerificationBanner(
                    title = stringResource(R.string.compress_result_not_reached_title),
                    message = stringResource(
                        R.string.compress_result_not_reached_msg,
                        actualText,
                        targetText.orEmpty(),
                        stringResource(reasonMsg),
                    ),
                    tone = BannerTone.WARNING,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    if (output.outputSpec.expectedFormat == ImageFormat.PNG) {
                        OutlinedButton(
                            onClick = { onRetryWithFormat(ImageFormat.JPEG) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.compress_action_switch_jpeg))
                        }
                        OutlinedButton(
                            onClick = { onRetryWithFormat(ImageFormat.WEBP) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.compress_action_switch_webp))
                        }
                    } else if (!state.allowDimensionReduction) {
                        OutlinedButton(
                            onClick = onRetryWithDimensionReduction,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.compress_action_enable_downscale_retry))
                        }
                    }
                }
            }
        }

        BeforeAfterPreview(
            originalBitmap = state.previewOriginal,
            outputBitmap = state.previewOutput,
            showCheckerboard = output.outputSpec.expectedFormat.supportsTransparency,
        )

        MetricComparisonCard(
            rows = listOf(
                ComparisonMetricRow(
                    label = stringResource(R.string.compress_metric_size),
                    originalValue = UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard),
                    outputValue = actualText,
                    highlightPositive = receipt.actualBytes < meta.byteSize,
                ),
                ComparisonMetricRow(
                    label = stringResource(R.string.compress_metric_dimensions),
                    originalValue = UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx),
                    outputValue = UnitFormatter.formatDimensions(receipt.widthPx, receipt.heightPx),
                ),
                ComparisonMetricRow(
                    label = stringResource(R.string.compress_metric_format),
                    originalValue = meta.detectedFormat?.displayName ?: meta.mimeType,
                    outputValue = output.outputSpec.expectedFormat.displayName,
                ),
                ComparisonMetricRow(
                    label = stringResource(R.string.compress_metric_attempts),
                    originalValue = "—",
                    outputValue = "${result.attemptsUsed}",
                ),
            ),
            deltaBadge = if (receipt.actualBytes < meta.byteSize) {
                stringResource(R.string.compress_metric_delta_badge, deltaText)
            } else {
                null
            },
        )

        OutlinedButton(
            onClick = onAdjustSettings,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.compress_action_adjust))
        }
    }
}

@Composable
private fun BgSwatch(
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

private fun stageLabelRes(stage: CompressionStage): Int =
    when (stage) {
        CompressionStage.PREPARING -> R.string.compress_stage_preparing
        CompressionStage.DECODING -> R.string.compress_stage_decoding
        CompressionStage.SEARCHING -> R.string.compress_stage_searching
        CompressionStage.VERIFYING -> R.string.compress_stage_verifying
    }

private fun validationErrorRes(reason: InputValidators.ValidationReason): Int =
    when (reason) {
        InputValidators.ValidationReason.EMPTY_VALUE -> R.string.compress_val_empty
        InputValidators.ValidationReason.NOT_A_NUMBER -> R.string.compress_val_not_number
        InputValidators.ValidationReason.TOO_SMALL -> R.string.compress_val_too_small
        InputValidators.ValidationReason.TOO_LARGE -> R.string.compress_val_too_large
        InputValidators.ValidationReason.EXCEEDS_MAX_PIXELS -> R.string.compress_val_too_large
    }

private fun errorMessageRes(key: CompressErrorKey): Int =
    when (key) {
        CompressErrorKey.PERMISSION_REVOKED -> R.string.compress_err_permission
        CompressErrorKey.UNSUPPORTED_FORMAT -> R.string.compress_err_unsupported
        CompressErrorKey.CORRUPTED_FILE -> R.string.compress_err_corrupted
        CompressErrorKey.EMPTY_FILE -> R.string.compress_err_empty
        CompressErrorKey.INSUFFICIENT_STORAGE -> R.string.compress_err_storage
        CompressErrorKey.OUT_OF_MEMORY -> R.string.compress_err_oom
        CompressErrorKey.VERIFICATION_FAILED -> R.string.compress_err_verification
        CompressErrorKey.GENERIC -> R.string.compress_err_generic
    }
