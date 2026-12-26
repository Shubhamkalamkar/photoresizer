package com.shubham.photoresizer.feature.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.ThemeMode
import com.shubham.photoresizer.core.designsystem.components.AppScaffold
import com.shubham.photoresizer.core.designsystem.components.ContextualInfoSheet
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    appVersionName: String,
    onApplyLocale: (AppLanguage) -> Unit,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = state.preferences
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    if (state.showPrivacySheet) {
        ContextualInfoSheet(
            title = stringResource(R.string.settings_privacy_sheet_title),
            body = stringResource(R.string.settings_privacy_sheet_body),
            onDismiss = { viewModel.setShowPrivacySheet(false) },
        )
    }

    if (state.showLicensesSheet) {
        ContextualInfoSheet(
            title = stringResource(R.string.settings_licenses_title),
            body = stringResource(R.string.settings_licenses_body),
            onDismiss = { viewModel.setShowLicensesSheet(false) },
        )
    }

    AppScaffold(
        title = stringResource(R.string.settings_screen_title),
        onNavigateBack = onNavigateBack,
        snackbarHostState = snackbarHostState,
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(Spacing.md),
        ) {
            SettingsCard(title = stringResource(R.string.settings_section_language)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = lang == prefs.language,
                            onClick = { viewModel.setLanguage(lang, onApplyLocale) },
                            label = { Text(lang.nativeLabel) },
                        )
                    }
                }
            }

            SettingsCard(title = stringResource(R.string.settings_section_appearance)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    ThemeMode.entries.forEach { mode ->
                        val labelRes = when (mode) {
                            ThemeMode.SYSTEM -> R.string.settings_theme_system
                            ThemeMode.LIGHT -> R.string.settings_theme_light
                            ThemeMode.DARK -> R.string.settings_theme_dark
                        }
                        FilterChip(
                            selected = mode == prefs.themeMode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Spacer(Modifier.height(Spacing.xs))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_dynamic_color_title), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.settings_dynamic_color_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(Spacing.sm))
                        Switch(checked = prefs.dynamicColorEnabled, onCheckedChange = viewModel::setDynamicColor)
                    }
                }
            }

            SettingsCard(title = stringResource(R.string.settings_section_defaults)) {
                Text(stringResource(R.string.settings_default_format), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    ImageFormat.entries.forEach { format ->
                        FilterChip(
                            selected = format == prefs.defaultFormat,
                            onClick = { viewModel.setDefaultFormat(format) },
                            label = { Text(format.displayName) },
                        )
                    }
                }

                Spacer(Modifier.height(Spacing.xs))
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.settings_default_quality), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${prefs.defaultQuality}%",
                        style = MaterialTheme.typography.titleSmall.tabularNums(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = prefs.defaultQuality.toFloat(),
                    onValueChange = { viewModel.setDefaultQuality(it.toInt()) },
                    valueRange = 20f..100f,
                )

                Spacer(Modifier.height(Spacing.xs))
                Text(stringResource(R.string.settings_kb_standard_label), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    FilterChip(
                        selected = prefs.kbUnitStandard == KbUnitStandard.DECIMAL_1000,
                        onClick = { viewModel.setKbUnitStandard(KbUnitStandard.DECIMAL_1000) },
                        label = { Text(stringResource(R.string.settings_kb_1000)) },
                    )
                    FilterChip(
                        selected = prefs.kbUnitStandard == KbUnitStandard.BINARY_1024,
                        onClick = { viewModel.setKbUnitStandard(KbUnitStandard.BINARY_1024) },
                        label = { Text(stringResource(R.string.settings_kb_1024)) },
                    )
                }
                Text(
                    stringResource(R.string.settings_kb_standard_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsCard(title = stringResource(R.string.settings_section_privacy_about)) {
                OutlinedButton(
                    onClick = { viewModel.setShowPrivacySheet(true) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_action_privacy_policy))
                }
                OutlinedButton(
                    onClick = { viewModel.setShowLicensesSheet(true) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_action_licenses))
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SENDTO).apply {
                            data = Uri.parse("mailto:")
                            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.settings_feedback_subject, appVersionName))
                        }
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            scope.launch {
                                snackbarHostState.showSnackbar(context.getString(R.string.settings_feedback_unavailable))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_action_feedback))
                }
                Text(
                    text = stringResource(R.string.settings_version_label, appVersionName),
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            modifier = Modifier.padding(Spacing.md),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
