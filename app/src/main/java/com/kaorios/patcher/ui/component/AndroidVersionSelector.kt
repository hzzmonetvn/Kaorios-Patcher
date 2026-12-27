package com.kaorios.patcher.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kaorios.patcher.R
import com.kaorios.patcher.domain.actions.AutoPatchPlan
import com.kaorios.patcher.ui.theme.LocalIsPatcherDarkTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Compact 2×3 HyperOS squircle Android version selector (12–17).
 * Users only pick their Android version; all hooks, conflict cleanup, and build flags
 * are derived automatically by [AutoPatchPlan].
 */
@Composable
fun AndroidVersionSelector(
    selectedVersion: Int,
    detectedVersion: Int,
    detectedSdkInt: Int,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MiuixTheme.colorScheme
    val dark = LocalIsPatcherDarkTheme.current
    val rows = AutoPatchPlan.SUPPORTED_ANDROID_VERSIONS.chunked(3)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.auto_patch_android_label),
                style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface
            )
            PatcherBadge(
                text = "SDK $detectedSdkInt",
                containerColor = scheme.primary.copy(alpha = if (dark) 0.20f else 0.10f),
                contentColor = scheme.primary
            )
        }
        rows.forEach { rowVersions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowVersions.forEach { version ->
                    val selected = version == selectedVersion
                    val shape = RoundedCornerShape(14.dp)
                    val bgColor = when {
                        selected && enabled -> scheme.primary
                        selected -> scheme.surfaceVariant
                        dark -> Color.White.copy(alpha = 0.06f)
                        else -> Color.Black.copy(alpha = 0.04f)
                    }
                    val contentColor = when {
                        selected && enabled -> Color.White
                        enabled -> scheme.onSurface
                        else -> scheme.onSurfaceSecondary
                    }
                    val borderColor = when {
                        selected && enabled -> scheme.primary
                        dark -> Color.White.copy(alpha = 0.08f)
                        else -> Color.Black.copy(alpha = 0.04f)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(bgColor, shape)
                            .border(0.75.dp, borderColor, shape)
                            .clickable(enabled = enabled) { onSelect(version) }
                            .padding(vertical = 12.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.auto_patch_android_chip_fmt, version),
                            style = MiuixTheme.textStyles.footnote1.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = contentColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Text(
            text = autoPatchSummaryText(selectedVersion),
            style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.Medium),
            color = scheme.primary
        )
        Text(
            text = stringResource(R.string.auto_patch_detected_hint_fmt, detectedVersion, detectedSdkInt),
            style = MiuixTheme.textStyles.footnote2,
            color = scheme.onSurfaceSecondary
        )
    }
}

@Composable
private fun autoPatchSummaryText(version: Int): String = when {
    version >= 17 -> stringResource(R.string.auto_patch_summary_a17)
    version == 15 -> stringResource(R.string.auto_patch_summary_a15)
    else -> stringResource(R.string.auto_patch_summary_base)
}
