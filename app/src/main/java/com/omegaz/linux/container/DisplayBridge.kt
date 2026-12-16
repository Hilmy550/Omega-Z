// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.system.Os
import android.util.Log
import com.gaurav.avnc.ui.prefs.PrefsActivity
import com.gaurav.avnc.ui.vnc.createVncIntent
import com.gaurav.avnc.vnc.VncUri
import com.termux.x11.CmdEntryPointService
import com.termux.x11.LoriePreferences
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.pow

/**
 * Coordinates the Android graphical display frontends:
 * - **AVNC** (`wayvnc` Unix socket / fallback TCP) for the Hyprland Wayland desktop
 * - **Termux:X11** (`CmdEntryPointService` + Lorie Activity) for VirGL-accelerated X11 apps
 */
object DisplayBridge {
    private const val TAG = "DisplayBridge"

    @Volatile
    private var x11ServiceStarted = false

    /** Unpacks XKB keyboard data from APK `assets/xkb` once into [ContainerPaths.xkbDir]. */
    fun ensureXkbReady(context: Context, paths: ContainerPaths): File {
        val marker = File(paths.xkbDir, "rules/evdev")
        if (marker.exists()) return paths.xkbDir
        paths.xkbDir.mkdirs()
        copyAssetTree(context, "xkb", paths.xkbDir)
        return paths.xkbDir
    }

    fun startTermuxX11(
        context: Context,
        paths: ContainerPaths,
        sessionId: String,
        displayNumber: Int = 0,
    ): File {
        val xkbRoot = ensureXkbReady(context, paths)
        val tmpDir = paths.sessionDir(sessionId)
        val x11Dir = paths.x11SocketDir(sessionId)
        val socketFile = File(x11Dir, "X$displayNumber")
        if (socketFile.exists()) socketFile.delete()

        val envKeys = arrayOf(
            "TMPDIR",
            "XKB_CONFIG_ROOT",
            "TERMUX_X11_DEBUG",
            "TERMUX_X11_OVERRIDE_PACKAGE",
        )
        val envVals = arrayOf(
            tmpDir.absolutePath,
            xkbRoot.absolutePath,
            "1",
            context.packageName,
        )

        val intent = Intent(context, CmdEntryPointService::class.java).apply {
            action = CmdEntryPointService.ACTION_START
            putExtra(CmdEntryPointService.EXTRA_ARGS, arrayOf(":$displayNumber", "+extension", "MIT-SHM"))
            putExtra(CmdEntryPointService.EXTRA_ENV_KEYS, envKeys)
            putExtra(CmdEntryPointService.EXTRA_ENV_VALUES, envVals)
        }
        context.startService(intent)
        x11ServiceStarted = true

        val deadline = System.currentTimeMillis() + 8_000L
        while (System.currentTimeMillis() < deadline) {
            if (socketFile.exists()) {
                runCatching { Os.chmod(socketFile.absolutePath, 0b110_110_110) }
                return socketFile
            }
            Thread.sleep(50)
        }
        Log.w(TAG, "Termux:X11 socket did not appear within timeout at ${socketFile.absolutePath}")
        return socketFile
    }

    fun stopTermuxX11(context: Context) {
        if (!x11ServiceStarted) return
        runCatching {
            context.startService(
                Intent(context, CmdEntryPointService::class.java).apply {
                    action = CmdEntryPointService.ACTION_STOP
                },
            )
        }
        x11ServiceStarted = false
    }

    fun openTermuxX11(context: Context) {
        val intent = Intent(context, com.termux.x11.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        context.startActivity(intent)
    }

    fun openTermuxX11Prefs(context: Context) {
        val intent = Intent(context, LoriePreferences::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openAvnc(
        context: Context,
        unixSocketPath: String?,
        adaptToScreen: Boolean = true,
        scaleRatio: Float = 0f,
    ) {
        val uriBuilder = Uri.parse("vnc://127.0.0.1:5900").buildUpon()
        if (!unixSocketPath.isNullOrBlank()) {
            uriBuilder.appendQueryParameter("UnixSocket", unixSocketPath)
        }
        val profile = VncUri(uriBuilder.build().toString()).toServerProfile().apply {
            resizeRemoteDesktop = adaptToScreen
            resizeRemoteDesktopScaleFactor = 4f.pow(scaleRatio)
        }
        val intent = createVncIntent(context, profile).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        context.startActivity(intent)
    }

    fun openAvncPrefs(context: Context) {
        val intent = Intent(context, PrefsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun awaitWayvncReady(
        socketFile: File,
        isSessionAlive: () -> Boolean,
        timeoutMs: Long = 25_000L,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && isSessionAlive()) {
            if (socketFile.exists()) return true
            if (isLocalPortListening(5900)) return true
            Thread.sleep(150)
        }
        return false
    }

    fun probeDeviceCapabilities(paths: ContainerPaths): DeviceCapabilities {
        val kgsl = paths.kgslDevice.exists() && paths.kgslDevice.canRead() && paths.kgslDevice.canWrite()
        val hardware = listOfNotNull(Build.SOC_MODEL.takeIf { it.isNotBlank() && it != "UNKNOWN" }, Build.HARDWARE)
            .distinct()
            .joinToString(" / ")
        return DeviceCapabilities(
            abis = Build.SUPPORTED_ABIS.toList(),
            socHint = hardware,
            hasKgsl = kgsl,
            hasVirglNative = paths.virglServerBinary.exists(),
            androidUid = android.os.Process.myUid(),
        )
    }

    private fun isLocalPortListening(port: Int): Boolean = runCatching {
        Socket().use { sock ->
            sock.connect(InetSocketAddress("127.0.0.1", port), 80)
            true
        }
    }.getOrDefault(false)

    private fun copyAssetTree(context: Context, assetPath: String, targetDir: File) {
        val children = runCatching { context.assets.list(assetPath) }.getOrNull() ?: return
        if (children.isEmpty()) {
            targetDir.parentFile?.mkdirs()
            runCatching {
                context.assets.open(assetPath).use { input ->
                    targetDir.outputStream().use { output -> input.copyTo(output) }
                }
            }
            return
        }
        targetDir.mkdirs()
        for (child in children) {
            copyAssetTree(context, "$assetPath/$child", File(targetDir, child))
        }
    }
}
