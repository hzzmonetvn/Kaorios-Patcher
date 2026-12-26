import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

val generatedMetaDir = layout.buildDirectory.dir("generated/cliMeta")
val generatePayloadMeta by tasks.registering {
    val srcFile = rootProject.file("app/src/main/java/com/kaorios/patcher/domain/actions/KaoriosPayloadAssets.kt")
    inputs.file(srcFile)
    outputs.dir(generatedMetaDir)
    doLast {
        val text = srcFile.readText(Charsets.UTF_8)
        val tag = Regex("""const\s+val\s+OFFLINE_TAG\s*=\s*"([^"]+)"""").find(text)?.groupValues?.get(1)
            ?: error("OFFLINE_TAG not found in KaoriosPayloadAssets.kt")
        val fwCommit = Regex("""const\s+val\s+OFFLINE_FRAMEWORK_COMMIT\s*=\s*"([^"]+)"""").find(text)?.groupValues?.get(1)
            ?: error("OFFLINE_FRAMEWORK_COMMIT not found in KaoriosPayloadAssets.kt")
        val outFile = generatedMetaDir.get().file("com/kaorios/patcher/cli/PayloadMeta.kt").asFile
        outFile.parentFile.mkdirs()
        outFile.writeText(
            """
            package com.kaorios.patcher.cli

            object PayloadMeta {
                const val OFFLINE_TAG: String = "$tag"
                const val OFFLINE_FRAMEWORK_COMMIT: String = "$fwCommit"
            }
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )
    }
}

val sharedJvmDir = layout.buildDirectory.dir("generated/sharedJvm")
val syncSharedJvmSources by tasks.registering(Sync::class) {
    from(rootProject.file("app/src/main/java")) {
        include(
            "com/kaorios/patcher/data/dex/Baksmali.kt",
            "com/kaorios/patcher/data/dex/DexIo.kt",
            "com/kaorios/patcher/data/dex/DexRedivision.kt",
            "com/kaorios/patcher/data/dex/Smali.kt",
            "com/kaorios/patcher/data/jar/JarArchiver.kt",
            "com/kaorios/patcher/data/jar/JarDiagnostics.kt",
            "com/kaorios/patcher/data/jar/ZipStored.kt",
            "com/kaorios/patcher/data/workspace/DexEditedStore.kt",
            "com/kaorios/patcher/domain/model/DexEditedEntry.kt",
            "com/kaorios/patcher/domain/actions/AutoPatchPlan.kt",
            "com/kaorios/patcher/domain/actions/BackendBundle.kt",
            "com/kaorios/patcher/domain/actions/ClassesCleanup.kt",
            "com/kaorios/patcher/domain/actions/PatchMode.kt",
            "com/kaorios/patcher/domain/actions/SmaliEngine.kt",
            "com/kaorios/patcher/domain/actions/smali/*.kt",
            "com/kaorios/patcher/domain/actions/scripts/DisableSecureFlagScript.kt",
            "com/kaorios/patcher/domain/actions/scripts/HideAppScript.kt",
            "com/kaorios/patcher/domain/actions/scripts/HideDevOptionsScript.kt",
            "com/kaorios/patcher/domain/actions/scripts/RemoveBuildFlagScript.kt",
            "com/kaorios/patcher/domain/actions/scripts/SpoofInstalledSourceScript.kt"
        )
    }
    into(sharedJvmDir)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

sourceSets {
    main {
        kotlin {
            srcDir("src/main/kotlin")
            srcDir(generatedMetaDir)
            srcDir(sharedJvmDir)
        }
        resources {
            srcDir(rootProject.file("app/src/main/assets"))
            include("kaorios-payload/**", "module-template/**")
        }
    }
}

tasks.named("compileKotlin") {
    dependsOn(generatePayloadMeta, syncSharedJvmSources)
}

application {
    mainClass.set("com.kaorios.patcher.cli.MainKt")
}

dependencies {
    implementation(libs.smali.main)
    implementation(libs.smali.baksmali)
    implementation(libs.smali.dexlib2)
    implementation(libs.gson)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}

val jarAll by tasks.registering(Jar::class) {
    group = "build"
    description = "Builds a single runnable fat JAR with all dependencies and payload assets embedded."
    archiveBaseName.set("kaorios-patcher")
    archiveClassifier.set("all")
    archiveVersion.set("")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes("Main-Class" to "com.kaorios.patcher.cli.MainKt")
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF")
}
