// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omegaz.linux.OmegaUiState
import com.omegaz.linux.container.InstallStage
import com.omegaz.linux.container.RunningSession

/** Primary dashboard for installing Arch Linux ARM, Hyprland Desktop, VirGL X11, and managing sessions. */
@Composable
fun HomeScreen(
    state: OmegaUiState,
    sessions: List<RunningSession>,
    onInstallArch: () -> Unit,
    onInstallHyprland: () -> Unit,
    onLaunchHyprland: () -> Unit,
    onLaunchVirglX11: () -> Unit,
    onLaunchTerminal: () -> Unit,
    onSyncTheme: () -> Unit,
    onDismissInstall: () -> Unit,
    onReopenSession: (String) -> Unit,
    onStopSession: (String) -> Unit,
    onDismissSession: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    var logDialogSession by remember { mutableStateOf<RunningSession?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            HeroContainerCard(
                state = state,
                onInstallArch = onInstallArch,
                onInstallHyprland = onInstallHyprland,
                onLaunchHyprland = onLaunchHyprland,
                onLaunchVirglX11 = onLaunchVirglX11,
                onLaunchTerminal = onLaunchTerminal,
            )
        }

        if (state.installStage !is InstallStage.Idle) {
            item {
                InstallProgressCard(
                    stage = state.installStage,
                    logs = state.installLogs,
                    onDismiss = onDismissInstall,
                )
            }
        }

        if (sessions.isNotEmpty()) {
            item {
                Text(
                    "Active Sessions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            items(sessions, key = { it.spec.id }) { session ->
                SessionCard(
                    session = session,
                    onOpen = { onReopenSession(session.spec.id) },
                    onStop = { onStopSession(session.spec.id) },
                    onDismiss = { onDismissSession(session.spec.id) },
                    onViewLogs = { logDialogSession = session },
                )
            }
        }

        item {
            MaterialYouSyncCard(
                state = state,
                onSyncTheme = onSyncTheme,
            )
        }

        item {
            HardwareGpuCard(state = state)
        }
    }

    logDialogSession?.let { s ->
        AlertDialog(
            onDismissRequest = { logDialogSession = null },
            title = { Text("${s.spec.title} Logs") },
            text = {
                Text(
                    s.logTail.ifBlank { "No console logs captured yet." },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { logDialogSession = null }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun HeroContainerCard(
    state: OmegaUiState,
    onInstallArch: () -> Unit,
    onInstallHyprland: () -> Unit,
    onLaunchHyprland: () -> Unit,
    onLaunchVirglX11: () -> Unit,
    onLaunchTerminal: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val status = state.status
    val busy = state.installStage is InstallStage.Downloading ||
        state.installStage is InstallStage.Extracting ||
        state.installStage is InstallStage.Configuring

    ElevatedCard(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(containerColor = c.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = c.primary,
                    contentColor = c.onPrimary,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(OmegaIcons.Desktop, null, Modifier.size(22.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Arch Linux ARM + Hyprland",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = c.onPrimaryContainer,
                    )
                    Text(
                        when {
                            !status.archInstalled -> "Base rootfs not installed (~250 MB)"
                            !status.hyprlandInstalled -> "${status.archVersion.ifBlank { "Arch ARM" }} • ${status.storageUsedMb} MB used"
                            else -> "Desktop Ready • ${status.storageUsedMb} MB • ${state.activeGpuBackend.label}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    label = if (status.archInstalled) "Arch ARM Ready" else "Needs Rootfs",
                    active = status.archInstalled,
                )
                StatusPill(
                    label = if (status.hyprlandInstalled && status.wayvncInstalled) "Hyprland Ready" else "Hyprland Pending",
                    active = status.hyprlandInstalled && status.wayvncInstalled,
                )
            }

            when {
                !status.archInstalled -> {
                    Button(
                        onClick = onInstallArch,
                        enabled = !busy,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Install Arch Linux ARM")
                    }
                }
                !status.hyprlandInstalled || !status.wayvncInstalled -> {
                    Button(
                        onClick = onInstallHyprland,
                        enabled = !busy,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Install Hyprland Desktop Stack")
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FilledTonalButton(
                            onClick = onLaunchTerminal,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(OmegaIcons.Terminal, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Terminal")
                        }
                        OutlinedButton(
                            onClick = onLaunchVirglX11,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("VirGL X11")
                        }
                    }
                }
                else -> {
                    Button(
                        onClick = onLaunchHyprland,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Launch Hyprland Desktop")
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FilledTonalButton(
                            onClick = onLaunchVirglX11,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(OmegaIcons.Chip, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("VirGL X11")
                        }
                        OutlinedButton(
                            onClick = onLaunchTerminal,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(OmegaIcons.Terminal, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Terminal")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, active: Boolean) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (active) c.surface.copy(alpha = 0.72f) else c.surface.copy(alpha = 0.35f),
        contentColor = c.onSurface,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            if (active) {
                Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = c.primary)
                Spacer(Modifier.width(4.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun InstallProgressCard(
    stage: InstallStage,
    logs: List<String>,
    onDismiss: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val isError = stage is InstallStage.Failed
    val isDone = stage is InstallStage.Done
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isError) c.errorContainer else c.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (stage) {
                        is InstallStage.Downloading -> {
                            val mb = stage.downloadedBytes / (1024L * 1024L)
                            val totalMb = stage.totalBytes / (1024L * 1024L)
                            if (totalMb > 0) "Downloading from ${stage.mirrorHost}: $mb / $totalMb MB"
                            else "Downloading from ${stage.mirrorHost}: $mb MB"
                        }
                        is InstallStage.Extracting -> stage.message
                        is InstallStage.Configuring -> stage.message
                        is InstallStage.Done -> stage.message
                        is InstallStage.Failed -> stage.error
                        InstallStage.Idle -> ""
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isError) c.onErrorContainer else c.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (isDone || isError) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "Dismiss")
                    }
                }
            }

            when (stage) {
                is InstallStage.Downloading -> {
                    if (stage.totalBytes > 0) {
                        val ratio = (stage.downloadedBytes.toFloat() / stage.totalBytes.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                is InstallStage.Extracting, is InstallStage.Configuring -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                else -> {}
            }

            if (logs.isNotEmpty() && !isDone) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        logs.takeLast(6).joinToString("\n"),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: RunningSession,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
    onViewLogs: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = c.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(session.spec.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${session.spec.mode.label} • ${session.spec.gpuBackend.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                    )
                    Text(
                        session.title ?: session.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (session.running) c.primary else c.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Remove session")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (session.running) {
                    FilledTonalButton(onClick = onOpen, shape = CircleShape) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open")
                    }
                    OutlinedButton(onClick = onStop, shape = CircleShape) {
                        Text("Stop")
                    }
                }
                if (session.logTail.isNotBlank()) {
                    TextButton(onClick = onViewLogs) {
                        Text("Logs")
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialYouSyncCard(
    state: OmegaUiState,
    onSyncTheme: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val swatches = listOf(
        c.primary,
        c.secondary,
        c.tertiary,
        c.primaryContainer,
        c.surfaceContainerHigh,
    )
    Surface(
        shape = MaterialTheme.shapes.large,
        color = c.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(OmegaIcons.Palette, null, tint = c.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Material You Desktop Sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Mirrors Android Dynamic Colors to Hyprland borders, Waybar, Wofi, Kitty & GTK",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                swatches.forEach { swatch ->
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(1.dp, c.outline.copy(alpha = 0.4f), CircleShape),
                    )
                }
                Spacer(Modifier.weight(1f))
                FilledTonalButton(
                    onClick = onSyncTheme,
                    enabled = state.status.archInstalled,
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Theme")
                }
            }
        }
    }
}

@Composable
private fun HardwareGpuCard(state: OmegaUiState) {
    val c = MaterialTheme.colorScheme
    val caps = state.capabilities
    Surface(
        shape = MaterialTheme.shapes.large,
        color = c.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(OmegaIcons.Chip, null, tint = c.primary)
                Spacer(Modifier.width(10.dp))
                Text("Device & GPU Acceleration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "SoC: ${caps.socHint.ifBlank { "ARM64" }} • ABIs: ${caps.abis.joinToString()}",
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
            )
            Text(
                "Active Engine: ${state.activeGpuBackend.label} • VirGL Native: ${if (caps.hasVirglNative) "Ready" else "Missing"} • KGSL: ${if (caps.hasKgsl) "Available" else "Not Present"}",
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
            )
        }
    }
}
