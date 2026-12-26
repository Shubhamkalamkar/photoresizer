package com.shubham.photoresizer.core.designsystem.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shubham.photoresizer.core.designsystem.R
import com.shubham.photoresizer.core.designsystem.theme.AppTheme
import com.shubham.photoresizer.core.designsystem.theme.Spacing

enum class BannerTone {
    SUCCESS,
    INFO,
    WARNING,
    ERROR,
}

/**
 * Conveys verification and status using icon + container color + text (never color alone).
 */
@Composable
fun VerificationBanner(
    title: String,
    message: String,
    tone: BannerTone,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val semantic = AppTheme.semantic
    val (bg, fg, iconRes) = when (tone) {
        BannerTone.SUCCESS -> Triple(semantic.successContainer, semantic.onSuccessContainer, R.drawable.ic_check_circle)
        BannerTone.INFO -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            R.drawable.ic_info,
        )
        BannerTone.WARNING -> Triple(semantic.warningContainer, semantic.onWarningContainer, R.drawable.ic_warning)
        BannerTone.ERROR -> Triple(semantic.errorContainer, semantic.onErrorContainer, R.drawable.ic_error)
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = bg,
        contentColor = fg,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                if (tone == BannerTone.ERROR || tone == BannerTone.WARNING) {
                    liveRegion = LiveRegionMode.Polite
                }
            },
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(start = Spacing.md, top = Spacing.sm, bottom = Spacing.sm, end = Spacing.xs),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = fg,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Spacer(modifier = Modifier.width(Spacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = fg)
                Text(text = message, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.9f))
                if (actionLabel != null && onActionClick != null) {
                    TextButton(onClick = onActionClick) {
                        Text(text = actionLabel, color = fg)
                    }
                }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.ds_action_dismiss),
                        tint = fg,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
