// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Canonical filesystem paths used by the Arch Linux ARM container, native PRoot/VirGL helpers,
 * Material You synced dotfiles, and per-session sockets.
 */
class ContainerPaths(private val context: Context) {
    val nativeDir = File(context.applicationInfo.nativeLibraryDir)
    val prootBinary = File(nativeDir, "libproot.so")
    val virglServerBinary = File(nativeDir, "libvirgl-server.so")
    val loaderBinary = File(nativeDir, "libproot-loader.so")
    val loader32Binary = File(nativeDir, "libproot-loader32.so")

    val filesDir: File = context.filesDir
    val cacheDir: File = context.cacheDir

    val containerDir = File(filesDir, "arch")
    val rootfsDir = File(containerDir, "root")
    val configDir = File(containerDir, "config")
    val fakeProcDir = File(configDir, "fake-proc")
    val resolvConfFile = File(configDir, "resolv.conf")
    val materialYouDir = File(configDir, "material-you")

    val prootWorkDir = File(cacheDir, "proot-work")
    val hostToolsDir = File(cacheDir, "host-tools")
    val sessionsDir = File(cacheDir, "sessions")
    val xkbDir = File(filesDir, "xkb")

    val kgslDevice = File("/dev/kgsl-3d0")

    fun ensureBaseDirs() {
        containerDir.mkdirs()
        configDir.mkdirs()
        fakeProcDir.mkdirs()
        materialYouDir.mkdirs()
        prootWorkDir.mkdirs()
        hostToolsDir.mkdirs()
        sessionsDir.mkdirs()
    }

    fun guestHomeHostDir(): File = File(rootfsDir, "home/omega")

    fun sessionDir(sessionId: String): File = File(sessionsDir, sessionId).apply { mkdirs() }

    fun x11SocketDir(sessionId: String): File = File(sessionDir(sessionId), ".X11-unix").apply { mkdirs() }

    fun runtimeDir(sessionId: String): File = File(sessionDir(sessionId), "runtime").apply { mkdirs() }

    fun virglSocketFile(sessionId: String): File = File(x11SocketDir(sessionId), ".virgl_test")

    fun wayvncSocketFile(sessionId: String): File = File(x11SocketDir(sessionId), "wayvnc.sock")

    fun audioFifoFile(sessionId: String): File = File(x11SocketDir(sessionId), OmegaAudioConfig.FIFO_NAME)

    fun externalStorageDirOrNull(): File? {
        val dir = runCatching { Environment.getExternalStorageDirectory() }.getOrNull() ?: return null
        return dir.takeIf { it.exists() && it.canRead() }
    }

    fun isArchInstalled(): Boolean =
        File(rootfsDir, "usr/bin/pacman").exists() && File(rootfsDir, "usr/bin/bash").exists()

    fun isHyprlandInstalled(): Boolean =
        File(rootfsDir, "usr/bin/Hyprland").exists() || File(rootfsDir, "usr/bin/hyprland").exists()

    fun isWayvncInstalled(): Boolean = File(rootfsDir, "usr/bin/wayvnc").exists()

    fun statusSnapshot(): ContainerStatus {
        val kgsl = kgslDevice.exists() && kgslDevice.canRead() && kgslDevice.canWrite()
        return ContainerStatus(
            archInstalled = isArchInstalled(),
            hyprlandInstalled = isHyprlandInstalled(),
            wayvncInstalled = isWayvncInstalled(),
            virglReady = virglServerBinary.exists(),
            kgslAccessible = kgsl,
            turnipInstalled = GpuDriver.hasTurnipIcd(rootfsDir),
            archVersion = readArchRelease(),
            storageUsedMb = if (rootfsDir.exists()) approxSizeMb(rootfsDir) else 0L,
        )
    }

    private fun readArchRelease(): String {
        val osRelease = File(rootfsDir, "etc/os-release")
        if (!osRelease.exists()) return ""
        return runCatching {
            osRelease.useLines { lines ->
                lines.firstOrNull { it.startsWith("PRETTY_NAME=") }
                    ?.substringAfter('=')
                    ?.trim('"')
                    .orEmpty()
            }
        }.getOrDefault("")
    }

    private fun approxSizeMb(dir: File): Long {
        var total = 0L
        var count = 0
        for (file in dir.walkTopDown()) {
            if (++count > 40_000) break
            if (file.isFile && !isSymlink(file)) total += file.length()
        }
        return total / (1024L * 1024L)
    }

    private fun isSymlink(file: File): Boolean =
        runCatching { java.nio.file.Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
}
