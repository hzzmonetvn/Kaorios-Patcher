package com.kaorios.patcher.ui.screen.log

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kaorios.patcher.R
import com.kaorios.patcher.data.log.LogPasteUploader
import com.kaorios.patcher.data.log.LogSink
import com.kaorios.patcher.data.settings.EditorPrefs
import com.kaorios.patcher.ui.component.PatcherBackButton
import com.kaorios.patcher.ui.component.PatcherBadge
import com.kaorios.patcher.ui.component.PatcherCard
import com.kaorios.patcher.ui.component.PatcherGutter
import com.kaorios.patcher.ui.component.PatcherScaffold
import com.kaorios.patcher.ui.component.PatcherTopBar
import com.kaorios.patcher.ui.component.PatcherTopBarActionButton
import com.kaorios.patcher.ui.theme.HyperAmber
import com.kaorios.patcher.ui.theme.HyperRed
import com.kaorios.patcher.ui.theme.LocalIsPatcherDarkTheme
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun LogViewerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val lines by LogSink.lines.collectAsState()
    val prefs by EditorPrefs.flow(ctx).collectAsState(initial = EditorPrefs.Snapshot())
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var uploading by remember { mutableStateOf(false) }

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1)
    }

    val dark = LocalIsPatcherDarkTheme.current
    val scheme = MiuixTheme.colorScheme

    PatcherScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PatcherTopBar(
                title = stringResource(R.string.log_title),
                navigationIcon = { PatcherBackButton(onClick = onBack) },
                actions = {
                    PatcherTopBarActionButton(
                        onClick = {
                            val text = LogSink.snapshot().trim()
                            val msg = if (text.isEmpty()) {
                                ctx.getString(R.string.log_empty)
                            } else {
                                LogPasteUploader.copyToClipboard(ctx, "Kaorios Patcher Log", text)
                                ctx.getString(R.string.log_text_copied)
                            }
                            scope.launch { snackbar.showSnackbar(msg) }
                        },
                        icon = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy_log)
                    )
                    if (uploading) {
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
                                if (uploading) return@PatcherTopBarActionButton
                                uploading = true
                                scope.launch {
                                    val msg = LogPasteUploader.shareCurrentLogMessage(ctx, prefs.logPasteProvider)
                                    uploading = false
                                    snackbar.showSnackbar(msg)
                                }
                            },
                            icon = Icons.Filled.Share,
                            contentDescription = stringResource(R.string.cd_save_log)
                        )
                    }
                    PatcherTopBarActionButton(
                        onClick = { LogSink.clear() },
                        icon = Icons.Filled.DeleteForever,
                        contentDescription = stringResource(R.string.cd_clear_log),
                        tint = HyperRed
                    )
                }
            )
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(horizontal = PatcherGutter)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PatcherBadge(
                    text = stringResource(R.string.log_lines_fmt, lines.size),
                    containerColor = scheme.primary.copy(alpha = if (dark) 0.20f else 0.11f),
                    contentColor = scheme.primary
                )
            }
            PatcherCard(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                containerColor = if (dark) Color(0xFF0E0E10) else Color.White,
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                if (lines.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.log_empty),
                                style = MiuixTheme.textStyles.headline1,
                                color = scheme.onSurfaceSecondary
                            )
                            Text(
                                text = stringResource(R.string.log_empty_hint),
                                style = MiuixTheme.textStyles.body2,
                                color = scheme.onSurfaceSecondary.copy(alpha = 0.72f)
                            )
                        }
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(lines) { line ->
                            val color = semanticLogColor(line, scheme.onSurface, scheme.onSurfaceSecondary, scheme.primary)
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = color,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun semanticLogColor(
    line: String,
    defaultColor: Color,
    mutedColor: Color,
    infoColor: Color
): Color = when {
    " E/" in line || "ERROR" in line || "FAIL" in line -> HyperRed
    " W/" in line || "WARN" in line -> HyperAmber
    " I/" in line -> infoColor
    " D/" in line || " V/" in line -> mutedColor
    else -> defaultColor
}
