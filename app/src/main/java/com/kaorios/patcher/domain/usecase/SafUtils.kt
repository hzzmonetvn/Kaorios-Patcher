package com.kaorios.patcher.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.kaorios.patcher.data.log.LogSink
import com.kaorios.patcher.util.FileIo
import java.io.File

object SafUtils {

    fun exportFilesToTree(ctx: Context, treeUri: Uri, files: List<File>) {
        val root = DocumentFile.fromTreeUri(ctx, treeUri)
            ?: error("Cannot open tree uri $treeUri")
        val existing = root.listFiles().toMutableList()
        files.forEach { src ->
            val names = existing.mapNotNull { it.name }.toSet()
            val name = generateSequence(0) { it + 1 }.map { index ->
                if (index == 0) src.name else {
                    val extension = src.extension
                    "${src.nameWithoutExtension} ($index)" + if (extension.isEmpty()) "" else ".$extension"
                }
            }.first { it !in names }
            val mime = mimeFor(name)
            src.inputStream().use { ins ->
                val doc = root.createFile(mime, name)
                    ?: root.createFile("application/octet-stream", name)
                    ?: error("Cannot create file $name in $treeUri")
                check(existing.none { it.uri == doc.uri }) { "Provider did not create a new document for $name" }
                try {
                    ctx.contentResolver.openOutputStream(doc.uri)?.use { out ->
                        FileIo.copy(ins, out)
                    } ?: error("Cannot open OutputStream for ${doc.uri}")
                } catch (error: Exception) {
                    runCatching { doc.delete() }
                    throw error
                }
                existing.add(doc)
                LogSink.i("Saf", "Exported ${src.name} as ${doc.name ?: name} -> ${doc.uri}")
            }
        }
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jar" -> "application/java-archive"
        "zip" -> "application/zip"
        "dex" -> "application/octet-stream"
        "apk" -> "application/vnd.android.package-archive"
        "json" -> "application/json"
        "txt", "log" -> "text/plain"
        else -> "application/octet-stream"
    }
}
