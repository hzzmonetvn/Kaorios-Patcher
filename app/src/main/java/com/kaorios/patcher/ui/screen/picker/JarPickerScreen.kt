package com.kaorios.patcher.ui.screen.picker

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kaorios.patcher.R
import com.kaorios.patcher.data.framework.SystemFrameworkReader
import com.kaorios.patcher.data.settings.EditorPrefs
import com.kaorios.patcher.domain.actions.KaoriosPayloadAssets
import com.kaorios.patcher.domain.model.WorkMode
import com.kaorios.patcher.ui.component.AndroidVersionSelector
import com.kaorios.patcher.ui.component.ErrorLogShareRow
import com.kaorios.patcher.ui.component.PatcherBackButton
import com.kaorios.patcher.ui.component.PatcherBadge
import com.kaorios.patcher.ui.component.PatcherCard
import com.kaorios.patcher.ui.component.PatcherDialog
import com.kaorios.patcher.ui.component.PatcherDialogActionButton
import com.kaorios.patcher.ui.component.PatcherDivider
import com.kaorios.patcher.ui.component.PatcherGutter
import com.kaorios.patcher.ui.component.PatcherIconBadge
import com.kaorios.patcher.ui.component.PatcherPrimaryButton
import com.kaorios.patcher.ui.component.PatcherScaffold
import com.kaorios.patcher.ui.component.PatcherSecondaryButton
import com.kaorios.patcher.ui.component.PatcherSectionTitle
import com.kaorios.patcher.ui.component.PatcherSwitchRow
import com.kaorios.patcher.ui.component.PatcherTextField
import com.kaorios.patcher.ui.component.PatcherTopBar
import com.kaorios.patcher.ui.theme.HyperGreen
import com.kaorios.patcher.ui.theme.LocalIsPatcherDarkTheme
import com.kaorios.patcher.util.FileIo
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun JarPickerScreen(
    mode: WorkMode,
    onBack: () -> Unit,
    onReady: (workDir: String) -> Unit,
    vm: JarPickerViewModel = viewModel()
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsStateWithLifecycle()
    val editorPrefs by remember { EditorPrefs.flow(ctx) }.collectAsState(initial = EditorPrefs.Snapshot())

    LaunchedEffect(mode) { vm.setMode(mode) }

    DisposableEffect(Unit) {
        onDispose { vm.cancelBuild() }
    }

    var activeIndex by rememberSaveable { mutableIntStateOf(0) }
    var showSystemPicker by remember { mutableStateOf(false) }
    var systemMissing by remember { mutableStateOf<String?>(null) }
    var customBackend by remember { mutableStateOf(KaoriosPayloadAssets.getCustomBackendMetadata(ctx)) }
    var backendImportError by remember { mutableStateOf<String?>(null) }
    var importingBackend by remember { mutableStateOf(false) }

    val backendZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                importingBackend = true
                backendImportError = null
                try {
                    val displayName = FileIo.queryDisplayName(ctx.contentResolver, uri)
                        ?: uri.lastPathSegment?.substringAfterLast('/')
                        ?: "backend.zip"
                    val meta = withContext(Dispatchers.IO) {
                        KaoriosPayloadAssets.importBackendZip(ctx, uri, displayName)
                    }
                    customBackend = meta
                    Toast.makeText(
                        ctx,
                        ctx.getString(R.string.payload_backend_imported_toast_fmt, meta.summaryLabel()),
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (t: Throwable) {
                    backendImportError = ctx.getString(
                        R.string.payload_backend_import_failed_fmt,
                        t.message ?: t.javaClass.simpleName
                    )
                } finally {
                    importingBackend = false
                }
            }
        }
    }

    val safPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val name = FileIo.queryDisplayName(ctx.contentResolver, uri) ?: "input.jar"
            vm.onSafPicked(activeIndex, uri, name)
        }
    }

    val moduleTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            vm.startAutoPatchAndBuild(
                exportTreeUri = uri,
                includeToolboxApk = editorPrefs.includeToolboxApk,
                enableDexRedivision = editorPrefs.enableDexRedivision
            )
        }
    }

    val scheme = MiuixTheme.colorScheme
    val dark = LocalIsPatcherDarkTheme.current

    PatcherScaffold(
        topBar = {
            PatcherTopBar(
                title = stringResource(
                    R.string.picker_title_fmt,
                    stringResource(
                        when (mode) {
                            WorkMode.KAORIOS_PATCHER -> R.string.mode_kaorios_title
                            WorkMode.OTHER_JAR -> R.string.mode_other_title
                        }
                    )
                ),
                navigationIcon = { PatcherBackButton(onClick = onBack) }
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PatcherGutter)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(
                    when (mode) {
                        WorkMode.KAORIOS_PATCHER -> R.string.picker_hint_kaorios_auto
                        WorkMode.OTHER_JAR -> R.string.picker_hint_other
                    }
                ),
                style = MiuixTheme.textStyles.body2,
                color = scheme.onSurfaceSecondary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )

            // Input JARs group
            Column {
                PatcherSectionTitle(text = stringResource(R.string.picker_section_inputs))
                PatcherCard {
                    state.entries.forEachIndexed { idx, entry ->
                        if (idx > 0) PatcherDivider(startIndent = 16.dp)
                        PickRow(
                            label = labelFor(mode, idx, entry.logicalName),
                            value = entry.displayName,
                            picked = entry.source != null,
                            enabled = !state.running,
                            showSystemPicker = state.systemFrameworkAvailable,
                            onPickSaf = {
                                activeIndex = idx
                                safPicker.launch(arrayOf("application/java-archive", "application/octet-stream", "*/*"))
                            },
                            onPickSystem = {
                                activeIndex = idx
                                if (mode == WorkMode.KAORIOS_PATCHER) {
                                    val targetName = if (idx == 0) "framework.jar" else "services.jar"
                                    val path = "/system/framework/$targetName"
                                    val f = File(path)
                                    if (f.isFile && f.canRead()) {
                                        vm.onSystemPicked(idx, path, targetName)
                                    } else {
                                        systemMissing = path
                                    }
                                } else {
                                    showSystemPicker = true
                                }
                            }
                        )
                    }
                }
            }

            if (mode == WorkMode.KAORIOS_PATCHER) {
                // Options group
                Column {
                    PatcherSectionTitle(text = stringResource(R.string.picker_section_options))
                    PatcherCard {
                        BoxPadding(horizontal = 16.dp, vertical = 14.dp) {
                            AndroidVersionSelector(
                                selectedVersion = state.selectedAndroidVersion,
                                detectedVersion = state.detectedAndroidVersion,
                                detectedSdkInt = state.detectedSdkInt,
                                enabled = !state.running,
                                onSelect = vm::selectAndroidVersion
                            )
                        }
                        PatcherDivider(startIndent = 16.dp)
                        PatcherSwitchRow(
                            title = stringResource(R.string.browser_build_include_toolbox_apk),
                            subtitle = stringResource(R.string.browser_build_include_toolbox_apk_hint),
                            checked = editorPrefs.includeToolboxApk,
                            enabled = !state.running,
                            onCheckedChange = { checked ->
                                scope.launch { EditorPrefs.update(ctx) { copy(includeToolboxApk = checked) } }
                            }
                        )
                        PatcherDivider(startIndent = 16.dp)
                        PatcherSwitchRow(
                            title = stringResource(R.string.auto_patch_enable_dex_redivision),
                            subtitle = stringResource(R.string.auto_patch_enable_dex_redivision_hint),
                            checked = editorPrefs.enableDexRedivision,
                            enabled = !state.running,
                            onCheckedChange = { checked ->
                                scope.launch { EditorPrefs.update(ctx) { copy(enableDexRedivision = checked) } }
                            }
                        )
                    }
                }

                // Backend Payload group
                Column {
                    PatcherSectionTitle(text = stringResource(R.string.picker_section_payload))
                    PatcherCard(contentPadding = PaddingValues(16.dp)) {
                        val activeMeta = customBackend
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PatcherIconBadge(
                                icon = Icons.Filled.Inventory2,
                                tint = if (activeMeta != null) scheme.primary else scheme.onSurfaceSecondary,
                                size = 36.dp,
                                iconSize = 18.dp,
                                cornerRadius = 11.dp
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.payload_backend_title),
                                    style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold),
                                    color = scheme.onSurface
                                )
                                Text(
                                    text = if (activeMeta != null) {
                                        stringResource(
                                            R.string.payload_backend_custom_fmt,
                                            activeMeta.displayTag(KaoriosPayloadAssets.OFFLINE_TAG),
                                            activeMeta.summaryLabel()
                                        )
                                    } else {
                                        stringResource(
                                            R.string.payload_backend_builtin_fmt,
                                            KaoriosPayloadAssets.OFFLINE_TAG
                                        )
                                    },
                                    style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                                    color = if (activeMeta != null) scheme.primary else scheme.onSurfaceSecondary
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.payload_backend_hint),
                            style = MiuixTheme.textStyles.body2,
                            color = scheme.onSurfaceSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PatcherSecondaryButton(
                                onClick = { backendZipPicker.launch(arrayOf("*/*")) },
                                enabled = !state.running && !importingBackend,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.payload_backend_import), maxLines = 1)
                            }
                            if (activeMeta != null) {
                                PatcherSecondaryButton(
                                    onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                KaoriosPayloadAssets.clearCustomBackend(ctx)
                                            }
                                            customBackend = null
                                            backendImportError = null
                                            Toast.makeText(
                                                ctx,
                                                ctx.getString(R.string.payload_backend_reset_toast),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    enabled = !state.running && !importingBackend
                                ) {
                                    Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.payload_backend_reset), maxLines = 1)
                                }
                            }
                        }
                        backendImportError?.let { msg ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = msg,
                                style = MiuixTheme.textStyles.footnote2,
                                color = scheme.error
                            )
                        }
                    }
                }
            }

            if (state.running) {
                PatcherCard(contentPadding = PaddingValues(16.dp)) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp)),
                        color = scheme.primary,
                        trackColor = scheme.primary.copy(alpha = 0.16f)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (state.progressTotal > 0) {
                            "${state.progressStage} (${state.progressCurrent}/${state.progressTotal})"
                        } else {
                            state.progressStage
                        },
                        style = MiuixTheme.textStyles.body2,
                        color = scheme.onSurfaceSecondary
                    )
                }
            }

            state.error?.let { err ->
                PatcherCard(
                    containerColor = if (dark) androidx.compose.ui.graphics.Color(0xFF2B1210)
                    else androidx.compose.ui.graphics.Color(0xFFFEF2F2),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Text(
                        text = err,
                        color = scheme.error,
                        style = MiuixTheme.textStyles.body2
                    )
                    Spacer(Modifier.height(10.dp))
                    ErrorLogShareRow(
                        logPasteProvider = editorPrefs.logPasteProvider,
                        resetKey = err
                    )
                }
            }

            val allPicked = state.entries.isNotEmpty() && state.entries.all { it.source != null }
            Spacer(Modifier.height(2.dp))
            if (mode == WorkMode.KAORIOS_PATCHER) {
                PatcherPrimaryButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.running && allPicked,
                    onClick = { moduleTreePicker.launch(null) }
                ) {
                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.auto_patch_action_button))
                }
                PatcherSecondaryButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.running && allPicked,
                    onClick = { vm.start(onReady) }
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.auto_patch_open_workspace_button))
                }
            } else {
                PatcherPrimaryButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.running && allPicked,
                    onClick = { vm.start(onReady) }
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.picker_start))
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }

    state.autoPatchSuccess?.let { success ->
        val conflictsLabel = if (success.conflictsDetected.isEmpty()) {
            stringResource(R.string.auto_patch_success_none)
        } else {
            success.conflictsDetected.joinToString(", ")
        }
        val outputLabel = if (success.toolboxApkName != null) {
            "${success.outputName} (+ ${success.toolboxApkName})"
        } else {
            success.outputName
        }
        PatcherDialog(
            onDismissRequest = vm::consumeAutoPatchSuccess,
            title = { Text(stringResource(R.string.auto_patch_success_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(
                            R.string.auto_patch_success_body_fmt,
                            success.androidVersion,
                            success.sdkInt,
                            success.moduleTag,
                            outputLabel,
                            conflictsLabel
                        ),
                        style = MiuixTheme.textStyles.body1
                    )
                    if (success.retriedWithRemoveHooks) {
                        Text(
                            stringResource(R.string.auto_patch_success_retried),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceSecondary
                        )
                    }
                }
            },
            confirmButton = {
                PatcherDialogActionButton(onClick = vm::consumeAutoPatchSuccess) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                PatcherDialogActionButton(onClick = {
                    val wd = success.workDir
                    vm.consumeAutoPatchSuccess()
                    onReady(wd)
                }) {
                    Text(stringResource(R.string.auto_patch_success_open_workspace))
                }
            }
        )
    }

    if (showSystemPicker) {
        SystemFrameworkPickerDialog(
            onDismiss = { showSystemPicker = false },
            onPick = { entry ->
                vm.onSystemPicked(activeIndex, entry.file.absolutePath, entry.file.name)
                showSystemPicker = false
            },
            loader = { vm.listSystemFramework() }
        )
    }

    systemMissing?.let { path ->
        PatcherDialog(
            onDismissRequest = { systemMissing = null },
            title = { Text(stringResource(R.string.picker_system_missing_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.picker_system_missing_body_fmt, path))
                    Text(
                        stringResource(R.string.picker_system_missing_hint),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceSecondary
                    )
                }
            },
            confirmButton = {
                PatcherDialogActionButton(onClick = { systemMissing = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun BoxPadding(
    horizontal: androidx.compose.ui.unit.Dp,
    vertical: androidx.compose.ui.unit.Dp,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = vertical)) {
        content()
    }
}

private fun labelFor(mode: WorkMode, index: Int, logicalName: String): String =
    when (mode) {
        WorkMode.KAORIOS_PATCHER -> if (index == 0) "framework.jar" else "services.jar"
        else -> "$logicalName.jar"
    }

@Composable
private fun PickRow(
    label: String,
    value: String,
    picked: Boolean,
    enabled: Boolean,
    showSystemPicker: Boolean,
    onPickSaf: () -> Unit,
    onPickSystem: () -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PatcherIconBadge(
                icon = if (picked) Icons.Filled.CheckCircle else Icons.Filled.FolderOpen,
                tint = if (picked) HyperGreen else scheme.onSurfaceSecondary,
                size = 38.dp,
                iconSize = 19.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface
                )
                Text(
                    text = value,
                    style = MiuixTheme.textStyles.body2,
                    color = if (picked) HyperGreen else scheme.onSurfaceSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (picked) {
                PatcherBadge(
                    text = "OK",
                    containerColor = HyperGreen.copy(alpha = 0.14f),
                    contentColor = HyperGreen
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PatcherSecondaryButton(
                onClick = onPickSaf,
                enabled = enabled,
                cornerRadius = 12.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.picker_source_storage), maxLines = 1)
            }
            if (showSystemPicker) {
                PatcherSecondaryButton(
                    onClick = onPickSystem,
                    enabled = enabled,
                    cornerRadius = 12.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.picker_source_system), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SystemFrameworkPickerDialog(
    onDismiss: () -> Unit,
    onPick: (SystemFrameworkReader.Entry) -> Unit,
    loader: () -> List<SystemFrameworkReader.Entry>
) {
    val items = remember { loader() }
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, items) {
        if (query.isBlank()) items
        else items.filter { it.file.name.contains(query, ignoreCase = true) }
    }
    PatcherDialog(
        onDismissRequest = onDismiss,
        scrollableText = false,
        title = { Text(stringResource(R.string.picker_system_dialog_title, items.size)) },
        text = {
            Column(
                modifier = Modifier.heightIn(min = 200.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.picker_system_dialog_hint),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary
                )
                PatcherTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(R.string.picker_system_search)
                )
                if (items.isEmpty()) {
                    Text(
                        stringResource(R.string.picker_system_unreadable),
                        color = MiuixTheme.colorScheme.error,
                        style = MiuixTheme.textStyles.body2
                    )
                } else {
                    LazyColumn {
                        items(filtered) { entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPick(entry) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    entry.file.name,
                                    fontFamily = FontFamily.Monospace,
                                    style = MiuixTheme.textStyles.body1,
                                    color = MiuixTheme.colorScheme.onSurface
                                )
                                Text(
                                    "${entry.sizeBytes / 1024} KB",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.onSurfaceSecondary
                                )
                            }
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
