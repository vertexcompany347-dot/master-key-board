package com.smartkey.keyboard.ui.screens

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartkey.keyboard.data.prefs.KeyFontStyle
import com.smartkey.keyboard.data.prefs.KeyShapeStyle
import com.smartkey.keyboard.data.prefs.KeySizePreset
import com.smartkey.keyboard.data.prefs.KeyboardConfig
import com.smartkey.keyboard.data.prefs.KeyboardThemePreset
import com.smartkey.keyboard.ui.components.LiveKeyboardPreview

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomizeKeyboardScreen(
    config: KeyboardConfig,
    onUpdateConfig: ((KeyboardConfig) -> KeyboardConfig) -> Unit,
    onResetDefaults: () -> Unit,
    onOpenClipboardTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Customize Keyboard",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Themes, custom colors, shapes, fonts & sizes",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onResetDefaults) {
                Text("Reset")
            }
        }

        // Live Preview
        LiveKeyboardPreview(
            config = config,
            onClipboardIconClick = onOpenClipboardTab
        )

        // Theme Presets
        SectionCard(title = "Color Theme") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KeyboardThemePreset.entries.forEach { preset ->
                    val selected = config.themePreset == preset
                    Surface(
                        modifier = Modifier
                            .width(116.dp)
                            .clickable {
                                onUpdateConfig { it.copy(themePreset = preset) }
                            },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            if (selected) 2.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                        ),
                        color = Color(preset.backgroundColor)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.keyColor))
                                )
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.accentColor))
                                )
                            }
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(preset.keyTextColor),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (config.themePreset == KeyboardThemePreset.CUSTOM) {
                Spacer(Modifier.height(10.dp))
                ColorPalettePicker(
                    label = "Background Color",
                    selectedColor = config.customBackgroundColor,
                    palette = listOf("#0F172A", "#000000", "#1E1B4B", "#18181B", "#F1F5F9", "#FFF7ED"),
                    onSelect = { c -> onUpdateConfig { it.copy(customBackgroundColor = c) } }
                )
                ColorPalettePicker(
                    label = "Key Surface Color",
                    selectedColor = config.customKeyColor,
                    palette = listOf("#26334A", "#1F2937", "#312E81", "#27272A", "#FFFFFF", "#FDE68A"),
                    onSelect = { c -> onUpdateConfig { it.copy(customKeyColor = c) } }
                )
                ColorPalettePicker(
                    label = "Accent Color",
                    selectedColor = config.customAccentColor,
                    palette = listOf("#6366F1", "#06B6D4", "#10B981", "#F43F5E", "#F59E0B", "#EC4899"),
                    onSelect = { c -> onUpdateConfig { it.copy(customAccentColor = c) } }
                )
                ColorPalettePicker(
                    label = "Key Text Color",
                    selectedColor = config.customKeyTextColor,
                    palette = listOf("#F8FAFC", "#E2E8F0", "#0F172A", "#22D3EE", "#FEF08A"),
                    onSelect = { c -> onUpdateConfig { it.copy(customKeyTextColor = c) } }
                )
            }
        }

        // Button Shape
        SectionCard(title = "Button Shape") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KeyShapeStyle.entries.forEach { shape ->
                    FilterChip(
                        selected = config.keyShape == shape,
                        onClick = { onUpdateConfig { it.copy(keyShape = shape) } },
                        label = { Text(shape.displayName) }
                    )
                }
            }
        }

        // Font Style
        SectionCard(title = "Key Font") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KeyFontStyle.entries.forEach { font ->
                    FilterChip(
                        selected = config.fontStyle == font,
                        onClick = { onUpdateConfig { it.copy(fontStyle = font) } },
                        label = { Text(font.displayName) }
                    )
                }
            }
        }

        // Key Size
        SectionCard(title = "Key Size & Height") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KeySizePreset.entries.forEach { size ->
                    FilterChip(
                        selected = config.keySize == size,
                        onClick = { onUpdateConfig { it.copy(keySize = size) } },
                        label = { Text("${size.displayName} (${size.keyHeightDp}dp)") }
                    )
                }
            }
        }

        // Layout Options
        SectionCard(title = "Layout Options") {
            ToggleOptionRow(
                title = "Dedicated Number Row",
                subtitle = "Always display 1–0 above the QWERTY row",
                checked = config.showNumberRow,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(showNumberRow = checked) } }
            )
            ToggleOptionRow(
                title = "Keypress Popup Preview",
                subtitle = "Show floating character bubble when tapping a key",
                checked = config.showKeyPopup,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(showKeyPopup = checked) } }
            )
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            content()
        }
    }
}

@Composable
private fun ColorPalettePicker(
    label: String,
    selectedColor: Int,
    palette: List<String>,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            palette.forEach { hex ->
                val colorInt = AndroidColor.parseColor(hex)
                val selected = selectedColor == colorInt
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(colorInt))
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { onSelect(colorInt) }
                )
            }
        }
    }
}

@Composable
private fun ToggleOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
