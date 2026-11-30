package com.smartkey.keyboard.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartkey.keyboard.data.prefs.KeyFontStyle
import com.smartkey.keyboard.data.prefs.KeySizePreset
import com.smartkey.keyboard.data.prefs.KeyboardConfig

@Composable
fun LiveKeyboardPreview(
    config: KeyboardConfig,
    modifier: Modifier = Modifier,
    onClipboardIconClick: () -> Unit = {}
) {
    val colors = config.resolveColors()
    val bgColor = Color(colors.backgroundColor)
    val toolbarColor = Color(colors.toolbarColor)
    val keyColor = Color(colors.keyColor)
    val specialColor = Color(colors.specialKeyColor)
    val accentColor = Color(colors.accentColor)
    val keyTextColor = Color(colors.keyTextColor)
    val secondaryColor = Color(colors.secondaryTextColor)
    val accentTextColor = Color(colors.accentTextColor)

    val corner = config.keyShape.cornerRadiusDp.dp
    val keyHeight = when (config.keySize) {
        KeySizePreset.COMPACT -> 28.dp
        KeySizePreset.MEDIUM -> 32.dp
        KeySizePreset.LARGE -> 36.dp
        KeySizePreset.EXTRA_LARGE -> 40.dp
    }
    val fontSize = when (config.keySize) {
        KeySizePreset.COMPACT -> 12.sp
        KeySizePreset.MEDIUM -> 13.sp
        KeySizePreset.LARGE -> 14.sp
        KeySizePreset.EXTRA_LARGE -> 15.sp
    }
    val fontFamily = when (config.fontStyle) {
        KeyFontStyle.SANS -> FontFamily.SansSerif
        KeyFontStyle.ROUNDED_MEDIUM -> FontFamily.SansSerif
        KeyFontStyle.MONOSPACE -> FontFamily.Monospace
        KeyFontStyle.SERIF -> FontFamily.Serif
    }
    val fontWeight = if (config.fontStyle == KeyFontStyle.ROUNDED_MEDIUM) {
        FontWeight.SemiBold
    } else {
        FontWeight.Normal
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
    ) {
        // Mini Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(toolbarColor)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(keyColor)
                    .clickable { onClipboardIconClick() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.ContentPaste,
                    contentDescription = "Clipboard",
                    tint = keyTextColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Clipboard", color = keyTextColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.EmojiEmotions,
                contentDescription = null,
                tint = keyTextColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = null,
                tint = secondaryColor,
                modifier = Modifier.size(15.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 5.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (config.showNumberRow) {
                PreviewRow(
                    keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                    keyColor = keyColor,
                    textColor = keyTextColor,
                    corner = corner,
                    height = keyHeight,
                    fontSize = fontSize,
                    fontFamily = fontFamily,
                    fontWeight = fontWeight
                )
            }
            PreviewRow(
                keys = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
                keyColor = keyColor,
                textColor = keyTextColor,
                corner = corner,
                height = keyHeight,
                fontSize = fontSize,
                fontFamily = fontFamily,
                fontWeight = fontWeight
            )
            PreviewRow(
                keys = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
                keyColor = keyColor,
                textColor = keyTextColor,
                corner = corner,
                height = keyHeight,
                fontSize = fontSize,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                horizontalInset = 12.dp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PreviewKey("⇧", specialColor, keyTextColor, corner, keyHeight, 1.4f, fontSize, fontFamily, fontWeight)
                listOf("z", "x", "c", "v", "b", "n", "m").forEach {
                    PreviewKey(it, keyColor, keyTextColor, corner, keyHeight, 1f, fontSize, fontFamily, fontWeight)
                }
                PreviewKey("⌫", specialColor, keyTextColor, corner, keyHeight, 1.4f, fontSize, fontFamily, fontWeight)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PreviewKey("?123", specialColor, keyTextColor, corner, keyHeight, 1.4f, 10.sp, fontFamily, fontWeight)
                PreviewKey(",", specialColor, keyTextColor, corner, keyHeight, 0.9f, fontSize, fontFamily, fontWeight)
                PreviewKey("SmartKey", keyColor, secondaryColor, corner, keyHeight, 3.8f, 10.sp, fontFamily, fontWeight)
                PreviewKey(".", specialColor, keyTextColor, corner, keyHeight, 0.9f, fontSize, fontFamily, fontWeight)
                PreviewKey("↵", accentColor, accentTextColor, corner, keyHeight, 1.5f, fontSize, fontFamily, FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PreviewRow(
    keys: List<String>,
    keyColor: Color,
    textColor: Color,
    corner: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontFamily: FontFamily,
    fontWeight: FontWeight,
    horizontalInset: androidx.compose.ui.unit.Dp = 0.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalInset),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        keys.forEach { label ->
            PreviewKey(label, keyColor, textColor, corner, height, 1f, fontSize, fontFamily, fontWeight)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.PreviewKey(
    label: String,
    bg: Color,
    fg: Color,
    corner: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    weight: Float,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontFamily: FontFamily,
    fontWeight: FontWeight
) {
    Box(
        modifier = Modifier
            .weight(weight)
            .height(height)
            .clip(RoundedCornerShape(corner))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = fontSize,
            fontFamily = fontFamily,
            fontWeight = fontWeight,
            maxLines = 1
        )
    }
}
