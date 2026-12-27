package com.kaorios.patcher.ui.screen.mode

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kaorios.patcher.BuildConfig
import com.kaorios.patcher.R
import com.kaorios.patcher.data.settings.EditorPrefs
import com.kaorios.patcher.domain.actions.KaoriosPayloadAssets
import com.kaorios.patcher.domain.model.WorkMode
import com.kaorios.patcher.mcp.McpServerController
import com.kaorios.patcher.mcp.McpSetupHelper
import com.kaorios.patcher.ui.component.PatcherBadge
import com.kaorios.patcher.ui.component.PatcherCard
import com.kaorios.patcher.ui.component.PatcherDivider
import com.kaorios.patcher.ui.component.PatcherGutter
import com.kaorios.patcher.ui.component.PatcherIconBadge
import com.kaorios.patcher.ui.component.PatcherScaffold
import com.kaorios.patcher.ui.component.PatcherSectionTitle
import com.kaorios.patcher.ui.component.PatcherSwitch
import com.kaorios.patcher.ui.component.PatcherTopBar
import com.kaorios.patcher.ui.component.PatcherTopBarActionButton
import com.kaorios.patcher.ui.theme.HyperBlueDeep
import com.kaorios.patcher.ui.theme.HyperCyan
import com.kaorios.patcher.ui.theme.HyperGreen
import com.kaorios.patcher.ui.theme.MiBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ModeSelectScreen(
    onPickMode: (WorkMode) -> Unit,
    onOpenLog: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val prefs by remember { EditorPrefs.flow(ctx) }.collectAsState(initial = EditorPrefs.Snapshot())
    val mcpState by McpServerController.state.collectAsState()
    val activeTag = remember(ctx) { KaoriosPayloadAssets.activeTag(ctx) }
    val localEndpoint = "http://127.0.0.1:${prefs.mcpPort}/mcp"
    val lanEndpoint by produceState<String?>(
        initialValue = null,
        key1 = prefs.mcpLanAccess,
        key2 = prefs.mcpPort
    ) {
        value = if (prefs.mcpLanAccess) {
            withContext(Dispatchers.IO) {
                McpServerController.detectLanIp()?.let { "http://$it:${prefs.mcpPort}/mcp" }
            }
        } else {
            null
        }
    }
    val activeEndpoint = mcpState.lanUrl ?: lanEndpoint ?: localEndpoint

    PatcherScaffold(
        topBar = {
            PatcherTopBar(
                title = stringResource(R.string.mode_select_top_title),
                actions = {
                    PatcherTopBarActionButton(
                        onClick = onOpenLog,
                        icon = Icons.AutoMirrored.Filled.Article,
                        contentDescription = stringResource(R.string.cd_log)
                    )
                    PatcherTopBarActionButton(
                        onClick = onOpenSettings,
                        icon = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.cd_settings)
                    )
                }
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
            Spacer(Modifier.height(2.dp))

            // Blue Crossing HyperOS hero banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(HyperBlueDeep, MiBlue, HyperCyan),
                            start = Offset(0f, 0f),
                            end = Offset(900f, 480f)
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.mode_kaorios_title),
                                style = MiuixTheme.textStyles.title3.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            )
                        }
                        PatcherBadge(
                            text = stringResource(R.string.mode_payload_badge),
                            containerColor = Color.White.copy(alpha = 0.22f),
                            contentColor = Color.White
                        )
                    }
                    Text(
                        text = stringResource(R.string.mode_hero_subtitle),
                        style = MiuixTheme.textStyles.body1.copy(
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 14.sp
                        )
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PatcherBadge(
                            text = activeTag,
                            containerColor = Color.Black.copy(alpha = 0.22f),
                            contentColor = Color.White
                        )
                        Text(
                            text = BuildConfig.VERSION_NAME,
                            style = MiuixTheme.textStyles.footnote2.copy(
                                fontFamily = FontFamily.Monospace,
                                color = Color.White.copy(alpha = 0.78f)
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Workspaces group
            Column {
                PatcherSectionTitle(text = stringResource(R.string.mode_section_workspaces))
                PatcherCard {
                    WorkspaceRow(
                        title = stringResource(R.string.mode_kaorios_title),
                        desc = stringResource(R.string.mode_kaorios_desc),
                        icon = Icons.Filled.Memory,
                        tint = MiuixTheme.colorScheme.primary,
                        onClick = { onPickMode(WorkMode.KAORIOS_PATCHER) }
                    )
                    PatcherDivider(startIndent = 68.dp)
                    WorkspaceRow(
                        title = stringResource(R.string.mode_other_title),
                        desc = stringResource(R.string.mode_other_desc),
                        icon = Icons.Filled.Inventory2,
                        tint = HyperCyan,
                        onClick = { onPickMode(WorkMode.OTHER_JAR) }
                    )
                }
            }

            // Developer & MCP group
            Column {
                PatcherSectionTitle(text = stringResource(R.string.mode_section_developer))
                PatcherCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSettings() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PatcherIconBadge(
                            icon = Icons.Filled.Hub,
                            tint = if (mcpState.running) HyperGreen else MiuixTheme.colorScheme.onSurfaceSecondary,
                            size = 40.dp,
                            iconSize = 20.dp
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.mcp_title),
                                style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold),
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            val endpoint = mcpState.lanUrl ?: mcpState.localUrl
                            Text(
                                text = if (mcpState.running) {
                                    stringResource(R.string.mcp_subtitle_running_fmt, endpoint)
                                } else {
                                    stringResource(R.string.mcp_subtitle_stopped)
                                },
                                style = MiuixTheme.textStyles.body2,
                                color = if (mcpState.running) HyperGreen else MiuixTheme.colorScheme.onSurfaceSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        PatcherTopBarActionButton(
                            onClick = {
                                clipboard.setText(
                                    AnnotatedString(
                                        McpSetupHelper.buildAgentPrompt(activeEndpoint, localEndpoint, prefs.mcpToken)
                                    )
                                )
                                Toast.makeText(ctx, ctx.getString(R.string.mcp_copied_cli_toast), Toast.LENGTH_SHORT).show()
                            },
                            icon = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_mcp_setup),
                            tint = MiuixTheme.colorScheme.primary
                        )
                        PatcherSwitch(
                            checked = mcpState.running,
                            onCheckedChange = { on ->
                                scope.launch {
                                    EditorPrefs.update(ctx) { copy(mcpEnabled = on) }
                                    if (on) McpServerController.start(ctx, prefs.mcpPort, prefs.mcpLanAccess, prefs.mcpToken)
                                    else McpServerController.stop(ctx)
                                }
                            }
                        )
                    }
                    PatcherDivider(startIndent = 68.dp)
                    WorkspaceRow(
                        title = stringResource(R.string.cd_log),
                        desc = stringResource(R.string.log_empty_hint),
                        icon = Icons.AutoMirrored.Filled.Article,
                        tint = Color(0xFFF59E0B),
                        onClick = onOpenLog
                    )
                }
            }

            // Footer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stringResource(R.string.mode_footer_hint),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary
                )
                Text(
                    text = stringResource(R.string.mode_permission_hint),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary.copy(alpha = 0.72f)
                )
            }
        }
    }
}

@Composable
private fun WorkspaceRow(
    title: String,
    desc: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PatcherIconBadge(
            icon = icon,
            tint = tint,
            size = 40.dp,
            iconSize = 20.dp
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold),
                color = MiuixTheme.colorScheme.onSurface
            )
            Text(
                text = desc,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onSurfaceSecondary.copy(alpha = 0.55f),
            modifier = Modifier.size(20.dp)
        )
    }
}
