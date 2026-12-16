// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

/**
 * Native JNI bridge (`libomegaz.so`) for spawning PTY-backed guest processes cleanly,
 * adjusting window size, waiting on child PIDs, and tuning FIFO pipe buffer sizes.
 */
object Pty {
    init {
        System.loadLibrary("omegaz")
    }

    external fun spawn(
        path: String,
        argv: Array<String>,
        envp: Array<String>,
        cwd: String?,
        rows: Int,
        cols: Int,
        pidOut: IntArray,
        keepFds: IntArray? = null,
    ): Int

    external fun setWindowSize(fd: Int, rows: Int, cols: Int)

    external fun waitFor(pid: Int): Int

    external fun close(fd: Int)

    external fun fcntlInt(fd: Int, cmd: Int, arg: Int): Int
}
