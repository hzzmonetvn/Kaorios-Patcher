package com.kaorios.patcher.cli

import com.kaorios.patcher.data.dex.Baksmali
import com.kaorios.patcher.data.dex.DexIo
import com.kaorios.patcher.data.dex.Smali
import com.kaorios.patcher.data.jar.JarDiagnostics
import com.kaorios.patcher.domain.actions.BackendBundle
import com.kaorios.patcher.domain.actions.SmaliEngine
import com.kaorios.patcher.domain.actions.smali.TargetPatcher
import com.kaorios.patcher.domain.actions.smali.TargetStatus
import com.kaorios.patcher.domain.actions.smali.TreeVerifier
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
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
        val boothashSh = File(out, "module-template/boothash.sh").readBytes()
        assertEquals(0, boothashSh.count { it == '\r'.code.toByte() })
        assertTrue(boothashSh.toString(Charsets.UTF_8).contains("BootHashExtractor"))
        val boothashDex = File(out, "module-template/boothash.dex").readBytes()
        assertTrue(boothashDex.size > 500)
        assertEquals("dex\n", String(boothashDex.copyOfRange(0, 4), Charsets.US_ASCII))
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
            assertTrue(zf.getEntry("boothash.sh") != null)
            assertTrue(zf.getEntry("boothash.dex") != null)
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

    @Test
    fun smaliDexBaksmaliRoundTripPassesTargetPatcherRepatch() {
        val a11yStock = """
            .class public Lcom/android/server/accessibility/AccessibilityManagerService;
            .super Ljava/lang/Object;

            .method public addClient(Landroid/view/accessibility/IAccessibilityManagerClient;I)J
                .locals 15
                iget-object v2, p0, Lcom/android/server/accessibility/AccessibilityManagerService;->mLock:Ljava/lang/Object;
                monitor-enter v2
                :try_start_0
                const-wide/16 v0, 0x1
                monitor-exit v2
                :try_end_0
                .catchall {:try_start_0 .. :try_end_0} :catchall_0
                return-wide v0
                :catchall_0
                move-exception v0
                monitor-exit v2
                throw v0
            .end method

            .method public getEnabledAccessibilityServiceList(II)Ljava/util/List;
                .locals 2
                invoke-static {}, Ljava/util/Collections;->emptyList()Ljava/util/List;
                move-result-object v0
                return-object v0
            .end method
        """.trimIndent() + "\n"

        val a11yPatchedFirst = TargetPatcher.apply("AccessibilityManagerService.smali", a11yStock)
        assertEquals("a11y first patch failed: ${a11yPatchedFirst.error}", TargetStatus.PATCHED, a11yPatchedFirst.status)

        val systemServerLegacy = """
            .class public final Lcom/android/server/SystemServer;
            .super Ljava/lang/Object;

            .method public run()V
                .locals 1
                const/4 v0, 0x0
                invoke-static {}, Landroid/security/kaorios/KaoriosHook;->initSystemServer()V
                if-nez v0, :cond_loop
                return-void
                :cond_loop
                invoke-static {}, Landroid/os/Looper;->loop()V
                return-void
            .end method
        """.trimIndent() + "\n"

        val nvcLegacyBool = """
            .class public Landroid/provider/Settings${'$'}NameValueCache;
            .super Ljava/lang/Object;

            .method public getStringForUser(Landroid/content/ContentResolver;Ljava/lang/String;I)Ljava/lang/String;
                .locals 2
                invoke-static {p1, p2, p3}, Landroid/security/kaorios/KaoriosHook;->shouldHideDevStatusFromNameValueCache(Landroid/content/ContentResolver;Ljava/lang/String;I)Z
                move-result v0
                if-eqz v0, :cond_stock
                const-string v0, "0"
                return-object v0
                :cond_stock
                const-string v0, "ok"
                return-object v0
            .end method
        """.trimIndent() + "\n"

        var rtSeq = 0
        fun roundTrip(relPath: String, smaliContent: String): String {
            val tag = "${++rtSeq}_${relPath.hashCode().toUInt().toString(16)}"
            val srcDir = tmp.newFolder("rt_src_$tag")
            val srcFile = File(srcDir, relPath).apply { parentFile?.mkdirs(); writeText(smaliContent, Charsets.UTF_8) }
            assertTrue(srcFile.isFile)
            val dexFile = File(tmp.root, "rt_$tag.dex")
            Smali.assembleToFile(srcDir, DexIo.DEFAULT_DEX_VERSION, dexFile)
            val outDir = tmp.newFolder("rt_out_$tag")
            val loaded = DexIo.load(dexFile)
            runBlocking { Baksmali.decompile(loaded, outDir) }
            return File(outDir, relPath).readText(Charsets.UTF_8)
        }

        // 1) Already-patched AccessibilityManagerService round-tripped through baksmali must stay ALREADY_PATCHED.
        val a11yRoundTripped = roundTrip(
            "com/android/server/accessibility/AccessibilityManagerService.smali",
            a11yPatchedFirst.content
        )
        val a11yRepatch = TargetPatcher.apply("AccessibilityManagerService.smali", a11yRoundTripped)
        assertEquals("a11y repatch after baksmali failed: ${a11yRepatch.error}", TargetStatus.ALREADY_PATCHED, a11yRepatch.status)

        // 2) Legacy misplaced SystemServer.initSystemServer() round-tripped through baksmali must relocate cleanly.
        val ssRoundTripped = roundTrip("com/android/server/SystemServer.smali", systemServerLegacy)
        val ssUpgraded = TargetPatcher.apply("SystemServer.smali", ssRoundTripped)
        assertEquals("SystemServer upgrade failed: ${ssUpgraded.error}", TargetStatus.PATCHED, ssUpgraded.status)
        val ssAgain = roundTrip("com/android/server/SystemServer.smali", ssUpgraded.content)
        val ssIdem = TargetPatcher.apply("SystemServer.smali", ssAgain)
        assertEquals("SystemServer repatch failed: ${ssIdem.error}", TargetStatus.ALREADY_PATCHED, ssIdem.status)

        // 3) Legacy boolean NameValueCache round-tripped through baksmali must upgrade to String hook.
        val nvcRoundTripped = roundTrip("android/provider/Settings\$NameValueCache.smali", nvcLegacyBool)
        val nvcUpgraded = TargetPatcher.apply("Settings\$NameValueCache.smali", nvcRoundTripped)
        assertEquals("NameValueCache upgrade failed: ${nvcUpgraded.error}", TargetStatus.PATCHED, nvcUpgraded.status)
        val nvcAgain = roundTrip("android/provider/Settings\$NameValueCache.smali", nvcUpgraded.content)
        val nvcIdem = TargetPatcher.apply("Settings\$NameValueCache.smali", nvcAgain)
        assertEquals("NameValueCache repatch failed: ${nvcIdem.error}", TargetStatus.ALREADY_PATCHED, nvcIdem.status)
    }

    @Test
    fun payloadMetaMatches6d974b6AndPassesTreeVerifier() {
        assertEquals("v2.0.6.4-g6d974b6", PayloadMeta.OFFLINE_TAG)
        assertEquals("6d974b6", PayloadMeta.OFFLINE_FRAMEWORK_COMMIT)
        val extracted = tmp.newFolder("payload-verify")
        CliAssets.extractAllPayload(extracted)
        val dex = File(extracted, "classes.dex")
        val smaliOut = tmp.newFolder("payload-smali")
        val loaded = DexIo.load(dex)
        runBlocking { Baksmali.decompile(loaded, smaliOut) }
        TreeVerifier.verifyPayload(smaliOut)
    }

    @Test
    fun writeModuleZipBundlesValidToolboxApkAndRejectsInvalidApk() {
        val outDir = tmp.newFolder("mod-apk")
        val fw = File(outDir, "framework.jar").apply { writeBytes(ByteArray(64) { 1 }) }
        val sv = File(outDir, "services.jar").apply { writeBytes(ByteArray(64) { 2 }) }
        val validApk = File(outDir, "KaoriosToolbox.apk")
        ZipOutputStream(FileOutputStream(validApk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write("manifest".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val zip = File(outDir, "mod-with-apk.zip")
        CliAssets.writeModuleZip(zip, listOf(fw, sv), PayloadMeta.OFFLINE_TAG, toolboxApkFile = validApk)
        ZipFile(zip).use { zf ->
            val entry = zf.getEntry(CliAssets.TOOLBOX_APK_MODULE_ENTRY)
            assertTrue("Expected bundled Toolbox APK", entry != null)
            assertArrayEquals(validApk.readBytes(), zf.getInputStream(entry).readBytes())
        }

        val badApk = File(outDir, "bad.apk").apply { writeBytes("not-a-zip".toByteArray(Charsets.UTF_8)) }
        val err = runCatching {
            CliAssets.writeModuleZip(File(outDir, "fail.zip"), listOf(fw, sv), PayloadMeta.OFFLINE_TAG, toolboxApkFile = badApk)
        }.exceptionOrNull()
        assertTrue("Expected IllegalArgumentException for invalid APK", err is IllegalArgumentException)
    }

    @Test
    fun inspectAndJsonOutputsAreValid() {
        val vJson = JsonParser.parseString(CliRunner.formatVersionJson()).asJsonObject
        assertEquals("v2.0.6.4-g6d974b6", vJson.get("payloadTag").asString)
        assertEquals("6d974b6", vJson.get("frameworkCommit").asString)

        val pJson = JsonParser.parseString(CliRunner.inspectPayload(json = true)).asJsonObject
        assertEquals("payload", pJson.get("kind").asString)
        assertEquals(5, pJson.getAsJsonArray("files").size())

        val dexOut = tmp.newFolder("inspect-dex")
        CliAssets.extractResourceToFile(CliAssets.DEX_RESOURCE, File(dexOut, "classes.dex"))
        val fwJar = File(tmp.root, "fw-inspect.jar")
        ZipOutputStream(FileOutputStream(fwJar)).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(File(dexOut, "classes.dex").readBytes())
            zos.closeEntry()
        }
        val jJson = JsonParser.parseString(CliRunner.inspectFramework(fwJar, null, json = true)).asJsonObject
        assertEquals("jars", jJson.get("kind").asString)
        assertTrue(jJson.getAsJsonObject("framework").get("hasKaoriosHook").asBoolean)

        val (ok, verifyJsonText) = CliRunner.runVerify(fwJar, null, json = true)
        assertTrue(ok)
        assertTrue(JsonParser.parseString(verifyJsonText).asJsonObject.get("ok").asBoolean)

        val backendZip = File(tmp.root, "backend-inspect.zip")
        ZipOutputStream(FileOutputStream(backendZip)).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(File(dexOut, "classes.dex").readBytes())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("backend.properties"))
            zos.write("version=2.0.6.4-g6d974b6\ncommit=6d974b6\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val bJson = JsonParser.parseString(CliRunner.inspectBackend(backendZip, json = true)).asJsonObject
        assertEquals("backend", bJson.get("kind").asString)
        assertTrue(bJson.get("hasDex").asBoolean)
        assertEquals("6d974b6", bJson.get("commit").asString)
    }

    @Test
    fun baksmaliPreservesCaseCollidingClassesAcrossRoundTrip() {
        val seedDir = tmp.newFolder("case-seed")
        val upper = "Landroid/media/AudioAttributes;"
        val lower = "Landroid/media/Audioattributes;"
        File(seedDir, "upper.smali").writeText(
            """
            .class public final $upper
            .super Ljava/lang/Object;
            .method public constructor <init>()V
                .locals 0
                invoke-direct {p0}, Ljava/lang/Object;-><init>()V
                return-void
            .end method
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )
        File(seedDir, "lower.smali").writeText(
            """
            .class public final $lower
            .super Ljava/lang/Object;
            .method public constructor <init>()V
                .locals 0
                invoke-direct {p0}, Ljava/lang/Object;-><init>()V
                return-void
            .end method
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )

        val initialDex = File(tmp.root, "case-initial.dex")
        Smali.assembleToFile(seedDir, DexIo.DEFAULT_DEX_VERSION, initialDex)

        val decompDir = tmp.newFolder("case-decomp")
        val count = runBlocking { Baksmali.decompile(DexIo.load(initialDex), decompDir) }
        assertEquals(2, count)

        val upperFile = File(decompDir, "android/media/AudioAttributes.smali")
        assertTrue("Canonical uppercase class must keep its normal filename", upperFile.isFile)
        assertTrue(upperFile.readText(Charsets.UTF_8).contains(upper))

        val fallbackFile = File(decompDir, "android/media/${Baksmali.safeFallbackFileName(lower)}")
        assertTrue("Colliding lowercase class must be routed to hashed fallback", fallbackFile.isFile)
        assertTrue(fallbackFile.readText(Charsets.UTF_8).contains(lower))

        val rebuiltDex = File(tmp.root, "case-rebuilt.dex")
        Smali.assembleToFile(decompDir, DexIo.DEFAULT_DEX_VERSION, rebuiltDex)
        val types = DexIo.load(rebuiltDex).dex.classes.map { it.type }.toSet()
        assertEquals(setOf(upper, lower), types)
    }
}
