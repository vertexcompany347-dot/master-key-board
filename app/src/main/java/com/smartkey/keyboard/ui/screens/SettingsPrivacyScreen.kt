package com.smartkey.keyboard.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartkey.keyboard.auth.AuthUiState
import com.smartkey.keyboard.data.prefs.KeyboardConfig
import com.smartkey.keyboard.data.repository.ClipboardRepository
import kotlin.math.roundToInt

@Composable
fun SettingsPrivacyScreen(
    config: KeyboardConfig,
    activeEntryCount: Int,
    authState: AuthUiState.Authenticated,
    onVerifySession: () -> Unit,
    onSignOut: () -> Unit,
    onUpdateConfig: ((KeyboardConfig) -> KeyboardConfig) -> Unit,
    onClearAllData: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConfirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Settings & Privacy",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        // Sound & Vibration
        SettingsSection(title = "Sound & Vibration") {
            SettingsSwitchRow(
                title = "Keypress Sound",
                subtitle = "Play soft click audio on key taps",
                checked = config.soundEnabled,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(soundEnabled = checked) } }
            )
            if (config.soundEnabled) {
                Text(
                    text = "Sound Volume: ${(config.soundVolume * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = config.soundVolume,
                    onValueChange = { v -> onUpdateConfig { it.copy(soundVolume = v) } },
                    valueRange = 0.1f..1.0f
                )
            }

            SettingsSwitchRow(
                title = "Haptic Vibration",
                subtitle = "Vibrate gently on keypresses",
                checked = config.vibrationEnabled,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(vibrationEnabled = checked) } }
            )
            if (config.vibrationEnabled) {
                Text(
                    text = "Vibration Duration: ${config.vibrationDurationMs} ms",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = config.vibrationDurationMs.toFloat(),
                    onValueChange = { v -> onUpdateConfig { it.copy(vibrationDurationMs = v.roundToInt()) } },
                    valueRange = 10f..60f
                )
            }
        }

        // Typing Behavior
        SettingsSection(title = "Typing Behavior") {
            SettingsSwitchRow(
                title = "Auto-Capitalize Sentences",
                subtitle = "Automatically capitalize the start of a new sentence",
                checked = config.autoCapitalize,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(autoCapitalize = checked) } }
            )
            SettingsSwitchRow(
                title = "Double-Space Period",
                subtitle = "Tap Space twice quickly to insert a period and space",
                checked = config.doubleSpacePeriod,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(doubleSpacePeriod = checked) } }
            )
        }

        // Clipboard Storage & Retention
        SettingsSection(title = "Clipboard Storage & ${ClipboardRepository.RETENTION_HOURS}-Hour Retention") {
            SettingsSwitchRow(
                title = "Auto-Save Copied Text & Numbers",
                subtitle = "Automatically captures clipboard when SmartKey IME or app is active",
                checked = config.autoCaptureEnabled,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(autoCaptureEnabled = checked) } }
            )
            Text(
                text = "• Capacity: ${ClipboardRepository.MAX_ENTRIES} entries minimum ($activeEntryCount currently stored)\n" +
                    "• Retention Period: ${ClipboardRepository.RETENTION_HOURS} hours from copy time (never deleted immediately after pasting)\n" +
                    "• Paste & Swipe Lock: Pasting keeps items saved until expired or manually swiped/deleted",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Android 13, 14 & 15 Privacy & Security
        SettingsSection(title = "Privacy & Android 13–15 Restrictions") {
            SettingsSwitchRow(
                title = "Ignore Sensitive Clips (Android 13+)",
                subtitle = "Skip items flagged as passwords or sensitive via ClipDescription.EXTRA_IS_SENSITIVE",
                checked = config.ignoreSensitiveClips,
                onCheckedChange = { checked -> onUpdateConfig { it.copy(ignoreSensitiveClips = checked) } }
            )
            Text(
                text = "On-Device Clipboard Privacy:\n" +
                    "• Network access is used exclusively for admin-managed login, session verification, and one-device binding.\n" +
                    "• Clipboard history, copied phone numbers, and typed keystrokes stay strictly on your device in private Room SQLite storage and are never uploaded.\n" +
                    "• On Android 10–15, OS privacy rules block background clipboard access when another keyboard is active. SmartKey captures clips reliably while it is your active IME or focused window.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = { showConfirmClear = true },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Clear All Saved Clipboard Data")
            }
        }

        // Account, Device Binding & Offline Behavior
        SettingsSection(title = "Account & One-Device Binding") {
            Text(
                text = "Account: ${authState.session.email}\n" +
                    "Bound Installation Key: ${authState.session.deviceKeyHash.take(12)}…\n" +
                    "• Passwords and account status are managed solely by your administrator.\n" +
                    "• Once signed in online, keyboard and local clipboard features continue working offline. If an administrator disables your account or resets device binding while you are offline, the lock takes effect the next time the app connects to the server.\n" +
                    "• Uninstalling the app, clearing app data, or switching devices creates a new Android Keystore key and requires an admin binding reset.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onVerifySession,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Sync Status")
                }
                Button(
                    onClick = onSignOut,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Sign Out")
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showConfirmClear) {
        AlertDialog(
            onDismissRequest = { showConfirmClear = false },
            title = { Text("Delete All Clipboard Data?") },
            text = { Text("This permanently deletes all saved text entries and pinned phone numbers from local storage.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmClear = false
                        onClearAllData()
                    }
                ) {
                    Text("Delete All", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmClear = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingsSection(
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
private fun SettingsSwitchRow(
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
