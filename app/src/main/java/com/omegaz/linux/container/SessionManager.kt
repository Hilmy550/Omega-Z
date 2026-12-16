// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** One-shot UI navigation events emitted when a graphical session becomes ready. */
sealed interface SessionUiEvent {
    data class OpenTerminal(val sessionId: String) : SessionUiEvent
    data class OpenAvnc(val sessionId: String, val socketPath: String?) : SessionUiEvent
    data class OpenTermuxX11(val sessionId: String) : SessionUiEvent
    data class ShowError(val message: String) : SessionUiEvent
}

/**
 * Orchestrates Arch Linux ARM PRoot sessions (interactive Terminal, Termux:X11 VirGL apps,
 * and headless Hyprland + WayVNC desktop), along with VirGL and PulseAudio/PipeWire AudioPipe daemons.
 */
class SessionManager(
    private val context: Context,
    val paths: ContainerPaths,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val backend = ProotBackend(paths)

    private val _sessions = MutableStateFlow<List<RunningSession>>(emptyList())
    val sessions: StateFlow<List<RunningSession>> = _sessions.asStateFlow()

    private val _events = MutableSharedFlow<SessionUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<SessionUiEvent> = _events.asSharedFlow()

    private val screenListeners = ConcurrentHashMap<String, () -> Unit>()
    private val virglDaemons = ConcurrentHashMap<String, ManagedProcess>()
    private val audioPipes = ConcurrentHashMap<String, AudioPipe>()

    fun setScreenListener(sessionId: String, listener: (() -> Unit)?) {
        if (listener == null) screenListeners.remove(sessionId) else screenListeners[sessionId] = listener
    }

    /** Launches a new interactive terminal, X11/VirGL session, or Hyprland desktop session. */
    fun launch(
        title: String,
        mode: DisplayMode,
        command: String,
        settings: OmegaSettings,
        palette: MaterialYouPalette,
        desktopAppName: String? = null,
    ): RunningSession {
        val caps = DisplayBridge.probeDeviceCapabilities(paths)
        val turnipAvailable = GpuDriver.hasTurnipIcd(paths.rootfsDir)
        val resolvedGpu = GpuDriver.resolveBackend(
            preference = settings.gpuMode,
            hasKgsl = caps.hasKgsl,
            hasVirglNative = caps.hasVirglNative,
            hasTurnipInRootfs = turnipAvailable,
        )

        val sessionId = UUID.randomUUID().toString().take(8)
        val spec = SessionSpec(
            id = sessionId,
            title = title,
            mode = mode,
            command = command,
            gpuBackend = resolvedGpu,
            displayNumber = 0,
            width = settings.desktopWidth,
            height = settings.desktopHeight,
            scale = settings.desktopScale,
            audioEnabled = settings.audioEnabled,
            desktopAppName = desktopAppName,
        )

        val initial = RunningSession(
            spec = spec,
            statusText = when (mode) {
                DisplayMode.TERMINAL -> "Terminal active"
                DisplayMode.WAYVNC_HYPRLAND -> "Starting Hyprland (${resolvedGpu.label})..."
                DisplayMode.TERMUX_X11 -> "Starting Termux:X11 (${resolvedGpu.label})..."
            },
        )
        _sessions.update { it + initial }
        ContainerService.syncForeground(context, _sessions.value.count { it.running })

        if (mode == DisplayMode.TERMINAL) {
            startPtyTerminal(spec, settings, palette)
        } else {
            startGraphicalSession(spec, settings, palette)
        }
        return initial
    }

    fun reopenDisplay(sessionId: String) {
        val session = _sessions.value.firstOrNull { it.spec.id == sessionId } ?: return
        when (session.spec.mode) {
            DisplayMode.TERMINAL -> _events.tryEmit(SessionUiEvent.OpenTerminal(sessionId))
            DisplayMode.WAYVNC_HYPRLAND -> _events.tryEmit(SessionUiEvent.OpenAvnc(sessionId, session.vncSocketPath))
            DisplayMode.TERMUX_X11 -> _events.tryEmit(SessionUiEvent.OpenTermuxX11(sessionId))
        }
    }

    fun stopSession(sessionId: String) {
        val current = _sessions.value.firstOrNull { it.spec.id == sessionId } ?: return
        current.terminal?.finishIfRunning()
        audioPipes.remove(sessionId)?.stop()
        virglDaemons.remove(sessionId)?.stop()
        if (current.spec.mode == DisplayMode.TERMUX_X11) {
            DisplayBridge.stopTermuxX11(context)
        }
        scope.launch(Dispatchers.IO) {
            ProcessTree.killSession(sessionId, current.pid)
        }
        updateSession(sessionId) {
            it.copy(
                exitCode = it.exitCode ?: 0,
                statusText = "Stopped",
            )
        }
        ContainerService.syncForeground(context, _sessions.value.count { it.running })
    }

    fun dismissSession(sessionId: String) {
        stopSession(sessionId)
        _sessions.update { list -> list.filterNot { it.spec.id == sessionId } }
        runCatching { paths.sessionDir(sessionId).deleteRecursively() }
        ContainerService.syncForeground(context, _sessions.value.count { it.running })
    }

    fun stopAll() {
        _sessions.value.map { it.spec.id }.forEach(::stopSession)
    }

    private fun startPtyTerminal(
        spec: SessionSpec,
        settings: OmegaSettings,
        palette: MaterialYouPalette,
    ) {
        scope.launch {
            val launchCmd = withContext(Dispatchers.IO) {
                prepareEnvironmentFiles(settings, palette)
                backend.buildLaunchCommand(
                    spec = spec,
                    settings = settings,
                    resolvConf = paths.resolvConfFile,
                    fakeCpuInfo = fakeCpuOrNull(settings),
                    externalStorage = extStorageOrNull(settings),
                )
            }

            val terminal = TerminalSession(
                launchCmd.executable,
                launchCmd.cwd,
                launchCmd.argv.toTypedArray(),
                launchCmd.envp(),
                TRANSCRIPT_ROWS,
                TermuxClient(spec.id),
            )
            terminal.initializeEmulator(80, 24, 12, 24)
            updateSession(spec.id) {
                it.copy(
                    pid = terminal.pid,
                    terminal = terminal,
                    statusText = "Running",
                )
            }
            _events.tryEmit(SessionUiEvent.OpenTerminal(spec.id))
        }
    }

    private fun startGraphicalSession(
        spec: SessionSpec,
        settings: OmegaSettings,
        palette: MaterialYouPalette,
    ) {
        scope.launch(Dispatchers.IO) {
            try {
                prepareEnvironmentFiles(settings, palette)

                if (spec.gpuBackend == ResolvedGpuBackend.VIRGL && paths.virglServerBinary.exists()) {
                    virglDaemons[spec.id] = VirglServer.start(paths, spec.id)
                }

                if (spec.mode == DisplayMode.TERMUX_X11) {
                    DisplayBridge.startTermuxX11(context, paths, spec.id, spec.displayNumber)
                }

                if (spec.audioEnabled) {
                    val audio = AudioPipe(paths.audioFifoFile(spec.id))
                    audioPipes[spec.id] = audio
                    launch { audio.run() }
                }

                val launchCmd = backend.buildLaunchCommand(
                    spec = spec,
                    settings = settings,
                    resolvConf = paths.resolvConfFile,
                    fakeCpuInfo = fakeCpuOrNull(settings),
                    externalStorage = extStorageOrNull(settings),
                )

                val pb = ProcessBuilder(launchCmd.argv)
                pb.environment().putAll(launchCmd.env)
                pb.directory(File(launchCmd.cwd))
                pb.redirectErrorStream(true)

                val proc = pb.start()
                val logBuffer = StringBuilder()
                val logReader = launch {
                    runCatching {
                        proc.inputStream.bufferedReader().forEachLine { line ->
                            synchronized(logBuffer) {
                                if (logBuffer.length > MAX_LOG_CHARS) {
                                    logBuffer.delete(0, logBuffer.length - MAX_LOG_CHARS / 2)
                                }
                                logBuffer.appendLine(line)
                            }
                            updateSession(spec.id) { s ->
                                val tail = synchronized(logBuffer) { logBuffer.toString() }
                                s.copy(logTail = tail, revision = s.revision + 1)
                            }
                        }
                    }
                }

                if (spec.mode == DisplayMode.WAYVNC_HYPRLAND) {
                    val vncSock = paths.wayvncSocketFile(spec.id)
                    updateSession(spec.id) { it.copy(statusText = "Waiting for Hyprland & wayvnc...") }
                    val ready = DisplayBridge.awaitWayvncReady(
                        socketFile = vncSock,
                        isSessionAlive = { proc.isAlive },
                    )
                    if (ready) {
                        val sockPath = vncSock.takeIf { it.exists() }?.absolutePath
                        updateSession(spec.id) {
                            it.copy(
                                statusText = "Hyprland running (${spec.width}x${spec.height})",
                                vncSocketPath = sockPath,
                            )
                        }
                        withContext(Dispatchers.Main) {
                            _events.tryEmit(SessionUiEvent.OpenAvnc(spec.id, sockPath))
                        }
                    } else if (proc.isAlive) {
                        withContext(Dispatchers.Main) {
                            _events.tryEmit(SessionUiEvent.ShowError("Hyprland started but wayvnc did not respond within 25s. Check session logs."))
                        }
                    }
                } else if (spec.mode == DisplayMode.TERMUX_X11) {
                    updateSession(spec.id) {
                        it.copy(statusText = "Running on Termux:X11 (${spec.gpuBackend.label})")
                    }
                    withContext(Dispatchers.Main) {
                        _events.tryEmit(SessionUiEvent.OpenTermuxX11(spec.id))
                    }
                }

                val code = proc.waitFor()
                logReader.cancel()
                audioPipes.remove(spec.id)?.stop()
                virglDaemons.remove(spec.id)?.stop()
                if (spec.mode == DisplayMode.TERMUX_X11) {
                    DisplayBridge.stopTermuxX11(context)
                }
                val finalLogs = synchronized(logBuffer) { logBuffer.toString().trim() }
                updateSession(spec.id) {
                    it.copy(
                        exitCode = it.exitCode ?: code,
                        statusText = if (code == 0) "Exited cleanly" else "Exited (code $code)",
                        logTail = finalLogs,
                    )
                }
                withContext(Dispatchers.Main) {
                    ContainerService.syncForeground(context, _sessions.value.count { it.running })
                }
            } catch (e: Exception) {
                Log.e(TAG, "Graphical session failed", e)
                audioPipes.remove(spec.id)?.stop()
                virglDaemons.remove(spec.id)?.stop()
                updateSession(spec.id) {
                    it.copy(
                        exitCode = -1,
                        statusText = "Failed: ${e.message}",
                        logTail = e.stackTraceToString().take(4096),
                    )
                }
                withContext(Dispatchers.Main) {
                    _events.tryEmit(SessionUiEvent.ShowError(e.message ?: "Session failed"))
                    ContainerService.syncForeground(context, _sessions.value.count { it.running })
                }
            }
        }
    }

    private fun prepareEnvironmentFiles(settings: OmegaSettings, palette: MaterialYouPalette) {
        paths.ensureBaseDirs()
        HostDns.refresh(context, paths.resolvConfFile)
        if (settings.useFakeCpuInfo) {
            FakeProc.prepareCpuInfo(paths.fakeProcDir)
        }
        if (settings.syncThemeToHyprland && paths.isArchInstalled()) {
            MaterialYouBridge.syncToRootfs(paths.rootfsDir, palette, settings)
        }
        ArchInstaller(context, paths).ensureHelperScripts()
    }

    private fun fakeCpuOrNull(settings: OmegaSettings): File? =
        if (settings.useFakeCpuInfo) File(paths.fakeProcDir, "cpuinfo").takeIf { it.exists() } else null

    private fun extStorageOrNull(settings: OmegaSettings): File? =
        if (settings.bindExternalStorage) paths.externalStorageDirOrNull() else null

    private fun updateSession(sessionId: String, transform: (RunningSession) -> RunningSession) {
        _sessions.update { list -> list.map { if (it.spec.id == sessionId) transform(it) else it } }
    }

    private inner class TermuxClient(private val sessionId: String) : TerminalSessionClient {
        override fun onTextChanged(changedSession: TerminalSession) {
            screenListeners[sessionId]?.invoke()
            updateSession(sessionId) { it.copy(revision = it.revision + 1) }
        }

        override fun onTitleChanged(changedSession: TerminalSession) {
            updateSession(sessionId) { it.copy(title = changedSession.title) }
        }

        override fun onSessionFinished(finishedSession: TerminalSession) {
            screenListeners[sessionId]?.invoke()
            updateSession(sessionId) {
                it.copy(
                    exitCode = finishedSession.exitStatus,
                    statusText = "Exited (${finishedSession.exitStatus})",
                )
            }
            scope.launch(Dispatchers.IO) { ProcessTree.killSession(sessionId, finishedSession.pid) }
            ContainerService.syncForeground(context, _sessions.value.count { it.running })
        }

        override fun onCopyTextToClipboard(session: TerminalSession, text: String?) {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return
            cm.setPrimaryClip(ClipData.newPlainText("Omega Z", text ?: return))
        }

        override fun onPasteTextFromClipboard(session: TerminalSession?) {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return
            val clip = cm.primaryClip ?: return
            val text = clip.getItemAt(0)?.coerceToText(context)?.toString() ?: return
            session?.emulator?.paste(text)
        }

        override fun onBell(session: TerminalSession) {}
        override fun onColorsChanged(session: TerminalSession) = onTextChanged(session)
        override fun onTerminalCursorStateChange(state: Boolean) {
            screenListeners[sessionId]?.invoke()
        }

        override fun getTerminalCursorStyle(): Int? = null
        override fun logError(tag: String?, message: String?) { Log.e(tag, message.orEmpty()) }
        override fun logWarn(tag: String?, message: String?) { Log.w(tag, message.orEmpty()) }
        override fun logInfo(tag: String?, message: String?) { Log.i(tag, message.orEmpty()) }
        override fun logDebug(tag: String?, message: String?) { Log.d(tag, message.orEmpty()) }
        override fun logVerbose(tag: String?, message: String?) { Log.v(tag, message.orEmpty()) }
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) { Log.e(tag, message, e) }
        override fun logStackTrace(tag: String?, e: Exception?) { Log.e(tag, "", e) }
    }

    private companion object {
        const val TAG = "SessionManager"
        const val TRANSCRIPT_ROWS = 5000
        const val MAX_LOG_CHARS = 12_000
    }
}
