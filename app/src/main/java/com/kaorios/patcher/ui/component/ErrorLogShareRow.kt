package com.kaorios.patcher.ui.component

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kaorios.patcher.R
import com.kaorios.patcher.data.log.LogPasteUploader
import com.kaorios.patcher.data.log.LogSink
import kotlinx.coroutines.launch

@Composable
fun ErrorLogShareRow(
    logPasteProvider: String,
    resetKey: Any?,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var uploading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(resetKey) {
        statusMessage = null
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    if (uploading) return@OutlinedButton
                    uploading = true
                    scope.launch {
                        val msg = try {
                            LogPasteUploader.shareCurrentLogMessage(ctx, logPasteProvider)
                        } finally {
                            uploading = false
                        }
                        statusMessage = msg
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    }
                },
                enabled = !uploading,
                modifier = Modifier.weight(1f)
            ) {
                if (uploading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.error_copy_log_link), maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    val text = LogSink.snapshot().trim()
                    val msg = if (text.isEmpty()) {
                        ctx.getString(R.string.log_empty)
                    } else {
                        LogPasteUploader.copyToClipboard(ctx, "Kaorios Patcher Log", text)
                        ctx.getString(R.string.log_text_copied)
                    }
                    statusMessage = msg
                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                },
                enabled = !uploading
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.error_copy_log), maxLines = 1)
            }
        }
        statusMessage?.let { msg ->
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}
