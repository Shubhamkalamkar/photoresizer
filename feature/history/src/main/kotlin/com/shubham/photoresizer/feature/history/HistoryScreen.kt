package com.shubham.photoresizer.feature.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shubham.photoresizer.core.common.format.UnitFormatter
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.ProcessingStatus
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.designsystem.R as DsR
import com.shubham.photoresizer.core.designsystem.components.AppScaffold
import com.shubham.photoresizer.core.designsystem.components.ConfirmDiscardDialog
import com.shubham.photoresizer.core.designsystem.components.EmptyStateView
import com.shubham.photoresizer.core.designsystem.theme.AppTheme
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums
import java.text.DateFormat
import java.util.Date

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dateFormatter = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    if (state.showClearConfirmDialog) {
        ConfirmDiscardDialog(
            title = stringResource(R.string.history_clear_title),
            message = stringResource(R.string.history_clear_message),
            confirmLabel = stringResource(R.string.history_clear_confirm),
            onConfirm = viewModel::onConfirmClear,
            onDismiss = viewModel::onDismissClearDialog,
        )
    }

    AppScaffold(
        title = stringResource(R.string.history_screen_title),
        onNavigateBack = onNavigateBack,
        actions = {
            if (state.entries.isNotEmpty()) {
                IconButton(onClick = viewModel::onClearRequested) {
                    Icon(
                        painter = painterResource(DsR.drawable.ic_delete),
                        contentDescription = stringResource(R.string.history_cd_clear),
                    )
                }
            }
        },
    ) { innerPadding ->
        if (state.entries.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                EmptyStateView(
                    title = stringResource(R.string.history_empty_title),
                    message = stringResource(R.string.history_empty_message),
                    iconRes = DsR.drawable.ic_history,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                item(key = "privacy_note") {
                    Text(
                        text = stringResource(R.string.history_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(state.entries, key = { it.id }) { entry ->
                    HistoryEntryCard(
                        entry = entry,
                        formattedDate = dateFormatter.format(Date(entry.createdAtEpochMs)),
                        kbUnitStandard = state.kbUnitStandard,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryEntryCard(
    entry: HistoryEntry,
    formattedDate: String,
    kbUnitStandard: com.shubham.photoresizer.core.common.model.KbUnitStandard,
) {
    val (opLabelRes, iconRes) = when (entry.operationType) {
        OperationType.COMPRESS -> R.string.history_op_compress to DsR.drawable.ic_compress
        OperationType.RESIZE -> R.string.history_op_resize to DsR.drawable.ic_resize
        OperationType.CONVERT -> R.string.history_op_convert to DsR.drawable.ic_convert
        OperationType.EDIT -> R.string.history_op_edit to DsR.drawable.ic_crop
        else -> R.string.history_op_other to DsR.drawable.ic_info
    }

    val (statusRes, statusBg, statusFg) = when (entry.status) {
        ProcessingStatus.COMPLETED -> Triple(
            R.string.history_status_done,
            AppTheme.semantic.successContainer,
            AppTheme.semantic.onSuccessContainer,
        )
        ProcessingStatus.INTERRUPTED -> Triple(
            R.string.history_status_interrupted,
            AppTheme.semantic.warningContainer,
            AppTheme.semantic.onWarningContainer,
        )
        ProcessingStatus.CANCELLED -> Triple(
            R.string.history_status_cancelled,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProcessingStatus.FAILED -> Triple(
            R.string.history_status_failed,
            AppTheme.semantic.errorContainer,
            AppTheme.semantic.onErrorContainer,
        )
        else -> Triple(
            R.string.history_status_other,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    val detailParts = buildList {
        add(stringResource(opLabelRes))
        if (entry.outputWidthPx != null && entry.outputHeightPx != null) {
            add(UnitFormatter.formatDimensions(entry.outputWidthPx!!, entry.outputHeightPx!!))
        }
        entry.outputBytes?.let { add(UnitFormatter.formatBytes(it, kbUnitStandard)) }
        if (entry.inputBytes != null && entry.outputBytes != null && entry.inputBytes!! > 0L) {
            add(UnitFormatter.formatSizeChangePercent(entry.inputBytes!!, entry.outputBytes!!))
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(Spacing.md),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(Spacing.sm))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = entry.inputLabel,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(Spacing.xs))
                    Surface(shape = RoundedCornerShape(999.dp), color = statusBg, contentColor = statusFg) {
                        Text(
                            text = stringResource(statusRes),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = detailParts.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }
        }
    }
}
