// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.system.Os
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.GZIPInputStream

/** Summary returned after extracting a rootfs tar archive. */
data class TarExtractStats(
    val entriesWritten: Int,
    val entriesSkipped: Int,
    val bytesWritten: Long,
)

/**
 * High-speed pure-Kotlin USTAR/PAX/GNU tar extractor for Arch Linux ARM rootfs archives.
 *
 * Extracts directly in-process (bypassing `proot` ptrace overhead, which is 10-20x slower for
 * tens of thousands of small files), handles GNU/PAX long paths, converts hardlinks into safe
 * relative symlinks (matching `--link2symlink`), and filters out kernel/firmware/doc trees
 * unusable inside unrooted PRoot.
 */
object FastTarExtractor {
    private const val BLOCK = 512
    private const val IO_BUFFER_BYTES = 256 * 1024

    val DEFAULT_EXCLUDED_PREFIXES = listOf(
        "boot",
        "dev",
        "proc",
        "sys",
        "usr/lib/firmware",
        "usr/lib/modules",
        "usr/share/doc",
        "usr/share/gtk-doc",
        "usr/share/man",
    )

    fun extractGzip(
        archiveFile: File,
        destDir: File,
        excludedPrefixes: List<String> = DEFAULT_EXCLUDED_PREFIXES,
        symlink: (target: String, link: File) -> Unit = { target, link ->
            Os.symlink(target, link.absolutePath)
        },
        chmod: (file: File, mode: Int) -> Unit = { file, mode ->
            runCatching { Os.chmod(file.absolutePath, mode and 0b111_111_111) }
        },
        onProgress: (entriesWritten: Int, bytesWritten: Long) -> Unit = { _, _ -> },
    ): TarExtractStats {
        BufferedInputStream(FileInputStream(archiveFile), IO_BUFFER_BYTES).use { fileIn ->
            GZIPInputStream(fileIn, IO_BUFFER_BYTES / 2).use { gzipIn ->
                return extract(
                    input = gzipIn,
                    destDir = destDir,
                    excludedPrefixes = excludedPrefixes,
                    symlink = symlink,
                    chmod = chmod,
                    onProgress = onProgress,
                )
            }
        }
    }

    fun extract(
        input: InputStream,
        destDir: File,
        excludedPrefixes: List<String> = DEFAULT_EXCLUDED_PREFIXES,
        symlink: (target: String, link: File) -> Unit = { target, link ->
            Os.symlink(target, link.absolutePath)
        },
        chmod: (file: File, mode: Int) -> Unit = { file, mode ->
            runCatching { Os.chmod(file.absolutePath, mode and 0b111_111_111) }
        },
        onProgress: (entriesWritten: Int, bytesWritten: Long) -> Unit = { _, _ -> },
    ): TarExtractStats {
        destDir.mkdirs()
        val rootPath = destDir.toPath().toAbsolutePath().normalize()
        val header = ByteArray(BLOCK)
        val copyBuf = ByteArray(64 * 1024)

        var longName: String? = null
        var longLink: String? = null
        var entriesWritten = 0
        var entriesSkipped = 0
        var bytesWritten = 0L
        var lastNotifyMs = 0L

        while (true) {
            if (!readFully(input, header)) break
            if (header.all { it == 0.toByte() }) break

            val mode = parseOctal(header, 100, 8).toInt()
            val size = parseOctal(header, 124, 12)
            val mtimeSec = parseOctal(header, 136, 12)
            val type = header[156].toInt().toChar()
            val padded = ((size + BLOCK - 1) / BLOCK) * BLOCK

            if (type == 'L' || type == 'K' || type == 'x' || type == 'g') {
                val meta = ByteArrayOutputStream(size.toInt().coerceIn(0, 65536)).also {
                    copyExactly(input, it, size, copyBuf)
                }.toByteArray()
                skipExactly(input, padded - size)
                when (type) {
                    'L' -> longName = String(meta, Charsets.UTF_8).trimEnd('\u0000')
                    'K' -> longLink = String(meta, Charsets.UTF_8).trimEnd('\u0000')
                    'x' -> {
                        val fields = parsePaxRecords(meta)
                        fields["path"]?.let { longName = it }
                        fields["linkpath"]?.let { longLink = it }
                    }
                    // 'g' global PAX header does not describe a single entry path
                }
                continue
            }

            val rawName = longName ?: combinePrefixAndName(header)
            val rawLink = longLink ?: readCString(header, 157, 100)
            longName = null
            longLink = null

            val cleanName = cleanArchivePath(rawName)
            if (cleanName.isEmpty() || isExcluded(cleanName, excludedPrefixes) || !isSafeRelative(cleanName)) {
                skipExactly(input, padded)
                entriesSkipped++
                continue
            }

            val targetFile = resolveInsideRoot(rootPath, cleanName)
            when (type) {
                '5' -> {
                    if (Files.isSymbolicLink(targetFile.toPath())) {
                        // Already linked directory; keep existing symlink.
                    } else {
                        targetFile.mkdirs()
                        chmod(targetFile, safeDirMode(mode))
                    }
                    skipExactly(input, padded)
                    entriesWritten++
                }
                '0', '\u0000' -> {
                    ensureParentDir(targetFile)
                    deleteExisting(targetFile)
                    targetFile.outputStream().use { out ->
                        copyExactly(input, out, size, copyBuf)
                    }
                    chmod(targetFile, safeFileMode(mode))
                    if (mtimeSec > 0L) {
                        runCatching { targetFile.setLastModified(mtimeSec * 1000L) }
                    }
                    skipExactly(input, padded - size)
                    entriesWritten++
                    bytesWritten += size
                }
                '2' -> {
                    ensureParentDir(targetFile)
                    deleteExisting(targetFile)
                    symlink(rawLink, targetFile)
                    skipExactly(input, padded)
                    entriesWritten++
                }
                '1' -> {
                    val cleanTarget = cleanArchivePath(rawLink)
                    if (cleanTarget.isNotEmpty() && isSafeRelative(cleanTarget)) {
                        ensureParentDir(targetFile)
                        deleteExisting(targetFile)
                        val relTarget = computeRelativeSymlinkTarget(cleanName, cleanTarget)
                        symlink(relTarget, targetFile)
                        entriesWritten++
                    } else {
                        entriesSkipped++
                    }
                    skipExactly(input, padded)
                }
                else -> {
                    // Device nodes ('3','4'), FIFOs ('6'), etc. skipped in unrooted PRoot.
                    skipExactly(input, padded)
                    entriesSkipped++
                }
            }

            val now = System.currentTimeMillis()
            if (now - lastNotifyMs >= 250L) {
                onProgress(entriesWritten, bytesWritten)
                lastNotifyMs = now
            }
        }

        onProgress(entriesWritten, bytesWritten)
        return TarExtractStats(entriesWritten, entriesSkipped, bytesWritten)
    }

    internal fun cleanArchivePath(raw: String): String =
        raw.replace('\\', '/')
            .trim()
            .removePrefix("./")
            .trim('/')

    internal fun isExcluded(cleanPath: String, excludedPrefixes: List<String>): Boolean =
        excludedPrefixes.any { prefix ->
            cleanPath == prefix || cleanPath.startsWith("$prefix/")
        }

    internal fun isSafeRelative(cleanPath: String): Boolean =
        cleanPath.split('/').none { it == ".." || it.isEmpty() }

    internal fun computeRelativeSymlinkTarget(linkRelPath: String, targetRelPath: String): String {
        val linkParent = Paths.get(linkRelPath).parent ?: return targetRelPath
        return linkParent.relativize(Paths.get(targetRelPath)).toString().replace('\\', '/')
    }

    /**
     * Resolves [cleanRelPath] safely under [rootPath], redirecting intermediate absolute
     * symlinks (e.g. `var/run -> /run`) back inside [rootPath] instead of host `/`.
     */
    private fun resolveInsideRoot(rootPath: java.nio.file.Path, cleanRelPath: String): File {
        var current = rootPath
        for (segment in cleanRelPath.split('/')) {
            if (segment.isEmpty() || segment == ".") continue
            if (Files.isSymbolicLink(current)) {
                val target = runCatching { Files.readSymbolicLink(current) }.getOrNull()
                if (target != null) {
                    val nextBase = if (target.isAbsolute) {
                        val stripped = target.toString().trimStart('/')
                        rootPath.resolve(stripped).normalize()
                    } else {
                        (current.parent ?: rootPath).resolve(target).normalize()
                    }
                    if (nextBase.startsWith(rootPath)) {
                        current = nextBase
                    }
                }
            }
            current = current.resolve(segment).normalize()
            check(current.startsWith(rootPath)) { "Archive path escapes root: $cleanRelPath" }
        }
        return current.toFile()
    }

    /** Ensures owner read/write/exec on directories so unrooted Android can extract and run pacman. */
    internal fun safeDirMode(mode: Int): Int = (mode and 0b111_111_111) or 0b111_000_000

    /** Ensures owner read/write on files (so 0444/0400/0000 files like shadow/certs stay writable). */
    internal fun safeFileMode(mode: Int): Int = (mode and 0b111_111_111) or 0b110_000_000

    /** Recursively removes [root] without following symlinks, making read-only dirs writable first. */
    fun forceDeleteTree(root: File) {
        val rootPath = root.toPath()
        if (!Files.exists(rootPath) && !Files.isSymbolicLink(rootPath)) return
        if (Files.isSymbolicLink(rootPath) || Files.isRegularFile(rootPath)) {
            root.setWritable(true, true)
            Files.deleteIfExists(rootPath)
            return
        }
        Files.walkFileTree(
            rootPath,
            object : SimpleFileVisitor<java.nio.file.Path>() {
                override fun preVisitDirectory(
                    dir: java.nio.file.Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    runCatching { Os.chmod(dir.toString(), 0b111_101_101) }
                        .onFailure { dir.toFile().setWritable(true, true) }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(
                    file: java.nio.file.Path,
                    attrs: BasicFileAttributes,
                ): FileVisitResult {
                    if (!Files.isSymbolicLink(file)) {
                        runCatching { file.toFile().setWritable(true, true) }
                    }
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(
                    dir: java.nio.file.Path,
                    exc: IOException?,
                ): FileVisitResult {
                    Files.deleteIfExists(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    private fun ensureParentDir(file: File) {
        val parent = file.parentFile ?: return
        if (!parent.exists() && !Files.isSymbolicLink(parent.toPath())) {
            parent.mkdirs()
        } else if (parent.isDirectory && !Files.isSymbolicLink(parent.toPath())) {
            runCatching { parent.setWritable(true, true) }
        }
    }

    private fun deleteExisting(file: File) {
        val path = file.toPath()
        if (Files.isSymbolicLink(path) || file.isFile) {
            if (!Files.isSymbolicLink(path)) file.setWritable(true, true)
            file.delete()
        }
    }

    private fun combinePrefixAndName(header: ByteArray): String {
        val prefix = readCString(header, 345, 155)
        val base = readCString(header, 0, 100)
        return if (prefix.isEmpty()) base else "$prefix/$base"
    }

    private fun readCString(buf: ByteArray, offset: Int, len: Int): String {
        var end = offset
        val max = minOf(offset + len, buf.size)
        while (end < max && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun parseOctal(buf: ByteArray, offset: Int, len: Int): Long {
        // Support GNU/BSD base-256 binary sizes when high bit is set.
        if (len > 0 && (buf[offset].toInt() and 0x80) != 0) {
            var value = 0L
            for (i in 1 until len) {
                value = (value shl 8) or (buf[offset + i].toLong() and 0xFFL)
            }
            return value
        }
        val str = readCString(buf, offset, len).trim().trim('\u0000', ' ')
        return if (str.isEmpty()) 0L else str.toLong(8)
    }

    private fun parsePaxRecords(meta: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var idx = 0
        while (idx < meta.size) {
            var space = idx
            while (space < meta.size && meta[space] != ' '.code.toByte()) space++
            if (space <= idx || space >= meta.size) break
            val recLen = String(meta, idx, space - idx, Charsets.US_ASCII).toIntOrNull() ?: break
            if (recLen <= 0 || idx + recLen > meta.size) break
            val payloadLen = (idx + recLen) - (space + 1)
            val record = String(meta, space + 1, payloadLen, Charsets.UTF_8).trimEnd('\n')
            val eq = record.indexOf('=')
            if (eq > 0) {
                out[record.substring(0, eq)] = record.substring(eq + 1)
            }
            idx += recLen
        }
        return out
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var readTotal = 0
        while (readTotal < buf.size) {
            val n = input.read(buf, readTotal, buf.size - readTotal)
            if (n < 0) {
                if (readTotal == 0) return false
                throw EOFException("Truncated tar header ($readTotal/${buf.size} bytes)")
            }
            readTotal += n
        }
        return true
    }

    private fun copyExactly(input: InputStream, out: java.io.OutputStream, totalBytes: Long, buf: ByteArray) {
        var remaining = totalBytes
        while (remaining > 0) {
            val want = minOf(remaining, buf.size.toLong()).toInt()
            val n = input.read(buf, 0, want)
            if (n < 0) throw EOFException("Truncated tar entry ($remaining bytes remaining)")
            out.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun skipExactly(input: InputStream, totalBytes: Long) {
        var remaining = totalBytes
        val discard = ByteArray(8192)
        while (remaining > 0) {
            val want = minOf(remaining, discard.size.toLong()).toInt()
            val n = input.read(discard, 0, want)
            if (n < 0) throw EOFException("Truncated tar padding ($remaining bytes remaining)")
            remaining -= n
        }
    }
}
