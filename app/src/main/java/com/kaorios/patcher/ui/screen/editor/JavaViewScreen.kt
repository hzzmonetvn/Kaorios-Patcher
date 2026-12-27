package com.kaorios.patcher.ui.screen.editor

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kaorios.patcher.R
import com.kaorios.patcher.data.log.LogSink
import com.kaorios.patcher.data.workspace.DexEditedStore
import com.kaorios.patcher.editor.JavaViewRequest
import com.kaorios.patcher.editor.Smali2Java
import com.kaorios.patcher.ui.component.PatcherBackButton
import com.kaorios.patcher.ui.component.PatcherCard
import com.kaorios.patcher.ui.component.PatcherDivider
import com.kaorios.patcher.ui.component.PatcherGutter
import com.kaorios.patcher.ui.component.PatcherScaffold
import com.kaorios.patcher.ui.component.PatcherTextField
import com.kaorios.patcher.ui.component.PatcherTopBarActionButton
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

@Composable
fun JavaViewScreen(filePath: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var content by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val initialSubtitle = stringResource(R.string.java_view_subtitle_translating)
    var subtitle by remember { mutableStateOf(initialSubtitle) }
    var showSearchBar by remember { mutableStateOf(false) }

    val editorRef = remember { EditorHolder() }
    val scheme = MiuixTheme.colorScheme

    LaunchedEffect(filePath) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val payload = JavaViewRequest.consume()
                    val files = payload?.files?.takeIf { it.isNotEmpty() }
                        ?: listOf(File(filePath))
                    val primary = payload?.primary ?: File(filePath)
                    val version = payload?.dexVersion ?: resolveDexVersion(primary)
                    val hint = deriveHint(primary)
                    val smaliTexts = files.map { it.readText() }
                    LogSink.i("JavaView", "Translating ${files.size} file(s), primary=${primary.name}, hint=$hint")
                    Smali2Java.translate(smaliTexts, version, hint)
                }
            }.onSuccess { r ->
                content = r.primaryCode
                subtitle = "${r.primaryType} • ${r.classCount} class"
            }.onFailure { t ->
                LogSink.e("JavaView", "decompile fail", t)
                error = t.message ?: t.toString()
            }
        }
    }

    PatcherScaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(scheme.background)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PatcherBackButton(onClick = onBack)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = File(filePath).nameWithoutExtension,
                            style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MiuixTheme.textStyles.footnote2,
                            color = scheme.onSurfaceSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    PatcherTopBarActionButton(
                        onClick = { showSearchBar = !showSearchBar },
                        enabled = content != null,
                        icon = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.cd_search),
                        tint = if (showSearchBar) scheme.primary else scheme.onSurface
                    )
                }
                PatcherDivider()
            }
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .navigationBarsPadding()
                .imePadding()
        ) {
            when {
                content != null -> {
                    JavaCodeView(
                        code = content!!,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        holder = editorRef
                    )
                    if (showSearchBar) {
                        PatcherDivider()
                        JavaSearchBar(
                            onSearch = { q ->
                                if (q.isNotEmpty()) editorRef.editor?.searcher?.search(
                                    q, EditorSearcher.SearchOptions(true, true)
                                )
                            },
                            onPrev = { editorRef.editor?.searcher?.gotoPrevious() },
                            onNext = { editorRef.editor?.searcher?.gotoNext() },
                            onClose = { showSearchBar = false }
                        )
                    }
                }
                error != null -> Column(
                    modifier = Modifier.fillMaxSize().padding(PatcherGutter),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PatcherCard(contentPadding = PaddingValues(16.dp)) {
                        Text(
                            text = stringResource(R.string.java_view_fail_title),
                            color = scheme.error,
                            style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = error!!,
                            modifier = Modifier.padding(top = 8.dp),
                            color = scheme.error,
                            style = MiuixTheme.textStyles.body2
                        )
                        Text(
                            text = stringResource(R.string.java_view_see_log),
                            modifier = Modifier.padding(top = 12.dp),
                            style = MiuixTheme.textStyles.footnote2,
                            color = scheme.onSurfaceSecondary
                        )
                    }
                }
                else -> Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = scheme.primary)
                        Text(
                            text = stringResource(R.string.java_view_loading),
                            style = MiuixTheme.textStyles.body2,
                            color = scheme.onSurfaceSecondary
                        )
                    }
                }
            }
        }
    }
}

private class EditorHolder(var editor: CodeEditor? = null)

private fun resolveDexVersion(smaliFile: File): Int {
    var cur: File? = smaliFile.parentFile
    while (cur != null) {
        val parent = cur.parentFile ?: break
        if (parent.name.endsWith("_dex_decomp")) {
            val map = DexEditedStore.read(parent)
            return map[cur.name]?.version ?: 39
        }
        cur = parent
    }
    return 39
}

private fun deriveHint(file: File): String {
    val parts = mutableListOf<String>()
    var cur: File? = file
    while (cur != null) {
        val parent = cur.parentFile
        if (parent == null || parent.name.startsWith("classes", ignoreCase = true)) {
            val leaf = cur.name.removeSuffix(".smali").removeSuffix(".SMALI")
            parts.add(leaf)
            break
        }
        parts.add(cur.name)
        cur = parent
    }
    if (parts.isEmpty()) return ""
    return "L" + parts.reversed().joinToString("/") + ";"
}

@Composable
private fun JavaCodeView(
    code: String,
    modifier: Modifier = Modifier,
    holder: EditorHolder
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            CodeEditor(ctx).apply {
                typefaceText = Typeface.MONOSPACE
                setTextSize(13.5f)
                colorScheme = TextMateColorScheme.create(ThemeRegistry.getInstance())
                isEditable = false
                setText(code)
                isLineNumberEnabled = true
                isWordwrap = false
            }.also { holder.editor = it }
        },
        update = { editor ->
            if (editor.text.toString() != code) editor.setText(code)
        }
    )
    DisposableEffect(Unit) {
        onDispose {
            holder.editor?.release()
            holder.editor = null
        }
    }
}

@Composable
private fun JavaSearchBar(
    onSearch: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val scheme = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PatcherTextField(
            value = query,
            onValueChange = {
                query = it
                onSearch(it)
            },
            placeholder = stringResource(R.string.java_view_search_placeholder),
            textStyle = MiuixTheme.textStyles.body2,
            cornerRadius = 12.dp,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onPrev, enabled = query.isNotEmpty(), modifier = Modifier.size(38.dp)) {
            Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.cd_prev), tint = scheme.onSurface)
        }
        IconButton(onClick = onNext, enabled = query.isNotEmpty(), modifier = Modifier.size(38.dp)) {
            Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.cd_next), tint = scheme.onSurface)
        }
        IconButton(onClick = onClose, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close), tint = scheme.onSurface)
        }
    }
}
