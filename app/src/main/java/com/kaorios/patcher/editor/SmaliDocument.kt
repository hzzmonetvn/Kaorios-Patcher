package com.kaorios.patcher.editor

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Publish a complete edit only after the workspace has recorded that the dex needs rebuilding. */
@Synchronized
internal fun saveSmaliDocument(file: File, originalText: String, text: String, markEdited: () -> Unit) {
    val target = file.absoluteFile
    val staged = File.createTempFile(".smali-edit-", ".tmp", target.parentFile)
    try {
        staged.writeText(text)
        check(target.readText() == originalText) { "Document changed on disk" }
        markEdited()
        Files.move(staged.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        staged.delete()
    }
}
