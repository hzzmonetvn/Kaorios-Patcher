package com.kaorios.patcher.domain.actions

import android.content.Context
import android.net.Uri
import com.kaorios.patcher.data.log.LogSink
import com.kaorios.patcher.util.FileIo
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

/**
 * Tài nguyên KaoriosToolbox nhúng trực tiếp trong APK (patch & đóng module hoàn toàn offline),
 * có hỗ trợ nhập gói backend `.zip` tùy chỉnh (chứa `classes.dex` và/hoặc 4-ABI `libkaoripif.so`)
 * để cập nhật backend nhanh mà không cần build lại Patcher.
 *
 * - `kaorios-payload/classes.dex`: DEX framework KaoriosHook/KaoriosFramework mới nhất.
 * - `kaorios-payload/system/lib64/libkaoripif.so`, `system/lib/libkaoripif.so`:
 *   Thư viện native hợp nhất (PIF, hardware spoofing và PifNative diagnostics) cho arm64-v8a và armeabi-v7a.
 * - `kaorios-payload/kaoripif/x86_64/libkaoripif.so`, `kaoripif/x86/libkaoripif.so`:
 *   Bản native cho emulator x86_64/x86 (được `customize.sh` chọn theo `$ARCH` khi flash và xóa thư mục tạm).
 */
object KaoriosPayloadAssets {

    const val OFFLINE_TAG = "v2.0.6.4-g2d136e7"
    const val OFFLINE_FRAMEWORK_COMMIT = "2d136e7"
    const val DEX_ASSET_PATH = "kaorios-payload/classes.dex"
    private const val CUSTOM_BACKEND_DIR = "custom-backend-payload"

    val NATIVE_LIB_RELATIVE_PATHS = BackendBundle.NATIVE_LIB_RELATIVE_PATHS

    fun customBackendDir(ctx: Context): File = File(ctx.filesDir, CUSTOM_BACKEND_DIR)

    fun importBackendZip(
        ctx: Context,
        uri: Uri,
        displayName: String? = null
    ): BackendBundle.Metadata {
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: FileIo.queryDisplayName(ctx.contentResolver, uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "backend.zip"
        val tmpZip = File.createTempFile("backend_import.", ".zip", ctx.cacheDir)
        try {
            FileIo.copyUriToFile(ctx.contentResolver, uri, tmpZip)
            return importBackendZipFile(ctx, tmpZip, resolvedName)
        } finally {
            runCatching { Files.deleteIfExists(tmpZip.toPath()) }
        }
    }

    fun importBackendZipFile(
        ctx: Context,
        zipFile: File,
        displayName: String = zipFile.name
    ): BackendBundle.Metadata {
        val parent = FileIo.ensureDir(ctx.filesDir)
        val target = customBackendDir(ctx)
        val staging = File(parent, "$CUSTOM_BACKEND_DIR.staging.${System.nanoTime()}")
        val backup = File(parent, "$CUSTOM_BACKEND_DIR.backup.${System.nanoTime()}")
        try {
            val extracted = BackendBundle.inspectAndExtract(zipFile, staging, displayName)
            var backedUp = false
            try {
                if (target.exists()) {
                    if (!target.renameTo(backup)) {
                        FileIo.deleteRecursively(target)
                    } else {
                        backedUp = true
                    }
                }
                if (!staging.renameTo(target)) {
                    throw IllegalStateException("Failed to activate imported backend directory")
                }
                if (backedUp) {
                    runCatching { FileIo.deleteRecursively(backup) }
                }
            } catch (swapError: Throwable) {
                if (backedUp && !target.exists() && backup.exists()) {
                    runCatching { backup.renameTo(target) }
                }
                throw swapError
            }
            LogSink.i(
                "Payload",
                "Imported custom backend ZIP '$displayName' (${extracted.metadata.summaryLabel()}, tag=${extracted.metadata.displayTag(OFFLINE_TAG)})"
            )
            return extracted.metadata
        } finally {
            runCatching { FileIo.deleteRecursively(staging) }
            runCatching { FileIo.deleteRecursively(backup) }
        }
    }

    fun clearCustomBackend(ctx: Context) {
        val target = customBackendDir(ctx)
        if (target.exists()) {
            FileIo.deleteRecursively(target)
            LogSink.i("Payload", "Cleared custom backend payload; reverted to built-in $OFFLINE_TAG")
        }
    }

    fun getCustomBackendMetadata(ctx: Context): BackendBundle.Metadata? {
        val dir = customBackendDir(ctx)
        val meta = BackendBundle.readPersistedMetadata(dir) ?: return null
        if (meta.hasDex) {
            val dex = File(dir, BackendBundle.DEX_CANONICAL_PATH)
            if (!dex.isFile || dex.length() == 0L) return null
        }
        val specByAbi = BackendBundle.ABI_SPECS.associateBy { it.abi }
        for (abi in meta.nativeAbis) {
            val spec = specByAbi[abi] ?: return null
            val so = File(dir, spec.canonicalPath)
            if (!so.isFile || so.length() == 0L) return null
        }
        if (!meta.hasDex && meta.nativeAbis.isEmpty()) return null
        return meta
    }

    fun activeTag(ctx: Context): String =
        BackendBundle.resolveEffectiveTag(getCustomBackendMetadata(ctx), OFFLINE_TAG)

    fun activeCommit(ctx: Context): String =
        getCustomBackendMetadata(ctx)?.commit?.takeIf { it.isNotBlank() } ?: OFFLINE_FRAMEWORK_COMMIT

    fun extractPayloadDex(ctx: Context, cacheDir: File = File(ctx.cacheDir, "offline-payload")): File {
        val dir = FileIo.ensureDir(cacheDir)
        val dest = File(dir, "kaorios_classes.dex")
        val tmp = File.createTempFile("kaorios_classes.", ".tmp", dir)
        val customDex = File(customBackendDir(ctx), BackendBundle.DEX_CANONICAL_PATH)
        val useCustom = customDex.isFile && customDex.length() > 0L
        try {
            if (useCustom) {
                customDex.inputStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        FileIo.copy(input, output)
                        runCatching { output.fd.sync() }
                    }
                }
                LogSink.i("Payload", "Using custom backend classes.dex (${tmp.length()} B)")
            } else {
                ctx.assets.open(DEX_ASSET_PATH).use { input ->
                    FileOutputStream(tmp).use { output ->
                        FileIo.copy(input, output)
                        runCatching { output.fd.sync() }
                    }
                }
            }
            require(tmp.isFile && tmp.length() > 0L) {
                "Bundled offline payload DEX is missing or empty: $DEX_ASSET_PATH"
            }
            FileIo.moveAtomically(tmp, dest)
            return dest
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(tmp.toPath()) }
            throw t
        }
    }

    fun readNativeLibBytes(ctx: Context, relPath: String): ByteArray {
        val customSo = File(customBackendDir(ctx), relPath)
        if (customSo.isFile && customSo.length() > 0L) {
            LogSink.d("Payload", "Using custom backend native lib: $relPath (${customSo.length()} B)")
            return customSo.readBytes()
        }
        return ctx.assets.open("kaorios-payload/$relPath").use { it.readBytes() }
    }
}
