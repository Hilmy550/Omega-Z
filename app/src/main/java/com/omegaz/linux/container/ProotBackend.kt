// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import java.io.File

/**
 * Builds PRoot launch commands and wrapped guest shell scripts for Arch Linux ARM sessions
 * (interactive terminal, Termux:X11 VirGL GUI apps, and headless Hyprland + wayvnc desktop).
 */
class ProotBackend(
    private val prootBinary: File,
    private val loaderBinary: File?,
    private val loader32Binary: File?,
    private val rootfsDir: File,
    private val prootWorkDir: File,
    private val kgslDevice: File,
    private val x11SocketDirProvider: (String) -> File,
    private val runtimeDirProvider: (String) -> File,
) {
    constructor(paths: ContainerPaths) : this(
        prootBinary = paths.prootBinary,
        loaderBinary = paths.loaderBinary,
        loader32Binary = paths.loader32Binary,
        rootfsDir = paths.rootfsDir,
        prootWorkDir = paths.prootWorkDir,
        kgslDevice = paths.kgslDevice,
        x11SocketDirProvider = paths::x11SocketDir,
        runtimeDirProvider = paths::runtimeDir,
    )

    val name: String = "PRoot (Arch ARM)"

    fun buildLaunchCommand(
        spec: SessionSpec,
        settings: OmegaSettings,
        resolvConf: File,
        fakeCpuInfo: File?,
        externalStorage: File?,
    ): LaunchCommand {
        val proot = prootBinary
        check(proot.exists()) { "Native PRoot binary not found: ${proot.absolutePath}" }

        prootWorkDir.mkdirs()
        val x11Dir = x11SocketDirProvider(spec.id)
        val runtimeDir = runtimeDirProvider(spec.id)
        val rootTmp = File(rootfsDir, "tmp").apply { mkdirs() }

        val argv = buildList {
            add(proot.absolutePath)
            add("--link2symlink")
            add("-0")
            add("-r")
            add(rootfsDir.absolutePath)
            add("-w")
            add(resolveWorkDir(spec.workDir))

            addAll(listOf("-b", "/dev"))
            addAll(listOf("-b", "/proc"))
            addAll(listOf("-b", "/sys"))
            addAll(listOf("-b", "/dev/urandom:/dev/random"))
            addAll(listOf("-b", "${rootTmp.absolutePath}:/dev/shm"))
            addAll(listOf("-b", "${x11Dir.absolutePath}:/tmp/.X11-unix"))
            addAll(listOf("-b", "${runtimeDir.absolutePath}:$GUEST_RUNTIME_DIR"))
            addAll(listOf("-b", "${resolvConf.absolutePath}:/etc/resolv.conf"))

            if (settings.useFakeCpuInfo && fakeCpuInfo?.exists() == true) {
                addAll(listOf("-b", "${fakeCpuInfo.absolutePath}:/proc/cpuinfo"))
            }
            if (spec.gpuBackend == ResolvedGpuBackend.TURNIP && kgslDevice.exists()) {
                addAll(listOf("-b", "${kgslDevice.absolutePath}:/dev/kgsl-3d0"))
            }
            if (settings.bindExternalStorage && externalStorage != null && externalStorage.exists()) {
                addAll(listOf("-b", "${externalStorage.absolutePath}:$GUEST_SDCARD_DIR"))
            }

            add("/usr/bin/env")
            add("-i")
            add("HOME=${GUEST_HOME}")
            add("USER=root")
            add("LOGNAME=root")
            add("TERM=xterm-256color")
            add("LANG=en_US.UTF-8")
            add("LC_ALL=en_US.UTF-8")
            add("PATH=$GUEST_PATH")
            add("TMPDIR=/tmp")
            add("${ProcessTree.SESSION_ENV_KEY}=${spec.id}")
            add("/bin/bash")
            add("-lc")
            add(buildGuestScript(spec))
        }

        val env = buildMap {
            put("PROOT_TMP_DIR", prootWorkDir.absolutePath)
            if (loaderBinary?.exists() == true) put("PROOT_LOADER", loaderBinary.absolutePath)
            if (loader32Binary?.exists() == true) put("PROOT_LOADER_32", loader32Binary.absolutePath)
            put("HOME", rootfsDir.absolutePath)
            put("TERM", "xterm-256color")
            put(ProcessTree.SESSION_ENV_KEY, spec.id)
        }

        return LaunchCommand(
            executable = proot.absolutePath,
            argv = argv,
            env = env,
            cwd = rootfsDir.absolutePath,
        )
    }

    /** Generates a guest bash bootstrap script for terminal, X11/VirGL, or Hyprland/wayvnc mode. */
    fun buildGuestScript(spec: SessionSpec): String = buildString {
        appendLine("set -e")
        appendLine("mkdir -p /tmp /tmp/.X11-unix '$GUEST_RUNTIME_DIR' /dev/shm")
        appendLine("chmod 1777 /tmp /tmp/.X11-unix /dev/shm 2>/dev/null || true")
        appendLine("chmod 700 '$GUEST_RUNTIME_DIR' 2>/dev/null || true")
        appendLine("export XDG_RUNTIME_DIR='$GUEST_RUNTIME_DIR'")
        appendLine("export XDG_DATA_DIRS='/usr/local/share:/usr/share'")
        appendLine("export XDG_CONFIG_HOME='$GUEST_HOME/.config'")
        appendLine("if [ -d /usr/share/themes/adw-gtk3-dark ]; then unset GTK_THEME; else export GTK_THEME='Adwaita'; fi")

        val turnipIcd = GpuDriver.firstTurnipIcdGuestPath(rootfsDir)
        GpuDriver.guestExports(
            backend = spec.gpuBackend,
            mode = spec.mode,
            virglSocketGuestPath = GUEST_VIRGL_SOCKET,
            turnipIcdGuestPath = turnipIcd,
        ).forEach { (k, v) ->
            appendLine("export $k=${shellQuote(v)}")
        }

        if (spec.startDbus) {
            appendLine(
                """
                |if command -v dbus-daemon >/dev/null 2>&1; then
                |    rm -f "$GUEST_RUNTIME_DIR/bus"
                |    dbus-daemon --session --nofork --address="unix:path=$GUEST_RUNTIME_DIR/bus" >/dev/null 2>&1 &
                |    OMEGA_DBUS_PID=${'$'}!
                |    trap 'kill "${'$'}OMEGA_DBUS_PID" 2>/dev/null || true' EXIT
                |    export DBUS_SESSION_BUS_ADDRESS="unix:path=$GUEST_RUNTIME_DIR/bus"
                |fi
                """.trimMargin(),
            )
        }

        if (spec.audioEnabled) {
            appendLine(audioInitSnippet())
        }

        when (spec.mode) {
            DisplayMode.TERMINAL -> {
                appendLine("[ -f /etc/profile ] && . /etc/profile >/dev/null 2>&1 || true")
                if (spec.command.isBlank()) {
                    appendLine("exec /bin/bash -l")
                } else {
                    appendLine(spec.command)
                }
            }
            DisplayMode.TERMUX_X11 -> {
                appendLine("export DISPLAY=':${spec.displayNumber}'")
                appendLine("export XDG_SESSION_TYPE='x11'")
                appendLine("export GDK_BACKEND='x11'")
                appendLine("export QT_QPA_PLATFORM='xcb'")
                val cmd = spec.command.ifBlank { "exec /bin/bash -l" }
                appendLine("/bin/bash -lc ${shellQuote(cmd)}")
            }
            DisplayMode.WAYVNC_HYPRLAND -> {
                appendLine("export OMEGA_WIDTH=${spec.width}")
                appendLine("export OMEGA_HEIGHT=${spec.height}")
                appendLine("export OMEGA_SCALE=${spec.scale}")
                appendLine("export VNC_SOCK='$GUEST_VNC_SOCKET'")
                appendLine(
                    """
                    |if [ -x /usr/local/bin/omega-hyprland-session ]; then
                    |    /usr/local/bin/omega-hyprland-session
                    |    exit ${'$'}?
                    |fi
                    |echo "Hyprland session script missing. Please install Hyprland Desktop in Omega Z." >&2
                    |exit 1
                    """.trimMargin(),
                )
            }
        }
    }

    private fun resolveWorkDir(requested: String): String {
        val candidate = File(rootfsDir, requested.trimStart('/'))
        return if (candidate.exists()) requested else GUEST_HOME
    }

    private fun audioInitSnippet(): String =
        """
        |OMEGA_AUDIO_FIFO="/tmp/.X11-unix/${OmegaAudioConfig.FIFO_NAME}"
        |if command -v pulseaudio >/dev/null 2>&1; then
        |    pulseaudio --kill >/dev/null 2>&1 || true
        |    pulseaudio --daemonize=yes --exit-idle-time=-1 --disallow-exit \
        |        --load="module-pipe-sink file=${'$'}OMEGA_AUDIO_FIFO format=s16le rate=${OmegaAudioConfig.SAMPLE_RATE} channels=2 sink_name=android use_system_clock_for_timing=yes" \
        |        --load="module-native-protocol-unix auth-anonymous=1 socket=$GUEST_RUNTIME_DIR/pulse-native" >/dev/null 2>&1 || true
        |    export PULSE_SERVER="unix:$GUEST_RUNTIME_DIR/pulse-native"
        |elif command -v pipewire >/dev/null 2>&1; then
        |    PW_CONF="$GUEST_RUNTIME_DIR/omega-pipewire.conf"
        |    cat > "${'$'}PW_CONF" << 'PWEOF'
        |context.properties = {
        |    core.daemon = true
        |    core.name = pipewire-0
        |    default.clock.rate = ${OmegaAudioConfig.SAMPLE_RATE}
        |    default.clock.allowed-rates = [ ${OmegaAudioConfig.SAMPLE_RATE} ]
        |}
        |context.modules = [
        |    { name = libpipewire-module-protocol-native }
        |    { name = libpipewire-module-client-node }
        |    { name = libpipewire-module-adapter }
        |    { name = libpipewire-module-pipe-tunnel
        |      args = {
        |          tunnel.mode = sink
        |          pipe.filename = "/tmp/.X11-unix/${OmegaAudioConfig.FIFO_NAME}"
        |          audio.format = S16LE
        |          audio.rate = ${OmegaAudioConfig.SAMPLE_RATE}
        |          audio.channels = 2
        |          audio.position = [ FL FR ]
        |      }
        |    }
        |]
        |PWEOF
        |    pipewire -c "${'$'}PW_CONF" >/dev/null 2>&1 &
        |    if command -v pipewire-pulse >/dev/null 2>&1; then
        |        pipewire-pulse >/dev/null 2>&1 &
        |        export PULSE_SERVER="unix:$GUEST_RUNTIME_DIR/pulse/native"
        |    fi
        |fi
        """.trimMargin()

    companion object {
        const val GUEST_HOME = "/root"
        const val GUEST_RUNTIME_DIR = "/tmp/omega-runtime"
        const val GUEST_VIRGL_SOCKET = "/tmp/.X11-unix/.virgl_test"
        const val GUEST_VNC_SOCKET = "/tmp/.X11-unix/wayvnc.sock"
        const val GUEST_SDCARD_DIR = "/mnt/sdcard"
        const val GUEST_PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

        fun shellQuote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"
    }
}
