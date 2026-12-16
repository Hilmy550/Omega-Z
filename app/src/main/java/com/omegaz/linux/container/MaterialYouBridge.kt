// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import java.io.File
import java.io.FileOutputStream

/**
 * Plain ARGB color bundle extracted from Android's Material You dynamic color scheme
 * so Hyprland, Waybar, Kitty, Wofi, Mako, and GTK apps can mirror the phone's wallpaper theme.
 */
data class MaterialYouPalette(
    val isDark: Boolean,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val background: Int,
    val surface: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
    val error: Int,
) {
    companion object {
        /** Material 3 default tonal fallback when pre-Android 12 or dynamic color is disabled. */
        fun fallback(isDark: Boolean): MaterialYouPalette = if (isDark) {
            MaterialYouPalette(
                isDark = true,
                primary = 0xFFD0BCFF.toInt(),
                onPrimary = 0xFF381E72.toInt(),
                primaryContainer = 0xFF4F378B.toInt(),
                onPrimaryContainer = 0xFFEADDFF.toInt(),
                secondary = 0xFFCCC2DC.toInt(),
                secondaryContainer = 0xFF4A4458.toInt(),
                onSecondaryContainer = 0xFFE8DEF8.toInt(),
                background = 0xFF141218.toInt(),
                surface = 0xFF141218.toInt(),
                surfaceContainer = 0xFF211F26.toInt(),
                surfaceContainerHigh = 0xFF2B2930.toInt(),
                onSurface = 0xFFE6E0E9.toInt(),
                onSurfaceVariant = 0xFFCAC4D0.toInt(),
                outline = 0xFF938F99.toInt(),
                error = 0xFFF2B8B5.toInt(),
            )
        } else {
            MaterialYouPalette(
                isDark = false,
                primary = 0xFF6750A4.toInt(),
                onPrimary = 0xFFFFFFFF.toInt(),
                primaryContainer = 0xFFEADDFF.toInt(),
                onPrimaryContainer = 0xFF21005D.toInt(),
                secondary = 0xFF625B71.toInt(),
                secondaryContainer = 0xFFE8DEF8.toInt(),
                onSecondaryContainer = 0xFF1D192B.toInt(),
                background = 0xFFFEF7FF.toInt(),
                surface = 0xFFFEF7FF.toInt(),
                surfaceContainer = 0xFFF3EDF7.toInt(),
                surfaceContainerHigh = 0xFFECE6F0.toInt(),
                onSurface = 0xFF1D1B20.toInt(),
                onSurfaceVariant = 0xFF49454F.toInt(),
                outline = 0xFF79747E.toInt(),
                error = 0xFFB3261E.toInt(),
            )
        }
    }
}

/**
 * Generates and deploys Material You themed configuration files for Hyprland, Waybar,
 * Kitty, Wofi, Mako, GTK3, and GTK4 into Arch Linux ARM `/root/.config`.
 */
object MaterialYouBridge {
    private const val MANAGED_HEADER = "# OMEGA-Z-MANAGED"

    fun syncToRootfs(
        rootfsDir: File,
        palette: MaterialYouPalette,
        settings: OmegaSettings,
    ) {
        if (!rootfsDir.exists()) return
        val configHome = File(rootfsDir, "root/.config").apply { mkdirs() }

        val hyprDir = File(configHome, "hypr").apply { mkdirs() }
        File(hyprDir, "omega-colors.conf").writeText(renderHyprColors(palette))
        File(hyprDir, "omega-settings.conf").writeText(renderHyprSettings(palette, settings))
        writeMaterialYouWallpaper(
            File(hyprDir, "omega-wallpaper.png"),
            palette,
            settings.desktopWidth.coerceIn(640, 2400),
            settings.desktopHeight.coerceIn(480, 1600),
        )
        val mainHypr = File(hyprDir, "hyprland.conf")
        if (!mainHypr.exists() || mainHypr.readText().startsWith(MANAGED_HEADER)) {
            mainHypr.writeText(renderHyprMain(palette))
        }

        val waybarDir = File(configHome, "waybar").apply { mkdirs() }
        val waybarConfig = File(waybarDir, "config.jsonc")
        if (!waybarConfig.exists() || waybarConfig.readText().contains("OMEGA-Z-WAYBAR")) {
            waybarConfig.writeText(renderWaybarConfig())
        }
        File(waybarDir, "style.css").writeText(renderWaybarCss(palette))

        val kittyDir = File(configHome, "kitty").apply { mkdirs() }
        File(kittyDir, "omega-colors.conf").writeText(renderKittyColors(palette))
        val kittyMain = File(kittyDir, "kitty.conf")
        if (!kittyMain.exists() || kittyMain.readText().startsWith(MANAGED_HEADER)) {
            kittyMain.writeText(renderKittyMain())
        }

        val wofiDir = File(configHome, "wofi").apply { mkdirs() }
        File(wofiDir, "style.css").writeText(renderWofiCss(palette))

        val makoDir = File(configHome, "mako").apply { mkdirs() }
        File(makoDir, "config").writeText(renderMakoConfig(palette))

        val gtkCss = renderGtkCss(palette)
        val hasAdwGtk3 = File(rootfsDir, "usr/share/themes/adw-gtk3").exists()
        val gtkIni = renderGtkSettingsIni(palette, hasAdwGtk3)
        listOf("gtk-3.0", "gtk-4.0").forEach { ver ->
            val dir = File(configHome, ver).apply { mkdirs() }
            File(dir, "gtk.css").writeText(gtkCss)
            File(dir, "settings.ini").writeText(gtkIni)
        }
    }

    private fun writeMaterialYouWallpaper(
        dest: File,
        p: MaterialYouPalette,
        width: Int,
        height: Int,
    ) {
        runCatching {
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val w = width.toFloat()
            val h = height.toFloat()

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(p.background, p.surfaceContainer, p.surfaceContainerHigh),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, bgPaint)

            fun drawBlob(cx: Float, cy: Float, radius: Float, colorArgb: Int, alpha: Int) {
                val rgb = colorArgb and 0x00FFFFFF
                val center = (alpha shl 24) or rgb
                val edge = rgb
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(cx, cy, radius, center, edge, Shader.TileMode.CLAMP)
                }
                canvas.drawCircle(cx, cy, radius, paint)
            }

            drawBlob(w * 0.18f, h * 0.25f, maxOf(w, h) * 0.48f, p.primaryContainer, 0xB8)
            drawBlob(w * 0.82f, h * 0.72f, maxOf(w, h) * 0.52f, p.secondaryContainer, 0xA8)
            drawBlob(w * 0.58f, h * 0.22f, maxOf(w, h) * 0.36f, p.primary, 0x45)

            FileOutputStream(dest).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            bmp.recycle()
        }
    }

    fun renderHyprColors(p: MaterialYouPalette): String =
        """
        |$MANAGED_HEADER
        |${'$'}omega_bg = ${toCssHex(p.background)}
        |${'$'}omega_surface = ${toCssHex(p.surfaceContainer)}
        |${'$'}omega_primary = ${toHyprRgba(p.primary, "ff")}
        |${'$'}omega_secondary = ${toHyprRgba(p.secondary, "ff")}
        |${'$'}omega_outline = ${toHyprRgba(p.outline, "88")}
        |${'$'}omega_on_surface = ${toHyprRgba(p.onSurface, "ff")}
        |${'$'}omega_shadow = ${toHyprRgba(p.background, "66")}
        |""".trimMargin()

    fun renderHyprSettings(p: MaterialYouPalette, settings: OmegaSettings): String {
        val effects = settings.desktopBlurAndShadows
        return """
            |$MANAGED_HEADER
            |general {
            |    gaps_in = 6
            |    gaps_out = 10
            |    border_size = 2
            |    col.active_border = ${toHyprRgba(p.primary, "ee")} ${toHyprRgba(p.secondary, "ee")} 45deg
            |    col.inactive_border = ${toHyprRgba(p.outline, "55")}
            |    layout = dwindle
            |}
            |
            |decoration {
            |    rounding = 16
            |    active_opacity = 1.0
            |    inactive_opacity = ${if (effects) "0.94" else "1.0"}
            |
            |    blur {
            |        enabled = $effects
            |        size = 5
            |        passes = 2
            |    }
            |
            |    shadow {
            |        enabled = $effects
            |        range = 12
            |        render_power = 3
            |        color = ${toHyprRgba(p.background, "88")}
            |    }
            |}
            |
            |animations {
            |    enabled = $effects
            |    bezier = expressive, 0.05, 0.9, 0.1, 1.0
            |    animation = windows, 1, 4, expressive
            |    animation = workspaces, 1, 4, expressive, slide
            |    animation = fade, 1, 3, default
            |}
            |""".trimMargin()
    }

    fun renderHyprMain(p: MaterialYouPalette): String =
        """
        |$MANAGED_HEADER
        |monitor = , preferred, auto, 1
        |
        |source = ~/.config/hypr/omega-colors.conf
        |source = ~/.config/hypr/omega-settings.conf
        |
        |env = XCURSOR_SIZE,24
        |env = QT_QPA_PLATFORMTHEME,gtk3
        |
        |input {
        |    kb_layout = us
        |    follow_mouse = 1
        |}
        |
        |dwindle {
        |    pseudotile = true
        |    preserve_split = true
        |}
        |
        |misc {
        |    disable_hyprland_logo = true
        |    disable_splash_rendering = true
        |}
        |
        |${'$'}mainMod = SUPER
        |bind = ${'$'}mainMod, Return, exec, kitty
        |bind = ${'$'}mainMod, Q, killactive,
        |bind = ${'$'}mainMod, D, exec, wofi --show drun
        |bind = ${'$'}mainMod, F, togglefloating,
        |bind = ${'$'}mainMod, V, fullscreen,
        |bind = ${'$'}mainMod, M, exit,
        |bind = ${'$'}mainMod, 1, workspace, 1
        |bind = ${'$'}mainMod, 2, workspace, 2
        |bind = ${'$'}mainMod, 3, workspace, 3
        |bind = ${'$'}mainMod, 4, workspace, 4
        |bind = ${'$'}mainMod, 5, workspace, 5
        |
        |exec-once = swaybg -i ~/.config/hypr/omega-wallpaper.png -m fill || swaybg -c '${toCssHex(p.background)}'
        |exec-once = waybar
        |exec-once = mako
        |""".trimMargin()

    fun renderWaybarConfig(): String =
        """
        |// OMEGA-Z-WAYBAR
        |{
        |  "layer": "top",
        |  "position": "top",
        |  "height": 40,
        |  "margin-top": 8,
        |  "margin-left": 10,
        |  "margin-right": 10,
        |  "spacing": 8,
        |  "modules-left": ["custom/launcher", "custom/terminal", "custom/files", "hyprland/workspaces"],
        |  "modules-center": ["hyprland/window"],
        |  "modules-right": ["memory", "cpu", "clock"],
        |  "custom/launcher": {
        |    "format": "Apps",
        |    "on-click": "wofi --show drun",
        |    "tooltip": false
        |  },
        |  "custom/terminal": {
        |    "format": ">_ Kitty",
        |    "on-click": "kitty",
        |    "tooltip": false
        |  },
        |  "custom/files": {
        |    "format": "Files",
        |    "on-click": "thunar",
        |    "tooltip": false
        |  },
        |  "hyprland/workspaces": {
        |    "format": "{name}",
        |    "on-click": "activate"
        |  },
        |  "hyprland/window": {
        |    "max-length": 36
        |  },
        |  "memory": {
        |    "interval": 5,
        |    "format": "RAM {percentage}%"
        |  },
        |  "cpu": {
        |    "interval": 5,
        |    "format": "CPU {usage}%"
        |  },
        |  "clock": {
        |    "format": "{:%H:%M}",
        |    "format-alt": "{:%a %d %b}"
        |  }
        |}
        |""".trimMargin()

    fun renderWaybarCss(p: MaterialYouPalette): String =
        """
        |@define-color primary ${toCssHex(p.primary)};
        |@define-color on_primary ${toCssHex(p.onPrimary)};
        |@define-color primary_container ${toCssHex(p.primaryContainer)};
        |@define-color on_primary_container ${toCssHex(p.onPrimaryContainer)};
        |@define-color secondary_container ${toCssHex(p.secondaryContainer)};
        |@define-color on_secondary_container ${toCssHex(p.onSecondaryContainer)};
        |@define-color surface ${toCssHex(p.surfaceContainer)};
        |@define-color surface_high ${toCssHex(p.surfaceContainerHigh)};
        |@define-color on_surface ${toCssHex(p.onSurface)};
        |@define-color outline ${toCssHex(p.outline)};
        |
        |* {
        |  font-family: "Noto Sans", "DejaVu Sans", sans-serif;
        |  font-size: 13px;
        |  font-weight: 600;
        |  border: none;
        |}
        |
        |window#waybar {
        |  background-color: transparent;
        |  color: @on_surface;
        |}
        |
        |#custom-launcher {
        |  background-color: @primary;
        |  color: @on_primary;
        |  border-radius: 999px;
        |  padding: 4px 16px;
        |}
        |
        |#custom-terminal, #custom-files {
        |  background-color: @secondary_container;
        |  color: @on_secondary_container;
        |  border-radius: 999px;
        |  padding: 4px 14px;
        |}
        |
        |#workspaces, #window, #memory, #cpu, #clock {
        |  background-color: @surface;
        |  color: @on_surface;
        |  border: 1px solid alpha(@outline, 0.35);
        |  border-radius: 999px;
        |  padding: 4px 12px;
        |}
        |
        |#workspaces button {
        |  color: @on_surface;
        |  padding: 0 8px;
        |  border-radius: 999px;
        |}
        |
        |#workspaces button.active {
        |  background-color: @primary_container;
        |  color: @on_primary_container;
        |}
        |""".trimMargin()

    fun renderKittyColors(p: MaterialYouPalette): String =
        """
        |$MANAGED_HEADER
        |foreground ${toCssHex(p.onSurface)}
        |background ${toCssHex(p.background)}
        |selection_foreground ${toCssHex(p.onPrimary)}
        |selection_background ${toCssHex(p.primary)}
        |cursor ${toCssHex(p.primary)}
        |active_tab_foreground ${toCssHex(p.onPrimary)}
        |active_tab_background ${toCssHex(p.primary)}
        |inactive_tab_foreground ${toCssHex(p.onSurfaceVariant)}
        |inactive_tab_background ${toCssHex(p.surfaceContainer)}
        |""".trimMargin()

    fun renderKittyMain(): String =
        """
        |$MANAGED_HEADER
        |include omega-colors.conf
        |font_family monospace
        |font_size 11.5
        |window_padding_width 10
        |confirm_os_window_close 0
        |""".trimMargin()

    fun renderWofiCss(p: MaterialYouPalette): String =
        """
        |window {
        |  background-color: ${toCssHex(p.surfaceContainer)};
        |  border: 2px solid ${toCssHex(p.primary)};
        |  border-radius: 20px;
        |  color: ${toCssHex(p.onSurface)};
        |}
        |#input {
        |  margin: 10px;
        |  padding: 8px 14px;
        |  border-radius: 999px;
        |  background-color: ${toCssHex(p.surfaceContainerHigh)};
        |  color: ${toCssHex(p.onSurface)};
        |}
        |#entry {
        |  padding: 8px 12px;
        |  margin: 2px 10px;
        |  border-radius: 12px;
        |}
        |#entry:selected {
        |  background-color: ${toCssHex(p.primaryContainer)};
        |  color: ${toCssHex(p.onPrimaryContainer)};
        |}
        |""".trimMargin()

    fun renderMakoConfig(p: MaterialYouPalette): String =
        """
        |$MANAGED_HEADER
        |background-color=${toCssHex(p.surfaceContainerHigh)}
        |text-color=${toCssHex(p.onSurface)}
        |border-color=${toCssHex(p.primary)}
        |border-size=2
        |border-radius=16
        |default-timeout=5000
        |""".trimMargin()

    fun renderGtkSettingsIni(p: MaterialYouPalette, hasAdwGtk3: Boolean): String {
        val theme = when {
            hasAdwGtk3 && p.isDark -> "adw-gtk3-dark"
            hasAdwGtk3 -> "adw-gtk3"
            else -> "Adwaita"
        }
        return """
            |[Settings]
            |gtk-theme-name=$theme
            |gtk-icon-theme-name=Adwaita
            |gtk-application-prefer-dark-theme=${if (p.isDark) 1 else 0}
            |gtk-font-name=Noto Sans 10
            |""".trimMargin()
    }

    fun renderGtkCss(p: MaterialYouPalette): String =
        """
        |/* OMEGA-Z Material You Sync */
        |@define-color accent_color ${toCssHex(p.primary)};
        |@define-color accent_bg_color ${toCssHex(p.primary)};
        |@define-color accent_fg_color ${toCssHex(p.onPrimary)};
        |@define-color window_bg_color ${toCssHex(p.background)};
        |@define-color window_fg_color ${toCssHex(p.onSurface)};
        |@define-color headerbar_bg_color ${toCssHex(p.surfaceContainer)};
        |@define-color headerbar_fg_color ${toCssHex(p.onSurface)};
        |@define-color view_bg_color ${toCssHex(p.surface)};
        |@define-color view_fg_color ${toCssHex(p.onSurface)};
        |@define-color card_bg_color ${toCssHex(p.surfaceContainerHigh)};
        |""".trimMargin()

    fun toCssHex(argb: Int): String = String.format("#%06X", argb and 0xFFFFFF)

    fun toHyprRgba(argb: Int, alphaHex: String = "ff"): String =
        String.format("rgba(%06X%s)", argb and 0xFFFFFF, alphaHex.lowercase())
}
