// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omegaz.linux.OmegaUiState
import com.omegaz.linux.container.DisplayBridge
import com.omegaz.linux.container.GpuMode
import com.omegaz.linux.container.OmegaSettings
import com.omegaz.linux.container.ThemeMode

private data class ResolutionPreset(val label: String, val width: Int, val height: Int)

private val RESOLUTION_PRESETS = listOf(
    ResolutionPreset("1280×720 HD", 1280, 720),
    ResolutionPreset("1600×900", 1600, 900),
    ResolutionPreset("1920×1080 FHD", 1920, 1080),
    ResolutionPreset("2400×1080 Wide", 2400, 1080),
)

private val SCALE_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f)

/** Material You settings dashboard for GPU acceleration, Hyprland display, and Arch PRoot behavior. */
@Composable
fun SettingsScreen(
    state: OmegaUiState,
    onUpdateSettings: ((OmegaSettings) -> OmegaSettings) -> Unit,
    onWipeContainer: () -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val settings = state.settings
    var showResetConfirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SettingsCard(title = "GPU Acceleration", subtitle = "MediaTek Mali uses VirGL; Snapdragon Adreno can use Turnip + Zink") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        GpuMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.gpuMode == mode,
                                onClick = { onUpdateSettings { it.copy(gpuMode = mode) } },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                    Text(
                        settings.gpuMode.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SettingsCard(title = "Material You & Hyprland Theme", subtitle = "Dynamic colors pulled directly from your Android wallpaper") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onUpdateSettings { it.copy(themeMode = mode) } },
                            label = { Text(mode.label) },
                        )
                    }
                }
                SwitchRow(
                    title = "Material You Dynamic Color",
                    subtitle = "Adapt app surfaces and accents to wallpaper palette (Android 12+)",
                    checked = settings.dynamicColor,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(dynamicColor = v) } },
                )
                SwitchRow(
                    title = "Sync Palette to Hyprland & GTK",
                    subtitle = "Automatically update Waybar, Wofi, Kitty, Mako, and Hyprland borders",
                    checked = settings.syncThemeToHyprland,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(syncThemeToHyprland = v) } },
                )
                SwitchRow(
                    title = "Hyprland Blur, Shadows & Animations",
                    subtitle = "Enable expressive blur and window transitions (disable for max smoothness on CPU)",
                    checked = settings.desktopBlurAndShadows,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(desktopBlurAndShadows = v) } },
                )
            }
        }

        item {
            SettingsCard(title = "Hyprland Virtual Monitor", subtitle = "Headless output dimensions streamed to AVNC") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    RESOLUTION_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = settings.desktopWidth == preset.width && settings.desktopHeight == preset.height,
                            onClick = { onUpdateSettings { it.copy(desktopWidth = preset.width, desktopHeight = preset.height) } },
                            label = { Text(preset.label) },
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    SCALE_PRESETS.forEach { s ->
                        FilterChip(
                            selected = settings.desktopScale == s,
                            onClick = { onUpdateSettings { it.copy(desktopScale = s) } },
                            label = { Text("Scale ${s}x") },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { DisplayBridge.openAvncPrefs(context) },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("AVNC Settings")
                    }
                    OutlinedButton(
                        onClick = { DisplayBridge.openTermuxX11Prefs(context) },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("X11 Settings")
                    }
                }
            }
        }

        item {
            SettingsCard(title = "Container & Runtime", subtitle = "PRoot environment, storage sharing, and audio streaming") {
                SwitchRow(
                    title = "Audio Streaming (PulseAudio / PipeWire)",
                    subtitle = "Play guest desktop sound through Android AudioTrack",
                    checked = settings.audioEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(audioEnabled = v) } },
                )
                SwitchRow(
                    title = "Mount Shared Storage (/mnt/sdcard)",
                    subtitle = "Access Android Downloads and files inside Arch Linux ARM",
                    checked = settings.bindExternalStorage,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(bindExternalStorage = v) } },
                )
                SwitchRow(
                    title = "Mask ARMv9 SVE in /proc/cpuinfo",
                    subtitle = "Prevents SIGILL crashes in LLVM/Mesa on Dimensity & Cortex-X3/A715",
                    checked = settings.useFakeCpuInfo,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(useFakeCpuInfo = v) } },
                )
            }
        }

        if (state.status.archInstalled) {
            item {
                OutlinedButton(
                    onClick = { showResetConfirm = true },
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Reset Arch Linux Container")
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset Arch Linux ARM?") },
            text = { Text("This will stop all active sessions and delete the entire Arch rootfs and installed packages.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onWipeContainer()
                    },
                ) {
                    Text("Reset", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = c.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
