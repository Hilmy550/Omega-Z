// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import com.termux.terminal.TerminalSession
import java.io.File

/** Target GPU acceleration mode selectable by the user. */
enum class GpuMode(val id: String, val label: String, val summary: String) {
    AUTO("auto", "Auto (Recommended)", "Uses VirGL on Mali/MediaTek/Xclipse or Turnip+Zink on Adreno"),
    VIRGL("virgl", "VirGL (MediaTek / Mali)", "OpenGL ES hardware acceleration via vtest socket for non-Adreno GPUs"),
    TURNIP("turnip", "Turnip + Zink (Adreno)", "Vulkan-backed OpenGL via /dev/kgsl-3d0 for Snapdragon Adreno"),
    SOFTWARE("software", "Software (llvmpipe)", "Pure CPU rendering fallback masked cleanly against SVE crashes"),
    ;

    companion object {
        fun fromId(id: String?): GpuMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

/** Resolved active backend passed into a launch session after probing device capabilities. */
enum class ResolvedGpuBackend(val id: String, val label: String) {
    VIRGL("virgl", "VirGL (Mali/GLES)"),
    TURNIP("turnip", "Turnip + Zink"),
    SOFTWARE("software", "Software (llvmpipe)"),
}

/** Display server frontend used for graphical sessions. */
enum class DisplayMode(val id: String, val label: String, val summary: String) {
    WAYVNC_HYPRLAND("wayvnc", "Hyprland (AVNC / WayVNC)", "Full tiling Wayland desktop via headless Aquamarine + wayvnc"),
    TERMUX_X11("x11", "Termux:X11 (VirGL GUI)", "Direct X11 display server with hardware VirGL acceleration"),
    TERMINAL("terminal", "Arch Terminal", "Interactive zsh/bash shell inside Arch Linux ARM PRoot"),
    ;

    companion object {
        fun fromId(id: String?): DisplayMode = entries.firstOrNull { it.id == id } ?: WAYVNC_HYPRLAND
    }
}

/** Material You appearance synchronization options. */
enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "Follow System"),
    DARK("dark", "Always Dark"),
    LIGHT("light", "Always Light"),
    ;

    companion object {
        fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/** Persistent user preferences controlling GPU, Hyprland desktop, and Material You integration. */
data class OmegaSettings(
    val gpuMode: GpuMode = GpuMode.AUTO,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val syncThemeToHyprland: Boolean = true,
    val desktopBlurAndShadows: Boolean = false,
    val desktopWidth: Int = 1280,
    val desktopHeight: Int = 720,
    val desktopScale: Float = 1.0f,
    val audioEnabled: Boolean = true,
    val bindExternalStorage: Boolean = true,
    val useFakeCpuInfo: Boolean = true,
)

/** Stage of rootfs or Hyprland installation. */
sealed interface InstallStage {
    data object Idle : InstallStage
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long, val mirrorHost: String) : InstallStage
    data class Extracting(val message: String) : InstallStage
    data class Configuring(val message: String) : InstallStage
    data class Done(val message: String) : InstallStage
    data class Failed(val error: String, val logs: String = "") : InstallStage
}

/** Summary of what is currently installed inside the Arch Linux ARM container. */
data class ContainerStatus(
    val archInstalled: Boolean = false,
    val hyprlandInstalled: Boolean = false,
    val wayvncInstalled: Boolean = false,
    val virglReady: Boolean = false,
    val kgslAccessible: Boolean = false,
    val turnipInstalled: Boolean = false,
    val archVersion: String = "",
    val storageUsedMb: Long = 0L,
)

/** Metadata for one active container session. */
data class SessionSpec(
    val id: String,
    val title: String,
    val mode: DisplayMode,
    val command: String,
    val gpuBackend: ResolvedGpuBackend,
    val displayNumber: Int = 0,
    val width: Int = 1280,
    val height: Int = 720,
    val scale: Float = 1.0f,
    val audioEnabled: Boolean = true,
    val startDbus: Boolean = mode != DisplayMode.TERMINAL,
    val workDir: String = "/home/omega",
    val desktopAppName: String? = null,
)

/** Live session state exposed to Compose UI. */
data class RunningSession(
    val spec: SessionSpec,
    val pid: Int = 0,
    val title: String? = null,
    val statusText: String = "Starting...",
    val exitCode: Int? = null,
    val revision: Int = 0,
    val terminal: TerminalSession? = null,
    val logTail: String = "",
    val vncSocketPath: String? = null,
) {
    val running: Boolean get() = exitCode == null
}

/** Parsed XDG `.desktop` launcher entry discovered inside Arch Linux ARM `/usr/share/applications`. */
data class DesktopAppEntry(
    val id: String,
    val name: String,
    val exec: String,
    val comment: String = "",
    val categories: List<String> = emptyList(),
    val terminal: Boolean = false,
    val iconName: String? = null,
)

/** Host device capability snapshot shown in UI & diagnostics. */
data class DeviceCapabilities(
    val abis: List<String> = emptyList(),
    val socHint: String = "",
    val hasKgsl: Boolean = false,
    val hasVirglNative: Boolean = false,
    val androidUid: Int = 0,
)

/** Resolved launch parameters before spawning PRoot. */
data class LaunchCommand(
    val executable: String,
    val argv: List<String>,
    val env: Map<String, String>,
    val cwd: String,
) {
    fun envp(): Array<String> = env.entries.map { (k, v) -> "$k=$v" }.toTypedArray()
}

/** Small internal holder for background VirGL or X11 helper processes. */
data class ManagedProcess(
    val process: Process,
    val onCleanup: () -> Unit = {},
) {
    fun stop() {
        runCatching { process.destroy() }
        runCatching { onCleanup() }
    }
}

/** Shared container audio format constants matching Android AudioTrack + Pulse/PipeWire sinks. */
object OmegaAudioConfig {
    const val FIFO_NAME = "omega-audio"
    const val SAMPLE_RATE = 48000
}
