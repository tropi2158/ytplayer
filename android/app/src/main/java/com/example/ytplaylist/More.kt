@file:OptIn(ExperimentalMaterial3Api::class)
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.ytplaylist

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs

/** 5.2에서 더한 기능들의 창 상태 */
object MoreUi {
    var trash by mutableStateOf(false)
    /** 고치는 중인 조건 목록 (새로 만들 때는 빈 규칙) */
    var rule by mutableStateOf<SmartRule?>(null)
    /** 재생 화면의 커버 자리에 뮤직비디오 보이기 */
    var video by mutableStateOf(false)
    /** 다시 안 듣는 곡 목록 창 */
    var blocked by mutableStateOf(false)
}

// ======================= 조건 목록 =======================

const val AUTO_RULE = "__auto_rule_"
const val AUTO_MEMORY = "__auto_memory__"
const val AUTO_RELEASE = "__auto_release__"

/** 조건에 맞는 곡이 저절로 모이는 목록. 0이나 빈 글자는 '상관없음' */
data class SmartRule(
    val id: String = "", val name: String = "",
    val restDays: Int = 0, val maxMin: Int = 0, val minPlays: Int = 0, val favOnly: Boolean = false, val word: String = ""
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("n", name).put("r", restDays).put("m", maxMin).put("p", minPlays).put("f", favOnly).put("w", word)

    fun pick(lib: List<Track>, stat: Map<String, Stats.TrackStat>, favs: Set<String>, now: Long): List<Track> = lib.filter { t ->
        val s = stat[t.url]
        (restDays == 0 || s == null || now - s.last > restDays * 86_400_000L) &&
            (maxMin == 0 || t.durationSec in 1..maxMin * 60L) &&
            (minPlays == 0 || (s?.count ?: 0) >= minPlays) &&
            (!favOnly || t.url in favs) &&
            (word.isBlank() || t.title.contains(word, true) || t.artist.contains(word, true))
    }.take(200)

    companion object {
        fun load(p: SharedPreferences): List<SmartRule> = runCatching {
            val a = JSONArray(p.getString("smart_rules", "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                SmartRule(o.getString("id"), o.optString("n"), o.optInt("r"), o.optInt("m"), o.optInt("p"), o.optBoolean("f"), o.optString("w"))
            }
        }.getOrDefault(emptyList())

        fun save(p: SharedPreferences, l: List<SmartRule>) = p.edit().putString("smart_rules", JSONArray().apply { l.forEach { put(it.json()) } }.toString()).apply()
    }
}

@Composable
fun SmartRuleSheet(vm: MainViewModel, start: SmartRule, onDismiss: () -> Unit) {
    var r by remember { mutableStateOf(start) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val n = remember(r) { vm.countRule(r) }
    @Composable
    fun pick(title: String, labels: List<String>, values: List<Int>, now: Int, set: (Int) -> Unit) {
        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        Segmented(labels, values.indexOf(now).coerceAtLeast(0), { set(values[it]) })
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("조건 목록", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("고른 조건에 맞는 곡이 저절로 모여요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f))
            TextField(value = r.name, onValueChange = { r = r.copy(name = it) }, placeholder = { Text("목록 이름") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            pick("오래 안 들은 곡", listOf("상관없음", "1주", "1달", "3달"), listOf(0, 7, 30, 90), r.restDays) { r = r.copy(restDays = it) }
            pick("곡 길이", listOf("상관없음", "3분↓", "4분↓", "6분↓"), listOf(0, 3, 4, 6), r.maxMin) { r = r.copy(maxMin = it) }
            pick("들은 횟수", listOf("상관없음", "3번↑", "10번↑", "30번↑"), listOf(0, 3, 10, 30), r.minPlays) { r = r.copy(minPlays = it) }
            SwitchRow("좋아요한 곡만", "좋아요를 누른 곡에서만 골라요", r.favOnly) { r = r.copy(favOnly = it) }
            TextField(value = r.word, onValueChange = { r = r.copy(word = it) }, placeholder = { Text("제목이나 가수에 들어간 말 (비워도 돼요)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("지금 ${n}곡", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (start.id.isNotEmpty()) TextButton(onClick = { vm.deleteRule(start.id); onDismiss() }) { Text("삭제", color = IosRed) }
                Button(onClick = { vm.saveRule(r); onDismiss() }) { Text("저장") }
            }
        }
    }
}

// ======================= 작년 오늘 =======================

/** 1년 전 → 반년 전 → 한 달 전 순서로, 그날(앞뒤 하루 포함) 들은 곡이 있으면 (이름, 주소들) */
fun memoryOf(now: Long): Pair<String, List<String>>? {
    for ((months, label) in listOf(12 to "작년 오늘 들은 곡", 6 to "반년 전 오늘 들은 곡", 1 to "한 달 전 오늘 들은 곡")) {
        val urls = (-1..1).sortedBy { abs(it) }.flatMap { d ->
            val c = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.MONTH, -months); add(Calendar.DAY_OF_YEAR, d) }
            SongPrefs.dayUrls(Stats.dayKey(c.timeInMillis))
        }.distinct()
        if (urls.size >= 3) return label to urls.take(50)
    }
    return null
}

// ======================= 신곡 알림 =======================

/** 자주 듣는 가수의 채널에 새 영상이 올라왔는지 하루 두 번 확인해요 */
object NewReleases {
    private const val JOB = 4101
    private const val CHANNEL = "releases"

    fun schedule(ctx: Context, on: Boolean) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        if (!on) { js.cancel(JOB); return }
        if (js.getPendingJob(JOB) != null) return
        runCatching {
            js.schedule(
                JobInfo.Builder(JOB, ComponentName(ctx, NewReleaseJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(12 * 3600_000L).setPersisted(true).build()
            )
        }
    }

    fun load(p: SharedPreferences): List<Track> = runCatching { Store.parseTracks(JSONArray(p.getString("releases", "[]"))) }.getOrDefault(emptyList())

    /** 새로 찾은 곡 목록을 돌려줘요. 처음 보는 가수는 지금까지 올라온 것만 기억하고 알리지 않아요 */
    fun check(ctx: Context): List<Track> {
        val p = ctx.applicationContext.getSharedPreferences("yt", Context.MODE_PRIVATE)
        val names = Stats.snapshot(p).tracks.filter { it.artist.isNotBlank() && it.count >= 2 }
            .groupBy { it.artist }.entries.sortedByDescending { e -> e.value.sumOf { it.ms } }.take(12).map { it.key }
        val chan = JSONObject(p.getString("rel_chan", "{}") ?: "{}")
        val seen = LinkedHashSet((p.getString("rel_seen", "") ?: "").split(",").filter { it.isNotBlank() })
        val known = (p.getString("rel_known", "") ?: "").split(",").toMutableSet()
        val found = ArrayList<Track>()
        for (n in names) {
            val id = chan.optString(n).takeIf { it.isNotBlank() } ?: runCatching { YtRepo.channelIdOf(n) }.getOrNull() ?: continue
            chan.put(n, id)
            val xml = Net.get("https://www.youtube.com/feeds/videos.xml?channel_id=$id") ?: continue
            val first = known.add(id)
            Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach { m ->
                val e = m.groupValues[1]
                val vid = Regex("<yt:videoId>(.*?)</yt:videoId>").find(e)?.groupValues?.get(1) ?: return@forEach
                if (!seen.add(vid) || first) return@forEach
                val title = android.text.Html.fromHtml(Regex("<title>(.*?)</title>").find(e)?.groupValues?.get(1) ?: "", 0).toString()
                // 예고편·브이로그 말고 노래만
                if (title.contains("#shorts", true) || !runCatching { Ytm.isMusic(vid) }.getOrDefault(true)) return@forEach
                found += Track("https://www.youtube.com/watch?v=$vid", title, n, "https://i.ytimg.com/vi/$vid/hqdefault.jpg", 0L)
            }
        }
        val all = (found + load(p)).distinctBy { it.url }.take(50)
        p.edit().putString("rel_chan", chan.toString()).putString("rel_seen", seen.toList().takeLast(1500).joinToString(","))
            .putString("rel_known", known.filter { it.isNotBlank() }.joinToString(","))
            .putString("releases", JSONArray().apply { all.forEach { put(Store.trackToJson(it)) } }.toString()).apply()
        return found
    }

    /** 구독한 가수의 최근 앨범·싱글. 새로 나온 것만 돌려주고, 홈에 보여줄 목록을 저장해요 */
    fun checkFollows(ctx: Context): List<Ytm.Item> {
        val p = ctx.applicationContext.getSharedPreferences("yt", Context.MODE_PRIVATE)
        val who = Ytm.Item.list(p.getString("follows", null)).take(40)
        if (who.isEmpty()) { p.edit().remove("follow_new").apply(); return emptyList() }
        val seen = LinkedHashSet((p.getString("follow_seen", "") ?: "").split(",").filter { it.isNotBlank() })
        val fresh = ArrayList<Ytm.Item>()
        val shelf = ArrayList<List<Ytm.Item>>()
        for (a in who) {
            val page = runCatching { Ytm.page(a.id) }.getOrNull() ?: continue
            val all = page.shelves.filter { it.title == "앨범" || it.title.startsWith("싱글") }.flatMap { it.items }.filter { it.kind == Ytm.Kind.ALBUM }
                .map { it.copy(sub = a.title + " · " + it.sub) }.sortedByDescending { Regex("(\\d{4})년").find(it.sub)?.groupValues?.get(1)?.toInt() ?: 0 }
            val first = !seen.contains("@" + a.id)
            all.forEach { if (seen.add(it.id) && !first) fresh += it }
            seen.add("@" + a.id)
            shelf += all.take(3)
        }
        // 가수마다 돌아가며 하나씩, 새로 나온 건 맨 앞에
        val mixed = (0 until 3).flatMap { i -> shelf.mapNotNull { it.getOrNull(i) } }
        p.edit().putString("follow_new", Ytm.Item.save((fresh + mixed).distinctBy { it.id }.take(30))).putString("follow_seen", seen.toList().takeLast(4000).joinToString(",")).apply()
        return fresh
    }

    fun notifyFollows(ctx: Context, l: List<Ytm.Item>) {
        if (l.isEmpty()) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "신곡 알림", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 4102, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            nm.notify(
                4103, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_w_play).setContentTitle(l.map { it.sub.substringBefore(" · ") }.distinct().joinToString(", ") + "의 새 음악")
                    .setContentText(l.joinToString(", ") { it.title }).setContentIntent(open).setAutoCancel(true).build()
            )
        }
    }

    fun notify(ctx: Context, l: List<Track>) {
        if (l.isEmpty()) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "신곡 알림", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 4101, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val names = l.map { TitleClean.artist(it.artist) }.distinct().joinToString(", ")
        val body = l.take(5).joinToString("\n") { TitleClean.title(it.title, it.artist) }
        runCatching {
            nm.notify(
                4101, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_w_play).setContentTitle("$names 새 노래 ${l.size}곡")
                    .setContentText(TitleClean.title(l.first().title, l.first().artist)).setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(open).setAutoCancel(true).build()
            )
        }
    }
}

class NewReleaseJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            runCatching { NewReleases.notifyFollows(applicationContext, NewReleases.checkFollows(applicationContext)) }
            runCatching { NewReleases.notify(applicationContext, NewReleases.check(applicationContext)) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { scope.cancel(); return true }
}

// ======================= 운전 모드 =======================

/** 화면을 안 봐도 누를 수 있게 큰 버튼 세 개만 */
@Composable
fun DriveScreen(vm: MainViewModel, onExit: () -> Unit) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val key: @Composable (androidx.compose.ui.graphics.vector.ImageVector, String, Color, Modifier, () -> Unit) -> Unit = { icon, label, bg, m, f ->
        Surface(onClick = f, modifier = m, shape = RoundedCornerShape(36.dp), color = bg, contentColor = if (bg == Color.White) Color.Black else Color.White) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(96.dp)) }
        }
    }
    val dark = Color(0xFF232326)
    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (vm.playingUrl.isEmpty()) "재생 중인 곡이 없어요" else TitleClean.title(vm.nowTitle, vm.nowArtist), color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(TitleClean.artist(vm.nowArtist), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onExit, modifier = Modifier.size(64.dp)) { Icon(Icons.Default.Close, "운전 모드 끝내기", Modifier.size(34.dp), tint = Color.White) }
        }
        val play = if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow
        if (wide) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            key(Icons.Default.SkipPrevious, "이전", dark, Modifier.weight(1f).fillMaxHeight(), vm::previous)
            key(play, "재생", Color.White, Modifier.weight(1.4f).fillMaxHeight(), vm::togglePlay)
            key(Icons.Default.SkipNext, "다음", dark, Modifier.weight(1f).fillMaxHeight(), vm::next)
        } else {
            key(play, "재생", Color.White, Modifier.fillMaxWidth().weight(1.5f), vm::togglePlay)
            key(Icons.Default.SkipNext, "다음", dark, Modifier.fillMaxWidth().weight(1f), vm::next)
            key(Icons.Default.SkipPrevious, "이전", dark, Modifier.fillMaxWidth().weight(0.8f), vm::previous)
        }
    }
}

// ======================= 뮤직비디오 =======================

/** 소리는 원래 재생기가 그대로 내고, 여기서는 소리 없는 영상만 같은 위치로 맞춰 보여줘요 */
@Composable
fun VideoPane(vm: MainViewModel, modifier: Modifier) {
    val ctx = LocalContext.current
    val url = vm.playingUrl
    var ready by remember(url) { mutableStateOf(false) }
    var ratio by remember(url) { mutableFloatStateOf(16f / 9f) }
    val player = remember {
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setUserAgent(NewPipeDownloader.USER_AGENT))).build().apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        }
    }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { ready = true }
            override fun onVideoSizeChanged(s: androidx.media3.common.VideoSize) { if (s.width > 0 && s.height > 0) ratio = s.width.toFloat() / s.height }
        }
        player.addListener(l)
        onDispose { player.release() }
    }
    LaunchedEffect(url) {
        player.stop(); player.clearMediaItems()
        if (url.isEmpty()) return@LaunchedEffect
        val v = withContext(Dispatchers.IO) { runCatching { YtRepo.resolveVideoUrl(url) }.getOrNull() }
        if (v == null) { vm.toast("이 곡은 영상을 불러올 수 없어요"); MoreUi.video = false; return@LaunchedEffect }
        player.setMediaItem(MediaItem.fromUri(v), vm.livePosition())
        player.prepare()
        while (true) {
            player.playWhenReady = vm.isPlaying && !vm.isBuffering
            if (player.playbackParameters.speed != vm.speed) player.setPlaybackSpeed(vm.speed)
            val want = vm.livePosition()
            if (player.playbackState == Player.STATE_READY && abs(player.currentPosition - want) > 400) player.seekTo(want + 120)
            delay(500)
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val w = if (maxWidth / ratio <= maxHeight) maxWidth else maxHeight * ratio
        Box(Modifier.size(w, w / ratio).clip(RoundedCornerShape(18.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { TextureView(it).also { t -> player.setVideoTextureView(t) } }, modifier = Modifier.fillMaxSize())
            if (!ready) CircularProgressIndicator()
        }
    }
}

// ======================= 다시 안 듣기 =======================

object Blocked {
    var songs by mutableStateOf<List<Track>>(emptyList())
        private set
    @Volatile private var urls: Set<String> = emptySet()

    fun load(p: SharedPreferences) {
        songs = runCatching { Store.parseTracks(JSONArray(p.getString("blocked", "[]"))) }.getOrDefault(emptyList())
        urls = songs.map { it.url }.toSet()
    }

    fun has(url: String) = url in urls

    fun set(p: SharedPreferences, t: Track, on: Boolean) {
        songs = songs.filterNot { it.url == t.url }.let { if (on) listOf(t) + it else it }
        urls = songs.map { it.url }.toSet()
        p.edit().putString("blocked", JSONArray().apply { songs.forEach { put(Store.trackToJson(it)) } }.toString()).apply()
    }
}

@Composable
fun BlockedSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("다시 안 듣는 곡", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            if (Blocked.songs.isEmpty()) EmptyState(Icons.Default.Block, "막아 둔 곡이 없어요", "곡의 ⋯에서 '이 곡 다시 안 듣기'를 누르면 여기에 모여요")
            Blocked.songs.forEach { t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.shownTitle, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.shownArtist, style = MaterialTheme.typography.bodySmall, color = subtle(0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { vm.block(t, false) }) { Text("다시 듣기") }
                }
            }
        }
    }
}

/** 이어폰으로 오래 들었을 때 쉬라고 알려주기 */
object EarBreak {
    private var ms = 0L
    private var lastAt = 0L

    /** 재생 중 0.1초마다. 10분 넘게 쉬면 처음부터 다시 세요 */
    fun tick(ctx: Context, now: Long, dt: Long) {
        if (now - lastAt > 10 * 60_000L) ms = 0L
        lastAt = now
        if (AudioFx.device == "스피커") return
        ms += dt
        if (ms < 60 * 60_000L) return
        ms = 0L
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("ear", "귀 쉬기 알림", NotificationManager.IMPORTANCE_DEFAULT))
        runCatching {
            nm.notify(4102, NotificationCompat.Builder(ctx, "ear").setSmallIcon(R.drawable.ic_w_play).setContentTitle("한 시간째 듣고 있어요").setContentText("이어폰을 잠깐 빼고 귀를 쉬게 해 주세요").setAutoCancel(true).build())
        }
    }
}
