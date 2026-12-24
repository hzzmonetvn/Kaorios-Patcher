package com.kaorios.patcher.data.dex

import com.kaorios.patcher.data.log.LogSink
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.util.DexUtil
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

object DexIo {
    const val DEFAULT_DEX_VERSION = 39
    private const val DEX_HEADER_SIZE = 112

    data class LoadedDex(val version: Int, val dex: DexBackedDexFile)

    fun read(file: File): ByteArray = file.readBytes()

    fun load(bytes: ByteArray): LoadedDex {
        val version = try {
            DexUtil.verifyDexHeader(bytes, 0)
        } catch (e: Exception) {
            LogSink.w("DexIo", "verifyDexHeader failed, fallback to $DEFAULT_DEX_VERSION", e)
            DEFAULT_DEX_VERSION
        }
        val dex = DexBackedDexFile.fromInputStream(
            Opcodes.forDexVersion(version),
            ByteArrayInputStream(bytes)
        )
        return LoadedDex(version, dex)
    }

    /** Streams directly from disk to avoid holding an extra full-DEX ByteArray in RAM. */
    fun load(file: File): LoadedDex {
        val header = ByteArray(DEX_HEADER_SIZE)
        var filled = 0
        FileInputStream(file).use { ins ->
            while (filled < DEX_HEADER_SIZE) {
                val n = ins.read(header, filled, DEX_HEADER_SIZE - filled)
                if (n < 0) break
                filled += n
            }
        }
        val version = try {
            if (filled >= DEX_HEADER_SIZE) DexUtil.verifyDexHeader(header, 0) else DEFAULT_DEX_VERSION
        } catch (e: Exception) {
            LogSink.w("DexIo", "verifyDexHeader failed, fallback to $DEFAULT_DEX_VERSION", e)
            DEFAULT_DEX_VERSION
        }
        val dex = BufferedInputStream(FileInputStream(file), 64 * 1024).use { ins ->
            DexBackedDexFile.fromInputStream(Opcodes.forDexVersion(version), ins)
        }
        return LoadedDex(version, dex)
    }
}
