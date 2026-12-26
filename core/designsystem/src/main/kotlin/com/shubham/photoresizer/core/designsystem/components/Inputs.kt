package com.shubham.photoresizer.core.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shubham.photoresizer.core.designsystem.theme.Spacing
import com.shubham.photoresizer.core.designsystem.theme.tabularNums

@Composable
fun UnitNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    unitSuffix: String,
    modifier: Modifier = Modifier,
    errorText: String? = null,
    enabled: Boolean = true,
    decimal: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        suffix = {
            Text(
                text = unitSuffix,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        isError = errorText != null,
        supportingText = if (errorText != null) {
            { Text(text = errorText, style = MaterialTheme.typography.bodySmall) }
        } else {
            null
        },
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.tabularNums(),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
        ),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "$label ($unitSuffix)"
            },
    )
}

data class QuickChipOption<T>(
    val value: T,
    val label: String,
)

@Composable
fun <T> QuickPresetChipRow(
    options: List<QuickChipOption<T>>,
    selectedValue: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 0.dp),
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        items(options, key = { it.label }) { option ->
            FilterChip(
                selected = option.value == selectedValue,
                onClick = { onSelect(option.value) },
                label = {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelLarge.tabularNums(),
                    )
                },
            )
        }
    }
}
