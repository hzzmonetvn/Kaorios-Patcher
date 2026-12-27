package com.kaorios.patcher.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.kaorios.patcher.R
import com.kaorios.patcher.ui.theme.LocalIsPatcherDarkTheme
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox as MiuixCheckbox
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixHorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

val PatcherCardRadius = 20.dp
val PatcherFieldRadius = 14.dp
val PatcherGutter = 16.dp

enum class PatcherDialogButtonRole { NONE, CONFIRM, DISMISS }

private val LocalPatcherDialogButtonRole = compositionLocalOf { PatcherDialogButtonRole.NONE }

@Composable
fun PatcherScaffold(
    modifier: Modifier = Modifier,
    containerColor: Color = MiuixTheme.colorScheme.background,
    contentWindowInsets: WindowInsets = WindowInsets(0, 0, 0, 0),
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    MiuixScaffold(
        modifier = modifier,
        containerColor = containerColor,
        contentWindowInsets = contentWindowInsets,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        content = content
    )
}

@Composable
fun PatcherTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    containerColor: Color = MiuixTheme.colorScheme.background
) {
    SmallTopAppBar(
        title = title,
        modifier = modifier.statusBarsPadding(),
        color = containerColor,
        titleColor = MiuixTheme.colorScheme.onSurface,
        navigationIcon = navigationIcon,
        actions = actions,
        defaultWindowInsetsPadding = false,
        navigationIconPadding = 12.dp,
        actionIconPadding = 12.dp
    )
}

@Composable
fun PatcherBackButton(
    onClick: () -> Unit,
    icon: ImageVector = Icons.AutoMirrored.Filled.ArrowBack,
    contentDescription: String? = stringResource(R.string.cd_back)
) {
    PatcherTopBarActionButton(
        onClick = onClick,
        icon = icon,
        contentDescription = contentDescription
    )
}

@Composable
fun PatcherTopBarActionButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String?,
    enabled: Boolean = true,
    tint: Color = MiuixTheme.colorScheme.onSurface
) {
    val resolvedTint = if (enabled) tint else MiuixTheme.colorScheme.onSurfaceSecondary.copy(alpha = 0.45f)
    MiuixIconButton(
        onClick = onClick,
        enabled = enabled,
        minWidth = 40.dp,
        minHeight = 40.dp
    ) {
        MiuixIcon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = resolvedTint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
fun PatcherCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = PatcherCardRadius,
    shape: Shape = RoundedCornerShape(cornerRadius),
    containerColor: Color = MiuixTheme.colorScheme.surface,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = LocalIsPatcherDarkTheme.current
    val borderColor = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)
    val base = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(containerColor, shape)
        .border(0.75.dp, borderColor, shape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(contentPadding)
    CompositionLocalProvider(LocalContentColor provides MiuixTheme.colorScheme.onSurface) {
        Column(modifier = base, content = content)
    }
}

@Composable
fun PatcherSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    insideMargin: PaddingValues = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
) {
    SmallTitle(
        text = text,
        modifier = modifier,
        textColor = MiuixTheme.colorScheme.onBackgroundVariant,
        insideMargin = insideMargin
    )
}

@Composable
fun PatcherDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = 0.dp
) {
    MiuixHorizontalDivider(
        modifier = modifier.padding(start = startIndent),
        color = MiuixTheme.colorScheme.dividerLine
    )
}

@Composable
fun PatcherIconBadge(
    icon: ImageVector,
    tint: Color = MiuixTheme.colorScheme.primary,
    containerColor: Color = tint.copy(alpha = if (LocalIsPatcherDarkTheme.current) 0.20f else 0.12f),
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        MiuixIcon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun PatcherBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MiuixTheme.colorScheme.primary.copy(alpha = if (LocalIsPatcherDarkTheme.current) 0.22f else 0.12f),
    contentColor: Color = MiuixTheme.colorScheme.primary
) {
    Box(
        modifier = modifier
            .wrapContentWidth()
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun PatcherPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 16.dp,
    containerColor: Color = MiuixTheme.colorScheme.primary,
    contentColor: Color = MiuixTheme.colorScheme.onPrimary,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    val resolvedContent = if (enabled) contentColor else scheme.disabledOnPrimaryButton
    MiuixButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        cornerRadius = cornerRadius,
        minHeight = 48.dp,
        colors = MiuixButtonDefaults.buttonColorsPrimary(
            color = containerColor,
            contentColor = contentColor,
            disabledColor = scheme.disabledPrimaryButton,
            disabledContentColor = scheme.disabledOnPrimaryButton
        ),
        insideMargin = contentPadding
    ) {
        CompositionLocalProvider(LocalContentColor provides resolvedContent) {
            ProvideTextStyle(MiuixTheme.textStyles.button.copy(color = resolvedContent, fontWeight = FontWeight.SemiBold)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    content = content
                )
            }
        }
    }
}

@Composable
fun PatcherSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 16.dp,
    selected: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
    content: @Composable RowScope.() -> Unit
) {
    val scheme = MiuixTheme.colorScheme
    val dark = LocalIsPatcherDarkTheme.current
    val container = when {
        selected -> scheme.primary.copy(alpha = if (dark) 0.24f else 0.14f)
        dark -> Color.White.copy(alpha = 0.09f)
        else -> Color.Black.copy(alpha = 0.055f)
    }
    val fg = when {
        !enabled -> scheme.disabledOnSecondaryVariant
        selected -> scheme.primary
        else -> scheme.onSurface
    }
    val outline = when {
        selected -> scheme.primary.copy(alpha = 0.45f)
        dark -> Color.White.copy(alpha = 0.08f)
        else -> Color.Black.copy(alpha = 0.04f)
    }
    val shape = RoundedCornerShape(cornerRadius)
    MiuixButton(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 44.dp)
            .border(0.75.dp, outline, shape),
        enabled = enabled,
        cornerRadius = cornerRadius,
        minHeight = 44.dp,
        colors = MiuixButtonDefaults.buttonColors(
            color = container,
            contentColor = fg,
            disabledColor = scheme.disabledSecondaryVariant,
            disabledContentColor = scheme.disabledOnSecondaryVariant
        ),
        insideMargin = contentPadding
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            ProvideTextStyle(MiuixTheme.textStyles.button.copy(color = fg, fontWeight = FontWeight.Medium)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    content = content
                )
            }
        }
    }
}

@Composable
fun PatcherDialogActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val role = LocalPatcherDialogButtonRole.current
    val scheme = MiuixTheme.colorScheme
    val bg = when {
        destructive && role == PatcherDialogButtonRole.CONFIRM -> scheme.error
        role == PatcherDialogButtonRole.CONFIRM -> scheme.primary
        role == PatcherDialogButtonRole.DISMISS -> scheme.secondaryVariant
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> scheme.disabledOnSecondaryVariant
        destructive && role == PatcherDialogButtonRole.CONFIRM -> Color.White
        role == PatcherDialogButtonRole.CONFIRM -> scheme.onPrimary
        role == PatcherDialogButtonRole.DISMISS -> scheme.onSecondaryVariant
        else -> scheme.primary
    }
    MiuixButton(
        onClick = onClick,
        modifier = (if (role != PatcherDialogButtonRole.NONE) modifier.fillMaxWidth() else modifier)
            .heightIn(min = 46.dp),
        enabled = enabled,
        cornerRadius = 14.dp,
        minHeight = 46.dp,
        colors = MiuixButtonDefaults.buttonColors(
            color = bg,
            contentColor = fg,
            disabledColor = scheme.disabledSecondaryVariant,
            disabledContentColor = scheme.disabledOnSecondaryVariant
        ),
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        CompositionLocalProvider(LocalContentColor provides fg) {
            ProvideTextStyle(MiuixTheme.textStyles.button.copy(color = fg, fontWeight = FontWeight.SemiBold)) {
                content()
            }
        }
    }
}

@Composable
fun PatcherSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (onCheckedChange == null) {
        Box(
            modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 40.dp),
            contentAlignment = Alignment.Center
        ) {
            MiuixSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
        return
    }
    Box(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 40.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            ),
        contentAlignment = Alignment.Center
    ) {
        MiuixSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun PatcherCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val state = ToggleableState(checked)
    if (onCheckedChange == null) {
        Box(
            modifier = modifier.sizeIn(minWidth = 36.dp, minHeight = 36.dp),
            contentAlignment = Alignment.Center
        ) {
            MiuixCheckbox(state = state, onClick = null, enabled = enabled)
        }
        return
    }
    Box(
        modifier = modifier
            .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            ),
        contentAlignment = Alignment.Center
    ) {
        MiuixCheckbox(state = state, onClick = null, enabled = enabled)
    }
}

@Composable
fun PatcherSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true
) {
    MiuixSlider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange
    )
}

@Composable
fun PatcherTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
    textStyle: TextStyle = MiuixTheme.textStyles.body1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    fieldModifier: Modifier = Modifier,
    cornerRadius: Dp = PatcherFieldRadius
) {
    val scheme = MiuixTheme.colorScheme
    val dark = LocalIsPatcherDarkTheme.current
    val bg = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.045f)
    val border = if (dark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.06f)
    val shape = RoundedCornerShape(cornerRadius)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurfaceSecondary,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .clip(shape)
                .background(bg, shape)
                .border(0.75.dp, border, shape)
                .then(fieldModifier)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            enabled = enabled,
            singleLine = singleLine,
            maxLines = maxLines,
            textStyle = textStyle.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            decorationBox = { innerTextField ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (leadingIcon != null) {
                        CompositionLocalProvider(LocalContentColor provides scheme.onSurfaceSecondary) {
                            leadingIcon()
                        }
                    }
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && !placeholder.isNullOrEmpty()) {
                            Text(
                                text = placeholder,
                                style = textStyle,
                                color = scheme.onSurfaceSecondary.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                    if (trailingIcon != null) {
                        CompositionLocalProvider(LocalContentColor provides scheme.onSurfaceSecondary) {
                            trailingIcon()
                        }
                    }
                }
            }
        )
    }
}

@Composable
fun PatcherSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (options.isEmpty()) return
    val dark = LocalIsPatcherDarkTheme.current
    val scheme = MiuixTheme.colorScheme
    val trackColor = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.055f)
    val thumbColor = if (dark) Color(0xFF2C2C2E) else Color.White
    val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(trackColor)
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / options.size
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * safeIndex,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "segmented_offset"
        )
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(11.dp))
                .background(thumbColor)
                .border(
                    0.5.dp,
                    if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f),
                    RoundedCornerShape(11.dp)
                )
        )
        Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { idx, label ->
                val isSelected = idx == safeIndex
                val fg by animateColorAsState(
                    targetValue = if (isSelected) scheme.onSurface else scheme.onSurfaceSecondary,
                    label = "segmented_fg"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelected(idx) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MiuixTheme.textStyles.footnote1.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun PatcherSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    iconTint: Color = MiuixTheme.colorScheme.primary
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            PatcherIconBadge(icon = icon, tint = iconTint, size = 34.dp, iconSize = 18.dp, cornerRadius = 10.dp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.headline1.copy(fontWeight = FontWeight.Medium),
                color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceSecondary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary
                )
            }
        }
        PatcherSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
fun PatcherDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    scrollableText: Boolean = true,
    enableWindowDim: Boolean = true,
    maxWidth: Dp = DialogDefaults.MaxWidth
) {
    val outsideDismiss: () -> Unit = if (properties.dismissOnClickOutside) onDismissRequest else ({})
    WindowDialog(
        show = true,
        onDismissRequest = outsideDismiss,
        modifier = modifier,
        title = null,
        summary = null,
        backgroundColor = MiuixTheme.colorScheme.surface,
        enableWindowDim = enableWindowDim,
        cornerRadius = 26.dp,
        maxWidth = maxWidth
    ) {
        if (!properties.dismissOnClickOutside || !properties.dismissOnBackPress) {
            BackHandler(enabled = true) {
                if (properties.dismissOnBackPress) onDismissRequest()
            }
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            if (title != null) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalContentColor provides DialogDefaults.titleColor()) {
                        ProvideTextStyle(
                            MiuixTheme.textStyles.title4.copy(
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        ) {
                            title()
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (text != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .then(if (scrollableText) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                ) {
                    CompositionLocalProvider(LocalContentColor provides DialogDefaults.summaryColor()) {
                        ProvideTextStyle(MiuixTheme.textStyles.body1) {
                            text()
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (dismissButton != null) {
                    Box(Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalPatcherDialogButtonRole provides PatcherDialogButtonRole.DISMISS) {
                            dismissButton()
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalPatcherDialogButtonRole provides PatcherDialogButtonRole.CONFIRM) {
                        confirmButton()
                    }
                }
            }
        }
    }
}
