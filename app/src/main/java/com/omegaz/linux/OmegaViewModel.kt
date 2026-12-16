// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.omegaz.linux.container.ContainerStatus
import com.omegaz.linux.container.DesktopAppEntry
import com.omegaz.linux.container.DesktopApps
import com.omegaz.linux.container.DeviceCapabilities
import com.omegaz.linux.container.DisplayBridge
import com.omegaz.linux.container.DisplayMode
import com.omegaz.linux.container.FastTarExtractor
import com.omegaz.linux.container.GpuMode
import com.omegaz.linux.container.InstallStage
import com.omegaz.linux.container.MaterialYouBridge
import com.omegaz.linux.container.MaterialYouPalette
import com.omegaz.linux.container.OmegaSettings
import com.omegaz.linux.container.ResolvedGpuBackend
import com.omegaz.linux.container.GpuDriver
import com.omegaz.linux.container.RunningSession
import com.omegaz.linux.container.SessionUiEvent
import com.omegaz.linux.container.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Immutable UI snapshot exposed to Material You Compose screens. */
data class OmegaUiState(
    val status: ContainerStatus = ContainerStatus(),
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val settings: OmegaSettings = OmegaSettings(),
    val installStage: InstallStage = InstallStage.Idle,
    val installLogs: List<String> = emptyList(),
    val desktopApps: List<DesktopAppEntry> = emptyList(),
    val palette: MaterialYouPalette = MaterialYouPalette.fallback(isDark = true),
) {
    val activeGpuBackend: ResolvedGpuBackend
        get() = GpuDriver.resolveBackend(
            preference = settings.gpuMode,
            hasKgsl = status.kgslAccessible,
            hasVirglNative = capabilities.hasVirglNative,
            hasTurnipInRootfs = status.turnipInstalled,
        )
}

/** Coordinates persistent Omega Z settings, container installation, theme syncing, and sessions. */
class OmegaViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OmegaApplication
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val sessions: StateFlow<List<RunningSession>> = app.sessions.sessions
    val events: SharedFlow<SessionUiEvent> = app.sessions.events

    private val _uiState = MutableStateFlow(
        OmegaUiState(
            settings = loadSettings(),
            capabilities = DisplayBridge.probeDeviceCapabilities(app.paths),
        ),
    )
    val uiState: StateFlow<OmegaUiState> = _uiState.asStateFlow()

    init {
        refreshContainerState()
    }

    fun setScreenListener(sessionId: String, listener: (() -> Unit)?) {
        app.sessions.setScreenListener(sessionId, listener)
    }

    fun refreshContainerState() {
        viewModelScope.launch(Dispatchers.IO) {
            val status = app.paths.statusSnapshot()
            val caps = DisplayBridge.probeDeviceCapabilities(app.paths)
            val apps = if (status.archInstalled) DesktopApps.scan(app.paths.rootfsDir) else emptyList()
            _uiState.update { it.copy(status = status, capabilities = caps, desktopApps = apps) }
        }
    }

    fun updatePalette(palette: MaterialYouPalette) {
        val current = _uiState.value
        if (current.palette == palette) return
        _uiState.update { it.copy(palette = palette) }
        if (current.settings.syncThemeToHyprland && current.status.archInstalled) {
            viewModelScope.launch(Dispatchers.IO) {
                MaterialYouBridge.syncToRootfs(app.paths.rootfsDir, palette, current.settings)
            }
        }
    }

    fun syncMaterialYouNow() {
        val state = _uiState.value
        if (!state.status.archInstalled) return
        viewModelScope.launch(Dispatchers.IO) {
            MaterialYouBridge.syncToRootfs(app.paths.rootfsDir, state.palette, state.settings)
            _uiState.update {
                it.copy(installStage = InstallStage.Done("Synced Material You colors to Hyprland, Waybar, Kitty & GTK"))
            }
        }
    }

    fun installBaseArch() {
        if (_uiState.value.installStage.isBusy()) return
        _uiState.update { it.copy(installStage = InstallStage.Downloading(0, 0, "connecting..."), installLogs = emptyList()) }
        viewModelScope.launch(Dispatchers.IO) {
            app.installer.installBaseArch { stage -> recordInstallStage(stage) }
            val state = _uiState.value
            if (app.paths.isArchInstalled()) {
                MaterialYouBridge.syncToRootfs(app.paths.rootfsDir, state.palette, state.settings)
            }
            refreshContainerState()
        }
    }

    fun installHyprlandDesktop() {
        if (_uiState.value.installStage.isBusy()) return
        _uiState.update { it.copy(installStage = InstallStage.Configuring("Starting pacman..."), installLogs = emptyList()) }
        viewModelScope.launch(Dispatchers.IO) {
            app.installer.installHyprlandDesktop { stage -> recordInstallStage(stage) }
            val state = _uiState.value
            if (app.paths.isArchInstalled()) {
                MaterialYouBridge.syncToRootfs(app.paths.rootfsDir, state.palette, state.settings)
            }
            refreshContainerState()
        }
    }

    fun dismissInstallBanner() {
        if (!_uiState.value.installStage.isBusy()) {
            _uiState.update { it.copy(installStage = InstallStage.Idle) }
        }
    }

    fun launchHyprlandDesktop() {
        val state = _uiState.value
        app.sessions.launch(
            title = "Hyprland Desktop",
            mode = DisplayMode.WAYVNC_HYPRLAND,
            command = "",
            settings = state.settings,
            palette = state.palette,
        )
    }

    fun launchVirglX11Session(
        command: String = "virgl-run kitty || virgl-run xterm || /bin/bash",
        title: String = "VirGL X11 Session",
        desktopAppName: String? = null,
    ) {
        val state = _uiState.value
        app.sessions.launch(
            title = title,
            mode = DisplayMode.TERMUX_X11,
            command = command,
            settings = state.settings,
            palette = state.palette,
            desktopAppName = desktopAppName,
        )
    }

    fun launchTerminal(command: String = "", title: String = "Arch ARM Shell") {
        val state = _uiState.value
        app.sessions.launch(
            title = title,
            mode = DisplayMode.TERMINAL,
            command = command,
            settings = state.settings,
            palette = state.palette,
        )
    }

    fun launchDesktopApp(entry: DesktopAppEntry) {
        if (entry.terminal) {
            launchTerminal(command = entry.exec, title = entry.name)
        } else {
            val wrapped = if (uiState.value.settings.gpuMode == GpuMode.VIRGL ||
                uiState.value.settings.gpuMode == GpuMode.AUTO
            ) {
                "virgl-run ${entry.exec}"
            } else {
                entry.exec
            }
            launchVirglX11Session(command = wrapped, title = entry.name, desktopAppName = entry.name)
        }
    }

    fun reopenSession(sessionId: String) = app.sessions.reopenDisplay(sessionId)

    fun stopSession(sessionId: String) = app.sessions.stopSession(sessionId)

    fun dismissSession(sessionId: String) = app.sessions.dismissSession(sessionId)

    fun stopAllSessions() = app.sessions.stopAll()

    fun wipeContainer() {
        viewModelScope.launch {
            app.sessions.stopAll()
            withContext(Dispatchers.IO) {
                FastTarExtractor.forceDeleteTree(app.paths.rootfsDir)
            }
            refreshContainerState()
        }
    }

    fun updateSettings(transform: (OmegaSettings) -> OmegaSettings) {
        val next = transform(_uiState.value.settings)
        persistSettings(next)
        _uiState.update { it.copy(settings = next) }
        val state = _uiState.value
        if (next.syncThemeToHyprland && state.status.archInstalled) {
            viewModelScope.launch(Dispatchers.IO) {
                MaterialYouBridge.syncToRootfs(app.paths.rootfsDir, state.palette, next)
            }
        }
    }

    private fun recordInstallStage(stage: InstallStage) {
        _uiState.update { current ->
            val nextLogs = when (stage) {
                is InstallStage.Configuring -> (current.installLogs + stage.message).takeLast(40)
                is InstallStage.Extracting -> (current.installLogs + stage.message).takeLast(40)
                else -> current.installLogs
            }
            current.copy(installStage = stage, installLogs = nextLogs)
        }
    }

    private fun loadSettings(): OmegaSettings = OmegaSettings(
        gpuMode = GpuMode.fromId(prefs.getString(KEY_GPU_MODE, GpuMode.AUTO.id)),
        themeMode = ThemeMode.fromId(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.id)),
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, true),
        syncThemeToHyprland = prefs.getBoolean(KEY_SYNC_HYPR, true),
        desktopBlurAndShadows = prefs.getBoolean(KEY_DESKTOP_FX, false),
        desktopWidth = prefs.getInt(KEY_DESKTOP_W, 1280),
        desktopHeight = prefs.getInt(KEY_DESKTOP_H, 720),
        desktopScale = prefs.getFloat(KEY_DESKTOP_SCALE, 1.0f),
        audioEnabled = prefs.getBoolean(KEY_AUDIO, true),
        bindExternalStorage = prefs.getBoolean(KEY_SDCARD, true),
        useFakeCpuInfo = prefs.getBoolean(KEY_FAKE_CPU, true),
    )

    private fun persistSettings(s: OmegaSettings) {
        prefs.edit()
            .putString(KEY_GPU_MODE, s.gpuMode.id)
            .putString(KEY_THEME_MODE, s.themeMode.id)
            .putBoolean(KEY_DYNAMIC_COLOR, s.dynamicColor)
            .putBoolean(KEY_SYNC_HYPR, s.syncThemeToHyprland)
            .putBoolean(KEY_DESKTOP_FX, s.desktopBlurAndShadows)
            .putInt(KEY_DESKTOP_W, s.desktopWidth)
            .putInt(KEY_DESKTOP_H, s.desktopHeight)
            .putFloat(KEY_DESKTOP_SCALE, s.desktopScale)
            .putBoolean(KEY_AUDIO, s.audioEnabled)
            .putBoolean(KEY_SDCARD, s.bindExternalStorage)
            .putBoolean(KEY_FAKE_CPU, s.useFakeCpuInfo)
            .apply()
    }

    private fun InstallStage.isBusy(): Boolean =
        this is InstallStage.Downloading || this is InstallStage.Extracting || this is InstallStage.Configuring

    private companion object {
        const val PREFS_NAME = "omega_settings"
        const val KEY_GPU_MODE = "gpu_mode"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_SYNC_HYPR = "sync_hypr"
        const val KEY_DESKTOP_FX = "desktop_fx"
        const val KEY_DESKTOP_W = "desktop_w"
        const val KEY_DESKTOP_H = "desktop_h"
        const val KEY_DESKTOP_SCALE = "desktop_scale"
        const val KEY_AUDIO = "audio"
        const val KEY_SDCARD = "sdcard"
        const val KEY_FAKE_CPU = "fake_cpu"
    }
}
