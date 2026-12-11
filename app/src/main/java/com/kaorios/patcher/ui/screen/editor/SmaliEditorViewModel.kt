package com.kaorios.patcher.ui.screen.editor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kaorios.patcher.R
import com.kaorios.patcher.data.log.LogSink
import com.kaorios.patcher.data.settings.EditorPrefs
import com.kaorios.patcher.data.workspace.DexEditedStore
import com.kaorios.patcher.editor.SmaliParse
import com.kaorios.patcher.editor.saveSmaliDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SmaliEditorViewModel(app: Application) : AndroidViewModel(app) {

    data class UiState(
        val filePath: String = "",
        val fileName: String = "",
        val workDir: String = "",
        val dexDirName: String? = null,
        val rootDecompDir: String? = null,
        val dexVersion: Int = 39,
        val loaded: Boolean = false,
        val content: String = "",
        val originalContent: String = "",
        val dirty: Boolean = false,
        val saving: Boolean = false,
        val info: String? = null,
        val prefs: EditorPrefs.Snapshot = EditorPrefs.Snapshot(),
        val methods: List<SmaliParse.MethodEntry> = emptyList(),
        val strings: List<SmaliParse.StringEntry> = emptyList()
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            EditorPrefs.flow(getApplication()).collect { prefs ->
                _state.value = _state.value.copy(prefs = prefs)
            }
        }
    }

    suspend fun load(workDirPath: String, filePath: String) {
        // The same destination is composed again after returning from settings or a reference.
        if (_state.value.loaded && _state.value.filePath == filePath) return
        val file = File(filePath)
        val document = try {
            withContext(Dispatchers.IO) {
                val text = file.readText()
                val (root, dexDir) = resolveDexContext(File(workDirPath), file)
                UiState(
                    filePath = filePath,
                    fileName = file.name,
                    workDir = workDirPath,
                    rootDecompDir = root?.absolutePath,
                    dexDirName = dexDir,
                    dexVersion = if (root != null && dexDir != null) {
                        DexEditedStore.read(root)[dexDir]?.version ?: 39
                    } else 39,
                    loaded = true,
                    content = text,
                    originalContent = text,
                    methods = SmaliParse.parseMethods(text),
                    strings = SmaliParse.parseStrings(text)
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LogSink.e("Editor", "Cannot read ${file.absolutePath}", error)
            _state.value = _state.value.copy(
                fileName = file.name,
                info = getApplication<Application>().getString(R.string.editor_open_failed_fmt, file.name)
            )
            return
        }
        _state.value = document.copy(prefs = _state.value.prefs)
        LogSink.i("Editor", "Opened ${file.absolutePath} (dex v${document.dexVersion})")
    }

    private fun resolveDexContext(workDir: File, file: File): Pair<File?, String?> {
        var cur: File? = file.parentFile
        while (cur != null) {
            val parent = cur.parentFile ?: break
            if (parent.absolutePath == workDir.absolutePath) break
            if (parent.name.endsWith("_dex_decomp")) {
                return parent to cur.name
            }
            cur = parent
        }
        return null to null
    }

    fun onContentChanged(newText: String) {
        val s = _state.value
        if (newText == s.content) return
        _state.value = s.copy(
            content = newText,
            dirty = newText != s.originalContent,
            methods = SmaliParse.parseMethods(newText),
            strings = SmaliParse.parseStrings(newText)
        )
    }

    fun save() = viewModelScope.async { saveCurrentDocument() }

    private suspend fun saveCurrentDocument(): Boolean {
        val s = _state.value
        if (!s.loaded || s.saving) return false
        if (!s.dirty) return true
        _state.value = s.copy(saving = true, info = null)
        return try {
            withContext(Dispatchers.IO) {
                saveSmaliDocument(File(s.filePath), s.originalContent, s.content) {
                    if (s.rootDecompDir != null && s.dexDirName != null) {
                        DexEditedStore.setEditedFlag(File(s.rootDecompDir), s.dexDirName, 1)
                    }
                }
            }
            val current = _state.value
            val stillDirty = current.content != s.content
            _state.value = current.copy(
                originalContent = s.content,
                dirty = stillDirty,
                info = getApplication<Application>().getString(R.string.editor_saved_info_fmt, s.fileName)
            )
            !stillDirty
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LogSink.e("Editor", "Save failed for ${s.filePath}", error)
            _state.value = _state.value.copy(
                info = getApplication<Application>().getString(R.string.editor_save_failed_fmt, s.fileName)
            )
            false
        } finally {
            _state.value = _state.value.copy(saving = false)
        }
    }

    fun consumeInfo() {
        _state.value = _state.value.copy(info = null)
    }

    /**
     * Tìm file smali tương ứng type trong cùng workspace.
     * Ví dụ Lcom/foo/Bar; → tìm trong tất cả *_dex_decomp/<classesN>/com/foo/Bar.smali
     */
    fun resolveTypeToFile(type: String): File? {
        val workDir = File(_state.value.workDir)
        val rel = SmaliParse.typeToSmaliRelPath(type)
        val workPath = runCatching { workDir.canonicalFile.toPath() }.getOrNull() ?: return null
        val decompDirs = workDir.listFiles { f -> f.isDirectory && f.name.endsWith("_dex_decomp") }
            ?: return null
        for (dir in decompDirs) {
            val subDirs = dir.listFiles { f -> f.isDirectory } ?: continue
            for (sub in subDirs) {
                val subPath = runCatching { sub.canonicalFile.toPath() }.getOrNull() ?: continue
                if (!subPath.startsWith(workPath)) continue
                val file = runCatching { File(sub, rel).canonicalFile }.getOrNull() ?: continue
                if (file.toPath().startsWith(subPath) && file.isFile) return file
            }
        }
        return null
    }
}
