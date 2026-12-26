package com.kaorios.patcher.domain.actions

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackendBundleTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fakeDex(fill: Byte = 0x11): ByteArray = ByteArray(128) { fill }.apply {
        this[0] = 'd'.code.toByte()
        this[1] = 'e'.code.toByte()
        this[2] = 'x'.code.toByte()
        this[3] = '\n'.code.toByte()
        this[4] = '0'.code.toByte()
        this[5] = '3'.code.toByte()
        this[6] = '9'.code.toByte()
        this[7] = 0
    }

    private fun fakeElf(machine: Int, fill: Byte = 0x22): ByteArray = ByteArray(80) { fill }.apply {
        this[0] = 0x7F.toByte()
        this[1] = 'E'.code.toByte()
        this[2] = 'L'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[18] = (machine and 0xFF).toByte()
        this[19] = ((machine ushr 8) and 0xFF).toByte()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun writeZip(file: File, entries: Map<String, ByteArray>): File {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun canonicalFullZipExtractsAndVerifiesChecksumsAndPersistsMetadata() {
        val dex = fakeDex(0x01)
        val arm64 = fakeElf(183, 0x02)
        val arm32 = fakeElf(40, 0x03)
        val x64 = fakeElf(62, 0x04)
        val x86 = fakeElf(3, 0x05)

        val entries = linkedMapOf(
            "classes.dex" to dex,
            "system/lib64/libkaoripif.so" to arm64,
            "system/lib/libkaoripif.so" to arm32,
            "kaoripif/x86_64/libkaoripif.so" to x64,
            "kaoripif/x86/libkaoripif.so" to x86,
            "backend.properties" to "version=2.0.6.4-gabc1234\ncommit=abc1234\n".toByteArray(Charsets.UTF_8)
        )
        val sums = entries.filterKeys { it != "backend.properties" }
            .entries.joinToString("\n") { (k, v) -> "${sha256(v)}  $k" }
        entries["SHA256SUMS"] = sums.toByteArray(Charsets.UTF_8)

        val zip = writeZip(File(tmp.root, "backend.zip"), entries)
        val dest = File(tmp.root, "out-full")
        val extracted = BackendBundle.inspectAndExtract(zip, dest, "ci-backend.zip")

        assertNotNull(extracted.dexFile)
        assertArrayEquals(dex, extracted.dexFile!!.readBytes())
        assertEquals(4, extracted.nativeLibs.size)
        assertArrayEquals(arm64, extracted.nativeLibs.getValue("system/lib64/libkaoripif.so").readBytes())
        assertArrayEquals(arm32, extracted.nativeLibs.getValue("system/lib/libkaoripif.so").readBytes())
        assertArrayEquals(x64, extracted.nativeLibs.getValue("kaoripif/x86_64/libkaoripif.so").readBytes())
        assertArrayEquals(x86, extracted.nativeLibs.getValue("kaoripif/x86/libkaoripif.so").readBytes())

        val meta = extracted.metadata
        assertEquals("ci-backend.zip", meta.sourceName)
        assertTrue(meta.hasDex)
        assertEquals(listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86"), meta.nativeAbis)
        assertEquals("DEX + 4 ABI", meta.summaryLabel())
        assertEquals("v2.0.6.4-gabc1234", BackendBundle.resolveEffectiveTag(meta, "v0.0.0"))
        assertEquals("abc1234", meta.commit)
        assertEquals(sha256(dex), meta.dexSha256)

        val reloaded = BackendBundle.readPersistedMetadata(dest)
        assertEquals(meta, reloaded)
    }

    @Test
    fun forgivingAliasesWorkForLibAndDexNames() {
        val dex = fakeDex(0x33)
        val arm64 = fakeElf(183, 0x44)
        val x64 = fakeElf(62, 0x55)
        val zip = writeZip(
            File(tmp.root, "aliases.zip"),
            mapOf(
                "kaorios-payload/classes-custom.dex" to dex,
                "lib/arm64-v8a/libkaoripif-test.so" to arm64,
                "x86_64/libkaoripif.so" to x64,
                "backend.properties" to "tag=v9.9.9-custom\n".toByteArray(Charsets.UTF_8)
            )
        )
        val extracted = BackendBundle.inspectAndExtract(zip, File(tmp.root, "out-alias"))
        assertNotNull(extracted.dexFile)
        assertArrayEquals(dex, extracted.dexFile!!.readBytes())
        assertArrayEquals(arm64, extracted.nativeLibs.getValue("system/lib64/libkaoripif.so").readBytes())
        assertArrayEquals(x64, extracted.nativeLibs.getValue("kaoripif/x86_64/libkaoripif.so").readBytes())
        assertEquals("v9.9.9-custom", BackendBundle.resolveEffectiveTag(extracted.metadata, "v0.0.0"))
    }

    @Test
    fun partialDexOnlyAndArm64OnlyZipsAreAccepted() {
        val dexZip = writeZip(File(tmp.root, "dex-only.zip"), mapOf("classes.dex" to fakeDex()))
        val dexOut = BackendBundle.inspectAndExtract(dexZip, File(tmp.root, "out-dex"))
        assertTrue(dexOut.metadata.hasDex)
        assertTrue(dexOut.nativeLibs.isEmpty())
        assertEquals("DEX", dexOut.metadata.summaryLabel())
        assertEquals("fallback-tag", BackendBundle.resolveEffectiveTag(dexOut.metadata, "fallback-tag"))

        val libZip = writeZip(
            File(tmp.root, "arm64-only.zip"),
            mapOf("system/lib64/libkaoripif.so" to fakeElf(183))
        )
        val libOut = BackendBundle.inspectAndExtract(libZip, File(tmp.root, "out-lib"))
        assertFalse(libOut.metadata.hasDex)
        assertNull(libOut.dexFile)
        assertEquals(listOf("arm64-v8a"), libOut.metadata.nativeAbis)
        assertEquals("1 ABI", libOut.metadata.summaryLabel())
    }

    @Test
    fun rejectsBadDexMagic() {
        val bad = ByteArray(128) { 0x42 }
        val zip = writeZip(File(tmp.root, "bad-dex.zip"), mapOf("classes.dex" to bad))
        val err = runCatching {
            BackendBundle.inspectAndExtract(zip, File(tmp.root, "out-bad-dex"))
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err!!.message.orEmpty().contains("DEX magic"))
    }

    @Test
    fun rejectsWrongElfMachine() {
        val wrong = fakeElf(62) // x86_64 placed under arm64 path
        val zip = writeZip(File(tmp.root, "bad-elf.zip"), mapOf("system/lib64/libkaoripif.so" to wrong))
        val err = runCatching {
            BackendBundle.inspectAndExtract(zip, File(tmp.root, "out-bad-elf"))
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err!!.message.orEmpty().contains("architecture mismatch"))
    }

    @Test
    fun rejectsChecksumMismatch() {
        val dex = fakeDex(0x07)
        val zip = writeZip(
            File(tmp.root, "bad-sha.zip"),
            mapOf(
                "classes.dex" to dex,
                "SHA256SUMS" to ("0".repeat(64) + "  classes.dex\n").toByteArray(Charsets.UTF_8)
            )
        )
        val err = runCatching {
            BackendBundle.inspectAndExtract(zip, File(tmp.root, "out-bad-sha"))
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err!!.message.orEmpty().contains("SHA-256 mismatch"))
    }

    @Test
    fun rejectsZipSlipPath() {
        val zip = writeZip(
            File(tmp.root, "slip.zip"),
            mapOf("../evil/classes.dex" to fakeDex())
        )
        val err = runCatching {
            BackendBundle.inspectAndExtract(zip, File(tmp.root, "out-slip"))
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
        assertTrue(err!!.message.orEmpty().contains("traversal"))
    }

    @Test
    fun rejectsEmptyOrIrrelevantZip() {
        val zip = writeZip(
            File(tmp.root, "empty.zip"),
            mapOf("README.txt" to "hello".toByteArray(Charsets.UTF_8))
        )
        val err = runCatching {
            BackendBundle.inspectAndExtract(zip, File(tmp.root, "out-empty"))
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }
}
