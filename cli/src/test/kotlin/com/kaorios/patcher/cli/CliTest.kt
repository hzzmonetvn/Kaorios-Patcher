package com.kaorios.patcher.cli

import com.kaorios.patcher.data.jar.JarDiagnostics
import com.kaorios.patcher.domain.actions.BackendBundle
import com.kaorios.patcher.domain.actions.SmaliEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class CliTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun extractPayloadContainsAll4AbisAndLfTemplates() {
        val out = tmp.newFolder("payload")
        val count = CliAssets.extractAllPayload(out)
        assertTrue(count >= 14)

        val dex = File(out, "classes.dex")
        assertTrue(dex.isFile && dex.length() > 1000L)
        val magic = ByteArray(4)
        dex.inputStream().use { it.read(magic) }
        assertEquals("dex\n", String(magic, Charsets.US_ASCII))

        fun elfMachine(rel: String): Int {
            val b = File(out, rel).readBytes()
            assertTrue(b.size >= 20 && b[0] == 0x7F.toByte() && b[1] == 'E'.code.toByte())
            return (b[18].toInt() and 0xFF) or ((b[19].toInt() and 0xFF) shl 8)
        }
        assertEquals(183, elfMachine("system/lib64/libkaoripif.so"))
        assertEquals(40, elfMachine("system/lib/libkaoripif.so"))
        assertEquals(62, elfMachine("kaoripif/x86_64/libkaoripif.so"))
        assertEquals(3, elfMachine("kaoripif/x86/libkaoripif.so"))

        val customize = File(out, "module-template/customize.sh").readBytes()
        assertEquals(0, customize.count { it == '\r'.code.toByte() })
        assertTrue(customize.toString(Charsets.UTF_8).contains("kaoripif/x86_64/libkaoripif.so"))
    }

    @Test
    fun writeModuleZipPacksAll4AbisAndAuthor() {
        val outDir = tmp.newFolder("mod")
        val fw = File(outDir, "framework.jar").apply { writeBytes(ByteArray(64) { 1 }) }
        val sv = File(outDir, "services.jar").apply { writeBytes(ByteArray(64) { 2 }) }
        val zip = File(outDir, "mod.zip")
        CliAssets.writeModuleZip(zip, listOf(fw, sv), PayloadMeta.OFFLINE_TAG)
        ZipFile(zip).use { zf ->
            assertTrue(zf.getEntry("system/framework/framework.jar") != null)
            assertTrue(zf.getEntry("system/framework/services.jar") != null)
            for (rel in CliAssets.NATIVE_LIB_RELATIVE_PATHS) {
                assertTrue("Missing $rel", zf.getEntry(rel) != null)
            }
            val prop = zf.getInputStream(zf.getEntry("module.prop")).readBytes().toString(Charsets.UTF_8)
            assertTrue(prop.contains("author=hzzmonetvn"))
        }
    }

    @Test
    fun fakeGAppsPatchVerifyAndIdempotence() {
        val stock = """
            .class public final Lcom/android/server/pm/ComputerEngine;
            .super Ljava/lang/Object;

            .method public generatePackageInfo(Lcom/android/server/pm/pkg/PackageStateInternal;JI)Landroid/content/pm/PackageInfo;
                .locals 1
                const/4 v0, 0x0
                return-object v0
            .end method
        """.trimIndent() + "\n"
        val patched = FakeGAppsPatch.patch(stock)
        FakeGAppsPatch.verify(patched)
        assertTrue(patched.contains("generatePackageInfo\$kaoriosOrig"))
        assertTrue(patched.contains("spoofFakeGAppsPackageInfo"))
        assertEquals(patched, FakeGAppsPatch.patch(patched))
    }

    @Test
    fun stripInvokeCustomEnforcesAndroid15Only() {
        val f = File(tmp.root, "Test.smali").apply {
            writeText(
                """
                .class public LTest;
                .super Ljava/lang/Object;
                .method public hashCode()I
                    .registers 2
                    invoke-custom {p0}, call_site_0("hashCode", (LTest;)I)@LTest;->bsm()Ljava/lang/Object;
                    move-result v0
                    return v0
                .end method
                """.trimIndent() + "\n"
            )
        }
        for (bad in listOf(13, 14, 16, 17)) {
            val err = runCatching { CliRunner.stripInvokeCustomStandalone(bad, f) }.exceptionOrNull()
            assertTrue("Expected reject for Android $bad", err is IllegalArgumentException)
        }
        val modified = CliRunner.stripInvokeCustomStandalone(15, f)
        assertEquals(1, modified)
        assertFalse(f.readText(Charsets.UTF_8).contains("invoke-custom"))
    }

    @Test
    fun mimeValidationRejectsMissingOrBrokenEntry() {
        val info = JarDiagnostics.JarInspection(
            label = "fw",
            fileName = "framework.jar",
            sizeBytes = 100L,
            sha256 = "abc",
            totalEntries = 1,
            dexEntries = emptyList(),
            soEntries = emptyList(),
            otherEntries = emptyList(),
            mimeEntries = listOf(
                JarDiagnostics.MimeResourceReport(
                    name = "res/debian.mime.types",
                    method = 0,
                    size = 10L,
                    dataOffset = 40L,
                    readBytes = 0L,
                    error = "EOFException"
                )
            )
        )
        val err = runCatching {
            CliAssets.validateMimeResources(info, mapOf("res/debian.mime.types" to 10L))
        }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun clearInvokeCustomLeavesNormalMethodsUntouched() {
        val f = File(tmp.root, "Plain.smali").apply {
            writeText(
                """
                .class public LPlain;
                .super Ljava/lang/Object;
                .method public hashCode()I
                    .registers 1
                    const/4 v0, 0x7
                    return v0
                .end method
                """.trimIndent() + "\n"
            )
        }
        val slice = SmaliEngine.extractMethod(f, "hashCode()I")!!
        assertFalse(CliRunner.clearInvokeCustomMethod(SmaliEngine.toMutable(slice)))
    }

    @Test
    fun writeModuleZipAppliesPartialBackendOverride() {
        val customArm64 = ByteArray(96) { 0x5A }.apply {
            this[0] = 0x7F.toByte()
            this[1] = 'E'.code.toByte()
            this[2] = 'L'.code.toByte()
            this[3] = 'F'.code.toByte()
            this[18] = 183.toByte()
            this[19] = 0
        }
        val backendZip = File(tmp.root, "backend-override.zip")
        ZipOutputStream(FileOutputStream(backendZip)).use { zos ->
            zos.putNextEntry(ZipEntry("system/lib64/libkaoripif.so"))
            zos.write(customArm64)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("backend.properties"))
            zos.write("version=2.0.6.5-gdeadbee\ncommit=deadbee\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val extracted = BackendBundle.inspectAndExtract(backendZip, File(tmp.root, "backend-extracted"))
        val tag = BackendBundle.resolveEffectiveTag(extracted.metadata, PayloadMeta.OFFLINE_TAG)
        assertEquals("v2.0.6.5-gdeadbee", tag)

        val outDir = tmp.newFolder("mod-override")
        val fw = File(outDir, "framework.jar").apply { writeBytes(ByteArray(64) { 1 }) }
        val sv = File(outDir, "services.jar").apply { writeBytes(ByteArray(64) { 2 }) }
        val zip = File(outDir, "mod.zip")
        CliAssets.writeModuleZip(
            outZip = zip,
            newJars = listOf(fw, sv),
            tag = tag,
            readNativeLibAsset = { rel ->
                extracted.nativeLibs[rel]?.readBytes() ?: CliAssets.readResource("kaorios-payload/$rel")
            }
        )

        val embeddedArm32 = CliAssets.readResource("kaorios-payload/system/lib/libkaoripif.so")
        ZipFile(zip).use { zf ->
            assertArrayEquals(customArm64, zf.getInputStream(zf.getEntry("system/lib64/libkaoripif.so")).readBytes())
            assertArrayEquals(embeddedArm32, zf.getInputStream(zf.getEntry("system/lib/libkaoripif.so")).readBytes())
            val prop = zf.getInputStream(zf.getEntry("module.prop")).readBytes().toString(Charsets.UTF_8)
            assertTrue("Expected custom version in module.prop, got: $prop", prop.contains("version=2.0.6.5"))
        }
    }
}
