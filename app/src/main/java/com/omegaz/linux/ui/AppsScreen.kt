// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omegaz.linux.OmegaUiState
import com.omegaz.linux.container.DesktopAppEntry

/** Launcher grid/list for installed Arch Linux ARM `.desktop` applications and VirGL quick tools. */
@Composable
fun AppsScreen(
    state: OmegaUiState,
    onRefreshApps: () -> Unit,
    onLaunchDesktopApp: (DesktopAppEntry) -> Unit,
    onRunVirglCommand: (title: String, command: String) -> Unit,
    onRunTerminalCommand: (title: String, command: String) -> Unit,
    contentPadding: PaddingValues,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(state.desktopApps, query) {
        if (query.isBlank()) state.desktopApps
        else state.desktopApps.filter {
            it.name.contains(query, ignoreCase = true) ||
                it.comment.contains(query, ignoreCase = true) ||
                it.exec.contains(query, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search Arch packages & apps...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Clear, "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onRefreshApps) {
                    Icon(Icons.Rounded.Refresh, "Refresh apps")
                }
            }
        }

        if (state.status.archInstalled) {
            item {
                QuickActionsCard(
                    onTestVirgl = { onRunVirglCommand("glxgears (VirGL GPU Test)", "virgl-run glxgears -info") },
                    onPacmanUpdate = { onRunTerminalCommand("Arch System Update", "pacman -Syu && read -p 'Press Enter...'") },
                )
            }
        }

        if (!state.status.archInstalled) {
            item {
                EmptyInfoCard(
                    title = "Arch Linux ARM is not installed",
                    subtitle = "Go to the Home tab first and tap Install Arch Linux ARM.",
                )
            }
        } else if (filtered.isEmpty()) {
            item {
                EmptyInfoCard(
                    title = if (query.isBlank()) "No GUI .desktop apps found yet" else "No matching applications",
                    subtitle = "Install GUI apps inside Terminal with: pacman -S firefox thunar gimp vlc",
                )
            }
        } else {
            items(filtered, key = { it.id }) { app ->
                DesktopAppCard(entry = app, onLaunch = { onLaunchDesktopApp(app) })
            }
        }
    }
}

@Composable
private fun QuickActionsCard(
    onTestVirgl: () -> Unit,
    onPacmanUpdate: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = c.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Quick Diagnostics & Tools",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = c.onSecondaryContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onTestVirgl,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(OmegaIcons.Chip, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Test VirGL FPS")
                }
                OutlinedButton(
                    onClick = onPacmanUpdate,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(OmegaIcons.Terminal, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("pacman -Syu")
                }
            }
        }
    }
}

@Composable
private fun DesktopAppCard(
    entry: DesktopAppEntry,
    onLaunch: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onLaunch,
        shape = MaterialTheme.shapes.large,
        color = c.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = c.primaryContainer,
                contentColor = c.onPrimaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        if (entry.terminal) OmegaIcons.Terminal else OmegaIcons.Apps,
                        null,
                        Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    entry.comment.ifBlank { entry.exec },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.PlayArrow, "Launch", tint = c.primary)
        }
    }
}

@Composable
private fun EmptyInfoCard(title: String, subtitle: String) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = c.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
    }
}
