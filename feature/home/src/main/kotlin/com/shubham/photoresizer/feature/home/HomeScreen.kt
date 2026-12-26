package com.shubham.photoresizer.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shubham.photoresizer.core.common.format.UnitFormatter
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.ProcessingStatus
import com.shubham.photoresizer.core.common.model.ToolId
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.designsystem.R as DsR
import com.shubham.photoresizer.core.designsystem.components.BannerTone
import com.shubham.photoresizer.core.designsystem.components.EmptyStateView
import com.shubham.photoresizer.core.designsystem.components.PrimaryToolHeroCard
import com.shubham.photoresizer.core.designsystem.components.ToolCard
import com.shubham.photoresizer.core.designsystem.components.VerificationBanner
import com.shubham.photoresizer.core.designsystem.theme.AppTheme
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onToolClick: (ToolId) -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item(key = "header") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.home_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.semantics { heading() },
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(DsR.drawable.ic_shield_lock),
                                contentDescription = null,
                                tint = AppTheme.semantic.success,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.home_privacy_pill),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { onToolClick(ToolId.SETTINGS) }) {
                        Icon(
                            painter = painterResource(DsR.drawable.ic_settings),
                            contentDescription = stringResource(R.string.tool_settings_title),
                        )
                    }
                }
            }

            item(key = "recovery_notice") {
                AnimatedVisibility(visible = uiState.interruptedNotice != null) {
                    uiState.interruptedNotice?.let {
                        VerificationBanner(
                            title = stringResource(R.string.home_recovery_title),
                            message = stringResource(R.string.home_recovery_message),
                            tone = BannerTone.WARNING,
                            onDismiss = onDismissNotice,
                        )
                    }
                }
            }

            uiState.primaryTool?.let { primary ->
                item(key = "primary_tool") {
                    PrimaryToolHeroCard(
                        title = stringResource(R.string.tool_compress_title),
                        subtitle = stringResource(R.string.tool_compress_subtitle),
                        badgeLabel = stringResource(R.string.tool_compress_badge),
                        ctaLabel = stringResource(R.string.tool_compress_cta),
                        iconRes = DsR.drawable.ic_compress,
                        onClick = { onToolClick(primary.id) },
                    )
                }
            }

            item(key = "core_tools_section") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        text = stringResource(R.string.home_section_core_tools),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.semantics { heading() },
                    )
                    val firstRow = uiState.coreTools.take(2)
                    val secondRow = uiState.coreTools.drop(2)
                    if (firstRow.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            firstRow.forEach { tool ->
                                HomeGridToolCard(
                                    toolId = tool.id,
                                    onClick = { onToolClick(tool.id) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (firstRow.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                    if (secondRow.isNotEmpty()) {
                        secondRow.forEach { tool ->
                            HomeCompactToolCard(
                                toolId = tool.id,
                                onClick = { onToolClick(tool.id) },
                            )
                        }
                    }
                }
            }

            item(key = "utilities_section") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        text = stringResource(R.string.home_section_utilities),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.semantics { heading() },
                    )
                    uiState.utilityTools
                        .filterNot { it.id == ToolId.SETTINGS }
                        .forEach { tool ->
                            HomeCompactToolCard(
                                toolId = tool.id,
                                onClick = { onToolClick(tool.id) },
                            )
                        }
                }
            }

            item(key = "recent_activity") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.home_section_recent),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (uiState.recentEntries.isNotEmpty()) {
                            TextButton(onClick = { onToolClick(ToolId.HISTORY) }) {
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.home_view_recent_count,
                                        uiState.recentEntries.size,
                                        uiState.recentEntries.size,
                                    ),
                                )
                            }
                        }
                    }

                    if (uiState.recentEntries.isEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        ) {
                            EmptyStateView(
                                title = stringResource(R.string.home_recent_empty_title),
                                message = stringResource(R.string.home_recent_empty_message),
                                iconRes = DsR.drawable.ic_history,
                            )
                        }
                    } else {
                        uiState.recentEntries.forEach { entry ->
                            RecentEntryRow(
                                entry = entry,
                                kbUnitStandard = uiState.kbUnitStandard,
                                onClick = { onToolClick(ToolId.HISTORY) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeGridToolCard(
    toolId: ToolId,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (title, subtitle, icon) = toolDisplayMeta(toolId)
    ToolCard(
        title = title,
        subtitle = subtitle,
        iconRes = icon,
        onClick = onClick,
        compact = false,
        modifier = modifier,
    )
}

@Composable
private fun HomeCompactToolCard(
    toolId: ToolId,
    onClick: () -> Unit,
) {
    val (title, subtitle, icon) = toolDisplayMeta(toolId)
    ToolCard(
        title = title,
        subtitle = subtitle,
        iconRes = icon,
        onClick = onClick,
        compact = true,
    )
}

@Composable
private fun toolDisplayMeta(toolId: ToolId): Triple<String, String, Int> =
    when (toolId) {
        ToolId.COMPRESS -> Triple(
            stringResource(R.string.tool_compress_title),
            stringResource(R.string.tool_compress_subtitle),
            DsR.drawable.ic_compress,
        )
        ToolId.RESIZE -> Triple(
            stringResource(R.string.tool_resize_title),
            stringResource(R.string.tool_resize_subtitle),
            DsR.drawable.ic_resize,
        )
        ToolId.CONVERT -> Triple(
            stringResource(R.string.tool_convert_title),
            stringResource(R.string.tool_convert_subtitle),
            DsR.drawable.ic_convert,
        )
        ToolId.EDIT -> Triple(
            stringResource(R.string.tool_edit_title),
            stringResource(R.string.tool_edit_subtitle),
            DsR.drawable.ic_crop,
        )
        ToolId.PRESETS -> Triple(
            stringResource(R.string.tool_presets_title),
            stringResource(R.string.tool_presets_subtitle),
            DsR.drawable.ic_presets,
        )
        ToolId.HISTORY -> Triple(
            stringResource(R.string.tool_history_title),
            stringResource(R.string.tool_history_subtitle),
            DsR.drawable.ic_history,
        )
        ToolId.SETTINGS -> Triple(
            stringResource(R.string.tool_settings_title),
            stringResource(R.string.tool_settings_subtitle),
            DsR.drawable.ic_settings,
        )
        ToolId.IMAGE_TO_PDF,
        ToolId.PASSPORT_SHEET,
        ToolId.SIGNATURE_PREP,
        ToolId.BATCH,
        -> Triple(
            stringResource(R.string.tool_presets_title),
            stringResource(R.string.tool_presets_subtitle),
            DsR.drawable.ic_presets,
        )
    }

@Composable
private fun RecentEntryRow(
    entry: HistoryEntry,
    kbUnitStandard: com.shubham.photoresizer.core.common.model.KbUnitStandard,
    onClick: () -> Unit,
) {
    val statusLabel = when (entry.status) {
        ProcessingStatus.COMPLETED -> stringResource(R.string.status_completed)
        ProcessingStatus.INTERRUPTED -> stringResource(R.string.status_interrupted)
        ProcessingStatus.CANCELLED -> stringResource(R.string.status_cancelled)
        ProcessingStatus.FAILED -> stringResource(R.string.status_failed)
        else -> stringResource(R.string.status_other)
    }
    val opLabel = when (entry.operationType) {
        OperationType.COMPRESS -> stringResource(R.string.tool_compress_title)
        OperationType.RESIZE -> stringResource(R.string.tool_resize_title)
        OperationType.CONVERT -> stringResource(R.string.tool_convert_title)
        OperationType.EDIT -> stringResource(R.string.tool_edit_title)
        else -> stringResource(R.string.home_recent_generic_task)
    }
    val sizeText = entry.outputBytes?.let { UnitFormatter.formatBytes(it, kbUnitStandard) }

    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.inputLabel,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (sizeText != null) "$opLabel • $sizeText" else opLabel,
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (entry.status == ProcessingStatus.INTERRUPTED) {
                    AppTheme.semantic.warningContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                contentColor = if (entry.status == ProcessingStatus.INTERRUPTED) {
                    AppTheme.semantic.onWarningContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}
