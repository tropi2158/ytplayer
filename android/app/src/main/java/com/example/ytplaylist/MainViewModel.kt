package com.example.ytplaylist

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import kotlin.random.Random
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.IOException

/** 재생 대기열 한 줄 (index = 플레이어 안의 실제 위치) */
data class Notice(val text: String, val undo: (() -> Unit)? = null, val action: String = "되돌리기", val onIgnore: (() -> Unit)? = null)

data class QueueEntry(
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
    val art: String?
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("yt", Context.MODE_PRIVATE)

    init {
        Trash.load(prefs)
        // 5.0 심플 UI: 처음 한 번만 흑백으로 맞춰요. 그 뒤에 설정에서 색을 켜면 그대로 둬요
        if (!prefs.getBoolean("simple_ui", false)) prefs.edit().putBoolean("simple_ui", true)
            .putInt("accent", ACCENTS.indexOfFirst { it.second == MONO }.coerceAtLeast(0)).putBoolean("dynamic", false).putBoolean("art_color", false).apply()
    }

    // ================= 플레이리스트 =================
    var playlists by mutableStateOf(withFav(Store.load(prefs)))
        private set
    var selectedId by mutableStateOf(prefs.getString("selected", "") ?: "")
        private set
    /** 자동 플레이리스트 (많이 들은 곡 / 새로 들어온 곡 / 한동안 안 들은 곡) */
    var autoLists by mutableStateOf<List<Playlist>>(emptyList())
        private set
    val current: Playlist?
        get() = playlists.firstOrNull { it.id == selectedId }
            ?: autoLists.firstOrNull { it.id == selectedId }
            ?: playlists.firstOrNull { it.id != FAV_ID }
            ?: playlists.firstOrNull()
    val tracks: List<Track> get() = current?.tracks ?: emptyList()
    val hasUserPlaylists: Boolean get() = playlists.any { it.id != FAV_ID }

    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var retry by mutableStateOf<(() -> Unit)?>(null)
        private set

    private val _toasts = MutableSharedFlow<Notice>(extraBufferCapacity = 8)
    val toasts = _toasts.asSharedFlow()
    /** undo 가 있으면 안내 옆에 '되돌리기'가 떠요 */
    fun toast(m: String, undo: (() -> Unit)? = null) { _toasts.tryEmit(Notice(m, undo)) }
    /** 버튼 하나로 바로 해 주는 물음 (알아서 물어보기) */
    fun ask(m: String, action: String, onIgnore: () -> Unit, run: () -> Unit) { _toasts.tryEmit(Notice(m, run, action, onIgnore)) }
    /** 직접 눌렀지만 데이터를 꽤 쓰는 일: 데이터일 때만 한 번 물어봐요 */
    /** 새로 연결한 이어폰에 맞는 보정이 있으면 한 번만 물어보기 */
    fun offerEarphone() {
        if (!Tone.isPhone || Tone.phone != null) return
        val app = getApplication<Application>(); val name = AudioFx.device; val seen = "sg_phone_$name"
        if (prefs.getBoolean(seen, false)) return
        viewModelScope.launch {
            val e = withContext(Dispatchers.Default) { runCatching { Tone.guess(Tone.phones(app), name) }.getOrNull() }
            if (e == null) { prefs.edit().putBoolean(seen, true).apply(); return@launch } // 모르는 이어폰은 다시 찾지 않아요
            if (AudioFx.device == name && Tone.phone == null && Suggest.earphone(this@MainViewModel, prefs, e)) prefs.edit().putBoolean(seen, true).apply()
        }
    }

    /** 나눠 둔 곡의 제목을 모르면(예전에 만든 곡) 목록과 기록에서 찾아 채우기 */
    fun nameStems() {
        val miss = Stems.ready.keys.filter { it !in Stems.info }; if (miss.isEmpty()) return
        val known = playlists.flatMap { it.tracks } + Stats.snapshot(prefs).tracks.map { Track(it.url, it.title, it.artist, it.thumb, 0L) }
        for (id in miss) known.firstOrNull { videoIdOf(it.url) == id }?.let { Stems.know(id, it) }
    }

    /** 지금 곡을 AI로 나누기. 받을 게 있으면 데이터에서는 한 번 물어봐요 */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun splitNow(full: Boolean) {
        val app = getApplication<Application>()
        val u = playingUrl; if (videoIdOf(u) == null) { toast("이 곡은 나눌 수 없어요"); return }
        val t = Track(u, nowTitle, nowArtist, nowArt, 0L)
        val go = { DataGuard.allow(t); Stems.request(app, t, full) }
        if (Stems.modelsReady(app, full) && DataGuard.isSaved(app, u)) Stems.request(app, t, full)
        else spend("AI 모델${Stems.modelMb(app, full).let { if (it > 0) " ${it}MB" else "" }}과 노래를 받아요", go)
    }

    private fun spend(what: String, run: () -> Unit) {
        if (DataGuard.noNet) toast("인터넷에 연결되어 있지 않아요") else if (DataGuard.saving) ask("데이터예요. $what", "계속", {}, run) else run()
    }

    var suggestOn by mutableStateOf(prefs.getBoolean("suggest", true))
        private set
    fun updateSuggest(v: Boolean) {
        suggestOn = v; putBool("suggest", v)
        // 다시 켜면 지나쳤던 물음도 처음부터
        if (v) prefs.edit().apply { listOf("intro", "loop", "skip", "timer").forEach { remove("sg_no_$it") } }.apply()
    }
    /** 사용자가 재생 바를 옮겼을 때 */
    fun userSeek(ms: Long) {
        val from = livePosition()
        seek(ms)
        Suggest.seeked(this, prefs, playingUrl, from, ms)
    }
    fun checkNight() = Suggest.night(this, prefs)
    fun timerUsed(minutes: Int) = Suggest.timerUsed(prefs, minutes)

    // ================= 재생 상태 =================
    var currentIndex by mutableIntStateOf(-1)
        private set
    var playingPid by mutableStateOf("")
        private set
    var playingUrl by mutableStateOf("")
        private set
    var nowTitle by mutableStateOf("")
        private set
    var nowArtist by mutableStateOf("")
        private set
    var nowArt by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_ALL)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    /** positionMs를 읽은 시각 (화면에서 진행 위치를 매 프레임 부드럽게 계산하는 데 씀) */
    var positionAt by mutableLongStateOf(0L)
        private set
    var speed by mutableFloatStateOf(prefs.getFloat("speed", 1f))
        private set
    var queue by mutableStateOf<List<QueueEntry>>(emptyList())
        private set
    var artColor by mutableStateOf<Color?>(null)
        private set
    /** 커버에서 뽑은 색 3가지 (배경 그라데이션용) */
    var artColors by mutableStateOf<List<Color>>(emptyList())
        private set
    /**
     * 배경에 쓸 색
     * - '앨범 아트 색 따라가기'가 켜져 있으면 (흑백 테마여도) 커버 색
     * - 꺼져 있으면: 흑백 테마는 회색 안개, 그 외는 테마 기본색
     */
    val bgColors: List<Color>
        get() {
            val mono = ACCENTS.getOrNull(accent)?.second == MONO
            val gray = listOf(Color(0xFF8C8C8C), Color(0xFF3A3A3A), Color(0xFFCFCFCF))
            return when {
                useArtColor && artColors.isNotEmpty() && !(dynamicColor && !mono) -> artColors
                mono -> gray
                else -> emptyList()
            }
        }
    var favUrls by mutableStateOf<Set<String>>(emptySet())
        private set
    var recent by mutableStateOf(Store.loadRecent(prefs))
        private set

    // ================= 저장 공간 =================
    var cachedUrls by mutableStateOf<Set<String>>(emptySet())
        private set
    var pinnedUrls by mutableStateOf<Set<String>>(emptySet())
        private set
    var cacheBytes by mutableLongStateOf(0L)
        private set
    var pinnedBytes by mutableLongStateOf(0L)
        private set

    // ================= 네트워크 =================
    var online by mutableStateOf(true)
        private set
    private val cm = app.getSystemService(ConnectivityManager::class.java)
    private val netCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            viewModelScope.launch {
                online = true
                if (favSavePending) { kotlinx.coroutines.delay(3000); maybeSaveFavs() }
            }
        }

        override fun onLost(network: Network) {
            viewModelScope.launch { online = checkOnline() }
        }
    }

    // ================= 소리 / 순서 설정 =================
    var smartShuffle by mutableStateOf(prefs.getBoolean("smart_shuffle", true))
        private set
    var lockLyrics by mutableStateOf(prefs.getBoolean("lock_lyrics", false))
        private set
    fun updateSmartShuffle(v: Boolean) { smartShuffle = v; putBool("smart_shuffle", v) }
    fun updateLockLyrics(v: Boolean) { lockLyrics = v; putBool("lock_lyrics", v); if (v) loadLyrics() }

    fun updatePitch(semis: Int) {
        SoundFx.updatePitch(semis)
        controller?.setPlaybackParameters(PlaybackParameters(speed, SoundFx.pitchFactor))
    }

    /** 지금 위치를 이 곡의 시작 지점으로 (긴 전주 건너뛰기) */
    fun setStartHere() {
        if (playingUrl.isEmpty()) return
        val pos = controller?.currentPosition ?: positionMs
        SongPrefs.setStart(playingUrl, pos)
        toast("다음부터 ${fmtTime(pos)}부터 재생해요")
    }

    fun clearStart() {
        SongPrefs.setStart(playingUrl, 0L)
        toast("시작 지점을 지웠어요")
    }

    // ================= 조건 목록 =================
    var rules by mutableStateOf(SmartRule.load(prefs))
        private set

    fun saveRule(r: SmartRule) {
        val n = r.copy(id = r.id.ifEmpty { Store.newId() }, name = r.name.trim().ifBlank { "조건 목록" })
        rules = if (rules.any { it.id == n.id }) rules.map { if (it.id == n.id) n else it } else rules + n
        SmartRule.save(prefs, rules)
        refreshAutoLists()
    }

    fun deleteRule(id: String) {
        rules = rules.filterNot { it.id == id }
        SmartRule.save(prefs, rules)
        refreshAutoLists()
    }

    fun countRule(r: SmartRule): Int {
        val all = playlists.flatMap { it.tracks }.distinctBy { it.url }
        return r.pick(all, statsSnapshot().tracks.associateBy { it.url }, favUrls, System.currentTimeMillis()).size
    }

    // ================= 듣기 편하게 =================
    /** 다시 안 듣기: 목록에는 남지만 저절로 나오거나 '다음'을 누를 때 건너뛰어요 */
    fun block(t: Track, on: Boolean) {
        Blocked.set(prefs, t, on)
        toast(if (on) "이제 이 곡은 건너뛰어요" else "다시 들을 수 있어요") { Blocked.set(prefs, t, !on) }
        if (on && playingUrl == t.url) next()
    }

    var skipSilence by mutableStateOf(prefs.getBoolean("skip_silence", false))
        private set
    fun updateSkipSilence(v: Boolean) { skipSilence = v; putBool("skip_silence", v); PlayerHolder.player?.skipSilenceEnabled = v }
    var earBreak by mutableStateOf(prefs.getBoolean("ear_break", false))
        private set
    fun updateEarBreak(v: Boolean) { earBreak = v; putBool("ear_break", v) }

    // ================= 신곡 알림 =================
    var releaseAlert by mutableStateOf(prefs.getBoolean("release_alert", true))
        private set
    fun updateReleaseAlert(v: Boolean) { releaseAlert = v; putBool("release_alert", v); NewReleases.schedule(getApplication(), v) }

    /** 홈에서 끌어서 순서 바꾸기: id를 target 자리로. '좋아요'는 늘 맨 앞 */
    fun movePlaylist(id: String, target: String) {
        if (id == target || id == FAV_ID || target == FAV_ID) return
        val l = playlists.toMutableList()
        val from = l.indexOfFirst { it.id == id }
        val to = l.indexOfFirst { it.id == target }
        if (from < 0 || to < 0) return
        l.add(to, l.removeAt(from))
        updatePlaylists(l)
    }

    // ================= 자동 플레이리스트 =================
    fun refreshAutoLists() {
        viewModelScope.launch {
            val snap = withContext(Dispatchers.IO) { Stats.snapshot(prefs) }
            val lib = playlists.filter { it.id != FAV_ID }.flatMap { it.tracks }.distinctBy { it.url }
            val libByUrl = lib.associateBy { it.url }
            fun trackOf(s: Stats.TrackStat) = libByUrl[s.url] ?: Track(s.url, s.title, s.artist, s.thumb, 0L)
            val now = System.currentTimeMillis()
            val top = snap.tracks.filter { it.count >= 2 }.sortedByDescending { it.count }.take(50).map(::trackOf)
            val statByUrl = snap.tracks.associateBy { it.url }
            val old = lib.filter { t -> statByUrl[t.url]?.let { now - it.last > 21L * 86_400_000L } ?: false }
                .sortedBy { statByUrl[it.url]?.last ?: 0L }.take(50)
            val fresh = lib.filter { now - SongPrefs.addedTime(it.url) < 14L * 86_400_000L }
                .sortedByDescending { SongPrefs.addedTime(it.url) }.take(50)
            val lately = recent.map { it.track }.distinctBy { it.url }
            val favs = playlists.firstOrNull { it.id == FAV_ID }?.tracks.orEmpty()
            val all = (lib + favs).distinctBy { it.url }
            val favSet = favs.map { it.url }.toSet()
            val byUrl = all.associateBy { it.url }
            val rel = NewReleases.load(prefs)
            val ruled = rules.map { r -> Playlist(AUTO_RULE + r.id, r.name.ifBlank { "조건 목록" }, "", r.pick(all, statByUrl, favSet, now)) }
            autoLists = ruled + listOfNotNull(
                Playlist(AUTO_RELEASE, "새로 나온 노래", "", rel).takeIf { rel.isNotEmpty() },
                Playlist(AUTO_RECENT, "최근 들은 곡", "", lately).takeIf { lately.size >= 3 },
                Playlist(AUTO_TOP, "많이 들은 곡", "", top).takeIf { top.size >= 3 },
                Playlist(AUTO_NEW, "새로 들어온 곡", "", fresh).takeIf { fresh.isNotEmpty() },
                Playlist(AUTO_OLD, "한동안 안 들은 곡", "", old).takeIf { old.size >= 3 }
            )
        }
    }

    fun setCover(id: String, cover: String) {
        updatePlaylists(playlists.map { if (it.id == id) it.copy(cover = cover) else it })
    }

    /** 갤러리에서 고른 사진을 커버로 (작게 줄여서 앱 안에 복사) */
    fun setCoverImage(id: String, uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val src = app.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } ?: return@runCatching null
                    val side = minOf(src.width, src.height)
                    val sq = android.graphics.Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
                    val small = android.graphics.Bitmap.createScaledBitmap(sq, 600, 600, true)
                    val dir = java.io.File(app.filesDir, "covers").apply { mkdirs() }
                    val f = java.io.File(dir, "$id-${System.currentTimeMillis()}.jpg")
                    f.outputStream().use { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
                    f.absolutePath
                }.getOrNull()
            }
            if (path != null) { setCover(id, "img:$path"); toast("커버를 바꿨어요") } else toast("사진을 불러오지 못했어요")
        }
    }

    /** 검색 창을 열어 달라고 화면에 알리기 */
    fun requestSearchSheet() { openSearchRequest++ }

    fun saveTracksAsPlaylist(name: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        updatePlaylists(playlists + Playlist(Store.newId(), name, "", tracks))
        toast("'$name'을(를) 내 플레이리스트로 저장했어요")
    }

    /** 지금 대기열을 그대로 새 플레이리스트로 */
    fun saveQueueAsPlaylist(name: String) {
        val tracks = queue.map { e ->
            val u = urlOf(e.mediaId)
            findTrack(u) ?: Track(u, e.title, e.artist, e.art, 0L)
        }.distinctBy { it.url }
        if (tracks.isEmpty()) { toast("대기열이 비어 있어요"); return }
        updatePlaylists(playlists + Playlist(Store.newId(), name.ifBlank { "대기열" }, "", tracks))
        toast("'${name.ifBlank { "대기열" }}' 플레이리스트로 저장했어요 (${tracks.size}곡)")
    }

    // ================= 설정 =================
    var themeMode by mutableIntStateOf(prefs.getInt("theme_mode", 0)) // 0 시스템 1 라이트 2 다크 3 시간 예약
        private set
    var nightStart by mutableIntStateOf(prefs.getInt("night_start", 21))
        private set
    var nightEnd by mutableIntStateOf(prefs.getInt("night_end", 7))
        private set
    var accent by mutableIntStateOf(prefs.getInt("accent", 0))
        private set
    var dynamicColor by mutableStateOf(prefs.getBoolean("dynamic", false))
        private set
    var glass by mutableStateOf(prefs.getBoolean("glass", true))
        private set
    var useArtColor by mutableStateOf(prefs.getBoolean("art_color", true))
        private set
    var haptics by mutableStateOf(prefs.getBoolean("haptics", true))
        private set
    var fontScale by mutableFloatStateOf(prefs.getFloat("font_scale", 1f))
        private set
    var resumeEnabled by mutableStateOf(prefs.getBoolean("resume", true))
        private set
    var prefetch by mutableStateOf(prefs.getBoolean("prefetch", true))
        private set
    var prefetchWifi by mutableStateOf(prefs.getBoolean("prefetch_wifi", false))
        private set
    var cacheMb by mutableIntStateOf(prefs.getInt("cache_mb", CacheProvider.DEFAULT_MB))
        private set
    var onboarded by mutableStateOf(prefs.getBoolean("onboarded", false))
        private set
    var lowQuality by mutableStateOf(prefs.getBoolean("low_quality", false))
        private set
    var skipOfftopic by mutableStateOf(prefs.getBoolean("skip_offtopic", true))
        private set
    var fadeMs by mutableIntStateOf(prefs.getInt("fade_ms", 0))
        private set
    var autoPlayConnect by mutableStateOf(prefs.getBoolean("auto_play_connect", false))
        private set
    var checkUpdates by mutableStateOf(prefs.getBoolean("check_updates", true))
        private set
    var alarmOn by mutableStateOf(prefs.getBoolean("alarm_on", false))
        private set
    var alarmHour by mutableIntStateOf(prefs.getInt("alarm_h", 7))
        private set
    var alarmMinute by mutableIntStateOf(prefs.getInt("alarm_m", 0))
        private set
    var alarmPid by mutableStateOf(prefs.getString("alarm_pid", "") ?: "")
        private set
    var longResume by mutableStateOf(prefs.getBoolean("long_resume", true))
        private set
    var autoplayRelated by mutableStateOf(prefs.getBoolean("autoplay_related", true))
    var cleanTitles by mutableStateOf(prefs.getBoolean("clean_titles", true).also { TitleClean.on = it })
        private set
    /** 곡 정보 시트 내용 (null = 불러오는 중) */
    var info by mutableStateOf<TrackInfo?>(null)
        private set
    var infoError by mutableStateOf<String?>(null)
        private set
    /** 바로가기(앱 아이콘 길게 누르기)로 검색 화면을 열어달라는 요청 */
    var openSearchRequest by mutableIntStateOf(0)
        private set
    private var pendingShortcut: String? = null

    // ================= 가사 / 검색 / 새 곡 =================
    var lyrics by mutableStateOf<LyricsState>(LyricsState.Idle)
        private set
    private var lyricsUrl = ""
    var searchResults by mutableStateOf<List<Track>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var lastQuery by mutableStateOf("")
        private set
    /** 이번에 열었을 때 새로 생긴 곡 */
    var newUrls by mutableStateOf<Set<String>>(emptySet())
        private set
    val tags: List<String> get() = playlists.map { it.tag }.filter { it.isNotBlank() }.distinct()

    private var controller: MediaController? = null
    private var colorJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player, events)
    }

    init {
        SongPrefs.init(app)
        SoundFx.load(app)
        if (!prefs.getBoolean("added_seeded", false)) {
            SongPrefs.seedOld(playlists.flatMap { it.tracks }.map { it.url })
            prefs.edit().putBoolean("added_seeded", true).apply()
        }
        favUrls = playlists.firstOrNull { it.id == FAV_ID }?.tracks?.map { it.url }?.toSet() ?: emptySet()
        if (playlists.none { it.id == selectedId }) {
            selectedId = (playlists.firstOrNull { it.id != FAV_ID } ?: playlists.first()).id
        }
        persist()

        online = checkOnline()
        runCatching { cm?.registerDefaultNetworkCallback(netCb) }

        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            if (c.mediaItemCount == 0) {
                if (speed != 1f || SoundFx.pitchSemis != 0) c.setPlaybackParameters(PlaybackParameters(speed, SoundFx.pitchFactor))
                if (resumeEnabled) restoreSession(c)
            }
            sync(c, null)
            pendingShortcut?.let { k ->
                pendingShortcut = null
                runShortcut(k)
            }
        }, ContextCompat.getMainExecutor(app))

        viewModelScope.launch { PlaybackEvents.messages.collect { toast(it) } }
        viewModelScope.launch {
            PlaybackEvents.skipped.collect { (why, at) -> ask(why, "데이터로 듣기", {}) { DataGuard.usePass(true); controller?.run { if (at in 0 until mediaItemCount) seekTo(at, 0L); prepare(); play() } } }
        }
        viewModelScope.launch {
            PlaybackEvents.favChangedByService.collect {
                playlists = withFav(Store.load(prefs))
                favUrls = playlists.first { it.id == FAV_ID }.tracks.map { it.url }.toSet()
            }
        }
        if (alarmOn) runCatching { AlarmScheduler.schedule(app) }
        viewModelScope.launch {
            androidx.compose.runtime.snapshotFlow { DataGuard.savedOnlyUi }.collect { if (!it) { kotlinx.coroutines.delay(4000); runSaves(); checkNewVersion() } }
        }

        if (online && !DataGuard.savedOnly) {
            if (checkUpdates) checkAllPlaylists()
            else current?.let { if (it.url.isNotBlank()) refreshPlaylist(it.id, quiet = true) }
        }
    }

    /** 앱을 열 때 유튜브 플레이리스트들을 확인해서 새 곡을 알려줘요 */
    private fun checkAllPlaylists() {
        viewModelScope.launch {
            val msgs = mutableListOf<String>()
            val added = mutableSetOf<String>()
            for (p in playlists.filter { it.url.isNotBlank() }) {
                try {
                    val (_, list) = withContext(Dispatchers.IO) { YtRepo.loadPlaylist(p.url) }
                    val old = playlists.firstOrNull { it.id == p.id }?.tracks?.map { it.url }?.toSet() ?: continue
                    val hid = playlists.firstOrNull { it.id == p.id }?.hidden.orEmpty()
                    val fresh = list.filter { it.url !in old && it.url !in hid }
                    if (old.isNotEmpty() && fresh.isNotEmpty()) {
                        msgs += "'${p.name}' ${fresh.size}곡"
                        added += fresh.map { it.url }
                    }
                    takeRemote(p.id, list)
                } catch (e: Exception) {
                    // 조용히 넘어감 (오프라인 등)
                }
            }
            if (added.isNotEmpty()) {
                newUrls = newUrls + added
                toast("새 곡이 추가됐어요: " + msgs.joinToString(", "))
            }
        }
    }

    // ================= 가사 =================
    fun loadLyrics() {
        val url = playingUrl
        if (url.isEmpty() || url == lyricsUrl) return
        lyricsUrl = url
        lyrics = LyricsState.Loading
        val t = findTrack(url)
        val title = t?.title ?: nowTitle
        val artist = t?.artist ?: nowArtist
        val dur = t?.durationSec ?: (durationMs / 1000)
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Lyrics.fetch(url, title, artist, dur) }
            if (lyricsUrl == url) lyrics = r
            if (r is LyricsState.Synced) { LyricsBridge.url = url; LyricsBridge.lines = r.lines }
        }
    }

    // ================= 검색 =================
    /** 최근 찾은 말 (찾기 탭에 칩으로) */
    var recentQueries by mutableStateOf((prefs.getString("recent_q", "") ?: "").split("\n").filter { it.isNotBlank() })
    fun clearQueries() { recentQueries = emptyList(); prefs.edit().remove("recent_q").apply() }
    fun clearSearch() { searchJob?.cancel(); searching = false; suggestions = emptyList(); searchItems = emptyList(); lyricHits = emptyList(); searchResults = emptyList(); searchError = null; lastQuery = "" }

    /** 가사 한 줄로 찾기: 들어 본 곡의 저장된 가사 → 유튜브 */
    var lyricHits by mutableStateOf<List<Track>>(emptyList())
        private set

    fun searchByLyric(line: String) {
        search("$line 가사")
        viewModelScope.launch {
            lyricHits = withContext(Dispatchers.IO) {
                val ids = Lyrics.find(line)
                if (ids.isEmpty()) emptyList() else (playlists.flatMap { it.tracks } + Stats.snapshot(prefs).tracks.map { Track(it.url, it.title, it.artist, it.thumb, 0L) })
                    .distinctBy { it.url }.filter { videoIdOf(it.url) in ids }.take(10)
            }
        }
    }

    /** 무엇을 찾을지: 노래 · 가수 · 앨범 · 뮤비·커버, null 이면 유튜브 전체 */
    var find by mutableStateOf<Ytm.Find?>(Ytm.Find.SONG)
        private set
    var searchItems by mutableStateOf<List<Ytm.Item>>(emptyList())
        private set
    var suggestions by mutableStateOf<List<String>>(emptyList())
        private set
    private var searchJob: kotlinx.coroutines.Job? = null
    private var suggestJob: kotlinx.coroutines.Job? = null

    fun suggest(q: String) {
        suggestJob?.cancel()
        if (q.isBlank() || !online || extractUrl(q) != null) { suggestions = emptyList(); return }
        suggestJob = viewModelScope.launch {
            kotlinx.coroutines.delay(180)
            suggestions = runCatching { withContext(Dispatchers.IO) { Ytm.suggest(q) } }.getOrDefault(emptyList()).take(7)
        }
    }

    fun findAs(f: Ytm.Find?) { find = f; if (lastQuery.isNotEmpty()) search(lastQuery, f) }

    fun search(q: String, kind: Ytm.Find? = find) {
        lyricHits = emptyList()
        suggestJob?.cancel()
        suggestions = emptyList()
        val query = q.trim()
        if (query.isEmpty()) return
        find = kind
        lastQuery = query
        recentQueries = (listOf(query) + recentQueries.filterNot { it.equals(query, ignoreCase = true) }).take(10)
        prefs.edit().putString("recent_q", recentQueries.joinToString("\n")).apply()
        searching = true
        searchError = null
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            try {
                val r = withContext(Dispatchers.IO) { if (kind == null) null else Ytm.search(query, kind) }
                    ?: withContext(Dispatchers.IO) { YtRepo.search(query) }.map { Ytm.Item(Ytm.Kind.SONG, it.url, it.title, it.artist, it.thumb, it) }
                searchItems = r
                searchResults = r.mapNotNull { it.track }
                if (r.isEmpty()) searchError = "'$query' 결과가 없어요"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                searchError = friendlyError(e)
            }
            searching = false
        }
    }

    // ================= 음악 앱 홈 (6.0) =================
    var homeSongs by mutableStateOf<List<Track>>(emptyList())
        private set
    /** homeSongs 가 들은 기록으로 고른 곡이면 true, 누구에게나 같은 추천이면 false */
    var homeMine by mutableStateOf(false)
        private set
    var homeChart by mutableStateOf<List<Track>>(emptyList())
        private set
    var homeNew by mutableStateOf<List<Ytm.Item>>(emptyList())
        private set
    var homeShelves by mutableStateOf<List<Ytm.Shelf>>(emptyList())
        private set
    var homeBusy by mutableStateOf(false)
        private set
    /** 홈을 못 불러온 까닭 (화면에 그대로 보여줘요) */
    var homeWhy by mutableStateOf("")
        private set
    private var homeAt = 0L

    private fun tracksJson(l: List<Track>) = org.json.JSONArray().apply { l.forEach { put(Store.trackToJson(it)) } }

    /** 저장해 둔 홈을 먼저 보여주고, 3시간이 지났으면 새로 불러와요 */
    fun loadHome(force: Boolean = false) {
        viewModelScope.launch { loadMixes() }
        if (homeAt == 0L && homeSongs.isEmpty()) runCatching {
            val o = org.json.JSONObject(prefs.getString("home_cache", null) ?: return@runCatching)
            homeSongs = Store.parseTracks(o.getJSONArray("songs")); homeMine = o.optBoolean("mine")
            homeChart = Store.parseTracks(o.getJSONArray("chart"))
            homeNew = Ytm.Item.list(o.getJSONArray("new").toString())
            homeShelves = o.getJSONArray("shelves").let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Ytm.Shelf(it.getString("t"), Ytm.Item.list(it.getJSONArray("l").toString())) } } }
            homeAt = o.getLong("at")
        }
        if (homeBusy || !online || (!force && DataGuard.savedOnly) || (!force && System.currentTimeMillis() - homeAt < 3 * 3600_000L)) return
        homeBusy = true
        viewModelScope.launch {
            // 묶음마다 따로 불러서, 하나가 안 돼도 나머지는 보여요
            val why = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
            fun <T> got(r: Result<List<T>>): List<T> = r.getOrElse { why += it.message ?: it.javaClass.simpleName; emptyList() }
            val feed = async(Dispatchers.IO) { got(runCatching { Ytm.home() }) }
            val chart = async(Dispatchers.IO) { got(runCatching { Ytm.chart() }) }
            val fresh = async(Dispatchers.IO) { got(runCatching { Ytm.newAlbums() }) }
            val picked = taste
            val mine = async(Dispatchers.IO) { runCatching { forYou() }.getOrDefault(emptyList()) }
            val my = mine.await().filterNot { Blocked.has(it.url) || Blocked.hasArtist(it.artist) }
            val shelves = feed.await()
            val songs = my.ifEmpty { shelves.firstOrNull { s -> s.items.all { it.track != null } }?.items?.mapNotNull { it.track }.orEmpty() }
            // 그사이 장르를 바꿨으면 새로 고른 쪽을 그대로 둬요
            if (songs.isNotEmpty() && picked == taste && !tasteBusy) { homeSongs = songs; homeMine = my.isNotEmpty() }
            chart.await().take(40).let { if (it.isNotEmpty()) homeChart = it }
            fresh.await().let { if (it.isNotEmpty()) homeNew = it }
            shelves.filter { s -> s.items.all { it.kind == Ytm.Kind.LIST } }.take(3).let { if (it.isNotEmpty()) homeShelves = it }
            if (songs.isNotEmpty() || homeChart.isNotEmpty()) {
                homeAt = System.currentTimeMillis()
                saveHome(homeAt)
            }
            homeWhy = why.firstOrNull() ?: "받은 내용이 비어 있어요"
            homeBusy = false
        }
    }

    /** 요즘 자주 들은 곡 셋에서 이어지는 라디오를 번갈아 섞어요 */
    // ----- 관심 장르 -----
    var taste by mutableStateOf(Taste.chosen(prefs))
        private set
    /** 한 번이라도 고르는 창에서 정했는지 (안 정했으면 홈에서 한 줄로 알려줘요) */
    var tasteAsked by mutableStateOf(prefs.contains("taste"))
        private set
    /** 새 장르로 다시 고르는 중 */
    var tasteBusy by mutableStateOf(false)
        private set
    private var tasteJob: Job? = null

    fun saveTaste(l: List<String>) {
        val same = tasteAsked && l.toSet() == taste.toSet()
        taste = l; tasteAsked = true
        prefs.edit().putString("taste", org.json.JSONArray(l).toString()).apply()
        if (same) return
        shorts = emptyList(); shortsSeen.clear()
        if (DataGuard.savedOnly) { homeAt = 0L; saveHome(0L) } // 지금 안 받으면 와이파이에서 저절로
        refreshForMe()
    }

    /** '나를 위한 곡'만 새로 */
    fun refreshForMe() = spend("새로 고르는 데 5MB쯤 써요") { pickForMe() }
    private fun pickForMe() {
        tasteJob?.cancel()
        tasteBusy = true
        tasteJob = viewModelScope.launch {
            val my = withContext(Dispatchers.IO) { runCatching { forYou() }.getOrDefault(emptyList()) }.filterNot { Blocked.has(it.url) || Blocked.hasArtist(it.artist) }
            if (my.isEmpty()) toast("추천을 불러오지 못했어요. 잠시 뒤에 다시 해 주세요") else { homeSongs = my; homeMine = true; saveHome(homeAt) }
            tasteBusy = false
        }
    }

    /** 고른 장르 추천 셋에 들은 기록 추천 하나 비율로 */
    private suspend fun forYou(n: Int = 28): List<Track> = kotlinx.coroutines.coroutineScope {
        val kinds = Taste.ALL.filter { it.name in taste }.shuffled()
        val heard = async(Dispatchers.IO) { runCatching { forMe() }.getOrDefault(emptyList()) }
        if (kinds.isEmpty()) return@coroutineScope heard.await()
        // 많이 골랐으면 이번에는 여섯 장르만 (다음에는 다른 장르)
        val pools = kinds.take(6).map { k -> async(Dispatchers.IO) { runCatching { Taste.pool(k) }.getOrNull() } }.awaitAll().filterNotNull().filter { it.songs.isNotEmpty() }
        val love = HashMap<String, Long>()
        Stats.snapshot(prefs).tracks.forEach { love.merge(TitleClean.artist(it.artist).lowercase(), it.ms, Long::plus) }
        val mine = playlists.flatMap { it.tracks }.map { it.url }.toSet()
        val shown = prefs.getString("taste_shown", "").orEmpty().split(' ').filter { it.isNotEmpty() }
        var l = Taste.pick(pools, n * 3 / 4, love, mine + shown)
        if (l.size < n / 2) l = Taste.pick(pools, n * 3 / 4, love, mine) // 다 보여줬으면 처음부터 다시
        prefs.edit().putString("taste_shown", (l.map { it.url } + shown).distinct().take(300).joinToString(" ")).apply()
        val h = heard.await().filter { a -> l.none { it.url == a.url } && a.url !in mine }.iterator()
        val out = ArrayList<Track>()
        l.forEachIndexed { i, t -> out += t; if (i % 3 == 2 && h.hasNext()) out += h.next() }
        if (out.isEmpty()) heard.await() else out
    }

    /** 저장된 곡 (데이터·오프라인일 때 홈 맨 위에) */
    var savedSongs by mutableStateOf<List<Track>>(emptyList())
        private set
    var savedReady by mutableStateOf(false)
        private set
    fun loadSaved() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val l = withContext(Dispatchers.IO) { playlists.flatMap { it.tracks }.distinctBy { it.url }.filter { DataGuard.isSaved(app, it.url) && !Blocked.has(it.url) && !Blocked.hasArtist(it.artist) } }
            // 이미 떠 있으면 순서를 흔들지 않아요
            if (l.map { it.url }.toSet() != savedSongs.map { it.url }.toSet()) savedSongs = l.shuffled()
            savedReady = true
        }
    }

    private fun saveHome(at: Long) {
        val o = org.json.JSONObject().put("at", at).put("mine", homeMine).put("songs", tracksJson(homeSongs)).put("chart", tracksJson(homeChart)).put("new", org.json.JSONArray(Ytm.Item.save(homeNew)))
            .put("shelves", org.json.JSONArray().apply { homeShelves.forEach { put(org.json.JSONObject().put("t", it.title).put("l", org.json.JSONArray(Ytm.Item.save(it.items)))) } })
        prefs.edit().putString("home_cache", o.toString()).apply()
    }

    private fun forMe(): List<Track> {
        val now = System.currentTimeMillis()
        val heard = Stats.snapshot(prefs).tracks.filter { videoIdOf(it.url) != null }
        val seeds = (heard.filter { now - it.last < 45 * 86_400_000L }.sortedByDescending { it.count }.take(12).ifEmpty { heard.sortedByDescending { it.count }.take(12) }.map { it.url }
            .ifEmpty { playlists.flatMap { it.tracks }.map { it.url } }).shuffled().take(3)
        val rows = seeds.map { u -> runCatching { Ytm.radio(videoIdOf(u)!!) }.getOrDefault(emptyList()) }
        return (0 until 12).flatMap { i -> rows.mapNotNull { it.getOrNull(i) } }.distinctBy { it.url }.take(24)
    }

    /** 홈·가수·앨범 화면의 곡 묶음을 통째로 재생 */
    fun playShelf(list: List<Track>, id: String, name: String, index: Int, shuffle: Boolean = false) {
        val c = controller ?: return
        if (index !in list.indices) return
        rememberQueue("yt:$id", name, list)
        rememberPage(id)
        c.shuffleModeEnabled = false
        playList(list, "yt:$id", index)
        if (shuffle) c.shuffleModeEnabled = true
    }

    /** 가수 재생: 인기곡 뒤로 그 가수에서 이어지는 라디오 */
    fun playArtist(p: Ytm.Page, shuffle: Boolean = false) {
        val list = if (shuffle) p.tracks.shuffled() else p.tracks
        if (!pages.containsKey(p.id)) pages[p.id] = p
        playShelf(list, p.id, p.title, 0)
        prefs.edit().putBoolean("radio_force", true).apply()
    }

    /** 플레이리스트가 아닌 묶음도 앱을 다시 열면 이어 듣게 */
    var queueName by mutableStateOf(prefs.getString("rq_name", "") ?: "")
        private set
    private fun rememberQueue(pid: String, name: String, list: List<Track>) {
        queueName = name
        prefs.edit().putString("rq_pid", pid).putString("rq_name", name).putString("rq_tracks", tracksJson(list.take(300)).toString()).apply()
    }

    // ----- 가수·앨범 화면 -----
    val pages = androidx.compose.runtime.mutableStateMapOf<String, Ytm.Page>()
    val pageErrors = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private val pageLoading = HashSet<String>()

    /** id = 유튜브 뮤직 id, 또는 "artist:이름" */
    fun loadPage(id: String, force: Boolean = false) {
        if ((!force && pages.containsKey(id)) || !pageLoading.add(id)) return
        pageErrors.remove(id)
        viewModelScope.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    // "genre:값:이름", "mix:영상:이름"
                    if (id.startsWith("genre:")) return@withContext id.split(":", limit = 3).let { Ytm.genre(it[1], it[2]) }
                    if (id.startsWith("ver:")) return@withContext id.split(":", limit = 4).let { Ytm.versions(it[1], it[3], it[2]) }
                    if (id.startsWith("mix:")) return@withContext id.split(":", limit = 3).let { Ytm.mixPage(it[1], it[2]) }
                    val real = if (id.startsWith("artist:")) Ytm.artistId(id.removePrefix("artist:")) ?: throw java.io.IOException("이 가수를 찾지 못했어요") else id
                    Ytm.page(real)
                }
                if (pages.size > 40) pages.clear()
                if (p.title.isBlank()) pageErrors[id] = "내용이 비어 있어요" else pages[id] = p
            } catch (e: Exception) {
                pageErrors[id] = if (!online) "인터넷에 연결되어 있지 않아요" else e.message ?: "잠시 뒤에 다시 해 주세요"
            }
            pageLoading.remove(id)
        }
    }

    // ----- 나만의 믹스 · 다시 듣기 · 장르 -----
    var homeMixes by mutableStateOf<List<Ytm.Item>>(emptyList())
        private set

    /** 자주 들은 가수마다 믹스 하나씩 (여섯 개까지) */
    private suspend fun loadMixes() {
        val lib = playlists.flatMap { it.tracks }.distinctBy { it.url }
        homeMixes = withContext(Dispatchers.IO) {
            val heard = Stats.snapshot(prefs).tracks.filter { videoIdOf(it.url) != null && it.artist.isNotBlank() }.groupBy { TitleClean.artist(it.artist) }
                .entries.sortedByDescending { e -> e.value.sumOf { it.ms } }.map { (n, l) -> l.maxBy { it.ms }.let { Triple(n, it.url, it.thumb) } }
            // 들은 기록이 적으면 내 목록에 많은 가수로 채워요
            val mine = lib.filter { videoIdOf(it.url) != null && it.shownArtist.isNotBlank() }.groupBy { it.shownArtist }
                .entries.sortedByDescending { it.value.size }.take(12).map { (n, l) -> Triple(n, l.first().url, l.first().thumb) }
            (heard + mine).filter { it.first.isNotBlank() }.distinctBy { it.first.lowercase() }.take(6).map { (n, url, pic) ->
                Ytm.Item(Ytm.Kind.LIST, "mix:${videoIdOf(url)}:${n.replace(":", " ")}", "$n 믹스", "비슷한 노래까지", pic)
            }
        }
        // 처음에는 최근에 들은 가수로 채워 두고, 앨범이나 가수를 틀면 그게 앞에 와요
        if (again.isEmpty()) again = recent.map { it.track }.filter { it.shownArtist.isNotBlank() }.distinctBy { it.shownArtist.lowercase() }.take(8)
            .map { Ytm.Item(Ytm.Kind.ARTIST, "artist:${it.shownArtist}", it.shownArtist, "", it.thumb) }
    }

    /** 최근에 틀었던 앨범·가수·목록 */
    var again by mutableStateOf(Ytm.Item.list(prefs.getString("again", null)))
        private set
    private fun rememberPage(id: String) {
        val p = pages[id] ?: return
        val x = Ytm.Item(p.kind, id, p.title, p.artist.ifBlank { p.sub }, p.art)
        again = (listOf(x) + again.filterNot { it.id == id }).take(14)
        prefs.edit().putString("again", Ytm.Item.save(again)).apply()
    }

    /** 한 번 받으면 저장해 둬서 다음부터는 바로 떠요 */
    var genres by mutableStateOf(readGenres())
        private set
    var genreWhy by mutableStateOf<String?>(null)
        private set
    private var genreBusy = false

    private fun readGenres(): List<Pair<String, List<Ytm.Genre>>> = runCatching {
        val a = org.json.JSONArray(prefs.getString("genres", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> o.getString("t") to o.getJSONArray("l").let { l -> (0 until l.length()).map { k -> l.getJSONArray(k).let { Ytm.Genre(it.getString(0), it.getString(1)) } } } } }
    }.getOrDefault(emptyList())

    fun loadGenres() {
        if (genres.isNotEmpty() || genreBusy) return
        genreBusy = true
        genreWhy = null
        viewModelScope.launch {
            try {
                val g = withContext(Dispatchers.IO) { Ytm.genres() }
                if (g.isEmpty()) genreWhy = "받은 내용이 비어 있어요" else {
                    genres = g
                    val a = org.json.JSONArray()
                    g.forEach { (t, l) -> a.put(org.json.JSONObject().put("t", t).put("l", org.json.JSONArray().apply { l.forEach { put(org.json.JSONArray().put(it.name).put(it.params)) } })) }
                    prefs.edit().putString("genres", a.toString()).apply()
                }
            } catch (e: Exception) { genreWhy = if (!online) "인터넷에 연결되어 있지 않아요" else e.message ?: "잠시 뒤에 다시 해 주세요" }
            genreBusy = false
        }
    }

    /** 앨범을 내 목록으로 담고 바로 오프라인 저장 */
    fun saveOffline(p: Ytm.Page) {
        val have = playlists.firstOrNull { l -> l.name == p.title && l.tracks.map { it.url } == p.tracks.map { it.url } }
        val l = have ?: Playlist(Store.newId(), p.title, "", p.tracks).also { updatePlaylists(playlists + it) }
        startOffline(l.id)
        toast("'${p.title}'을(를) 보관함에 담고 저장하고 있어요")
    }

    // ----- 구독 · 담은 앨범 -----
    var follows by mutableStateOf(Ytm.Item.list(prefs.getString("follows", null)))
        private set
    var saved by mutableStateOf(Ytm.Item.list(prefs.getString("saved_items", null)))
        private set
    var followNew by mutableStateOf(Ytm.Item.list(prefs.getString("follow_new", null)))
        private set
    fun isFollowing(id: String) = follows.any { it.id == id }
    fun isSaved(id: String) = saved.any { it.id == id }

    fun toggleFollow(x: Ytm.Item) {
        val on = !isFollowing(x.id)
        val before = follows
        fun put(l: List<Ytm.Item>) {
            follows = l
            prefs.edit().putString("follows", Ytm.Item.save(l)).apply()
            // 홈의 '구독한 가수의 새 음악'도 바로 맞춰요
            viewModelScope.launch {
                runCatching { withContext(Dispatchers.IO) { NewReleases.checkFollows(getApplication()) } }
                followNew = Ytm.Item.list(prefs.getString("follow_new", null))
            }
        }
        put(if (on) listOf(x) + follows else follows.filterNot { it.id == x.id })
        if (on && !releaseAlert) updateReleaseAlert(true)
        if (on) toast("${x.title}을(를) 구독했어요. 새 음악이 나오면 알려줄게요") else toast("구독을 취소했어요") { put(before) }
    }

    fun toggleSaved(x: Ytm.Item) {
        val on = !isSaved(x.id)
        val before = saved
        fun put(l: List<Ytm.Item>) { saved = l; prefs.edit().putString("saved_items", Ytm.Item.save(l)).apply() }
        put(if (on) listOf(x) + saved else saved.filterNot { it.id == x.id })
        if (on) toast("보관함에 담았어요") else toast("보관함에서 뺐어요") { put(before) }
    }

    /** 내 목록에 있는 이 가수의 곡 */
    fun songsBy(name: String): List<Track> {
        val n = name.lowercase().substringBefore('(').trim()
        return if (n.length < 2) emptyList() else playlists.flatMap { it.tracks }.distinctBy { it.url }.filter { it.shownArtist.lowercase().contains(n) }.take(50)
    }

    // ----- 휴지통 · 옆판 -----
    fun clearTrash() = Trash.clear(prefs)
    fun restoreTrash(e: Trash.Entry) {
        Trash.remove(prefs, e)
        val now = playlists.firstOrNull { it.id == (if (e.pid.isEmpty()) e.list.id else e.pid) }
        if (e.pid.isNotEmpty() && now != null) {
            val add = e.list.tracks.filter { t -> now.tracks.none { it.url == t.url } }
            updatePlaylists(playlists.map { if (it.id == now.id) it.copy(tracks = it.tracks + add, added = if (it.url.isBlank()) it.added else (it.added + add).distinctBy { a -> a.url }, hidden = it.hidden - add.map { a -> a.url }.toSet()) else it })
            if (now.id == FAV_ID) PlaybackEvents.favChangedByUi.tryEmit(Unit)
        } else updatePlaylists(playlists + e.list.copy(id = if (now != null || e.pid.isNotEmpty()) Store.newId() else e.list.id))
        toast("되살렸어요")
    }
    var sideOpen by mutableStateOf(prefs.getBoolean("side_open", true))
        private set
    fun updateSideOpen(v: Boolean) { sideOpen = v; putBool("side_open", v) }

    /** 곡 목록을 통째로 대기열에 넣고 index부터 재생 */
    fun playList(list: List<Track>, pid: String, index: Int) {
        val c = controller ?: return
        if (list.isEmpty() || index !in list.indices) return
        DataGuard.allow(list[index])
        c.setMediaItems(list.map { it.toMediaItem(pid) }, index, 0L)
        c.prepare()
        c.play()
    }

    // ================= 섞어 듣기 / 태그 / 추천 / 통계 =================
    fun playMix(ids: Collection<String>) {
        val c = controller ?: return
        val items = playlists.filter { it.id in ids }
            .flatMap { p -> p.tracks.map { p.id to it } }
            .distinctBy { it.second.url }
            .shuffled()
        if (items.isEmpty()) return
        c.shuffleModeEnabled = false
        c.setMediaItems(items.map { (pid, t) -> t.toMediaItem(pid) }, 0, 0L)
        c.prepare()
        c.play()
        toast("${ids.size}개 플레이리스트, ${items.size}곡을 섞어서 재생해요")
    }

    fun updateTag(id: String, tag: String) {
        updatePlaylists(playlists.map { if (it.id == id) it.copy(tag = tag.trim()) else it })
    }

    data class Pick(val pid: String, val track: Track, val reason: String)

    /** 오늘의 추천: 하루 동안 같은 곡이 유지돼요 */
    fun todayPick(): Pick? {
        val snap = Stats.snapshot(prefs)
        val now = System.currentTimeMillis()
        val rnd = Random(now / 86_400_000L)
        val pool = playlists.flatMap { p -> p.tracks.map { p.id to it } }.distinctBy { it.second.url }
        if (pool.isEmpty()) return null
        val stat = snap.tracks.associateBy { it.url }
        val weekAgo = now - 7L * 86_400_000L
        val forgotten = pool.filter { (_, t) -> stat[t.url]?.let { it.last < weekAgo } == true }
        val loved = snap.tracks.sortedByDescending { it.count }.take(10)
            .mapNotNull { s -> pool.firstOrNull { it.second.url == s.url } }
        val choice = when (rnd.nextInt(3)) {
            0 -> forgotten.randomOrNull(rnd)?.let { Pick(it.first, it.second, "한동안 안 들은 곡") }
            1 -> loved.randomOrNull(rnd)?.let { Pick(it.first, it.second, "요즘 자주 듣는 곡") }
            else -> null
        }
        return choice ?: pool.random(rnd).let { Pick(it.first, it.second, "오늘의 랜덤 곡") }
    }

    fun statsSnapshot(): Stats.Snapshot = Stats.snapshot(prefs)

    fun clearStats() {
        Stats.clear(prefs)
        toast("청취 기록을 지웠어요")
    }

    // ================= 알람 =================
    fun updateAlarm(on: Boolean = alarmOn, h: Int = alarmHour, m: Int = alarmMinute, pid: String = alarmPid) {
        alarmOn = on
        alarmHour = (h + 24) % 24
        alarmMinute = (m + 60) % 60
        alarmPid = pid
        prefs.edit().putBoolean("alarm_on", on).putInt("alarm_h", alarmHour).putInt("alarm_m", alarmMinute)
            .putString("alarm_pid", pid).commit()
        val app = getApplication<Application>()
        val ok = AlarmScheduler.schedule(app)
        if (on && !ok) {
            toast("정확한 알람 권한을 허용해주세요")
            if (Build.VERSION.SDK_INT >= 31) {
                runCatching {
                    app.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + app.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
    }

    fun alarmLabel(): String {
        val t = AlarmScheduler.nextTrigger(alarmHour, alarmMinute)
        val today = Stats.dayKey(System.currentTimeMillis()) == Stats.dayKey(t)
        return "${if (today) "오늘" else "내일"} %02d:%02d".format(alarmHour, alarmMinute)
    }

    private fun withFav(list: List<Playlist>): List<Playlist> =
        if (list.any { it.id == FAV_ID }) list
        else listOf(Playlist(FAV_ID, "좋아요", "", emptyList())) + list

    private fun checkOnline(): Boolean {
        val c = cm ?: return true
        val n = c.activeNetwork ?: return false
        val caps = c.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun sync(p: Player, events: Player.Events?) {
        positionMs = p.currentPosition
        positionAt = SystemClock.elapsedRealtime()
        isPlaying = p.isPlaying
        isBuffering = p.playbackState == Player.STATE_BUFFERING
        shuffle = p.shuffleModeEnabled
        repeatMode = p.repeatMode
        currentIndex = if (p.mediaItemCount > 0) p.currentMediaItemIndex else -1
        durationMs = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        speed = p.playbackParameters.speed
        val id = p.currentMediaItem?.mediaId ?: ""
        val newUrl = if (id.isEmpty()) "" else urlOf(id)
        val changed = newUrl != playingUrl
        playingPid = pidOf(id)
        playingUrl = newUrl
        val md = p.mediaMetadata
        nowTitle = md.title?.toString() ?: ""
        nowArtist = md.artist?.toString() ?: ""
        val art = md.artworkUri?.toString()
        if (art != nowArt) {
            nowArt = art
            extractColor(art)
        }
        if (changed && newUrl.isNotEmpty() && events != null) pushRecent(playingPid, newUrl)
        if (changed && newUrl.isNotEmpty() && lockLyrics) loadLyrics()
        loadChapters()
        if (events == null ||
            events.contains(Player.EVENT_TIMELINE_CHANGED) ||
            events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)
        ) rebuildQueue(p)
    }

    private fun rebuildQueue(p: Player) {
        val n = p.mediaItemCount
        val order = ArrayList<Int>(n)
        val tl = p.currentTimeline
        if (p.shuffleModeEnabled && n > 0 && tl.windowCount == n) {
            var i = tl.getFirstWindowIndex(true)
            while (i != C.INDEX_UNSET && order.size < n) {
                order.add(i)
                i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
            }
        }
        if (order.size != n) {
            order.clear()
            for (i in 0 until n) order.add(i)
        }
        queue = order.map { i ->
            val item = p.getMediaItemAt(i)
            QueueEntry(
                index = i,
                mediaId = item.mediaId,
                title = item.mediaMetadata.title?.toString() ?: "",
                artist = item.mediaMetadata.artist?.toString() ?: "",
                art = item.mediaMetadata.artworkUri?.toString()
            )
        }
    }

    /** 앨범 아트에서 색을 뽑아 테마와 배경 그라데이션에 반영 */
    private fun extractColor(url: String?) {
        colorJob?.cancel()
        if (url == null) {
            artColor = null
            artColors = emptyList()
            return
        }
        val ctx = getApplication<Application>()
        colorJob = viewModelScope.launch {
            val cols: List<Int>? = withContext(Dispatchers.IO) {
                try {
                    val req = ImageRequest.Builder(ctx).data(url).allowHardware(false).size(96).build()
                    val bmp = (ctx.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
                    if (bmp == null) null
                    else {
                        val pal = Palette.from(bmp).maximumColorCount(16).generate()
                        val main = (pal.vibrantSwatch ?: pal.dominantSwatch)?.rgb
                        val deep = (pal.darkVibrantSwatch ?: pal.darkMutedSwatch ?: pal.dominantSwatch)?.rgb
                        val soft = (pal.lightVibrantSwatch ?: pal.mutedSwatch ?: pal.vibrantSwatch)?.rgb
                        if (main == null) null else listOf(main, deep ?: main, soft ?: main)
                    }
                } catch (e: Exception) {
                    null
                }
            }
            artColor = cols?.firstOrNull()?.let { Color(it) }
            artColors = cols?.map { Color(it) } ?: emptyList()
        }
    }

    private fun pushRecent(pid: String, url: String) {
        val t = findTrack(url) ?: Track(url, nowTitle, nowArtist, nowArt, durationMs / 1000)
        recent = (listOf(RecentItem(pid, t)) + recent.filterNot { it.track.url == url }).take(50)
        Store.saveRecent(prefs, recent)
    }

    /** 특정 플레이리스트 안의 곡을 그 목록 흐름 그대로 재생 */
    fun playTrackIn(pid: String, url: String) {
        val pl = playlists.firstOrNull { it.id == pid }
        val idx = pl?.tracks?.indexOfFirst { it.url == url } ?: -1
        if (pl != null && idx >= 0) {
            select(pl.id)
            playFrom(idx)
        } else {
            val t = recent.firstOrNull { it.track.url == url }?.track ?: return
            playNext(t, pid)
            next()
        }
    }

    fun movePlaylistToFront(id: String) {
        val p = playlists.firstOrNull { it.id == id } ?: return
        if (id == FAV_ID) return
        val others = playlists.filterNot { it.id == id || it.id == FAV_ID }
        updatePlaylists(listOf(playlists.first { it.id == FAV_ID }, p) + others)
        toast("'${p.name}'을(를) 맨 앞으로 옮겼어요")
    }

    fun clearRecent() {
        recent = emptyList()
        Store.saveRecent(prefs, recent)
    }

    fun refreshPosition() {
        controller?.let {
            positionMs = it.currentPosition
            positionAt = SystemClock.elapsedRealtime()
        }
    }

    private fun restoreSession(c: MediaController) {
        val pid = prefs.getString("resume_pid", null) ?: return
        val url = prefs.getString("resume_url", null)
        val pos = prefs.getLong("resume_pos", 0L)
        val pl = playlists.firstOrNull { it.id == pid }
            ?: if (pid == prefs.getString("rq_pid", null)) Playlist(pid, "", "", runCatching { Store.parseTracks(org.json.JSONArray(prefs.getString("rq_tracks", "[]"))) }.getOrDefault(emptyList())) else return
        if (pl.tracks.isEmpty()) return
        val idx = pl.tracks.indexOfFirst { it.url == url }
        c.setMediaItems(pl.tracks.map { it.toMediaItem(pl.id) }, idx.coerceAtLeast(0), if (idx >= 0) pos else 0L)
        c.prepare()
    }

    // ================= 오류 =================
    private fun showError(msg: String, r: (() -> Unit)? = null) {
        error = msg
        retry = r
    }

    fun clearError() {
        error = null
        retry = null
    }

    // ================= 플레이리스트 관리 =================
    private fun persist() {
        // 새로 들어온 곡 기록 (자동 플레이리스트 '새로 들어온 곡')
        SongPrefs.markAdded(playlists.filter { it.id != FAV_ID }.flatMap { it.tracks }.map { it.url })
        Store.save(prefs, playlists)
        prefs.edit().putString("selected", selectedId).apply()
    }

    private fun updatePlaylists(list: List<Playlist>) {
        playlists = withFav(list)
        favUrls = playlists.first { it.id == FAV_ID }.tracks.map { it.url }.toSet()
        persist()
        // 홈 화면의 플레이리스트 위젯도 새로 (위젯이 있을 때만, 잠깐 모아서)
        widgetJob?.cancel()
        widgetJob = viewModelScope.launch {
            kotlinx.coroutines.delay(1500)
            PlaylistWidgetUpdater.requestUpdate(getApplication())
            if (autoSave.isNotEmpty()) runSaves()
        }
    }
    private var widgetJob: kotlinx.coroutines.Job? = null

    fun select(id: String) {
        selectedId = id
        clearError()
        persist()
    }

    fun isFavorite(url: String): Boolean = url.isNotEmpty() && url in favUrls

    /** 위젯에서 고른 플레이리스트 (playlist://play/<id>) */
    var pendingPlayPid: String? = null

    /** 앱 아이콘 바로가기: shuffle / resume / search */
    fun handleShortcut(kind: String) {
        if (controller == null && kind != "search") {
            pendingShortcut = kind
            return
        }
        runShortcut(kind)
    }

    private fun runShortcut(kind: String) {
        when (kind) {
            "search" -> openSearchRequest++
            "resume" -> togglePlayIfPaused()
            "play" -> {
                val pid = pendingPlayPid ?: return
                pendingPlayPid = null
                if (playlists.any { it.id == pid && it.tracks.isNotEmpty() }) shuffleIn(pid) else toast("플레이리스트를 찾지 못했어요")
            }
            "shuffle" -> {
                val ids = playlists.filter { it.tracks.isNotEmpty() && it.id != FAV_ID }.map { it.id }
                if (ids.isNotEmpty()) playMix(ids) else toast("아직 플레이리스트가 없어요")
            }
        }
    }

    private fun togglePlayIfPaused() {
        val c = controller ?: return
        if (!c.isPlaying) togglePlay()
    }

    /** 가수 이름으로 유튜브 검색 */
    fun findArtist(artist: String) {
        val a = artist.replace(Regex("(?i)\\s*-\\s*topic$|vevo$"), "").trim()
        if (a.isNotEmpty()) search(a)
    }

    /** 많이 들은 곡 25개를 모아서 재생 */
    fun playTopTracks() {
        val c = controller ?: return
        val top = Stats.snapshot(prefs).tracks.filter { it.count > 0 }
            .sortedWith(compareByDescending<Stats.TrackStat> { it.count }.thenByDescending { it.ms })
            .take(25)
        if (top.isEmpty()) {
            toast("아직 들은 기록이 없어요")
            return
        }
        c.shuffleModeEnabled = false
        c.setMediaItems(top.map { Track(it.url, it.title, it.artist, it.thumb, 0).toMediaItem(it.pid) }, 0, 0L)
        c.prepare()
        c.play()
        toast("많이 들은 곡 ${top.size}개를 재생해요")
    }

    /** 이 곡으로 라디오 시작: 이 곡을 틀고 비슷한 곡을 계속 이어 붙여요 */
    // ----- 추천 곡: 지금(또는 마지막) 곡과 비슷한 곡 -----
    var recs by mutableStateOf<List<Track>>(emptyList())
        private set
    var recsLoading by mutableStateOf(false)
        private set
    private var recsFor = ""

    fun loadRecs(force: Boolean = false) {
        val seed = playingUrl.ifEmpty { recent.firstOrNull()?.track?.url ?: "" }
        if (seed.isEmpty() || !online || recsLoading || DataGuard.savedOnly) return
        if (!force && seed == recsFor && recs.isNotEmpty()) return
        recsFor = seed
        recsLoading = true
        viewModelScope.launch {
            val list = runCatching { withContext(Dispatchers.IO) { YtRepo.related(seed) } }.getOrNull()
            if (list != null) {
                val mine = playlists.flatMap { it.tracks }.map { it.url }.toSet()
                // 아직 내 목록에 없는 곡을 먼저
                recs = (list.filter { it.url !in mine } + list.filter { it.url in mine })
                    .distinctBy { it.url }.filter { it.url != seed && !Blocked.has(it.url) && !Blocked.hasArtist(it.artist) }.take(15)
            }
            recsLoading = false
        }
    }

    fun startRadio(t: Track, quiet: Boolean = false) {
        val c = controller ?: return
        DataGuard.allow(t)
        prefs.edit().putBoolean("radio_force", true).apply()
        c.shuffleModeEnabled = false
        c.setMediaItems(listOf(t.toMediaItem(RADIO_PID)), 0, 0L)
        c.prepare()
        c.play()
        if (DataGuard.saving) toast("이 곡만 데이터로 듣고, 다음부터는 저장된 곡으로 이어요") else if (!quiet) toast("'${t.title.take(20)}' 라디오를 시작해요")
    }

    fun loadInfo(url: String) {
        info = null
        infoError = null
        viewModelScope.launch {
            try {
                info = withContext(Dispatchers.IO) { YtRepo.info(url) }
            } catch (e: Exception) {
                infoError = friendlyError(e)
            }
        }
    }

    fun playCountOf(url: String): Pair<Int, Long> {
        val st = Stats.snapshot(prefs).tracks.firstOrNull { it.url == url } ?: return 0 to 0L
        return st.count to st.ms
    }

    fun duplicateCount(id: String): Int {
        val p = playlists.firstOrNull { it.id == id } ?: return 0
        return p.tracks.size - p.tracks.distinctBy { it.url }.size
    }

    fun removeDuplicates(id: String) {
        val n = duplicateCount(id)
        if (n == 0) {
            toast("중복된 곡이 없어요")
            return
        }
        val before = playlists.first { it.id == id }
        updatePlaylists(playlists.map { if (it.id == id) it.copy(tracks = it.tracks.distinctBy { t -> t.url }) else it })
        if (id == FAV_ID) PlaybackEvents.favChangedByUi.tryEmit(Unit)
        toast("중복된 곡 ${n}개를 정리했어요", restorer(before))
    }

    fun updateAutoplayRelated(v: Boolean) { autoplayRelated = v; putBool("autoplay_related", v) }
    fun updateCleanTitles(v: Boolean) { cleanTitles = v; TitleClean.on = v; putBool("clean_titles", v) }

    fun abStep() {
        toast(AbLoop.step(playingUrl, controller?.currentPosition ?: positionMs))
    }

    fun handleSharedText(text: String) {
        if (text.contains("playlist://import")) { importShared(text); return }
        val u = extractUrl(text)
        when {
            u != null && listIdOf(u) != null -> addPlaylist(u)
            u != null && videoIdOf(u) != null -> openVideo(u)
            else -> toast("유튜브 플레이리스트나 영상 링크를 보내 주세요")
        }
    }

    // ================= 링크로 이어 듣기 / 목록 공유 =================

    /** 영상 링크를 그 위치(t=)부터 바로 재생 (PC에서 넘긴 '이어 듣기' 링크도 이걸로) */
    fun openVideo(link: String) {
        val id = videoIdOf(link) ?: return
        val startMs = startTimeOf(link)
        toast("링크의 곡을 불러오는 중…")
        viewModelScope.launch {
            val t = withContext(Dispatchers.IO) {
                runCatching { YtRepo.trackOf("https://www.youtube.com/watch?v=$id") }.getOrNull()
            }
            val c = controller
            if (t == null || c == null) { toast("영상을 불러오지 못했어요"); return@launch }
            c.setMediaItem(t.toMediaItem(SEARCH_PID), startMs)
            c.prepare()
            c.play()
            if (startMs > 0) toast("${fmtTime(startMs)}부터 이어서 들어요")
        }
    }

    /** 지금 곡을 지금 위치부터 여는 링크 (PC나 다른 기기에서 이어 듣기) */
    fun handoffLink(): String? {
        val id = videoIdOf(playingUrl) ?: return null
        val sec = ((controller?.currentPosition ?: positionMs) / 1000).coerceAtLeast(0)
        return "https://www.youtube.com/watch?v=$id&t=${sec}s"
    }

    /** 목록 공유 링크: 유튜브 목록은 원래 주소, 직접 만든 목록은 곡 아이디를 담은 링크 */
    fun shareLinkOf(p: Playlist): String {
        if (p.url.isNotBlank()) return p.url
        val ids = p.tracks.mapNotNull { videoIdOf(it.url) }.distinct().take(200)
        return "playlist://import?n=" + Uri.encode(p.name) + "&v=" + ids.joinToString(",")
    }

    /** 공유받은 목록 가져오기: 먼저 빈 칸으로 만들고, 곡 정보를 차례로 채워요 */
    fun importShared(text: String) {
        val link = Regex("""playlist://import\?\S+""").find(text)?.value ?: return
        val uri = Uri.parse(link)
        val name = uri.getQueryParameter("n")?.ifBlank { null } ?: "공유받은 플레이리스트"
        val ids = uri.getQueryParameter("v")?.split(",")?.filter { it.length == 11 }.orEmpty()
        if (ids.isEmpty()) { toast("링크에 곡이 없어요"); return }
        val id = Store.newId()
        val placeholders = ids.map { Track("https://www.youtube.com/watch?v=$it", "불러오는 중…", "", "https://i.ytimg.com/vi/$it/hqdefault.jpg", 0L) }
        updatePlaylists(playlists + Playlist(id, name, "", placeholders))
        toast("'$name' (${ids.size}곡)을 가져오는 중이에요")
        viewModelScope.launch {
            val filled = withContext(Dispatchers.IO) {
                placeholders.chunked(4).flatMap { chunk ->
                    chunk.map { t -> async { runCatching { YtRepo.trackOf(t.url) }.getOrNull() ?: t } }.awaitAll()
                }
            }
            updatePlaylists(playlists.map { if (it.id == id) it.copy(tracks = filled) else it })
            toast("'$name'을(를) 다 가져왔어요")
        }
    }

    fun addPlaylist(raw: String) {
        val found = extractUrl(raw) ?: raw.trim()
        if (found.isEmpty()) return
        val lid = listIdOf(found)
        val u = if (lid != null) "https://www.youtube.com/playlist?list=$lid" else found
        playlists.firstOrNull { it.url.isNotBlank() && (it.url == u || (lid != null && listIdOf(it.url) == lid)) }
            ?.let {
                select(it.id)
                toast("이미 추가된 플레이리스트예요")
                return
            }
        loading = true
        clearError()
        viewModelScope.launch {
            try {
                val (name, list) = withContext(Dispatchers.IO) { YtRepo.loadPlaylist(u) }
                val p = Playlist(
                    id = Store.newId(),
                    name = name.ifBlank { "플레이리스트 ${playlists.size}" },
                    url = u,
                    tracks = list
                )
                updatePlaylists(playlists + p)
                select(p.id)
                toast("'${p.name}'을(를) 추가했어요")
            } catch (e: Exception) {
                showError("추가하지 못했어요. " + friendlyError(e)) { addPlaylist(u) }
            }
            loading = false
        }
    }

    fun createLocalPlaylist(name: String, first: Track? = null): String {
        val p = Playlist(Store.newId(), name.trim().ifBlank { "새 플레이리스트" }, "", listOfNotNull(first))
        updatePlaylists(playlists + p)
        return p.id
    }

    fun refreshPlaylist(id: String = selectedId, quiet: Boolean = false) {
        val p = playlists.firstOrNull { it.id == id } ?: return
        if (p.url.isBlank()) return
        loading = true
        if (!quiet) clearError()
        viewModelScope.launch {
            try {
                val (_, list) = withContext(Dispatchers.IO) { YtRepo.loadPlaylist(p.url) }
                takeRemote(id, list)
                if (!quiet) toast("목록을 새로 불러왔어요")
            } catch (e: Exception) {
                if (!(quiet && p.tracks.isNotEmpty())) {
                    showError(friendlyError(e)) { refreshPlaylist(id) }
                }
            }
            loading = false
        }
    }

    /** 유튜브 원본 + 내가 넣은 곡 - 내가 뺀 곡. 유튜브에서 지워진 곡은 조용히 없애지 않고 남겨서 알려줘요 */
    private suspend fun takeRemote(id: String, list: List<Track>) {
        val old = playlists.firstOrNull { it.id == id } ?: return
        val urls = list.map { it.url }.toSet()
        val missing = old.tracks.filter { t -> t.url !in urls && t.url !in old.hidden && old.added.none { it.url == t.url } }
        val gone = if (list.size >= 500 || missing.isEmpty() || missing.size > 30) emptyList() else withContext(Dispatchers.IO) { missing.filter(SongMatch::gone) }
        updatePlaylists(playlists.map { if (it.id == id) mergeRemote(it, list, gone) else it })
        if (gone.isNotEmpty()) ask("'${old.name}'에서 ${gone.size}곡이 유튜브에서 사라졌어요", "대신할 곡 찾기", {}) { startSwap(id, true) }
    }

    fun renamePlaylist(id: String, name: String) {
        updatePlaylists(playlists.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })
    }

    fun deletePlaylist(id: String) {
        if (id == FAV_ID) return
        PinnedDownloader.cancel(id)
        val at = playlists.indexOfFirst { it.id == id }
        val before = playlists.getOrNull(at) ?: return
        updatePlaylists(playlists.filterNot { it.id == id })
        if (selectedId == id) select((playlists.firstOrNull { it.id != FAV_ID } ?: playlists.first()).id)
        Trash.add(prefs, "", before)
        toast("'${before.name}'을(를) 삭제했어요", restorer(before, at))
    }

    /** 재생 중인 곡이나 목록의 곡을 Track으로 찾기 */
    private fun findTrack(url: String): Track? {
        for (p in playlists) p.tracks.firstOrNull { it.url == url }?.let { return it }
        return null
    }

    fun toggleFavorite(t: Track) {
        val fav = playlists.first { it.id == FAV_ID }
        val on = fav.tracks.any { it.url == t.url }
        val newTracks = if (on) fav.tracks.filterNot { it.url == t.url } else listOf(t) + fav.tracks
        updatePlaylists(playlists.map { if (it.id == FAV_ID) it.copy(tracks = newTracks) else it })
        PlaybackEvents.favChangedByUi.tryEmit(Unit)
        toast(if (on) "좋아요를 취소했어요" else "좋아요에 추가했어요")
        if (!on) maybeSaveFavs()
    }


    fun toggleFavoriteCurrent() {
        if (playingUrl.isEmpty()) return
        val t = findTrack(playingUrl)
            ?: Track(playingUrl, nowTitle, nowArtist, nowArt, durationMs / 1000)
        toggleFavorite(t)
    }

    fun copyTo(t: Track, targetId: String) {
        val target = playlists.firstOrNull { it.id == targetId } ?: return
        if (target.tracks.any { it.url == t.url }) {
            toast("'${target.name}'에 이미 있는 곡이에요")
            return
        }
        updatePlaylists(playlists.map {
            if (it.id != targetId) it
            else if (it.url.isBlank()) it.copy(tracks = it.tracks + t)
            else it.copy(tracks = it.tracks + t, added = (it.added + t).distinctBy { a -> a.url }, hidden = it.hidden - t.url)
        })
        toast("'${if (targetId == FAV_ID) "좋아요" else target.name}'에 추가했어요")
    }

    /** 바꾸기 전의 목록 하나를 그대로 되돌리는 동작 (그 사이 지워졌으면 원래 자리에 다시 넣어요) */
    private fun restorer(before: Playlist, at: Int = -1): () -> Unit = {
        if (playlists.any { it.id == before.id }) updatePlaylists(playlists.map { if (it.id == before.id) before else it })
        else updatePlaylists(playlists.toMutableList().apply { add(at.coerceIn(0, size), before) })
        if (before.id == FAV_ID) PlaybackEvents.favChangedByUi.tryEmit(Unit)
        toast("되돌렸어요")
    }

    fun removeFromPlaylist(pid: String, index: Int) = removeMany(pid, setOf(index))

    fun removeMany(pid: String, indices: Set<Int>) {
        val before = playlists.firstOrNull { it.id == pid } ?: return
        val hit = indices.filter { it in before.tracks.indices }.toSet()
        if (hit.isEmpty()) return
        val gone = hit.map { before.tracks[it].url }.toSet()
        val rest = before.tracks.filterIndexed { i, _ -> i !in hit }
        val after = if (before.url.isBlank()) before.copy(tracks = rest)
        else before.copy(tracks = rest, added = before.added.filter { it.url !in gone }, hidden = before.hidden + gone)
        updatePlaylists(playlists.map { if (it.id == pid) after else it })
        if (pid == FAV_ID) PlaybackEvents.favChangedByUi.tryEmit(Unit)
        if (pid != FAV_ID) Trash.add(prefs, pid, before.copy(tracks = hit.sorted().map { before.tracks[it] }, added = emptyList(), hidden = emptySet()))
        toast(if (hit.size == 1) "목록에서 뺐어요" else "${hit.size}곡을 목록에서 뺐어요", restorer(before))
    }

    // ================= 곡 바꾸기 (음원 버전 · 사라진 곡) =================
    /** 바꿀 곡 하나. hits = 찾은 후보들(첫째가 가장 그럴듯해요), on = 바꿀지 */
    class Swap(val old: Track, first: List<Track>, on: Boolean) {
        var hits by mutableStateOf(first)
        var new by mutableStateOf(first.firstOrNull())
        var on by mutableStateOf(on)
        /** 자신 있게 찾았는지 */
        val sure = on
    }

    /** 다른 말로 직접 찾기 */
    fun searchSwap(s: Swap, q: String) {
        viewModelScope.launch {
            val l = withContext(Dispatchers.IO) { runCatching { Ytm.songs(q).map { it.first } }.getOrDefault(emptyList()) }.take(8)
            if (l.isEmpty()) toast("'$q'을(를) 찾지 못했어요") else { s.hits = l; s.new = null; s.on = false }
        }
    }
    var swapPid by mutableStateOf<String?>(null)
        private set
    /** true = 사라진 곡 대신하기, false = 음원 버전으로 */
    var swapGone by mutableStateOf(false)
        private set
    var swaps by mutableStateOf<List<Swap>>(emptyList())
        private set
    var swapDone by mutableIntStateOf(0)
        private set
    var swapAll by mutableIntStateOf(0)
        private set
    private var swapJob: Job? = null

    fun startSwap(pid: String, gone: Boolean) = spend("곡이 많으면 수십 MB를 써요") { findSwaps(pid, gone) }
    private fun findSwaps(pid: String, gone: Boolean) {
        val p = playlists.firstOrNull { it.id == pid } ?: return
        val list = p.tracks.distinctBy { it.url }.filter { videoIdOf(it.url) != null && (gone || SongMatch.isVideo(it)) }
        swapPid = pid; swapGone = gone; swaps = emptyList(); swapDone = 0; swapAll = list.size
        swapJob?.cancel()
        swapJob = viewModelScope.launch {
            // 다 된 곡부터 바로 보여줘요. 한꺼번에 여섯 곡까지
            val gate = kotlinx.coroutines.sync.Semaphore(6)
            list.forEach { t -> launch {
                val r = gate.withPermit { withContext(Dispatchers.IO) {
                    if (gone && !SongMatch.gone(t)) null
                    else {
                        val h = runCatching { SongMatch.songsOf(t) }.getOrDefault(emptyList())
                        val more = if (gone && h.none { it.sure }) runCatching { SongMatch.substitute(t) }.getOrNull() else null
                        Swap(t, (listOfNotNull(more) + h.map { it.track }).distinctBy { it.url }, more != null || h.firstOrNull()?.sure == true)
                    }
                } }
                if (r != null) swaps = (swaps + r).sortedBy { if (it.sure) 0 else if (it.hits.isNotEmpty()) 1 else 2 }
                swapDone += 1
            } }
        }
    }

    fun closeSwap() { swapJob?.cancel(); swapPid = null; swaps = emptyList() }

    fun applySwap() {
        val before = playlists.firstOrNull { it.id == swapPid } ?: return closeSwap()
        val map = swaps.filter { it.on && it.new != null }.associate { it.old.url to it.new!! }
        closeSwap()
        if (map.isEmpty()) return
        val tracks = before.tracks.map { map[it.url] ?: it }.distinctBy { it.url }
        val after = if (before.url.isBlank()) before.copy(tracks = tracks)
        else before.copy(tracks = tracks, added = (before.added.filterNot { it.url in map } + map.values).distinctBy { it.url }, hidden = before.hidden + map.keys)
        updatePlaylists(playlists.map { if (it.id == before.id) after else it })
        if (before.id == FAV_ID) PlaybackEvents.favChangedByUi.tryEmit(Unit)
        toast("${map.size}곡을 바꿨어요", restorer(before))
    }

    // ================= 어울리는 곡 =================
    val fits = androidx.compose.runtime.mutableStateMapOf<String, List<Track>>()
    private val fitBusy = HashSet<String>()

    fun loadFits(p: Playlist, force: Boolean = false) {
        if ((!force && fits.containsKey(p.id)) || DataGuard.noNet || (!force && DataGuard.savedOnly) || p.tracks.isEmpty() || !fitBusy.add(p.id)) return
        viewModelScope.launch {
            val have = p.tracks.map { it.url }.toSet()
            val names = p.tracks.map { it.shownTitle.lowercase() }.toSet()
            val rows = withContext(Dispatchers.IO) {
                p.tracks.shuffled().take(3).map { t -> async { runCatching { YtRepo.related(t.url) }.getOrDefault(emptyList()) } }.awaitAll()
            }
            // 여러 곡에서 함께 추천된 노래를 먼저
            val n = rows.flatten().groupingBy { it.url }.eachCount()
            val l = (0 until 30).flatMap { i -> rows.mapNotNull { it.getOrNull(i) } }.distinctBy { it.url }
                .filter { it.url !in have && it.shownTitle.lowercase() !in names && !Blocked.has(it.url) && !Blocked.hasArtist(it.artist) }.sortedByDescending { n[it.url] ?: 0 }.take(8)
            if (l.isNotEmpty()) fits[p.id] = l
            fitBusy.remove(p.id)
        }
    }

    fun takeFit(pid: String, t: Track) {
        copyTo(t, pid)
        fits[pid] = fits[pid].orEmpty().filterNot { it.url == t.url }
    }

    // ================= 글로 적힌 목록 옮기기 =================
    var importing by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var importMiss by mutableStateOf<List<String>>(emptyList())

    fun importText(name: String, lines: List<String>) {
        if (importing != null || lines.isEmpty()) return
        spend("곡이 많으면 수십 MB를 써요") { runImport(name, lines) }
    }
    private fun runImport(name: String, lines: List<String>) {
        if (importing != null) return
        importing = 0 to lines.size
        importMiss = emptyList()
        viewModelScope.launch {
            val got = ArrayList<Track>(); val miss = ArrayList<String>()
            for (part in lines.chunked(5)) {
                val r = withContext(Dispatchers.IO) { part.map { l -> async { l to runCatching { SongMatch.find(l) }.getOrNull() } }.awaitAll() }
                r.forEach { (l, t) -> if (t != null) got += t else miss += l }
                importing = (importing?.first ?: 0) + part.size to lines.size
            }
            importing = null
            importMiss = miss
            if (got.isEmpty()) toast("찾은 곡이 없어요") else {
                updatePlaylists(playlists + Playlist(Store.newId(), name.trim().ifBlank { "옮겨 온 목록" }, "", got.distinctBy { it.url }))
                toast("${got.size}곡을 옮겼어요" + if (miss.isNotEmpty()) " (${miss.size}곡은 못 찾았어요)" else "")
            }
        }
    }

    // ================= 긴 영상의 곡 구간 =================
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
        private set
    private var chaptersFor = ""

    /** 지금 듣고 있는 구간의 번호. 구간이 없으면 -1 */
    fun chapterAt(pos: Long): Int = chapters.indexOfLast { it.ms <= pos + 200 }

    fun loadChapters() {
        val u = playingUrl
        if (u == chaptersFor) return
        chapters = emptyList()
        if (u.isEmpty() || durationMs < 10 * 60_000L) { chaptersFor = ""; return }
        chaptersFor = u
        viewModelScope.launch {
            val l = withContext(Dispatchers.IO) { runCatching { Chapters.of(u) }.getOrDefault(emptyList()) }
            if (playingUrl == u) chapters = l
        }
    }

    // ================= 만든 사람 =================
    var makers by mutableStateOf<List<Maker>?>(null)
        private set
    fun loadMakers(t: Track) {
        makers = null
        viewModelScope.launch { makers = if (DataGuard.noNet) emptyList() else withContext(Dispatchers.IO) { runCatching { Credits.of(t) }.getOrDefault(emptyList()) } }
    }

    // ================= 가수 안 듣기 =================
    fun blockArtist(name: String, on: Boolean) {
        val n = TitleClean.artist(name)
        Blocked.setArtist(prefs, n, on)
        toast(if (on) "이제 $n 노래는 추천과 셔플에서 빠져요" else "$n 노래를 다시 들어요") { Blocked.setArtist(prefs, n, !on) }
        if (on && Blocked.hasArtist(nowArtist)) next()
    }

    // ================= 말로 틀기 =================
    fun playSpoken(q: String) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Spoken.find(getApplication(), prefs, q) }.getOrNull() }
            var n = 0
            while (controller == null && n++ < 50) kotlinx.coroutines.delay(100)
            if (r == null || r.second.isEmpty()) toast("'$q'을(를) 찾지 못했어요") else playList(r.second, r.first, r.third)
        }
    }

    // ================= 훑어듣기 =================
    var shorts by mutableStateOf<List<Track>>(emptyList())
        private set
    var shortsWhy by mutableStateOf<String?>(null)
        private set
    private var shortsBusy = false
    private val shortsSeen = HashSet<String>()

    fun loadShorts(seed: Track? = null) {
        if (shortsBusy || DataGuard.noNet) return
        shortsBusy = true; shortsWhy = null
        viewModelScope.launch {
            val mine = playlists.flatMap { it.tracks }.map { it.url }.toSet()
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    // 방금 좋아한 곡이 있으면 그 곡에서, 없으면 취향 추천과 차트를 번갈아
                    if (seed != null) Ytm.radio(videoIdOf(seed.url)!!)
                    else if (taste.isNotEmpty()) forYou(24)
                    else forMe().shuffled().let { a -> val b = Ytm.chart().shuffled(); (0 until 24).flatMap { i -> listOfNotNull(a.getOrNull(i), b.getOrNull(i).takeIf { i % 2 == 1 || a.isEmpty() }) } }
                }
            }
            val l = r.getOrDefault(emptyList()).filter { it.url !in mine && it.url !in shortsSeen && !Blocked.has(it.url) && !Blocked.hasArtist(it.artist) }.distinctBy { it.url }
            l.forEach { shortsSeen += it.url }
            shorts = shorts + l
            if (shorts.isEmpty()) shortsWhy = r.exceptionOrNull()?.message ?: "들려줄 곡을 찾지 못했어요"
            shortsBusy = false
        }
    }

    /** 고른 곡들을 한꺼번에 담기 (이미 있는 곡은 건너뜀) */
    fun copyMany(list: List<Track>, targetId: String) {
        val target = playlists.firstOrNull { it.id == targetId } ?: return
        val have = target.tracks.map { it.url }.toSet()
        val fresh = list.distinctBy { it.url }.filter { it.url !in have }
        val name = if (targetId == FAV_ID) "좋아요" else target.name
        if (fresh.isEmpty()) {
            toast("모두 '$name'에 이미 있는 곡이에요")
            return
        }
        val after = when {
            targetId == FAV_ID -> target.copy(tracks = fresh + target.tracks)
            target.url.isBlank() -> target.copy(tracks = target.tracks + fresh)
            else -> target.copy(tracks = target.tracks + fresh, added = (target.added + fresh).distinctBy { it.url }, hidden = target.hidden - fresh.map { it.url }.toSet())
        }
        updatePlaylists(playlists.map { if (it.id == targetId) after else it })
        if (targetId == FAV_ID) PlaybackEvents.favChangedByUi.tryEmit(Unit)
        val skipped = list.distinctBy { it.url }.size - fresh.size
        toast("'$name'에 ${fresh.size}곡을 담았어요" + if (skipped > 0) " (${skipped}곡은 이미 있어요)" else "", restorer(target))
    }

    /** 고른 곡들을 고른 순서 그대로 바로 다음에 */
    fun playNextMany(list: List<Track>, pid: String) {
        val c = controller ?: return
        if (list.isEmpty()) return
        val items = list.map { it.toMediaItem(pid) }
        if (c.mediaItemCount == 0) {
            c.setMediaItems(items)
            c.prepare()
            c.play()
        } else c.addMediaItems(c.currentMediaItemIndex + 1, items)
        toast(if (c.shuffleModeEnabled) "${list.size}곡을 대기열에 추가했어요 (셔플 중이라 순서는 섞여요)" else "${list.size}곡을 다음 곡으로 넣었어요")
    }

    /** 앞뒤로 조금 (이전/다음 버튼을 길게 누를 때) */
    fun nudge(ms: Long) {
        val d = durationMs
        val to = livePosition() + ms
        seek(if (d > 0) to.coerceIn(0L, (d - 1500L).coerceAtLeast(0L)) else to.coerceAtLeast(0L))
    }

    // ================= 오프라인 저장 =================
    fun startOffline(id: String) {
        val p = playlists.firstOrNull { it.id == id } ?: return
        val app = getApplication<Application>()
        if (DataGuard.savedOnly) {
            waitSave = waitSave + id
            prefs.edit().putStringSet("wait_save", waitSave).apply()
            val say = "와이파이에 연결되면 '${p.shownName()}'을(를) 받을게요"
            if (DataGuard.noNet) toast(say) else ask(say, "지금 받기", {}) {
                waitSave = waitSave - id
                prefs.edit().putStringSet("wait_save", waitSave).apply()
                p.tracks.forEach(DataGuard::allow)
                saveNow(p)
            }
            return
        }
        saveNow(p)
    }

    private fun saveNow(p: Playlist) {
        val id = p.id
        val app = getApplication<Application>()
        toast("'${if (p.id == FAV_ID) "좋아요" else p.name}' 오프라인 저장을 시작해요. 앱을 닫아도 계속 받아요")
        PinnedDownloader.start(app, p) { failed ->
            toast(if (failed == 0) "'${p.name}' 저장 완료" else "'${p.name}' 저장 완료 (${failed}곡 실패)")
            if (failed > 0 && DataGuard.savedOnly) { waitSave = waitSave + id; prefs.edit().putStringSet("wait_save", waitSave).apply() }
            viewModelScope.launch { refreshCacheInfo() }
        }
        // 앱을 닫아도 계속 받도록 (알림에 진행률)
        DownloadService.kick(app)
    }

    /** 와이파이를 기다리는 저장 */
    private var waitSave: Set<String> = prefs.getStringSet("wait_save", null)?.toSet() ?: emptySet()

    /** 새 곡이 들어오면 와이파이에서 알아서 받을 목록들 */
    var autoSave by mutableStateOf(prefs.getStringSet("auto_save_lists", null)?.toSet() ?: emptySet())
        private set
    fun toggleAutoSave(id: String) {
        val on = id !in autoSave
        autoSave = if (on) autoSave + id else autoSave - id
        prefs.edit().putStringSet("auto_save_lists", autoSave).apply()
        toast(if (on) "새 곡이 들어오면 와이파이에서 알아서 받을게요" else "이제 저절로 받지 않아요")
        if (on) runSaves()
    }
    private val saveTried = HashMap<String, Int>()

    /** 와이파이일 때: 기다리던 저장과 자동 저장을 조용히 시작 */
    private fun runSaves() {
        if (DataGuard.savedOnly || !isUnmetered()) return
        maybeSaveFavs()
        val app = getApplication<Application>()
        // 예전에 저장해 둔 곡도 커버·가사까지 데이터 없이 보이게 (한 번만)
        if (!prefs.getBoolean("extras_v1", false)) PinnedDownloader.backfill(app, playlists.flatMap { it.tracks }.distinctBy { it.url }) { prefs.edit().putBoolean("extras_v1", true).apply() }
        val waiting = waitSave
        waitSave = emptySet()
        prefs.edit().remove("wait_save").apply()
        viewModelScope.launch {
            for (p in playlists.filter { it.id in waiting || it.id in autoSave }) {
                // 같은 목록을 되풀이해서 시도하지 않게 (곡이 바뀌었을 때만 다시)
                val sig = p.tracks.map { it.url }.hashCode()
                if (p.id !in waiting && saveTried[p.id] == sig) continue
                val need = withContext(Dispatchers.IO) { val c = CacheProvider.getPinned(app); p.tracks.any { !CacheProvider.isFullyCached(c, it.url) } }
                saveTried[p.id] = sig
                if (!need || PinnedDownloader.progress.containsKey(p.id)) continue
                PinnedDownloader.start(app, p) { bad -> if (bad > 0 && DataGuard.savedOnly) saveTried.remove(p.id); viewModelScope.launch { refreshCacheInfo() } }
                DownloadService.kick(app)
            }
        }
    }

    // ---------- 좋아요 곡 자동 저장 (Wi-Fi일 때) ----------
    var autoSaveFav by mutableStateOf(prefs.getBoolean("auto_save_fav", false))
        private set
    private var favSavePending = false
    fun updateAutoSaveFav(v: Boolean) {
        autoSaveFav = v
        putBool("auto_save_fav", v)
        if (v) maybeSaveFavs()
    }

    private fun isUnmetered(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** 좋아요에 새로 담긴 곡을 Wi-Fi에서 조용히 받아둬요 (지금 모바일 데이터면 Wi-Fi 연결될 때) */
    fun maybeSaveFavs() {
        if (!autoSaveFav) return
        val fav = playlists.firstOrNull { it.id == FAV_ID } ?: return
        if (fav.tracks.isEmpty() || fav.tracks.all { it.url in pinnedUrls }) return
        if (!isUnmetered()) { favSavePending = true; return }
        favSavePending = false
        if (PinnedDownloader.progress.containsKey(FAV_ID)) return
        val app = getApplication<Application>()
        PinnedDownloader.start(app, fav) { viewModelScope.launch { refreshCacheInfo() } }
        DownloadService.kick(app)
    }

    fun cancelOffline(id: String) {
        PinnedDownloader.cancel(id)
        toast("오프라인 저장을 멈췄어요")
    }

    fun removeOffline(id: String) {
        val p = playlists.firstOrNull { it.id == id } ?: return
        PinnedDownloader.cancel(id)
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CacheProvider.removePinned(app, p.tracks.map { it.url }) }
            refreshCacheInfo()
            toast("저장된 곡을 지웠어요")
        }
    }

    // ================= 재생 제어 =================
    fun playFrom(index: Int) {
        navDir = 1
        val c = controller ?: return
        val pl = current ?: return
        val list = pl.tracks
        if (list.isEmpty() || index !in list.indices) return
        val sameQueue = c.mediaItemCount == list.size &&
            (0 until c.mediaItemCount).all { c.getMediaItemAt(it).mediaId == mediaIdOf(pl.id, list[it].url) }
        list.getOrNull(index)?.let(DataGuard::allow)
        if (sameQueue) c.seekTo(index, 0L)
        else c.setMediaItems(list.map { it.toMediaItem(pl.id) }, index, 0L)
        c.prepare()
        c.play()
    }

    fun playAll() = playFrom(0)

    fun playIn(pid: String, index: Int) {
        if (selectedId != pid) select(pid)
        playFrom(index)
    }

    fun playAllIn(pid: String) = playIn(pid, 0)

    /** 이 목록에서 마지막으로 듣던 곡과 위치. 처음이나 다름없으면 null */
    fun spotOf(p: Playlist): Pair<Int, Long>? {
        if (!listSpot || p.id == playingPid) return null
        val v = prefs.getString("lp_${p.id}", null) ?: return null
        val pos = v.substringBefore('|').toLongOrNull() ?: return null
        val i = p.tracks.indexOfFirst { it.url == v.substringAfter('|') }
        return if (i < 0 || (i == 0 && pos < 30_000L)) null else i to pos
    }

    /** 듣던 자리가 있으면 거기부터, 없으면 처음부터 */
    fun playOrResume(pid: String) {
        val p = playlists.firstOrNull { it.id == pid } ?: autoLists.firstOrNull { it.id == pid } ?: return
        val (i, pos) = spotOf(p) ?: return playAllIn(pid)
        playIn(pid, i)
        seek(pos)
        ask("'${p.tracks[i].shownTitle.take(16)}' 듣던 곳부터 이어요", "처음부터", {}) { playAllIn(pid) }
    }
    var listSpot by mutableStateOf(prefs.getBoolean("list_spot", true))
        private set
    fun updateListSpot(v: Boolean) { listSpot = v; putBool("list_spot", v) }
    var artistGap by mutableStateOf(prefs.getBoolean("artist_gap", true))
        private set
    fun updateArtistGap(v: Boolean) { artistGap = v; putBool("artist_gap", v) }
    var pipAuto by mutableStateOf(prefs.getBoolean("pip_auto", false))
        private set
    fun updatePipAuto(v: Boolean) { pipAuto = v; putBool("pip_auto", v) }

    /** 반복하려고 정한 부분을, 앞으로는 듣지 않게 빼요 */
    fun cutLoop() {
        if (!AbLoop.active) return
        val u = AbLoop.url
        val before = SongPrefs.cuts[u]
        SongPrefs.addCut(u, AbLoop.a, AbLoop.b)
        AbLoop.clear()
        toast("이제 이 부분은 건너뛰어요") { SongPrefs.setCuts(u, before) }
    }
    fun restoreCuts(u: String) {
        val before = SongPrefs.cuts[u] ?: return
        SongPrefs.setCuts(u, null)
        toast("뺐던 부분을 다시 들어요") { SongPrefs.setCuts(u, before) }
    }

    fun shuffleIn(pid: String) {
        if (selectedId != pid) select(pid)
        playShuffled()
    }

    /** 누를 때마다 완전히 새로운 무작위 순서 (서비스가 셔플을 켜는 순간 새로 섞어요) */
    fun playShuffled() {
        if (tracks.isEmpty()) return
        val c = controller ?: return
        c.shuffleModeEnabled = false
        playFrom(tracks.indices.random())
        c.shuffleModeEnabled = true
    }

    fun playNext(t: Track, pid: String) {
        val c = controller ?: return
        val item = t.toMediaItem(pid)
        if (c.mediaItemCount == 0) {
            c.setMediaItem(item)
            c.prepare()
            c.play()
        } else {
            c.addMediaItem(c.currentMediaItemIndex + 1, item)
        }
        toast(if (c.shuffleModeEnabled) "대기열에 추가했어요 (셔플 중이라 순서는 섞여요)" else "다음 곡으로 넣었어요")
    }

    fun addToQueue(t: Track, pid: String, quiet: Boolean = false) {
        val c = controller ?: return
        val item = t.toMediaItem(pid)
        if (c.mediaItemCount == 0) {
            c.setMediaItem(item)
            c.prepare()
            c.play()
        } else {
            c.addMediaItem(item)
        }
        if (!quiet) toast("대기열 맨 뒤에 추가했어요")
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
            return
        }
        if (c.mediaItemCount == 0) {
            if (tracks.isNotEmpty()) playFrom(0)
            return
        }
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        if (c.playbackState == Player.STATE_ENDED) c.seekTo(c.currentMediaItemIndex, 0L)
        c.play()
    }

    /** 곡이 바뀐 방향 (1 다음, -1 이전): 제목이 아트와 같은 방향으로 밀려 들어오게 */
    var navDir by mutableIntStateOf(1)
    fun next() {
        navDir = 1
        chapters.getOrNull(chapterAt(livePosition()) + 1)?.let { if (chapters.size >= 3) { seek(it.ms); return } }
        if (playingUrl.isNotEmpty()) Suggest.skipped(this, prefs, Track(playingUrl, nowTitle, nowArtist, nowArt, durationMs / 1000), livePosition())
        controller?.seekToNextMediaItem()
    }
    fun previous() {
        navDir = -1
        if (chapters.size >= 3) {
            val p = livePosition(); val i = chapterAt(p)
            if (i >= 0 && p - chapters[i].ms > 3000L) { seek(chapters[i].ms); return }
            if (i > 0) { seek(chapters[i - 1].ms); return }
        }
        controller?.seekToPreviousMediaItem()
    }
    fun seek(ms: Long) {
        controller?.seekTo(ms)
        positionMs = ms
        positionAt = SystemClock.elapsedRealtime()
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun updateSpeed(v: Float) {
        controller?.setPlaybackParameters(PlaybackParameters(v, SoundFx.pitchFactor))
        speed = v
        prefs.edit().putFloat("speed", v).apply()
    }

    fun queuePlay(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        if (index in 0 until c.mediaItemCount) c.getMediaItemAt(index).let { m -> DataGuard.allow(Track(urlOf(m.mediaId), "", "", m.mediaMetadata.artworkUri?.toString(), 0L)) }
        c.seekTo(index, 0L)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    /** 대기열에서 빼고, 되돌리는 방법을 돌려줘요 (대기열 시트가 바로 옆에 '되돌리기'를 보여줘요) */
    fun queueRemove(index: Int): (() -> Unit)? {
        val c = controller ?: return null
        if (index !in 0 until c.mediaItemCount) return null
        val item = c.getMediaItemAt(index)
        c.removeMediaItem(index)
        return { controller?.let { it.addMediaItem(index.coerceAtMost(it.mediaItemCount), item) } }
    }

    /** 셔플 방식: 0 완전 무작위, 1 자주 듣는 곡 먼저. 고르면 바로 새로 섞어요 */
    val shuffleKind: Int get() = if (smartShuffle) 1 else 0
    fun shuffleAs(kind: Int) {
        updateSmartShuffle(kind == 1)
        controller?.let { it.shuffleModeEnabled = false; it.shuffleModeEnabled = true }
    }
    fun repeatAs(mode: Int) { AbLoop.clear(); controller?.repeatMode = mode }

    fun queueMove(from: Int, to: Int) {
        val c = controller ?: return
        val n = c.mediaItemCount
        if (from in 0 until n && to in 0 until n) c.moveMediaItem(from, to)
    }

    // ================= 캐시 =================
    suspend fun refreshCacheInfo() {
        val app = getApplication<Application>()
        val list = tracks
        val r = withContext(Dispatchers.Default) {
            val auto = CacheProvider.get(app)
            val pin = CacheProvider.getPinned(app)
            val a = list.filter { CacheProvider.isFullyCached(auto, it.url) }.map { it.url }.toSet()
            val b = list.filter { CacheProvider.isFullyCached(pin, it.url) }.map { it.url }.toSet()
            listOf(a, b, auto.cacheSpace, pin.cacheSpace)
        }
        @Suppress("UNCHECKED_CAST")
        cachedUrls = r[0] as Set<String>
        @Suppress("UNCHECKED_CAST")
        pinnedUrls = r[1] as Set<String>
        cacheBytes = r[2] as Long
        pinnedBytes = r[3] as Long
    }

    fun clearCache() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CacheProvider.clear(app) }
            refreshCacheInfo()
            toast("자동 캐시를 비웠어요")
        }
    }

    fun clearPinned() {
        val app = getApplication<Application>()
        PinnedDownloader.progress.keys.toList().forEach { PinnedDownloader.cancel(it) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CacheProvider.clearPinned(app) }
            refreshCacheInfo()
            toast("오프라인 저장 곡을 모두 지웠어요")
        }
    }

    // ================= 백업 =================
    /** 설정은 앱이 켜질 때 읽어서, 바꿔 적은 뒤 앱을 다시 열어요 */
    private fun restoreSettings(m: Map<String, Any>) {
        val app = getApplication<Application>()
        val e = prefs.edit()
        for ((k, v) in m) when (v) { is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v); is Float -> e.putFloat(k, v); is String -> e.putString(k, v) }
        if (!e.commit()) { toast("설정을 되돌리지 못했어요"); return }
        val i = app.packageManager.getLaunchIntentForPackage(app.packageName)?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK) ?: return
        app.startActivity(i)
        Runtime.getRuntime().exit(0)
    }

    fun exportTo(uri: Uri) {
        val app = getApplication<Application>()
        val text = Store.exportJson(playlists, SettingsBackup.save(prefs.all))
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val out = app.contentResolver.openOutputStream(uri) ?: throw IOException("파일 열기 실패")
                    out.use { it.write(text.toByteArray()) }
                }
                toast("목록과 설정을 백업했어요")
            } catch (e: Exception) {
                toast("백업하지 못했어요")
            }
        }
    }

    fun importFrom(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val input = app.contentResolver.openInputStream(uri) ?: throw IOException("파일 열기 실패")
                    input.use { it.readBytes().toString(Charsets.UTF_8) }
                }
                val incoming = Store.parseExport(text)
                var list = playlists
                var added = 0
                var merged = 0
                for (p in incoming) {
                    if (p.id == FAV_ID) {
                        val fav = list.first { it.id == FAV_ID }
                        val merged = fav.tracks + p.tracks.filter { t -> fav.tracks.none { it.url == t.url } }
                        list = list.map { if (it.id == FAV_ID) it.copy(tracks = merged) else it }
                        continue
                    }
                    // 같은 목록(같은 유튜브 목록, 또는 같은 이름의 직접 만든 목록)이 있으면 합치기
                    val lid = listIdOf(p.url)
                    val same = list.firstOrNull {
                        it.id != FAV_ID && ((lid != null && listIdOf(it.url) == lid) || (p.url.isBlank() && it.url.isBlank() && it.name == p.name))
                    }
                    if (same != null) {
                        val have = same.tracks.map { it.url }.toSet()
                        val extra = p.tracks.filter { it.url !in have && it.url !in same.hidden }
                        list = list.map {
                            if (it.id != same.id) it
                            else it.copy(
                                tracks = it.tracks + extra,
                                added = (it.added + p.added).distinctBy { a -> a.url },
                                hidden = it.hidden + p.hidden
                            )
                        }
                        if (extra.isNotEmpty()) merged++
                        continue
                    }
                    list = list + p.copy(id = Store.newId())
                    added++
                }
                updatePlaylists(list)
                val done = "새 플레이리스트 ${added}개, 곡이 더해진 목록 ${merged}개"
                val old = runCatching { Store.parseSettings(text) }.getOrDefault(emptyMap())
                if (old.isEmpty()) toast(done) else ask("$done. 설정도 백업한 때로 되돌릴까요?", "되돌리고 다시 열기", {}) { restoreSettings(old) }
            } catch (e: Exception) {
                toast("백업 파일을 읽지 못했어요")
            }
        }
    }

    // ================= 설정 =================
    private fun putBool(k: String, v: Boolean) = prefs.edit().putBoolean(k, v).apply()

    fun updateThemeMode(v: Int) { themeMode = v; prefs.edit().putInt("theme_mode", v).apply() }

    fun updateNight(start: Int, end: Int) {
        nightStart = (start + 24) % 24
        nightEnd = (end + 24) % 24
        prefs.edit().putInt("night_start", nightStart).putInt("night_end", nightEnd).apply()
    }

    fun updateAccent(v: Int) {
        accent = v
        prefs.edit().putInt("accent", v).apply()
        if (dynamicColor) updateDynamic(false) // 색을 직접 고르면 배경화면 색상은 끔
    }

    fun updateDynamic(v: Boolean) { dynamicColor = v; putBool("dynamic", v) }
    fun updateGlass(v: Boolean) { glass = v; putBool("glass", v) }
    /** 글래스 느낌: 투명 / 색조 */
    var glassClear by mutableStateOf(prefs.getBoolean("glass_clear", true))
    /** 기울이면 유리의 반사광이 움직임 */
    var glassTilt by mutableStateOf(prefs.getBoolean("glass_tilt", true))
    /** 노래가 나올 때 유리 속에 흐르는 빛 */
    /** 아래로 스크롤하면 막대 접기 */
    var barFold by mutableStateOf(prefs.getBoolean("bar_fold", true))
    fun updateBarFold(v: Boolean) { barFold = v; putBool("bar_fold", v) }
    var liveGlow by mutableStateOf(prefs.getBoolean("live_glow", true))
    fun updateLiveGlow(v: Boolean) { liveGlow = v; putBool("live_glow", v) }
    fun updateGlassClear(v: Boolean) { glassClear = v; putBool("glass_clear", v) }
    fun updateGlassTilt(v: Boolean) { glassTilt = v; putBool("glass_tilt", v) }
    fun updateArtColor(v: Boolean) { useArtColor = v; putBool("art_color", v) }
    fun updateHaptics(v: Boolean) { haptics = v; putBool("haptics", v) }
    fun updateResume(v: Boolean) { resumeEnabled = v; putBool("resume", v) }
    var loudMatch by mutableStateOf(prefs.getBoolean("loud_match", true))
        private set
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun updateLoudMatch(v: Boolean) { loudMatch = v; Loudness.on = v; putBool("loud_match", v) }
    var nightVol by mutableStateOf(prefs.getBoolean("night_vol", false))
        private set
    var nightVolFrom by mutableIntStateOf(prefs.getInt("night_vol_from", 22))
        private set
    var nightVolTo by mutableIntStateOf(prefs.getInt("night_vol_to", 7))
        private set
    var nightVolMax by mutableIntStateOf(prefs.getInt("night_vol_max", 40))
        private set
    fun updateNightVol(on: Boolean = nightVol, from: Int = nightVolFrom, to: Int = nightVolTo, max: Int = nightVolMax) {
        nightVol = on; nightVolFrom = (from + 24) % 24; nightVolTo = (to + 24) % 24; nightVolMax = max
        prefs.edit().putBoolean("night_vol", on).putInt("night_vol_from", nightVolFrom).putInt("night_vol_to", nightVolTo).putInt("night_vol_max", max).apply()
    }
    var weakHop by mutableStateOf(prefs.getBoolean("weak_hop", true))
        private set
    fun updateWeakHop(v: Boolean) { weakHop = v; putBool("weak_hop", v) }
    fun updateDataSaved(v: Boolean) { DataGuard.update(getApplication(), v); if (!v) loadHome() }

    // ----- 새 버전 -----
    var newVersion by mutableStateOf<Updater.Version?>(null)
        private set
    private fun checkNewVersion() {
        val day = System.currentTimeMillis() / 86_400_000L
        if (!isUnmetered() || prefs.getLong("upd_day", 0L) == day) return
        viewModelScope.launch {
            val v = withContext(Dispatchers.IO) { runCatching { Updater.check(getApplication()) } }
            if (v.isSuccess) prefs.edit().putLong("upd_day", day).apply()
            newVersion = v.getOrNull() ?: return@launch
            ask("새 버전 ${newVersion?.name}이 나왔어요", "설치", {}) { installUpdate() }
        }
    }
    fun lookForUpdate() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Updater.check(getApplication()) } }
            newVersion = r.getOrNull()
            toast(if (r.isFailure) "확인하지 못했어요. 인터넷 연결을 봐 주세요" else if (newVersion == null) "지금이 최신 버전이에요" else "새 버전 ${newVersion?.name}이 있어요")
        }
    }
    fun installUpdate() { viewModelScope.launch { Updater.install(getApplication()) { toast(it) } } }

    // ----- 다른 기기로 넘기기 -----
    fun sendTo(d: Nearby.Device, onDone: (Boolean) -> Unit) {
        val list = queue.map { e -> val u = urlOf(e.mediaId); findTrack(u) ?: Track(u, e.title, e.artist, e.art, 0L) }
        val at = queue.indexOfFirst { it.index == currentIndex }
        if (at < 0) return
        val from = (at - 20).coerceAtLeast(0)
        viewModelScope.launch {
            val ok = Nearby.send(d, list.drop(from).take(200), at - from, livePosition())
            if (ok) { controller?.pause(); toast("${d.name.substringBefore('|')}에서 이어 들어요") } else toast("넘기지 못했어요")
            onDone(ok)
        }
    }
    fun takeOffer(o: Nearby.Offer) {
        o.answer(true)
        playList(o.tracks, SEARCH_PID, o.index)
        seek(o.pos)
    }

    fun updatePrefetch(v: Boolean) { prefetch = v; putBool("prefetch", v) }
    fun updatePrefetchWifi(v: Boolean) { prefetchWifi = v; putBool("prefetch_wifi", v) }

    fun updateFontScale(v: Float) { fontScale = v; prefs.edit().putFloat("font_scale", v).apply() }

    fun updateCacheMb(v: Int) {
        cacheMb = v
        prefs.edit().putInt("cache_mb", v).apply()
        toast("앱을 완전히 껐다 켜면 적용돼요")
    }

    fun updateLowQuality(v: Boolean) { lowQuality = v; putBool("low_quality", v) }
    fun updateSkipOfftopic(v: Boolean) { skipOfftopic = v; putBool("skip_offtopic", v) }
    fun updateAutoPlayConnect(v: Boolean) { autoPlayConnect = v; putBool("auto_play_connect", v) }
    fun updateCheckUpdates(v: Boolean) { checkUpdates = v; putBool("check_updates", v) }
    fun updateLongResume(v: Boolean) { longResume = v; putBool("long_resume", v) }
    fun updateFadeMs(v: Int) { fadeMs = v; prefs.edit().putInt("fade_ms", v).apply() }

    fun finishOnboarding() { onboarded = true; putBool("onboarded", true) }
    fun showOnboardingAgain() { onboarded = false; putBool("onboarded", false) }

    override fun onCleared() {
        runCatching { cm?.unregisterNetworkCallback(netCb) }
        controller?.removeListener(listener)
        controller?.release()
        super.onCleared()
    }
}
