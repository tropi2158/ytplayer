@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)

package com.example.playlist

import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/*
 * iOS 27 키트(피그마) 부품 — 모바일 Ios.kt 와 같은 모양, 창 크기에 맞춘 치수.
 * Material 과 같은 이름이라 같은 패키지의 이 함수들이 `material3.*` 보다 먼저 선택돼요.
 */

private val IosGreen = Color(0xFF34C759)
val IosRed = Color(0xFFFF453A)

@Composable
private fun isDark() = MaterialTheme.colorScheme.background.luminance() < 0.5f

@Composable
fun iosFill(): Color = Color(0xFF787880).copy(alpha = if (isDark()) 0.32f else 0.16f)

@Composable
private fun iosFillLight(): Color = Color(0xFF767680).copy(alpha = if (isDark()) 0.24f else 0.12f)

/** 배경 위에 얹는 옅은 판 색 (밝은 테마에서도 보여요) */
@Composable
fun subtle(alpha: Float): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)

@Composable
private fun panelColor(): Color = if (isDark()) Color(0xFF1C1C1F) else Color(0xFFF7F7F8)

// ======================= 스위치 · 슬라이더 =======================

@Composable
fun Switch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val track by animateColorAsState(if (checked) IosGreen else iosFill(), label = "swTrack")
    val x by animateDpAsState(if (checked) 21.dp else 0.dp, spring(dampingRatio = 0.75f, stiffness = 500f), label = "swKnob")
    val src = remember { MutableInteractionSource() }
    Box(
        modifier
            .then(
                if (onCheckedChange != null) Modifier.pointerHoverIcon(PointerIcon.Hand).toggleable(
                    value = checked, interactionSource = src, indication = null,
                    enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange
                ) else Modifier
            )
            .padding(vertical = 4.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .size(width = 64.dp, height = 28.dp)
            .clip(CircleShape)
            .background(track)
            .padding(2.dp)
    ) {
        Box(Modifier.offset(x = x).size(width = 39.dp, height = 24.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f
) {
    val fill = MaterialTheme.colorScheme.primary
    val empty = iosFill()
    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else 0.4f),
        enabled = enabled,
        valueRange = valueRange,
        thumb = {
            Box(Modifier.size(width = 38.dp, height = 24.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(Color.White))
        },
        track = {
            val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
            val f = ((value - valueRange.start) / span).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(empty)) {
                Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(fill))
            }
        }
    )
}

// ======================= 분할 선택 =======================

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val pill = if (isDark()) Color(0xFF636366) else Color.White
    BoxWithConstraints(
        modifier.fillMaxWidth().height(32.dp).clip(CircleShape).background(iosFillLight()).padding(2.dp).selectableGroup()
    ) {
        val w = maxWidth / options.size.coerceAtLeast(1)
        if (selected in options.indices) {
            val x by animateDpAsState(w * selected, spring(dampingRatio = 0.8f, stiffness = 420f), label = "seg")
            Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(CircleShape).background(pill))
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, o ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape).pointerHoverIcon(PointerIcon.Hand)
                        .selectable(selected = i == selected, role = Role.RadioButton, onClick = { onSelect(i) }),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        o, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

// ======================= 버튼 =======================

@Composable
private fun Capsule(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    color: Color,
    ink: Color,
    height: Dp,
    side: Dp,
    size: TextUnit,
    weight: FontWeight = FontWeight.Medium,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .heightIn(min = height)
            .clip(CircleShape)
            .background(color)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = side),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(fontSize = size, fontWeight = weight, letterSpacing = (-0.02).em)) { content() }
        }
    }
}

/** 보통 버튼 (Bordered, 회색 캡슐, 높이 34) */
@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    Capsule(onClick, modifier, enabled, iosFill(), MaterialTheme.colorScheme.onSurface, 34.dp, 14.dp, 15.sp, content = content)

/** 알림창 아래 버튼 자리에서는 TextButton 이 회색 캡슐로 바뀌어요 */
private val LocalAlertActions = compositionLocalOf { false }

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    if (LocalAlertActions.current) {
        Capsule(onClick, modifier, enabled, iosFill(), if (destructive) IosRed else cs.onSurface, 44.dp, 8.dp, 16.sp, content = content)
    } else {
        Capsule(onClick, modifier, enabled, Color.Transparent, if (destructive) IosRed else cs.primary, 34.dp, 12.dp, 15.sp, content = content)
    }
}

@Composable
fun FilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Capsule(
        onClick, modifier, enabled,
        if (selected) cs.primary.copy(alpha = 0.18f) else iosFillLight(),
        if (selected) cs.primary else cs.onSurface,
        30.dp, 12.dp, 14.sp, if (selected) FontWeight.SemiBold else FontWeight.Normal
    ) { label() }
}

@Composable
fun AssistChip(onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    FilterChip(false, onClick, label, modifier, enabled)

@Composable
fun Checkbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.then(
            if (onCheckedChange != null) Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange) else Modifier
        ).size(40.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
            Modifier.size(22.dp), tint = if (checked) cs.primary else cs.onSurface.copy(alpha = 0.3f)
        )
    }
}

/** 동그란 유리 버튼 (상단 막대용) */
@Composable
fun GlassIconButton(icon: ImageVector, desc: String?, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 40.dp, iconSize: Dp = 20.dp) {
    GlassSurface(modifier = modifier.size(size), shape = CircleShape, onClick = onClick) { Icon(icon, desc, Modifier.size(iconSize)) }
}

// ======================= 입력칸 =======================

@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    shape: Shape = RoundedCornerShape(24.dp),
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val cs = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = (-0.02).em)
    BasicTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        textStyle = style.copy(color = cs.onSurface), cursorBrush = SolidColor(cs.primary),
        singleLine = singleLine, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(shape).background(iosFill())
                    .padding(start = 16.dp, end = if (trailingIcon == null) 16.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(LocalContentColor provides cs.onSurface.copy(alpha = 0.6f)) {
                    if (leadingIcon != null) {
                        leadingIcon()
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        if (value.isEmpty()) CompositionLocalProvider(LocalContentColor provides cs.onSurface.copy(alpha = 0.35f)) {
                            ProvideTextStyle(style) { (placeholder ?: label)?.invoke() }
                        }
                        inner()
                    }
                    trailingIcon?.invoke()
                }
            }
        }
    )
}

// ======================= 알림창 =======================

@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false, scrimColor = Color.Black.copy(alpha = 0.35f))) {
        Column(
            modifier.width(400.dp).clip(RoundedCornerShape(34.dp)).background(panelColor()).padding(14.dp)
        ) {
            CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
                Column(
                    Modifier.weight(1f, fill = false).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (title != null) ProvideTextStyle(
                        MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                    ) { title() }
                    if (text != null) ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp)) { text() }
                }
                CompositionLocalProvider(LocalAlertActions provides true) {
                    // 있는 버튼끼리 폭을 똑같이 나눠요 (취소가 왼쪽)
                    val slots: List<@Composable () -> Unit> = listOf(dismissButton ?: {}, confirmButton)
                    Layout(contents = slots, modifier = Modifier.fillMaxWidth()) { groups, c ->
                        val all = groups.flatten()
                        val gap = 10.dp.roundToPx()
                        val w = if (all.isEmpty()) 0 else (c.maxWidth - gap * (all.size - 1)) / all.size
                        val placed = all.map { it.measure(Constraints(minWidth = w, maxWidth = w)) }
                        layout(c.maxWidth, placed.maxOfOrNull { it.height } ?: 0) {
                            placed.forEachIndexed { i, p -> p.placeRelative(i * (w + gap), 0) }
                        }
                    }
                }
            }
        }
    }
}

// ======================= 메뉴 =======================

@Composable
fun DropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.material3.DropdownMenu(
        expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier.widthIn(min = 220.dp),
        shape = RoundedCornerShape(24.dp), containerColor = panelColor(), content = content
    )
}

@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true
) {
    Row(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.35f).pointerHoverIcon(PointerIcon.Hand)
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 38.dp).padding(horizontal = 18.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { leadingIcon() }
            Spacer(Modifier.width(12.dp))
        }
        Box(Modifier.weight(1f, fill = false)) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = (-0.01).em)) { text() }
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(14.dp))
            trailingIcon()
        }
    }
}

// ======================= 묶음 목록 =======================

/** 회색 작은 제목 + 안쪽으로 들어간 둥근 묶음 (Inset Grouped List) */
@Composable
fun InsetSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            title, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = subtle(0.6f),
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp)
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(subtle(0.06f)).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content
        )
    }
}

/** 아래에 잠깐 뜨는 안내: 네모난 Material 막대 대신 알약 모양 */
@Composable
fun ToastPill(data: androidx.compose.material3.SnackbarData) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val pill = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Text(
            data.visuals.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier
                .clip(pill)
                .background((if (dark) Color(0xFF2A2A2D) else Color.White).copy(alpha = 0.96f))
                .border(0.5.dp, subtle(0.12f), pill)
                .padding(horizontal = 20.dp, vertical = 13.dp)
        )
    }
}
