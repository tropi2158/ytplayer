package com.example.ytplaylist

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Calendar
import kotlin.math.abs

/*
 * 기능을 자연스럽게 쓰게 하는 부품들
 * - PlayerUi: 다른 화면에서 재생 화면의 소리·타이머·가사를 바로 열기
 * - Suggest: 필요한 순간에만 한 번 물어보기
 * - QuickTiles: 메뉴 맨 위에 두는 자주 쓰는 동작 네 칸
 */

/** 재생 화면에서 바로 열 것: "sound" | "timer" | "lyrics" | "more" */
object PlayerUi {
    var ask by mutableStateOf<String?>(null)
    /** 재생 화면의 배경 (그 위에 뜨는 안내 유리가 비춰요) */
    var backdrop by mutableStateOf<Backdrop?>(null)
}

/** 설정에서 펼쳐 보여줄 묶음 이름 */
object SettingsUi {
    var open by mutableStateOf<String?>(null)
}

/** 지금 소리를 바꾸고 있는 것 모두 (늘 켜 두는 것까지). 소리가 이상할 때 뭐가 켜져 있는지 바로 보이게 */
fun effectsOn(vm: MainViewModel): String = buildList {
    if (SoundFx.karaoke) add("노래방")
    if (Stems.mix.containsKey(videoIdOf(vm.playingUrl).orEmpty())) add("악기 볼륨")
    if (SoundFx.spin8d) add("8D")
    if (SoundFx.reverb != 0) add("울림")
    if (SoundFx.crossfeed && !SoundFx.spin8d) add("편안한 이어폰")
    if (Tone.fuller) add("작게 들어도 풍성하게")
    if (SoundFx.monoMix) add("한쪽 이어폰")
    if (SoundFx.evenLoudness) add("작은 소리도 잘 들리게")
    if (Tone.isPhone && Tone.phoneOn && Tone.phone != null) add("이어폰 보정")
    if (Tone.isPhone && Tone.earOn && Tone.ear != null) add("내 귀에 맞추기")
    if (AudioFx.fxOn) add("이퀄라이저")
}.joinToString(" · ")

/** 켜 둔 소리 효과를 짧게 (없으면 빈 글자). 늘 켜 두는 편의 설정은 빼요 */
fun soundLabel(speed: Float, url: String): String {
    val on = buildList {
        if (SoundFx.karaoke) add("노래방")
        if (Stems.mix.containsKey(videoIdOf(url).orEmpty())) add("악기 볼륨")
        if (SoundFx.spin8d) add("8D")
        if (SoundFx.pitchSemis != 0) add("키 %+d".format(SoundFx.pitchSemis))
        if (speed != 1f) add(speedLabel(speed))
        if (SoundFx.reverb != 0) add("울림")
    }
    return when (on.size) { 0 -> ""; 1 -> on[0]; else -> "소리 ${on.size}개" }
}

class QuickTile(val icon: ImageVector, val label: String, val on: Boolean = false, val onClick: () -> Unit)

/** 메뉴 맨 위의 자주 쓰는 동작들. 나머지는 아래에 줄로 */
@Composable
fun QuickTiles(tiles: List<QuickTile>, modifier: Modifier = Modifier) {
    val tick = rememberTick()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.forEach { t ->
            Column(
                Modifier.weight(1f).springClick { tick(); t.onClick() }.clip(RoundedCornerShape(18.dp)).background(subtle(if (t.on) 0.18f else 0.08f))
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(t.icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(5.dp))
                Text(
                    t.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 메뉴 안에서 묶음을 가르는 옅은 줄 */
@Composable
fun MenuGap() = Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).height(0.5.dp).background(subtle(0.16f)))

/**
 * 필요한 순간에만 한 번 물어봐요. 같은 행동을 되풀이할 때만 나타나고,
 * 세 번 지나치면 그 질문은 다시 하지 않아요. (설정 → 재생 → 알아서 물어보기)
 */
object Suggest {
    private const val GAP = 5 * 60_000L // 물어본 뒤 5분은 조용히
    private var lastAsk = -GAP
    private val back = ArrayList<Pair<Long, Long>>() // (누른 때, 되돌아간 곳)
    private var backUrl = ""

    private fun ask(vm: MainViewModel, p: SharedPreferences, kind: String, text: String, action: String, force: Boolean = false, run: () -> Unit): Boolean {
        if (!vm.suggestOn) return false
        val now = SystemClock.elapsedRealtime()
        if (p.getInt("sg_no_$kind", 0) >= 3 || (!force && now - lastAsk < GAP)) return false
        lastAsk = now
        vm.ask(text, action, onIgnore = { p.edit().putInt("sg_no_$kind", p.getInt("sg_no_$kind", 0) + 1).apply() }) {
            p.edit().putInt("sg_no_$kind", 0).apply()
            run()
        }
        return true
    }

    /** 재생 바를 옮겼을 때 */
    fun seeked(vm: MainViewModel, p: SharedPreferences, url: String, from: Long, to: Long) {
        val id = videoIdOf(url) ?: return
        // 1) 곡 앞부분을 매번 넘기면 → 늘 거기서 시작
        if (from < 20_000L && to in 8_000L..150_000L && to > from + 6_000L && !SongPrefs.startMs.containsKey(url)) {
            val n = p.getInt("sg_intro_$id", 0) + 1
            p.edit().putInt("sg_intro_$id", n).apply()
            if (n >= 2 && ask(vm, p, "intro", "이 곡은 늘 ${fmtTime(to)}부터 들을까요?", "그렇게 하기") { SongPrefs.setStart(url, to) })
                p.edit().remove("sg_intro_$id").apply()
            return
        }
        // 2) 같은 곳으로 자꾸 되돌아가면 → 그 부분만 반복
        if (from > to + 3_000L && from - to < 90_000L && !AbLoop.active) {
            val now = SystemClock.elapsedRealtime()
            if (backUrl != url) { back.clear(); backUrl = url }
            back.removeAll { now - it.first > 180_000L }
            back.add(now to to)
            if (back.count { abs(it.second - to) < 8_000L } >= 3) {
                val a = back.filter { abs(it.second - to) < 8_000L }.minOf { it.second }
                back.clear()
                ask(vm, p, "loop", "${fmtTime(a)}~${fmtTime(from)}만 반복할까요?", "반복") { AbLoop.set(url, a, from) }
            }
        }
    }

    /** 곡을 넘겼을 때 (넘기기 전에 불러요) */
    fun skipped(vm: MainViewModel, p: SharedPreferences, t: Track, pos: Long) {
        if (pos > 40_000L || t.url.isEmpty() || Blocked.has(t.url) || SongPrefs.skipCount(t.url) < 4) return
        val key = "sg_skip_" + (videoIdOf(t.url) ?: return)
        if (p.getBoolean(key, false)) return // 한 곡에 한 번만
        if (ask(vm, p, "skip", "'${t.shownTitle.take(16)}' 자주 넘기네요. 이제 건너뛸까요?", "건너뛰기") { vm.block(t, true) })
            p.edit().putBoolean(key, true).apply()
    }

    /** 수면 타이머를 켰을 때: 몇 시에 몇 분으로 켰는지 기억 */
    fun timerUsed(p: SharedPreferences, minutes: Int) {
        val c = Calendar.getInstance()
        p.edit().putInt("sg_tm_min", minutes).putInt("sg_tm_at", c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
            .putLong("sg_tm_day", System.currentTimeMillis()).apply()
    }

    /** 연결한 이어폰의 보정이 있을 때 */
    fun earphone(vm: MainViewModel, p: SharedPreferences, e: Earphone): Boolean =
        ask(vm, p, "phone", "${e.name}에 맞는 소리 보정이 있어요. 켤까요?", "켜기") { Tone.choose(e) }

    /** 밤에 듣고 있을 때 가끔 확인: 요 며칠 이 시간에 타이머를 켰다면 */
    fun night(vm: MainViewModel, p: SharedPreferences) {
        val min = p.getInt("sg_tm_min", 0)
        val last = p.getLong("sg_tm_day", 0L)
        val now = System.currentTimeMillis()
        if (min == 0 || SleepTimer.active || !vm.isPlaying || now - last !in 12 * 3600_000L..4 * 86_400_000L) return
        if (now - p.getLong("sg_tm_ask", 0L) < 12 * 3600_000L) return
        val c = Calendar.getInstance()
        val at = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val d = abs(at - p.getInt("sg_tm_at", 0)).let { minOf(it, 1440 - it) }
        if (d > 60) return
        if (ask(vm, p, "timer", "잘 시간이에요. ${min}분 뒤에 멈출까요?", "타이머 켜기", force = true) { SleepTimer.startMinutes(min); timerUsed(p, min) })
            p.edit().putLong("sg_tm_ask", now).apply()
    }
}
