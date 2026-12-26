package com.kaorios.patcher.domain.actions

import com.kaorios.patcher.util.FileIo
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.security.MessageDigest
import java.util.Locale
import java.util.Properties
import java.util.zip.ZipFile

/**
 * Pure-JVM validator and extractor for decoupled Kaorios backend payload ZIPs
 * containing `classes.dex` and/or 4-ABI `libkaoripif.so` binaries.
 *
 * Shared verbatim by both `:app` and `:cli` (GraalVM native-image safe, zero reflection).
 */
object BackendBundle {

    const val DEX_CANONICAL_PATH = "classes.dex"
    const val PROPERTIES_ENTRY = "backend.properties"
    const val CHECKSUMS_ENTRY = "SHA256SUMS"
    const val PERSISTED_META_FILE = "bundle.properties"

    const val MAX_ENTRY_BYTES = 64L * 1024L * 1024L

    data class AbiSpec(
        val abi: String,
        val canonicalPath: String,
        val elfMachine: Int
    )

    val ABI_SPECS = listOf(
        AbiSpec("arm64-v8a", "system/lib64/libkaoripif.so", 183),
        AbiSpec("armeabi-v7a", "system/lib/libkaoripif.so", 40),
        AbiSpec("x86_64", "kaoripif/x86_64/libkaoripif.so", 62),
        AbiSpec("x86", "kaoripif/x86/libkaoripif.so", 3)
    )

    val NATIVE_LIB_RELATIVE_PATHS = ABI_SPECS.map { it.canonicalPath }

    private val ABI_BY_CANONICAL = ABI_SPECS.associateBy { it.canonicalPath }
    private val DEX_ALIAS_RE = Regex("""^classes[-_.][A-Za-z0-9._-]+\.dex$""")
    private val SO_NAME_RE = Regex("""^libkaoripif(?:[-_.][A-Za-z0-9._-]+)?\.so$""")
    private val CHECKSUM_LINE_RE = Regex("""^([0-9a-fA-F]{64})\s+\*?(.+)$""")

    data class Metadata(
        val sourceName: String,
        val version: String?,
        val tag: String?,
        val commit: String?,
        val hasDex: Boolean,
        val nativeAbis: List<String>,
        val dexSha256: String?
    ) {
        fun summaryLabel(): String {
            val parts = mutableListOf<String>()
            if (hasDex) parts += "DEX"
            if (nativeAbis.isNotEmpty()) parts += "${nativeAbis.size} ABI"
            return if (parts.isEmpty()) "empty" else parts.joinToString(" + ")
        }

        fun displayTag(fallback: String): String = resolveEffectiveTag(this, fallback)
    }

    data class ExtractedPayload(
        val dir: File,
        val metadata: Metadata,
        val dexFile: File?,
        val nativeLibs: Map<String, File>
    )

    private data class Candidate(
        val rawName: String,
        val canonicalPath: String,
        val priority: Int
    )

    fun resolveEffectiveTag(meta: Metadata?, fallbackTag: String): String {
        if (meta == null) return fallbackTag
        val explicitTag = meta.tag?.trim()?.takeIf { it.isNotEmpty() }
        if (explicitTag != null) return explicitTag
        val version = meta.version?.trim()?.takeIf { it.isNotEmpty() }
        if (version != null) {
            return if (version.startsWith("v", ignoreCase = true)) version else "v$version"
        }
        return fallbackTag
    }

    fun inspectAndExtract(
        zipFile: File,
        destDir: File,
        displayName: String = zipFile.name
    ): ExtractedPayload {
        require(zipFile.isFile && zipFile.length() > 0L) {
            "Backend ZIP does not exist or is empty: ${zipFile.name}"
        }
        if (destDir.exists()) {
            FileIo.deleteRecursively(destDir)
        }
        FileIo.ensureDir(destDir)

        var dexCandidate: Candidate? = null
        val libCandidates = linkedMapOf<String, Candidate>()
        var propsEntryName: String? = null
        var checksumsEntryName: String? = null

        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val rawName = entry.name
                val normalized = validateAndNormalizeEntryName(rawName)
                if (entry.isDirectory || normalized.isEmpty()) continue

                val stripped = if (normalized.startsWith("kaorios-payload/")) {
                    normalized.removePrefix("kaorios-payload/")
                } else {
                    normalized
                }

                when {
                    stripped == PROPERTIES_ENTRY -> propsEntryName = rawName
                    stripped == CHECKSUMS_ENTRY || stripped == "SHA256SUMS.txt" -> {
                        if (checksumsEntryName == null || stripped == CHECKSUMS_ENTRY) {
                            checksumsEntryName = rawName
                        }
                    }
                    stripped == DEX_CANONICAL_PATH -> {
                        dexCandidate = pickCandidate(dexCandidate, Candidate(rawName, DEX_CANONICAL_PATH, 0), DEX_CANONICAL_PATH)
                    }
                    DEX_ALIAS_RE.matches(stripped) -> {
                        dexCandidate = pickCandidate(dexCandidate, Candidate(rawName, DEX_CANONICAL_PATH, 1), DEX_CANONICAL_PATH)
                    }
                    else -> {
                        val matched = matchNativeLib(stripped)
                        if (matched != null) {
                            val (canonical, priority) = matched
                            libCandidates[canonical] = pickCandidate(
                                libCandidates[canonical],
                                Candidate(rawName, canonical, priority),
                                canonical
                            )
                        }
                    }
                }
            }

            require(dexCandidate != null || libCandidates.isNotEmpty()) {
                "ZIP contains neither classes.dex nor any libkaoripif.so native library"
            }

            val expectedChecksums = checksumsEntryName?.let { name ->
                val text = readEntryBytes(zf, name).toString(Charsets.UTF_8)
                parseChecksums(text)
            }.orEmpty()

            val props = propsEntryName?.let { name ->
                val text = readEntryBytes(zf, name).toString(Charsets.UTF_8)
                Properties().apply { load(StringReader(text)) }
            }

            var dexFile: File? = null
            var dexSha256: String? = null
            dexCandidate?.let { cand ->
                val bytes = readEntryBytes(zf, cand.rawName)
                validateDexBytes(bytes, cand.rawName)
                val actualSha = sha256Hex(bytes)
                verifyChecksumIfPresent(expectedChecksums, cand, actualSha)
                val out = File(destDir, DEX_CANONICAL_PATH)
                FileIo.writeBytesAtomically(out, bytes)
                dexFile = out
                dexSha256 = actualSha
            }

            val nativeLibs = linkedMapOf<String, File>()
            val matchedAbis = mutableListOf<String>()
            for (spec in ABI_SPECS) {
                val cand = libCandidates[spec.canonicalPath] ?: continue
                val bytes = readEntryBytes(zf, cand.rawName)
                validateElfBytes(bytes, spec, cand.rawName)
                val actualSha = sha256Hex(bytes)
                verifyChecksumIfPresent(expectedChecksums, cand, actualSha)
                val out = File(destDir, spec.canonicalPath)
                FileIo.writeBytesAtomically(out, bytes)
                nativeLibs[spec.canonicalPath] = out
                matchedAbis += spec.abi
            }

            val meta = Metadata(
                sourceName = displayName.ifBlank { zipFile.name },
                version = props?.getProperty("version")?.trim()?.takeIf { it.isNotEmpty() },
                tag = props?.getProperty("tag")?.trim()?.takeIf { it.isNotEmpty() },
                commit = props?.getProperty("commit")?.trim()?.takeIf { it.isNotEmpty() },
                hasDex = dexFile != null,
                nativeAbis = matchedAbis,
                dexSha256 = dexSha256
            )
            writePersistedMetadata(destDir, meta)
            return ExtractedPayload(destDir, meta, dexFile, nativeLibs)
        }
    }

    fun readPersistedMetadata(dir: File): Metadata? {
        val metaFile = File(dir, PERSISTED_META_FILE)
        if (!metaFile.isFile) return null
        return runCatching {
            val props = Properties()
            metaFile.inputStream().use { props.load(it.reader(Charsets.UTF_8)) }
            val hasDex = props.getProperty("hasDex")?.toBoolean() ?: false
            val abis = props.getProperty("nativeAbis")
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            Metadata(
                sourceName = props.getProperty("sourceName")?.trim().orEmpty().ifEmpty { "custom-backend.zip" },
                version = props.getProperty("version")?.trim()?.takeIf { it.isNotEmpty() },
                tag = props.getProperty("tag")?.trim()?.takeIf { it.isNotEmpty() },
                commit = props.getProperty("commit")?.trim()?.takeIf { it.isNotEmpty() },
                hasDex = hasDex,
                nativeAbis = abis,
                dexSha256 = props.getProperty("dexSha256")?.trim()?.takeIf { it.isNotEmpty() }
            )
        }.getOrNull()
    }

    private fun writePersistedMetadata(dir: File, meta: Metadata) {
        val text = buildString {
            append("sourceName=").append(escapeProp(meta.sourceName)).append('\n')
            meta.version?.let { append("version=").append(escapeProp(it)).append('\n') }
            meta.tag?.let { append("tag=").append(escapeProp(it)).append('\n') }
            meta.commit?.let { append("commit=").append(escapeProp(it)).append('\n') }
            append("hasDex=").append(meta.hasDex).append('\n')
            append("nativeAbis=").append(meta.nativeAbis.joinToString(",")).append('\n')
            meta.dexSha256?.let { append("dexSha256=").append(it).append('\n') }
        }
        FileIo.writeBytesAtomically(File(dir, PERSISTED_META_FILE), text.toByteArray(Charsets.UTF_8))
    }

    private fun escapeProp(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\r", "")
        .replace("\n", "")

    private fun validateAndNormalizeEntryName(rawName: String): String {
        require('\u0000' !in rawName) { "Invalid ZIP entry name containing NUL byte" }
        require(!rawName.startsWith("/") && !rawName.startsWith("\\")) {
            "Unsafe absolute ZIP entry path: $rawName"
        }
        require('\\' !in rawName) { "Unsafe backslash in ZIP entry path: $rawName" }
        val normalized = rawName.removePrefix("./").trim('/')
        if (normalized.isEmpty()) return ""
        val segments = normalized.split('/')
        require(segments.none { it == ".." || it.isEmpty() || it == "." }) {
            "Unsafe ZIP entry path traversal: $rawName"
        }
        return normalized
    }

    private fun pickCandidate(existing: Candidate?, incoming: Candidate, target: String): Candidate {
        if (existing == null) return incoming
        if (incoming.priority < existing.priority) return incoming
        if (incoming.priority > existing.priority) return existing
        throw IllegalArgumentException(
            "Ambiguous duplicate entries for $target: '${existing.rawName}' and '${incoming.rawName}'"
        )
    }

    private fun matchNativeLib(strippedPath: String): Pair<String, Int>? {
        ABI_BY_CANONICAL[strippedPath]?.let { return it.canonicalPath to 0 }
        val segments = strippedPath.split('/')
        val fileName = segments.last()
        if (!SO_NAME_RE.matches(fileName)) return null
        val parent = if (segments.size >= 2) segments.dropLast(1).joinToString("/") else ""
        val abi = when (parent) {
            "system/lib64", "lib/arm64-v8a", "arm64-v8a", "kaoripif/arm64-v8a" -> "arm64-v8a"
            "system/lib", "lib/armeabi-v7a", "armeabi-v7a", "kaoripif/armeabi-v7a" -> "armeabi-v7a"
            "kaoripif/x86_64", "lib/x86_64", "x86_64" -> "x86_64"
            "kaoripif/x86", "lib/x86", "x86" -> "x86"
            else -> return null
        }
        val spec = ABI_SPECS.first { it.abi == abi }
        return spec.canonicalPath to 1
    }

    private fun readEntryBytes(zf: ZipFile, entryName: String): ByteArray {
        val entry = zf.getEntry(entryName)
            ?: throw IllegalArgumentException("ZIP entry disappeared: $entryName")
        val declared = entry.size
        if (declared > MAX_ENTRY_BYTES) {
            throw IllegalArgumentException("ZIP entry too large ($declared B): $entryName")
        }
        zf.getInputStream(entry).use { input ->
            return readBounded(input, MAX_ENTRY_BYTES, entryName)
        }
    }

    private fun readBounded(input: InputStream, maxBytes: Long, label: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalArgumentException("ZIP entry exceeds size limit ($maxBytes B): $label")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun validateDexBytes(bytes: ByteArray, entryName: String) {
        require(bytes.size >= 112) { "Invalid DEX (too small: ${bytes.size} B): $entryName" }
        val okMagic = bytes[0] == 'd'.code.toByte() &&
            bytes[1] == 'e'.code.toByte() &&
            bytes[2] == 'x'.code.toByte() &&
            bytes[3] == '\n'.code.toByte()
        require(okMagic) { "Invalid DEX magic header in entry: $entryName" }
    }

    private fun validateElfBytes(bytes: ByteArray, spec: AbiSpec, entryName: String) {
        require(bytes.size >= 64) { "Invalid ELF (too small: ${bytes.size} B): $entryName" }
        val okMagic = bytes[0] == 0x7F.toByte() &&
            bytes[1] == 'E'.code.toByte() &&
            bytes[2] == 'L'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        require(okMagic) { "Invalid ELF magic header in entry: $entryName" }
        val machine = (bytes[18].toInt() and 0xFF) or ((bytes[19].toInt() and 0xFF) shl 8)
        require(machine == spec.elfMachine) {
            "ELF architecture mismatch for ${spec.abi} in $entryName: expected e_machine=${spec.elfMachine}, got $machine"
        }
    }

    private fun parseChecksums(text: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val m = CHECKSUM_LINE_RE.matchEntire(line) ?: continue
            val hash = m.groupValues[1].lowercase(Locale.ROOT)
            val path = m.groupValues[2].trim().removePrefix("./")
            map[path] = hash
        }
        return map
    }

    private fun verifyChecksumIfPresent(
        checksums: Map<String, String>,
        cand: Candidate,
        actualSha256: String
    ) {
        val expected = checksums[cand.rawName.removePrefix("./")]
            ?: checksums[cand.canonicalPath]
            ?: return
        require(actualSha256.equals(expected, ignoreCase = true)) {
            "SHA-256 mismatch for ${cand.rawName}: expected $expected, got $actualSha256"
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = CharArray(digest.size * 2)
        val alphabet = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = alphabet[v ushr 4]
            hex[i * 2 + 1] = alphabet[v and 0x0F]
        }
        return String(hex)
    }
}
