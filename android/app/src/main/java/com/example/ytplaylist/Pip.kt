package com.example.ytplaylist

import android.app.Activity
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** 다른 앱 위에 떠 있는 작은 창: 커버 위에 지금 부르는 가사 한 줄 */
object Pip {
    var on by mutableStateOf(false)
    /** 작은 창으로 바꿔 달라는 요청 (MainActivity 가 받아요) */
    var ask by mutableIntStateOf(0)

    fun supported(c: Context) = c.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun params(a: Activity, playing: Boolean, auto: Boolean): PictureInPictureParams {
        fun act(icon: Int, name: String, code: Int, key: Int) = RemoteAction(Icon.createWithResource(a, icon), name, name, WidgetUpdater.mediaPi(a, code, key))
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).setActions(
            listOf(
                act(R.drawable.ic_w_prev, "이전", 61, KeyEvent.KEYCODE_MEDIA_PREVIOUS),
                act(if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play, if (playing) "일시정지" else "재생", 62, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
                act(R.drawable.ic_w_next, "다음", 63, KeyEvent.KEYCODE_MEDIA_NEXT)
            )
        )
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(auto && playing).setSeamlessResizeEnabled(false)
        return b.build()
    }

    fun update(a: Activity, playing: Boolean, auto: Boolean) { if (supported(a)) runCatching { a.setPictureInPictureParams(params(a, playing, auto)) } }
    fun enter(a: Activity, playing: Boolean, auto: Boolean) { if (supported(a)) runCatching { a.enterPictureInPictureMode(params(a, playing, auto)) } }
}

@Composable
fun PipScreen(vm: MainViewModel) {
    LaunchedEffect(vm.playingUrl) { vm.loadLyrics() }
    val slow = rememberSlowClock(vm.isPlaying)
    val lines = (vm.lyrics as? LyricsState.Synced)?.lines.orEmpty()
    val pos = run { slow.value; vm.positionMs; vm.livePosition() + (SongPrefs.lyricOffset[vm.playingUrl] ?: 0L) }
    val at = lines.indexOfLast { it.ms <= pos + 250 }
    val now = lines.getOrNull(at)?.text.orEmpty()
    val title = TitleClean.title(vm.nowTitle, vm.nowArtist)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        // 창 크기에 맞춰 글자도 같이 커져요
        val k = (maxWidth / 240.dp).coerceIn(0.7f, 3f)
        AsyncImage(model = vm.nowArt, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)))
        Text(
            now.ifBlank { title }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (17 * k).sp, lineHeight = (22 * k).sp,
            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 14.dp * k)
        )
        Text(
            if (now.isBlank()) TitleClean.artist(vm.nowArtist) else title, color = Color.White.copy(alpha = 0.72f), fontSize = (10.5f * k).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp * k, vertical = 9.dp * k)
        )
    }
}
