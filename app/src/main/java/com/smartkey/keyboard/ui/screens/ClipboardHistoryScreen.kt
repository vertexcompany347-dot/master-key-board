package com.smartkey.keyboard.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartkey.keyboard.clipboard.PhoneNumberDetector
import com.smartkey.keyboard.data.db.ClipboardEntryEntity
import com.smartkey.keyboard.data.repository.ClipboardFilterMode
import com.smartkey.keyboard.data.repository.ClipboardRepository
import com.smartkey.keyboard.ui.components.ClipboardEntryCard

@Composable
fun ClipboardHistoryScreen(
    entries: List<ClipboardEntryEntity>,
    totalActiveCount: Int,
    searchQuery: String,
    filterMode: ClipboardFilterMode,
    nowMillis: Long,
    scratchpadText: String,
    onSearchQueryChange: (String) -> Unit,
    onFilterModeChange: (ClipboardFilterMode) -> Unit,
    onScratchpadChange: (String) -> Unit,
    onPaste: (ClipboardEntryEntity) -> Unit,
    onPasteSingleNumber: (String, Long?) -> Unit,
    onDeleteSingleNumber: (Long, Int, (List<String>) -> Unit) -> Unit,
    onPasteAllEntries: (List<ClipboardEntryEntity>) -> Unit,
    onDelete: (ClipboardEntryEntity) -> Unit,
    onClearAll: (includePinned: Boolean) -> Unit,
    onRefreshClipboard: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearDialog by remember { mutableStateOf(false) }
    var showScratchpad by remember { mutableStateOf(false) }
    var pickerTarget by remember { mutableStateOf<Pair<ClipboardEntryEntity, List<String>>?>(null) }
    var pickerSearchQuery by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))

        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Clipboard History",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$totalActiveCount / ${ClipboardRepository.MAX_ENTRIES} saved • ${ClipboardRepository.RETENTION_HOURS}h retention • Swipe left to delete",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onRefreshClipboard) {
                Icon(Icons.Default.Refresh, contentDescription = "Capture Current Clipboard")
            }

            IconButton(onClick = { showScratchpad = !showScratchpad }) {
                Icon(Icons.Default.ContentPaste, contentDescription = "Toggle Paste Scratchpad")
            }

            IconButton(
                onClick = { showClearDialog = true },
                enabled = totalActiveCount > 0
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = "Clear All History",
                    tint = if (totalActiveCount > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Search Field (searches text and phone digits)
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear Search")
                    }
                }
            },
            placeholder = { Text("Search saved text, numbers, or emails...") }
        )

        Spacer(Modifier.height(8.dp))

        // Filter Chips + Paste All button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = filterMode == ClipboardFilterMode.ALL,
                onClick = { onFilterModeChange(ClipboardFilterMode.ALL) },
                label = { Text("All", fontSize = 12.sp) }
            )
            FilterChip(
                selected = filterMode == ClipboardFilterMode.PHONE_NUMBERS,
                onClick = { onFilterModeChange(ClipboardFilterMode.PHONE_NUMBERS) },
                label = { Text("Nums & Mail", fontSize = 12.sp) }
            )
            Spacer(Modifier.weight(1f))
            if (entries.size >= 2) {
                OutlinedButton(
                    onClick = {
                        showScratchpad = true
                        onPasteAllEntries(entries)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Paste All (${entries.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Collapsible Paste Target Scratchpad
        AnimatedVisibility(visible = showScratchpad || scratchpadText.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Paste Target Scratchpad",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (scratchpadText.isNotEmpty()) {
                            TextButton(onClick = { onScratchpadChange("") }) {
                                Text("Clear Pad")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = scratchpadText,
                        onValueChange = onScratchpadChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Tap 'Paste' on any entry or single number below...") },
                        maxLines = 4,
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isNotBlank()) {
                        "No clipboard entries match \"$searchQuery\"."
                    } else {
                        "No saved clipboard entries yet.\nCopy text or phone numbers anywhere while SmartKey is active — they stay saved for ${ClipboardRepository.RETENTION_HOURS} hours even after pasting."
                    },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(top = 6.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = entries,
                    key = { it.id }
                ) { entry ->
                    ClipboardEntryCard(
                        entry = entry,
                        nowMillis = nowMillis,
                        onPaste = {
                            showScratchpad = true
                            onPaste(entry)
                        },
                        onPickSingleNumber = { numbers ->
                            pickerSearchQuery = ""
                            pickerTarget = entry to numbers
                        },
                        onDelete = { onDelete(entry) }
                    )
                }
            }
        }
    }

    // Single-Number Picker Dialog (for picking 1 out of 500 numbers OR pasting all)
    val currentPicker = pickerTarget
    if (currentPicker != null) {
        val (sourceEntry, allNumbers) = currentPicker
        val queryDigits = PhoneNumberDetector.extractDigits(pickerSearchQuery)
        val filteredNumbers = remember(allNumbers, pickerSearchQuery) {
            val indexed = allNumbers.mapIndexed { idx, num -> Triple(idx + 1, idx, num) }
            if (pickerSearchQuery.isBlank()) {
                indexed
            } else {
                indexed.filter { (_, _, num) ->
                    num.contains(pickerSearchQuery, ignoreCase = true) ||
                        (queryDigits.isNotEmpty() && PhoneNumberDetector.extractDigits(num).contains(queryDigits))
                }
            }
        }

        AlertDialog(
            onDismissRequest = { pickerTarget = null },
            title = {
                Text(
                    text = "Pick 1 (${PhoneNumberDetector.formatContactSummary(allNumbers)})",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = pickerSearchQuery,
                        onValueChange = { pickerSearchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        placeholder = { Text("Search number or email...") }
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        itemsIndexed(filteredNumbers) { _, (displayIndex, zeroBasedIndex, number) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$displayIndex.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(32.dp)
                                )
                                Text(
                                    text = number,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        onDeleteSingleNumber(sourceEntry.id, zeroBasedIndex) { remaining ->
                                            pickerTarget = if (remaining.isEmpty()) null else sourceEntry to remaining
                                        }
                                    },
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Delete this item",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Button(
                                    onClick = {
                                        showScratchpad = true
                                        onPasteSingleNumber(number, sourceEntry.id)
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Paste", fontSize = 11.sp)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showScratchpad = true
                        onPasteSingleNumber(allNumbers.joinToString("\n"), sourceEntry.id)
                        pickerTarget = null
                    }
                ) {
                    Text("Paste All (${allNumbers.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickerTarget = null }) {
                    Text("Close")
                }
            }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Clipboard History?") },
            text = { Text("Choose whether to remove unpinned entries only or delete all saved entries including pinned numbers.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearAll(true)
                    }
                ) {
                    Text("Clear Everything", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showClearDialog = false
                            onClearAll(false)
                        }
                    ) {
                        Text("Keep Pinned")
                    }
                    TextButton(onClick = { showClearDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}
