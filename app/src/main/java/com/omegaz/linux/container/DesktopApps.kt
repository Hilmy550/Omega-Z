// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import java.io.File

/**
 * Discovers installed graphical/CLI desktop entries inside Arch Linux ARM by parsing XDG `.desktop` files.
 */
object DesktopApps {
    private val FIELD_CODES = Regex("%[fFuUdDnNickvm]")

    fun scan(rootfsDir: File): List<DesktopAppEntry> {
        if (!rootfsDir.exists()) return emptyList()
        val dirs = listOf(
            File(rootfsDir, "usr/share/applications"),
            File(rootfsDir, "usr/local/share/applications"),
            File(rootfsDir, "root/.local/share/applications"),
        )
        val seen = linkedMapOf<String, DesktopAppEntry>()
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            val files = dir.listFiles { f -> f.isFile && f.extension == "desktop" } ?: continue
            for (file in files) {
                val entry = parseDesktopFile(file.nameWithoutExtension, file.readText()) ?: continue
                seen[entry.id] = entry
            }
        }
        return seen.values.sortedBy { it.name.lowercase() }
    }

    internal fun parseDesktopFile(id: String, raw: String): DesktopAppEntry? {
        var inDesktopEntry = false
        val fields = linkedMapOf<String, String>()
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('#')) continue
            if (trimmed.startsWith('[')) {
                inDesktopEntry = trimmed == "[Desktop Entry]"
                continue
            }
            if (!inDesktopEntry) continue
            val eq = trimmed.indexOf('=')
            if (eq <= 0) continue
            val key = trimmed.substring(0, eq).trim()
            val value = trimmed.substring(eq + 1).trim()
            if (!fields.containsKey(key)) fields[key] = value
        }

        if (fields["Type"] != null && fields["Type"] != "Application") return null
        if (fields["NoDisplay"].equals("true", ignoreCase = true)) return null
        if (fields["Hidden"].equals("true", ignoreCase = true)) return null

        val name = fields["Name"]?.takeIf { it.isNotBlank() } ?: return null
        val execRaw = fields["Exec"]?.takeIf { it.isNotBlank() } ?: return null
        val cleanedExec = cleanExecCommand(execRaw)
        if (cleanedExec.isBlank()) return null

        val categories = fields["Categories"]
            ?.split(';')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        return DesktopAppEntry(
            id = id,
            name = name,
            exec = cleanedExec,
            comment = fields["Comment"].orEmpty(),
            categories = categories,
            terminal = fields["Terminal"].equals("true", ignoreCase = true),
            iconName = fields["Icon"],
        )
    }

    internal fun cleanExecCommand(exec: String): String =
        exec.replace(FIELD_CODES, "")
            .replace(Regex("\\s+"), " ")
            .trim()
}
