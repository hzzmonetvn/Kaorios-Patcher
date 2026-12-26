package com.kaorios.patcher.cli

import com.kaorios.patcher.data.log.LogSink
import java.io.File
import kotlin.system.exitProcess

private fun printUsage() {
    println(
        """
        kaorios-patcher CLI (payload ${PayloadMeta.OFFLINE_TAG}, fw ${PayloadMeta.OFFLINE_FRAMEWORK_COMMIT})

        Usage:
          kaorios-patcher version
          kaorios-patcher patch --framework <jar> --services <jar> --android <12..17|sdk> --out <dir> [options]
            --module                Also pack flashable Magisk/KSU/APatch module ZIP (4-ABI libkaoripif.so)
            --backend <zip>         Override bundled classes.dex and/or libkaoripif.so from a backend ZIP
            --tag <ver>             Override module version tag (default: ${PayloadMeta.OFFLINE_TAG})
            --no-hide-dev           Skip HideDevOptions hooks
            --no-hide-app           Skip HideApp hooks
            --no-spoof-installer    Skip SpoofInstalledSource hooks
            --disable-secure-flag   Enable DisableSecureFlag hooks (opt-in)
            --remove-hooks          Force pre-cleanup of existing ROM/Kaorios hooks
            --redivision            Enable Dex Redivision (default: off)
            --limit <N>             Method limit for --redivision (default: 60000)
            --keep-work             Keep temporary workspace directory
            --verbose               Verbose logs
          kaorios-patcher fakegapps --services <jar> [--out <jar>] [--api <N>] [--verify-only]
          kaorios-patcher fakegapps --smali <ComputerEngine.smali> [--verify-only]
            (Standalone CLI only — never invoked by `patch`.)
          kaorios-patcher verify --framework <jar> [--services <jar>]
          kaorios-patcher strip-invoke-custom --android 15 --smali <file|dir>
            (Strictly Android 15 / SDK 35 only.)
          kaorios-patcher extract-payload --out <dir>
        """.trimIndent()
    )
}

private fun parseFlags(args: List<String>): Pair<Map<String, String>, Set<String>> {
    val kv = linkedMapOf<String, String>()
    val flags = linkedSetOf<String>()
    var i = 0
    while (i < args.size) {
        val a = args[i]
        if (!a.startsWith("--")) error("Unexpected positional argument: $a")
        val eq = a.indexOf('=')
        if (eq > 0) {
            kv[a.substring(2, eq)] = a.substring(eq + 1)
            i++
        } else {
            val key = a.substring(2)
            when (key) {
                "module", "no-hide-dev", "no-hide-app", "no-spoof-installer",
                "disable-secure-flag", "remove-hooks", "redivision",
                "keep-work", "verbose", "verify-only", "help" -> {
                    flags += key
                    i++
                }
                else -> {
                    val v = args.getOrNull(i + 1) ?: error("Missing value for --$key")
                    kv[key] = v
                    i += 2
                }
            }
        }
    }
    return kv to flags
}

fun main(rawArgs: Array<String>) {
    if (rawArgs.isEmpty() || rawArgs[0] in setOf("-h", "--help", "help")) {
        printUsage()
        exitProcess(0)
    }
    val cmd = rawArgs[0]
    try {
        val (kv, flags) = parseFlags(rawArgs.drop(1))
        if ("verbose" in flags) LogSink.verbose = true
        if ("help" in flags) {
            printUsage()
            exitProcess(0)
        }
        when (cmd) {
            "version" -> {
                println("kaorios-patcher ${PayloadMeta.OFFLINE_TAG} (fw=${PayloadMeta.OFFLINE_FRAMEWORK_COMMIT})")
            }
            "extract-payload" -> {
                val outDir = File(kv["out"] ?: error("--out is required"))
                val count = CliAssets.extractAllPayload(outDir)
                println("Extracted $count embedded file(s) -> ${outDir.absolutePath}")
            }
            "verify" -> {
                val fw = File(kv["framework"] ?: error("--framework is required"))
                val sv = kv["services"]?.let(::File)
                val ok = CliRunner.runVerify(fw, sv)
                if (!ok) exitProcess(1)
                println("VERIFY PASS")
            }
            "strip-invoke-custom" -> {
                val androidVer = kv["android"]?.toIntOrNull()
                    ?: error("--android 15 is required")
                val target = File(kv["smali"] ?: error("--smali is required"))
                val changed = CliRunner.stripInvokeCustomStandalone(androidVer, target)
                println("strip-invoke-custom done: $changed file(s) modified")
            }
            "fakegapps" -> {
                val verifyOnly = "verify-only" in flags
                val smaliArg = kv["smali"]
                val servicesArg = kv["services"]
                if (smaliArg != null) {
                    val f = File(smaliArg)
                    val text = f.readText(Charsets.UTF_8)
                    if (verifyOnly) {
                        FakeGAppsPatch.verify(text)
                        println("FakeGApps verify PASS: ${f.path}")
                    } else {
                        val patched = FakeGAppsPatch.patch(text)
                        if (patched != text) {
                            com.kaorios.patcher.util.FileIo.writeTextAtomically(f, patched)
                            println("FakeGApps patched: ${f.path}")
                        } else {
                            println("FakeGApps already patched: ${f.path}")
                        }
                    }
                } else if (servicesArg != null) {
                    val out = kv["out"]?.let(::File)
                    val api = kv["api"]?.toIntOrNull()
                    FakeGAppsPatch.patchServicesJar(File(servicesArg), out, api, verifyOnly)
                    println(if (verifyOnly) "FakeGApps verify PASS" else "FakeGApps patched -> ${out!!.absolutePath}")
                } else {
                    error("Specify either --smali <ComputerEngine.smali> or --services <services.jar>")
                }
            }
            "patch" -> {
                val opts = PatchOptions(
                    frameworkJar = File(kv["framework"] ?: error("--framework is required")),
                    servicesJar = File(kv["services"] ?: error("--services is required")),
                    androidVersionOrSdk = kv["android"]?.toIntOrNull()
                        ?: error("--android <12..17|sdk> is required"),
                    outDir = File(kv["out"] ?: error("--out is required")),
                    buildModule = "module" in flags,
                    backendZip = kv["backend"]?.let(::File),
                    moduleTag = kv["tag"],
                    hideDev = "no-hide-dev" !in flags,
                    hideApp = "no-hide-app" !in flags,
                    spoofInstaller = "no-spoof-installer" !in flags,
                    disableSecureFlag = "disable-secure-flag" in flags,
                    forceRemoveHooks = "remove-hooks" in flags,
                    enableDexRedivision = "redivision" in flags,
                    redivisionLimit = kv["limit"]?.toIntOrNull() ?: 60_000,
                    keepWork = "keep-work" in flags
                )
                CliRunner.runPatch(opts)
            }
            else -> {
                System.err.println("Unknown command: $cmd")
                printUsage()
                exitProcess(2)
            }
        }
    } catch (e: IllegalArgumentException) {
        System.err.println("ERROR: ${e.message}")
        exitProcess(2)
    } catch (t: Throwable) {
        System.err.println("FAILED: ${t.message}")
        if (LogSink.verbose) t.printStackTrace(System.err)
        exitProcess(1)
    }
}
