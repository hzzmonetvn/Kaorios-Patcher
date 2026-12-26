package com.kaorios.patcher.util

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

object FileIo {

    fun copy(input: InputStream, output: OutputStream): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            total += n
        }
        output.flush()
        return total
    }

    fun copyUriToFile(resolver: ContentResolver, uri: Uri, dest: File): Long {
        dest.parentFile?.let(::ensureDir)
        resolver.openInputStream(uri)?.use { ins ->
            dest.outputStream().use { out -> return copy(ins, out) }
        }
        error("Cannot open input stream for uri=$uri")
    }

    fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        }
        return null
    }

    fun deleteRecursively(f: File) {
        val path = f.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path)) return
        if (!Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            val children = f.listFiles()
                ?: throw IOException("Failed to list directory for deletion: ${f.absolutePath}")
            children.forEach(::deleteRecursively)
        }
        if (!Files.deleteIfExists(path) && Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Failed to delete path: ${f.absolutePath}")
        }
    }

    fun ensureDir(f: File): File {
        val path = f.toPath()
        if (Files.isSymbolicLink(path)) {
            throw IOException("Refusing to use symlink as directory: ${f.absolutePath}")
        }
        if (f.exists()) {
            if (!f.isDirectory) {
                throw IOException("Path exists and is not a directory: ${f.absolutePath}")
            }
            return f
        }
        try {
            Files.createDirectories(path)
        } catch (e: IOException) {
            if (!f.isDirectory) {
                throw IOException("Failed to create directory: ${f.absolutePath}", e)
            }
        }
        if (!f.isDirectory) {
            throw IOException("Failed to create directory: ${f.absolutePath}")
        }
        return f
    }

    fun moveAtomically(tmp: File, dest: File) {
        dest.parentFile?.let(::ensureDir)
        val srcPath = tmp.toPath()
        val dstPath = dest.toPath()
        try {
            Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun writeBytesAtomically(dest: File, bytes: ByteArray) {
        val parent = dest.parentFile?.let(::ensureDir) ?: File(".").canonicalFile
        val tmp = File.createTempFile("${dest.name}.", ".tmp", parent)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            moveAtomically(tmp, dest)
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(tmp.toPath()) }
            throw t
        }
    }

    /** Streams [src] to a temporary sibling of [dest], fsyncs, and atomically replaces [dest]. */
    fun copyAtomically(src: File, dest: File) {
        val parent = dest.parentFile?.let(::ensureDir) ?: File(".").canonicalFile
        val tmp = File.createTempFile("${dest.name}.", ".tmp", parent)
        try {
            src.inputStream().use { ins ->
                FileOutputStream(tmp).use { fos ->
                    copy(ins, fos)
                    runCatching { fos.fd.sync() }
                }
            }
            moveAtomically(tmp, dest)
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(tmp.toPath()) }
            throw t
        }
    }

    /** Compares two files byte-for-byte with constant 64 KB buffer memory. */
    fun filesEqual(a: File, b: File): Boolean {
        if (!a.isFile || !b.isFile) return false
        if (a.length() != b.length()) return false
        val bufA = ByteArray(64 * 1024)
        val bufB = ByteArray(64 * 1024)
        a.inputStream().use { inA ->
            b.inputStream().use { inB ->
                while (true) {
                    val nA = inA.read(bufA)
                    if (nA < 0) return inB.read() < 0
                    var filled = 0
                    while (filled < nA) {
                        val nB = inB.read(bufB, filled, nA - filled)
                        if (nB < 0) return false
                        filled += nB
                    }
                    for (i in 0 until nA) {
                        if (bufA[i] != bufB[i]) return false
                    }
                }
            }
        }
    }

    fun writeTextAtomically(dest: File, text: String, charset: Charset = Charsets.UTF_8) {
        writeBytesAtomically(dest, text.toByteArray(charset))
    }
}
