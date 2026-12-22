@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.ytplaylist

import androidx.compose.foundation.border
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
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

/**
 * 흰 손잡이. 만지는 동안에는 부풀며 투명한 유리 렌즈로 바뀌어 아래 트랙이 휘어 보여요.
 * p = 0(흰 알약) ~ 1(유리)
 */
@Composable
private fun GlassKnob(under: Backdrop?, p: () -> Float, modifier: Modifier = Modifier) {
    val dark = isDark()
    val spec = remember(dark) { GlassSpecs.lens(dark).copy(bevel = 9.dp, bend = 11.dp, zoom = 1f, shadow = 8.dp) }
    val solid = !LocalGlass.current || !liquidSupported
    Box(
        modifier.size(width = 39.dp, height = 24.dp)
            .graphicsLayer {
                val v = p()
                scaleX = 1f + 0.36f * v
                scaleY = 1f + 0.46f * v
            }
            .glassShadow(CircleShape, 6.dp, 0.22f)
            .then(if (solid) Modifier else Modifier.liquidGlass(under, CircleShape, spec, dark, visible = p))
            .drawBehind { drawRoundRect(Color.White.copy(alpha = if (solid) 1f else (1f - p() * 0.94f).coerceIn(0f, 1f)), cornerRadius = CornerRadius(size.height / 2f)) }
    )
}

/** 손잡이 밑에 깔린 것: 화면 배경 + 트랙 */
@Composable
private fun rememberUnder(track: LayerBackdrop): Backdrop {
    val bg = LocalBackdrop.current
    return remember(bg, track) { if (bg == null) track else StackBackdrop(listOf(bg, track)) }
}

@Composable
fun Switch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val track by animateColorAsState(if (checked) IosGreen else iosFill(), label = "swTrack")
    val x by animateDpAsState(if (checked) 21.dp else 0.dp, spring(dampingRatio = 0.75f, stiffness = 500f), label = "swKnob")
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    // 톡 눌러도 유리로 변하는 게 보이도록, 옮겨 가는 동안에도 유리로 있어요
    val moving = x != (if (checked) 21.dp else 0.dp)
    val glass = animateFloatAsState(if (enabled && (pressed || moving)) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "swGlass")
    val trackDrop = rememberBackdrop()
    val under = rememberUnder(trackDrop)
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
    ) {
        Box(Modifier.fillMaxSize().backdropSource(trackDrop).clip(CircleShape).background(track))
        GlassKnob(under, { glass.value.coerceIn(0f, 1f) }, Modifier.offset(x = x + 2.dp, y = 2.dp))
    }
}

// ======================= 슬라이더 (트랙 6, 손잡이 39x24) =======================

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
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val dragged by src.collectIsDraggedAsState()
    val glass = animateFloatAsState(if (enabled && (pressed || dragged)) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = 480f), label = "slGlass")
    val trackDrop = rememberBackdrop()
    val under = rememberUnder(trackDrop)
    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.alpha(if (enabled) 1f else 0.4f),
        enabled = enabled,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = src,
        thumb = { GlassKnob(under, { glass.value.coerceIn(0f, 1f) }) },
        track = {
            val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
            val f = ((value - valueRange.start) / span).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(6.dp).backdropSource(trackDrop).clip(CircleShape).background(empty)) {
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
    val scene by rememberSceneSnapshot(LocalGlass.current)
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0.3f) }
        Column(
            modifier.padding(horizontal = 24.dp, vertical = 24.dp).widthIn(max = 340.dp).fillMaxWidth()
                .glassPanel(scene, RoundedCornerShape(34.dp)).padding(14.dp)
        ) {
            CompositionLocalProvider(LocalContentColor provides cs.onSurface, LocalBackdrop provides null) {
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

/** 시트·메뉴·알림창의 유리 바탕. 찍은 화면이 아직 없거나 글래스를 껐으면 원래 시트 색 */
@Composable
fun Modifier.glassPanel(scene: Backdrop?, shape: Shape): Modifier {
    val solid = sheetColor()
    if (!LocalGlass.current) return this.clip(shape).background(solid)
    val dark = isDark()
    val spec = GlassSpecs.panel(dark, LocalGlassClear.current)
    // 화면을 찍는 짧은 순간엔 불투명했다가 스르륵 유리로
    val a by animateFloatAsState(if (scene != null) 0f else 1f, tween(160), label = "panelIn")
    return this
        .liquidGlass(scene, shape, spec, dark, tint = { lerp(spec.tint, solid, a) })
        .clip(shape)
}

/**
 * 버튼에서 유리가 부풀어 나와 메뉴가 되는 iOS 26 식 메뉴.
 * 버튼 자리(동그라미)에서 시작해 스프링으로 메뉴 크기까지 자라고, 닫으면 다시 버튼으로 모여요.
 */
@Composable
fun DropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val open = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    val glassOn = LocalGlass.current
    val scene by rememberSceneSnapshot(glassOn && expanded)
    LaunchedEffect(expanded) {
        if (expanded) {
            shown = true
            // 유리가 비칠 화면이 찍힐 때까지 아주 잠깐만 기다려요
            if (glassOn) kotlinx.coroutines.withTimeoutOrNull(90) { snapshotFlow { scene }.first { it != null } }
            open.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 420f))
        } else if (shown) {
            open.animateTo(0f, spring(dampingRatio = 0.95f, stiffness = 700f))
            shown = false
        }
    }
    if (!shown) return
    val density = LocalDensity.current
    val margin = with(density) { 24.dp.roundToPx() }
    var fromRight by remember { mutableStateOf(true) }
    var fromBottom by remember { mutableStateOf(false) }
    var anchorPx by remember { mutableStateOf(with(density) { 44.dp.toPx() }) }
    val place = remember(margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                fromRight = anchorBounds.center.x > windowSize.width / 2
                anchorPx = anchorBounds.height.toFloat().coerceAtLeast(1f)
                val x = if (fromRight) anchorBounds.right - popupContentSize.width + margin else anchorBounds.left - margin
                val down = anchorBounds.top - margin
                fromBottom = down + popupContentSize.height > windowSize.height && anchorBounds.center.y > windowSize.height / 2
                val y = if (fromBottom) anchorBounds.bottom - popupContentSize.height + margin else down
                return IntOffset(x, y)
            }
        }
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val dark = isDark()
    Popup(popupPositionProvider = place, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
        CompositionLocalProvider(LocalContentColor provides ink, LocalBackdrop provides null) {
            val shape = remember(density) { MenuShape({ open.value }, { fromRight }, { fromBottom }, { anchorPx }, with(density) { 28.dp.toPx() }) }
            Box(Modifier.padding(24.dp)) {
                Box(
                    modifier.width(IntrinsicSize.Max).widthIn(min = 230.dp, max = 320.dp)
                        .graphicsLayer { alpha = (open.value * 5f).coerceIn(0f, 1f) }
                        .glassShadow(shape, 28.dp, if (dark) 0.40f else 0.20f)
                        .menuGlass(scene, shape, { open.value }, { fromRight }, { fromBottom }, { anchorPx })
                ) {
                    Column(
                        Modifier.fillMaxWidth().graphicsLayer {
                            // 유리가 다 퍼질 즈음 글자가 또렷해져요
                            val v = open.value
                            alpha = ((v - 0.35f) / 0.5f).coerceIn(0f, 1f)
                            val sc = 0.82f + 0.18f * v
                            scaleX = sc
                            scaleY = sc
                            transformOrigin = TransformOrigin(if (fromRight) 1f else 0f, if (fromBottom) 1f else 0f)
                        }.verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                        content = content
                    )
                }
            }
        }
    }
}

/** 메뉴가 자라는 동안의 유리 영역 (버튼 크기 → 메뉴 전체) */
private fun menuRect(full: Size, v: Float, right: Boolean, bottom: Boolean, anchor: Float): Rect {
    val t = v.coerceAtLeast(0f)
    val w = anchor + (full.width - anchor) * t
    val h = anchor + (full.height - anchor) * t
    val left = if (right) full.width - w else 0f
    val top = if (bottom) full.height - h else 0f
    return Rect(left, top, left + w, top + h)
}

private class MenuShape(
    val v: () -> Float, val right: () -> Boolean, val bottom: () -> Boolean, val anchor: () -> Float, val corner: Float
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = menuRect(size, v(), right(), bottom(), anchor())
        val c = minOf(corner, r.width / 2f, r.height / 2f)
        return Outline.Rounded(RoundRect(r, CornerRadius(c)))
    }
}

/** 자라는 메뉴의 유리: 크기가 매 프레임 바뀌므로 안쪽에 딱 맞는 상자를 하나 두고 그 상자를 유리로 그려요 */
@Composable
private fun Modifier.menuGlass(
    scene: Backdrop?, shape: Shape, v: () -> Float, right: () -> Boolean, bottom: () -> Boolean, anchor: () -> Float
): Modifier {
    val solid = sheetColor()
    val dark = isDark()
    fun DrawScope.edge() = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@edge)) }
    if (!LocalGlass.current) return this.drawWithContent {
        clipPath(edge()) {
            drawRect(solid)
            this@drawWithContent.drawContent()
        }
    }
    val spec = GlassSpecs.panel(dark, LocalGlassClear.current)
    val tintA by animateFloatAsState(if (scene != null) 0f else 1f, tween(160), label = "menuTint")
    return this
        .liquidGlass(scene, shape, spec, dark, tint = { lerp(spec.tint, solid, tintA) }, area = { full -> menuRect(full, v(), right(), bottom(), anchor()) })
        .drawWithContent { clipPath(edge()) { this@drawWithContent.drawContent() } }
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
    val glass = LocalGlass.current
    val scene by rememberSceneSnapshot(glass)
    val shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp)
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState,
        shape = shape, containerColor = if (glass) Color.Transparent else containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = Color.Black.copy(alpha = 0.3f),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        // 손잡이까지 한 장의 유리로
        Column((if (glass) Modifier.glassPanel(scene, shape) else Modifier).navigationBarsPadding()) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 15.dp)
                    .size(width = 58.dp, height = 4.dp).clip(CircleShape).background(subtle(0.25f))
            )
            CompositionLocalProvider(LocalBackdrop provides null) { content() }
        }
    }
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
/** 스크롤해서 접힌 막대의 높이 (탭 동그라미 · 미니 플레이어 · 검색이 한 줄) */
val BAR_COMPACT_HEIGHT = 52.dp

/**
 * 떠 있는 유리 탭 막대 + 따로 떨어진 동그란 검색 버튼.
 * - 막대를 누르거나 끌면 선택 표시가 투명한 렌즈로 부풀어, 지나가는 아이콘이 휘고 커져 보여요
 * - compact(0~1): 아래로 스크롤하면 지금 탭 하나만 남은 동그라미로 접혀요
 */
@Composable
fun IosTabBar(
    selected: AppTab,
    onSelect: (AppTab) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Float = 0f,
    onExpand: () -> Unit = {}
) {
    val tick = rememberTick()
    BoxWithConstraints(modifier.widthIn(max = 460.dp).fillMaxWidth()) {
        val c = compact.coerceIn(0f, 1f)
        val h = lerp(TAB_BAR_HEIGHT, BAR_COMPACT_HEIGHT, c)
        val barW = lerp(maxWidth - h - 8.dp, h, compact.coerceIn(0f, 1.04f))
        TabCapsule(selected, onSelect, Modifier.align(Alignment.BottomStart).width(barW).height(h), c, onExpand)
        GlassSurface(Modifier.align(Alignment.BottomEnd).size(h), shape = CircleShape, strong = true, onClick = { tick(); onSearch() }) {
            Icon(Icons.Default.Search, "유튜브에서 찾기", Modifier.size(26.dp).align(Alignment.Center))
        }
    }
}

@Composable
private fun TabCapsule(selected: AppTab, onSelect: (AppTab) -> Unit, modifier: Modifier, c: Float, onExpand: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = isDark()
    val tick = rememberTick()
    val scope = rememberCoroutineScope()
    val accent = AlbumAccent.color.let { if (!dark && it == Color.White) cs.primary else it }
    val tabs = AppTab.entries
    val behind = LocalBackdrop.current
    val liquid = LocalGlass.current && liquidSupported && behind != null && behind.usableIn(LocalView.current)
    val spec = GlassSpecs.bar(dark, LocalGlassClear.current)
    val lensSpec = remember(dark) { GlassSpecs.lens(dark) }

    val at = remember { Animatable(selected.ordinal.toFloat()) }
    var touching by remember { mutableStateOf(false) }
    val lens = animateFloatAsState(if (touching) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "tabLens")
    LaunchedEffect(selected, touching) {
        if (!touching) at.animateTo(selected.ordinal.toFloat(), spring(dampingRatio = 0.7f, stiffness = 360f))
    }
    val near by remember { derivedStateOf { if (touching) at.value.roundToInt().coerceIn(0, tabs.size - 1) else -1 } }
    val pick by rememberUpdatedState(onSelect)
    val bar = rememberBackdrop()
    val under = remember(behind, bar) { if (behind == null) bar else StackBackdrop(listOf(behind, bar)) }
    val flat = sheetColor()

    BoxWithConstraints(
        modifier
            .graphicsLayer {
                val g = 1f + 0.018f * lens.value
                scaleX = g
                scaleY = g
            }
            .glassShadow(CircleShape, spec.shadow, spec.shadowAlpha)
            .then(
                if (c > 0.5f) Modifier.clip(CircleShape).clickable(onClickLabel = "탭 막대 펼치기") { tick(); onExpand() }
                else Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        down.consume()
                        fun slot(x: Float) = (x / size.width * tabs.size - 0.5f).coerceIn(-0.12f, tabs.size - 0.88f)
                        var goal = slot(down.position.x)
                        touching = true
                        tick()
                        scope.launch { at.animateTo(goal, spring(dampingRatio = 0.72f, stiffness = 520f)) }
                        var last = goal.roundToInt()
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                            ch.consume()
                            if (!ch.pressed) break
                            goal = slot(ch.position.x)
                            if (goal.roundToInt() != last) { last = goal.roundToInt(); tick() }
                            scope.launch { at.animateTo(goal, spring(dampingRatio = 0.85f, stiffness = 1400f)) }
                        }
                        pick(tabs[goal.roundToInt().coerceIn(0, tabs.size - 1)])
                        // 톡 누른 것도 렌즈가 미끄러지는 게 보이도록 도착할 때까지 조금 더 유리로
                        scope.launch {
                            delay(170)
                            touching = false
                        }
                    }
                }
            )
    ) {
        val inner = 4.dp
        val w = (maxWidth - inner * 2) / tabs.size
        // ----- 막대 한 장 (유리 + 선택 표시 + 아이콘): 렌즈가 이걸 다시 굴절시켜요 -----
        Box(Modifier.fillMaxSize().backdropSource(bar)) {
            Box(
                Modifier.fillMaxSize().then(
                    if (liquid) Modifier.liquidGlass(behind, CircleShape, spec, dark)
                    else Modifier.clip(CircleShape).background(flat.copy(alpha = 0.96f)).border(0.5.dp, subtle(0.12f), CircleShape)
                )
            )
            val open = (1f - c * 2.2f).coerceIn(0f, 1f)
            if (open > 0f) {
                val pill = subtle(if (dark) 0.14f else 0.09f)
                Box(
                    Modifier.fillMaxSize().padding(inner).graphicsLayer { alpha = open }.drawBehind {
                        val cw = size.width / tabs.size
                        val a = if (liquid) (1f - lens.value * 0.8f).coerceIn(0f, 1f) else 1f
                        drawRoundRect(pill.copy(alpha = pill.alpha * a), Offset(at.value * cw, 0f), Size(cw, size.height), CornerRadius(size.height / 2f))
                    }
                )
                Row(Modifier.fillMaxSize().padding(inner).graphicsLayer { alpha = open }.selectableGroup()) {
                    tabs.forEach { t ->
                        val on = if (near >= 0) t.ordinal == near else t == selected
                        val ink = if (on) accent else cs.onSurface.copy(alpha = 0.9f)
                        Column(
                            Modifier.weight(1f).fillMaxHeight()
                                .selectable(selected = t == selected, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = { onSelect(t) }),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                        ) {
                            Box(Modifier.height(28.dp), contentAlignment = Alignment.Center) { Icon(t.icon, null, Modifier.size(24.dp), tint = ink) }
                            Text(t.label, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, color = ink, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            if (c > 0.4f) Icon(
                selected.icon, selected.label,
                Modifier.align(Alignment.Center).size(26.dp).graphicsLayer { alpha = ((c - 0.45f) * 2f).coerceIn(0f, 1f) }, tint = accent
            )
        }
        // ----- 투명 렌즈: 막대보다 조금 크게 부풀어요 -----
        if (liquid && c < 0.5f) {
            Box(
                Modifier
                    .offset { IntOffset((inner.toPx() + at.value * w.toPx()).roundToInt(), inner.roundToPx()) }
                    .width(w).height(maxHeight - inner * 2)
                    .graphicsLayer {
                        val l = lens.value
                        val v = (abs(at.velocity) * 0.022f).coerceAtMost(0.22f)
                        scaleX = (1f + 0.14f * l) * (1f + v)
                        scaleY = (1f + 0.24f * l) * (1f - v * 0.55f)
                    }
                    .glassShadow(CircleShape, 10.dp, 0.22f) { lens.value }
                    .liquidGlass(under, CircleShape, lensSpec, dark, visible = { lens.value })
            )
        }
    }
}

/** 아래에 잠깐 뜨는 안내: 유리 알약. 되돌릴 수 있는 일이면 오른쪽에 '되돌리기' */
@Composable
fun ToastPill(data: androidx.compose.material3.SnackbarData) {
    val action = data.visuals.actionLabel
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        GlassSurface(shape = RoundedCornerShape(24.dp), strong = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    data.visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f, fill = false).padding(start = 20.dp, end = if (action == null) 20.dp else 6.dp, top = 13.dp, bottom = 13.dp)
                )
                if (action != null) TextButton(onClick = { data.performAction() }) { Text(action, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
    }
}
