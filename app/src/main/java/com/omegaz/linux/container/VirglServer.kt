// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.system.Os
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Manages the per-session native `libvirgl-server.so` daemon on Android.
 * Accepts Mesa `virpipe` vtest commands over a Unix domain socket bind-mounted into Arch PRoot
 * and executes them on the phone's OpenGL ES driver (MediaTek Mali, Xclipse, Adreno, etc.).
 */
object VirglServer {
    private const val TAG = "VirglServer"
    private const val SOCKET_TIMEOUT_MS = 5_000L

    fun start(
        paths: ContainerPaths,
        sessionId: String,
        onSocketReady: (File) -> Unit = { sock -> runCatching { Os.chmod(sock.absolutePath, 0b110_110_110) } },
    ): ManagedProcess {
        val binary = paths.virglServerBinary
        check(binary.exists()) { "Native VirGL server binary not found: ${binary.absolutePath}" }

        val socketFile = paths.virglSocketFile(sessionId)
        socketFile.parentFile?.mkdirs()
        if (socketFile.exists()) socketFile.delete()

        val pb = ProcessBuilder(
            binary.absolutePath,
            "--use-egl-surfaceless",
            "--use-gles",
            "--socket-path=${socketFile.absolutePath}",
        )
        pb.environment().apply {
            val existingLd = get("LD_LIBRARY_PATH").orEmpty()
            val libDir = paths.nativeDir.absolutePath
            put("LD_LIBRARY_PATH", if (existingLd.isEmpty()) libDir else "$libDir:$existingLd")
            put(ProcessTree.SESSION_ENV_KEY, sessionId)
        }
        pb.redirectErrorStream(true)

        val process = pb.start()
        Thread({
            runCatching {
                process.inputStream.bufferedReader().forEachLine { line ->
                    Log.d(TAG, "[$sessionId] $line")
                }
            }
        }, "omega-virgl-log-$sessionId").apply { isDaemon = true }.start()

        val deadline = System.currentTimeMillis() + SOCKET_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (socketFile.exists()) {
                onSocketReady(socketFile)
                return ManagedProcess(process) { socketFile.delete() }
            }
            if (!process.isAlive) {
                throw IOException("VirGL server exited early (code=${process.exitValue()})")
            }
            Thread.sleep(25)
        }

        process.destroy()
        throw IOException("Timed out waiting for VirGL socket: ${socketFile.absolutePath}")
    }
}
