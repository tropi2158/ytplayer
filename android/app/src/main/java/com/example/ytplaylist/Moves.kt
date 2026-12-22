package com.example.ytplaylist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/*
 * ======================= 애플식 움직임 (5.9) =======================
 * - 누름: 물결 대신 살짝 눌렸다 튕겨 돌아와요 (앱 전체, SpringPress / springClick)
 * - 끝: 더 갈 데가 없으면 고무줄처럼 따라오다 돌아와요 (rubberBand)
 * - 이어짐: 누른 커버에서 화면이 자라나고(Zoom), 재생 막대가 그대로 커져 재생 화면이 돼요(RectMorph)
 * - 아이콘: 켜지면 톡 튀고, 다음·이전은 그 방향으로 밀려요 (popOn, slideKick)
 * 모두 스프링이라 도중에 다시 만져도 그 자리에서 이어져요.
 */

/** 누르는 동안 줄어드는 정도: 작은 건 많이, 큰 건 조금만 */
private fun Density.pressScale(size: Size, p: Float): Float {
    val big = maxOf(size.width, size.height).coerceAtLeast(1f)
    return 1f - p * (9.dp.toPx() / big).coerceIn(0.018f, 0.09f)
}

private class PressAnim(val changed: () -> Unit) {
    var v = 0f
        private set
    private var job: Job? = null
    private suspend fun to(t: Float, d: Float, s: Float) = animate(v, t, animationSpec = spring(d, s)) { x, _ -> v = x; changed() }

    fun on(scope: kotlinx.coroutines.CoroutineScope, i: Any) {
        when (i) {
            is PressInteraction.Press -> { job?.cancel(); job = scope.launch { to(1f, 0.8f, 1100f) } }
            is PressInteraction.Release, is PressInteraction.Cancel -> {
                job?.cancel()
                job = scope.launch {
                    // 톡 친 것도 눌린 게 보이도록 끝까지 눌렀다가 놓아요
                    if (i is PressInteraction.Release && v < 0.55f) to(0.75f, 1f, 2600f)
                    to(0f, 0.5f, 420f)
                }
            }
        }
    }
}

/** 눌림 표시를 번지는 물결 대신 '눌렸다 돌아오기'로 */
object SpringPress : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun hashCode() = 59
    override fun equals(other: Any?) = other === this
}

private class PressNode(private val src: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val anim = PressAnim { if (isAttached) invalidateDraw() }
    override fun onAttach() { coroutineScope.launch { src.interactions.collect { anim.on(coroutineScope, it) } } }
    override fun ContentDrawScope.draw() {
        val p = anim.v
        if (p == 0f) { drawContent(); return }
        val k = pressScale(size, p)
        scale(k, k) { this@draw.drawContent() }
    }
}

/** 카드·칸처럼 바탕까지 통째로 눌리는 버튼 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.springClick(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val p = remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val anim = remember { arrayOfNulls<PressAnim>(1).also { a -> a[0] = PressAnim { p.floatValue = a[0]!!.v } }[0]!! }
    LaunchedEffect(src) { src.interactions.collect { anim.on(scope, it) } }
    return graphicsLayer { val k = pressScale(size, p.floatValue); scaleX = k; scaleY = k }
        .combinedClickable(src, indication = null, onLongClick = onLongClick, onClick = onClick)
}

/** 목록 끝에서 고무줄처럼 따라왔다 돌아와요. top=false 면 위쪽은 당겨서 새로고침에 맡겨요 */
@Composable
fun Modifier.rubberBand(top: Boolean = true): Modifier {
    val h = LocalView.current.height.coerceAtLeast(1).toFloat()
    val y = remember { mutableFloatStateOf(0f) }
    val upOk by rememberUpdatedState(top)
    val conn = remember(h) {
        object : NestedScrollConnection {
            // 돌아가는 도중에 다시 잡으면 그 자리에서 멈추고 손가락을 따라가요
            private var back: Job? = null
            private suspend fun home(v0: Float) = coroutineScope {
                back?.cancel()
                val j = launch { animate(y.floatValue, 0f, v0, spring(dampingRatio = 0.86f, stiffness = 210f)) { v, _ -> y.floatValue = v } }
                back = j
                j.join()
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) back?.cancel()
                val o = y.floatValue
                val d = available.y
                if (source != NestedScrollSource.UserInput || o == 0f || d == 0f || (d > 0) == (o > 0)) return Offset.Zero
                // 늘어난 만큼 먼저 되감고, 남으면 목록이 움직여요
                val take = if (abs(d) >= abs(o)) -o else d
                y.floatValue = o + take
                return Offset(0f, take)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val d = available.y
                if (d == 0f || source != NestedScrollSource.UserInput || (d > 0 && !upOk)) return Offset.Zero
                // 멀리 당길수록 뻑뻑해져요
                val tight = 1f - (abs(y.floatValue) / (h * 0.30f)).coerceIn(0f, 1f)
                y.floatValue += d * 0.52f * tight
                return Offset(0f, d)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (y.floatValue == 0f) return Velocity.Zero
                home((available.y * 0.12f).coerceIn(-900f, 900f))
                return available
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                // 빠르게 흘러와 끝에 부딪히면 살짝 넘어갔다 와요
                if (abs(available.y) < 200f || (available.y > 0 && !upOk)) return Velocity.Zero
                home((available.y * 0.22f).coerceIn(-2200f, 2200f))
                return available
            }
        }
    }
    return nestedScroll(conn).graphicsLayer { translationY = y.floatValue }
}

/** 값이 바뀌면 톡 튀어요 (처음 나타날 때는 가만히) */
@Composable
fun Modifier.popOn(key: Any?, only: Boolean = true): Modifier {
    val a = remember { Animatable(0f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(key) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        if (!only) return@LaunchedEffect
        a.animateTo(1f, tween(90))
        a.animateTo(0f, spring(dampingRatio = 0.36f, stiffness = 520f))
    }
    return graphicsLayer { val k = 1f + 0.22f * a.value; scaleX = k; scaleY = k }
}

/** 누를 때마다 dir 방향으로 밀렸다 돌아오는 아이콘. 돌려주는 함수를 누를 때 불러요 */
@Composable
fun rememberSlideKick(dir: Int): Pair<Modifier, () -> Unit> {
    val a = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    return Modifier.graphicsLayer { translationX = dir * a.value * 9.dp.toPx() } to {
        scope.launch {
            a.animateTo(1f, tween(80))
            a.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 480f))
        }
        Unit
    }
}

/** 화면이 자라나는 자리: 방금 누른 커버의 가운데 */
object Zoom {
    var area: LayoutCoordinates? = null
    var origin = TransformOrigin.Center
        private set

    fun from(c: LayoutCoordinates?) {
        val a = area
        origin = if (c == null || a == null || !c.isAttached || !a.isAttached || a.size.width == 0) TransformOrigin.Center else {
            val p = a.localPositionOf(c, Offset(c.size.width / 2f, c.size.height / 2f))
            TransformOrigin((p.x / a.size.width).coerceIn(0f, 1f), (p.y / a.size.height).coerceIn(0f, 1f))
        }
    }
}

/** 누른 자리를 Zoom 에 알려 주려고 좌표를 기억해요 */
@Composable
fun rememberZoomSource(): Pair<Modifier, () -> Unit> {
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return Modifier.onGloballyPositioned { at[0] = it } to { Zoom.from(at[0]) }
}

/** 재생 막대 자리에서 화면 전체로 자라는 창 */
class RectMorph(private val r: Rect, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(r, CornerRadius(corner.coerceIn(0f, minOf(r.width, r.height).coerceAtLeast(0f) / 2f))))
}
