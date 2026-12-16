// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.content.Context
import android.os.StatFs
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Downloads and configures Arch Linux ARM (`aarch64`) for unrooted PRoot on Android,
 * patches `pacman.conf` (`DisableSandbox`), initializes `pacman` keys, and installs the
 * Hyprland + WayVNC + VirGL desktop stack on request.
 */
class ArchInstaller(
    private val context: Context,
    private val paths: ContainerPaths,
) {
    /**
     * Installs base Arch Linux ARM into [ContainerPaths.rootfsDir]. Call from a background IO dispatcher.
     */
    fun installBaseArch(onStage: (InstallStage) -> Unit) {
        paths.ensureBaseDirs()
        val freeMb = availableStorageMb(paths.filesDir)
        if (freeMb in 1..MIN_FREE_MB) {
            onStage(InstallStage.Failed("Not enough free space (${freeMb} MB left, need at least $MIN_FREE_MB MB)"))
            return
        }

        val archiveFile = File(paths.cacheDir, "ArchLinuxARM-aarch64-latest.tar.gz")
        try {
            downloadWithMirrors(archiveFile, onStage)
            extractRootfs(archiveFile, onStage)
            configureBaseRootfs(onStage)
            onStage(InstallStage.Done("Arch Linux ARM ready"))
        } catch (e: Exception) {
            onStage(InstallStage.Failed(e.message ?: "Arch installation failed", e.stackTraceToString()))
        } finally {
            archiveFile.delete()
        }
    }

    /**
     * Installs Hyprland, WayVNC, Waybar, Kitty, Wofi, Mesa, XWayland, and PipeWire inside Arch.
     */
    fun installHyprlandDesktop(onStage: (InstallStage) -> Unit) {
        if (!paths.isArchInstalled()) {
            onStage(InstallStage.Failed("Install base Arch Linux ARM first."))
            return
        }
        try {
            onStage(InstallStage.Configuring("Refreshing DNS and base scripts..."))
            val resolv = HostDns.refresh(context, paths.resolvConfFile)
            val cpuInfo = FakeProc.prepareCpuInfo(paths.fakeProcDir)
            ensureHelperScripts()
            patchRootfsPacmanAndMirrors()

            val packages = DESKTOP_PACKAGES.joinToString(" ")
            val script =
                """
                |set -e
                |export PACMAN_COLOR=never
                |echo "[Omega Z] Refreshing Arch keyring & databases..."
                |pacman -Sy --noconfirm archlinuxarm-keyring || true
                |echo "[Omega Z] Installing Hyprland, WayVNC, Waybar, Mesa, Kitty, Wofi, PipeWire..."
                |pacman -Syu --noconfirm --needed $packages
                |echo "[Omega Z] Hyprland desktop packages installed."
                """.trimMargin()

            runRootfsCommand(script, resolv, cpuInfo) { line ->
                onStage(InstallStage.Configuring(line))
            }
            onStage(InstallStage.Done("Hyprland Desktop installed"))
        } catch (e: Exception) {
            onStage(InstallStage.Failed(e.message ?: "Hyprland installation failed", e.stackTraceToString()))
        }
    }

    /** Ensures `virgl-run` and `omega-hyprland-session` helper scripts exist inside Arch `/usr/local/bin`. */
    fun ensureHelperScripts() {
        val localBin = File(paths.rootfsDir, "usr/local/bin").apply { mkdirs() }

        File(localBin, "virgl-run").apply {
            writeText(
                """
                |#!/bin/sh
                |unset LIBGL_ALWAYS_SOFTWARE
                |export GALLIUM_DRIVER=virpipe
                |export VTEST_SOCKET_NAME=/tmp/.X11-unix/.virgl_test
                |export MESA_GL_VERSION_OVERRIDE=4.3COMPAT
                |export MESA_GLSL_VERSION_OVERRIDE=430
                |export MESA_GLES_VERSION_OVERRIDE=3.2
                |exec "${'$'}@"
                |""".trimMargin(),
            )
            setExecutable(true, false)
        }

        File(localBin, "omega-hyprland-session").apply {
            writeText(
                """
                |#!/bin/sh
                |set -e
                |export AQ_BACKEND=headless
                |export LIBSEAT_BACKEND=noop
                |export XDG_SESSION_TYPE=wayland
                |export XDG_CURRENT_DESKTOP=Hyprland
                |export XDG_SESSION_DESKTOP=Hyprland
                |export MOZ_ENABLE_WAYLAND=1
                |export QT_QPA_PLATFORM=wayland
                |export QT_WAYLAND_DISABLE_WINDOWDECORATION=1
                |export GDK_BACKEND=wayland,x11
                |export SDL_VIDEODRIVER=wayland,x11
                |export WLR_RENDERER_ALLOW_SOFTWARE=1
                |export LIBGL_ALWAYS_SOFTWARE=1
                |
                |RUNTIME_DIR="${'$'}{XDG_RUNTIME_DIR:-/tmp/omega-runtime}"
                |mkdir -p "${'$'}RUNTIME_DIR" && chmod 700 "${'$'}RUNTIME_DIR"
                |VNC_SOCKET="${'$'}{VNC_SOCK:-/tmp/.X11-unix/wayvnc.sock}"
                |rm -f "${'$'}RUNTIME_DIR"/wayland-* "${'$'}VNC_SOCKET" 2>/dev/null || true
                |
                |WIDTH="${'$'}{OMEGA_WIDTH:-1280}"
                |HEIGHT="${'$'}{OMEGA_HEIGHT:-720}"
                |SCALE="${'$'}{OMEGA_SCALE:-1.0}"
                |
                |Hyprland &
                |HYPR_PID=${'$'}!
                |
                |i=0
                |SIG=""
                |while [ "${'$'}i" -lt 120 ]; do
                |    SIG=${'$'}(ls -1 "${'$'}RUNTIME_DIR/hypr" 2>/dev/null | head -n1 || true)
                |    WL=${'$'}(ls -1 "${'$'}RUNTIME_DIR" 2>/dev/null | grep '^wayland-[0-9]*$' | head -n1 || true)
                |    if [ -n "${'$'}SIG" ] && [ -n "${'$'}WL" ] && [ -S "${'$'}RUNTIME_DIR/${'$'}WL" ]; then
                |        break
                |    fi
                |    if ! kill -0 "${'$'}HYPR_PID" 2>/dev/null; then
                |        wait "${'$'}HYPR_PID" || true
                |        exit 1
                |    fi
                |    sleep 0.15
                |    i=${'$'}((i + 1))
                |done
                |
                |export HYPRLAND_INSTANCE_SIGNATURE="${'$'}SIG"
                |export WAYLAND_DISPLAY="${'$'}{WL:-wayland-1}"
                |
                |OUT=${'$'}(hyprctl monitors 2>/dev/null | awk '/^Monitor /{print ${'$'}2; exit}' || true)
                |if [ -z "${'$'}OUT" ]; then
                |    hyprctl output create headless HEADLESS-1 >/dev/null 2>&1 || true
                |    OUT="HEADLESS-1"
                |fi
                |hyprctl keyword monitor "${'$'}OUT,${'$'}WIDTHx${'$'}HEIGHT@60,0x0,${'$'}SCALE" >/dev/null 2>&1 || true
                |
                |if wayvnc --help 2>&1 | grep -q 'unix:'; then
                |    wayvnc "unix:${'$'}VNC_SOCKET" &
                |elif wayvnc --help 2>&1 | grep -q -- '--unix-socket'; then
                |    wayvnc -u "${'$'}VNC_SOCKET" &
                |else
                |    wayvnc 127.0.0.1 5900 &
                |fi
                |VNC_PID=${'$'}!
                |
                |wait "${'$'}HYPR_PID" || true
                |kill "${'$'}VNC_PID" 2>/dev/null || true
                |""".trimMargin(),
            )
            setExecutable(true, false)
        }
    }

    private fun downloadWithMirrors(destination: File, onStage: (InstallStage) -> Unit) {
        var lastError: Exception? = null
        for (urlString in ARCH_ARM_MIRRORS) {
            val host = runCatching { URL(urlString).host }.getOrDefault(urlString)
            try {
                onStage(InstallStage.Downloading(0L, 0L, host))
                downloadSingleUrl(urlString, host, destination, onStage)
                return
            } catch (e: Exception) {
                lastError = e
                destination.delete()
            }
        }
        throw IOException("All Arch Linux ARM mirrors failed: ${lastError?.message}", lastError)
    }

    private fun downloadSingleUrl(
        urlString: String,
        host: String,
        destination: File,
        onStage: (InstallStage) -> Unit,
    ) {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "OmegaZ/0.1 (ArchARM Android)")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from $host")
            val total = conn.contentLengthLong
            var downloaded = 0L
            var lastNotify = 0L
            conn.inputStream.use { input ->
                FileOutputStream(destination).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastNotify > 200) {
                            onStage(InstallStage.Downloading(downloaded, total, host))
                            lastNotify = now
                        }
                    }
                }
            }
            onStage(InstallStage.Downloading(downloaded, total, host))
        } finally {
            conn.disconnect()
        }
    }

    private fun extractRootfs(archiveFile: File, onStage: (InstallStage) -> Unit) {
        onStage(InstallStage.Extracting("Preparing rootfs directory..."))
        if (paths.rootfsDir.exists()) {
            paths.rootfsDir.deleteRecursively()
        }
        paths.rootfsDir.mkdirs()

        val proot = paths.prootBinary
        check(proot.exists()) { "Missing PRoot binary: ${proot.absolutePath}" }
        val hostTar = prepareHostTar()

        onStage(InstallStage.Extracting("Extracting Arch Linux ARM via PRoot..."))
        val pb = ProcessBuilder(
            proot.absolutePath,
            "--link2symlink",
            "-0",
            hostTar.absolutePath,
            "-xpf",
            "-",
            "-C",
            paths.rootfsDir.absolutePath,
        )
        pb.environment().apply {
            put("PROOT_TMP_DIR", paths.prootWorkDir.absolutePath)
            if (paths.loaderBinary.exists()) put("PROOT_LOADER", paths.loaderBinary.absolutePath)
            if (paths.loader32Binary.exists()) put("PROOT_LOADER_32", paths.loader32Binary.absolutePath)
        }
        pb.redirectErrorStream(true)

        val process = pb.start()
        val errorTail = StringBuilder()
        val readerThread = Thread {
            runCatching {
                process.inputStream.bufferedReader().forEachLine { line ->
                    if (errorTail.length < 4096) errorTail.appendLine(line)
                }
            }
        }.apply { isDaemon = true; start() }

        GZIPInputStream(BufferedInputStream(FileInputStream(archiveFile), 64 * 1024)).use { gzip ->
            process.outputStream.use { tarOut ->
                val buf = ByteArray(64 * 1024)
                var totalRead = 0L
                var lastReport = 0L
                while (true) {
                    val n = gzip.read(buf)
                    if (n < 0) break
                    tarOut.write(buf, 0, n)
                    totalRead += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 350) {
                        val mb = totalRead / (1024L * 1024L)
                        onStage(InstallStage.Extracting("Extracted ${mb} MB..."))
                        lastReport = now
                    }
                }
                tarOut.flush()
            }
        }

        val exit = process.waitFor()
        readerThread.join(1000)
        // Toybox tar may return non-zero on harmless /dev mknod warnings inside PRoot; verify pacman binary.
        if (exit != 0 && !paths.isArchInstalled()) {
            throw IOException("tar extraction failed (exit=$exit): $errorTail")
        }

        listOf("dev", "proc", "sys", "tmp", "mnt/sdcard", "root").forEach { rel ->
            File(paths.rootfsDir, rel).mkdirs()
        }
    }

    private fun configureBaseRootfs(onStage: (InstallStage) -> Unit) {
        onStage(InstallStage.Configuring("Configuring pacman (DisableSandbox) & mirrors..."))
        patchRootfsPacmanAndMirrors()
        File(paths.rootfsDir, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
        val resolv = HostDns.refresh(context, paths.resolvConfFile)
        File(paths.rootfsDir, "etc/resolv.conf").writeText(resolv.readText())
        val cpuInfo = FakeProc.prepareCpuInfo(paths.fakeProcDir)
        ensureHelperScripts()

        val initScript =
            """
            |set -e
            |echo "[Omega Z] Initializing pacman keyring..."
            |pacman-key --init
            |pacman-key --populate archlinuxarm
            |echo "[Omega Z] Generating en_US.UTF-8 locale config..."
            |if [ -f /etc/locale.gen ]; then
            |    sed -i 's/^#en_US.UTF-8 UTF-8/en_US.UTF-8 UTF-8/' /etc/locale.gen || true
            |fi
            |echo "LANG=en_US.UTF-8" > /etc/locale.conf
            |mkdir -p /root/.config
            |""".trimMargin()

        runRootfsCommand(initScript, resolv, cpuInfo) { line ->
            onStage(InstallStage.Configuring(line))
        }
    }

    private fun patchRootfsPacmanAndMirrors() {
        val pacmanConf = File(paths.rootfsDir, "etc/pacman.conf")
        if (pacmanConf.exists()) {
            pacmanConf.writeText(patchPacmanConf(pacmanConf.readText()))
        }
        val mirrorList = File(paths.rootfsDir, "etc/pacman.d/mirrorlist")
        mirrorList.parentFile?.mkdirs()
        mirrorList.writeText(
            """
            |# Configured by Omega Z
            |Server = https://ca.us.mirror.archlinuxarm.org/${'$'}arch/${'$'}repo
            |Server = https://jp.mirror.archlinuxarm.org/${'$'}arch/${'$'}repo
            |Server = http://mirror.archlinuxarm.org/${'$'}arch/${'$'}repo
            |""".trimMargin(),
        )
    }

    private fun runRootfsCommand(
        script: String,
        resolv: File,
        cpuInfo: File?,
        onOutput: (String) -> Unit,
    ) {
        val proot = paths.prootBinary
        val spec = SessionSpec(
            id = "setup",
            title = "Arch Setup",
            mode = DisplayMode.TERMINAL,
            command = script,
            gpuBackend = ResolvedGpuBackend.SOFTWARE,
            audioEnabled = false,
        )
        val launch = ProotBackend(paths).buildLaunchCommand(
            spec = spec,
            settings = OmegaSettings(audioEnabled = false, bindExternalStorage = false),
            resolvConf = resolv,
            fakeCpuInfo = cpuInfo,
            externalStorage = null,
        )
        val pb = ProcessBuilder(launch.argv)
        pb.environment().putAll(launch.env)
        pb.directory(proot.parentFile ?: paths.rootfsDir)
        pb.redirectErrorStream(true)

        val process = pb.start()
        val tail = ArrayDeque<String>(24)
        process.inputStream.bufferedReader().forEachLine { line ->
            if (line.isNotBlank()) {
                if (tail.size >= 24) tail.removeFirst()
                tail.addLast(line)
                onOutput(line.take(120))
            }
        }
        val exit = process.waitFor()
        if (exit != 0) {
            throw IOException("Arch setup exited with code $exit:\n${tail.joinToString("\n")}")
        }
    }

    private fun prepareHostTar(): File {
        val dest = File(paths.hostToolsDir, "tar")
        val src = File("/system/bin/tar")
        if (!dest.exists() || dest.length() != src.length()) {
            src.copyTo(dest, overwrite = true)
            dest.setExecutable(true, false)
        }
        return dest
    }

    private fun availableStorageMb(dir: File): Long = runCatching {
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes / (1024L * 1024L)
    }.getOrDefault(0L)

    companion object {
        private const val MIN_FREE_MB = 1_500L

        val ARCH_ARM_MIRRORS = listOf(
            "https://ca.us.mirror.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
            "https://jp.mirror.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
            "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
        )

        val DESKTOP_PACKAGES = listOf(
            "hyprland",
            "wayvnc",
            "waybar",
            "kitty",
            "wofi",
            "mako",
            "swaybg",
            "xorg-xwayland",
            "xorg-xrdb",
            "pipewire",
            "pipewire-pulse",
            "mesa",
            "mesa-utils",
            "libglvnd",
            "ttf-dejavu",
            "noto-fonts",
            "adwaita-icon-theme",
            "sudo",
            "git",
            "nano",
        )

        /**
         * Ensures `DisableSandbox` is active in `/etc/pacman.conf` (essential for unprivileged
         * Android PRoot where Landlock/seccomp sandboxing fails) and enables parallel downloads.
         */
        fun patchPacmanConf(raw: String): String {
            var hasDisableSandbox = false
            val lines = raw.lineSequence().map { line ->
                val trimmed = line.trim()
                when {
                    trimmed == "DisableSandbox" || trimmed == "#DisableSandbox" -> {
                        hasDisableSandbox = true
                        "DisableSandbox"
                    }
                    trimmed == "#Color" -> "Color"
                    trimmed.startsWith("#ParallelDownloads") -> "ParallelDownloads = 5"
                    else -> line
                }
            }.toMutableList()

            if (!hasDisableSandbox) {
                val optionsIndex = lines.indexOfFirst { it.trim() == "[options]" }
                if (optionsIndex >= 0) {
                    lines.add(optionsIndex + 1, "DisableSandbox")
                } else {
                    lines.add(0, "[options]")
                    lines.add(1, "DisableSandbox")
                }
            }
            return lines.joinToString("\n") + "\n"
        }
    }
}
