package com.kaorios.patcher.ui.screen.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kaorios.patcher.BuildConfig
import com.kaorios.patcher.R
import com.kaorios.patcher.data.settings.EditorPrefs
import com.kaorios.patcher.domain.actions.KaoriosPayloadAssets
import com.kaorios.patcher.mcp.McpServerController
import com.kaorios.patcher.mcp.McpSetupHelper
import com.kaorios.patcher.ui.component.PatcherBackButton
import com.kaorios.patcher.ui.component.PatcherBadge
import com.kaorios.patcher.ui.component.PatcherCard
import com.kaorios.patcher.ui.component.PatcherDivider
import com.kaorios.patcher.ui.component.PatcherGutter
import com.kaorios.patcher.ui.component.PatcherIconBadge
import com.kaorios.patcher.ui.component.PatcherScaffold
import com.kaorios.patcher.ui.component.PatcherSecondaryButton
import com.kaorios.patcher.ui.component.PatcherSectionTitle
import com.kaorios.patcher.ui.component.PatcherSegmentedControl
import com.kaorios.patcher.ui.component.PatcherSlider
import com.kaorios.patcher.ui.component.PatcherSwitchRow
import com.kaorios.patcher.ui.component.PatcherTextField
import com.kaorios.patcher.ui.component.PatcherTopBar
import com.kaorios.patcher.ui.theme.HyperGreen
import com.kaorios.patcher.util.FileIo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by remember { EditorPrefs.flow(ctx) }.collectAsState(initial = EditorPrefs.Snapshot())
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

    val scheme = MiuixTheme.colorScheme
    val mcpState by McpServerController.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    var portText by remember(snapshot.mcpPort) { mutableStateOf(snapshot.mcpPort.toString()) }
    var tokenText by remember(snapshot.mcpToken) { mutableStateOf(snapshot.mcpToken) }

    PatcherScaffold(
        topBar = {
            PatcherTopBar(
                title = stringResource(R.string.settings_title),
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
            // Theme section
            Column {
                PatcherSectionTitle(text = stringResource(R.string.settings_section_theme))
                PatcherCard(contentPadding = PaddingValues(14.dp)) {
                    val themeKeys = listOf("system", "dark", "light")
                    val themeLabels = listOf(
                        stringResource(R.string.settings_theme_system),
                        stringResource(R.string.settings_theme_dark),
                        stringResource(R.string.settings_theme_light)
                    )
                    PatcherSegmentedControl(
                        options = themeLabels,
                        selectedIndex = themeKeys.indexOf(snapshot.themeOverride).coerceAtLeast(0),
                        onSelected = { idx ->
                            val key = themeKeys[idx]
                            scope.launch { EditorPrefs.update(ctx) { copy(themeOverride = key) } }
                        }
                    )
                }
            }

            // Editor Display section
            Column {
                PatcherSectionTitle(text = stringResource(R.string.settings_section_display))
                PatcherCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_font_size_fmt, snapshot.fontSize.toInt()),
                                style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.Medium),
                                color = scheme.onSurface
                            )
                            PatcherBadge(text = "${snapshot.fontSize.toInt()} sp")
                        }
                        PatcherSlider(
                            value = snapshot.fontSize,
                            onValueChange = { v ->
                                val snapped = v.roundToInt().toFloat().coerceIn(10f, 28f)
                                scope.launch { EditorPrefs.update(ctx) { copy(fontSize = snapped) } }
                            },
                            valueRange = 10f..28f
                        )
                    }
                    PatcherDivider(startIndent = 16.dp)
                    PatcherSwitchRow(
                        title = stringResource(R.string.settings_word_wrap),
                        checked = snapshot.wordWrap,
                        onCheckedChange = { v -> scope.launch { EditorPrefs.update(ctx) { copy(wordWrap = v) } } }
                    )
                    PatcherDivider(startIndent = 16.dp)
                    PatcherSwitchRow(
                        title = stringResource(R.string.settings_line_number),
                        checked = snapshot.lineNumber,
                        onCheckedChange = { v -> scope.launch { EditorPrefs.update(ctx) { copy(lineNumber = v) } } }
                    )
                    PatcherDivider(startIndent = 16.dp)
                    PatcherSwitchRow(
                        title = stringResource(R.string.settings_tab_indent),
                        checked = snapshot.tabIndent,
                        onCheckedChange = { v -> scope.launch { EditorPrefs.update(ctx) { copy(tabIndent = v) } } }
                    )
                }
            }

            // Behavior section
            Column {
                PatcherSectionTitle(text = stringResource(R.string.settings_section_behavior))
                PatcherCard {
                    PatcherSwitchRow(
                        title = stringResource(R.string.settings_auto_save),
                        checked = snapshot.autoSave,
                        onCheckedChange = { v -> scope.launch { EditorPrefs.update(ctx) { copy(autoSave = v) } } }
                    )
                    PatcherDivider(startIndent = 16.dp)
                    PatcherSwitchRow(
                        title = stringResource(R.string.settings_include_toolbox_apk),
                        checked = snapshot.includeToolboxApk,
                        onCheckedChange = { v -> scope.launch { EditorPrefs.update(ctx) { copy(includeToolboxApk = v) } } }
                    )
                    PatcherDivider(startIndent = 16.dp)
                    PatcherSwitchRow(
                        title = stringResource(R.string.settings_enable_dex_redivision),
                        checked = snapshot.enableDexRedivision,
                        onCheckedChange = { v -> scope.launch { EditorPrefs.update(ctx) { copy(enableDexRedivision = v) } } }
                    )
                }
            }

            // Backend Payload section
            Column {
                PatcherSectionTitle(text = stringResource(R.string.settings_section_payload))
                PatcherCard(contentPadding = PaddingValues(16.dp)) {
                    val activeMeta = customBackend
                    Row(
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
                                text = stringResource(
                                    R.string.settings_about_payload_fmt,
                                    KaoriosPayloadAssets.OFFLINE_TAG,
                                    KaoriosPayloadAssets.OFFLINE_FRAMEWORK_COMMIT
                                ),
                                style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                                color = scheme.onSurface
                            )
                            if (activeMeta != null) {
                                Text(
                                    text = stringResource(
                                        R.string.payload_backend_custom_fmt,
                                        activeMeta.displayTag(KaoriosPayloadAssets.OFFLINE_TAG),
                                        activeMeta.summaryLabel()
                                    ),
                                    style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                                    color = scheme.primary
                                )
                            }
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
                            enabled = !importingBackend,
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
                                enabled = !importingBackend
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

            // MCP Server section
            Column {
                PatcherSectionTitle(text = stringResource(R.string.mcp_title))
                PatcherCard {
                    PatcherSwitchRow(
                        title = stringResource(R.string.mcp_enable_switch),
                        checked = mcpState.running,
                        onCheckedChange = { on ->
                            val parsedPort = portText.toIntOrNull()?.coerceIn(1024, 65535) ?: snapshot.mcpPort
                            scope.launch {
                                EditorPrefs.update(ctx) {
                                    copy(mcpEnabled = on, mcpPort = parsedPort, mcpToken = tokenText.trim())
                                }
                                if (on) McpServerController.start(ctx, parsedPort, snapshot.mcpLanAccess, tokenText.trim())
                                else McpServerController.stop(ctx)
                            }
                        }
                    )
                    PatcherDivider(startIndent = 16.dp)
                    PatcherSwitchRow(
                        title = stringResource(R.string.mcp_lan_switch),
                        checked = snapshot.mcpLanAccess,
                        onCheckedChange = { lan ->
                            val parsedPort = portText.toIntOrNull()?.coerceIn(1024, 65535) ?: snapshot.mcpPort
                            scope.launch {
                                EditorPrefs.update(ctx) { copy(mcpLanAccess = lan, mcpPort = parsedPort) }
                                if (mcpState.running) {
                                    McpServerController.start(ctx, parsedPort, lan, tokenText.trim())
                                }
                            }
                        }
                    )
                    PatcherDivider(startIndent = 16.dp)
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PatcherTextField(
                                value = portText,
                                onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                                label = stringResource(R.string.mcp_port_label),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(0.45f)
                            )
                            PatcherTextField(
                                value = tokenText,
                                onValueChange = { tokenText = it },
                                label = stringResource(R.string.mcp_token_label),
                                modifier = Modifier.weight(0.55f)
                            )
                        }
                        val endpointUrl = mcpState.lanUrl ?: mcpState.localUrl
                        Text(
                            text = if (mcpState.running) {
                                stringResource(R.string.mcp_subtitle_running_fmt, endpointUrl)
                            } else {
                                stringResource(R.string.mcp_subtitle_stopped)
                            },
                            style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                            color = if (mcpState.running) HyperGreen else scheme.onSurfaceSecondary
                        )
                        mcpState.error?.let { err ->
                            Text(err, style = MiuixTheme.textStyles.footnote2, color = scheme.error)
                        }
                        if (mcpState.requestsHandled > 0) {
                            Text(
                                stringResource(R.string.mcp_stats_fmt, mcpState.requestsHandled),
                                style = MiuixTheme.textStyles.footnote2,
                                color = scheme.onSurfaceSecondary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PatcherSecondaryButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val prompt = McpSetupHelper.buildAgentPrompt(endpointUrl, mcpState.localUrl, tokenText)
                                    clipboard.setText(AnnotatedString(prompt))
                                    Toast.makeText(ctx, ctx.getString(R.string.mcp_copied_cli_toast), Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.mcp_copy_cli), maxLines = 1)
                            }
                            PatcherSecondaryButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val snippet = McpSetupHelper.buildJsonConfig(endpointUrl, tokenText)
                                    clipboard.setText(AnnotatedString(snippet))
                                    Toast.makeText(ctx, ctx.getString(R.string.mcp_copied_toast), Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.mcp_copy_config), maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Log Paste API section
            Column {
                PatcherSectionTitle(text = stringResource(R.string.settings_section_log_paste))
                PatcherCard(contentPadding = PaddingValues(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_log_paste_hint),
                        style = MiuixTheme.textStyles.body2,
                        color = scheme.onSurfaceSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    val pasteKeys = listOf("auto", "nullpaste", "pasteguru")
                    val pasteLabels = listOf(
                        stringResource(R.string.settings_log_paste_auto),
                        stringResource(R.string.settings_log_paste_nullpaste),
                        stringResource(R.string.settings_log_paste_pasteguru)
                    )
                    PatcherSegmentedControl(
                        options = pasteLabels,
                        selectedIndex = pasteKeys.indexOf(snapshot.logPasteProvider).coerceAtLeast(0),
                        onSelected = { idx ->
                            val id = pasteKeys[idx]
                            scope.launch { EditorPrefs.update(ctx) { copy(logPasteProvider = id) } }
                        }
                    )
                }
            }

            // About section
            Column {
                PatcherSectionTitle(text = stringResource(R.string.settings_section_about))
                PatcherCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PatcherIconBadge(
                            icon = Icons.Filled.Info,
                            tint = scheme.primary,
                            size = 38.dp,
                            iconSize = 19.dp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.settings_about_app_fmt, BuildConfig.VERSION_NAME),
                                style = MiuixTheme.textStyles.body2.copy(fontFamily = FontFamily.Monospace),
                                color = scheme.onSurface
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_about_payload_fmt,
                                    KaoriosPayloadAssets.OFFLINE_TAG,
                                    KaoriosPayloadAssets.OFFLINE_FRAMEWORK_COMMIT
                                ),
                                style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                                color = scheme.onSurfaceSecondary
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}
