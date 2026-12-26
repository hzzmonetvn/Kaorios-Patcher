package com.kaorios.patcher.data.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

class BaksmaliFallbackTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun safeFallbackFileNameIsDeterministicPureHex() {
        val name = Baksmali.safeFallbackFileName("Landroid/os/FileUriExposedException;")
        assertTrue(Regex("""^_cls_[0-9a-f]{16}\.smali$""").matches(name))
        assertEquals(name, Baksmali.safeFallbackFileName("Landroid/os/FileUriExposedException;"))
        assertFalse(name.contains("xposed", ignoreCase = true))
    }

    @Test
    fun normalPathWritesDirectlyWithoutFallback() {
        val outRoot = tmp.newFolder("out-normal")
        val rootPath = outRoot.canonicalFile.toPath().normalize()
        val (written, stream) = Baksmali.openSmaliOutputStream(
            rawType = "Landroid/os/SampleClass;",
            outRoot = outRoot,
            rootPath = rootPath
        )
        stream.close()
        assertEquals("android/os/SampleClass.smali", written.relativeTo(outRoot).invariantSeparatorsPath)
    }

    @Test
    fun enoentOnFileNameFallsBackToHashedFileInSamePackageDir() {
        val outRoot = tmp.newFolder("out-file-enoent")
        val rootPath = outRoot.canonicalFile.toPath().normalize()
        val rawType = "Landroid/os/FileUriExposedException;"
        val expectedSafe = Baksmali.safeFallbackFileName(rawType)
        val (written, stream) = Baksmali.openSmaliOutputStream(
            rawType = rawType,
            outRoot = outRoot,
            rootPath = rootPath,
            openFile = { f ->
                if (f.name == "FileUriExposedException.smali") {
                    throw FileNotFoundException("${f.path}: open failed: ENOENT (No such file or directory)")
                }
                ByteArrayOutputStream()
            }
        )
        stream.close()
        assertEquals("android/os/$expectedSafe", written.relativeTo(outRoot).invariantSeparatorsPath)
    }

    @Test
    fun enoentOnParentDirFallsBackToEscapedDir() {
        val outRoot = tmp.newFolder("out-parent-enoent")
        val rootPath = outRoot.canonicalFile.toPath().normalize()
        val rawType = "Lde/robv/android/xposed/XposedBridge;"
        val expectedSafe = Baksmali.safeFallbackFileName(rawType)
        val (written, stream) = Baksmali.openSmaliOutputStream(
            rawType = rawType,
            outRoot = outRoot,
            rootPath = rootPath,
            openFile = { f ->
                if (f.invariantSeparatorsPath.contains("/xposed/")) {
                    throw FileNotFoundException("${f.path}: open failed: ENOENT (No such file or directory)")
                }
                ByteArrayOutputStream()
            }
        )
        stream.close()
        assertEquals("_escaped/$expectedSafe", written.relativeTo(outRoot).invariantSeparatorsPath)
    }

    @Test
    fun permissionAndDiskSpaceErrorsFailClosed() {
        val outRoot = tmp.newFolder("out-fail-closed")
        val rootPath = outRoot.canonicalFile.toPath().normalize()

        val eacces = runCatching {
            Baksmali.openSmaliOutputStream(
                rawType = "Landroid/os/FileUriExposedException;",
                outRoot = outRoot,
                rootPath = rootPath,
                openFile = { f ->
                    throw FileNotFoundException("${f.path}: open failed: EACCES (Permission denied)")
                }
            )
        }.exceptionOrNull()
        assertTrue(eacces is FileNotFoundException)
        assertTrue(eacces!!.message.orEmpty().contains("EACCES"))

        val enospc = runCatching {
            Baksmali.openSmaliOutputStream(
                rawType = "Landroid/os/FileUriExposedException;",
                outRoot = outRoot,
                rootPath = rootPath,
                openFile = { throw IOException("No space left on device") }
            )
        }.exceptionOrNull()
        assertTrue(enospc is IOException)
        assertTrue(enospc!!.message.orEmpty().contains("No space left"))
    }

    @Test
    fun hashedFallbackSmaliFilesAssembleBackIntoDexWithOriginalDescriptors() {
        val smaliRoot = tmp.newFolder("smali-roundtrip")
        val rootPath = smaliRoot.canonicalFile.toPath().normalize()

        val descriptors = listOf(
            "Landroid/os/FileUriExposedException;",
            "Landroid/os/strictmode/FileUriExposedViolation;"
        )
        for (desc in descriptors) {
            val (target, out) = Baksmali.openSmaliOutputStream(
                rawType = desc,
                outRoot = smaliRoot,
                rootPath = rootPath,
                openFile = { f ->
                    if (f.name.contains("xposed", ignoreCase = true)) {
                        throw FileNotFoundException("${f.path}: open failed: ENOENT (No such file or directory)")
                    }
                    FileOutputStream(f)
                }
            )
            out.bufferedWriter(Charsets.UTF_8).use { bw ->
                bw.write(
                    """
                    .class public $desc
                    .super Ljava/lang/RuntimeException;

                    .method public constructor <init>()V
                        .locals 0
                        invoke-direct {p0}, Ljava/lang/RuntimeException;-><init>()V
                        return-void
                    .end method
                    """.trimIndent() + "\n"
                )
            }
            assertTrue(target.name.startsWith("_cls_"))
        }

        val outDex = File(tmp.root, "roundtrip.dex")
        val size = Smali.assembleToFile(smaliRoot, DexIo.DEFAULT_DEX_VERSION, outDex)
        assertTrue(size > 0L)

        val loaded = DexIo.load(outDex)
        val types = loaded.dex.classes.map { it.type }.toSet()
        for (desc in descriptors) {
            assertTrue("Missing $desc in reassembled DEX: $types", desc in types)
        }
    }
}
