package com.shubham.photoresizer.feature.presets

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shubham.photoresizer.core.common.format.UnitFormatter
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.VerificationStatus
import com.shubham.photoresizer.core.data.presets.CheckState
import com.shubham.photoresizer.core.designsystem.R as DsR
import com.shubham.photoresizer.core.designsystem.components.AppScaffold
import com.shubham.photoresizer.core.designsystem.components.BannerTone
import com.shubham.photoresizer.core.designsystem.components.EmptyStateView
import com.shubham.photoresizer.core.designsystem.components.UnitNumberField
import com.shubham.photoresizer.core.designsystem.components.VerificationBanner
import com.shubham.photoresizer.core.designsystem.theme.AppTheme
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums
import com.shubham.photoresizer.core.media.picker.PhotoPickerRequests

@Composable
fun PresetsScreen(
    viewModel: PresetsViewModel,
    onNavigateBack: () -> Unit,
    onOpenCompress: () -> Unit,
    onOpenResize: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pickerLauncher = rememberLauncherForActivityResult(PhotoPickerRequests.singleImageContract()) { uri ->
        if (uri != null) viewModel.onImagePickedForCheck(uri.toString())
    }

    AppScaffold(
        title = stringResource(R.string.presets_screen_title),
        onNavigateBack = onNavigateBack,
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                CircularProgressIndicator()
            }
            return@AppScaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item(key = "disclaimer") {
                VerificationBanner(
                    title = stringResource(R.string.presets_disclaimer_title),
                    message = stringResource(R.string.presets_disclaimer_body),
                    tone = BannerTone.INFO,
                )
            }

            item(key = "checker") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                        modifier = Modifier.padding(Spacing.md),
                    ) {
                        Text(stringResource(R.string.presets_checker_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            state.selectedPresetForCheck?.labels?.forLanguage(state.language)
                                ?: stringResource(R.string.presets_checker_custom_mode),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (state.selectedPresetForCheck == null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                UnitNumberField(
                                    value = state.customWidthText,
                                    onValueChange = viewModel::onCustomWidthChanged,
                                    label = stringResource(R.string.presets_label_w),
                                    unitSuffix = "px",
                                    modifier = Modifier.weight(1f),
                                )
                                UnitNumberField(
                                    value = state.customHeightText,
                                    onValueChange = viewModel::onCustomHeightChanged,
                                    label = stringResource(R.string.presets_label_h),
                                    unitSuffix = "px",
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            UnitNumberField(
                                value = state.customMaxKbText,
                                onValueChange = viewModel::onCustomMaxKbChanged,
                                label = stringResource(R.string.presets_label_max_kb),
                                unitSuffix = "KB",
                                decimal = true,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                item {
                                    FilterChip(
                                        selected = state.customFormat == null,
                                        onClick = { viewModel.onCustomFormatChanged(null) },
                                        label = { Text(stringResource(R.string.presets_format_any)) },
                                    )
                                }
                                items(ImageFormat.entries) { format ->
                                    FilterChip(
                                        selected = state.customFormat == format,
                                        onClick = { viewModel.onCustomFormatChanged(format) },
                                        label = { Text(format.displayName) },
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { pickerLauncher.launch(PhotoPickerRequests.singleImageRequest()) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(
                                    if (state.checkedImage == null) R.string.presets_action_pick_check
                                    else R.string.presets_action_pick_another,
                                ),
                            )
                        }

                        if (state.checkError) {
                            VerificationBanner(
                                title = stringResource(R.string.presets_check_err_title),
                                message = stringResource(R.string.presets_check_err_msg),
                                tone = BannerTone.ERROR,
                            )
                        }

                        val meta = state.checkedImage
                        val res = state.checkResult
                        if (meta != null && res != null) {
                            Text(
                                "${UnitFormatter.formatDimensions(meta.orientedWidthPx, meta.orientedHeightPx)} • ${UnitFormatter.formatBytes(meta.byteSize, state.kbUnitStandard)} • ${meta.detectedFormat?.displayName ?: meta.mimeType}",
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                CheckChip(stringResource(R.string.presets_check_dim), res.dimensionCheck, Modifier.weight(1f))
                                CheckChip(stringResource(R.string.presets_check_size), res.fileSizeCheck, Modifier.weight(1f))
                                CheckChip(stringResource(R.string.presets_check_format), res.formatCheck, Modifier.weight(1f))
                            }
                            if (!res.overallPass) {
                                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    OutlinedButton(onClick = onOpenCompress, modifier = Modifier.weight(1f)) {
                                        Text(stringResource(R.string.presets_action_fix_compress))
                                    }
                                    OutlinedButton(onClick = onOpenResize, modifier = Modifier.weight(1f)) {
                                        Text(stringResource(R.string.presets_action_fix_resize))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "search_and_filter") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        label = { Text(stringResource(R.string.presets_search_hint)) },
                        leadingIcon = { Icon(painterResource(DsR.drawable.ic_search), null) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val categories = listOf(
                        PresetsUiState.CATEGORY_ALL to R.string.presets_cat_all,
                        PresetsUiState.CATEGORY_FORMS to R.string.presets_cat_forms,
                        PresetsUiState.CATEGORY_DOCUMENTS to R.string.presets_cat_documents,
                        PresetsUiState.CATEGORY_SOCIAL to R.string.presets_cat_social,
                        PresetsUiState.CATEGORY_COMMON to R.string.presets_cat_common,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        items(categories) { (key, labelRes) ->
                            FilterChip(
                                selected = state.selectedCategory == key,
                                onClick = { viewModel.onCategorySelected(key) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                }
            }

            if (state.filteredItems.isEmpty()) {
                item(key = "empty") {
                    EmptyStateView(
                        title = stringResource(R.string.presets_empty_title),
                        message = stringResource(R.string.presets_empty_msg),
                        iconRes = DsR.drawable.ic_presets,
                    )
                }
            } else {
                items(state.filteredItems, key = { it.preset.id }) { item ->
                    val preset = item.preset
                    val selected = state.selectedPresetForCheck?.id == preset.id
                    val specs = buildList {
                        if (preset.widthPx != null && preset.heightPx != null) {
                            add(UnitFormatter.formatDimensions(preset.widthPx!!, preset.heightPx!!))
                        }
                        if (preset.maxBytes != null) {
                            add("≤ ${UnitFormatter.formatBytes(preset.maxBytes!!, state.kbUnitStandard)}")
                        }
                        add(preset.parsedAllowedFormats().joinToString("/") { it.displayName })
                    }.joinToString(" • ")

                    val (badgeLabel, badgeBg, badgeFg) = when (item.verificationStatus) {
                        VerificationStatus.OFFICIAL_CURRENT -> Triple(
                            stringResource(R.string.presets_badge_verified, preset.verifiedAt.orEmpty()),
                            AppTheme.semantic.successContainer,
                            AppTheme.semantic.onSuccessContainer,
                        )
                        VerificationStatus.OFFICIAL_NEEDS_REVERIFICATION -> Triple(
                            stringResource(R.string.presets_badge_reverify),
                            AppTheme.semantic.warningContainer,
                            AppTheme.semantic.onWarningContainer,
                        )
                        VerificationStatus.GENERIC_TEMPLATE -> Triple(
                            stringResource(R.string.presets_badge_generic),
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        VerificationStatus.USER_CUSTOM -> Triple(
                            stringResource(R.string.presets_badge_custom),
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }

                    Surface(
                        onClick = { viewModel.onSelectPresetForCheck(if (selected) null else preset) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(Spacing.xxs),
                            modifier = Modifier.padding(Spacing.md),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = item.localizedTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(Spacing.xs))
                                Text(
                                    text = preset.region,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = specs,
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = badgeBg,
                                contentColor = badgeFg,
                            ) {
                                Text(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }

            state.catalogVersion?.let { ver ->
                item(key = "catalog_meta") {
                    Text(
                        text = stringResource(R.string.presets_catalog_meta, ver, state.catalogDate.orEmpty()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                }
            }
        }
    }
}

@Composable
private fun CheckChip(
    label: String,
    state: CheckState,
    modifier: Modifier = Modifier,
) {
    val semantic = AppTheme.semantic
    val (bg, fg, statusText) = when (state) {
        CheckState.PASS -> Triple(semantic.successContainer, semantic.onSuccessContainer, stringResource(R.string.presets_status_pass))
        CheckState.FAIL -> Triple(semantic.errorContainer, semantic.onErrorContainer, stringResource(R.string.presets_status_fail))
        CheckState.NOT_SPECIFIED -> Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, "—")
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        contentColor = fg,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall)
            Text(text = statusText, style = MaterialTheme.typography.labelLarge)
        }
    }
}
