package com.kaorios.patcher.ui.screen.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kaorios.patcher.R
import com.kaorios.patcher.editor.JavaViewRequest
import com.kaorios.patcher.editor.SmaliInstructionRepo
import com.kaorios.patcher.editor.SmaliParse
import com.kaorios.patcher.editor.SoraEditorState
import com.kaorios.patcher.editor.SoraSmaliEditor
import com.kaorios.patcher.editor.rememberSoraEditorState
import com.kaorios.patcher.ui.component.PatcherBackButton
import com.kaorios.patcher.ui.component.PatcherBadge
import com.kaorios.patcher.ui.component.PatcherCheckbox
import com.kaorios.patcher.ui.component.PatcherDialog
import com.kaorios.patcher.ui.component.PatcherDialogActionButton
import com.kaorios.patcher.ui.component.PatcherDivider
import com.kaorios.patcher.ui.component.PatcherScaffold
import com.kaorios.patcher.ui.component.PatcherSecondaryButton
import com.kaorios.patcher.ui.component.PatcherTextField
import com.kaorios.patcher.ui.component.PatcherTopBarActionButton
import com.kaorios.patcher.ui.theme.HyperCyan
import com.kaorios.patcher.ui.theme.LocalIsPatcherDarkTheme
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.widget.EditorSearcher
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File

private val SYMBOLS = listOf(
    "->", "{", "}", "(", ")", ",", ".", ";", "\"", "?", "+", "-", "*", "/", "<", ">", "[", "]", ":"
)

@Composable
fun SmaliEditorScreen(
    workDir: String,
    filePath: String,
    onBack: () -> Unit,
    onOpenJavaView: (String) -> Unit,
    onOpenSettings: () -> Unit,
    vm: SmaliEditorViewModel = viewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val editorState = rememberSoraEditorState()
    val snackbar = remember { SnackbarHostState() }

    var showSearchBar by remember { mutableStateOf(false) }
    var showJumpTo by remember { mutableStateOf(false) }
    var showInstructions by remember { mutableStateOf(false) }
    var showActions by remember { mutableStateOf(false) }
    var showMethodList by remember { mutableStateOf(false) }
    var showStringsList by remember { mutableStateOf(false) }
    var referenceDialog by remember { mutableStateOf<ReferenceResult?>(null) }
    var showDirtyConfirm by remember { mutableStateOf(false) }
    var savingAndExiting by remember { mutableStateOf(false) }
    var showCopyDialog by remember { mutableStateOf(false) }
    var showJavaViewPicker by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    val requestClose = {
        if (state.dirty) showDirtyConfirm = true else onBack()
    }

    BackHandler(enabled = true) { requestClose() }

    LaunchedEffect(filePath) { vm.load(workDir, filePath) }

    LaunchedEffect(state.info) {
        state.info?.let {
            snackbar.showSnackbar(it)
            vm.consumeInfo()
        }
    }

    val scheme = MiuixTheme.colorScheme
    val displayName = state.fileName.removeSuffix(".smali").removeSuffix(".SMALI")

    PatcherScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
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
                        .height(54.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PatcherBackButton(onClick = { requestClose() })
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showCopyDialog = true }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (state.dirty) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary)
                            )
                        }
                    }
                    PatcherTopBarActionButton(
                        onClick = { editorState.editor?.undo() },
                        icon = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.cd_undo)
                    )
                    PatcherTopBarActionButton(
                        onClick = { editorState.editor?.redo() },
                        icon = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.cd_redo)
                    )
                    PatcherTopBarActionButton(
                        onClick = { showSearchBar = !showSearchBar },
                        icon = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.cd_search),
                        tint = if (showSearchBar) scheme.primary else scheme.onSurface
                    )
                    PatcherTopBarActionButton(
                        onClick = { vm.save() },
                        icon = Icons.Filled.Save,
                        contentDescription = stringResource(R.string.action_save),
                        tint = if (state.dirty) scheme.primary else scheme.onSurface
                    )
                    Box {
                        PatcherTopBarActionButton(
                            onClick = { showActions = true },
                            icon = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more)
                        )
                        DropdownMenu(
                            expanded = showActions,
                            onDismissRequest = { showActions = false },
                            containerColor = scheme.surface
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_menu_method_list), color = scheme.onSurface) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.FormatListBulleted, null, tint = scheme.primary) },
                                onClick = { showActions = false; showMethodList = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_menu_string_list), color = scheme.onSurface) },
                                leadingIcon = { Icon(Icons.Filled.FormatQuote, null, tint = HyperCyan) },
                                onClick = { showActions = false; showStringsList = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_menu_jump_to_line), color = scheme.onSurface) },
                                onClick = { showActions = false; showJumpTo = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_menu_jump_reference), color = scheme.onSurface) },
                                leadingIcon = { Icon(Icons.Filled.DataObject, null, tint = scheme.primary) },
                                onClick = {
                                    showActions = false
                                    referenceDialog = resolveReferenceAtCursor(editorState, vm)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_menu_smali_instructions), color = scheme.onSurface) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.HelpOutline, null, tint = scheme.onSurfaceSecondary) },
                                onClick = { showActions = false; showInstructions = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_menu_translate_java), color = scheme.onSurface) },
                                leadingIcon = { Icon(Icons.Filled.DataObject, null, tint = HyperCyan) },
                                onClick = {
                                    showActions = false
                                    showJavaViewPicker = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_menu_settings), color = scheme.onSurface) },
                                leadingIcon = { Icon(Icons.Filled.Settings, null, tint = scheme.onSurfaceSecondary) },
                                onClick = { showActions = false; onOpenSettings() }
                            )
                        }
                    }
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
            SoraSmaliEditor(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = editorState,
                text = state.content,
                prefs = state.prefs,
                onTextChanged = vm::onContentChanged
            )
            PatcherDivider()
            if (showSearchBar) {
                SearchBar(
                    onSearch = { q ->
                        if (q.isNotBlank()) editorState.editor?.searcher?.search(
                            q, EditorSearcher.SearchOptions(true, true)
                        )
                    },
                    onNext = { editorState.editor?.searcher?.gotoNext() },
                    onPrev = { editorState.editor?.searcher?.gotoPrevious() },
                    onReplace = { r -> editorState.editor?.searcher?.replaceThis(r) },
                    onReplaceAll = { r -> editorState.editor?.searcher?.replaceAll(r) },
                    onClose = { showSearchBar = false }
                )
                PatcherDivider()
            }
            SymbolBar(onInsert = { sym -> editorState.editor?.insertText(sym, 0) })
        }
    }

    if (showJavaViewPicker) {
        ClassSiblingPickerDialog(
            primaryFilePath = state.filePath,
            onDismiss = { showJavaViewPicker = false },
            onConfirm = { selected ->
                showJavaViewPicker = false
                val primary = File(state.filePath)
                JavaViewRequest.pending = JavaViewRequest.Payload(
                    files = selected,
                    primary = primary,
                    dexVersion = state.dexVersion
                )
                onOpenJavaView(state.filePath)
            }
        )
    }

    if (showCopyDialog) {
        CopyFileNameDialog(
            fileName = state.fileName,
            descriptor = deriveTypeDescriptor(state.filePath, state.content),
            onCopy = { text ->
                clipboard.setText(AnnotatedString(text))
                showCopyDialog = false
            },
            onDismiss = { showCopyDialog = false }
        )
    }

    if (showJumpTo) {
        JumpToLineDialog(
            onDismiss = { showJumpTo = false },
            onGo = { line -> jumpToLine(editorState, line) }
        )
    }

    if (showInstructions) {
        SmaliInstructionsDialog(
            onDismiss = { showInstructions = false },
            onPick = { name ->
                editorState.editor?.insertText(name, 0)
                showInstructions = false
            }
        )
    }

    if (showMethodList) {
        MethodListDialog(
            methods = state.methods,
            onDismiss = { showMethodList = false },
            onJump = { line ->
                jumpToLine(editorState, line + 1)
                showMethodList = false
            }
        )
    }

    if (showStringsList) {
        StringListDialog(
            strings = state.strings,
            onDismiss = { showStringsList = false },
            onJump = { line ->
                jumpToLine(editorState, line + 1)
                showStringsList = false
            }
        )
    }

    referenceDialog?.let { ref ->
        ReferenceDialog(
            ref = ref,
            onDismiss = { referenceDialog = null }
        )
    }

    if (showDirtyConfirm) {
        PatcherDialog(
            onDismissRequest = { showDirtyConfirm = false },
            title = { Text(stringResource(R.string.editor_dirty_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.editor_dirty_confirm_body_fmt, state.fileName))
                    PatcherSecondaryButton(
                        onClick = {
                            showDirtyConfirm = false
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.editor_dirty_discard))
                    }
                }
            },
            confirmButton = {
                PatcherDialogActionButton(
                    enabled = !savingAndExiting,
                    onClick = {
                        showDirtyConfirm = false
                        savingAndExiting = true
                        vm.saveAndExit { ok ->
                            savingAndExiting = false
                            if (ok) onBack()
                        }
                    }
                ) { Text(stringResource(R.string.editor_dirty_save_exit)) }
            },
            dismissButton = {
                PatcherDialogActionButton(onClick = { showDirtyConfirm = false }) {
                    Text(stringResource(R.string.action_stay))
                }
            }
        )
    }
}

private fun jumpToLine(state: SoraEditorState, oneBased: Int) {
    val ed = state.editor ?: return
    val content: Content = ed.text
    val safe = oneBased.coerceIn(1, content.lineCount)
    ed.setSelection(safe - 1, 0)
    ed.ensureSelectionVisible()
}

private data class ReferenceResult(
    val line: String,
    val methodRef: SmaliParse.MethodInvokeRef?,
    val fieldRef: SmaliParse.FieldAccessRef?,
    val resolvedPath: String?
)

private fun resolveReferenceAtCursor(
    state: SoraEditorState,
    vm: SmaliEditorViewModel
): ReferenceResult? {
    val editor = state.editor ?: return null
    val cursor = editor.cursor
    val line = cursor.leftLine
    val lineText = editor.text.getLineString(line)
    val methodRef = SmaliParse.parseInvoke(lineText)
    val fieldRef = SmaliParse.parseFieldAccess(lineText)
    val ownerType = methodRef?.ownerType ?: fieldRef?.ownerType
    val resolvedFile = ownerType?.let { vm.resolveTypeToFile(it) }
    return ReferenceResult(
        line = lineText.trim(),
        methodRef = methodRef,
        fieldRef = fieldRef,
        resolvedPath = resolvedFile?.absolutePath
    )
}

@Composable
private fun ReferenceDialog(
    ref: ReferenceResult,
    onDismiss: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    PatcherDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_reference_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    ref.line,
                    fontFamily = FontFamily.Monospace,
                    style = MiuixTheme.textStyles.footnote2,
                    color = scheme.onSurface
                )
                when {
                    ref.methodRef != null -> {
                        Text(stringResource(R.string.editor_reference_method_invoke), fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.editor_ref_owner_line, ref.methodRef.ownerType))
                        Text(stringResource(R.string.editor_ref_name_line, ref.methodRef.name))
                        Text(stringResource(R.string.editor_ref_desc_line, ref.methodRef.descriptor))
                    }
                    ref.fieldRef != null -> {
                        Text(stringResource(R.string.editor_reference_field_access), fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.editor_ref_owner_line, ref.fieldRef.ownerType))
                        Text(stringResource(R.string.editor_ref_name_line, ref.fieldRef.name))
                        Text(stringResource(R.string.editor_ref_type_line, ref.fieldRef.type))
                    }
                    else -> Text(stringResource(R.string.editor_reference_not_found))
                }
                if (ref.resolvedPath != null) {
                    Text(
                        stringResource(R.string.editor_reference_resolved_fmt, ref.resolvedPath),
                        style = MiuixTheme.textStyles.footnote2,
                        color = scheme.primary
                    )
                } else if (ref.methodRef != null || ref.fieldRef != null) {
                    Text(
                        stringResource(R.string.editor_reference_unresolved),
                        style = MiuixTheme.textStyles.footnote2,
                        color = scheme.error
                    )
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun SymbolBar(onInsert: (String) -> Unit) {
    val scroll = rememberScrollState()
    val scheme = MiuixTheme.colorScheme
    val dark = LocalIsPatcherDarkTheme.current
    val keyBg = if (dark) Color(0xFF2C2C2E) else Color.White
    val keyBorder = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.background)
            .height(48.dp)
            .horizontalScroll(scroll)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SYMBOLS.forEach { sym ->
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(keyBg)
                    .border(0.75.dp, keyBorder, RoundedCornerShape(10.dp))
                    .clickable { onInsert(sym) }
                    .padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    sym,
                    style = MiuixTheme.textStyles.body2.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium
                    ),
                    color = scheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun SearchBar(
    onSearch: (String) -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onReplace: (String) -> Unit,
    onReplaceAll: (String) -> Unit,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    val findFocus = remember { FocusRequester() }
    val scheme = MiuixTheme.colorScheme

    LaunchedEffect(Unit) {
        delay(60)
        findFocus.requestFocus()
    }

    LaunchedEffect(query) {
        delay(220)
        onSearch(query)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PatcherTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.editor_search_find),
                textStyle = MiuixTheme.textStyles.body2,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                fieldModifier = Modifier.focusRequester(findFocus),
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PatcherTextField(
                value = replacement,
                onValueChange = { replacement = it },
                placeholder = stringResource(R.string.editor_search_replace),
                textStyle = MiuixTheme.textStyles.body2,
                cornerRadius = 12.dp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onReplace(replacement) }, enabled = query.isNotEmpty(), modifier = Modifier.size(38.dp)) {
                Icon(Icons.Filled.SwapHoriz, contentDescription = stringResource(R.string.cd_replace_one), tint = scheme.primary)
            }
            IconButton(onClick = { onReplaceAll(replacement) }, enabled = query.isNotEmpty(), modifier = Modifier.size(38.dp)) {
                Icon(Icons.Filled.FindReplace, contentDescription = stringResource(R.string.cd_replace_all), tint = scheme.primary)
            }
        }
    }
}

@Composable
private fun CopyFileNameDialog(
    fileName: String,
    descriptor: String,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val baseName = fileName.removeSuffix(".smali").removeSuffix(".SMALI")
    val scheme = MiuixTheme.colorScheme
    PatcherDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_copy_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceVariant.copy(alpha = 0.6f))
                        .clickable { onCopy(baseName) }
                        .padding(12.dp)
                ) {
                    Text(
                        stringResource(R.string.editor_copy_filename_label),
                        style = MiuixTheme.textStyles.footnote2,
                        color = scheme.onSurfaceSecondary
                    )
                    Text(baseName, fontFamily = FontFamily.Monospace, color = scheme.onSurface)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceVariant.copy(alpha = 0.6f))
                        .clickable { onCopy(descriptor) }
                        .padding(12.dp)
                ) {
                    Text(
                        stringResource(R.string.editor_copy_descriptor_label),
                        style = MiuixTheme.textStyles.footnote2,
                        color = scheme.onSurfaceSecondary
                    )
                    Text(descriptor, fontFamily = FontFamily.Monospace, color = scheme.onSurface)
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun JumpToLineDialog(onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    PatcherDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_jump_title)) },
        text = {
            PatcherTextField(
                value = text,
                onValueChange = { if (it.all(Char::isDigit)) text = it },
                label = stringResource(R.string.editor_jump_line_label)
            )
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = {
                val n = text.toIntOrNull() ?: 1
                onGo(n)
                onDismiss()
            }) { Text(stringResource(R.string.editor_jump_go)) }
        },
        dismissButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun SmaliInstructionsDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val allItems = remember { SmaliInstructionRepo.load(ctx) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, allItems) {
        if (query.isBlank()) allItems
        else allItems.filter { it.contains(query, ignoreCase = true) }
    }
    PatcherDialog(
        onDismissRequest = onDismiss,
        scrollableText = false,
        title = { Text(stringResource(R.string.editor_instructions_title_fmt, filtered.size)) },
        text = {
            Column(
                modifier = Modifier.heightIn(min = 200.dp, max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PatcherTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.editor_instructions_search)
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(filtered) { item ->
                        Text(
                            text = item,
                            fontFamily = FontFamily.Monospace,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onPick(item) }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun MethodListDialog(
    methods: List<SmaliParse.MethodEntry>,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, methods) {
        if (query.isBlank()) methods else methods.filter { it.signature.contains(query, true) }
    }
    val scheme = MiuixTheme.colorScheme
    PatcherDialog(
        onDismissRequest = onDismiss,
        scrollableText = false,
        title = { Text(stringResource(R.string.editor_method_list_title_fmt, filtered.size)) },
        text = {
            Column(
                modifier = Modifier.heightIn(min = 200.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PatcherTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.editor_method_list_search)
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(filtered) { m ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onJump(m.line) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                PatcherBadge(text = "L${m.line + 1}")
                                if (m.modifiers.isNotBlank()) {
                                    Text(
                                        m.modifiers,
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = HyperCyan
                                    )
                                }
                            }
                            Text(
                                "${m.name} ${m.descriptor}",
                                fontFamily = FontFamily.Monospace,
                                style = MiuixTheme.textStyles.footnote2,
                                color = scheme.onSurface,
                                modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun StringListDialog(
    strings: List<SmaliParse.StringEntry>,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, strings) {
        if (query.isBlank()) strings else strings.filter { it.value.contains(query, true) }
    }
    PatcherDialog(
        onDismissRequest = onDismiss,
        scrollableText = false,
        title = { Text(stringResource(R.string.editor_string_list_title_fmt, filtered.size)) },
        text = {
            Column(
                modifier = Modifier.heightIn(min = 200.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PatcherTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.editor_string_list_search)
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(filtered) { s ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onJump(s.line) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            PatcherBadge(text = "L${s.line + 1}")
                            Text(
                                "\"${s.value}\"",
                                fontFamily = FontFamily.Monospace,
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 3
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

private fun deriveTypeDescriptor(filePath: String, content: String): String {
    val classLine = content.lineSequence().firstOrNull { it.trimStart().startsWith(".class") }
    if (classLine != null) {
        val match = Regex("""L[\w$/]+;""").find(classLine)
        if (match != null) return match.value
    }
    val f = File(filePath)
    val parts = mutableListOf<String>()
    var cur: File? = f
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
    if (parts.isEmpty()) return "L?;"
    return "L" + parts.reversed().joinToString("/") + ";"
}

@Composable
private fun ClassSiblingPickerDialog(
    primaryFilePath: String,
    onDismiss: () -> Unit,
    onConfirm: (List<File>) -> Unit
) {
    val primaryFile = remember(primaryFilePath) { File(primaryFilePath) }
    val siblings: List<File> = remember(primaryFilePath) {
        val parent = primaryFile.parentFile ?: return@remember listOf(primaryFile)
        val baseName = primaryFile.name.removeSuffix(".smali").removeSuffix(".SMALI")
        val matched = parent.listFiles { f ->
            f.isFile && f.name.endsWith(".smali", ignoreCase = true) &&
                (f.name == primaryFile.name || f.name.startsWith("$baseName$", ignoreCase = false))
        } ?: emptyArray()
        (listOf(primaryFile) + matched.filter { it != primaryFile }.sortedBy { it.name })
            .distinctBy { it.absolutePath }
    }
    val selected = remember {
        mutableStateMapOf<String, Boolean>().apply {
            siblings.forEach { put(it.absolutePath, true) }
        }
    }
    val scheme = MiuixTheme.colorScheme
    PatcherDialog(
        onDismissRequest = onDismiss,
        scrollableText = false,
        title = { Text(stringResource(R.string.editor_class_sibling_title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(min = 180.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (siblings.size == 1) {
                        stringResource(R.string.editor_class_sibling_single_fmt, primaryFile.name)
                    } else {
                        stringResource(R.string.editor_class_sibling_multi_hint)
                    },
                    style = MiuixTheme.textStyles.body2,
                    color = scheme.onSurfaceSecondary
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(siblings, key = { it.absolutePath }) { f ->
                        val isPrimary = f == primaryFile
                        val checked = selected[f.absolutePath] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (!isPrimary) selected[f.absolutePath] = !checked
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PatcherCheckbox(
                                checked = checked,
                                onCheckedChange = { v -> if (!isPrimary) selected[f.absolutePath] = v },
                                enabled = !isPrimary
                            )
                            Spacer(Modifier.width(4.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    f.name.removeSuffix(".smali").removeSuffix(".SMALI"),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Normal,
                                    color = scheme.onSurface
                                )
                                if (isPrimary) {
                                    Text(
                                        stringResource(R.string.editor_class_sibling_primary),
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = scheme.primary
                                    )
                                }
                            }
                            Text(
                                "${f.length()}B",
                                style = MiuixTheme.textStyles.footnote2,
                                color = scheme.onSurfaceSecondary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = {
                val chosen = siblings.filter { selected[it.absolutePath] == true }
                    .ifEmpty { listOf(primaryFile) }
                onConfirm(chosen)
            }) {
                Text(stringResource(R.string.editor_class_sibling_confirm_fmt, selected.count { it.value }))
            }
        },
        dismissButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
