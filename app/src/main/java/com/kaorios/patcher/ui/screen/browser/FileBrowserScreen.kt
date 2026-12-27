package com.kaorios.patcher.ui.screen.browser

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kaorios.patcher.R
import com.kaorios.patcher.data.log.LogPasteUploader
import com.kaorios.patcher.data.settings.EditorPrefs
import com.kaorios.patcher.domain.actions.AutoPatchPlan
import com.kaorios.patcher.domain.model.WorkMode
import com.kaorios.patcher.domain.usecase.BuildUseCase
import com.kaorios.patcher.ui.component.AndroidVersionSelector
import com.kaorios.patcher.ui.component.ErrorLogShareRow
import com.kaorios.patcher.ui.component.PatcherBackButton
import com.kaorios.patcher.ui.component.PatcherBadge
import com.kaorios.patcher.ui.component.PatcherCheckbox
import com.kaorios.patcher.ui.component.PatcherDialog
import com.kaorios.patcher.ui.component.PatcherDialogActionButton
import com.kaorios.patcher.ui.component.PatcherDivider
import com.kaorios.patcher.ui.component.PatcherScaffold
import com.kaorios.patcher.ui.component.PatcherSecondaryButton
import com.kaorios.patcher.ui.component.PatcherSwitch
import com.kaorios.patcher.ui.component.PatcherTextField
import com.kaorios.patcher.ui.component.PatcherTopBar
import com.kaorios.patcher.ui.component.PatcherTopBarActionButton
import com.kaorios.patcher.ui.theme.HyperCyan
import com.kaorios.patcher.ui.theme.HyperRed
import com.kaorios.patcher.ui.theme.LocalIsPatcherDarkTheme
import kotlinx.coroutines.launch
import java.io.File
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileBrowserScreen(
    workDir: String,
    onBack: () -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenLog: () -> Unit,
    vm: FileBrowserViewModel = viewModel()
) {
    val ctx = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(workDir) { vm.load(workDir) }

    var actionMenuExpanded by remember { mutableStateOf(false) }
    var showBuildDialog by remember { mutableStateOf(false) }
    var showDexMarkDialog by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showImportRootPicker by remember { mutableStateOf(false) }
    var showAutoPatchDialog by remember { mutableStateOf(false) }
    var selectedAndroidVersion by remember {
        mutableIntStateOf(AutoPatchPlan.sdkIntToAndroidVersion(Build.VERSION.SDK_INT))
    }
    var searchExpanded by remember { mutableStateOf(false) }
    var pendingQuery by remember { mutableStateOf("") }
    var importTargetRoot by remember { mutableStateOf<File?>(null) }
    var uploadingLog by remember { mutableStateOf(false) }
    var errorDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    val editorPrefs by EditorPrefs.flow(ctx).collectAsState(initial = EditorPrefs.Snapshot())

    var pendingBuildKind by remember { mutableStateOf<BuildUseCase.BuildKind?>(null) }
    var pendingIncludeToolboxApk by remember { mutableStateOf(false) }

    val actionState by vm.actionState.collectAsStateWithLifecycle()
    LaunchedEffect(actionState.results, actionState.error, actionState.running) {
        if (actionState.running) return@LaunchedEffect
        val err = actionState.error
        if (err != null) {
            errorDialog = ctx.getString(R.string.error_patch_failed_title) to
                ctx.getString(R.string.actions_error_fmt, err)
            vm.consumeActionResults()
        } else if (actionState.results.isNotEmpty()) {
            val okCount = actionState.results.count { it.ok }
            val ver = actionState.androidVersion ?: AutoPatchPlan.sdkIntToAndroidVersion(Build.VERSION.SDK_INT)
            snackbar.showSnackbar(
                ctx.getString(
                    R.string.auto_patch_done_fmt,
                    ver,
                    okCount,
                    actionState.results.size
                )
            )
            vm.consumeActionResults()
        }
    }

    BackHandler(enabled = true) {
        when {
            state.selectionMode -> vm.clearSelection()
            searchExpanded -> {
                searchExpanded = false
                pendingQuery = ""
                vm.clearQuery()
            }
            else -> showExitConfirm = true
        }
    }

    val treePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val kind = pendingBuildKind ?: BuildUseCase.BuildKind.JAR
        val includeApk = pendingIncludeToolboxApk
        pendingBuildKind = null
        pendingIncludeToolboxApk = false
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            vm.build(uri, kind, includeApk)
        }
    }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val root = importTargetRoot
        if (uri != null && root != null) {
            vm.importDex(root, uri) { _, msg ->
                scope.launch { snackbar.showSnackbar(msg) }
            }
        }
        importTargetRoot = null
    }

    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            vm.exportSelectedAsDex(uri) { _, msg -> scope.launch { snackbar.showSnackbar(msg) } }
        }
    }

    LaunchedEffect(state.buildDone, state.buildError) {
        state.buildDone?.let { snackbar.showSnackbar(it); vm.consumeBuildNotice() }
        state.buildError?.let {
            errorDialog = ctx.getString(R.string.error_build_failed_title) to
                ctx.getString(R.string.build_fail_fmt, it)
            vm.consumeBuildNotice()
        }
    }
    LaunchedEffect(state.toast) {
        state.toast?.let { snackbar.showSnackbar(it); vm.consumeToast() }
    }

    val scheme = MiuixTheme.colorScheme

    PatcherScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PatcherTopBar(
                title = if (state.selectionMode) {
                    stringResource(R.string.browser_title_selection_fmt, state.selectedKeys.size)
                } else {
                    stringResource(R.string.browser_title_workspace)
                },
                navigationIcon = {
                    if (state.selectionMode) {
                        PatcherBackButton(
                            onClick = { vm.clearSelection() },
                            icon = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_clear)
                        )
                    } else {
                        PatcherBackButton(onClick = { showExitConfirm = true })
                    }
                },
                actions = {
                    if (uploadingLog) {
                        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = scheme.primary
                            )
                        }
                    } else {
                        PatcherTopBarActionButton(
                            onClick = {
                                if (uploadingLog) return@PatcherTopBarActionButton
                                uploadingLog = true
                                scope.launch {
                                    val msg = LogPasteUploader.shareCurrentLogMessage(ctx, editorPrefs.logPasteProvider)
                                    uploadingLog = false
                                    snackbar.showSnackbar(msg)
                                }
                            },
                            icon = Icons.Filled.Share,
                            contentDescription = stringResource(R.string.cd_save_log)
                        )
                    }
                    PatcherTopBarActionButton(
                        onClick = { showBuildDialog = true },
                        icon = Icons.Filled.Build,
                        contentDescription = stringResource(R.string.cd_build),
                        tint = scheme.primary
                    )
                    Box {
                        PatcherTopBarActionButton(
                            onClick = { actionMenuExpanded = true },
                            icon = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more)
                        )
                        DropdownMenu(
                            expanded = actionMenuExpanded,
                            onDismissRequest = { actionMenuExpanded = false },
                            containerColor = scheme.surface
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            stringResource(R.string.browser_menu_toggle_virtual),
                                            modifier = Modifier.weight(1f),
                                            color = scheme.onSurface
                                        )
                                        PatcherSwitch(
                                            checked = state.virtualMerge,
                                            onCheckedChange = {
                                                actionMenuExpanded = false
                                                vm.toggleVirtualMerge()
                                            }
                                        )
                                    }
                                },
                                onClick = {
                                    actionMenuExpanded = false
                                    vm.toggleVirtualMerge()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.browser_menu_log), color = scheme.onSurface) },
                                onClick = { actionMenuExpanded = false; onOpenLog() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.browser_menu_mark_dex), color = scheme.onSurface) },
                                onClick = {
                                    actionMenuExpanded = false
                                    showDexMarkDialog = true
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .navigationBarsPadding()
        ) {
            BrowserToolbar(
                searchExpanded = searchExpanded,
                onToggleSearch = {
                    searchExpanded = !searchExpanded
                    if (!searchExpanded) {
                        pendingQuery = ""
                        vm.clearQuery()
                        keyboard?.hide()
                    }
                },
                selectionCount = state.selectedKeys.size,
                onImport = {
                    val roots = state.roots.map { it.rootDecompDir }
                    when {
                        roots.isEmpty() -> {
                            scope.launch {
                                snackbar.showSnackbar(ctx.getString(R.string.browser_no_workspace_snackbar))
                            }
                        }
                        roots.size == 1 -> {
                            importTargetRoot = roots[0]
                            importPicker.launch(arrayOf("*/*"))
                        }
                        else -> showImportRootPicker = true
                    }
                },
                onDelete = { showDeleteConfirm = true },
                onExport = {
                    exportPicker.launch("merged_${System.currentTimeMillis()}.dex")
                },
                onActions = { showAutoPatchDialog = true },
                showActions = state.mode == WorkMode.KAORIOS_PATCHER,
                actionsRunning = actionState.running
            )

            AnimatedVisibility(searchExpanded) {
                PatcherTextField(
                    value = pendingQuery,
                    onValueChange = { pendingQuery = it },
                    placeholder = stringResource(R.string.browser_search_placeholder),
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (pendingQuery.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    pendingQuery = ""
                                    vm.clearQuery()
                                    keyboard?.hide()
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_clear),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        vm.submitQuery(pendingQuery.trim())
                        keyboard?.hide()
                    }),
                    cornerRadius = 18.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (state.query.isNotBlank()) {
                Text(
                    text = stringResource(
                        R.string.browser_search_count_fmt,
                        state.query,
                        state.visibleNodes.size
                    ),
                    style = MiuixTheme.textStyles.footnote2,
                    color = scheme.onSurfaceSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            AnimatedVisibility(state.building || state.searching || state.loading) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp)),
                        color = scheme.primary,
                        trackColor = scheme.primary.copy(alpha = 0.16f)
                    )
                    Text(
                        text = when {
                            state.loading -> stringResource(R.string.browser_loading)
                            state.searching -> stringResource(R.string.browser_searching_fmt, state.query)
                            else -> state.buildStage
                        },
                        style = MiuixTheme.textStyles.footnote2,
                        color = scheme.onSurfaceSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            PatcherDivider()

            when {
                state.visibleNodes.isEmpty() && !state.loading -> EmptyBrowser(state)
                state.mode == WorkMode.KAORIOS_PATCHER && state.query.isBlank() ->
                    SplitTree(state, vm, onOpenFile)
                else -> SingleTree(state, vm, onOpenFile)
            }
        }
    }

    if (showExitConfirm) {
        PatcherDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text(stringResource(R.string.browser_exit_confirm_title)) },
            text = { Text(stringResource(R.string.browser_exit_confirm_body)) },
            confirmButton = {
                PatcherDialogActionButton(onClick = { showExitConfirm = false; onBack() }) {
                    Text(stringResource(R.string.action_exit))
                }
            },
            dismissButton = {
                PatcherDialogActionButton(onClick = { showExitConfirm = false }) {
                    Text(stringResource(R.string.action_stay))
                }
            }
        )
    }

    if (showBuildDialog) {
        if (state.mode == WorkMode.KAORIOS_PATCHER) {
            PatcherDialog(
                onDismissRequest = { showBuildDialog = false },
                title = { Text(stringResource(R.string.browser_build_dialog_kaorios_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.browser_build_desc_jar),
                            style = MiuixTheme.textStyles.body2
                        )
                        Text(
                            stringResource(R.string.browser_build_desc_module),
                            style = MiuixTheme.textStyles.body2
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val next = !editorPrefs.includeToolboxApk
                                    scope.launch {
                                        EditorPrefs.update(ctx) { copy(includeToolboxApk = next) }
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            PatcherCheckbox(
                                checked = editorPrefs.includeToolboxApk,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        EditorPrefs.update(ctx) { copy(includeToolboxApk = checked) }
                                    }
                                }
                            )
                            Column(Modifier.weight(1f).padding(start = 4.dp, top = 6.dp)) {
                                Text(
                                    stringResource(R.string.browser_build_include_toolbox_apk),
                                    style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
                                    color = scheme.onSurface
                                )
                                Text(
                                    stringResource(R.string.browser_build_include_toolbox_apk_hint),
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = scheme.onSurfaceSecondary
                                )
                            }
                        }
                        PatcherSecondaryButton(
                            onClick = {
                                showBuildDialog = false
                                pendingBuildKind = BuildUseCase.BuildKind.JAR
                                pendingIncludeToolboxApk = false
                                treePicker.launch(null)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.browser_build_jar_button))
                        }
                    }
                },
                confirmButton = {
                    PatcherDialogActionButton(onClick = {
                        showBuildDialog = false
                        pendingBuildKind = BuildUseCase.BuildKind.MODULE
                        pendingIncludeToolboxApk = editorPrefs.includeToolboxApk
                        treePicker.launch(null)
                    }) { Text(stringResource(R.string.browser_build_module_button)) }
                },
                dismissButton = {
                    PatcherDialogActionButton(onClick = { showBuildDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        } else {
            PatcherDialog(
                onDismissRequest = { showBuildDialog = false },
                title = { Text(stringResource(R.string.browser_build_dialog_title_jar)) },
                text = { Text(stringResource(R.string.browser_build_desc_default)) },
                confirmButton = {
                    PatcherDialogActionButton(onClick = {
                        showBuildDialog = false
                        pendingBuildKind = BuildUseCase.BuildKind.JAR
                        treePicker.launch(null)
                    }) { Text(stringResource(R.string.action_continue)) }
                },
                dismissButton = {
                    PatcherDialogActionButton(onClick = { showBuildDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }
    }

    if (showDexMarkDialog) {
        DexMarkDialog(state = state, vm = vm, onDismiss = { showDexMarkDialog = false })
    }

    if (showDeleteConfirm) {
        PatcherDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.browser_delete_confirm_title_fmt, state.selectedKeys.size)) },
            text = { Text(stringResource(R.string.browser_delete_confirm_body)) },
            confirmButton = {
                PatcherDialogActionButton(
                    destructive = true,
                    onClick = {
                        showDeleteConfirm = false
                        vm.deleteSelected { }
                    }
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                PatcherDialogActionButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showAutoPatchDialog) {
        AutoPatchDialog(
            selectedVersion = selectedAndroidVersion,
            detectedVersion = AutoPatchPlan.sdkIntToAndroidVersion(Build.VERSION.SDK_INT),
            detectedSdkInt = Build.VERSION.SDK_INT,
            enableDexRedivision = editorPrefs.enableDexRedivision,
            onToggleDexRedivision = { checked ->
                scope.launch {
                    EditorPrefs.update(ctx) { copy(enableDexRedivision = checked) }
                }
            },
            onSelectVersion = { selectedAndroidVersion = it },
            onDismiss = { showAutoPatchDialog = false },
            onConfirm = {
                showAutoPatchDialog = false
                vm.runAutoPatch(
                    androidVersion = selectedAndroidVersion,
                    enableDexRedivision = editorPrefs.enableDexRedivision
                )
            }
        )
    }

    if (actionState.running) {
        PatcherDialog(
            onDismissRequest = { },
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.auto_patch_progress_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp)),
                        color = scheme.primary,
                        trackColor = scheme.primary.copy(alpha = 0.16f)
                    )
                    Text(actionState.stage, style = MiuixTheme.textStyles.body2)
                }
            },
            confirmButton = {
                PatcherDialogActionButton(enabled = false, onClick = {}) {
                    Text(stringResource(R.string.progress_starting))
                }
            }
        )
    }

    if (showImportRootPicker) {
        PatcherDialog(
            onDismissRequest = { showImportRootPicker = false },
            title = { Text(stringResource(R.string.browser_import_picker_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.roots.forEach { root ->
                        val cleanName = root.displayName
                            .removeSuffix("_dex_decomp")
                            .replaceFirstChar { it.titlecase() }
                        PatcherSecondaryButton(
                            onClick = {
                                showImportRootPicker = false
                                importTargetRoot = root.rootDecompDir
                                importPicker.launch(arrayOf("*/*"))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(cleanName, modifier = Modifier.weight(1f))
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            },
            confirmButton = {
                PatcherDialogActionButton(onClick = { showImportRootPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    errorDialog?.let { (title, message) ->
        PatcherDialog(
            onDismissRequest = { errorDialog = null },
            scrollableText = false,
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        message,
                        style = MiuixTheme.textStyles.body2,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    )
                    ErrorLogShareRow(
                        logPasteProvider = editorPrefs.logPasteProvider,
                        resetKey = message
                    )
                }
            },
            confirmButton = {
                PatcherDialogActionButton(onClick = { errorDialog = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun BrowserToolbar(
    searchExpanded: Boolean,
    onToggleSearch: () -> Unit,
    selectionCount: Int,
    onImport: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onActions: () -> Unit,
    showActions: Boolean,
    actionsRunning: Boolean
) {
    val hasSelection = selectionCount > 0
    val dark = LocalIsPatcherDarkTheme.current
    val scheme = MiuixTheme.colorScheme
    val barBg = if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f)
    val barBorder = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(barBg)
            .border(0.75.dp, barBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        ToolbarPillButton(
            icon = Icons.Filled.Search,
            contentDescription = stringResource(R.string.cd_search),
            active = searchExpanded,
            tint = if (searchExpanded) scheme.primary else scheme.onSurface,
            onClick = onToggleSearch
        )
        ToolbarPillButton(
            icon = Icons.Filled.FileDownload,
            contentDescription = stringResource(R.string.cd_import_dex),
            tint = scheme.onSurface,
            onClick = onImport
        )
        ToolbarPillButton(
            icon = Icons.Filled.Delete,
            contentDescription = stringResource(R.string.cd_delete_selection),
            enabled = hasSelection,
            tint = if (hasSelection) HyperRed else scheme.onSurfaceSecondary.copy(alpha = 0.4f),
            onClick = onDelete
        )
        ToolbarPillButton(
            icon = Icons.Filled.FileUpload,
            contentDescription = stringResource(R.string.cd_export_merged_dex),
            enabled = hasSelection,
            tint = if (hasSelection) HyperCyan else scheme.onSurfaceSecondary.copy(alpha = 0.4f),
            onClick = onExport
        )
        if (showActions) {
            ToolbarPillButton(
                icon = Icons.Filled.AutoFixHigh,
                contentDescription = stringResource(R.string.cd_actions),
                enabled = !actionsRunning,
                active = !actionsRunning,
                tint = if (actionsRunning) scheme.onSurfaceSecondary.copy(alpha = 0.4f) else scheme.primary,
                onClick = onActions
            )
        }
        Spacer(Modifier.weight(1f))
        if (hasSelection) {
            PatcherBadge(
                text = "$selectionCount",
                modifier = Modifier.padding(end = 4.dp)
            )
        }
    }
}

@Composable
private fun ToolbarPillButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (active) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun EmptyBrowser(state: FileBrowserViewModel.UiState) {
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (state.query.isNotBlank()) {
                stringResource(R.string.browser_empty_search_fmt, state.query)
            } else {
                stringResource(R.string.browser_empty)
            },
            style = MiuixTheme.textStyles.body1,
            color = scheme.onSurfaceSecondary
        )
        if (state.query.isBlank() && state.workDir != null) {
            Spacer(Modifier.size(6.dp))
            Text(
                text = state.workDir.absolutePath,
                style = MiuixTheme.textStyles.footnote2,
                color = scheme.onSurfaceSecondary.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun SingleTree(
    state: FileBrowserViewModel.UiState,
    vm: FileBrowserViewModel,
    onOpenFile: (String) -> Unit
) {
    val hScroll = rememberScrollState()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .horizontalScroll(hScroll)
            .padding(vertical = 4.dp)
    ) {
        items(state.visibleNodes, key = { it.expandKey() }) { node ->
            NodeRow(
                node = node,
                onClick = { handleClick(state, vm, node, onOpenFile) },
                onLongClick = { vm.beginSelection(node) },
                expanded = node.expandKey() in state.expanded,
                selected = node.expandKey() in state.selectedKeys
            )
        }
    }
}

@Composable
private fun SplitTree(
    state: FileBrowserViewModel.UiState,
    vm: FileBrowserViewModel,
    onOpenFile: (String) -> Unit
) {
    val left = state.roots.firstOrNull { it.displayName.startsWith("framework") }
    val right = state.roots.firstOrNull { it.displayName.startsWith("services") }
    val r1 = left ?: state.roots.getOrNull(0)
    val r2 = right ?: state.roots.getOrNull(1)

    Row(Modifier.fillMaxSize()) {
        SplitColumn(
            title = r1?.displayName?.removeSuffix("_dex_decomp")
                ?.replaceFirstChar { it.titlecase() }
                ?: stringResource(R.string.browser_split_pane_left),
            root = r1, state = state, vm = vm, onOpenFile = onOpenFile,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
        VerticalDivider(
            modifier = Modifier.fillMaxHeight(),
            color = MiuixTheme.colorScheme.dividerLine
        )
        SplitColumn(
            title = r2?.displayName?.removeSuffix("_dex_decomp")
                ?.replaceFirstChar { it.titlecase() }
                ?: stringResource(R.string.browser_split_pane_right),
            root = r2, state = state, vm = vm, onOpenFile = onOpenFile,
            modifier = Modifier.weight(1f).fillMaxHeight()
        )
    }
}

@Composable
private fun SplitColumn(
    title: String,
    root: FileBrowserViewModel.Node?,
    state: FileBrowserViewModel.UiState,
    vm: FileBrowserViewModel,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MiuixTheme.colorScheme
    val rootPath = root?.rootDecompDir?.absolutePath
    val nodesForPane = remember(state.visibleNodes, rootPath) {
        if (rootPath == null) emptyList()
        else state.visibleNodes.filter { it.rootDecompDir.absolutePath == rootPath }
    }
    Column(modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(scheme.surface)
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurfaceSecondary
            )
        }
        PatcherDivider()
        if (nodesForPane.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.browser_pane_empty),
                    style = MiuixTheme.textStyles.footnote1,
                    color = scheme.onSurfaceSecondary
                )
            }
        } else {
            val hScroll = rememberScrollState()
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(hScroll)
                    .padding(vertical = 2.dp)
            ) {
                items(nodesForPane, key = { it.expandKey() }) { node ->
                    NodeRow(
                        node = node,
                        onClick = { handleClick(state, vm, node, onOpenFile) },
                        onLongClick = { vm.beginSelection(node) },
                        expanded = node.expandKey() in state.expanded,
                        selected = node.expandKey() in state.selectedKeys
                    )
                }
            }
        }
    }
}

private fun handleClick(
    state: FileBrowserViewModel.UiState,
    vm: FileBrowserViewModel,
    node: FileBrowserViewModel.Node,
    onOpenFile: (String) -> Unit
) {
    if (state.selectionMode) {
        vm.toggleSelect(node)
    } else if (node.isDir) {
        vm.toggleExpand(node)
    } else {
        onOpenFile(node.primaryFile.absolutePath)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NodeRow(
    node: FileBrowserViewModel.Node,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    expanded: Boolean,
    selected: Boolean
) {
    val scheme = MiuixTheme.colorScheme
    val rotation by animateFloatAsState(if (expanded) 90f else 0f, label = "chevron")
    val indent = (node.depth * 14).dp
    val bgColor = if (selected) scheme.primary.copy(alpha = 0.16f) else Color.Transparent

    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .background(bgColor)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.size(indent))

        if (node.isDir) {
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceSecondary,
                modifier = Modifier
                    .size(15.dp)
                    .rotate(rotation)
            )
            Spacer(Modifier.width(3.dp))
            Icon(
                if (expanded) Icons.Filled.FolderOpen else Icons.Filled.Folder,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(15.dp)
            )
        } else {
            Spacer(Modifier.width(18.dp))
            val isSmali = node.displayName.endsWith(".smali", ignoreCase = true)
            Icon(
                if (isSmali) Icons.Filled.Code else Icons.AutoMirrored.Filled.InsertDriveFile,
                contentDescription = null,
                tint = if (isSmali) HyperCyan else scheme.onSurfaceSecondary,
                modifier = Modifier.size(15.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = node.displayName,
            style = MiuixTheme.textStyles.body2.copy(
                fontSize = TextUnit(13f, TextUnitType.Sp),
                lineHeight = TextUnit(16f, TextUnitType.Sp)
            ),
            fontWeight = if (node.depth == 0 || selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DexMarkDialog(
    state: FileBrowserViewModel.UiState,
    vm: FileBrowserViewModel,
    onDismiss: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    PatcherDialog(
        onDismissRequest = onDismiss,
        scrollableText = false,
        title = { Text(stringResource(R.string.browser_dex_mark_title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(min = 200.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.browser_dex_mark_body),
                    style = MiuixTheme.textStyles.body2,
                    color = scheme.onSurfaceSecondary
                )
                LazyColumn(Modifier.weight(1f)) {
                    state.roots.forEach { root ->
                        item {
                            Text(
                                root.displayName,
                                style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                                color = scheme.primary,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                        items(
                            vm.dexInfoFor(root.rootDecompDir),
                            key = { "${root.expandKey()}|${it.name}" }
                        ) { info ->
                            val value = info.entry.value
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .combinedClickable(
                                        onClick = {
                                            vm.setEditedValue(
                                                root.rootDecompDir, info.name,
                                                if (value == 1) 0 else 1
                                            )
                                        },
                                        onLongClick = {}
                                    )
                                    .padding(vertical = 2.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PatcherCheckbox(
                                    checked = value == 1,
                                    onCheckedChange = { checked ->
                                        vm.setEditedValue(
                                            root.rootDecompDir, info.name,
                                            if (checked) 1 else 0
                                        )
                                    }
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(info.name, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                                Spacer(Modifier.weight(1f))
                                PatcherBadge(
                                    text = stringResource(R.string.browser_dex_version_fmt, info.entry.version)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        }
    )
}

@Composable
private fun AutoPatchDialog(
    selectedVersion: Int,
    detectedVersion: Int,
    detectedSdkInt: Int,
    enableDexRedivision: Boolean,
    onToggleDexRedivision: (Boolean) -> Unit,
    onSelectVersion: (Int) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    PatcherDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.auto_patch_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.auto_patch_dialog_body),
                    style = MiuixTheme.textStyles.body2,
                    color = scheme.onSurfaceSecondary
                )
                AndroidVersionSelector(
                    selectedVersion = selectedVersion,
                    detectedVersion = detectedVersion,
                    detectedSdkInt = detectedSdkInt,
                    onSelect = onSelectVersion
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onToggleDexRedivision(!enableDexRedivision) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    PatcherCheckbox(
                        checked = enableDexRedivision,
                        onCheckedChange = onToggleDexRedivision
                    )
                    Column(Modifier.weight(1f).padding(start = 4.dp, top = 6.dp)) {
                        Text(
                            stringResource(R.string.auto_patch_enable_dex_redivision),
                            style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
                            color = scheme.onSurface
                        )
                        Text(
                            stringResource(R.string.auto_patch_enable_dex_redivision_hint),
                            style = MiuixTheme.textStyles.footnote2,
                            color = scheme.onSurfaceSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            PatcherDialogActionButton(onClick = onConfirm) {
                Text(stringResource(R.string.auto_patch_dialog_confirm))
            }
        },
        dismissButton = {
            PatcherDialogActionButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
