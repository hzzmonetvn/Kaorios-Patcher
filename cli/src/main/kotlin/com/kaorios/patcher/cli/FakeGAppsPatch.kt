package com.kaorios.patcher.cli

import com.kaorios.patcher.data.dex.Baksmali
import com.kaorios.patcher.data.dex.DexIo
import com.kaorios.patcher.data.dex.Smali
import com.kaorios.patcher.data.jar.JarArchiver
import com.kaorios.patcher.data.jar.JarDiagnostics
import com.kaorios.patcher.util.FileIo
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

/**
 * Standalone fail-closed FakeGApps (`ComputerEngine.generatePackageInfo`) patcher.
 *
 * Intentionally separate from the `patch` command — never invoked automatically.
 * Port of `KaoriosToolbox-Framework/tools/patch-fakegapps-signature.py`.
 */
object FakeGAppsPatch {
    private const val SIG_SUFFIX =
        "(Lcom/android/server/pm/pkg/PackageStateInternal;JI)Landroid/content/pm/PackageInfo;"
    private const val ORIG_NAME = "generatePackageInfo\$kaoriosOrig"
    private const val HOOK_CALL =
        "Landroid/security/kaorios/KaoriosHook;->" +
            "spoofFakeGAppsPackageInfo(Landroid/content/pm/PackageInfo;J)" +
            "Landroid/content/pm/PackageInfo;"
    private const val ORIG_CALL = "Lcom/android/server/pm/ComputerEngine;->$ORIG_NAME$SIG_SUFFIX"
    private const val COMPUTER_ENGINE_REL = "com/android/server/pm/ComputerEngine.smali"

    private val CLASS_RE = Regex(
        """(?m)^\.class[ \t]+[^\r\n]*?[ \t]Lcom/android/server/pm/ComputerEngine;[ \t\r]*$"""
    )
    private val METHOD_RE = Regex(
        """(?m)^(?<header>\.method[ \t]+(?<mods>(?:[a-z-]+[ \t]+)*)generatePackageInfo${Regex.escape(SIG_SUFFIX)}[ \t]*)(?:\r?\n|$)"""
    )
    private val ORIG_METHOD_RE = Regex(
        """(?m)^\.method[ \t]+(?<mods>(?:[a-z-]+[ \t]+)*)${Regex.escape(ORIG_NAME + SIG_SUFFIX)}[ \t]*(?:\r?\n|$)"""
    )
    private val METHOD_END_RE = Regex("""(?m)^[ \t]*\.end method[ \t]*(?:\r?\n|$)""")
    private val TOKEN_SPLIT_RE = Regex("""("(?:\\.|[^"\\])*"|#[^\n]*)""")
    private val DEBUG_DIRECTIVE_RE = Regex("""^\.(?:line|local|end local|restart local|param|end param|prologue|epilogue)\b""")
    private val BRANCH_RE = Regex("""if-eqz v0, (:[\w$]+)""")

    private data class MethodSpan(val match: MatchResult, val start: Int, val bodyStart: Int, val end: Int)

    private fun findMethodSpan(text: String, pattern: Regex, label: String): MethodSpan {
        val matches = pattern.findAll(text).toList()
        require(matches.isNotEmpty()) { "target $label not found" }
        require(matches.size == 1) { "ambiguous $label: found ${matches.size} definitions" }
        val m = matches.single()
        val end = METHOD_END_RE.find(text, m.range.last + 1)
            ?: error("unterminated $label")
        return MethodSpan(m, m.range.first, m.range.last + 1, end.range.last + 1)
    }

    private fun stripCommentsAndDebug(body: String): List<String> =
        body.lineSequence().mapNotNull { line ->
            val out = StringBuilder()
            var last = 0
            for (m in TOKEN_SPLIT_RE.findAll(line)) {
                out.append(line, last, m.range.first)
                if (m.value.startsWith("\"")) out.append(m.value)
                last = m.range.last + 1
            }
            out.append(line, last, line.length)
            val code = out.toString().trim()
            if (code.isEmpty() || DEBUG_DIRECTIVE_RE.containsMatchIn(code)) null else code
        }.toList()

    private fun buildWrapper(header: String, newline: String): String = listOf(
        header,
        "    .locals 1",
        "    invoke-direct/range {p0 .. p4}, $ORIG_CALL",
        "    move-result-object v0",
        "    if-eqz v0, :cond_0",
        "    invoke-static {v0, p2, p3}, $HOOK_CALL",
        "    move-result-object v0",
        "    :cond_0",
        "    return-object v0",
        ".end method"
    ).joinToString(newline) + newline

    fun verify(text: String) {
        require(CLASS_RE.containsMatchIn(text)) { "expected ComputerEngine class descriptor" }
        val wrapper = findMethodSpan(text, METHOD_RE, "ComputerEngine.generatePackageInfo")
        val lines = stripCommentsAndDebug(text.substring(wrapper.start, wrapper.end))
        require(lines.size == 10) {
            "FakeGApps wrapper unexpected instruction count: ${lines.size}"
        }
        require(lines[1] == ".locals 1" || lines[1] == ".registers 6") {
            "FakeGApps wrapper missing .locals 1 or .registers 6"
        }
        require(lines[2] == "invoke-direct/range {p0 .. p4}, $ORIG_CALL") {
            "FakeGApps wrapper orig invoke mismatch"
        }
        require(lines[3] == "move-result-object v0") {
            "FakeGApps wrapper missing move-result-object v0 after orig"
        }
        val branch = BRANCH_RE.matchEntire(lines[4])
            ?: error("FakeGApps wrapper missing null guard before hook")
        require(lines[5] == "invoke-static {v0, p2, p3}, $HOOK_CALL") {
            "FakeGApps wrapper hook invoke mismatch"
        }
        require(lines[6] == "move-result-object v0") {
            "FakeGApps wrapper missing move-result-object v0 after hook"
        }
        require(lines[7] == branch.groupValues[1]) {
            "FakeGApps wrapper skip label mismatch"
        }
        require(lines[8] == "return-object v0" && lines[9] == ".end method") {
            "FakeGApps wrapper return/end mismatch"
        }
        val orig = findMethodSpan(text, ORIG_METHOD_RE, "ComputerEngine.$ORIG_NAME")
        val origMods = orig.match.groups["mods"]?.value.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require("abstract" !in origMods && "native" !in origMods && "static" !in origMods) {
            "unsupported ComputerEngine.$ORIG_NAME modifiers: $origMods"
        }
        val hookCount = Regex(Regex.escape(HOOK_CALL)).findAll(text).count()
        require(hookCount == 1) { "FakeGApps hook must appear exactly once in ComputerEngine (found $hookCount)" }
    }

    fun patch(text: String): String {
        require(CLASS_RE.containsMatchIn(text)) { "expected ComputerEngine class descriptor" }
        val hasOrig = ORIG_METHOD_RE.containsMatchIn(text)
        val span = findMethodSpan(text, METHOD_RE, "ComputerEngine.generatePackageInfo")
        val mods = span.match.groups["mods"]?.value.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        require("abstract" !in mods && "native" !in mods && "static" !in mods) {
            "unsupported ComputerEngine.generatePackageInfo modifiers: $mods"
        }
        if (hasOrig) {
            verify(text)
            return text
        }
        val slice = text.substring(span.start, span.end)
        val newline = if (slice.contains("\r\n")) "\r\n" else "\n"
        val header = span.match.groups["header"]!!.value
        val origHeader = ".method private $ORIG_NAME$SIG_SUFFIX$newline"
        val origMethod = origHeader + text.substring(span.bodyStart, span.end)
        val wrapper = buildWrapper(header, newline)
        val patched = text.substring(0, span.start) + wrapper + newline + origMethod + text.substring(span.end)
        verify(patched)
        return patched
    }

    fun patchServicesJar(
        inputJar: File,
        outputJar: File?,
        apiOverride: Int? = null,
        verifyOnly: Boolean = false
    ) {
        require(inputJar.isFile) { "input services.jar not found: ${inputJar.absolutePath}" }
        if (!verifyOnly) {
            require(outputJar != null) { "--out is required when patching services.jar" }
            require(inputJar.canonicalFile != outputJar.canonicalFile) {
                "input and output services.jar paths must differ"
            }
        }
        val workDir = Files.createTempDirectory("kaorios-fakegapps-").toFile()
        try {
            val unpacked = File(workDir, "unpacked")
            JarArchiver.extract(inputJar, unpacked)
            val expectedMime = CliAssets.collectExpectedMimeSizes(unpacked)
            val dexFiles = unpacked.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".dex", ignoreCase = true) }
                ?.sortedBy { it.name }
                .orEmpty()
            require(dexFiles.isNotEmpty()) { "no classes*.dex found in ${inputJar.name}" }

            var targetDex: File? = null
            var targetDir: File? = null
            var targetVersion = DexIo.DEFAULT_DEX_VERSION
            for (dex in dexFiles) {
                val outDir = File(workDir, "smali/${dex.nameWithoutExtension}")
                val loaded = DexIo.load(dex)
                runBlocking { Baksmali.decompile(loaded, outDir) }
                val candidate = File(outDir, COMPUTER_ENGINE_REL)
                if (candidate.isFile) {
                    require(targetDex == null) { "duplicate ComputerEngine.smali found in multiple DEX files" }
                    targetDex = dex
                    targetDir = outDir
                    targetVersion = loaded.version
                }
            }
            require(targetDex != null && targetDir != null) {
                "ComputerEngine.smali not found in ${inputJar.name}"
            }
            val smaliFile = File(targetDir, COMPUTER_ENGINE_REL)
            val original = smaliFile.readText(Charsets.UTF_8)
            if (verifyOnly) {
                verify(original)
                return
            }
            val updated = patch(original)
            if (updated == original) {
                FileIo.copyAtomically(inputJar, outputJar!!)
                return
            }
            FileIo.writeTextAtomically(smaliFile, updated)
            val outVer = apiOverride ?: targetVersion
            Smali.assembleToFile(targetDir, outVer, targetDex)
            JarArchiver.pack(unpacked, outputJar!!)
            val inspection = JarDiagnostics.inspectArchive(outputJar, "services output (fakegapps)")
            CliAssets.validateMimeResources(inspection, expectedMime)
        } finally {
            FileIo.deleteRecursively(workDir)
        }
    }
}
