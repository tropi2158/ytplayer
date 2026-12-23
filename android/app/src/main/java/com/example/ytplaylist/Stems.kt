@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.ytplaylist

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** AI로 나눈 노래들: 파일 관리, 나누는 순서, 소리마다의 크기 */
object Stems {
    internal class Model(val file: String, val url: String, val sha: String, val part: Separate.Part, val mb: Int)

    // 공개 음원 분리 모델: Ultimate Vocal Remover(목소리), KUIELab MDX-Net(드럼·베이스)을 MNN 형식으로 바꾼 것 (ai-models.yml)
    private const val HOME = "https://github.com/tropi2158/ytplayer/releases/download/ai-models/"
    private val VOCALS = Model("vocals.mnn", HOME + "UVR_MDXNET_9482.mnn", "9ef3132615043bde07e625b699bbfc1ab9d1cf0b4012352d4ab06b8941a86308", Separate.VOCALS, 15)
    private val DRUMS = Model("drums.mnn", HOME + "kuielab_b_drums.mnn", "2cbaa87e3d5464cedca69d5d289778bd111ae3a302a66f5f76b84b99f80c22af", Separate.DRUMS, 11)
    private val BASS = Model("bass.mnn", HOME + "kuielab_b_bass.mnn", "26c5b904334e17678c92adb5ab2600655b75076c35694c25b9b16b9f3a582ca1", Separate.BASS, 15)

    internal val models get() = listOf(VOCALS, DRUMS, BASS)

    data class Want(val track: Track, val full: Boolean, val auto: Boolean = false) { val id: String get() = videoIdOf(track.url) ?: track.url }

    /** 영상 id → 나눠 둔 소리 수 (2: 목소리·반주, 4: 목소리·드럼·베이스·나머지) */
    val ready = mutableStateMapOf<String, Int>()
    private val files = ConcurrentHashMap<String, File>()
    val queue = mutableStateListOf<Want>()
    var working by mutableStateOf<Want?>(null); private set
    var progress by mutableFloatStateOf(0f); private set
    var step by mutableStateOf(""); private set
    var error by mutableStateOf<Pair<String, String>?>(null) // 영상 id, 이유
    var bytes by mutableStateOf(0L); private set
    @Volatile var version = 0; private set
    /** 지금 나눈 소리가 나가는 중 (노래방의 예전 방식과 음량 재기는 쉬어요) */
    @Volatile var live = false; internal set

    // 소리마다 크기 (0~1.5): 목소리, 드럼, 베이스, 나머지. 곡마다 따로 기억해요
    val names = listOf("목소리", "드럼", "베이스", "나머지 악기")
    private val flat = listOf(1f, 1f, 1f, 1f)
    val mix = mutableStateMapOf<String, List<Float>>()
    private val fast = ConcurrentHashMap<String, FloatArray>() // 재생 쪽에서 읽는 것
    private var saving: Job? = null

    fun volumeOf(id: String, i: Int) = (mix[id] ?: flat)[i]
    fun updateVolume(id: String, i: Int, v: Float) { setMix(id, (mix[id] ?: flat).mapIndexed { k, x -> if (k == i) v else x }) }
    fun resetVolume(id: String) = setMix(id, flat)
    private fun setMix(id: String, l: List<Float>) {
        if (id.isEmpty()) return
        if (l.all { it == 1f }) { mix.remove(id); fast.remove(id) } else { mix[id] = l; fast[id] = l.toFloatArray() }
        // 끄는 동안 계속 적지 않게 멈춘 뒤에 한 번
        saving?.cancel(); saving = scope.launch { kotlinx.coroutines.delay(500); saveMix() }
    }
    private fun saveMix() {
        val p = prefs ?: return; val now = HashMap(fast); val e = p.edit()
        p.all.keys.filter { it.startsWith("mix_") && it.removePrefix("mix_") !in now }.forEach { e.remove(it) }
        now.forEach { (k, v) -> e.putString("mix_$k", v.joinToString(",")) }; e.apply()
    }

    // ----- 나눠 둔 곡의 제목 -----
    private var prefs: android.content.SharedPreferences? = null
    val info = mutableStateMapOf<String, Track>()
    fun know(id: String, t: Track) { info[id] = t; saveInfo() }
    private fun saveInfo() { val a = org.json.JSONArray(); info.filterKeys { it in ready }.values.forEach { a.put(Store.trackToJson(it)) }; prefs?.edit()?.putString("stem_info", a.toString())?.apply() }
    fun sizeOf(id: String) = files[id]?.length() ?: 0L
    /** 요즘 만든 것부터 */
    fun list(): List<Pair<String, Track>> = ready.keys.sortedByDescending { files[it]?.lastModified() ?: 0L }
        .map { it to (info[it] ?: Track("https://www.youtube.com/watch?v=$it", "제목을 모르는 곡", "", "https://i.ytimg.com/vi/$it/mqdefault.jpg", 0L)) }

    private val ones = floatArrayOf(1f, 1f, 1f, 1f)
    /** 재생 중에 불러요. null이면 원래 소리 */
    internal fun gains(id: String?, stems: Int, out: FloatArray): FloatArray? {
        if (Tone.raw) return null
        val v = fast[id.orEmpty()] ?: ones; val voice = if (SoundFx.karaoke) 0f else v[0]
        out[0] = voice
        if (stems == 2) out[1] = v[3] else { out[1] = v[1]; out[2] = v[2]; out[3] = v[3] }
        return out
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "stems").apply { mkdirs() }
    private fun modelDir(ctx: Context) = File(ctx.filesDir, "ai").apply { mkdirs() }
    private fun temp(ctx: Context) = File(ctx.cacheDir, "split").apply { mkdirs() }

    private var loaded = false
    fun load(ctx: Context) {
        if (loaded) return; loaded = true
        val app = ctx.applicationContext
        val p = app.getSharedPreferences("yt", Context.MODE_PRIVATE); prefs = p
        autoOn = p.getBoolean("stem_auto", false)
        for ((k, v) in p.all) if (k.startsWith("mix_") && v is String) v.split(",").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 4 }?.let { mix[k.removePrefix("mix_")] = it; fast[k.removePrefix("mix_")] = it.toFloatArray() }
        runCatching { Store.parseTracks(org.json.JSONArray(p.getString("stem_info", "[]"))) }.getOrDefault(emptyList()).forEach { t -> videoIdOf(t.url)?.let { info[it] = t } }
        scope.launch {
            temp(app).listFiles()?.forEach { it.delete() }
            // 6.4까지 쓰던 모델 파일은 이제 안 써요 (나눠 둔 곡은 그대로 써요)
            modelDir(app).listFiles()?.filter { ".onnx" in it.name }?.forEach { it.delete() }
            val found = dir(app).listFiles().orEmpty().filter { it.name.endsWith(".stm") }.mapNotNull { f -> runCatching { StemPack.Reader(f).use { f.name.removeSuffix(".stm") to it.stems } }.getOrNull()?.also { files[it.first] = f } }
            withContext(Dispatchers.Main) { found.forEach { ready[it.first] = it.second }; bytes = files.values.sumOf { it.length() }; version++ }
        }
    }

    fun fileFor(id: String): File? = files[id]

    // ----- 만드는 중에도 듣기 -----
    internal class Growing(val id: String, val file: File, val writer: StemPack.Writer)
    @Volatile internal var growing: Growing? = null; private set
    /** 다 만들기 전에 들을 수 있게 된 곡 */
    var early by mutableStateOf<String?>(null); private set
    private fun stopGrowing() { if (growing != null) { growing = null; version++ }; early = null }

    // ----- 저절로 만들기 -----
    var autoOn by mutableStateOf(false); private set
    fun updateAuto(on: Boolean) {
        autoOn = on; prefs?.edit()?.putBoolean("stem_auto", on)?.apply()
        if (!on) { queue.removeAll { it.auto }; if (working?.auto == true) stop = true } else failed.clear()
    }
    private val failed = HashSet<String>()
    private const val AUTO_MAX = 2L shl 30
    private const val LONG_SONG = 12 * 60
    private fun madeAuto() = prefs?.getString("stem_made_auto", "").orEmpty().split(',').filter { it.isNotEmpty() }
    private fun rememberAuto(id: String, auto: Boolean) {
        val l = madeAuto() - id
        prefs?.edit()?.putString("stem_made_auto", (if (auto) l + id else l).joinToString(","))?.apply()
    }

    /** 지금 곡과 다음 곡의 반주를 미리. 재생 쪽에서 불러요 (화면 스레드) */
    fun auto(ctx: Context, tracks: List<Track>) {
        load(ctx); if (!autoOn) return
        val app = ctx.applicationContext
        val ids = tracks.mapNotNull { videoIdOf(it.url) }
        queue.removeAll { it.auto && it.id !in ids }
        if (working?.let { it.auto && it.id !in ids } == true) stop = true
        if (blocked(app) != null || lowBattery(app)) return
        for (t in tracks) {
            val id = videoIdOf(t.url) ?: continue
            if (id in ready || File(dir(app), "$id.stm").exists() || id in failed || working?.id == id || queue.any { it.id == id }) continue
            // 데이터·오프라인에서는 저장된 곡만, 모델이 벌써 있을 때
            if ((DataGuard.savedOnly || DataGuard.noNet) && !(modelsReady(app, false) && DataGuard.isSaved(app, t.url))) continue
            add(app, Want(t, false, true))
        }
    }

    private fun lowBattery(ctx: Context): Boolean {
        if (ctx.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return true
        val b = ctx.getSystemService(android.os.BatteryManager::class.java) ?: return false
        return !b.isCharging && b.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..19
    }

    /** 저절로 만든 것이 2GB를 넘으면 오래된 것부터 지워요. 직접 만든 건 안 지워요 */
    private fun trim(keep: String) {
        val l = madeAuto().filter { files[it] != null }
        var sum = l.sumOf { sizeOf(it) }
        for (id in l) { if (sum <= AUTO_MAX) break; if (id == keep) continue; sum -= sizeOf(id); remove(id) }
    }
    fun modelsReady(ctx: Context, full: Boolean) = (if (full) listOf(VOCALS, DRUMS, BASS) else listOf(VOCALS)).all { File(modelDir(ctx), it.file).exists() }
    fun modelMb(ctx: Context, full: Boolean) = (if (full) listOf(VOCALS, DRUMS, BASS) else listOf(VOCALS)).filter { !File(modelDir(ctx), it.file).exists() }.sumOf { it.mb }

    /** 이 기기에서 돌릴 수 있는지. 안 되면 이유 */
    fun blocked(ctx: Context): String? {
        if ("arm64-v8a" !in Build.SUPPORTED_ABIS) return "이 기기의 칩에서는 AI로 나눌 수 없어요"
        val m = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
        return if (m.totalMem < 2_800_000_000L) "메모리가 3GB 이상인 기기에서만 나눌 수 있어요" else null
    }

    fun remove(id: String) { rememberAuto(id, false); files.remove(id)?.delete(); ready.remove(id); resetVolume(id); info.remove(id); saveInfo(); bytes = files.values.sumOf { it.length() }; version++ }
    fun modelBytes(ctx: Context) = modelDir(ctx).listFiles().orEmpty().sumOf { it.length() }
    fun removeModels(ctx: Context) { if (working == null) modelDir(ctx).listFiles()?.forEach { it.delete() } }
    fun removeAll() { files.keys.toList().forEach(::remove) }

    // ----- 나누기 -----
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun request(ctx: Context, t: Track, full: Boolean) {
        val w = Want(t, full)
        error = null
        // 저절로 만들던 것이면 직접 만든 것으로 바꿔요
        if (working?.id == w.id && working?.full == full) { working = w; return }
        queue.removeAll { it.id == w.id && it.auto }
        if (queue.any { it.id == w.id }) return
        // 직접 누른 게 먼저
        if (working?.auto == true) stop = true
        add(ctx.applicationContext, w)
    }

    private fun add(app: Context, w: Want) {
        val at = if (w.auto) queue.size else queue.indexOfFirst { it.auto }.let { if (it < 0) queue.size else it }
        queue.add(at, w)
        if (job?.isActive != true) { job = scope.launch { drain(app) }; SplitService.kick(app) }
    }

    fun cancel(id: String) {
        queue.removeAll { it.id == id }
        if (working?.id == id) { if (working?.auto == true) failed += id; stop = true }
    }
    fun cancelAll() { queue.clear(); stop = true }
    @Volatile private var stop = false

    private suspend fun drain(app: Context) {
        val lock = app.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "playlist:split")
        try {
            while (true) {
                val w = withContext(Dispatchers.Main) { queue.firstOrNull()?.also { queue.removeAt(0); working = it; progress = 0f; left = 0; step = "준비 중"; stop = false } } ?: break
                runCatching { lock?.acquire(60 * 60_000L) }
                val r = runCatching { split(app, w) }
                runCatching { if (lock?.isHeld == true) lock.release() }
                temp(app).listFiles()?.forEach { it.delete() }
                withContext(Dispatchers.Main) {
                    val auto = working?.auto ?: w.auto
                    r.onSuccess { f ->
                        files[w.id] = f; ready[w.id] = if (w.full) 4 else 2; stopGrowing(); version++; know(w.id, w.track)
                        rememberAuto(w.id, auto); if (auto) trim(w.id) else told(app, w, "AI 반주가 준비됐어요", "'${w.track.shownTitle}' 반주가 준비됐어요")
                        bytes = files.values.sumOf { it.length() }
                    }
                    r.onFailure { e ->
                        stopGrowing()
                        // 저절로 만든 건 조용히 넘어가고 이번에는 다시 하지 않아요
                        if (e !is Stopped) { if (auto) failed += w.id else { error = w.id to why(e); told(app, w, "AI 반주를 만들지 못했어요", "'${w.track.shownTitle}' ${why(e)}") } }
                    }
                    working = null
                }
            }
        } finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { working = null } }
    }

    /** 앱을 보고 있으면 짧은 안내로, 아니면 알림으로 */
    private fun told(app: Context, w: Want, title: String, text: String) {
        val s = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        if (s.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) { PlaybackEvents.messages.tryEmit(text); return }
        DownloadService.ensureChannel(app)
        val open = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            app.getSystemService(NotificationManager::class.java)?.notify(w.id, 4023, NotificationCompat.Builder(app, "offline").setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title).setContentText(text).setAutoCancel(true).setContentIntent(open).build())
        }
    }

    private class Stopped : Exception()
    private fun why(e: Throwable) = when {
        e is OutOfMemoryError -> "메모리가 모자라요. 다른 앱을 닫고 다시 해 주세요"
        e is SavedOnlyException || e.cause is SavedOnlyException -> "데이터에서는 저장된 곡만 나눌 수 있어요"
        e.message?.contains("ENOSPC") == true -> "저장 공간이 모자라요"
        e is IOException -> e.message?.takeIf { m -> m.any { it in '가'..'힣' } } ?: "인터넷 연결을 확인해 주세요"
        e is UnsatisfiedLinkError || e is NoClassDefFoundError -> "이 기기에서는 AI를 돌릴 수 없어요"
        else -> "이 곡은 나눌 수 없어요"
    }

    /** 남은 시간(초). 아직 모르면 0 */
    var left by mutableStateOf(0); private set
    private var from = 0f; private var since = 0L
    private fun tell(p: Float, s: String) {
        if (stop) throw Stopped()
        val now = android.os.SystemClock.elapsedRealtime()
        // 가려내는 속도로만 재요. 모델을 받거나 노래를 여는 시간은 곡마다 달라요
        if (p <= FIRST) { from = 0f; since = 0L } else if (since == 0L) { from = p; since = now }
        val rest = if (since > 0 && p > from + 0.03f) ((now - since) / 1000f / (p - from) * (1f - p)).toInt() + 1 else 0
        if (p - progress > 0.004f || s != step) scope.launch(Dispatchers.Main) { progress = p; step = s; left = rest }
    }
    private const val FIRST = 0.141f
    fun leftText() = when { left <= 0 -> ""; left < 60 -> " · 1분 안에 끝나요"; else -> " · ${(left + 30) / 60}분쯤 남았어요" }

    private fun split(app: Context, w: Want): File {
        val models = if (w.full) listOf(VOCALS, DRUMS, BASS) else listOf(VOCALS)
        val t = temp(app); t.listFiles()?.forEach { it.delete() }
        if (t.usableSpace < 500_000_000L) throw IOException("저장 공간이 500MB 넘게 남아 있어야 해요")
        models.forEachIndexed { i, m -> fetch(modelDir(app), m) { tell(0.1f * (i + it) / models.size, "AI 모델 받는 중") } }
        tell(0.1f, "노래 여는 중")
        val src = File(t, "src"); copySong(app, w.track.url, src)
        val song = decode(src, File(t, "song.pcm")) { tell(0.1f + 0.04f * it, "노래 여는 중") }
        song.use {
            if (song.frames < song.rate * 5L) throw IllegalStateException("짧은 곡")
            if (w.auto && song.frames > song.rate.toLong() * LONG_SONG) throw IllegalStateException("긴 곡")
            val cores = Runtime.getRuntime().availableProcessors()
            val choices = listOf(4, 3, 2).filter { it <= cores }.ifEmpty { listOf(cores) }
            val threads = ThreadPick(choices, prefs?.getInt("split_threads", 0) ?: 0)
            val parts = ArrayList<Pcm>()
            val out = File(t, "out.stm")
            // 목소리·반주만 나눌 때는 만든 데까지 바로 들려줘요
            val writer = if (w.full) null else StemPack.Writer(out, song.rate, 2, song.frames)
            var packer: Separate.Packer? = null
            fun sofar(p: Pcm) {
                val to = writer ?: return
                (packer ?: Separate.Packer(song, listOf(p), to).also { packer = it }).write(false)
                if (growing == null && to.done > 0) { growing = Growing(w.id, out, to); version++; scope.launch(Dispatchers.Main) { early = w.id } }
            }
            try {
                models.forEachIndexed { i, m ->
                    val label = if (i == 0) "목소리 가려내는 중" else if (i == 1) "드럼 가려내는 중" else "베이스 가려내는 중"
                    var net: SplitNet? = null; var using = 0
                    // 스레드 수는 목소리 모델로 재고, 나머지 모델은 고른 수를 그대로 써요
                    fun run(x: FloatArray): FloatArray {
                        val want = if (i == 0) threads.now else threads.best.takeIf { it > 0 } ?: choices[0]
                        if (want != using) { net?.close(); net = null; net = SplitNet(File(modelDir(app), m.file), m.part, want); using = want }
                        val from = System.nanoTime()
                        val y = net!!.run(x)
                        if (i == 0) threads.took(System.nanoTime() - from)
                        return y
                    }
                    try { parts += Separate.pick(song, m.part, File(t, "$i.pcm"), ::run, ::sofar) { p -> tell(0.14f + 0.8f * (i + p) / models.size, label) } }
                    finally { net?.close() }
                }
                if (threads.best > 0) prefs?.edit()?.putInt("split_threads", threads.best)?.apply()
                if (writer != null) { packer?.write(true); writer.close() } else Separate.pack(song, parts, out) { p -> tell(0.94f + 0.06f * p, "저장하는 중") }
                val to = File(dir(app), w.id + ".stm")
                // 틀고 있는 파일을 지우지 않게 새 이름으로 바꿔 끼워요
                if (!out.renameTo(to)) { out.copyTo(to, true); out.delete() }
                return to
            } finally { parts.forEach { runCatching { it.close() } }; runCatching { writer?.takeIf { out.exists() }?.close() } }
        }
    }

    internal fun fetch(dir: File, m: Model, on: (Float) -> Unit) {
        val f = File(dir, m.file); if (f.exists()) return
        val part = File(dir, m.file + ".part"); val sum = MessageDigest.getInstance("SHA-256")
        OkHttpClient().newCall(Request.Builder().url(m.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("AI 모델을 받지 못했어요 (${r.code})")
            val body = r.body!!; val all = body.contentLength().coerceAtLeast(1); var got = 0L; val b = ByteArray(1 shl 16)
            part.outputStream().use { o -> body.byteStream().use { i -> while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); sum.update(b, 0, n); got += n; on(got.toFloat() / all) } } }
        }
        if (sum.digest().joinToString("") { "%02x".format(it) } != m.sha) { part.delete(); throw IOException("받은 AI 모델이 온전하지 않아요. 다시 해 주세요") }
        part.renameTo(f)
    }

    /** 저장된 곡 → 들으면서 받아 둔 곡 → 인터넷 순서로 */
    private fun copySong(app: Context, url: String, out: File) {
        val http = DefaultHttpDataSource.Factory().setUserAgent(NewPipeDownloader.USER_AGENT).setAllowCrossProtocolRedirects(true)
        val auto = CacheDataSource.Factory().setCache(CacheProvider.get(app)).setUpstreamDataSourceFactory(ResolvingDataSource.Factory(http, YtResolver())).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val all = CacheDataSource.Factory().setCache(CacheProvider.getPinned(app)).setCacheWriteDataSinkFactory(null).setUpstreamDataSourceFactory(auto).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        DataSourceInputStream(all.createDataSource(), DataSpec(Uri.parse(url))).use { i ->
            out.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); if (stop) throw Stopped() } }
        }
    }

    private fun decode(src: File, out: File, on: (Float) -> Unit): Pcm {
        val ex = MediaExtractor(); var codec: MediaCodec? = null; var pcm: Pcm? = null
        try {
            ex.setDataSource(src.path)
            val k = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IllegalStateException("소리가 없어요")
            ex.selectTrack(k); val fmt = ex.getTrackFormat(k)
            val dur = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); codec = c
            c.configure(fmt, null, null, 0); c.start()
            val info = MediaCodec.BufferInfo(); var fed = false; var ch = 2; var float = false; var idle = 0
            while (true) {
                if (!fed) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o < 0) { if (fed && ++idle > 500) break; continue }
                idle = 0
                if (info.size > 0) {
                    val f = c.getOutputFormat(o)
                    ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    val p = pcm ?: Pcm(out.also { it.delete() }, f.getInteger(MediaFormat.KEY_SAMPLE_RATE)).also { n ->
                        pcm = n
                        // 앞이 비어 있는 곡은 그만큼 채워서 자리를 맞춰요
                        val lead = (info.presentationTimeUs.coerceIn(0, 2_000_000) * n.rate / 1_000_000).toInt(); if (lead > 0) n.append(ByteArray(lead * 4), lead * 4)
                    }
                    val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); b.position(info.offset); b.limit(info.offset + info.size)
                    val n = info.size / ((if (float) 4 else 2) * ch); val x = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
                    fun one(): Short = if (float) (b.float * 32767f).coerceIn(-32768f, 32767f).toInt().toShort() else b.short
                    repeat(n) { val l = one(); val r = if (ch > 1) one() else l; for (z in 2 until ch) one(); x.putShort(l); x.putShort(r) }
                    p.append(x.array(), n * 4)
                    if (dur > 0) on((info.presentationTimeUs.toFloat() / dur).coerceIn(0f, 1f))
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return pcm ?: throw IllegalStateException("소리가 없어요")
        } catch (e: Throwable) { runCatching { pcm?.close() }; throw e } finally { runCatching { codec?.release() }; ex.release() }
    }

    // ----- 재생에 끼우기 -----
    /** 재생기의 시간 자리 → 어느 곡인지 */
    private val songAt = ConcurrentHashMap<Long, String>()
    internal fun note(offset: Long, id: String?) { if (songAt.size > 200) songAt.clear(); if (id == null) songAt.remove(offset) else songAt[offset] = id }
    internal fun songOf(offset: Long): String? = songAt[offset]
}

/** 지금 나가는 소리가 어느 곡의 어디인지 적어 두는 오디오 렌더러 */
class SongAudioRenderer(ctx: Context, adapter: MediaCodecAdapter.Factory, selector: MediaCodecSelector, fallback: Boolean, h: android.os.Handler, l: AudioRendererEventListener, sink: AudioSink) :
    MediaCodecAudioRenderer(ctx, adapter, selector, fallback, h, l, sink) {
    override fun onStreamChanged(formats: Array<out Format>, startPositionUs: Long, offsetUs: Long, mediaPeriodId: MediaSource.MediaPeriodId) {
        val id = runCatching {
            val t = timeline; val p = t.getPeriodByUid(mediaPeriodId.periodUid, Timeline.Period())
            videoIdOf(urlOf(t.getWindow(p.windowIndex, Timeline.Window()).mediaItem.mediaId))
        }.getOrNull()
        Stems.note(offsetUs, id)
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
    }
}

/** 나눠 둔 곡이면, 스피커로 가기 직전에 소리마다 크기를 바꿔 다시 섞어요 */
class StemSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var rate = 0; private var ok = false; private var offset = 0L
    private var held: ByteBuffer? = null; private var mine = false   // 아직 다 못 넘긴 버퍼
    private var next = -1L
    private var mixer: StemMixer? = null; private var openId: String? = null; private var seen = -1
    private var rep = ByteBuffer.allocateDirect(1 shl 15).order(ByteOrder.LITTLE_ENDIAN)
    private val g = FloatArray(4)

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        ok = inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW && inputFormat.pcmEncoding == C.ENCODING_PCM_16BIT && inputFormat.channelCount == 2
        rate = inputFormat.sampleRate; next = -1
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) { offset = outputStreamOffsetUs; next = -1; super.setOutputStreamOffsetUs(outputStreamOffsetUs) }
    override fun flush() { held = null; next = -1; super.flush() }
    override fun reset() { held = null; next = -1; mixer?.close(); mixer = null; openId = null; Stems.live = false; super.reset() }

    private fun find(): StemMixer? {
        val id = Stems.songOf(offset)
        if (id != openId || seen != Stems.version) {
            val old = mixer; val same = id == openId
            openId = id; seen = Stems.version
            val f = id?.let(Stems::fileFor)
            val g = Stems.growing?.takeIf { it.id == id }
            mixer = runCatching {
                val pack = if (f != null) StemPack.Reader(f) else g?.let { StemPack.Reader(it.file, it.writer) }
                pack?.let { StemMixer(it, old.takeIf { same }) }
            }.getOrNull()
            old?.close()
        }
        return mixer?.takeIf { it.rate == rate }
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (held !== buffer) {
            val m = if (ok) find() else null
            val gain = m?.let { Stems.gains(openId, it.stems, g) }
            val plain = m == null || (!m.live && (gain == null || (0 until m.stems).all { abs(gain[it] - 1f) < 0.01f }))
            val n = buffer.remaining() / 4
            if (m == null || plain) { mine = false; Stems.live = false; next = -1 } else {
                val at = (presentationTimeUs - offset) * rate / 1_000_000
                // 파일에 적힌 시간은 1ms 단위라 흔들려요. 크게 어긋날 때만 다시 맞추고, 아니면 세어서 가요
                if (next < 0 || abs(at - next) > rate / 40) next = at
                if (rep.capacity() < n * 4) rep = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.LITTLE_ENDIAN)
                rep.clear()
                val src = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                mine = runCatching { m.mix(src, rep, next, n, gain) }.isSuccess
                rep.flip(); next += n; Stems.live = mine && m.live
            }
            held = buffer
        }
        val done = super.handleBuffer(if (mine) rep else buffer, presentationTimeUs, encodedAccessUnitCount)
        if (done) { held = null; if (mine) buffer.position(buffer.limit()) }
        return done
    }
}

/** 앱을 닫아도 계속 나누게 해 주는 알림 */
class SplitService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var on = false
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") Stems.cancelAll()
        DownloadService.ensureChannel(this)
        runCatching { ServiceCompat.startForeground(this, ID, build(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0) }
        if (!on) {
            on = true
            scope.launch {
                kotlinx.coroutines.delay(1500)
                while (isActive && (Stems.working != null || Stems.queue.isNotEmpty())) { getSystemService(NotificationManager::class.java)?.notify(ID, build()); kotlinx.coroutines.delay(1000) }
                ServiceCompat.stopForeground(this@SplitService, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun build(): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, SplitService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val w = Stems.working
        return NotificationCompat.Builder(this, "offline").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("AI 반주 만드는 중 · ${(Stems.progress * 100).toInt()}%").setContentText((w?.track?.shownTitle ?: "준비 중") + Stems.leftText())
            .setProgress(100, (Stems.progress * 100).toInt(), w == null).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(open).addAction(0, "멈추기", stop).build()
    }

    companion object {
        private const val ID = 4022
        fun kick(ctx: Context) { runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, SplitService::class.java)) } }
    }
}
