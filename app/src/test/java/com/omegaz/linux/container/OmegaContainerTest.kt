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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.util.zip.GZIPOutputStream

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
        assertTrue(patched.contains("\nNoExtract = usr/lib/firmware/*"))
        assertTrue(patched.contains("\nColor\n"))
        assertTrue(patched.contains("\nParallelDownloads = 5\n"))

        val commented = """
            [options]
            #DisableSandbox
        """.trimIndent()
        val patched2 = ArchInstaller.patchPacmanConf(commented)
        assertEquals(1, Regex("(?m)^DisableSandbox$").findAll(patched2).count())

        val etcDir = tempFolder.newFolder("etc")
        val resolvLink = File(etcDir, "resolv.conf")
        java.nio.file.Files.createSymbolicLink(
            resolvLink.toPath(),
            java.nio.file.Paths.get("/nonexistent/systemd/stub-resolv.conf"),
        )
        ArchInstaller.writeRegularFile(resolvLink, "nameserver 8.8.8.8\n")
        assertFalse(java.nio.file.Files.isSymbolicLink(resolvLink.toPath()))
        assertEquals("nameserver 8.8.8.8\n", resolvLink.readText())

        val wrapped = ArchInstaller.wrapWithGpgCleanup("pacman-key --init")
        assertTrue(wrapped.contains("trap cleanup_gpg EXIT"))
        assertTrue(wrapped.contains("gpgconf --homedir /etc/pacman.d/gnupg --kill all"))
        assertTrue(wrapped.contains("pacman-key --init"))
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
        File(rootfs, "usr/share/themes/adw-gtk3").mkdirs()
        val palette = MaterialYouPalette.fallback(isDark = true)
        val settings = OmegaSettings(desktopBlurAndShadows = true)

        MaterialYouBridge.syncToRootfs(rootfs, palette, settings)

        val colors = File(rootfs, "root/.config/hypr/omega-colors.conf").readText()
        val hyprSettings = File(rootfs, "root/.config/hypr/omega-settings.conf").readText()
        val mainConf = File(rootfs, "root/.config/hypr/hyprland.conf")
        val waybarConfig = File(rootfs, "root/.config/waybar/config.jsonc").readText()
        val waybarCss = File(rootfs, "root/.config/waybar/style.css").readText()
        val gtk3Ini = File(rootfs, "root/.config/gtk-3.0/settings.ini").readText()
        val gtk4Css = File(rootfs, "root/.config/gtk-4.0/gtk.css").readText()

        assertTrue(colors.contains("#141218"))
        assertTrue(hyprSettings.contains("shadow {"))
        assertFalse(hyprSettings.contains("drop_shadow"))
        assertTrue(mainConf.readText().contains("omega-wallpaper.png"))
        assertTrue(waybarConfig.contains("custom/files"))
        assertTrue(waybarCss.contains("@define-color primary #D0BCFF;"))
        assertTrue(gtk3Ini.contains("gtk-theme-name=adw-gtk3-dark"))
        assertTrue(gtk4Css.contains("accent_bg_color #D0BCFF"))

        val customHeader = "# Custom user hyprland config\n"
        mainConf.writeText(customHeader)
        MaterialYouBridge.syncToRootfs(rootfs, MaterialYouPalette.fallback(isDark = false), settings)
        assertEquals(customHeader, mainConf.readText())
        assertTrue(File(rootfs, "root/.config/hypr/omega-colors.conf").readText().contains("rgba(6750A4ff)"))
        assertTrue(File(rootfs, "root/.config/waybar/style.css").readText().contains("#6750A4"))
        assertTrue(File(rootfs, "root/.config/gtk-3.0/settings.ini").readText().contains("gtk-theme-name=adw-gtk3"))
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
        assertTrue(guestScript.contains("dbus-daemon"))

        val setupSpec = spec.copy(mode = DisplayMode.TERMINAL, audioEnabled = false, startDbus = false, command = "echo ok")
        assertFalse(backend.buildGuestScript(setupSpec).contains("dbus-daemon"))
    }

    @Test
    fun `FastTarExtractor extracts files links PAX headers and skips firmware or unsafe paths`() {
        val tarBytes = ByteArrayOutputStream().apply {
            write(tarEntry("./usr/bin/hello", type = '0', mode = 0b111_101_101, data = "#!/bin/sh\necho hi\n".toByteArray()))
            write(tarEntry("./etc/ca-certificates/extracted/cadir", type = '5', mode = 0b101_101_101))
            write(tarEntry("./etc/ca-certificates/extracted/cadir/Amazon_Root_CA_3.pem", type = '0', mode = 0b100_100_100, data = "cert".toByteArray()))
            write(tarEntry("./usr/bin/hi", type = '1', linkName = "./usr/bin/hello"))
            write(tarEntry("./usr/lib/foo/sub", type = '1', linkName = "usr/bin/hello"))
            write(tarEntry("./usr/bin/sh", type = '2', linkName = "bash"))
            write(tarEntry("./usr/lib/firmware/big.bin", type = '0', data = ByteArray(32)))
            write(tarEntry("../evil", type = '0', data = "bad".toByteArray()))
            val longPath = "usr/share/" + "a".repeat(120) + ".txt"
            val realPaxLen = run {
                val content = "path=$longPath\n".toByteArray()
                var guess = content.size + 4
                repeat(3) {
                    val rec = "$guess ".toByteArray() + content
                    guess = rec.size
                }
                "$guess ".toByteArray() + content
            }
            write(tarEntry("PaxHeader", type = 'x', data = realPaxLen))
            write(tarEntry("fallback", type = '0', data = "pax-ok".toByteArray()))
            write(ByteArray(1024)) // EOF blocks
        }.toByteArray()

        val gzFile = File(tempFolder.root, "sample.tar.gz")
        GZIPOutputStream(gzFile.outputStream()).use { it.write(tarBytes) }

        val dest = tempFolder.newFolder("rootfs-fast")
        val recordedLinks = linkedMapOf<String, String>()
        val stats = java.util.zip.GZIPInputStream(ByteArrayInputStream(gzFile.readBytes())).use { gz ->
            FastTarExtractor.extract(
                input = gz,
                destDir = dest,
                symlink = { target, link ->
                    val rel = dest.toPath().relativize(link.toPath()).toString().replace('\\', '/')
                    recordedLinks[rel] = target
                },
                chmod = { file, mode ->
                    file.setWritable((mode and 0b010_000_000) != 0, true)
                    if (mode and 0b001_001_001 != 0) file.setExecutable(true, false)
                },
            )
        }

        assertTrue(File(dest, "usr/bin/hello").readText().contains("echo hi"))
        assertEquals(1_700_000_000_000L, File(dest, "usr/bin/hello").lastModified())
        assertEquals("cert", File(dest, "etc/ca-certificates/extracted/cadir/Amazon_Root_CA_3.pem").readText())
        assertTrue(File(dest, "usr/share/" + "a".repeat(120) + ".txt").readText() == "pax-ok")
        assertFalse(File(dest, "usr/lib/firmware/big.bin").exists())
        assertFalse(File(tempFolder.root, "evil").exists())
        assertEquals("bash", recordedLinks["usr/bin/sh"])
        assertEquals("hello", recordedLinks["usr/bin/hi"])
        assertEquals("../../bin/hello", recordedLinks["usr/lib/foo/sub"])
        assertTrue(stats.entriesSkipped >= 2)

        FastTarExtractor.forceDeleteTree(dest)
        assertFalse(dest.exists())
    }

    private fun tarEntry(
        name: String,
        type: Char,
        mode: Int = 0b110_100_100,
        linkName: String = "",
        data: ByteArray = ByteArray(0),
        mtimeSec: Long = 1_700_000_000L,
    ): ByteArray {
        val header = ByteArray(512)
        name.toByteArray().copyInto(header, 0, 0, minOf(name.length, 100))
        String.format("%07o\u0000", mode).toByteArray().copyInto(header, 100)
        "0000000\u0000".toByteArray().copyInto(header, 108)
        "0000000\u0000".toByteArray().copyInto(header, 116)
        String.format("%011o\u0000", data.size).toByteArray().copyInto(header, 124)
        String.format("%011o\u0000", mtimeSec).toByteArray().copyInto(header, 136)
        "        ".toByteArray().copyInto(header, 148)
        header[156] = type.code.toByte()
        linkName.toByteArray().copyInto(header, 157, 0, minOf(linkName.length, 100))
        "ustar\u000000".toByteArray().copyInto(header, 257)
        val sum = header.sumOf { it.toInt() and 0xFF }
        String.format("%06o\u0000 ", sum).toByteArray().copyInto(header, 148)

        val padded = ((data.size + 511) / 512) * 512
        val out = ByteArray(512 + padded)
        header.copyInto(out, 0)
        data.copyInto(out, 512)
        return out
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
