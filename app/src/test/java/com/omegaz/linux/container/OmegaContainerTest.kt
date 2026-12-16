// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress

class OmegaContainerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `FakeProc masks ARMv9 parts and strips SVE flags`() {
        val raw = """
            processor	: 0
            Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 sve sve2 svebf16
            CPU part	: 0xd4e

            processor	: 1
            Features	: fp asimd sve2
            CPU part	: 0xd05
        """.trimIndent()

        val masked = FakeProc.sanitizeCpuInfo(raw)
        assertFalse(masked.contains("sve"))
        assertFalse(masked.contains("0xd4e"))
        assertTrue(masked.contains("0xd41"))
        assertTrue(masked.contains("0xd05"))
        assertTrue(masked.contains("asimd"))
    }

    @Test
    fun `HostDns prioritizes IPv4 and falls back safely`() {
        val addrs = listOf(
            InetAddress.getByName("2001:4860:4860::8888"),
            InetAddress.getByName("1.1.1.1"),
            InetAddress.getByName("8.8.8.8"),
        )
        val sorted = HostDns.prioritizeIpv4First(addrs)
        assertEquals(listOf("1.1.1.1", "8.8.8.8", "2001:4860:4860:0:0:0:0:8888"), sorted)

        val fallback = HostDns.formatResolvConf(emptyList())
        assertTrue(fallback.contains("nameserver 8.8.8.8"))
        assertTrue(fallback.contains("nameserver 1.1.1.1"))
    }

    @Test
    fun `ArchInstaller enables DisableSandbox in pacman conf`() {
        val stock = """
            [options]
            #Color
            #ParallelDownloads = 5
            SigLevel = Required DatabaseOptional

            [core]
            Include = /etc/pacman.d/mirrorlist
        """.trimIndent()

        val patched = ArchInstaller.patchPacmanConf(stock)
        assertTrue(patched.contains("\nDisableSandbox\n"))
        assertTrue(patched.contains("\nColor\n"))
        assertTrue(patched.contains("\nParallelDownloads = 5\n"))

        val commented = """
            [options]
            #DisableSandbox
        """.trimIndent()
        val patched2 = ArchInstaller.patchPacmanConf(commented)
        assertEquals(1, Regex("(?m)^DisableSandbox$").findAll(patched2).count())
    }

    @Test
    fun `GpuDriver picks VirGL for MediaTek Mali and Turnip for Adreno`() {
        assertEquals(
            ResolvedGpuBackend.VIRGL,
            GpuDriver.resolveBackend(GpuMode.AUTO, hasKgsl = false, hasVirglNative = true, hasTurnipInRootfs = false),
        )
        assertEquals(
            ResolvedGpuBackend.TURNIP,
            GpuDriver.resolveBackend(GpuMode.AUTO, hasKgsl = true, hasVirglNative = true, hasTurnipInRootfs = true),
        )
        assertEquals(
            ResolvedGpuBackend.VIRGL,
            GpuDriver.resolveBackend(GpuMode.TURNIP, hasKgsl = false, hasVirglNative = true, hasTurnipInRootfs = false),
        )

        val x11Exports = GpuDriver.guestExports(ResolvedGpuBackend.VIRGL, DisplayMode.TERMUX_X11)
        assertEquals("virpipe", x11Exports["GALLIUM_DRIVER"])
        assertTrue(x11Exports.containsKey("VTEST_SOCKET_NAME"))

        val hyprExports = GpuDriver.guestExports(ResolvedGpuBackend.VIRGL, DisplayMode.WAYVNC_HYPRLAND)
        assertEquals("1", hyprExports["WLR_RENDERER_ALLOW_SOFTWARE"])
        assertEquals("1", hyprExports["LIBGL_ALWAYS_SOFTWARE"])
    }

    @Test
    fun `MaterialYouBridge generates modern Hyprland configs and preserves user main conf`() {
        val rootfs = tempFolder.newFolder("arch-root")
        val palette = MaterialYouPalette.fallback(isDark = true)
        val settings = OmegaSettings(desktopBlurAndShadows = true)

        MaterialYouBridge.syncToRootfs(rootfs, palette, settings)

        val colors = File(rootfs, "root/.config/hypr/omega-colors.conf").readText()
        val hyprSettings = File(rootfs, "root/.config/hypr/omega-settings.conf").readText()
        val mainConf = File(rootfs, "root/.config/hypr/hyprland.conf")
        val waybarCss = File(rootfs, "root/.config/waybar/style.css").readText()
        val gtk4Css = File(rootfs, "root/.config/gtk-4.0/gtk.css").readText()

        assertTrue(colors.contains("#141218"))
        assertTrue(hyprSettings.contains("shadow {"))
        assertFalse(hyprSettings.contains("drop_shadow"))
        assertTrue(mainConf.readText().contains("source = ~/.config/hypr/omega-colors.conf"))
        assertTrue(waybarCss.contains("@define-color primary #D0BCFF;"))
        assertTrue(gtk4Css.contains("accent_bg_color #D0BCFF"))

        val customHeader = "# Custom user hyprland config\n"
        mainConf.writeText(customHeader)
        MaterialYouBridge.syncToRootfs(rootfs, MaterialYouPalette.fallback(isDark = false), settings)
        assertEquals(customHeader, mainConf.readText())
        assertTrue(File(rootfs, "root/.config/hypr/omega-colors.conf").readText().contains("rgba(6750A4ff)"))
        assertTrue(File(rootfs, "root/.config/waybar/style.css").readText().contains("#6750A4"))
    }

    @Test
    fun `DesktopApps filters hidden entries and strips XDG field codes`() {
        val firefox = DesktopApps.parseDesktopFile(
            "firefox",
            """
            [Desktop Entry]
            Type=Application
            Name=Firefox
            Comment=Web Browser
            Exec=/usr/lib/firefox/firefox %u
            Categories=Network;WebBrowser;
            Terminal=false
            """.trimIndent(),
        )
        assertNotNull(firefox)
        assertEquals("Firefox", firefox!!.name)
        assertEquals("/usr/lib/firefox/firefox", firefox.exec)
        assertFalse(firefox.terminal)

        val hidden = DesktopApps.parseDesktopFile(
            "helper",
            """
            [Desktop Entry]
            Type=Application
            Name=Hidden Helper
            Exec=/usr/bin/helper
            NoDisplay=true
            """.trimIndent(),
        )
        assertNull(hidden)
    }

    @Test
    fun `ProotBackend builds expected PRoot argv env and Hyprland launch script`() {
        val fakeFiles = tempFolder.newFolder("files")
        val rootfs = File(fakeFiles, "arch/root").apply { mkdirs() }
        val configDir = File(fakeFiles, "arch/config").apply { mkdirs() }
        val prootBin = File(tempFolder.root, "libproot.so").apply { writeText("") }
        val resolv = File(configDir, "resolv.conf").apply { writeText("nameserver 8.8.8.8\n") }
        val fakeCpu = File(configDir, "fake-cpuinfo").apply { writeText("processor\t: 0\n") }

        val backend = ProotBackendTestable.create(
            rootfs = rootfs,
            proot = prootBin,
            workDir = tempFolder.newFolder("proot-work"),
            sessionsDir = tempFolder.newFolder("sessions"),
        )
        val spec = SessionSpec(
            id = "abcd1234",
            title = "Hyprland Desktop",
            mode = DisplayMode.WAYVNC_HYPRLAND,
            command = "",
            gpuBackend = ResolvedGpuBackend.VIRGL,
            width = 1600,
            height = 900,
            scale = 1.25f,
        )
        val settings = OmegaSettings(useFakeCpuInfo = true, bindExternalStorage = false)
        val cmd = backend.buildLaunchCommand(spec, settings, resolv, fakeCpu, externalStorage = null)

        assertTrue(cmd.argv.contains("--link2symlink"))
        assertTrue(cmd.argv.contains("-0"))
        assertTrue(cmd.argv.contains(rootfs.absolutePath))
        assertTrue(cmd.argv.any { it.endsWith(":/tmp/.X11-unix") })
        assertTrue(cmd.argv.any { it.endsWith(":/tmp/omega-runtime") })
        assertTrue(cmd.argv.any { it.endsWith(":/proc/cpuinfo") })
        assertEquals("abcd1234", cmd.env[ProcessTree.SESSION_ENV_KEY])

        val guestScript = backend.buildGuestScript(spec)
        assertTrue(guestScript.contains("OMEGA_WIDTH=1600"))
        assertTrue(guestScript.contains("OMEGA_HEIGHT=900"))
        assertTrue(guestScript.contains("/usr/local/bin/omega-hyprland-session"))
    }
}

private object ProotBackendTestable {
    fun create(rootfs: File, proot: File, workDir: File, sessionsDir: File): ProotBackend {
        // Construct ProotBackend via real ContainerPaths is skipped in JVM unit tests without Context;
        // use sun.misc.Unsafe? Avoid Unsafe cleanly by making ProotBackend accept plain paths via secondary constructor.
        return ProotBackend(
            prootBinary = proot,
            loaderBinary = null,
            loader32Binary = null,
            rootfsDir = rootfs,
            prootWorkDir = workDir,
            kgslDevice = File("/nonexistent-kgsl"),
            x11SocketDirProvider = { id -> File(sessionsDir, "$id/.X11-unix").apply { mkdirs() } },
            runtimeDirProvider = { id -> File(sessionsDir, "$id/runtime").apply { mkdirs() } },
        )
    }
}
