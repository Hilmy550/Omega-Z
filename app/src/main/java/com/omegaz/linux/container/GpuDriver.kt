// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import java.io.File

/**
 * Resolves the active GPU acceleration strategy for Omega Z containers:
 * - VirGL (`virgl_test_server` over Unix vtest socket) for MediaTek Mali, Exynos Xclipse, and universal GLES
 * - Turnip + Zink (`freedreno` Vulkan -> OpenGL) for Snapdragon Adreno when `/dev/kgsl-3d0` and ICD are present
 * - Software (`llvmpipe` + SVE-masked cpuinfo) fallback
 */
object GpuDriver {
    private val TURNIP_ICD_CANDIDATES = listOf(
        "usr/share/vulkan/icd.d/freedreno_icd.aarch64.json",
        "usr/share/vulkan/icd.d/freedreno_icd.armv8l.json",
    )

    fun hasTurnipIcd(rootfsDir: File): Boolean =
        TURNIP_ICD_CANDIDATES.any { File(rootfsDir, it).exists() }

    fun firstTurnipIcdGuestPath(rootfsDir: File): String =
        TURNIP_ICD_CANDIDATES.firstOrNull { File(rootfsDir, it).exists() }
            ?.let { "/$it" }
            ?: "/usr/share/vulkan/icd.d/freedreno_icd.aarch64.json"

    fun resolveBackend(
        preference: GpuMode,
        hasKgsl: Boolean,
        hasVirglNative: Boolean,
        hasTurnipInRootfs: Boolean,
    ): ResolvedGpuBackend = when (preference) {
        GpuMode.SOFTWARE -> ResolvedGpuBackend.SOFTWARE
        GpuMode.VIRGL -> if (hasVirglNative) ResolvedGpuBackend.VIRGL else ResolvedGpuBackend.SOFTWARE
        GpuMode.TURNIP -> when {
            hasKgsl -> ResolvedGpuBackend.TURNIP
            hasVirglNative -> ResolvedGpuBackend.VIRGL
            else -> ResolvedGpuBackend.SOFTWARE
        }
        GpuMode.AUTO -> when {
            hasKgsl && hasTurnipInRootfs -> ResolvedGpuBackend.TURNIP
            hasVirglNative -> ResolvedGpuBackend.VIRGL
            else -> ResolvedGpuBackend.SOFTWARE
        }
    }

    /** Shell exports applied inside the Arch guest for the resolved GPU backend and session mode. */
    fun guestExports(
        backend: ResolvedGpuBackend,
        mode: DisplayMode,
        virglSocketGuestPath: String = "/tmp/.X11-unix/.virgl_test",
        turnipIcdGuestPath: String = "/usr/share/vulkan/icd.d/freedreno_icd.aarch64.json",
    ): Map<String, String> = when (backend) {
        ResolvedGpuBackend.VIRGL -> {
            if (mode == DisplayMode.TERMUX_X11) {
                mapOf(
                    "GALLIUM_DRIVER" to "virpipe",
                    "VTEST_SOCKET_NAME" to virglSocketGuestPath,
                    "MESA_GL_VERSION_OVERRIDE" to "4.3COMPAT",
                    "MESA_GLSL_VERSION_OVERRIDE" to "430",
                    "MESA_GLES_VERSION_OVERRIDE" to "3.2",
                )
            } else {
                // Keep socket env available for `virgl-run` while headless Hyprland uses safe software composition.
                mapOf(
                    "OMEGA_VIRGL_SOCKET" to virglSocketGuestPath,
                    "VTEST_SOCKET_NAME" to virglSocketGuestPath,
                    "WLR_RENDERER_ALLOW_SOFTWARE" to "1",
                    "LIBGL_ALWAYS_SOFTWARE" to "1",
                )
            }
        }
        ResolvedGpuBackend.TURNIP -> mapOf(
            "MESA_LOADER_DRIVER_OVERRIDE" to "zink",
            "GALLIUM_DRIVER" to "zink",
            "ZINK_DESCRIPTORS" to "lazy",
            "VK_ICD_FILENAMES" to turnipIcdGuestPath,
            "MESA_VK_WSI_PRESENT_MODE" to "mailbox",
        )
        ResolvedGpuBackend.SOFTWARE -> mapOf(
            "LIBGL_ALWAYS_SOFTWARE" to "1",
            "WLR_RENDERER_ALLOW_SOFTWARE" to "1",
        )
    }
}
