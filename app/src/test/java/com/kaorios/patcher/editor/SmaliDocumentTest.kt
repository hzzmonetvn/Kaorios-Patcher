package com.kaorios.patcher.editor

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SmaliDocumentTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun publishesEditAfterMarkingDex() {
        val file = folder.newFile("Example.smali").apply { writeText("original") }
        var marked = false

        saveSmaliDocument(file, "original", "edited") {
            assertEquals("original", file.readText())
            marked = true
        }

        assertEquals(true, marked)
        assertEquals("edited", file.readText())
        assertEquals(listOf(file.name), folder.root.list()!!.toList())
    }

    @Test fun metadataFailurePreservesOriginalAndCleansStagingFile() {
        val file = folder.newFile("Example.smali").apply { writeText("original") }

        assertThrows(IOException::class.java) {
            saveSmaliDocument(file, "original", "edited") { throw IOException("Write failed") }
        }

        assertEquals("original", file.readText())
        assertEquals(listOf(file.name), folder.root.list()!!.toList())
    }

    @Test fun refusesToOverwriteAnEditSavedFromAnotherEditor() {
        val file = folder.newFile("Example.smali").apply { writeText("newer edit") }
        var marked = false

        assertThrows(IllegalStateException::class.java) {
            saveSmaliDocument(file, "original", "older editor's changes") { marked = true }
        }

        assertFalse(marked)
        assertEquals("newer edit", file.readText())
        assertEquals(listOf(file.name), folder.root.list()!!.toList())
    }

    @Test fun deletedDocumentIsNotRecreatedSilently() {
        val file = File(folder.root, "Example.smali")

        assertThrows(IOException::class.java) {
            saveSmaliDocument(file, "original", "edited") { error("Should not mark the dex") }
        }

        assertFalse(file.exists())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }
}
