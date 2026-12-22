package com.example.ytplaylist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates

/**
 * 미니 플레이어의 작은 아트 <-> 재생 화면의 큰 아트 위치를 공유해서,
 * 펼치고 접는 동안 아트 한 장이 두 자리 사이를 날아가게 해요.
 */
object ArtMorph {
    /** 재생 화면 패널(움직이는 판)의 좌표. 큰 아트 위치를 '다 펼쳤을 때' 기준으로 구하는 데 써요 */
    var panel: LayoutCoordinates? = null
    var mini by mutableStateOf(Rect.Zero)
    var big by mutableStateOf(Rect.Zero)
    var flying by mutableStateOf(false)
    /** 재생 막대(옆판)의 자리와 둥글기(dp). 재생 화면이 여기서 자라나요 */
    var barRect = Rect.Zero
        private set
    var barCorner = 28f
        private set
    fun bar(r: Rect, corner: Float) { if (!flying && r.width > 1f) { barRect = r; barCorner = corner } }

    fun measureBig(c: LayoutCoordinates) {
        val p = panel ?: return
        if (!p.isAttached || !c.isAttached) return
        big = p.localBoundingBoxOf(c, clipBounds = false)
    }
}


/** 지금 곡 앨범에서 뽑은 포인트 색 (재생 바, 켜진 셔플/반복, 하트, 재생 버튼 글자) */
object AlbumAccent {
    private var bright by mutableStateOf(androidx.compose.ui.graphics.Color.White)
    private var deep by mutableStateOf(androidx.compose.ui.graphics.Color(0xFF1C1C1E))
    /** 밝은 테마에서는 같은 색을 진하게 (흰 바탕에서도 읽히게) */
    var light by mutableStateOf(false)
    /** 꺼 두면(기본) 색 없이 흑백 */
    var on by mutableStateOf(false)
    val color: androidx.compose.ui.graphics.Color get() = when {
        !on -> if (light) androidx.compose.ui.graphics.Color(0xFF1C1C1E) else androidx.compose.ui.graphics.Color.White
        light -> deep
        else -> bright
    }
    /** 앨범에서 뽑을 만한 색이 있었는지 */
    val vivid: Boolean get() = bright != androidx.compose.ui.graphics.Color.White

    fun update(cols: List<androidx.compose.ui.graphics.Color>) {
        val hsv = FloatArray(3)
        var best: FloatArray? = null
        for (c in cols) {
            val f = FloatArray(3)
            android.graphics.Color.colorToHSV(
                android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()), f
            )
            if (best == null || f[1] * f[2] > best[1] * best[2]) best = f
        }
        val b = best
        val none = b == null || b[1] < 0.18f || b[2] < 0.15f
        deep = if (none) androidx.compose.ui.graphics.Color(0xFF1C1C1E)
        else androidx.compose.ui.graphics.Color(android.graphics.Color.HSVToColor(floatArrayOf(b!![0], b[1].coerceIn(0.6f, 0.85f), 0.62f)))
        bright = if (none) {
            androidx.compose.ui.graphics.Color.White
        } else {
            hsv[0] = b!![0]
            hsv[1] = b[1].coerceIn(0.35f, 0.62f) // 너무 쨍하지 않게
            hsv[2] = 1f                         // 어두운 배경에서 잘 보이게 밝게
            androidx.compose.ui.graphics.Color(android.graphics.Color.HSVToColor(hsv))
        }
    }
}
