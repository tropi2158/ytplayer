@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.ytplaylist

import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/*
 * iOS 27 키트(피그마) 부품.
 *
 * Material 과 '같은 이름'(Switch, Slider, Button, AlertDialog …)으로 만들었어요.
 * 같은 패키지의 함수가 `import androidx.compose.material3.*` 보다 먼저 선택되므로,
 * 화면 코드는 그대로 두고 모양만 한꺼번에 바뀌어요. 치수는 피그마 값 그대로예요.
 */

private val IosGreen = Color(0xFF34C759)
val IosRed = Color(0xFFFF453A)

@Composable
private fun isDark() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** 채움 색 (Fills/Secondary #787880) */
@Composable
fun iosFill(): Color = Color(0xFF787880).copy(alpha = if (isDark()) 0.32f else 0.16f)

/** 선택된 항목·트랙 같은 옅은 채움 (Fills/Tertiary) */
@Composable
private fun iosFillLight(): Color = Color(0xFF767680).copy(alpha = if (isDark()) 0.24f else 0.12f)

// ======================= 스위치 (64x28, 손잡이 39x24) =======================

@Composable
fun Switch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val track by animateColorAsState(if (checked) IosGreen else iosFill(), label = "swTrack")
    val x by animateDpAsState(if (checked) 21.dp else 0.dp, spring(dampingRatio = 0.75f, stiffness = 500f), label = "swKnob")
    val src = remember { MutableInteractionSource() }
    Box(
        modifier
            .then(
                if (onCheckedChange != null) Modifier.toggleable(
                    value = checked, interactionSource = src, indication = null,
                    enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange
                ) else Modifier
            )
            .padding(vertical = 8.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .size(width = 64.dp, height = 28.dp)
            .clip(CircleShape)
            .background(track)
            .padding(2.dp)
    ) {
        Box(Modifier.offset(x = x).size(width = 39.dp, height = 24.dp).clip(CircleShape).background(Color.White))
    }
}

// ======================= 슬라이더 (트랙 6, 손잡이 38x24) =======================

@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val fill = MaterialTheme.colorScheme.primary
    val empty = iosFill()
    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else 0.4f),
        enabled = enabled,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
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

// ======================= 분할 선택 (높이 32, 안쪽 여백 2, 13pt) =======================

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val pill = if (isDark()) Color(0xFF636366) else Color.White
    BoxWithConstraints(
        modifier.fillMaxWidth().height(36.dp).clip(CircleShape).background(iosFillLight()).padding(2.dp).selectableGroup()
    ) {
        val w = maxWidth / options.size.coerceAtLeast(1)
        if (selected in options.indices) {
            val x by animateDpAsState(w * selected, spring(dampingRatio = 0.8f, stiffness = 420f), label = "seg")
            Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(CircleShape).background(pill))
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, o ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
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
    height: androidx.compose.ui.unit.Dp,
    side: androidx.compose.ui.unit.Dp,
    size: androidx.compose.ui.unit.TextUnit,
    weight: FontWeight = FontWeight.Medium,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .heightIn(min = height)
            .clip(CircleShape)
            .background(color)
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

/** 강조 버튼 (Prominent, 50 높이 캡슐) */
@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Capsule(onClick, modifier, enabled, cs.primary, cs.onPrimary, 50.dp, 22.dp, 17.sp, FontWeight.SemiBold, content)
}

/** 보통 버튼 (Bordered, 회색 캡슐) */
@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    Capsule(onClick, modifier, enabled, iosFill(), MaterialTheme.colorScheme.onSurface, 50.dp, 18.dp, 16.sp, content = content)

@Composable
fun FilledTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    OutlinedButton(onClick, modifier, enabled, content)

@Composable
fun FilledTonalIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(
        modifier.alpha(if (enabled) 1f else 0.4f).size(44.dp).clip(CircleShape).background(iosFill())
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

/** 알림창 아래 버튼 자리에서는 TextButton 이 48 높이 회색 캡슐로 바뀌어요 */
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
        Capsule(onClick, modifier, enabled, iosFill(), if (destructive) IosRed else cs.onSurface, 48.dp, 8.dp, 17.sp, content = content)
    } else {
        Capsule(onClick, modifier, enabled, Color.Transparent, if (destructive) IosRed else cs.primary, 44.dp, 12.dp, 16.sp, content = content)
    }
}

/** 고르는 칩 (Button 스타일 Toggle: 켜지면 강조색 18% 위에 강조색 글자, 높이 34) */
@Composable
fun FilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Capsule(
        onClick, modifier, enabled,
        if (selected) cs.primary.copy(alpha = 0.18f) else iosFillLight(),
        if (selected) cs.primary else cs.onSurface,
        34.dp, 14.dp, 15.sp, if (selected) FontWeight.SemiBold else FontWeight.Normal
    ) { label() }
}

@Composable
fun AssistChip(onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    FilterChip(false, onClick, label, modifier, enabled)

/** 여러 개 고르기 표시 (동그란 체크) */
@Composable
fun Checkbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.then(
            if (onCheckedChange != null) Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange) else Modifier
        ).size(44.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
            Modifier.size(24.dp), tint = if (checked) cs.primary else cs.onSurface.copy(alpha = 0.3f)
        )
    }
}

// ======================= 입력칸 (높이 48~52, 둥근 채움) =======================

@Composable
fun TextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    shape: Shape = RoundedCornerShape(26.dp),
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val cs = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.02).em)
    BasicTextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        textStyle = style.copy(color = cs.onSurface), cursorBrush = SolidColor(cs.primary),
        singleLine = singleLine, minLines = minLines,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(iosFill()).padding(start = 16.dp, end = if (trailingIcon == null) 16.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(LocalContentColor provides cs.onSurface.copy(alpha = 0.6f)) {
                    if (leadingIcon != null) {
                        leadingIcon()
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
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
    minLines: Int = 1,
    shape: Shape = RoundedCornerShape(26.dp),
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) = TextField(value, onValueChange, modifier, label, placeholder, leadingIcon, trailingIcon, singleLine, minLines, shape, keyboardOptions, keyboardActions)

// ======================= 알림창 (모서리 34, 여백 14, 버튼 48) =======================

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
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0.3f) }
        Column(
            modifier.padding(horizontal = 24.dp, vertical = 24.dp).widthIn(max = 340.dp).fillMaxWidth()
                .clip(RoundedCornerShape(34.dp)).background(sheetColor()).padding(14.dp)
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
        shape = RoundedCornerShape(28.dp), containerColor = sheetColor(), content = content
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
        modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.35f).clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 44.dp).padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { leadingIcon() }
            Spacer(Modifier.width(12.dp))
        }
        Box(Modifier.weight(1f, fill = false)) {
            ProvideTextStyle(MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 20.sp, letterSpacing = (-0.02).em)) { text() }
        }
        if (trailingIcon != null) {
            Spacer(Modifier.width(14.dp))
            trailingIcon()
        }
    }
}

// ======================= 시트 (위 모서리 38, 손잡이 58x4) =======================

@Composable
fun ModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = sheetColor(),
    content: @Composable ColumnScope.() -> Unit
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp), containerColor = containerColor,
        scrimColor = Color.Black.copy(alpha = 0.3f),
        dragHandle = {
            Box(Modifier.padding(top = 6.dp, bottom = 15.dp).size(width = 58.dp, height = 4.dp).clip(CircleShape).background(subtle(0.25f)))
        },
        content = content
    )
}

// ======================= 큰 제목 화면 / 탭 막대 =======================

enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("홈", Icons.Default.Home),
    STATS("통계", Icons.Default.BarChart),
    TOOLS("도구", Icons.Default.Apps),
    SETTINGS("설정", Icons.Default.Settings)
}

/** 위로 스크롤한 내용이 상태 표시줄 글자와 겹치지 않게 서서히 사라지게 (iOS 스크롤 가장자리 효과) */
@Composable
fun Modifier.fadeUnderStatusBar(): Modifier {
    val top = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    if (top <= 0f) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black, endY = top * 1.15f),
            blendMode = BlendMode.DstIn
        )
    }
}

/** 화면 맨 아래에 까는 어두운(밝은 테마에선 밝은) 그라데이션. 누르기는 그대로 뒤로 통과해요 */
@Composable
fun BottomScrim(height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val c = if (isDark()) Color(0xFF050507) else MaterialTheme.colorScheme.background
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier.fillMaxWidth().height(height + nav).background(
            Brush.verticalGradient(
                0f to c.copy(alpha = 0f), 0.35f to c.copy(alpha = 0.6f), 0.6f to c.copy(alpha = 0.94f), 1f to c
            )
        )
    )
}

/** 큰 제목(34pt) 아래로 내용이 이어지는 탭 화면 */
@Composable
fun TabPage(title: String, bottomInset: androidx.compose.ui.unit.Dp, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().fadeUnderStatusBar(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 680.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .statusBarsPadding().navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = bottomInset + 24.dp)
        ) {
            LargeTitle(title)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier, style = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp, lineHeight = 41.sp),
        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis
    )
}

/** 안쪽으로 들어간 묶음 (Inset Grouped List) */
@Composable
fun InsetGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(subtle(0.08f)), content = content)
}

/** 묶음 속 한 줄 (높이 52, 제목 17, 오른쪽 꺾쇠) */
@Composable
fun InsetRow(icon: ImageVector, title: String, desc: String?, divider: Boolean, onClick: () -> Unit) {
    val tick = rememberTick()
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clickable { tick(); onClick() }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(24.dp), tint = cs.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.02).em)
                if (desc != null) Text(desc, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurface.copy(alpha = 0.6f))
            }
            Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = cs.onSurface.copy(alpha = 0.3f))
        }
        if (divider) Box(Modifier.padding(start = 54.dp, end = 16.dp).fillMaxWidth().height(0.5.dp).background(subtle(0.14f)))
    }
}

val TAB_BAR_HEIGHT = 62.dp

/** 떠 있는 유리 탭 막대 + 따로 떨어진 동그란 검색 버튼 (피그마 Tab Bar) */
@Composable
fun IosTabBar(selected: AppTab, onSelect: (AppTab) -> Unit, onSearch: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val tick = rememberTick()
    val accent = AlbumAccent.color.let { if (!isDark() && it == Color.White) cs.primary else it }
    Row(modifier.widthIn(max = 460.dp).fillMaxWidth().height(TAB_BAR_HEIGHT), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassSurface(Modifier.weight(1f).fillMaxHeight(), shape = CircleShape, strong = true) {
            // 뒤 글자가 비쳐도 탭 이름이 또렷하게
            Box(Modifier.fillMaxSize().background(sheetColor().copy(alpha = 0.55f)))
            BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp).selectableGroup()) {
                val w = maxWidth / AppTab.entries.size
                val x by animateDpAsState(w * selected.ordinal, spring(dampingRatio = 0.75f, stiffness = 380f), label = "tabPill")
                Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(CircleShape).background(subtle(0.12f)))
                Row(Modifier.fillMaxSize()) {
                    AppTab.entries.forEach { t ->
                        val on = t == selected
                        val ink = if (on) accent else cs.onSurface.copy(alpha = 0.9f)
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                                .selectable(selected = on, role = Role.Tab, onClick = { tick(); onSelect(t) }),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                        ) {
                            Box(Modifier.height(28.dp), contentAlignment = Alignment.Center) { Icon(t.icon, null, Modifier.size(24.dp), tint = ink) }
                            Text(t.label, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, color = ink, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        GlassSurface(Modifier.size(TAB_BAR_HEIGHT), shape = CircleShape, strong = true, onClick = { tick(); onSearch() }) {
            Box(Modifier.fillMaxSize().background(sheetColor().copy(alpha = 0.55f)))
            Icon(Icons.Default.Search, "유튜브에서 찾기", Modifier.size(26.dp).align(Alignment.Center))
        }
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
