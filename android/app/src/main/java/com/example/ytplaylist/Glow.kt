@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.ytplaylist

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * 유리 속에 흐르는 빛 (iOS 27 시리 구슬 느낌).
 * 노래가 나오는 동안만 움직이고, 색은 지금 곡의 커버에서 부드럽게 뽑아요. 베이스가 칠 때 살짝 밝아져요.
 * 유리 '위에' 빛만 더하는 그림이라 뒤 화면을 다시 굴절시키지 않아서 가벼워요.
 */
private const val GLOW_SRC = """
uniform float2 uSize;
uniform float2 uPad;
uniform float uRadius;
uniform float uPx;
uniform float uTime;
uniform float uLevel;
uniform float uOn;
uniform float uThin;
uniform float3 uA;
uniform float3 uB;
uniform float3 uC;

float sdRR(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 fc) {
    float2 hs = uSize * 0.5;
    float2 p = fc - uPad - hs;
    float m = min(hs.x, hs.y);
    float sd = sdRR(p, hs, min(uRadius, m));
    if (sd > 12.0 * uPx) return half4(0.0);

    // 천천히 휘감기는 흐름
    float2 q = p / m * 0.9;
    float t = uTime;
    q += 0.55 * sin(q.yx * 1.7 + float2(t * 0.50, t * 0.37));
    q += 0.38 * sin(q.yx * 2.6 + float2(-t * 0.41, t * 0.59) + 1.7);
    q += 0.22 * sin(q.yx * 4.1 + float2(t * 0.66, -t * 0.48) + 4.2);

    float m1 = 0.5 + 0.5 * sin(q.x * 1.5 + t * 0.35);
    float m2 = 0.5 + 0.5 * sin(q.y * 1.7 - t * 0.28 + 2.0);
    float3 tone = mix(mix(uA, uB, m1), uC, m2 * 0.7);

    // 얇은 빛의 막이 겹치는 자리
    float f1 = pow(1.0 - abs(sin(q.x * 1.35 + q.y * 0.80 + t * 0.30)), 4.0);
    float f2 = pow(1.0 - abs(sin(q.x * -0.90 + q.y * 1.50 - t * 0.24 + 1.1)), 5.0);

    float inside = clamp(0.5 - sd, 0.0, 1.0);
    float depth = clamp(-sd / m, 0.0, 1.0);                 // 0 가장자리, 1 가운데
    float body = smoothstep(0.95, 0.10, depth);              // 가운데는 비워서 아이콘이 또렷하게
    float mist = 0.13 * body + 0.04;
    float glow = inside * (mist + body * (0.60 * f1 + 0.45 * f2)) * (1.0 - uThin);

    // 가장자리를 따라 도는 가는 빛
    float2 v = normalize(p / hs + float2(0.0001, 0.00013));   // 각도를 직접 구하면 왼쪽 끝에 금이 가서 방향으로 계산해요
    float ph = t * 0.9 - 1.4 * (v.y * cos(t * 0.3) + v.x * sin(t * 0.3));
    float run = 0.55 + 0.45 * (2.0 * v.x * v.y * cos(ph) - (v.x * v.x - v.y * v.y) * sin(ph));
    float w = (1.3 + 1.4 * uLevel) * uPx;
    float line = exp(-abs(sd + 0.8 * uPx) / w);
    float halo = exp(-max(sd, 0.0) / (3.6 * uPx)) * step(0.0, sd) * 0.30 + exp(min(sd, 0.0) / (5.0 * uPx)) * inside * 0.32;
    float edge = (0.85 * line + halo) * run;

    float k = uOn * (0.62 + 0.75 * uLevel);
    float3 c = tone * (glow + edge) * k;
    c += float3(1.0) * (0.35 * line * run * run + inside * body * 0.20 * f1 * f2 * (1.0 - uThin)) * k;
    c = 1.0 - exp(-c * 1.25);                                // 타지 않게 부드럽게 눌러요
    c *= smoothstep(12.0 * uPx, 6.0 * uPx, sd);
    return half4(half3(c), half(max(c.r, max(c.g, c.b))));
}
"""

private val glowSupported by lazy { Build.VERSION.SDK_INT >= 33 && runCatching { RuntimeShader(GLOW_SRC) }.isSuccess }

/** 커버 색을 빛으로: 채도는 낮추고 밝게. 흑백 커버면 흰빛 */
private fun lightOf(c: Color): Color {
    val f = FloatArray(3)
    android.graphics.Color.RGBToHSV((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(), f)
    if (f[1] < 0.14f || f[2] < 0.12f) return Color(0xFFF1F3FF)
    f[1] = (f[1] * 0.85f).coerceIn(0.28f, 0.62f); f[2] = 1f
    return Color(android.graphics.Color.HSVToColor(f))
}

@RequiresApi(33)
private class GlowPaint {
    val shader = RuntimeShader(GLOW_SRC)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bands = FloatArray(Spectrum.BANDS)
    var level = 0f

    /** 지금 들리는 베이스 세기를 부드럽게 따라가요 (칠 때는 빠르게, 빠질 때는 천천히) */
    fun listen(playing: Boolean) {
        var v = 0f
        if (playing) { Spectrum.current(bands); for (i in 0 until 7) v += bands[i]; v /= 7f }
        level += (v - level) * if (v > level) 0.45f else 0.12f
    }
}

/**
 * 이 유리에 흐르는 빛을 얹어요.
 * thin = 가장자리에만 가늘게(재생 막대), 아니면 안쪽까지(재생 버튼). active = 화면에 보일 때만 true
 */
@Composable
fun Modifier.liveGlow(vm: MainViewModel, radius: Dp, thin: Boolean, active: () -> Boolean = { true }): Modifier {
    if (!vm.liveGlow || !LocalGlass.current || !glowSupported) return this
    return glow(vm, radius, thin, active)
}

@RequiresApi(33)
@Composable
private fun Modifier.glow(vm: MainViewModel, radius: Dp, thin: Boolean, active: () -> Boolean): Modifier {
    val g = remember { GlowPaint() }
    val dark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f
    val on = animateFloatAsState(if (vm.isPlaying) 1f else 0f, tween(900), label = "glowOn")
    val cols = remember(vm.artColors) {
        val l = vm.artColors.map(::lightOf).ifEmpty { listOf(Color(0xFFF1F3FF)) }
        Triple(l[0], l.getOrElse(1) { lerp(l[0], Color.White, 0.35f) }, l.getOrElse(2) { lerp(l[0], Color.White, 0.6f) })
    }
    val a = androidx.compose.animation.animateColorAsState(cols.first, tween(1400), label = "glowA")
    val b = androidx.compose.animation.animateColorAsState(cols.second, tween(1400), label = "glowB")
    val c = androidx.compose.animation.animateColorAsState(cols.third, tween(1400), label = "glowC")
    val time = remember { mutableFloatStateOf(0f) }
    val show by rememberUpdatedState(active)
    val visible by remember { derivedStateOf { show() && on.value > 0.01f } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(visible) {
        // 기기에서 애니메이션을 꺼 두었으면 멈춘 빛만 보여요
        val still = android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        if (!visible || still) return@LaunchedEffect
        val gap = if (thin) 48L else 30L // 막대는 1초 20번, 버튼은 30번이면 충분히 부드러워요
        var last = 0L
        while (true) withFrameMillis { now ->
            if (last == 0L) last = now
            if (now - last >= gap) {
                g.listen(vm.isPlaying)
                time.floatValue += (now - last).coerceAtMost(100L) / 1000f * (0.8f + 0.9f * g.level)
                last = now
            }
        }
    }
    return drawWithContent {
        drawContent()
        val k = on.value
        val t = time.floatValue
        if (!visible || k <= 0.01f || size.width < 2f) return@drawWithContent
        val px = 1.dp.toPx()
        val pad = 12f * px
        val s = g.shader
        s.setFloatUniform("uSize", size.width, size.height)
        s.setFloatUniform("uPad", pad, pad)
        s.setFloatUniform("uRadius", radius.toPx())
        s.setFloatUniform("uPx", px)
        s.setFloatUniform("uTime", t + 3f)
        s.setFloatUniform("uLevel", g.level)
        s.setFloatUniform("uOn", k * if (thin) 0.72f else 1f)
        s.setFloatUniform("uThin", if (thin) 1f else 0f)
        s.setFloatUniform("uA", a.value.red, a.value.green, a.value.blue)
        s.setFloatUniform("uB", b.value.red, b.value.green, b.value.blue)
        s.setFloatUniform("uC", c.value.red, c.value.green, c.value.blue)
        g.paint.shader = s
        // 어두운 화면에서는 빛처럼 더하고, 흰 화면에서는 더해도 안 보이니 옅게 덧칠해요
        g.paint.blendMode = if (dark) android.graphics.BlendMode.SCREEN else android.graphics.BlendMode.SRC_OVER
        drawIntoCanvas { cv ->
            val n = cv.nativeCanvas
            n.save(); n.translate(-pad, -pad)
            n.drawRect(0f, 0f, size.width + pad * 2, size.height + pad * 2, g.paint)
            n.restore()
        }
    }
}
