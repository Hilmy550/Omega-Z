// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import java.io.File

/**
 * Generates a sanitized `/proc/cpuinfo` file to bind-mount inside Arch Linux ARM PRoot.
 *
 * ARMv9 cores (Cortex-X3/X4/A715/A720/A510/A520) advertise SVE/SVE2 flags in `/proc/cpuinfo`
 * and new `CPU part` IDs, even on Android kernels where unprivileged containers or JIT/LLVM
 * (llvmpipe / Mesa / SpiderMonkey) hit `SIGILL` on SVE instructions. Masking those parts to
 * `0xd41` (Cortex-A78) and stripping `sve*` feature flags keeps software/VirGL rendering stable.
 */
object FakeProc {
    private val HOST_CPUINFO = File("/proc/cpuinfo")

    private val ARMV9_PARTS = setOf(
        "0xd46", // Cortex-A510
        "0xd47", // Cortex-A710
        "0xd48", // Cortex-X2
        "0xd4d", // Cortex-A715
        "0xd4e", // Cortex-X3
        "0xd80", // Cortex-A520
        "0xd81", // Cortex-A720
        "0xd82", // Cortex-X4
        "0xd85", // Cortex-X925
        "0xd87", // Cortex-A725
    )

    private const val CORTEX_A78_PART = "0xd41"

    /** Writes a safe masked `cpuinfo` file into [destDir] when `/proc/cpuinfo` needs masking. */
    fun prepareCpuInfo(destDir: File): File? {
        destDir.mkdirs()
        val source = runCatching {
            if (HOST_CPUINFO.canRead()) HOST_CPUINFO.readText() else null
        }.getOrNull() ?: return null
        val sanitized = sanitizeCpuInfo(source)
        val out = File(destDir, "cpuinfo")
        out.writeText(sanitized)
        return out
    }

    /** Strips SVE feature flags and remaps ARMv9 CPU part IDs to Cortex-A78 (`0xd41`). */
    fun sanitizeCpuInfo(raw: String): String =
        raw.lineSequence().joinToString("\n") { line ->
            when {
                line.startsWith("Features") && line.contains(':') -> {
                    val prefix = line.substringBefore(':')
                    val features = line.substringAfter(':')
                        .trim()
                        .split(Regex("\\s+"))
                        .filterNot { it == "sve" || it.startsWith("sve2") || it.startsWith("svei8mm") || it.startsWith("svebf16") || it.startsWith("sme") }
                    "$prefix\t: ${features.joinToString(" ")}"
                }
                line.startsWith("CPU part") && line.contains(':') -> {
                    val part = line.substringAfter(':').trim().lowercase()
                    if (part in ARMV9_PARTS) {
                        "${line.substringBefore(':')}\t: $CORTEX_A78_PART"
                    } else {
                        line
                    }
                }
                else -> line
            }
        }
}
