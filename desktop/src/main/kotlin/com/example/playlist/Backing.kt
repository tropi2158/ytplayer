package com.example.playlist

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * 목소리 끄기: 노래방(바로)과 AI 반주.
 * 목소리를 뺀 파일을 만들어 두고, 재생기가 원래 파일 대신 그 파일을 같은 자리부터 틀어요.
 */
class Backing(private val app: AppState) {
    enum class Mode(val label: String) { OFF("끄기"), QUICK("바로"), AI("AI") }

    var mode by mutableStateOf(Mode.entries.getOrElse(app.prefs.getInt("vocal_off", 0)) { Mode.OFF })
        private set
    /** 0 자연스럽게, 1 보통, 2 깨끗하게 ('바로'에서만) */
    var level by mutableIntStateOf(app.prefs.getInt("karaoke_level", 1).coerceIn(0, 2))
        private set
    var auto by mutableStateOf(app.prefs.getBoolean("stem_auto", false))
        private set
    /** 만드는 중인 곡 (없으면 null) */
    var working by mutableStateOf<Track?>(null)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var note by mutableStateOf("")
        private set
    private var workMode = Mode.OFF
    private var job: Job? = null
    @Volatile private var stop = false
    private val failed = HashSet<String>()

    private val dir by lazy { File(AppDirs.local, "backing").apply { mkdirs() } }
    private val temp by lazy { File(dir, "temp").apply { mkdirs() } }
    private val model get() = File(dir, "vocals.onnx")

    private fun file(url: String, m: Mode) = File(dir, AudioCache.key(url) + if (m == Mode.AI) ".ai.wav" else ".q$level.wav")

    /** 재생기가 틀 파일. 아직 안 만들었으면 원래 파일 */
    fun pick(url: String, original: File): File {
        if (mode == Mode.OFF) return original
        val f = file(url, mode)
        if (f.length() <= 44) return original
        f.setLastModified(System.currentTimeMillis())
        return f
    }

    fun choose(m: Mode) {
        if (m == mode) return
        mode = m
        app.prefs.edit().putInt("vocal_off", m.ordinal).apply()
        failed.clear()
        app.engine.swapSource()
        next()
    }

    fun chooseLevel(v: Int) {
        if (v == level) return
        level = v
        app.prefs.edit().putInt("karaoke_level", v).apply()
        if (mode == Mode.QUICK) { app.engine.swapSource(); next() }
    }

    fun updateAuto(v: Boolean) {
        auto = v
        app.prefs.edit().putBoolean("stem_auto", v).apply()
        next()
    }

    /** 만들 것이 있으면 하나씩. 듣는 곡 먼저, 그다음 곡. 곡이 바뀌거나 설정을 바꿀 때마다 불러요 */
    fun next() {
        val now = app.engine.current?.track
        val after = app.engine.upNext
        val todo = ArrayList<Pair<Track, Mode>>()
        if (mode != Mode.OFF) listOfNotNull(now, after).forEach { todo += it to mode }
        if (auto && mode != Mode.AI) listOfNotNull(now, after).forEach { todo += it to Mode.AI }
        val want = todo.firstOrNull { (t, m) -> !file(t.url, m).exists() && "${t.url}|$m" !in failed }
        val busy = working
        if (busy != null) {
            // 만드는 곡이 아직 필요하면 두고, 아니면 멈추고 다음 것으로
            if (todo.none { (t, m) -> t.url == busy.url && m == workMode } || (want != null && want.first.url == now?.url && busy.url != now.url)) stop = true
            return
        }
        if (want == null) return
        val (t, m) = want
        val to = file(t.url, m); val lv = level
        stop = false; working = t; workMode = m; progress = 0f; note = "노래 여는 중"
        job = app.scope.launch {
            var error: Throwable? = null
            try { withContext(Dispatchers.IO) { make(t, m, lv, to) } }
            catch (e: CancellationException) { throw e }
            catch (e: BackingMaker.Stopped) { }
            catch (e: Throwable) { error = e; failed += "${t.url}|$m" }
            working = null
            if (error != null && mode != Mode.OFF && t.url == app.playingUrl) app.toast("목소리를 빼지 못했어요 · " + (error.message ?: "알 수 없는 오류").take(60))
            if (error == null && to.exists() && mode == m && t.url == app.playingUrl) app.engine.swapSource()
            next()
        }
    }

    private fun tell(p: Float, s: String) {
        if (stop) throw BackingMaker.Stopped()
        app.scope.launch { progress = p; note = s }
    }

    private fun make(t: Track, m: Mode, lv: Int, to: File) {
        temp.listFiles()?.forEach { it.delete() }
        if (dir.usableSpace < 1_000_000_000L) throw IOException("저장 공간이 1GB 넘게 남아 있어야 해요")
        if (t.durationSec > 20 * 60) throw IOException("20분이 넘는 곡은 만들지 않아요")
        if (m == Mode.AI) BackingMaker.fetchModel(model) { tell(0.1f * it, "AI 모델 받는 중 (처음 한 번)") }
        val src = AudioCache.ensure(t, app.prefs.getBoolean("low_quality", false))
        val out = File(temp, "out.wav")
        BackingMaker.decode(src, File(temp, "song.pcm")) { tell(0.1f + 0.05f * it, "노래 여는 중") }.use { song ->
            if (m == Mode.AI) BackingMaker.ai(song, model, File(temp, "voice.pcm"), out, { stop }) { tell(0.15f + 0.85f * it, "목소리 가려내는 중") }
            else BackingMaker.karaoke(song, lv, out) { tell(0.15f + 0.85f * it, "목소리 빼는 중") }
        }
        if (!out.renameTo(to)) throw IOException("파일을 저장하지 못했어요")
        temp.listFiles()?.forEach { it.delete() }
        trim(to)
    }

    /** 오래 안 들은 것부터 지워서 3GB 안으로 */
    private fun trim(keep: File) {
        val all = dir.listFiles { f -> f.name.endsWith(".wav") }?.sortedBy { it.lastModified() } ?: return
        var sum = all.sumOf { it.length() }
        for (f in all) { if (sum <= LIMIT) break; val n = f.length(); if (f != keep && f.delete()) sum -= n }
    }

    fun size(): Long = dir.listFiles { f -> f.name.endsWith(".wav") }?.sumOf { it.length() } ?: 0L

    /** 지금 틀고 있는 파일은 윈도우가 잡고 있어서 남을 수 있어요 */
    fun clear() { dir.listFiles { f -> f.name.endsWith(".wav") }?.forEach { it.delete() } }

    fun shutdown() { stop = true; job?.cancel() }

    private companion object { const val LIMIT = 3L * 1024 * 1024 * 1024 }
}

@Composable
fun ColumnScope.BackingBody(state: AppState) {
    val b = state.backing
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Segmented(Backing.Mode.entries.map { it.label }, b.mode.ordinal, { b.choose(Backing.Mode.entries[it]) }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        Text(
            when (b.mode) {
                Backing.Mode.OFF -> "원래 노래 그대로 들어요"
                Backing.Mode.QUICK -> "몇 초면 돼요. 목소리가 조금 남을 수 있어요"
                Backing.Mode.AI -> "더 깨끗해요. 처음 듣는 곡은 만드는 동안 원래 노래가 나오고, 다 되면 바뀌어요"
            }, style = small, color = dim
        )
        if (b.mode == Backing.Mode.QUICK) {
            Spacer(Modifier.height(14.dp))
            Text("빼는 세기", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Segmented(listOf("자연스럽게", "보통", "깨끗하게"), b.level, { b.chooseLevel(it) }, Modifier.fillMaxWidth())
        }
        b.working?.let { t ->
            Spacer(Modifier.height(16.dp))
            Text(t.shownTitle, maxLines = 1, style = MaterialTheme.typography.titleSmall)
            Text("${b.note} · ${(b.progress * 100).toInt()}%", style = small, color = dim)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { b.progress }, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(16.dp))
        SwitchRow("AI 반주 저절로 만들기", "듣는 곡과 다음 곡을 미리 만들어 둬요. 만드는 동안 PC가 바빠져요", b.auto, b::updateAuto)
        Text("만든 반주는 3GB까지 보관하고, 오래 안 들은 것부터 지워요", style = small, color = dim)
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = { b.clear(); state.toast("만든 반주를 지웠어요") }) { Text("만든 반주 지우기") }
    }
}
