package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.example.apkmanager.ApkCompanionSuggestion
import com.example.apkmanager.ApkManager
import com.example.core.AppPackageBundle
import com.example.core.FormatUtils
import com.example.core.SortOrder
import com.example.core.TransferItem
import com.example.ui.components.ApkCompanionSuggestionsSection
import com.example.ui.components.ZyzoomTopBar

private enum class ApkFilter(val label: String) {
    ALL("All"),
    SPLIT("Split APK"),
    WITH_OBB("With OBB"),
}

@Composable
fun SendApkScreen(
    installedApps: List<AppPackageBundle>,
    appsLoading: Boolean,
    selectedItems: List<TransferItem>,
    companionSuggestions: List<ApkCompanionSuggestion>,
    apkManager: ApkManager,
    onBack: () -> Unit,
    onRefreshApps: () -> Unit,
    onToggleApp: (AppPackageBundle) -> Unit,
    onAddObbUris: (List<Uri>) -> Unit,
    onAddSuggestedItems: (List<TransferItem>) -> Unit,
    onShareSelectedDirect: () -> Unit,
    onContinueToSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(SortOrder.NAME) }
    var apkFilter by remember { mutableStateOf(ApkFilter.ALL) }

    val obbPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        onAddObbUris(uris)
    }

    val filteredApps = remember(installedApps, searchQuery, sortOrder, apkFilter) {
        installedApps
            .filter { app ->
                val matchesSearch = searchQuery.isBlank() ||
                    app.appName.contains(searchQuery, ignoreCase = true) ||
                    app.packageName.contains(searchQuery, ignoreCase = true)
                val matchesFilter = when (apkFilter) {
                    ApkFilter.ALL -> true
                    ApkFilter.SPLIT -> app.isSplitApp
                    ApkFilter.WITH_OBB -> app.hasObb
                }
                matchesSearch && matchesFilter
            }
            .let { list ->
                when (sortOrder) {
                    SortOrder.NAME -> list.sortedBy { it.appName.lowercase() }
                    SortOrder.SIZE -> list.sortedByDescending { it.totalSizeBytes }
                    SortOrder.DATE -> list.sortedByDescending { it.versionCode }
                }
            }
    }

    val selectedApkItems = remember(selectedItems) {
        selectedItems.filter {
            it.packageName != null ||
                it.name.endsWith(".apk", ignoreCase = true) ||
                it.isObbFile
        }
    }
    val totalSelectedBytes = remember(selectedApkItems) { selectedApkItems.sumOf { it.sizeBytes } }
    val selectedAppCount = remember(selectedApkItems) {
        selectedApkItems.mapNotNull { it.packageName }.toSet().size
    }

    Column(modifier = modifier.fillMaxSize()) {
        ZyzoomTopBar(
            title = "Send APK",
            subtitle = "${installedApps.size} installed apps • Base, splits & OBB",
            onBack = onBack,
            trailing = {
                IconButton(
                    onClick = onRefreshApps,
                    modifier = Modifier.testTag("send_apk_refresh_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh app list")
                }
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Dedicated Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search apps by name or package…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("send_apk_search_input"),
            )

            // Filter + Sort chips row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ApkFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = apkFilter == filter,
                        onClick = { apkFilter = filter },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("apk_filter_${filter.name.lowercase()}"),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                SortOrder.entries.forEach { order ->
                    FilterChip(
                        selected = sortOrder == order,
                        onClick = { sortOrder = order },
                        label = {
                            Text(if (order == SortOrder.DATE) "Version" else order.label)
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (companionSuggestions.isNotEmpty()) {
                item {
                    ApkCompanionSuggestionsSection(
                        suggestions = companionSuggestions,
                        onAddSuggestedItems = onAddSuggestedItems,
                        onPickObbManually = { obbPickerLauncher.launch(arrayOf("*/*")) },
                    )
                }
            }

            if (appsLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Scanning installed apps…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (filteredApps.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Rounded.Android,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                modifier = Modifier.size(40.dp),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (searchQuery.isNotBlank()) {
                                    "No apps match \"$searchQuery\"."
                                } else {
                                    "No matching installed apps found."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(filteredApps, key = { it.packageName }) { app ->
                    val isSelected = selectedItems.any { it.packageName == app.packageName }
                    val iconBitmap = remember(app.packageName) {
                        apkManager.loadAppIcon(app.packageName)?.toBitmap(96, 96)?.asImageBitmap()
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleApp(app) }
                            .testTag("apk_row_${app.packageName}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (iconBitmap != null) {
                                Image(
                                    bitmap = iconBitmap,
                                    contentDescription = app.appName,
                                    modifier = Modifier.size(44.dp),
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Android,
                                    contentDescription = app.appName,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "v${app.versionName} • ${FormatUtils.formatBytes(app.totalSizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (app.isSplitApp) {
                                        BadgePill("Split (${app.splitApkPaths.size + 1})")
                                    }
                                    if (app.hasObb) {
                                        BadgePill("+OBB")
                                    }
                                }
                            }
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleApp(app) },
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }

        // Sticky bottom action bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$selectedAppCount app(s) • ${selectedApkItems.size} file(s)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = FormatUtils.formatBytes(totalSelectedBytes),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onShareSelectedDirect,
                        enabled = selectedApkItems.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("send_apk_quick_share_button"),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("System Share")
                    }
                    Button(
                        onClick = onContinueToSend,
                        enabled = selectedApkItems.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("send_apk_continue_button"),
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send via Wi-Fi")
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgePill(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
