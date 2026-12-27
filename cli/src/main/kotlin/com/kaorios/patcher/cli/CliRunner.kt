package com.kaorios.patcher.cli

import com.kaorios.patcher.data.dex.Baksmali
import com.kaorios.patcher.data.dex.DexIo
import com.kaorios.patcher.data.dex.DexRedivision
import com.kaorios.patcher.data.dex.Smali
import com.kaorios.patcher.data.jar.JarArchiver
import com.kaorios.patcher.data.jar.JarDiagnostics
import com.kaorios.patcher.data.log.LogSink
import com.kaorios.patcher.data.workspace.DexEditedStore
import com.kaorios.patcher.domain.actions.ActionScript
import com.kaorios.patcher.domain.actions.AutoPatchPlan
import com.kaorios.patcher.domain.actions.BackendBundle
import com.kaorios.patcher.domain.actions.ClassesCleanup
import com.kaorios.patcher.domain.actions.PatchMode
import com.kaorios.patcher.domain.actions.ScriptOp
import com.kaorios.patcher.domain.actions.SmaliEngine
import com.kaorios.patcher.domain.actions.scripts.DisableSecureFlagScript
import com.kaorios.patcher.domain.actions.scripts.HideAppScript
import com.kaorios.patcher.domain.actions.scripts.HideDevOptionsScript
import com.kaorios.patcher.domain.actions.scripts.RemoveBuildFlagScript
import com.kaorios.patcher.domain.actions.scripts.SpoofInstalledSourceScript
import com.kaorios.patcher.domain.actions.smali.PayloadAbiVerifier
import com.kaorios.patcher.domain.actions.smali.TargetPatcher
import com.kaorios.patcher.domain.actions.smali.TargetStatus
import com.kaorios.patcher.domain.actions.smali.TreeVerifier
import com.kaorios.patcher.domain.model.DexEditedEntry
import com.kaorios.patcher.util.FileIo
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PatchOptions(
    val frameworkJar: File,
    val servicesJar: File,
    val androidVersionOrSdk: Int,
    val outDir: File,
    val buildModule: Boolean = false,
    val toolboxApk: File? = null,
    val backendZip: File? = null,
    val moduleTag: String? = null,
    val hideDev: Boolean = true,
    val hideApp: Boolean = true,
    val spoofInstaller: Boolean = true,
    val disableSecureFlag: Boolean = false,
    val forceRemoveHooks: Boolean = false,
    val enableDexRedivision: Boolean = false,
    val redivisionLimit: Int = 60_000,
    val keepWork: Boolean = false
)

/** Pure-JVM runner for the Kaorios-Patcher CLI matching :app snapshot/commit/rollback semantics. */
object CliRunner {
    private val FORBIDDEN_FOLDERS = setOf("kaorios", "kousei")
    private val REQUIRED_KEYSTORE2_TARGETS = listOf("KeyStoreSecurityLevel.smali", "KeyStore2.smali")
    private val NTMANAGER_INIT_VOID_HOOK_RE = Regex(
        """^\s*invoke-static(?:/range)?\s+\{[^}]*\},\s*Landroid/security/ntmanager/(?:NTHooks;->initContext|NexAlloyRuntime;->initBeforeApplication|PifEarlyInit;->init)\(Landroid/content/Context;\)V\s*$"""
    )

    private val REMOVE_INVOKE_CUSTOM_CLASSES = listOf(
        "Landroid/hardware/input/KeyboardLayoutPreviewDrawable\$GlyphDrawable;",
        "Landroid/hardware/input/PhysicalKeyLayout\$EnterKey;",
        "Landroid/hardware/input/PhysicalKeyLayout\$LayoutKey;",
        "Landroid/media/MediaRouter2\$InstanceInvalidatedCallbackRecord;",
        "Landroid/media/MediaRouter2\$PackageNameUserHandlePair;",
        "Lcom/android/server/BinaryTransparencyService\$Digest;",
        "Lcom/android/server/inputmethod/AdditionalSubtypeMapRepository\$WriteTask;",
        "Lcom/android/server/policy/PhoneWindowManager\$SwitchKeyboardLayoutMessageObject;",
        "Lcom/android/server/policy/SingleKeyGestureDetector\$MessageObject;"
    )
    private val INVOKE_CUSTOM_METHODS = listOf(
        "equals(Ljava/lang/Object;)Z",
        "hashCode()I",
        "toString()Ljava/lang/String;"
    )

    private val toolbox206Script = object : ActionScript {
        override val id = "kaoriostoolbox_206"
        override val displayName = "KaoriosToolbox 2.0.6+ (Offline)"
        override val workingDirName = "kaoriostoolbox_206"
        override val operations: List<ScriptOp> = listOf(
            hookOp("framework/ActivityThread", "ActivityThread.smali"),
            hookOp("services/ComputerEngine", "ComputerEngine.smali"),
            hookOp("services/SystemServer", "SystemServer.smali"),
            hookOp("services/AppsFilterBase", "AppsFilterBase.smali"),
            hookOp("services/AccessibilityManagerService", "AccessibilityManagerService.smali"),
            hookOp("framework/Instrumentation", "Instrumentation.smali"),
            hookOp("framework/ApplicationPackageManager", "ApplicationPackageManager.smali"),
            hookOp("framework/Settings\$NameValueCache", "Settings\$NameValueCache.smali"),
            hookOp("framework/KeyStoreSecurityLevel", "KeyStoreSecurityLevel.smali"),
            hookOp("framework/KeyStore2", "KeyStore2.smali"),
            hookOp("framework/ContentProvider\$Transport", "ContentProvider\$Transport.smali"),
            hookOp("framework/AndroidKeyStoreSpi", "AndroidKeyStoreSpi.smali"),
            hookOp("framework/AndroidKeyStoreKeyPairGeneratorSpi", "AndroidKeyStoreKeyPairGeneratorSpi.smali")
        )
    }

    private fun hookOp(key: String, filename: String): ScriptOp {
        val owner = TargetPatcher.TARGETS.getValue(filename)
        return ScriptOp(
            key = key,
            classDescriptor = owner,
            methodSignature = "",
            checkBannedWords = false,
            optional = true,
            patchMode = PatchMode.ORIGINAL,
            fileTransform = { content ->
                val result = TargetPatcher.apply(filename, content, update = false)
                when (result.status) {
                    TargetStatus.PATCHED, TargetStatus.ALREADY_PATCHED -> result.content
                    TargetStatus.NOT_TARGET -> error("$filename is not in the patch target list")
                    else -> error("$filename: ${result.status} — ${result.error}")
                }
            }
        )
    }

    private val removeHooksScript = object : ActionScript {
        override val id = "remove_hooks"
        override val displayName = "Remove Aosp/Custom rom Hooks"
        override val workingDirName = "remove_hooks"
        override val operations: List<ScriptOp> = listOf(
            ScriptOp(
                key = "framework/AndroidKeyStoreSpi.engineGetCertificateChain#headHook",
                classDescriptor = "Landroid/security/keystore2/AndroidKeyStoreSpi;",
                methodSignature = "engineGetCertificateChain(Ljava/lang/String;)[Ljava/security/cert/Certificate;",
                checkBannedWords = false,
                optional = true
            ) { m ->
                val beforeIdx = m.body.indexOfFirst {
                    "Landroid/security/keystore2/AndroidKeyStoreSpi;->getKeyMetadata(Ljava/lang/String;)Landroid/system/keystore2/KeyEntryResponse;" in it
                }
                SmaliEngine.removeRecognizedHooksInRange(m, 0, if (beforeIdx >= 0) beforeIdx else m.body.size)
            },
            ScriptOp(
                key = "framework/AndroidKeyStoreSpi.engineGetCertificateChain#tailHook",
                classDescriptor = "Landroid/security/keystore2/AndroidKeyStoreSpi;",
                methodSignature = "engineGetCertificateChain(Ljava/lang/String;)[Ljava/security/cert/Certificate;",
                checkBannedWords = false,
                optional = true
            ) { m -> SmaliEngine.removeHookBetweenCertificateChainAputAndReturn(m) },
            ScriptOp(
                key = "framework/KeyStore2.getKeyEntry#headHook",
                classDescriptor = "Landroid/security/KeyStore2;",
                methodSignature = "getKeyEntry(Landroid/system/keystore2/KeyDescriptor;)Landroid/system/keystore2/KeyEntryResponse;",
                checkBannedWords = false,
                optional = true
            ) { m ->
                val beforeIdx = m.body.indexOfFirst {
                    "new-instance" in it && "Landroid/security/KeyStore2\$\$ExternalSyntheticLambda" in it
                }
                SmaliEngine.removeRecognizedHooksInRange(m, 0, if (beforeIdx >= 0) beforeIdx else m.body.size)
            },
            ScriptOp(
                key = "framework/KeyStore2.getKeyEntry#tailHook",
                classDescriptor = "Landroid/security/KeyStore2;",
                methodSignature = "getKeyEntry(Landroid/system/keystore2/KeyDescriptor;)Landroid/system/keystore2/KeyEntryResponse;",
                checkBannedWords = false,
                optional = true
            ) { m ->
                val checkCastIdx = m.body.indexOfLast {
                    Regex("""^\s*check-cast\s+[vp]\d+,\s*Landroid/system/keystore2/KeyEntryResponse;\s*$""").matches(it)
                }
                if (checkCastIdx < 0) return@ScriptOp
                val retIdx = m.body.indexOfLast { Regex("""^\s*return-object\s+[vp]\d+\s*$""").matches(it) }
                if (retIdx > checkCastIdx + 1) {
                    SmaliEngine.removeRecognizedHooksInRange(m, checkCastIdx + 1, retIdx)
                }
            },
            ScriptOp(
                key = "framework/ApplicationPackageManager.hasSystemFeature_string",
                classDescriptor = "Landroid/app/ApplicationPackageManager;",
                methodSignature = "hasSystemFeature(Ljava/lang/String;)Z",
                checkBannedWords = false,
                optional = true
            ) { m ->
                if (SmaliEngine.bodyContainsKaorios(m)) SmaliEngine.replaceBodyWithHasSystemFeatureWrapper(m)
            },
            ScriptOp(
                key = "framework/ApplicationPackageManager.hasSystemFeature_string_int",
                classDescriptor = "Landroid/app/ApplicationPackageManager;",
                methodSignature = "hasSystemFeature(Ljava/lang/String;I)Z",
                checkBannedWords = false,
                optional = true
            ) { m ->
                if (SmaliEngine.bodyContainsKaorios(m)) SmaliEngine.removeKaoriFeatureOverridesBlock(m)
            },
            ScriptOp(
                key = "framework/Instrumentation.newApplication_ClassContext#KaoriProps",
                classDescriptor = "Landroid/app/Instrumentation;",
                methodSignature = "newApplication(Ljava/lang/Class;Landroid/content/Context;)Landroid/app/Application;",
                checkBannedWords = false,
                optional = true
            ) { m -> SmaliEngine.removeKaoriPropsInvokeLines(m) },
            ScriptOp(
                key = "framework/Instrumentation.newApplication_LoaderStringContext#KaoriProps",
                classDescriptor = "Landroid/app/Instrumentation;",
                methodSignature = "newApplication(Ljava/lang/ClassLoader;Ljava/lang/String;Landroid/content/Context;)Landroid/app/Application;",
                checkBannedWords = false,
                optional = true
            ) { m -> SmaliEngine.removeKaoriPropsInvokeLines(m) },
            ScriptOp(
                key = "framework/Instrumentation.newApplication_ClassContext#ntmanager",
                classDescriptor = "Landroid/app/Instrumentation;",
                methodSignature = "newApplication(Ljava/lang/Class;Landroid/content/Context;)Landroid/app/Application;",
                checkBannedWords = false,
                optional = true
            ) { m -> SmaliEngine.removeRecognizedHooksInRange(m, hookInvokeRe = NTMANAGER_INIT_VOID_HOOK_RE) },
            ScriptOp(
                key = "framework/Instrumentation.newApplication_LoaderStringContext#ntmanager",
                classDescriptor = "Landroid/app/Instrumentation;",
                methodSignature = "newApplication(Ljava/lang/ClassLoader;Ljava/lang/String;Landroid/content/Context;)Landroid/app/Application;",
                checkBannedWords = false,
                optional = true
            ) { m -> SmaliEngine.removeRecognizedHooksInRange(m, hookInvokeRe = NTMANAGER_INIT_VOID_HOOK_RE) }
        )
    }

    private val removeInvokeCustomScript = object : ActionScript {
        override val id = "remove_invoke_custom"
        override val displayName = "Remove invoke-custom (A15)"
        override val workingDirName = "remove_invoke_custom"
        override val operations: List<ScriptOp> = buildList {
            for (desc in REMOVE_INVOKE_CUSTOM_CLASSES) {
                for (sig in INVOKE_CUSTOM_METHODS) {
                    add(
                        ScriptOp(
                            key = "${desc.removeSuffix(";").replace('/', '.')}.$sig",
                            classDescriptor = desc,
                            methodSignature = sig,
                            checkBannedWords = true,
                            optional = true
                        ) { m -> clearInvokeCustomMethod(m) }
                    )
                }
            }
        }
    }

    fun clearInvokeCustomMethod(method: SmaliEngine.MutableMethod): Boolean {
        if (method.body.none { it.trim().startsWith("invoke-custom") }) return false
        val sig = SmaliEngine.methodSignature(method.header)
        val newBody = when {
            sig.startsWith("equals") -> listOf("    .registers 2", "", "    const/4 v0, 0x0", "", "    return v0")
            sig.startsWith("hashCode") -> listOf("    .registers 1", "", "    const/4 v0, 0x0", "", "    return v0")
            sig.startsWith("toString") -> listOf("    .registers 1", "", "    const/4 v0, 0x0", "", "    return-object v0")
            else -> return false
        }
        method.body.clear()
        method.body.addAll(newBody)
        return true
    }

    /** Android 15-only (`androidVersion == 15` / `sdkInt == 35`). */
    fun stripInvokeCustomStandalone(androidVersionOrSdk: Int, target: File): Int {
        val sdkInt = AutoPatchPlan.normalizeAndroidVersionToSdk(androidVersionOrSdk)
        require(sdkInt == 35) {
            "strip-invoke-custom applies strictly to Android 15 (SDK 35), got android/sdk=$androidVersionOrSdk (sdk=$sdkInt)"
        }
        require(target.exists()) { "Target path does not exist: ${target.absolutePath}" }
        val files = if (target.isFile) listOf(target) else {
            target.walkTopDown().filter { it.isFile && it.name.endsWith(".smali", ignoreCase = true) }.toList()
        }
        var modifiedFiles = 0
        for (file in files) {
            var changed = false
            for (sig in INVOKE_CUSTOM_METHODS) {
                val slice = SmaliEngine.extractMethod(file, sig) ?: continue
                val mut = SmaliEngine.toMutable(slice)
                if (clearInvokeCustomMethod(mut)) {
                    SmaliEngine.writeMethodBack(slice, mut)
                    changed = true
                }
            }
            if (changed) {
                modifiedFiles++
            }
        }
        return modifiedFiles
    }

    internal fun jsonEscape(value: String): String = buildString(value.length + 4) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch.code < 0x20) {
                    append("\\u")
                    append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    append(ch)
                }
            }
        }
    }

    private fun jsonStr(value: String): String = "\"${jsonEscape(value)}\""

    private fun jsonInspectionObject(info: JarDiagnostics.JarInspection): String = buildString {
        append('{')
        append("\"fileName\":").append(jsonStr(info.fileName))
        append(",\"sizeBytes\":").append(info.sizeBytes)
        append(",\"sha256\":").append(jsonStr(info.sha256))
        append(",\"totalEntries\":").append(info.totalEntries)
        append(",\"zipError\":").append(info.zipError?.let(::jsonStr) ?: "null")
        val markers = info.dexEntries.flatMap { it.markers }.distinct().sorted()
        val unaligned4B = info.dexEntries.count { it.dataOffset >= 0 && it.mod4 != 0 }
        val mimeErrors = info.mimeEntries.count { it.error != null }
        append(",\"dexCount\":").append(info.dexEntries.size)
        append(",\"unaligned4B\":").append(unaligned4B)
        append(",\"mimeCount\":").append(info.mimeEntries.size)
        append(",\"mimeErrors\":").append(mimeErrors)
        append(",\"hasKaoriosHook\":").append("KaoriosHook" in markers)
        append(",\"markers\":[")
        markers.forEachIndexed { idx, m ->
            if (idx > 0) append(',')
            append(jsonStr(m))
        }
        append("],\"dexEntries\":[")
        info.dexEntries.forEachIndexed { idx, d ->
            if (idx > 0) append(',')
            append('{')
            append("\"name\":").append(jsonStr(d.name))
            append(",\"version\":").append(jsonStr(d.dexVersion))
            append(",\"size\":").append(d.size)
            append(",\"dataOffset\":").append(d.dataOffset)
            append(",\"mod4\":").append(d.mod4)
            append(",\"classes\":").append(d.classCount)
            append(",\"methods\":").append(d.methodCount)
            append(",\"fields\":").append(d.fieldCount)
            append('}')
        }
        append("]}")
    }

    fun formatVersionJson(): String = buildString {
        append('{')
        append("\"name\":\"kaorios-patcher\"")
        append(",\"payloadTag\":").append(jsonStr(PayloadMeta.OFFLINE_TAG))
        append(",\"frameworkCommit\":").append(jsonStr(PayloadMeta.OFFLINE_FRAMEWORK_COMMIT))
        append('}')
    }

    fun inspectPayload(json: Boolean): String {
        val files = CliAssets.inspectEmbeddedPayload()
        return if (json) {
            buildString {
                append('{')
                append("\"kind\":\"payload\"")
                append(",\"payloadTag\":").append(jsonStr(PayloadMeta.OFFLINE_TAG))
                append(",\"frameworkCommit\":").append(jsonStr(PayloadMeta.OFFLINE_FRAMEWORK_COMMIT))
                append(",\"files\":[")
                files.forEachIndexed { idx, f ->
                    if (idx > 0) append(',')
                    append('{')
                    append("\"path\":").append(jsonStr(f.path))
                    append(",\"kind\":").append(jsonStr(f.kind))
                    append(",\"detail\":").append(jsonStr(f.detail))
                    append(",\"sizeBytes\":").append(f.sizeBytes)
                    append(",\"sha256\":").append(jsonStr(f.sha256))
                    append('}')
                }
                append("]}")
            }
        } else {
            buildString {
                appendLine("Embedded payload: ${PayloadMeta.OFFLINE_TAG} (fw=${PayloadMeta.OFFLINE_FRAMEWORK_COMMIT})")
                for (f in files) {
                    appendLine("  ${f.path}  ${f.sizeBytes} B  ${f.detail}  sha256=${f.sha256}")
                }
            }.trimEnd()
        }
    }

    fun inspectBackend(zipFile: File, json: Boolean): String {
        require(zipFile.isFile) { "Backend ZIP not found: ${zipFile.absolutePath}" }
        val tmpDir = Files.createTempDirectory("kaorios-cli-inspect-").toFile()
        try {
            val extracted = BackendBundle.inspectAndExtract(zipFile, tmpDir, zipFile.name)
            val meta = extracted.metadata
            val effectiveTag = BackendBundle.resolveEffectiveTag(meta, PayloadMeta.OFFLINE_TAG)
            val dexHash = extracted.dexFile?.let(CliAssets::sha256Hex)
            val dexSize = extracted.dexFile?.length() ?: 0L
            return if (json) {
                buildString {
                    append('{')
                    append("\"kind\":\"backend\"")
                    append(",\"fileName\":").append(jsonStr(zipFile.name))
                    append(",\"sizeBytes\":").append(zipFile.length())
                    append(",\"sha256\":").append(jsonStr(CliAssets.sha256Hex(zipFile)))
                    append(",\"effectiveTag\":").append(jsonStr(effectiveTag))
                    append(",\"version\":").append(meta.version?.let(::jsonStr) ?: "null")
                    append(",\"commit\":").append(meta.commit?.let(::jsonStr) ?: "null")
                    append(",\"hasDex\":").append(meta.hasDex)
                    append(",\"dexSizeBytes\":").append(dexSize)
                    append(",\"dexSha256\":").append(dexHash?.let(::jsonStr) ?: "null")
                    append(",\"nativeAbis\":[")
                    meta.nativeAbis.forEachIndexed { idx, abi ->
                        if (idx > 0) append(',')
                        append(jsonStr(abi))
                    }
                    append("]}")
                }
            } else {
                buildString {
                    appendLine("Backend ZIP: ${zipFile.name} (${zipFile.length()} B)")
                    appendLine("  tag=$effectiveTag commit=${meta.commit ?: "-"} summary=${meta.summaryLabel()}")
                    if (extracted.dexFile != null) {
                        appendLine("  classes.dex: $dexSize B sha256=$dexHash")
                    }
                    for ((rel, file) in extracted.nativeLibs.toSortedMap()) {
                        appendLine("  $rel: ${file.length()} B sha256=${CliAssets.sha256Hex(file)}")
                    }
                }.trimEnd()
            }
        } finally {
            FileIo.deleteRecursively(tmpDir)
        }
    }

    fun inspectFramework(frameworkJar: File, servicesJar: File?, json: Boolean): String {
        require(frameworkJar.isFile) { "framework.jar not found: ${frameworkJar.absolutePath}" }
        val fw = JarDiagnostics.inspectArchive(frameworkJar, "framework")
        val sv = servicesJar?.let {
            require(it.isFile) { "services.jar not found: ${it.absolutePath}" }
            JarDiagnostics.inspectArchive(it, "services")
        }
        return if (json) {
            buildString {
                append('{')
                append("\"kind\":\"jars\"")
                append(",\"framework\":").append(jsonInspectionObject(fw))
                append(",\"services\":").append(sv?.let(::jsonInspectionObject) ?: "null")
                append('}')
            }
        } else {
            buildString {
                appendLine("framework.jar: ${fw.sizeBytes} B dex=${fw.dexEntries.size} mime=${fw.mimeEntries.size} sha256=${fw.sha256}")
                appendLine("  markers=${fw.dexEntries.flatMap { it.markers }.distinct().sorted()} unaligned4B=${fw.dexEntries.count { it.dataOffset >= 0 && it.mod4 != 0 }} zipError=${fw.zipError ?: "none"}")
                if (sv != null) {
                    appendLine("services.jar: ${sv.sizeBytes} B dex=${sv.dexEntries.size} mime=${sv.mimeEntries.size} sha256=${sv.sha256}")
                    appendLine("  markers=${sv.dexEntries.flatMap { it.markers }.distinct().sorted()} unaligned4B=${sv.dexEntries.count { it.dataOffset >= 0 && it.mod4 != 0 }} zipError=${sv.zipError ?: "none"}")
                }
            }.trimEnd()
        }
    }

    fun runVerify(frameworkJar: File, servicesJar: File?, json: Boolean = false): Pair<Boolean, String> {
        var ok = true
        val fw = JarDiagnostics.inspectArchive(frameworkJar, "framework")
        if (!json) JarDiagnostics.logInspection("Verify", fw)
        if (fw.zipError != null) {
            if (!json) LogSink.e("Verify", "framework.jar error: ${fw.zipError}")
            ok = false
        }
        if (fw.dexEntries.none { "KaoriosHook" in it.markers }) {
            if (!json) LogSink.e("Verify", "framework.jar missing KaoriosHook marker")
            ok = false
        }
        val unalignedFw = fw.dexEntries.count { it.dataOffset >= 0 && it.mod4 != 0 }
        if (unalignedFw > 0 && !json) {
            LogSink.w("Verify", "framework.jar has $unalignedFw unaligned .dex entry(s)")
        }
        if (fw.mimeEntries.any { it.error != null }) {
            if (!json) LogSink.e("Verify", "framework.jar has unreadable res/*.mime.types entry")
            ok = false
        }
        if (!json) {
            LogSink.i("Verify", "framework.jar: dex=${fw.dexEntries.size} mime=${fw.mimeEntries.size} unaligned4B=$unalignedFw ok=$ok")
        }
        var sv: JarDiagnostics.JarInspection? = null
        if (servicesJar != null) {
            sv = JarDiagnostics.inspectArchive(servicesJar, "services")
            if (!json) JarDiagnostics.logInspection("Verify", sv)
            val svOk = sv.zipError == null && sv.dexEntries.any { "KaoriosHook" in it.markers }
            if (!svOk) {
                if (!json) LogSink.e("Verify", "services.jar failed check (zipError=${sv.zipError})")
                ok = false
            }
            if (!json) {
                LogSink.i("Verify", "services.jar: dex=${sv.dexEntries.size} ok=$svOk")
            }
        }
        val output = if (json) {
            buildString {
                append('{')
                append("\"ok\":").append(ok)
                append(",\"framework\":").append(jsonInspectionObject(fw))
                append(",\"services\":").append(sv?.let(::jsonInspectionObject) ?: "null")
                append('}')
            }
        } else {
            if (ok) "VERIFY PASS" else "VERIFY FAIL"
        }
        return ok to output
    }

    private fun naturalDexSortKey(name: String): String {
        val base = name.removeSuffix(".dex")
        val num = base.removePrefix("classes").ifEmpty { "1" }
        return num.padStart(6, '0')
    }

    private fun prepareSlot(workDir: File, logicalName: String, srcJar: File): Pair<File, File> {
        require(srcJar.isFile) { "Input JAR not found: ${srcJar.absolutePath}" }
        val jarDecomp = FileIo.ensureDir(File(workDir, "${logicalName}_jar_decomp"))
        val dexDecomp = FileIo.ensureDir(File(workDir, "${logicalName}_dex_decomp"))
        JarArchiver.extract(srcJar, jarDecomp)
        val dexFiles = jarDecomp.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".dex", ignoreCase = true) }
            ?.sortedBy { naturalDexSortKey(it.name) }
            .orEmpty()
        require(dexFiles.isNotEmpty()) { "No classes*.dex found in ${srcJar.name}" }
        val map = linkedMapOf<String, DexEditedEntry>()
        runBlocking {
            for (dex in dexFiles) {
                val dexName = dex.nameWithoutExtension
                val loaded = DexIo.load(dex)
                Baksmali.decompile(loaded, FileIo.ensureDir(File(dexDecomp, dexName)))
                map[dexName] = DexEditedEntry(value = 0, version = loaded.version)
            }
        }
        DexEditedStore.write(dexDecomp, map)
        LogSink.i("Prepare", "$logicalName: ${dexFiles.size} dex decompiled")
        return jarDecomp to dexDecomp
    }

    private fun resolveDexDir(root: File, smaliFile: File): String? {
        val rel = smaliFile.relativeTo(root).invariantSeparatorsPath
        val first = rel.substringBefore('/', "")
        return if (first.startsWith("classes", ignoreCase = true)) first else null
    }

    private fun applyOp(
        op: ScriptOp,
        snapFile: File
    ): Boolean {
        if (op.fileTransform != null) {
            val content = snapFile.readText(Charsets.UTF_8)
            val out = op.fileTransform.invoke(content)
            if (out != content) FileIo.writeTextAtomically(snapFile, out)
            return true
        }
        val slice = when (val anchor = op.methodAnchorLineContains) {
            null -> SmaliEngine.extractMethod(snapFile, op.methodSignature)
                ?: if (op.optional) return false
                else error("Method `${op.methodSignature}` not found in ${snapFile.name}")
            else -> SmaliEngine.extractMethodContainingLine(snapFile, anchor)
                ?: if (op.optional) return false
                else error("Method containing `$anchor` not found in ${snapFile.name}")
        }
        val mut = SmaliEngine.toMutable(slice)
        if (op.checkBannedWords) {
            val bad = SmaliEngine.findBannedKeyword(mut)
            if (bad != null) error("Forbidden keyword `$bad` found in method body — skipped.")
        }
        val before = SmaliEngine.renderMethod(mut)
        op.transform(mut)
        if (SmaliEngine.renderMethod(mut) != before) {
            SmaliEngine.writeMethodBack(slice, mut)
        }
        return true
    }

    private data class SnapEntry(
        val origFile: File,
        val origBytes: ByteArray,
        val snapFile: File,
        val root: File
    )

    private fun runScript(
        script: ActionScript,
        workDir: File,
        roots: List<File>,
        mode: PatchMode
    ) {
        val ops = script.operations.filter { op ->
            when (mode) {
                PatchMode.ALL -> true
                PatchMode.ORIGINAL -> op.patchMode == PatchMode.ORIGINAL
                PatchMode.BUILD -> op.patchMode == PatchMode.BUILD
            }
        }
        if (ops.isEmpty()) {
            error("Script ${script.id} has no operations for mode $mode")
        }
        val snapDir = File(workDir, script.workingDirName)
        FileIo.deleteRecursively(snapDir)
        FileIo.ensureDir(snapDir)

        val snaps = linkedMapOf<String, SnapEntry>()
        val opTargets = mutableListOf<Pair<ScriptOp, SnapEntry>>()
        for (op in ops) {
            val found = SmaliEngine.findAllForClass(roots, op.classDescriptor)
            check(found.size <= 1) { "Duplicate class ${op.classDescriptor}: ${found.map { it.path }}" }
            val orig = found.firstOrNull()
            if (orig == null) {
                if (op.optional) {
                    LogSink.d("Actions", "SKIP ${op.key} (class missing)")
                    continue
                }
                error("Required class missing for ${op.key}: ${op.classDescriptor}")
            }
            require(!Files.isSymbolicLink(orig.toPath())) { "Refusing symlink target: ${orig.path}" }
            val key = orig.canonicalPath
            val snap = snaps.getOrPut(key) {
                val root = roots.firstOrNull { orig.canonicalFile.toPath().startsWith(it.canonicalFile.toPath()) }
                    ?: roots.first()
                val rel = orig.relativeTo(root).path
                val snapFile = File(snapDir, "${root.name}/$rel").apply { parentFile?.mkdirs() }
                val bytes = orig.readBytes()
                FileIo.writeBytesAtomically(snapFile, bytes)
                SnapEntry(orig, bytes, snapFile, root)
            }
            opTargets += op to snap
        }

        val failed = mutableListOf<String>()
        for ((op, snap) in opTargets) {
            try {
                val ran = applyOp(op, snap.snapFile)
                if (ran) LogSink.detail("Actions", "OK ${op.key}")
                else LogSink.d("Actions", "SKIP ${op.key} (optional method missing)")
            } catch (t: Throwable) {
                LogSink.e("Actions", "FAIL ${op.key}: ${t.message}")
                failed += op.key
            }
        }
        if (failed.isNotEmpty()) {
            FileIo.deleteRecursively(snapDir)
            error("${script.id}: Rolled back due to failed op(s): ${failed.joinToString(", ")}")
        }

        // Preflight byte-equality check before committing.
        for (snap in snaps.values) {
            check(snap.origFile.readBytes().contentEquals(snap.origBytes)) {
                "Target file changed during ${script.id}: ${snap.origFile.path}"
            }
        }
        val dirty = linkedSetOf<Pair<File, String>>()
        for (snap in snaps.values) {
            val newBytes = snap.snapFile.readBytes()
            if (!newBytes.contentEquals(snap.origBytes)) {
                FileIo.writeBytesAtomically(snap.origFile, newBytes)
                resolveDexDir(snap.root, snap.origFile)?.let { dirty += snap.root to it }
            }
        }
        for ((root, dexName) in dirty) {
            DexEditedStore.setEditedFlag(root, dexName, 1)
        }
        FileIo.deleteRecursively(snapDir)
        LogSink.i("Actions", "${script.id}: committed (${dirty.size} dex marked dirty)")
    }

    private fun pruneFoldersByName(roots: List<File>, names: Set<String>): Int {
        var deleted = 0
        for (root in roots) {
            val dirs = root.listFiles()?.filter { it.isDirectory && it.name.startsWith("classes", ignoreCase = true) } ?: continue
            for (cd in dirs) {
                val victims = cd.walkTopDown().filter { it.isDirectory && it.name in names }.toList()
                if (victims.isEmpty()) continue
                victims.forEach {
                    FileIo.deleteRecursively(it)
                    deleted++
                }
                DexEditedStore.setEditedFlag(root, cd.name, 1)
            }
        }
        ClassesCleanup.pruneEmpty(roots)
        return deleted
    }

    private fun importVerbatimPayloadDex(fwDexDir: File, fwJarDir: File, dexFile: File): String {
        val loaded = DexIo.load(dexFile)
        val existing = fwDexDir.listFiles()
            ?.filter { it.isDirectory && Regex("""^classes\d*$""", RegexOption.IGNORE_CASE).matches(it.name) }
            ?.map { it.name.removePrefix("classes").ifEmpty { "1" }.toIntOrNull() ?: 1 }
            .orEmpty()
        val nextIdx = (existing.maxOrNull() ?: 0) + 1
        val dexName = if (nextIdx == 1) "classes" else "classes$nextIdx"
        val outDir = FileIo.ensureDir(File(fwDexDir, dexName))
        runBlocking { Baksmali.decompile(loaded, outDir) }
        FileIo.copyAtomically(dexFile, File(fwJarDir, "$dexName.dex"))
        val map = DexEditedStore.read(fwDexDir).toMutableMap()
        map[dexName] = DexEditedEntry(value = 0, version = loaded.version)
        DexEditedStore.write(fwDexDir, map)
        return dexName
    }

    private fun verifyToolboxAndPayload(roots: List<File>, payloadRoot: File) {
        val staged = Files.createTempDirectory("kaorios-cli-preflight-").toFile()
        try {
            val names = mutableSetOf<String>()
            for ((filename, desc) in TargetPatcher.TARGETS) {
                val source = SmaliEngine.findAllForClass(roots, desc).firstOrNull() ?: continue
                val root = roots.firstOrNull { source.canonicalFile.toPath().startsWith(it.canonicalFile.toPath()) }
                    ?: roots.first()
                val dest = File(staged, source.relativeTo(root).path).apply { parentFile?.mkdirs() }
                source.copyTo(dest, overwrite = true)
                names += filename
            }
            val abiCalls = PayloadAbiVerifier.verifyCalls(staged, payloadRoot)
            TreeVerifier.verifyPayload(payloadRoot)
            TreeVerifier.verifyFramework(staged, requireCallee = false, requireAdvancedPolicy = false)
            val missingKs = REQUIRED_KEYSTORE2_TARGETS.filter { it !in names }
            require(missingKs.isEmpty()) { "Framework missing mandatory Keystore2 target(s): $missingKs" }
            require("ComputerEngine.smali" in names) { "Services missing mandatory ComputerEngine.smali" }
            require("SystemServer.smali" in names) { "Services missing mandatory SystemServer.smali" }
            TreeVerifier.verifyServices(staged)
            TreeVerifier.verifySystemServer(staged)
            LogSink.i("Verify", "payload ABI PASS · $abiCalls call(s) across ${names.size} target(s)")
        } finally {
            FileIo.deleteRecursively(staged)
        }
    }

    private fun buildSlotJar(logicalName: String, dexDir: File, jarDir: File, outJar: File): JarDiagnostics.JarInspection {
        val expectedMime = CliAssets.collectExpectedMimeSizes(jarDir)
        val map = DexEditedStore.read(dexDir)
        val expectedDexFiles = map.keys.filter { File(dexDir, it).isDirectory }.map { "$it.dex" }.toSet()
        jarDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".dex") && it.name !in expectedDexFiles }
            ?.forEach { it.delete() }
        for ((dexName, entry) in map.filterValues { it.value == 1 }) {
            val smaliRoot = File(dexDir, dexName)
            if (!smaliRoot.isDirectory) continue
            Smali.assembleToFile(smaliRoot, entry.version, File(jarDir, "$dexName.dex"))
        }
        JarArchiver.pack(jarDir, outJar)
        val inspection = JarDiagnostics.inspectArchive(outJar, "$logicalName output")
        JarDiagnostics.logInspection("Build", inspection)
        CliAssets.validateMimeResources(inspection, expectedMime)
        return inspection
    }

    fun runPatch(opts: PatchOptions) {
        val sdkInt = AutoPatchPlan.normalizeAndroidVersionToSdk(opts.androidVersionOrSdk)
        val mode = AutoPatchPlan.autoPatchModeFor(sdkInt)
        FileIo.ensureDir(opts.outDir)

        val workDir = Files.createTempDirectory("kaorios-patcher-cli-").toFile()
        try {
            val customBackend = opts.backendZip?.let { zip ->
                val extracted = BackendBundle.inspectAndExtract(zip, File(workDir, ".backend_override"))
                LogSink.i(
                    "CLI",
                    "Loaded custom backend ZIP '${zip.name}' (${extracted.metadata.summaryLabel()}, tag=${extracted.metadata.displayTag(PayloadMeta.OFFLINE_TAG)})"
                )
                extracted
            }
            val tag = opts.moduleTag?.takeIf { it.isNotBlank() }
                ?: BackendBundle.resolveEffectiveTag(customBackend?.metadata, PayloadMeta.OFFLINE_TAG)
            val fwCommit = customBackend?.metadata?.commit?.takeIf { it.isNotBlank() }
                ?: PayloadMeta.OFFLINE_FRAMEWORK_COMMIT
            LogSink.i("CLI", "workDir=${workDir.absolutePath} sdk=$sdkInt mode=$mode tag=$tag (fw=$fwCommit)")

            val (fwJarDir, fwDexDir) = prepareSlot(workDir, "framework", opts.frameworkJar)
            val (svJarDir, svDexDir) = prepareSlot(workDir, "services", opts.servicesJar)
            val roots = listOf(fwDexDir, svDexDir)

            val conflicts = AutoPatchPlan.scanConflicts(roots)
            if (conflicts.isNotEmpty()) {
                LogSink.i("CLI", "Detected existing hook markers: ${conflicts.joinToString(", ")}")
            }
            var includeRemoveHooks = opts.forceRemoveHooks || conflicts.isNotEmpty()

            fun executePipeline(withRemoveHooks: Boolean) {
                if (withRemoveHooks) {
                    runScript(removeHooksScript, workDir, roots, mode)
                    pruneFoldersByName(roots, FORBIDDEN_FOLDERS)
                }
                if (sdkInt == 35) {
                    runScript(removeInvokeCustomScript, workDir, roots, mode)
                }
                if (sdkInt >= 37) {
                    runScript(RemoveBuildFlagScript, workDir, roots, mode)
                }
                if (opts.enableDexRedivision) {
                    runBlocking {
                        for (root in roots) {
                            val dexDirs = root.listFiles()?.filter { it.isDirectory && it.name.startsWith("classes") }.orEmpty()
                            if (dexDirs.isEmpty()) continue
                            val ver = DexEditedStore.read(root).values.maxOfOrNull { it.version } ?: DexIo.DEFAULT_DEX_VERSION
                            val merged = FileIo.ensureDir(File(workDir, "rediv_${root.name}/classes"))
                            for (cd in dexDirs) {
                                cd.walkTopDown().filter { it.isFile }.forEach { f ->
                                    val dest = File(merged, f.relativeTo(cd).path).apply { parentFile?.mkdirs() }
                                    f.copyTo(dest, overwrite = true)
                                }
                            }
                            dexDirs.forEach { FileIo.deleteRecursively(it) }
                            val names = DexRedivision.redivide(merged.parentFile, "classes", opts.redivisionLimit)
                            val newMap = linkedMapOf<String, DexEditedEntry>()
                            for (n in names) {
                                File(merged.parentFile, n).copyRecursively(File(root, n), overwrite = true)
                                newMap[n] = DexEditedEntry(value = 1, version = ver)
                            }
                            DexEditedStore.write(root, newMap)
                        }
                    }
                }
                runScript(toolbox206Script, workDir, roots, PatchMode.ORIGINAL)
                val customDex = customBackend?.dexFile
                val payloadDex = customDex ?: CliAssets.extractResourceToFile(
                    CliAssets.DEX_RESOURCE,
                    File(workDir, ".payload_cache/kaorios_classes.dex")
                )
                pruneFoldersByName(roots, FORBIDDEN_FOLDERS)
                val imported = importVerbatimPayloadDex(fwDexDir, fwJarDir, payloadDex)
                if (customDex != null) {
                    LogSink.i("CLI", "Imported custom backend DEX -> $imported ($tag)")
                } else {
                    LogSink.i("CLI", "Imported offline payload DEX → $imported ($tag)")
                }
                verifyToolboxAndPayload(roots, File(fwDexDir, imported))

                if (opts.hideDev) runScript(HideDevOptionsScript, workDir, roots, mode)
                if (opts.hideApp) runScript(HideAppScript, workDir, roots, mode)
                if (opts.spoofInstaller) runScript(SpoofInstalledSourceScript, workDir, roots, mode)
                if (opts.disableSecureFlag) runScript(DisableSecureFlagScript, workDir, roots, mode)
            }

            try {
                executePipeline(includeRemoveHooks)
            } catch (t: Throwable) {
                if (!includeRemoveHooks) {
                    LogSink.w("CLI", "First pass failed (${t.message}); retrying once with remove_hooks prepended")
                    // Restore pristine extracted workspace before retry.
                    FileIo.deleteRecursively(fwJarDir); FileIo.deleteRecursively(fwDexDir)
                    FileIo.deleteRecursively(svJarDir); FileIo.deleteRecursively(svDexDir)
                    prepareSlot(workDir, "framework", opts.frameworkJar)
                    prepareSlot(workDir, "services", opts.servicesJar)
                    includeRemoveHooks = true
                    executePipeline(true)
                } else {
                    throw t
                }
            }

            val fwOut = File(opts.outDir, "framework.jar")
            val svOut = File(opts.outDir, "services.jar")
            val fwInfo = buildSlotJar("framework", fwDexDir, fwJarDir, fwOut)
            val svInfo = buildSlotJar("services", svDexDir, svJarDir, svOut)
            require(fwInfo.zipError == null) { "framework.jar invalid: ${fwInfo.zipError}" }
            require(svInfo.zipError == null) { "services.jar invalid: ${svInfo.zipError}" }
            require(fwInfo.dexEntries.any { "KaoriosHook" in it.markers }) {
                "framework.jar missing KaoriosHook marker after packing"
            }

            println("framework.jar -> ${fwOut.absolutePath} (${fwOut.length()} B)")
            println("services.jar  -> ${svOut.absolutePath} (${svOut.length()} B)")

            if (opts.buildModule) {
                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val modZip = File(opts.outDir, "kaoriostoolbox_${tag.replace('/', '_')}_$ts.zip")
                CliAssets.writeModuleZip(
                    outZip = modZip,
                    newJars = listOf(fwOut, svOut),
                    tag = tag,
                    readNativeLibAsset = { rel ->
                        customBackend?.nativeLibs?.get(rel)?.readBytes()
                            ?: CliAssets.readResource("kaorios-payload/$rel")
                    },
                    toolboxApkFile = opts.toolboxApk
                )
                println("module.zip    -> ${modZip.absolutePath} (${modZip.length()} B)")
            }
        } finally {
            if (!opts.keepWork) {
                FileIo.deleteRecursively(workDir)
            } else {
                LogSink.i("CLI", "Kept workDir: ${workDir.absolutePath}")
            }
        }
    }
}
