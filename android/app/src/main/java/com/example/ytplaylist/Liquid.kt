package com.example.ytplaylist

import androidx.compose.ui.layout.boundsInWindow
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/*
 * ======================= 리퀴드 글래스 엔진 2 =======================
 *
 * 1) 뒤 화면을 Backdrop 으로 기록해 두고 (backdropSource / 다른 창은 rememberSceneSnapshot)
 * 2) 유리 조각은 자기 뒤쪽만 가져와 흐린 다음
 * 3) AGSL 셰이더로 '볼록한 유리'를 계산해요
 *    - 굴절: 물방울 단면처럼 안쪽은 평평하고 가장자리로 갈수록 급히 휘어요
 *    - 흐림: 안쪽만 부드럽고 가장자리는 또렷해요 (전체를 뿌옇게 하면 휘는 게 안 보여요)
 *    - 테두리: 흰 선이 아니라 바깥 풍경이 비치고, 빛 쪽과 맞은편에만 빛이 맺혀요
 *    - 색 번짐: 굴절이 있는 가장자리에서만 빨강·파랑이 갈라짐
 *    - 이어짐: 유리 두 장이 가까워지면 물방울처럼 한 덩어리가 돼요 (liquidPair)
 *    - 적응: 뒤가 밝으면 유리가 스스로 짙어져 글자가 읽힘
 *    - 빛: 폰을 기울이면 반사광이 돌고, 누른 자리에서 빛이 번짐
 * 셰이더는 Android 13(API 33)부터. 그 아래에서는 반투명 판으로 그려요.
 */

/** 글래스 느낌: true = 투명(굴절이 또렷), false = 색조(더 불투명해서 읽기 쉬움) */
val LocalGlassClear = compositionLocalOf { true }

// ----------------------- 뒤 화면 -----------------------

/** 유리가 굴절시킬 '뒤 화면'. view = 이 창 안에서만 쓸 수 있음(null 이면 어느 창에서나) */
open class Backdrop internal constructor(val view: View?, val paint: DrawScope.() -> Unit) {
    /** 화면(기기) 기준 왼쪽 위 위치 */
    var origin by mutableStateOf(Offset.Zero)
    open val parts: List<Backdrop> get() = listOf(this)
    fun usableIn(v: View) = parts.all { it.view == null || it.view === v }
}

class LayerBackdrop internal constructor(val layer: GraphicsLayer, view: View) : Backdrop(view, { drawLayer(layer) })

/** 여러 장을 아래부터 겹친 뒤 화면 (예: 배경 + 스크롤되는 목록) */
class StackBackdrop(private val list: List<Backdrop>) : Backdrop(null, {}) {
    override val parts: List<Backdrop> get() = list.flatMap { it.parts }
}

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

@Composable
fun rememberBackdrop(): LayerBackdrop {
    val layer = rememberGraphicsLayer()
    val view = LocalView.current
    return remember(layer, view) { LayerBackdrop(layer, view) }
}

/** 이 요소가 그리는 내용을 backdrop 으로 기록하면서 화면에도 그대로 그려요 */
fun Modifier.backdropSource(b: LayerBackdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionOnScreen() }
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }

/** 앱 화면 전체 (시트·메뉴·알림창처럼 다른 창에 뜨는 유리가 찍어 가요) */
object GlassScene {
    var root: LayerBackdrop? = null
}

/**
 * 지금 앱 화면을 작게(1/4) 찍어 다른 창에서도 쓸 수 있는 뒤 화면으로 만들어요.
 * 창이 열릴 때 한 번만 찍어서 가벼워요. 찍기 전이나 실패하면 null.
 */
@Composable
fun rememberSceneSnapshot(enabled: Boolean): State<Backdrop?> {
    val small = rememberGraphicsLayer()
    val density = LocalDensity.current
    val out = remember { mutableStateOf<Backdrop?>(null) }
    LaunchedEffect(enabled) {
        val src = GlassScene.root
        if (!enabled || src == null || src.layer.size.width < 8) return@LaunchedEffect
        val k = 0.25f
        val full = src.layer.size
        val bmp: ImageBitmap = runCatching {
            small.record(density, LayoutDirection.Ltr, IntSize(ceil(full.width * k).toInt(), ceil(full.height * k).toInt())) {
                scale(k, k, Offset.Zero) { drawLayer(src.layer) }
            }
            small.toImageBitmap()
        }.getOrNull() ?: return@LaunchedEffect
        out.value = Backdrop(null) { scale(1f / k, 1f / k, Offset.Zero) { drawImage(bmp) } }.also { it.origin = src.origin }
    }
    return out
}

// ----------------------- 빛의 방향 (기울기) -----------------------

object GlassLight {
    /** 빛이 오는 방향 (단위 벡터, 기본은 왼쪽 위) */
    var dir by mutableStateOf(Offset(-0.64f, -0.77f))
        internal set

    internal fun fromGravity(gx: Float, gy: Float) {
        // 세워 들었을 때(gx=0) 왼쪽 위를 기준으로, 좌우로 기울인 만큼 빛이 돌아요. 눕히면 기준 자리로
        val upright = (sqrt(gx * gx + gy * gy) / 9.8f).coerceIn(0f, 1f)
        val roll = atan2(gx, abs(gy) + 3f) * upright
        // 4도 단위로만 바꿔서, 가만히 들고 있을 땐 다시 그리지 않아요
        val step = Math.toRadians(4.0).toFloat()
        val a = (-2.27f + roll * 1.5f).let { (it / step).roundToInt() * step }
        val d = Offset(cos(a), sin(a))
        if (abs(d.x - dir.x) + abs(d.y - dir.y) > 0.01f) dir = d
    }

    internal fun reset() { dir = Offset(-0.64f, -0.77f) }
}

/** 앱이 보이는 동안에만 기울기 센서를 켜요 */
@Composable
fun GlassLightSensor(enabled: Boolean) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(enabled, owner) {
        if (!enabled) {
            GlassLight.reset()
            return@DisposableEffect onDispose {}
        }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var sx = 0f
        var sy = 9.8f
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                sx += (e.values[0] - sx) * 0.15f
                sy += (e.values[1] - sy) * 0.15f
                GlassLight.fromGravity(sx, sy)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> if (sensor != null) sm?.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
                Lifecycle.Event.ON_PAUSE -> sm?.unregisterListener(l)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            sm?.unregisterListener(l)
        }
    }
}

// ----------------------- 셰이더 -----------------------

private const val LIQUID_SRC = """
uniform shader content;
uniform float2 uSize;
uniform float2 uPad;
uniform float uRadius;
uniform float uRefH;
uniform float uRefAmt;
uniform float uDisp;
uniform float uZoom;
uniform float uSoft;
uniform float4 uTint;
uniform float uDark;
uniform float uAdapt;
uniform float uSat;
uniform float uLift;
uniform float uHl;
uniform float uRim;
uniform float2 uLight;
uniform float4 uB;
uniform float2 uJoin;
uniform float4 uTouch;

float sdRR(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}
// 유리 한 장, 또는 두 장이 가까워지면 물방울처럼 이어지는 모양 (uB = 둘째 장의 가운데·반크기, uJoin = 둥글기·끈끈함)
float shapeOf(float2 p, float2 hs, float r) {
    float a = sdRR(p, hs, r);
    if (uB.z <= 0.0) return a;
    float b = sdRR(p - uB.xy, uB.zw, min(uJoin.x, min(uB.z, uB.w)));
    float k = max(uJoin.y, 0.001);
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}
float3 pick(float2 c) {
    float4 v = float4(content.eval(c));
    return v.a > 0.001 ? v.rgb / v.a : float3(0.0);
}
float lumaOf(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }

// 안쪽은 부드럽게, 가장자리는 또렷하게: 흐림 크기를 자리마다 바꿔요
float3 soft(float2 c, float r) {
    if (r < 0.6) return pick(c);
    float3 s = pick(c);
    s += 0.923 * pick(c + r * float2(0.258, 0.000));
    s += 0.808 * pick(c + r * float2(-0.311, 0.285));
    s += 0.707 * pick(c + r * float2(0.047, -0.535));
    s += 0.619 * pick(c + r * float2(0.385, 0.502));
    s += 0.542 * pick(c + r * float2(-0.704, -0.125));
    s += 0.474 * pick(c + r * float2(0.666, -0.423));
    s += 0.415 * pick(c + r * float2(-0.222, 0.827));
    s += 0.363 * pick(c + r * float2(-0.424, -0.815));
    s += 0.318 * pick(c + r * float2(0.918, 0.335));
    return s / 6.168;
}

half4 main(float2 fc) {
    float2 hs = uSize * 0.5;
    float2 p = fc - uPad - hs;
    float r = min(uRadius, min(hs.x, hs.y));
    float sd = shapeOf(p, hs, r);
    if (sd > 1.0) return half4(0.0);

    float thin = min(hs.x, hs.y);
    if (uB.z > 0.0) thin = min(thin, min(uB.z, uB.w));
    float refH = max(min(uRefH, thin), 1.0);
    float2 base = uPad + hs + p / uZoom;
    float u = 1.0 - clamp(-sd / refH, 0.0, 1.0);

    // 가장 가까운 모서리 쪽을 가리키는 방향
    float2 q0 = abs(p) - hs + float2(r);
    float2 n = max(q0.x, q0.y) > 0.0 ? normalize(max(q0, float2(0.0)) + float2(0.00001))
        : (q0.x > q0.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    n *= float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    if (uB.z > 0.0) {
        float2 g = float2(shapeOf(p + float2(1.0, 0.0), hs, r) - shapeOf(p - float2(1.0, 0.0), hs, r),
                          shapeOf(p + float2(0.0, 1.0), hs, r) - shapeOf(p - float2(0.0, 1.0), hs, r));
        n = g / max(length(g), 0.001);
    }

    // 물방울 단면: 안쪽은 평평하고 가장자리로 갈수록 급히 말려요. 굴절은 그 기울기만큼 (가장자리 1, 안쪽 0)
    float bend = 1.0 - sqrt(max(1.0 - u * u, 0.0));

    // 가장자리에서는 안쪽 풍경이 뒤집히듯 눌려 담겨요
    float2 d = -n * bend * uRefAmt;
    float sr = uSoft * (1.0 - 0.8 * smoothstep(0.35, 0.95, u));
    float3 col = soft(base + d, sr);
    if (bend > 0.05 && uDisp > 0.0) {
        // 색 번짐: 가장자리에서만, 갈라진 차이만 더해서 값싸게
        float3 mid = pick(base + d);
        float k = smoothstep(0.30, 0.85, bend);
        col.r += k * (pick(base + d * (1.0 + uDisp)).r - mid.r);
        col.b += k * (pick(base + d * (1.0 - uDisp)).b - mid.b);
        col = max(col, float3(0.0));
    }
    // 아주 끝은 유리 바깥 풍경을 거울처럼 비춰요 → 테두리가 흰 선이 아니라 주변 색으로 물들어요
    float fres = u * u * u * u * u;
    float3 env = pick(base + n * (2.0 + refH * 0.45 * (1.0 - u) + refH * 0.25));
    col = mix(col, max(col, env), 0.60 * fres);

    float bg = lumaOf(col);
    float need = mix(1.0 - smoothstep(0.2, 0.6, bg), smoothstep(0.35, 0.85, bg), uDark);
    float ta = clamp(uTint.a + uAdapt * need, 0.0, 0.92);
    float3 raw = col;
    float3 sat = mix(float3(bg), col, uSat);
    col = mix(sat, uTint.rgb, ta);
    col = mix(col, max(max(col, sat), raw), uLift);

    // 빛: 빛 쪽 모서리에 날카롭게 맺히고, 맞은편은 유리를 통과한 빛이 안쪽에 넓게 고여요
    float face = dot(n, uLight);
    float lit = max(face, 0.0);
    float back = max(-face, 0.0);
    float rim = smoothstep(uRim, 0.0, -sd);
    float room = 1.0 - 0.45 * bg;                       // 이미 밝은 곳에서는 덜
    // 흰 선을 두르지 않아요: 빛 쪽에만 가늘고 옅게, 나머지는 굴절만으로 가장자리가 보이게
    col += uHl * rim * room * (0.05 + 0.40 * lit * lit * lit + 0.18 * back * back * back);
    col += uHl * room * (0.17 * lit * lit + 0.13 * back * back) * u * u;
    // 위에서 떨어지는 은은한 빛 (평평한 회색 판처럼 보이지 않게)
    float up = clamp(0.5 + 0.5 * dot(p / max(hs.y, 1.0), uLight), 0.0, 1.0);
    col += uHl * room * 0.05 * up;

    // 누른 자리에서 번지는 빛
    float2 q = fc - uPad - uTouch.xy;
    col += uTouch.z * exp(-dot(q, q) / (2.0 * uTouch.w * uTouch.w));

    float a = clamp(0.5 - sd, 0.0, 1.0);
    col = clamp(col, 0.0, 1.0);
    return half4(half3(col * a), half(a));
}
"""

/** 이 기기에서 셰이더가 정상적으로 만들어지는지 한 번만 확인 (실패하면 반투명 판으로) */
val liquidSupported: Boolean by lazy {
    Build.VERSION.SDK_INT >= 33 && runCatching { RuntimeShader(LIQUID_SRC) }.isSuccess
}

/** 유리의 성질 */
data class GlassSpec(
    /** 셰이더에 넣기 전 전체 흐림 */
    val blur: Dp,
    /** 휘어지는 가장자리의 폭 */
    val bevel: Dp,
    /** 가장자리에서 풍경이 밀리는 최대 거리 */
    val bend: Dp,
    val tint: Color,
    val dispersion: Float = 0.10f,
    val adapt: Float = 0.30f,
    val saturation: Float = 1.35f,
    val highlight: Float = 0.55f,
    val zoom: Float = 1f,
    val shadow: Dp = 18.dp,
    val shadowAlpha: Float = 0.22f,
    /** 참이면 뒤 풍경보다 절대 어두워지지 않아요 (글이 많은 판만 거짓) */
    val lift: Boolean = true,
    /** 안쪽만 부드럽게 하는 흐림 (가장자리로 갈수록 또렷) */
    val soft: Dp = 0.dp
)

object GlassSpecs {
    /** 떠 있는 버튼·칩 */
    fun control(dark: Boolean, clear: Boolean) = GlassSpec(
        blur = if (clear) 0.6.dp else 1.2.dp, soft = if (clear) 0.6.dp else 8.dp, bevel = 17.dp, bend = 22.dp,
        tint = Color.White.copy(alpha = if (dark) (if (clear) 0.03f else 0.18f) else (if (clear) 0.14f else 0.56f)),
        dispersion = 0.08f, saturation = 1.25f, adapt = if (dark) 0f else 0.25f,
        highlight = if (dark) 1.05f else 0.8f, shadow = 14.dp, shadowAlpha = 0.12f
    )

    /** 탭 막대·미니 플레이어: 뒤로 글자가 지나가도 읽혀야 하는 큰 판 */
    fun bar(dark: Boolean, clear: Boolean) = GlassSpec(
        blur = if (clear) 1.5.dp else 4.dp, soft = if (clear) 4.5.dp else 17.dp, bevel = 24.dp, bend = 30.dp,
        // 막을 덮는 게 아니라 빛을 더해요. 글자가 안 읽힐 만큼 밝아지면 유리 대신 글자색이 바뀌어요 (rememberGlassInk)
        tint = Color.White.copy(alpha = if (dark) (if (clear) 0.045f else 0.22f) else (if (clear) 0.22f else 0.68f)),
        dispersion = 0.07f, saturation = 1.3f, adapt = if (dark) 0f else 0.30f,
        highlight = if (dark) 0.95f else 0.8f, shadow = 24.dp, shadowAlpha = 0.14f
    )

    /** 메뉴·시트·알림창: 글이 많은 판 */
    fun panel(dark: Boolean, clear: Boolean) = GlassSpec(
        blur = if (clear) 9.dp else 15.dp, bevel = 26.dp, bend = 34.dp,
        tint = if (dark) Color(0xFF2C2C32).copy(alpha = if (clear) 0.34f else 0.82f)
        else Color(0xFFFAFAFB).copy(alpha = if (clear) 0.42f else 0.86f),
        dispersion = 0.07f, adapt = if (clear) 0.36f else 0.12f, saturation = 1.45f,
        highlight = if (dark) 0.95f else 0.8f, shadow = 28.dp, shadowAlpha = if (dark) 0.20f else 0.14f, lift = false
    )

    /** 손가락 밑에 생기는 투명 렌즈 (탭 선택, 스위치·슬라이더 손잡이) */
    fun lens(dark: Boolean) = GlassSpec(
        blur = 0.dp, bevel = 11.dp, bend = 9.dp, tint = Color.White.copy(alpha = if (dark) 0.05f else 0.10f),
        dispersion = 0.12f, adapt = 0f, saturation = 1.15f, highlight = 0.9f, zoom = 1.06f, shadow = 12.dp, shadowAlpha = 0.20f
    )
}

/** 셰이더 하나를 재사용하면서, 값이 바뀔 때만 효과를 다시 만들어요 */
@RequiresApi(33)
private class LiquidFx {
    private val shader = RuntimeShader(LIQUID_SRC)
    private val now = FloatArray(32)
    private val last = FloatArray(32) { Float.NaN }
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun get(
        w: Float, h: Float, pad: Float, radius: Float, px: Float, s: GlassSpec, tint: Color, dark: Boolean,
        light: Offset, touch: Offset, glow: Float, glowR: Float, blur: Float,
        /** 유리(첫째 장)가 레이어 안에서 시작하는 자리 */
        ox: Float = pad, oy: Float = pad,
        /** 이어 붙일 둘째 장 (첫째 장 왼쪽 위 기준)과 둥글기·끈끈함 */
        second: Rect? = null, secondR: Float = 0f, join: Float = 0f
    ): androidx.compose.ui.graphics.RenderEffect {
        val v = now
        v[0] = w; v[1] = h; v[2] = pad; v[3] = radius
        v[4] = s.bevel.value * px; v[5] = minOf(s.bend.value * px, minOf(w, h) * 0.5f); v[6] = s.dispersion; v[7] = s.zoom
        v[8] = tint.red; v[9] = tint.green; v[10] = tint.blue; v[11] = tint.alpha
        v[12] = if (dark) 1f else 0f; v[13] = s.adapt; v[14] = s.saturation; v[15] = s.highlight
        v[16] = 1.6f * px; v[17] = light.x; v[18] = light.y
        v[19] = touch.x; v[20] = touch.y; v[21] = glow; v[22] = glowR.coerceAtLeast(1f)
        v[23] = blur
        v[24] = ox; v[25] = oy
        v[26] = if (second == null) 0f else second.center.x - w / 2f; v[27] = if (second == null) 0f else second.center.y - h / 2f
        v[28] = if (second == null) 0f else second.width / 2f; v[29] = if (second == null) 0f else second.height / 2f
        v[30] = secondR; v[31] = join
        effect?.let { if (v.contentEquals(last)) return it }
        v.copyInto(last)
        shader.setFloatUniform("uSize", v[0], v[1])
        shader.setFloatUniform("uPad", v[24], v[25])
        shader.setFloatUniform("uB", v[26], v[27], v[28], v[29])
        shader.setFloatUniform("uJoin", v[30], v[31])
        shader.setFloatUniform("uRadius", v[3])
        shader.setFloatUniform("uRefH", v[4])
        shader.setFloatUniform("uRefAmt", v[5])
        shader.setFloatUniform("uDisp", v[6])
        shader.setFloatUniform("uZoom", v[7])
        shader.setFloatUniform("uSoft", s.soft.value * px)
        shader.setFloatUniform("uTint", v[8], v[9], v[10], v[11])
        shader.setFloatUniform("uDark", v[12])
        shader.setFloatUniform("uAdapt", v[13])
        shader.setFloatUniform("uSat", v[14])
        shader.setFloatUniform("uLift", if (s.lift) 1f else 0f)
        shader.setFloatUniform("uHl", v[15])
        shader.setFloatUniform("uRim", v[16])
        shader.setFloatUniform("uLight", v[17], v[18])
        shader.setFloatUniform("uTouch", v[19], v[20], v[21], v[22])
        val lens = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
        val e = if (blur > 0.5f) android.graphics.RenderEffect.createChainEffect(
            lens, android.graphics.RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        ) else lens
        return e.asComposeRenderEffect().also { effect = it }
    }

    private var soft: androidx.compose.ui.graphics.RenderEffect? = null
    private var softR = -1f

    fun blur(r: Float): androidx.compose.ui.graphics.RenderEffect {
        soft?.let { if (r == softR) return it }
        softR = r
        return android.graphics.RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP).asComposeRenderEffect().also { soft = it }
    }
}

// ----------------------- 젤리 같은 손맛 -----------------------

/** 누르면 부풀고, 끌면 손가락 쪽으로 늘어나고, 놓으면 출렁이며 돌아와요 */
class Gel {
    val press = Animatable(0f)
    val drag = Animatable(Offset.Zero, Offset.VectorConverter)
    var at by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberGel(): Gel = remember { Gel() }

/** 손가락을 지켜보기만 해요 (소비하지 않아서 클릭·스크롤·밀기는 그대로) */
@Composable
fun Modifier.gelTouch(gel: Gel, enabled: Boolean = true): Modifier {
    val scope = rememberCoroutineScope()
    if (!enabled) return this
    return pointerInput(gel) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            gel.at = down.position
            scope.launch { gel.press.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 900f)) }
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                gel.at = c.position
                val d = c.position - down.position
                scope.launch { gel.drag.snapTo(d) }
            }
            scope.launch { gel.press.animateTo(0f, spring(dampingRatio = 0.38f, stiffness = 420f)) }
            scope.launch { gel.drag.animateTo(Offset.Zero, spring(dampingRatio = 0.42f, stiffness = 380f)) }
        }
    }
}

/** gelTouch 로 모은 값을 모양에 적용. 큰 판은 거의 안 움직이고 작은 버튼은 많이 출렁여요 */
fun Modifier.gelShape(gel: Gel, grow: Dp = 7.dp): Modifier = graphicsLayer {
    val p = gel.press.value
    val d = gel.drag.value
    if (p == 0f && d == Offset.Zero) {
        scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f
        return@graphicsLayer
    }
    val big = maxOf(size.width, size.height).coerceAtLeast(1f)
    val small = big < 140.dp.toPx()
    val reach = (if (small) 9.dp else 4.dp).toPx()
    val tx = reach * tanh(d.x / (reach * 7f))
    val ty = reach * tanh(d.y / (reach * 7f))
    val g = 1f + p * (grow.toPx() / big).coerceAtMost(0.15f)
    val k = if (small) 0.10f else 0.012f
    val sx = abs(tx) / reach
    val sy = abs(ty) / reach
    scaleX = g * (1f + k * (sx - sy * 0.6f))
    scaleY = g * (1f + k * (sy - sx * 0.6f))
    translationX = tx
    translationY = ty
}

// ----------------------- 그리기 -----------------------

/** 유리 판이 바닥에 떨구는 부드러운 그림자 (유리 안쪽은 어차피 덮여요) */
fun Modifier.glassShadow(shape: Shape, radius: Dp, alpha: Float, visible: () -> Float = { 1f }): Modifier = drawBehind {
    val v = visible().coerceIn(0f, 1f)
    if (v <= 0.01f || size.width < 1f || radius.value <= 0f) return@drawBehind
    when (val outline = shape.createOutline(size, layoutDirection, this)) {
        is Outline.Rounded -> outline.roundRect.let { softShadow(Rect(it.left, it.top, it.right, it.bottom), it.topLeftCornerRadius.x, radius.toPx(), alpha * v) }
        else -> softShadow(outline.bounds, 0f, radius.toPx(), alpha * v)
    }
}

internal fun DrawScope.softShadow(r: Rect, corner: Float, radius: Float, alpha: Float) {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.Black.copy(alpha = alpha).toArgb()
        maskFilter = BlurMaskFilter(radius * 0.6f, BlurMaskFilter.Blur.NORMAL)
    }
    val dy = radius * 0.22f
    // 둥근 사각형으로 그리면 GPU가 흐림을 식으로 바로 계산해요 (경로로 그리면 매번 CPU가 그려서 느려요)
    drawIntoCanvas { it.nativeCanvas.drawRoundRect(r.left, r.top + dy, r.right, r.bottom + dy, corner, corner, paint) }
}

/** 가까워지면 물방울처럼 한 덩어리로 이어지는 유리 두 장 (자리는 이 요소 안 기준, 그리기 단계에서만 읽어요) */
class GlassPair {
    var a by mutableStateOf(Rect.Zero)
    var b by mutableStateOf<Rect?>(null)
    /** 이어지는 힘 (px). 0 이면 따로따로 */
    var join by mutableStateOf(0f)
}

/**
 * 유리 두 장을 한 번에 그려요. 애플의 GlassEffectContainer 처럼, 붙으면 목이 생기며 합쳐지고 멀어지면 끊어져요.
 * 뒤 화면도 한 번만 떠 와서 따로 그릴 때보다 가벼워요. inner = 이 유리 위에 얹을 렌즈가 비출 화면
 */
@Composable
fun Modifier.liquidPair(backdrop: Backdrop, pair: GlassPair, spec: GlassSpec, dark: Boolean, inner: LayerBackdrop, gelA: Gel? = null, gelB: Gel? = null): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val pos = remember { mutableStateOf(Offset.Zero) }
    val low = rememberGraphicsLayer()
    val fx = remember { LiquidFx() }
    return this
        .onGloballyPositioned { pos.value = it.unscaledOnScreen() }
        .drawBehind {
            // 누르면 유리가 살짝 부풀어서, 옆 유리에 닿으면 이어져요
            fun puff(r: Rect, g: Gel?): Rect { val e = (g?.press?.value ?: 0f) * 3.dp.toPx(); return Rect(r.left - e, r.top - e, r.right + e, r.bottom + e) }
            if (pair.a.width < 2f || pair.a.height < 2f) return@drawBehind
            val a = puff(pair.a, gelA)
            val b = pair.b?.let { puff(it, gelB) }
            val ra = minOf(a.width, a.height) / 2f
            val rb = if (b == null) 0f else minOf(b.width, b.height, 56.dp.toPx() * 1.0f) / 2f
            val sh = spec.shadow.toPx()
            softShadow(a, ra, sh, spec.shadowAlpha)
            if (b != null) softShadow(b, rb, sh, spec.shadowAlpha)
            val box = if (b == null) a else Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
            val pad = ceil(maxOf(spec.blur.toPx() * 1.6f + 2f, spec.bevel.toPx() * 0.3f + spec.soft.toPx() * 0.25f + 4f) + pair.join * 0.25f)
            val at = pos.value + box.topLeft
            inner.origin = at - Offset(pad, pad)
            val lw = box.width + pad * 2
            val lh = box.height + pad * 2
            val k = 0.5f
            low.record(IntSize(ceil(lw * k).toInt(), ceil(lh * k).toInt())) {
                scale(k, k, Offset.Zero) { translate(pad, pad) { drawBackdrop(backdrop, at) } }
            }
            low.renderEffect = fx.blur(spec.blur.toPx() * k)
            inner.layer.record(IntSize(ceil(lw).toInt(), ceil(lh).toInt())) { scale(1f / k, 1f / k, Offset.Zero) { drawLayer(low) } }
            // 누른 자리의 빛은 누르고 있는 쪽 유리에
            val g = if ((gelB?.press?.value ?: 0f) > (gelA?.press?.value ?: 0f)) gelB else gelA
            val from = if (g != null && g === gelB && b != null) b.topLeft - a.topLeft else Offset.Zero
            val p = g?.press?.value?.coerceIn(0f, 1.2f) ?: 0f
            val eff = runCatching {
                fx.get(
                    a.width, a.height, pad, ra, density, spec, spec.tint, dark, GlassLight.dir,
                    (g?.at ?: Offset.Zero) + from, p * (if (dark) 0.20f else 0.30f), 90.dp.toPx(), 0f,
                    ox = a.left - box.left + pad, oy = a.top - box.top + pad,
                    second = b?.translate(-a.left, -a.top), secondR = rb, join = pair.join
                )
            }.getOrNull()
            inner.layer.renderEffect = eff
            translate(box.left - pad, box.top - pad) { drawLayer(inner.layer) }
        }
}

/**
 * 이 요소의 바탕을 유리로 그려요 (모양대로 잘라서).
 * tint/visible/gel 은 그리기 단계에서만 읽어서 애니메이션 중에도 화면 구성을 다시 하지 않아요.
 * inner = 이 유리 위에 또 유리를 얹을 때 쓸 뒤 화면
 */
@Composable
fun Modifier.liquidGlass(
    backdrop: Backdrop?,
    shape: Shape,
    spec: GlassSpec,
    dark: Boolean,
    tint: () -> Color = { spec.tint },
    gel: Gel? = null,
    visible: () -> Float = { 1f },
    inner: LayerBackdrop? = null,
    /** 요소 전체가 아니라 그 안의 일부만 유리일 때 (자라나는 메뉴) */
    area: ((Size) -> Rect)? = null
): Modifier {
    val view = LocalView.current
    val pos = remember { mutableStateOf(Offset.Zero) }
    val usable = backdrop != null && backdrop.usableIn(view)

    if (!usable || !liquidSupported || Build.VERSION.SDK_INT < 33) {
        // 셰이더가 없으면: 찍어 둔 화면이 있을 땐 확대해서 흐리게, 아니면 불투명에 가까운 판
        return this.onGloballyPositioned { pos.value = it.unscaledOnScreen() }.drawBehind {
            val v = visible().coerceIn(0f, 1f)
            if (v <= 0.01f || size.width < 1f) return@drawBehind
            val outline = shape.createOutline(size, layoutDirection, this)
            val t = tint()
            val shot = usable && Build.VERSION.SDK_INT < 33
            if (shot) clipPath(Path().apply { addOutline(outline) }) { drawBackdrop(backdrop!!, pos.value) }
            drawOutline(outline, t.copy(alpha = (if (shot) maxOf(t.alpha, 0.86f) else maxOf(t.alpha, 0.94f)) * v))
            drawOutline(outline, Color.White.copy(alpha = (if (dark) 0.10f else 0.4f) * v), style = Stroke(1.dp.toPx()))
        }
    }

    val own = rememberGraphicsLayer()
    val low = rememberGraphicsLayer()
    val layer = inner?.layer ?: own
    val fx = remember { LiquidFx() }
    return this
        .onGloballyPositioned { pos.value = it.unscaledOnScreen() }
        .drawBehind {
            val box = area?.invoke(size) ?: Rect(Offset.Zero, size)
            val w = box.width
            val h = box.height
            val at = pos.value + box.topLeft
            val v = visible().coerceIn(0f, 1f)
            if (w < 2f || h < 2f || v <= 0.01f) return@drawBehind
            // 바깥 풍경도 테두리에 비치니 조금 넓게 떠 와요
            val pad = ceil(maxOf(spec.blur.toPx() * 1.6f + 2f, spec.bevel.toPx() * 0.3f + spec.soft.toPx() * 0.25f + 4f))
            val outline = shape.createOutline(size, layoutDirection, this)
            val radius = when (outline) {
                is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                is Outline.Rectangle -> 0f
                else -> minOf(w, h) / 2f
            }
            // 셰이더가 모서리까지 매끈하게 잘라요. 위만 둥근 시트는 아래로 늘려 그린 뒤 윤곽선으로 잘라서 아래 테두리 빛을 숨겨요
            val uneven = outline is Outline.Rounded && outline.roundRect.bottomLeftCornerRadius.x != radius
            val gh = if (uneven) h + radius * 2f else h
            inner?.origin = at - Offset(pad, pad)
            val blurPx = spec.blur.toPx()
            val lw = w + pad * 2
            val lh = gh + pad * 2
            val small = blurPx >= 1.4.dp.toPx()
            if (small) {
                // 어차피 흐릴 그림이라 작게 그려 흐린 뒤 키워요. 유리마다 뒤 화면을 다시 그리는 값이 1/9로 줄어요
                val k = if (blurPx >= 6.dp.toPx()) 1f / 3f else 0.5f
                low.record(IntSize(ceil(lw * k).toInt(), ceil(lh * k).toInt())) {
                    scale(k, k, Offset.Zero) { translate(pad, pad) { drawBackdrop(backdrop!!, at) } }
                }
                low.renderEffect = fx.blur(blurPx * k)
                layer.record(IntSize(ceil(lw).toInt(), ceil(lh).toInt())) {
                    scale(1f / k, 1f / k, Offset.Zero) { drawLayer(low) }
                }
            } else layer.record(IntSize(ceil(lw).toInt(), ceil(lh).toInt())) {
                translate(pad, pad) { drawBackdrop(backdrop!!, at) }
            }
            val p = gel?.press?.value?.coerceIn(0f, 1.2f) ?: 0f
            val t = tint()
            val eff = runCatching {
                fx.get(
                    w, gh, pad, radius, density, spec, t, dark, GlassLight.dir,
                    gel?.at ?: Offset.Zero, p * (if (dark) 0.20f else 0.30f), minOf(maxOf(w, h) * 0.45f, 90.dp.toPx()),
                    if (small) 0f else blurPx
                )
            }.getOrNull()
            if (eff == null) {
                drawOutline(outline, t.copy(alpha = maxOf(t.alpha, 0.9f) * v))
                return@drawBehind
            }
            layer.renderEffect = eff
            layer.alpha = v
            if (uneven) {
                clipPath(Path().apply { addOutline(outline) }) { translate(-pad, -pad) { drawLayer(layer) } }
            } else translate(box.left - pad, box.top - pad) { drawLayer(layer) }
        }
}

/** 부풀거나 늘어난 유리도 풍경이 밀리지 않게, 가운데를 기준으로 잰 원래 크기의 왼쪽 위 */
private fun LayoutCoordinates.unscaledOnScreen(): Offset {
    val half = Offset(size.width / 2f, size.height / 2f)
    return localToScreen(half) - half
}

internal fun DrawScope.drawBackdrop(b: Backdrop, at: Offset) {
    b.parts.forEach { part ->
        val o = part.origin - at
        translate(o.x, o.y) { part.paint(this) }
    }
}

/**
 * 유리 위 글자색: 유리를 어둡게 하는 대신, 뒤가 밝은 그림이면 글자와 아이콘이 검정으로 바뀌어요 (iOS 26 방식).
 * 유리마다 따로 재면 화면이 멈출 만큼 무거워서, 창 전체를 아주 작게 한 장만(뒤쪽 스레드에서) 찍고 모두 그걸 봐요.
 */
object InkSampler {
    class Shot(val px: IntArray, val w: Int, val h: Int, val winW: Int, val winH: Int)

    var shot by mutableStateOf<Shot?>(null)
        private set

    /** 화면이 켜져 있는 동안만 불러 주세요 */
    suspend fun run(window: android.view.Window) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var same = 0
        while (true) {
            // 화면이 그대로면 천천히, 움직이면 자주
            kotlinx.coroutines.delay(if (same > 3) 1500 else 600)
            val dv = window.peekDecorView() ?: continue
            val ww = dv.width; val wh = dv.height
            if (ww < 2 || wh < 2) continue
            val w = 40; val h = (40f * wh / ww).toInt().coerceIn(20, 100)
            val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                    val ok = kotlinx.coroutines.withTimeoutOrNull(1000) {
                        kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { c ->
                            android.view.PixelCopy.request(window, bmp, { r -> if (c.isActive) c.resumeWith(Result.success(r == android.view.PixelCopy.SUCCESS)) }, handler)
                        }
                    } ?: false
                    if (!ok) null else IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
                }.getOrNull()
            } ?: continue
            if (shot?.px?.contentEquals(next) == true) same++ else { same = 0; shot = Shot(next, w, h, ww, wh) }
        }
    }

    /** 창 안 이 자리의 평균 밝기 (0~1) */
    fun luma(s: Shot, r: Rect): Float {
        val x0 = (r.left / s.winW * s.w).toInt().coerceIn(0, s.w - 1); val x1 = (r.right / s.winW * s.w).toInt().coerceIn(x0, s.w - 1)
        val y0 = (r.top / s.winH * s.h).toInt().coerceIn(0, s.h - 1); val y1 = (r.bottom / s.winH * s.h).toInt().coerceIn(y0, s.h - 1)
        var sum = 0f; var n = 0
        for (y in y0..y1) for (x in x0..x1) {
            val v = s.px[y * s.w + x]
            sum += (0.2126f * (v shr 16 and 255) + 0.7152f * (v shr 8 and 255) + 0.0722f * (v and 255)) / 255f; n++
        }
        return if (n == 0) 0f else sum / n
    }
}

@Composable
fun rememberGlassInk(enabled: Boolean): Pair<Modifier, Boolean> {
    if (!enabled) return Modifier to false
    var bright by remember { mutableStateOf(false) }
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { InkSampler.shot }.collect { s ->
            val c = place[0]?.takeIf { it.isAttached } ?: return@collect
            val l = InkSampler.luma(s ?: return@collect, c.boundsInWindow())
            // 경계에서 깜빡이지 않게 켜질 때와 꺼질 때 기준을 다르게
            bright = if (bright) l > 0.44f else l > 0.62f
        }
    }
    return Modifier.onGloballyPositioned { place[0] = it } to bright
}
