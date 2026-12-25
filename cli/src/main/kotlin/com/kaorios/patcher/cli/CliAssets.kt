package com.kaorios.patcher.cli

import com.kaorios.patcher.data.jar.JarDiagnostics
import com.kaorios.patcher.data.jar.ZipStored
import com.kaorios.patcher.util.FileIo
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.Locale
import java.util.zip.ZipOutputStream

/** Embedded payload & module-template access for the single-binary CLI. */
object CliAssets {
    const val DEX_RESOURCE = "kaorios-payload/classes.dex"

    val NATIVE_LIB_RELATIVE_PATHS = listOf(
        "system/lib64/libkaoripif.so",
        "system/lib/libkaoripif.so",
        "kaoripif/x86_64/libkaoripif.so",
        "kaoripif/x86/libkaoripif.so"
    )

    val MODULE_TEMPLATE_FILES = listOf(
        "META-INF/com/google/android/update-binary",
        "META-INF/com/google/android/updater-script",
        "customize.sh",
        "post-fs-data.sh",
        "service.sh",
        "action.sh",
        "sepolicy.rule",
        "system.prop",
        "system/etc/permissions/com.kousei.kaorios.xml"
    )

    private const val PERMISSIONS_XML_ENTRY = "system/etc/permissions/com.kousei.kaorios.xml"

    fun readResource(path: String): ByteArray {
        val loader = CliAssets::class.java.classLoader
            ?: error("ClassLoader unavailable while loading embedded resource: $path")
        val stream = loader.getResourceAsStream(path)
            ?: error("Embedded resource missing: $path")
        return stream.use { it.readBytes() }
    }

    fun extractResourceToFile(resourcePath: String, dest: File): File {
        val bytes = readResource(resourcePath)
        require(bytes.isNotEmpty()) { "Embedded resource is empty: $resourcePath" }
        FileIo.writeBytesAtomically(dest, bytes)
        return dest
    }

    fun extractAllPayload(outDir: File): Int {
        FileIo.ensureDir(outDir)
        var count = 0
        extractResourceToFile(DEX_RESOURCE, File(outDir, "classes.dex"))
        count++
        for (rel in NATIVE_LIB_RELATIVE_PATHS) {
            extractResourceToFile("kaorios-payload/$rel", File(outDir, rel))
            count++
        }
        for (tmpl in MODULE_TEMPLATE_FILES) {
            val raw = readResource("module-template/$tmpl")
            val norm = normalizeLfIfTextTemplate(tmpl, raw)
            FileIo.writeBytesAtomically(File(outDir, "module-template/$tmpl"), norm)
            count++
        }
        return count
    }

    private fun isLfTemplateFile(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".sh") ||
            lower.endsWith(".prop") ||
            lower.endsWith(".rule") ||
            lower.endsWith(".xml") ||
            lower == "update-binary" ||
            lower.endsWith("/update-binary") ||
            lower == "updater-script" ||
            lower.endsWith("/updater-script")
    }

    internal fun normalizeLfIfTextTemplate(name: String, bytes: ByteArray): ByteArray {
        if (!isLfTemplateFile(name)) return bytes
        if (bytes.none { it == '\r'.code.toByte() }) return bytes
        return String(bytes, Charsets.UTF_8)
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .toByteArray(Charsets.UTF_8)
    }

    fun buildModulePropBytes(tag: String): ByteArray {
        val version = Regex("^[vV]?\\d+(\\.\\d+){0,3}").find(tag.trim())?.value
            ?.removePrefix("v")?.removePrefix("V") ?: tag.trim()
        val parts = version.split('.').mapNotNull { it.toIntOrNull() }
        val padded = (parts + List(4 - parts.size.coerceAtMost(4)) { 0 }).take(4)
        val versionCode = if (padded.size == 4) {
            padded[0] * 1000 + padded[1] * 100 + padded[2] * 10 + padded[3]
        } else 0
        return buildString {
            append("id=kaoriostoolbox\n")
            append("name=KaoriosToolbox\n")
            append("author=hzzmonetvn\n")
            append("version=$version\n")
            append("versionCode=$versionCode\n")
            append("description=Kaorios Toolbox\n")
        }.toByteArray(Charsets.UTF_8)
    }

    fun collectExpectedMimeSizes(jarDecompDir: File): Map<String, Long> {
        val resDir = File(jarDecompDir, "res")
        if (!resDir.isDirectory) return emptyMap()
        val files = resDir.listFiles() ?: return emptyMap()
        val result = linkedMapOf<String, Long>()
        for (f in files.sortedBy { it.name }) {
            if (f.isFile && f.name.endsWith(".mime.types", ignoreCase = true)) {
                result["res/${f.name}"] = f.length()
            }
        }
        return result
    }

    fun validateMimeResources(
        info: JarDiagnostics.JarInspection,
        expectedMimeSizes: Map<String, Long>
    ) {
        val badMime = info.mimeEntries.firstOrNull { it.error != null }
        require(badMime == null) {
            "Output ${info.fileName} has unreadable MIME resource ${badMime?.name}: ${badMime?.error}"
        }
        for ((entryName, expectedSize) in expectedMimeSizes) {
            val actual = info.mimeEntries.firstOrNull { it.name.equals(entryName, ignoreCase = true) }
            require(actual != null) {
                "Output ${info.fileName} is missing required resource $entryName"
            }
            require(actual.dataOffset >= 0L) {
                "Output ${info.fileName} has invalid local file header offset for $entryName"
            }
            require(actual.readBytes == expectedSize) {
                "Output ${info.fileName} truncated resource $entryName (${actual.readBytes} != $expectedSize bytes)"
            }
        }
    }

    fun writeModuleZip(
        outZip: File,
        newJars: List<File>,
        tag: String,
        readTemplateAsset: (String) -> ByteArray = { name -> readResource("module-template/$name") },
        readNativeLibAsset: (String) -> ByteArray = { rel -> readResource("kaorios-payload/$rel") }
    ) {
        val now = System.currentTimeMillis()
        val parent = outZip.parentFile?.let(FileIo::ensureDir) ?: File(".").canonicalFile
        val tmpZip = File.createTempFile("${outZip.name}.", ".tmp", parent)
        try {
            FileOutputStream(tmpZip).use { fos ->
                BufferedOutputStream(fos).use { bout ->
                    val counting = ZipStored.CountingOutputStream(bout)
                    ZipOutputStream(counting).use { zout ->
                        for (name in MODULE_TEMPLATE_FILES) {
                            val bytes = normalizeLfIfTextTemplate(name, readTemplateAsset(name))
                            if (name == PERMISSIONS_XML_ENTRY) {
                                require(bytes.isNotEmpty()) {
                                    "Mandatory permissions XML asset is empty: $PERMISSIONS_XML_ENTRY"
                                }
                            }
                            ZipStored.putStoredBytes(zout, name, bytes, now, offsetOut = counting)
                        }
                        for (relPath in NATIVE_LIB_RELATIVE_PATHS) {
                            ZipStored.putStoredBytes(zout, relPath, readNativeLibAsset(relPath), now, offsetOut = counting)
                        }
                        ZipStored.putStoredBytes(zout, "module.prop", buildModulePropBytes(tag), now, offsetOut = counting)
                        for (jar in newJars) {
                            ZipStored.putStoredFile(zout, "system/framework/${jar.name}", jar, offsetOut = counting)
                        }
                        zout.finish()
                        zout.flush()
                        bout.flush()
                        runCatching { fos.fd.sync() }
                    }
                }
            }
            FileIo.moveAtomically(tmpZip, outZip)
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(tmpZip.toPath()) }
            throw t
        }
    }
}
