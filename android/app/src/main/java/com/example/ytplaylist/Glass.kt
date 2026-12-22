@file:OptIn(ExperimentalFoundationApi::class)

package com.example.ytplaylist

import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/** 리퀴드 글래스 효과 켜짐 여부 (설정에서 끌 수 있음) */
val LocalGlass = compositionLocalOf { true }

/** 햅틱(진동) 반응 켜짐 여부 */
val LocalHaptics = compositionLocalOf { true }

/** 가벼운 '톡' 진동 */
@Composable
fun rememberTick(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val on = LocalHaptics.current
    return remember(haptic, on) {
        val f: () -> Unit = { if (on) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        f
    }
}

/** 조금 더 묵직한 진동 (길게 누르기, 스와이프 완료) */
@Composable
fun rememberLongTick(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val on = LocalHaptics.current
    return remember(haptic, on) {
        val f: () -> Unit = { if (on) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        f
    }
}

/**
 * 리퀴드 글래스 조각 (엔진은 Liquid.kt).
 * - tint: 그 색이 물든 유리 (선택된 항목 등)
 * - strong: 탭 막대·미니 플레이어처럼 뒤로 글자가 지나가는 큰 판
 * 누르면 부풀며 빛이 번지고, 끌면 젤리처럼 늘어났다 돌아와요.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    tint: Color? = null,
    strong: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    pressScale: Float = 0.95f,
    /** 멈춰 있는 그림(커버) 위에 뜬 버튼: 그림이 밝으면 아이콘을 검정으로 */
    inkOver: Boolean = false,
    /** 유리는 바깥(Dock)이 이미 그렸으니 손맛과 글자색만 맡아요 */
    bare: Gel? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val glass = LocalGlass.current
    val clear = LocalGlassClear.current
    val dark = cs.background.luminance() < 0.5f
    val tick = rememberTick()
    val longTick = rememberLongTick()
    val view = LocalView.current
    val backdrop = LocalBackdrop.current
    val liquid = glass && liquidSupported && backdrop != null && backdrop.usableIn(view)

    val clickable = onClick != null || onLongClick != null
    val source = remember { MutableInteractionSource() }
    val clickMod = if (clickable) Modifier.combinedClickable(
        interactionSource = source,
        // 진짜 유리에서는 번지는 빛이 누름 표시를 대신해요
        indication = if (liquid) null else LocalIndication.current,
        onLongClick = onLongClick?.let { f -> { longTick(); f() } },
        onClick = { tick(); onClick?.invoke() }
    ) else Modifier

    if (liquid) {
        val base = if (strong) GlassSpecs.bar(dark, clear) else GlassSpecs.control(dark, clear)
        val spec = remember(base, tint) { if (tint == null) base else base.copy(tint = tint.copy(alpha = if (dark) 0.42f else 0.34f)) }
        val aTint = animateColorAsState(spec.tint, tween(360), label = "glassTint")
        val gel = bare ?: rememberGel()
        val self = rememberBackdrop()
        // 목록이나 커버 위에 떠 있는 유리만 글자색을 바꿔요
        val (inkMod, flip) = rememberGlassInk(dark && tint == null && (strong || inkOver || backdrop is StackBackdrop))
        val ink = animateColorAsState(if (flip) Color(0xFF141416) else cs.onSurface, tween(260), label = "ink")
        Box(
            modifier = modifier.then(inkMod)
                .gelTouch(gel, enabled = clickable)
                .then(
                    if (bare != null) Modifier else Modifier.gelShape(gel)
                        .glassShadow(shape, spec.shadow, spec.shadowAlpha)
                        .liquidGlass(backdrop, shape, spec, dark, tint = { aTint.value }, gel = gel, inner = self)
                )
                .clip(shape)
                .then(clickMod),
            contentAlignment = Alignment.Center
        ) {
            val scope = this
            CompositionLocalProvider(LocalBackdrop provides if (bare != null) null else self) {
                if (ink.value == cs.onSurface) scope.content()
                else MaterialTheme(cs.copy(onSurface = ink.value, onSurfaceVariant = ink.value.copy(alpha = 0.72f)), typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
                    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides ink.value) { scope.content() }
                }
            }
        }
        return
    }

    // ----- 글래스 끔, Android 12 이하, 시트 안(유리 위에 유리를 겹치지 않음): 납작하고 옅은 판 -----
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed && clickable) pressScale else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 520f),
        label = "press"
    )
    val flat = when {
        !glass && tint != null -> cs.primaryContainer
        !glass && strong -> cs.surface
        !glass -> cs.surfaceVariant
        tint != null -> tint.copy(alpha = 0.22f)
        // 다른 화면 위에 떠 있는 막대는 뒤가 비치면 못 읽으니 불투명하게
        strong && backdrop != null -> sheetColor().copy(alpha = 0.94f)
        strong && dark -> Color.White.copy(alpha = 0.06f)
        strong -> Color.Black.copy(alpha = 0.04f)
        dark -> Color.White.copy(alpha = 0.08f)
        else -> Color.Black.copy(alpha = 0.05f)
    }
    val aFlat = animateColorAsState(flat, tween(360), label = "glassFlat")
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(shape)
            .drawBehind {
                drawRect(aFlat.value)
                if (glass) glassRim(shape.createOutline(size, layoutDirection, this), dark)
            }
            .then(clickMod),
        contentAlignment = Alignment.Center
    ) {
        val scope = this
        CompositionLocalProvider(LocalBackdrop provides null) { scope.content() }
    }
}

/**
 * 화면 전체 배경: 곡 커버에서 뽑은 색을 안개처럼 번지게 깐 몽환적인 그라데이션.
 * 기본은 검정 위주이고, 색 덩어리 몇 개가 아주 천천히 떠다녀요.
 * 모든 계산은 '그리기' 단계에서만 해서 화면 구성은 다시 하지 않아요.
 */
@Composable
fun GlassBackground(colors: List<Color>, modifier: Modifier = Modifier, deep: Boolean = false, art: String? = null, still: Boolean = false) {
    if (LocalGlass.current && art != null) {
        ArtBackground(art, modifier, deep, colors, still)
        return
    }
    val cs = MaterialTheme.colorScheme
    val glass = LocalGlass.current
    val dark = cs.background.luminance() < 0.5f
    val base = if (dark) Color(0xFF050507) else cs.background
    val dream = Color(0xFF7B6CF6) // 살짝 보랏빛을 섞어 몽환적인 느낌
    val c0 = animateColorAsState(colors.getOrElse(0) { cs.primary }, tween(1800), label = "bg0")
    val c1 = animateColorAsState(colors.getOrElse(1) { cs.secondary }, tween(1800), label = "bg1")
    val c2 = animateColorAsState(colors.getOrElse(2) { cs.primary }, tween(1800), label = "bg2")
    val phase = rememberDrift()
    val k = when {
        deep && dark -> 0.95f
        dark -> 0.95f
        deep -> 0.55f
        else -> 0.42f
    }

    Box(
        modifier.fillMaxSize().drawBehind {
            drawRect(base)
            if (!glass) return@drawBehind
            val w = size.width
            val h = size.height
            val m = size.maxDimension
            val ph = phase.value
            val mono = colors.isNotEmpty() && colors.all { abs(it.red - it.green) < 0.02f && abs(it.green - it.blue) < 0.02f }

            fun blob(color: Color, cx: Float, cy: Float, r: Float, alpha: Float) {
                val a = (alpha * k).coerceIn(0f, 1f)
                drawRect(
                    Brush.radialGradient(
                        0f to color.copy(alpha = a),
                        0.45f to color.copy(alpha = a * 0.38f),
                        1f to Color.Transparent,
                        center = Offset(cx, cy),
                        radius = r
                    )
                )
            }

            val main = c0.value
            val deepC = c1.value
            val soft = if (mono) c2.value else lerp(c2.value, dream, 0.35f)
            val haze = if (mono) lerp(main, Color.White, 0.3f) else lerp(main, Color.White, 0.25f)

            // 떠다니는 색 안개 (화면 위쪽에 모이고, 아래는 검정)
            blob(main, w * (0.22f + 0.14f * sin(ph)), h * (0.14f + 0.08f * cos(ph)), m * 0.62f, 0.42f)
            blob(soft, w * (0.80f + 0.12f * cos(ph * 2f)), h * (0.30f + 0.10f * sin(ph)), m * 0.48f, 0.30f)
            blob(deepC, w * (0.35f + 0.18f * sin(ph + 1f)), h * (0.52f + 0.09f * cos(ph * 2f)), m * 0.50f, 0.22f)
            blob(haze, w * (0.60f + 0.05f * cos(ph + 2f)), h * (0.08f + 0.03f * sin(ph * 2f)), m * 0.32f, 0.16f)

            // 아래로 갈수록 바탕색으로 가라앉아 검정 비중이 커져요
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.4f to base.copy(alpha = if (dark) 0.32f else 0.35f),
                    1f to base.copy(alpha = if (deep) 0.82f else if (dark) 0.80f else 0.6f)
                )
            )
            // 전체를 한 번 더 살짝 눌러 어둡게
            if (dark) drawRect(Color.Black.copy(alpha = if (deep) 0.18f else 0.08f))
        }
    )
}


/**
 * 재생 화면의 흑백 배경 위에 커버에서 새어 나온 빛을 아래로 옅게 깔아요.
 * 뒤에 아무것도 없으면 유리가 회색 원판처럼 보여서, 버튼 유리가 비출 거리를 만들어 줘요. 색은 커버에서만.
 */
@Composable
fun CoverSpill(art: String?, modifier: Modifier = Modifier) {
    if (art == null || !LocalGlass.current) return
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.animation.Crossfade(art, modifier.fillMaxSize(), tween(900), label = "spill") { url ->
        val req = remember(url) { coil.request.ImageRequest.Builder(ctx).data(url).size(48).allowHardware(false).transformations(SoftBlur).build() }
        AsyncImage(
            model = req, contentDescription = null, contentScale = ThumbCrop,
            // 흰 커버여도 글자가 읽히게 어두운 화면에서는 밝기를 눌러요
            colorFilter = if (dark) androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToScale(0.78f, 0.78f, 0.78f, 1f) }) else null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = if (dark) 0.42f else 0.32f
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
            }.drawWithContent {
                drawContent()
                // 위(커버 둘레)는 은은하게, 조작 버튼이 있는 아래쪽에서 가장 진하게, 맨 아래는 다시 가라앉게
                drawRect(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.10f), 0.35f to Color.Black.copy(alpha = 0.55f), 0.78f to Color.Black, 1f to Color.Black.copy(alpha = 0.55f)),
                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                )
            }
        )
    }
}

/**
 * 지금 재생 중인 곡의 썸네일을 화면 가득 깐 배경.
 * 아주 천천히 떠다니고(9초 주기), 곡이 바뀌면 부드럽게 겹쳐 바뀌어요.
 * 글자가 잘 보이도록 위는 살짝, 아래로 갈수록 진하게 어둡게 눌러요.
 */
@Composable
private fun ArtBackground(art: String, modifier: Modifier, deep: Boolean, colors: List<Color> = emptyList(), still: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val base = if (dark) Color(0xFF050507) else cs.background
    // still: 위에 유리가 많은 화면은 배경을 멈춰 둬요 (움직이면 유리마다 계속 다시 그려야 해요)
    val phase = if (still) remember { mutableFloatStateOf(0.6f) } else rememberDrift()
    Box(modifier.fillMaxSize().drawBehind { drawRect(base) }) {
        androidx.compose.animation.AnimatedContent(
            targetState = art,
            transitionSpec = {
                // 새 앨범 배경이 살짝 확대된 채 들어와 천천히 내려앉아요
                (androidx.compose.animation.fadeIn(tween(900)) +
                    androidx.compose.animation.scaleIn(tween(1600, easing = Motion.Emphasized), initialScale = 1.18f)) togetherWith
                    androidx.compose.animation.fadeOut(tween(900))
            },
            label = "artBg"
        ) { url ->
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val req = remember(url) {
                // 작게 받아 한 번만 흐려 두고 크게 늘려요. 매 프레임 화면 전체를 흐리지 않아서 훨씬 가벼워요
                coil.request.ImageRequest.Builder(ctx).data(url).size(120).allowHardware(false).transformations(SoftBlur).build()
            }
            AsyncImage(
                model = req,
                contentDescription = null,
                contentScale = ThumbCrop,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                    androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0.85f) }
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // 유튜브 썸네일의 검은 띠가 안 보이게 넉넉히 확대 + 천천히 떠다니기
                        val ph = phase.value
                        val sc = 1.3f + 0.04f * sin(ph)
                        scaleX = sc
                        scaleY = sc
                        translationX = size.width * 0.035f * cos(ph)
                        translationY = size.height * 0.02f * sin(ph * 2f)
                    }
            )
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                if (dark && deep) {
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.52f),
                            0.45f to Color.Black.copy(alpha = 0.62f),
                            1f to Color.Black.copy(alpha = 0.85f)
                        )
                    )
                } else if (dark) {
                    // 홈: 훨씬 어둡게 누르고, 위쪽만 살짝 숨 쉬게
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.44f),
                            0.4f to Color.Black.copy(alpha = 0.58f),
                            1f to Color.Black.copy(alpha = 0.74f)
                        )
                    )
                    // 몽환적인 빛 안개: 앨범 색 덩어리 셋이 아주 천천히 떠다녀요 (끊김 없이 이어지는 주기)
                    val ph = phase.value
                    val w = size.width
                    val h = size.height
                    val tints = (colors.ifEmpty { listOf(AlbumAccent.color) } + AlbumAccent.color).take(3)
                    val spots = listOf(
                        Triple(0.22f + 0.10f * sin(ph), 0.18f + 0.06f * cos(ph), 0.62f),
                        Triple(0.80f + 0.08f * cos(ph * 2f), 0.42f + 0.08f * sin(ph), 0.55f),
                        Triple(0.45f + 0.12f * sin(ph * 2f + 1f), 0.80f + 0.05f * cos(ph), 0.70f)
                    )
                    spots.forEachIndexed { i, (x, y, r) ->
                        val c = tints[i % tints.size]
                        val center = androidx.compose.ui.geometry.Offset(w * x, h * y)
                        val radius = maxOf(w, h) * r
                        drawCircle(
                            Brush.radialGradient(
                                0f to c.copy(alpha = 0.34f),
                                0.45f to c.copy(alpha = 0.14f),
                                1f to Color.Transparent,
                                center = center, radius = radius
                            ),
                            radius = radius, center = center
                        )
                    }
                    // 가장자리를 어둡게 감싸는 비네트
                    drawRect(
                        Brush.radialGradient(
                            0f to Color.Transparent,
                            0.65f to Color.Black.copy(alpha = 0.15f),
                            1f to Color.Black.copy(alpha = 0.42f),
                            center = androidx.compose.ui.geometry.Offset(w / 2f, h * 0.42f),
                            radius = maxOf(w, h) * 0.85f
                        )
                    )
                } else {
                    drawRect(
                        Brush.verticalGradient(
                            0f to base.copy(alpha = 0.25f),
                            1f to base.copy(alpha = 0.6f)
                        )
                    )
                }
            }
        )
    }
}


/** 납작한 판(시트 안, Android 12 이하)의 아주 옅은 테두리 */
private fun DrawScope.glassRim(outline: Outline, dark: Boolean) {
    if (size.width < 2f || size.height < 2f) return
    drawOutline(outline, Color.White.copy(alpha = if (dark) 0.09f else 0.30f), style = Stroke(width = 1.6f * density))
}


/**
 * 배경이 떠다니는 박자 (9초에 한 바퀴). 흐린 배경이라 1초에 20번이면 충분히 부드럽고,
 * 배경이 움직일 때마다 그 위의 유리도 전부 다시 그려지므로 매 프레임 돌 때보다 훨씬 가벼워요.
 */
@Composable
private fun rememberDrift(): State<Float> {
    val v = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            // 폰 설정에서 애니메이션을 껐으면 배경도 멈춰 있어요
            if ((coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f) {
                delay(1000)
                continue
            }
            withFrameMillis { v.floatValue = (it % 9_000L) / 9_000f * (2.0 * PI).toFloat() }
            delay(42)
        }
    }
    return v
}


/** 작은 그림을 상자 흐림 3번으로 부드럽게 (가우시안과 거의 같아요). 곡마다 한 번만 계산해서 캐시돼요 */
private object SoftBlur : coil.transform.Transformation {
    override val cacheKey = "softblur-3x3"

    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        val w = input.width
        val h = input.height
        var a = IntArray(w * h)
        input.getPixels(a, 0, w, 0, 0, w, h)
        var b = IntArray(w * h)
        val r = 3
        repeat(3) {
            line(a, b, w, h, 1, w, r)   // 가로
            line(b, a, h, w, w, 1, r)   // 세로
        }
        return android.graphics.Bitmap.createBitmap(a, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    /** n개짜리 줄을 m줄 (step = 줄 안 간격, jump = 줄 사이 간격), 가장자리는 끝 색을 이어 붙여요 */
    private fun line(src: IntArray, dst: IntArray, n: Int, m: Int, step: Int, jump: Int, r: Int) {
        val d = r * 2 + 1
        for (j in 0 until m) {
            val o = j * jump
            for (i in 0 until n) {
                var cr = 0
                var cg = 0
                var cb = 0
                for (k in -r..r) {
                    val c = src[o + (i + k).coerceIn(0, n - 1) * step]
                    cr += (c shr 16) and 255
                    cg += (c shr 8) and 255
                    cb += c and 255
                }
                dst[o + i * step] = (255 shl 24) or ((cr / d) shl 16) or ((cg / d) shl 8) or (cb / d)
            }
        }
    }
}


/** 모든 시트(아래에서 올라오는 창)의 같은 바탕색 */
@Composable
fun sheetColor(): Color {
    val cs = MaterialTheme.colorScheme
    return if (cs.background.luminance() < 0.5f) Color(0xFF161618) else Color(0xFFF7F7F8)
}


/** 배경 위에 얹는 옅은 판 색: 어두운 테마에선 흰빛, 밝은 테마에선 검은빛 */
@Composable
fun subtle(alpha: Float): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)

/** iOS 27 상단 막대 버튼: 44dp 원형 유리 버튼, 기호 17~20dp (피그마 Toolbar-Top) */
@Composable
fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
    tint: Color = Color.Unspecified
) {
    GlassSurface(modifier = modifier.size(44.dp), shape = CircleShape, onClick = onClick) {
        Icon(icon, desc, Modifier.size(iconSize).align(Alignment.Center), tint = if (tint == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint)
    }
}

/** 누르는 동작 없는 유리 판 (검색 칸, 가사 카드, 태블릿 옆 막대 …). 유리를 못 그리는 곳에서는 옅은 판 */
@Composable
fun Modifier.glassPlate(shape: Shape, tint: Color? = null): Modifier {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val b = LocalBackdrop.current
    if (!(LocalGlass.current && liquidSupported && b != null && b.usableIn(LocalView.current))) return clip(shape).background(tint ?: subtle(0.10f))
    val base = GlassSpecs.control(dark, LocalGlassClear.current)
    val spec = remember(base, tint) { if (tint == null) base else base.copy(tint = tint.copy(alpha = if (dark) 0.5f else 0.34f)) }
    val c = animateColorAsState(spec.tint, tween(500), label = "plate")
    return glassShadow(shape, spec.shadow, spec.shadowAlpha).liquidGlass(b, shape, spec, dark, tint = { c.value }).clip(shape)
}
