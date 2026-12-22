package com.example.ytplaylist

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** 재생 서비스에서 만든 플레이어를 앱 안 어디서든 쓰기 위한 보관소 */
object PlayerHolder {
    @Volatile var player: ExoPlayer? = null
    /** 곡 음량 맞추기·밤 음량으로 정해진 지금 곡의 크기 */
    @Volatile var gain = 1f
}

/** 수면 타이머: 정해진 시간 뒤(또는 현재 곡이 끝나면) 소리를 서서히 줄이고 멈춤 */
object SleepTimer {
    var remainingMs by mutableLongStateOf(0L)
    var endOfTrack by mutableStateOf(false)
    /** 수면 타이머가 소리를 줄이는 중 (다른 볼륨 조절은 잠시 멈춤) */
    @Volatile var fading = false

    private val handler = Handler(Looper.getMainLooper())

    /** 앞으로 들을 곡 수 (지금 곡 포함, 0이면 안 씀) */
    var songsLeft by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    val active: Boolean get() = remainingMs > 0L || endOfTrack || songsLeft > 0

    /** 버튼에 보여줄 짧은 글 */
    val label: String get() = when { endOfTrack -> "곡 끝"; songsLeft > 0 -> "${songsLeft}곡"; else -> fmtTime(remainingMs) }

    /** n곡 듣고 멈추기 */
    fun startSongs(n: Int) {
        cancel()
        if (n <= 1) startEndOfTrack() else songsLeft = n
    }

    /** 재생 서비스가 곡이 저절로 넘어갈 때마다 불러요 */
    fun onSongDone() {
        if (songsLeft <= 0) return
        if (--songsLeft <= 1) startEndOfTrack()
    }

    private val tick = object : Runnable {
        override fun run() {
            remainingMs -= 1000L
            if (remainingMs <= 0L) {
                remainingMs = 0L
                fadeOutAndPause()
            } else {
                // 마지막 1분은 소리가 천천히 작아져요
                if (remainingMs <= 60_000L) {
                    fading = true
                    PlayerHolder.player?.volume = (remainingMs / 60_000f).coerceIn(0.05f, 1f) * PlayerHolder.gain
                }
                handler.postDelayed(this, 1000L)
            }
        }
    }

    private val endListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                clearEndOfTrack()
            }
        }
    }

    fun startMinutes(min: Int) {
        cancel()
        remainingMs = min * 60_000L
        handler.postDelayed(tick, 1000L)
    }

    fun startEndOfTrack() {
        cancel()
        val p = PlayerHolder.player ?: return
        endOfTrack = true
        p.pauseAtEndOfMediaItems = true
        p.addListener(endListener)
    }

    fun cancel() {
        handler.removeCallbacks(tick)
        if (fading && remainingMs > 0L) {
            fading = false
            PlayerHolder.player?.volume = PlayerHolder.gain
        }
        remainingMs = 0L
        songsLeft = 0
        clearEndOfTrack()
    }

    private fun clearEndOfTrack() {
        if (!endOfTrack) return
        endOfTrack = false
        PlayerHolder.player?.let {
            it.pauseAtEndOfMediaItems = false
            it.removeListener(endListener)
        }
    }

    private fun fadeOutAndPause() {
        val p = PlayerHolder.player ?: return
        val steps = 15
        var step = 0
        val from = p.volume
        fading = true
        val r = object : Runnable {
            override fun run() {
                step++
                p.volume = (from * (1f - step / steps.toFloat())).coerceAtLeast(0f)
                if (step >= steps) {
                    p.pause()
                    p.volume = PlayerHolder.gain
                    fading = false
                } else {
                    handler.postDelayed(this, 200L)
                }
            }
        }
        handler.post(r)
    }
}
