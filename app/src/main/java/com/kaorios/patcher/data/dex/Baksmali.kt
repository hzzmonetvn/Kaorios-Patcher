package com.kaorios.patcher.data.dex

import com.android.tools.smali.baksmali.Adaptors.ClassDefinition
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.kaorios.patcher.data.log.LogSink
import com.kaorios.patcher.util.FileIo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.BufferedWriter
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * Baksmali thủ công song song: duyệt tất cả class trong DexBackedDexFile, ghi từng file `.smali`
 * trực tiếp qua BufferedWriter (không trung gian StringWriter), chạy parallel theo chunk để tận
 * dụng nhiều nhân CPU.
 *
 * Tham chiếu: `KaoriosManager/.../utils/ClassTree.java` (lines 277-297).
 */
object Baksmali {

    /**
     * @param dex bộ class đã load qua [DexIo.load]
     * @param outRoot thư mục đích
     * @param progress callback (current, total)
     * @return số class đã xuất
     */
    suspend fun decompile(
        dex: DexIo.LoadedDex,
        outRoot: File,
        progress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = coroutineScope {
        val options = BaksmaliOptions()
        val classSet = dex.dex.classes
        val total = classSet.size
        if (total == 0) return@coroutineScope 0
        FileIo.ensureDir(outRoot)
        val rootPath = outRoot.canonicalFile.toPath().normalize()

        // Scale worker count to JVM maxMemory so large framework DEX files do not OOM.
        val maxMemMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
        val cpuWorkers = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val workers = when {
            maxMemMb <= 256L -> 1
            maxMemMb <= 512L -> minOf(cpuWorkers, 2)
            else -> minOf(cpuWorkers, 3)
        }
        // Sort deterministically (ASCII order so e.g. AudioAttributes precedes Audioattributes)
        // and reserve case-insensitive paths up front so Windows/macOS filesystems never overwrite a class silently.
        val sortedClasses = classSet.sortedBy { it.type }
        val claimedLowerPaths = HashSet<String>(total * 2)
        val assignments = ArrayList<Pair<ClassDef, Boolean>>(total)
        var collisionCount = 0
        for (classDef in sortedClasses) {
            val relLower = relativeSmaliPath(classDef.type).lowercase(Locale.ROOT)
            if (claimedLowerPaths.add(relLower)) {
                assignments.add(classDef to false)
            } else {
                collisionCount++
                val safeName = safeFallbackFileName(classDef.type)
                val parentRel = relLower.substringBeforeLast('/', "")
                val fallbackRelLower = if (parentRel.isEmpty()) safeName.lowercase(Locale.ROOT)
                else "$parentRel/${safeName.lowercase(Locale.ROOT)}"
                claimedLowerPaths.add(fallbackRelLower)
                LogSink.w(
                    "Baksmali",
                    "Case-insensitive path collision for ${classDef.type}; writing to hashed fallback filename $safeName"
                )
                assignments.add(classDef to true)
            }
        }
        if (collisionCount > 0) {
            LogSink.i("Baksmali", "Routed $collisionCount case-colliding class(es) to hashed fallback filenames")
        }

        val iterator = assignments.iterator()
        val iterLock = Any()
        val done = AtomicInteger(0)
        // Một class không dump được hoặc bị ghi đè mà vẫn build tiếp sẽ làm dex thiếu class trong im lặng.
        val failures = ConcurrentLinkedQueue<String>()
        val writtenPaths = ConcurrentHashMap.newKeySet<String>()

        val reportStep = (total / 100).coerceAtLeast(25)
        val jobs = (0 until workers).map {
            async(Dispatchers.IO) {
                while (true) {
                    val item = synchronized(iterLock) {
                        if (iterator.hasNext()) iterator.next() else null
                    } ?: break
                    val (classDef, forceFallback) = item
                    try {
                        val written = writeClass(classDef, outRoot, rootPath, options, forceFallback)
                        writtenPaths.add(written.canonicalFile.toPath().normalize().toString().lowercase(Locale.ROOT))
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        failures.add(classDef.type)
                        LogSink.e("Baksmali", "Failed to dump ${classDef.type}", e)
                    }
                    val c = done.incrementAndGet()
                    if (c % reportStep == 0 || c == total) progress(c, total)
                }
            }
        }
        jobs.awaitAll()
        check(failures.isEmpty()) {
            "Baksmali failed on ${failures.size} class(es): ${failures.take(5).joinToString()}"
        }
        check(writtenPaths.size == total) {
            "Baksmali output collision/loss detected: wrote ${writtenPaths.size} unique file(s) for $total class(es)"
        }
        total
    }

    internal fun relativeSmaliPath(rawType: String): String {
        val internalName = if (rawType.startsWith("L") && rawType.endsWith(";")) {
            rawType.substring(1, rawType.length - 1)
        } else rawType
        require(
            internalName.isNotEmpty() &&
                !internalName.startsWith('/') &&
                !internalName.contains('\\') &&
                !internalName.contains('\u0000')
        ) {
            "Invalid Dalvik class descriptor: $rawType"
        }
        val segments = internalName.split('/')
        require(segments.none { it.isEmpty() || it == "." || it == ".." }) {
            "Unsafe Dalvik class descriptor: $rawType"
        }
        return "$internalName.smali"
    }

    internal fun resolveClassOutputFile(rawType: String, outRoot: File, rootPath: Path): File {
        val rel = relativeSmaliPath(rawType)
        val outFile = File(outRoot, rel)
        val normalized = outFile.canonicalFile.toPath().normalize()
        require(normalized.startsWith(rootPath) && normalized != rootPath) {
            "Refusing to write smali outside output root: $rawType"
        }
        require(!Files.isSymbolicLink(outFile.toPath())) {
            "Refusing to write smali through symbolic link: $rawType"
        }
        return outFile
    }

    internal fun safeFallbackFileName(rawType: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawType.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(16)
        val alphabet = "0123456789abcdef"
        for (i in 0 until 8) {
            val v = digest[i].toInt() and 0xFF
            hex.append(alphabet[v ushr 4])
            hex.append(alphabet[v and 0x0F])
        }
        return "_cls_$hex.smali"
    }

    internal fun isPathRejectedError(e: Throwable): Boolean {
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth < 6) {
            val msg = cur.message.orEmpty()
            val lower = msg.lowercase()
            if (lower.contains("enoent") ||
                lower.contains("no such file or directory") ||
                lower.contains("filename, directory name, or volume label syntax") ||
                lower.contains("cannot find the path specified") ||
                msg.startsWith("Failed to create directory:")
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    internal fun openSmaliOutputStream(
        rawType: String,
        outRoot: File,
        rootPath: Path,
        forceFallback: Boolean = false,
        openFile: (File) -> OutputStream = { FileOutputStream(it) }
    ): Pair<File, OutputStream> {
        val outFile = resolveClassOutputFile(rawType, outRoot, rootPath)
        val parent = outFile.parentFile
        if (parent != null) {
            val parentCanonical = parent.canonicalFile.toPath().normalize()
            require(parentCanonical.startsWith(rootPath)) {
                "Refusing to create directory outside output root: $rawType"
            }
        }

        val firstErr: IOException? = if (forceFallback) {
            null
        } else {
            // Luôn tạo thư mục đích trước khi mở file; retry 1 lần khi gặp race song song.
            val err1 = try {
                parent?.let { FileIo.ensureDir(it) }
                return outFile to openFile(outFile)
            } catch (e: IOException) {
                e
            }

            try {
                parent?.let { FileIo.ensureDir(it) }
                return outFile to openFile(outFile)
            } catch (_: IOException) {
            }

            if (!isPathRejectedError(err1)) throw err1
            err1
        }

        val safeName = safeFallbackFileName(rawType)
        // Fallback 1: giữ cùng package dir với tên file hash (tránh filter đường dẫn hoặc trùng tên hoa/thường).
        if (parent != null && runCatching { FileIo.ensureDir(parent) }.isSuccess && parent.isDirectory) {
            val safeInParent = File(parent, safeName)
            val safeParentCanonical = safeInParent.canonicalFile.toPath().normalize()
            require(safeParentCanonical.startsWith(rootPath) && safeParentCanonical != rootPath) {
                "Refusing to write smali outside output root: $rawType"
            }
            require(!Files.isSymbolicLink(safeInParent.toPath())) {
                "Refusing to write smali through symbolic link: $rawType"
            }
            try {
                val stream = openFile(safeInParent)
                if (firstErr != null) {
                    LogSink.w(
                        "Baksmali",
                        "Path rejected (${outFile.name}: ${firstErr.message}); writing $rawType to ${safeInParent.relativeTo(outRoot).invariantSeparatorsPath}"
                    )
                }
                return safeInParent to stream
            } catch (_: IOException) {
            }
        }

        // Fallback 2: thư mục outRoot/_escaped/ khi chính parent dir bị từ chối.
        val escapedDir = FileIo.ensureDir(File(outRoot, "_escaped"))
        val safeInRoot = File(escapedDir, safeName)
        val safeRootCanonical = safeInRoot.canonicalFile.toPath().normalize()
        require(safeRootCanonical.startsWith(rootPath) && safeRootCanonical != rootPath) {
            "Refusing to write smali outside output root: $rawType"
        }
        require(!Files.isSymbolicLink(safeInRoot.toPath())) {
            "Refusing to write smali through symbolic link: $rawType"
        }
        val stream = openFile(safeInRoot)
        if (firstErr != null) {
            LogSink.w(
                "Baksmali",
                "Parent path rejected (${outFile.relativeTo(outRoot).invariantSeparatorsPath}: ${firstErr.message}); writing $rawType to _escaped/$safeName"
            )
        }
        return safeInRoot to stream
    }

    private fun writeClass(
        classDef: ClassDef,
        outRoot: File,
        rootPath: Path,
        options: BaksmaliOptions,
        forceFallback: Boolean = false
    ): File {
        val (writtenFile, stream) = openSmaliOutputStream(classDef.type, outRoot, rootPath, forceFallback = forceFallback)
        try {
            // Stream thẳng xuống file qua BufferedWriter — không dựng string 500KB-5MB tạm trong RAM.
            BufferedWriter(OutputStreamWriter(stream, Charsets.UTF_8), 64 * 1024).use { bw ->
                BaksmaliWriter(bw).use { baks ->
                    ClassDefinition(options, classDef).writeTo(baks)
                }
            }
            return writtenFile
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(writtenFile.toPath()) }
            throw t
        }
    }
}
