// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.os.Process
import java.io.File

/**
 * Tracks and reaps PRoot guest child processes belonging to an Omega Z session by scanning
 * `/proc/<pid>/environ` for `OMEGA_SESSION=<id>`. Ensures backgrounded Wayland/VirGL/audio
 * processes never linger after a session is stopped.
 */
object ProcessTree {
    const val SESSION_ENV_KEY = "OMEGA_SESSION"

    fun killSession(sessionId: String, rootPid: Int = 0) {
        if (rootPid > 0) {
            runCatching { Process.killProcess(rootPid) }
        }
        val marker = "$SESSION_ENV_KEY=$sessionId"
        val selfPid = Process.myPid()
        val pids = findPidsByEnvironMarker(marker).filter { it != selfPid }
        pids.forEach { pid -> runCatching { Process.sendSignal(pid, 15) } } // SIGTERM
        if (pids.isNotEmpty()) {
            runCatching { Thread.sleep(250) }
            findPidsByEnvironMarker(marker)
                .filter { it != selfPid }
                .forEach { pid -> runCatching { Process.killProcess(pid) } }
        }
    }

    fun findPidsByEnvironMarker(marker: String): List<Int> {
        val proc = File("/proc")
        val entries = proc.listFiles() ?: return emptyList()
        val matched = mutableListOf<Int>()
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue
            val environ = File(entry, "environ")
            val raw = runCatching { environ.readBytes() }.getOrNull() ?: continue
            if (hasEnvEntry(raw, marker)) {
                matched += pid
            }
        }
        return matched
    }

    internal fun hasEnvEntry(environBytes: ByteArray, entry: String): Boolean {
        val text = environBytes.toString(Charsets.UTF_8)
        return text.split('\u0000').any { it == entry }
    }
}
