@file:OptIn(UnstableApi::class)

package com.example.ytplaylist

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.drawable.BitmapDrawable
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import kotlin.math.sqrt
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import android.os.Bundle
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** 유튜브 영상 URL을 재생 직전에 실제 오디오 스트림 URL로 바꿔주는 Resolver (URL 만료 대응) */
internal class YtResolver(private val lowQuality: () -> Boolean = { false }) : ResolvingDataSource.Resolver {
    private val cache = ConcurrentHashMap<String, Pair<String, Long>>()

    /** 이 곡의 저장된 스트림 주소를 버려서, 다음 재생 때 새로 뽑게 해요 (403 등으로 실패했을 때) */
    fun forget(key: String) { cache.remove(key) }

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val key = dataSpec.uri.toString()
        if (!(key.contains("youtube.com/watch") || key.contains("youtu.be/"))) return dataSpec

        // 저장되지 않은 곡만 여기까지 와요. 데이터에서는 받지 않아요
        if (DataGuard.saving && !DataGuard.allowed(key)) throw SavedOnlyException()
        val now = SystemClock.elapsedRealtime()
        val hit = cache[key]
        val resolved = if (hit != null && now - hit.second < 3 * 3600_000L) {
            hit.first
        } else {
            val url = try {
                YtRepo.resolveAudioUrl(key, lowQuality())
            } catch (e: Exception) {
                throw IOException("스트림 추출 실패: ${e.message}", e)
            }
            cache[key] = url to now
            url
        }
        return dataSpec.withUri(Uri.parse(resolved))
    }
}

/** 재생 서비스 -> 화면으로 보내는 짧은 알림 문구 */
object PlaybackEvents {
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** 데이터라서 건너뛴 곡: 원하면 그 곡(대기열 번호)부터 데이터로 */
    val skipped = MutableSharedFlow<Pair<String, Int>>(extraBufferCapacity = 4)
    /** 서비스(알림 좋아요 버튼)가 좋아요를 바꿈 -> 화면이 목록을 다시 읽음 */
    val favChangedByService = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    /** 화면이 좋아요를 바꿈 -> 알림 버튼 모양 갱신 */
    val favChangedByUi = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
}

class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private var exo: ExoPlayer? = null
    private var errorStreak = 0
    /** '다음'을 누르면 나올 곡의 자리 */
    private var comingIndex = -1
    private var blockedRun = 0
    private val resolver by lazy { YtResolver { prefs.getBoolean("low_quality", false) && isMetered() } }
    /** 주소를 새로 뽑아 한 번 더 시도한 곡 (같은 곡을 계속 재시도하지 않게) */
    private var retriedId: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences

    private val prefetchExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var prefetchWriter: CacheWriter? = null
    private lateinit var prefetchFactory: CacheDataSource.Factory

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var segments: List<LongRange> = emptyList()
    private var segmentsFor = ""
    private var lastTickAt = 0L
    private var listenedThisItem = 0L
    private var lastItemUrl = ""
    private var lastLyricIdx = -2
    private var countedThisItem = false
    private var lastStatsSave = 0L
    private var alarmRampStart = 0L
    private var alarmNotif = false
    private var deviceReady = false
    private var lastLongSave = 0L
    private var queueSig = ""
    private var expectAppend = false
    private var radioBusy = false
    private val favCommand = SessionCommand("TOGGLE_FAV", Bundle.EMPTY)
    private var favUrls: Set<String> = emptySet()
    /**
     * 0.1초마다: 음악 아닌 구간 건너뛰기, 청취 통계, 페이드 전환/알람 볼륨 조절
     * (재생 중일 때만 돌아요)
     */
    private val tick = object : Runnable {
        override fun run() {
            onTick()
            handler.postDelayed(this, 100L)
        }
    }

    /** 이어폰/블루투스가 연결되면 자동 재생 */
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = AudioFx.onDevicesChanged(this@PlaybackService)

        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            AudioFx.onDevicesChanged(this@PlaybackService)
            if (!deviceReady) {
                deviceReady = true // 등록 직전에 이미 연결돼 있던 기기는 무시
                return
            }
            if (!prefs.getBoolean("auto_play_connect", false)) return
            val types = mutableSetOf(
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_USB_HEADSET
            )
            if (Build.VERSION.SDK_INT >= 31) types.add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            val headset = addedDevices?.any { it.isSink && it.type in types } == true
            val p = exo ?: return
            if (headset && !p.isPlaying && p.mediaItemCount > 0) {
                if (p.playbackState == Player.STATE_IDLE) p.prepare()
                p.play()
                PlaybackEvents.messages.tryEmit("이어폰이 연결돼서 재생을 시작했어요")
            }
        }
    }

    /** 10초마다 '어디까지 들었는지' 저장 (이어듣기) */
    private val saveTick = object : Runnable {
        override fun run() {
            saveResume()
            handler.postDelayed(this, 10_000L)
        }
    }

    /** 앱이 꺼져 있을 때 알림/위젯/블루투스에서 '재생'을 누르면 마지막 곡부터 이어서 */
    private val sessionCallback = object : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(favCommand).build()
            return MediaSession.ConnectionResult.accept(cmds, MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == "TOGGLE_FAV") {
                toggleFavFromNotification()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
        }

        // ----- 안드로이드 오토: 플레이리스트 → 곡 -----
        private fun folder(id: String, name: String, art: String?, playlist: Boolean) = androidx.media3.common.MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(name).setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(if (playlist) MediaMetadata.MEDIA_TYPE_PLAYLIST else MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                .setArtworkUri(art?.let { Uri.parse(it) }).build()
        ).build()

        private fun song(t: Track, pid: String) = t.toMediaItem(pid).let { m ->
            m.buildUpon().setMediaMetadata(m.mediaMetadata.buildUpon().setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
            Futures.immediateFuture(LibraryResult.ofItem(folder("root", "Playlist", null, false), params))

        override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String): ListenableFuture<LibraryResult<androidx.media3.common.MediaItem>> {
            val pid = pidOf(mediaId)
            val t = Store.load(prefs).firstOrNull { it.id == pid }?.tracks?.firstOrNull { it.url == urlOf(mediaId) }
            return Futures.immediateFuture(if (t != null) LibraryResult.ofItem(song(t, pid), null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
        }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<androidx.media3.common.MediaItem>>> {
            val lists = Store.load(prefs)
            val all = if (parentId == "root") lists.filter { it.tracks.isNotEmpty() }.map { folder(it.id, it.shownName(), it.tracks.first().thumb, true) }
            else lists.firstOrNull { it.id == parentId }?.let { p -> p.tracks.map { song(it, p.id) } }.orEmpty()
            val part = all.drop((page.toLong() * pageSize).coerceIn(0, all.size.toLong()).toInt()).take(pageSize)
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(part), params))
        }

        /** 차에서 곡 하나를 고르면 그 플레이리스트 전체를 이어서 재생해요. 앱에서 보낸 목록은 그대로 */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<androidx.media3.common.MediaItem>, startIndex: Int, startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val one = mediaItems.singleOrNull()
            if (one != null && one.localConfiguration == null) {
                val said = one.requestMetadata.searchQuery
                if (said != null) {
                    // "아이유 틀어줘": 내 목록에서 먼저 찾고, 없으면 유튜브 뮤직에서
                    val out = com.google.common.util.concurrent.SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
                    io.execute {
                        val (id, l, i) = runCatching { Spoken.find(this@PlaybackService, prefs, said) }.getOrNull() ?: Triple("", emptyList(), 0)
                        if (l.isEmpty()) out.setException(UnsupportedOperationException("찾지 못했어요"))
                        else out.set(MediaSession.MediaItemsWithStartPosition(l.map { it.toMediaItem(id) }, i, 0L))
                    }
                    return out
                }
                val pl = Store.load(prefs).firstOrNull { it.id == pidOf(one.mediaId) }
                if (pl != null && pl.tracks.isNotEmpty()) {
                    val i = pl.tracks.indexOfFirst { it.url == urlOf(one.mediaId) }
                    return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(pl.tracks.map { it.toMediaItem(pl.id) }, i.coerceAtLeast(0), 0L))
                }
            }
            return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val pid = prefs.getString("resume_pid", null)
            val url = prefs.getString("resume_url", null)
            val pos = prefs.getLong("resume_pos", 0L)
            val pl = Store.load(prefs).firstOrNull { it.id == pid }
            if (pl == null || pl.tracks.isEmpty()) {
                return Futures.immediateFailedFuture(UnsupportedOperationException("재생 기록 없음"))
            }
            val idx = pl.tracks.indexOfFirst { it.url == url }
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    pl.tracks.map { it.toMediaItem(pl.id) },
                    idx.coerceAtLeast(0),
                    if (idx >= 0) pos else 0L
                )
            )
        }
    }

    companion object {
        private const val LYRIC_NOTIF = 4033
        /** 위젯 ♥ 버튼이 서비스에 바로 닿을 수 있게 */
        @Volatile var instance: PlaybackService? = null
    }

    fun isPlayingNow(): Boolean = exo?.isPlaying == true

    /** 위젯에서 누른 ♥ */
    fun toggleFavExternal() {
        handler.post { toggleFavFromNotification() }
    }

    private val makeStems = object : Runnable {
        override fun run() {
            val p = PlayerHolder.player ?: return
            if (!p.playWhenReady) return
            val now = listOfNotNull(p.currentMediaItemIndex, p.nextMediaItemIndex.takeIf { it >= 0 }).filter { it in 0 until p.mediaItemCount }.map { p.getMediaItemAt(it) }
            Stems.auto(this@PlaybackService, now.map { m -> Track(urlOf(m.mediaId), m.mediaMetadata.title?.toString().orEmpty(), m.mediaMetadata.artist?.toString().orEmpty(), m.mediaMetadata.artworkUri?.toString(), 0L) })
        }
    }

    override fun onCreate() {
        instance = this
        SongPrefs.init(this)
        SoundFx.load(this)
        super.onCreate()
        prefs = getSharedPreferences("yt", Context.MODE_PRIVATE)

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(NewPipeDownloader.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
        val upstream = ResolvingDataSource.Factory(http, resolver)

        // 자동 캐시(들은 곡 저장) <- 스트림 추출
        val autoFactory = CacheDataSource.Factory()
            .setCache(CacheProvider.get(this))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        prefetchFactory = autoFactory

        // 오프라인 저장소(읽기 전용)를 맨 앞에: 저장된 곡은 인터넷/추출 없이 바로 재생
        val playFactory = CacheDataSource.Factory()
            .setCache(CacheProvider.getPinned(this))
            .setCacheWriteDataSinkFactory(null)
            .setUpstreamDataSourceFactory(autoFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        // 한 곡을 통째로 미리 받아 캐시되도록 버퍼를 길게 (최대 10분)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 600_000, 2_500, 5_000)
            .setTargetBufferBytes(64 * 1024 * 1024)
            .build()

        // 재생되는 소리를 비주얼라이저로도 흘려보내요 (Spectrum)
        val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): androidx.media3.exoplayer.audio.AudioSink =
                StemSink(androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(androidx.media3.exoplayer.audio.TeeAudioProcessor(Loudness.sink), SoundFx.Processor(), androidx.media3.exoplayer.audio.TeeAudioProcessor(Spectrum.sink)))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build())

            override fun buildAudioRenderers(
                context: android.content.Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean, audioSink: androidx.media3.exoplayer.audio.AudioSink, eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener, out: ArrayList<androidx.media3.exoplayer.Renderer>
            ) { out.add(SongAudioRenderer(context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink)) }
        }

        val player = ExoPlayer.Builder(this, renderers)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(playFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo = player
        PlayerHolder.player = player

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                handler.removeCallbacks(saveTick)
                handler.removeCallbacks(tick)
                if (isPlaying) {
                    errorStreak = 0
                    retriedId = null
                    handler.postDelayed(saveTick, 10_000L)
                    lastTickAt = 0L
                    handler.post(tick)
                    if (alarmNotif) {
                        // 미디어 알림이 자리를 잡은 뒤 알람 알림 정리
                        handler.postDelayed({ cancelAlarmNotif() }, 3_000L)
                        handler.postDelayed({ cancelAlarmNotif() }, 10_000L)
                    }
                } else {
                    saveResume()
                    Stats.save(prefs)
                }
                updateWidget()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled) freshShuffle(player)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
                val n = player.mediaItemCount
                val sig = if (n == 0) "0" else "$n|${player.getMediaItemAt(0).mediaId}|${player.getMediaItemAt(n - 1).mediaId}"
                val oldN = queueSig.substringBefore('|').toIntOrNull() ?: 0
                val changed = sig != queueSig
                queueSig = sig
                if (expectAppend) {
                    expectAppend = false
                    return
                }
                // 새 목록이 들어왔고 셔플 중이면: 매번 새로운 무작위 순서
                if (changed && player.shuffleModeEnabled && abs(n - oldN) > 1) freshShuffle(player)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) { handler.removeCallbacks(makeStems); handler.postDelayed(makeStems, 5_000) }
                if (playWhenReady) handler.post { hopIfUnsaved() }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                handler.removeCallbacks(stall)
                if (playbackState == Player.STATE_BUFFERING) handler.postDelayed(stall, 12_000L)
                if (playbackState == Player.STATE_ENDED) maybeExtendQueue(atEnd = true)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (lastItemUrl.isNotEmpty()) Loudness.songDone(lastItemUrl)
                // 데이터(또는 인터넷 없음)인데 저장 안 된 곡이면 저장된 곡으로 바로 넘어가요
                if (mediaItem != null && player.playWhenReady && DataGuard.savedOnly && !DataGuard.canPlay(this@PlaybackService, urlOf(mediaItem.mediaId))) {
                    lastItemUrl = ""
                    handler.post { hopIfUnsaved() }
                    return
                }
                handler.post { onTick() }
                // 다시 안 듣기로 한 곡: 저절로 넘어왔거나 '다음'으로 왔을 때만 건너뛰어요 (직접 고르면 재생)
                val byNext = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && player.currentMediaItemIndex == comingIndex)
                comingIndex = player.nextMediaItemIndex
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) SleepTimer.onSongDone()
                if (byNext && mediaItem != null && (Blocked.has(urlOf(mediaItem.mediaId)) || Blocked.hasArtist(mediaItem.mediaMetadata.artist)) && player.hasNextMediaItem() && blockedRun < player.mediaItemCount) {
                    blockedRun++
                    handler.post { player.seekToNextMediaItem() }
                } else blockedRun = 0
                updateFavButton()
                maybeExtendQueue(atEnd = false)
                // 방금 곡: 일찍 넘겼으면 '건너뜀', 끝까지 갔으면 '다 들음' + 소리 세기 기록
                val prev = lastItemUrl
                if (prev.isNotEmpty()) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && listenedThisItem < 30_000L) SongPrefs.markSkip(prev)
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) SongPrefs.markDone(prev)
                }
                // 반주 저절로 만들기: 바로 넘기는 곡은 빼려고 조금 있다가
                handler.removeCallbacks(makeStems); handler.postDelayed(makeStems, 5_000)
                lastLyricIdx = -2
                lastItemUrl = mediaItem?.mediaId?.let { urlOf(it) } ?: ""
                listenedThisItem = 0L
                countedThisItem = false
                val newUrl = mediaItem?.mediaId?.let { urlOf(it) } ?: ""
                if (AbLoop.url.isNotEmpty() && AbLoop.url != newUrl) AbLoop.clear()
                // 긴 곡이면 지난번 들은 곳부터
                if (newUrl.isNotEmpty() && prefs.getBoolean("long_resume", true) &&
                    reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                ) {
                    val saved = LongPositions.get(prefs, newUrl)
                    if (saved > 30_000L) {
                        player.seekTo(saved)
                        PlaybackEvents.messages.tryEmit("지난번 들은 ${fmtTime(saved)}부터 이어서 재생해요")
                    } else {
                        startAtSaved(player, newUrl, reason)
                    }
                } else if (newUrl.isNotEmpty()) {
                    startAtSaved(player, newUrl, reason)
                }
                saveResume()
                updateWidget()
                schedulePrefetch()
                loadSegments()
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                updateWidget()
                loadWidgetArt(mediaMetadata.artworkUri?.toString())
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioFx.attach(applicationContext, audioSessionId)
                SoundFx.attach(audioSessionId)
            }

            // 추출에 실패한 곡은 건너뛰기 (재생 중일 때만, 연속 5회 실패 시 중단)
            override fun onPlayerError(error: PlaybackException) {
                val item = player.currentMediaItem
                val id = item?.mediaId
                // 데이터라서 못 받는 곡: 실패로 치지 않고 저장된 곡으로
                if (id != null && DataGuard.savedOnly) {
                    val mine = DataGuard.canPlay(this@PlaybackService, urlOf(id))
                    if (!mine) { if (player.playWhenReady) hopIfUnsaved(); return }
                    // 지금 곡은 저장돼 있는데 다음 곡 때문에 난 오류
                    var c: Throwable? = error
                    while (c != null && c !is SavedOnlyException) c = c.cause
                    if (c != null) {
                        val near = player.duration == C.TIME_UNSET || player.duration - player.currentPosition < 3000L
                        if (near && player.playWhenReady) hop("데이터라서 저장된 곡만 재생해요", true) else player.prepare()
                        return
                    }
                }
                // 1) 처음 실패한 곡은 주소를 새로 뽑아 같은 자리에서 한 번 더
                if (item != null && id != retriedId) {
                    retriedId = id
                    resolver.forget(item.localConfiguration?.uri?.toString() ?: "")
                    val pos = player.currentPosition
                    player.prepare()
                    player.seekTo(pos)
                    if (player.playWhenReady) player.play()
                    return
                }
                // 2) 그래도 안 되면 이유를 알려 주고 다음 곡으로
                val title = item?.mediaMetadata?.title?.toString()?.take(20) ?: ""
                PlaybackEvents.messages.tryEmit("이 곡을 불러오지 못했어요 ($title) · ${playErrorReason(error)}")
                if (player.playWhenReady && ++errorStreak <= 5 && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })
        player.skipSilenceEnabled = prefs.getBoolean("skip_silence", false)
        AudioFx.attach(applicationContext, player.audioSessionId)
        SoundFx.attach(player.audioSessionId)
        handler.post(extraTick)

        session = MediaLibrarySession.Builder(this, player, sessionCallback)
            .build()

        runCatching { getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(deviceCallback, handler) }
        reloadFavs()
        updateFavButton()
        scope.launch {
            PlaybackEvents.favChangedByUi.collect {
                reloadFavs()
                updateFavButton()
            }
        }
    }

    // ---------------- 저장된 곡으로 이어가기 ----------------
    private var hopNoteAt = -600_000L

    private fun hopIfUnsaved() {
        val p = exo ?: return
        val u = item0Url(p)
        if (!DataGuard.savedOnly || !p.playWhenReady || u.isEmpty() || DataGuard.canPlay(this, u)) return
        // 이미 끝까지 받아 둔 곡은 마저 들어요
        if (p.playbackState == Player.STATE_READY && p.duration != C.TIME_UNSET && p.bufferedPosition >= p.duration - 1500L) return
        hop(if (DataGuard.saving) "데이터라서 저장된 곡만 재생해요" else "인터넷이 없어서 저장된 곡으로 이어가요", true)
    }

    /** 신호가 약해서 12초 넘게 멈춰 있으면 */
    private val stall = Runnable {
        val p = exo ?: return@Runnable
        if (p.playbackState == Player.STATE_BUFFERING && p.playWhenReady && prefs.getBoolean("weak_hop", true) && (!DataGuard.isSaved(this, item0Url(p)) || (p.duration != C.TIME_UNSET && p.duration - p.currentPosition < 2000L)))
            hop("신호가 약해서 저장된 곡으로 이어가요", false)
    }

    /** 순서상 다음에 있는 저장된 곡으로. 대기열에 없으면 내 목록에서 저장된 곡을 골라 이어 붙여요 */
    private fun hop(why: String, must: Boolean) {
        val p = exo ?: return
        val tl = p.currentTimeline
        val loop = if (p.repeatMode == Player.REPEAT_MODE_OFF) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ALL
        val from = p.currentMediaItemIndex
        // 못 튼 곡이 지금 곡이면 그 곡, 지금 곡이 끝나가는 거면 다음 곡
        val want = if (DataGuard.canPlay(this, item0Url(p))) p.nextMediaItemIndex else from
        var i = from
        var hit = -1
        for (k in 0 until p.mediaItemCount) {
            i = tl.getNextWindowIndex(i, loop, p.shuffleModeEnabled)
            if (i == C.INDEX_UNSET || i == from) break
            val m = p.getMediaItemAt(i)
            if (DataGuard.isSaved(this, urlOf(m.mediaId)) && !Blocked.has(urlOf(m.mediaId)) && !Blocked.hasArtist(m.mediaMetadata.artist)) { hit = i; break }
        }
        if (hit < 0) {
            val here = (0 until p.mediaItemCount).map { urlOf(p.getMediaItemAt(it).mediaId) }.toSet()
            val add = Store.load(prefs).flatMap { l -> l.tracks.map { l.id to it } }.distinctBy { it.second.url }
                .filter { (_, t) -> t.url !in here && !Blocked.has(t.url) && !Blocked.hasArtist(t.artist) && DataGuard.isSaved(this, t.url) }.shuffled().take(40)
            if (add.isEmpty()) {
                if (must) { p.pause(); if (DataGuard.saving) PlaybackEvents.skipped.tryEmit("저장된 곡이 없어서 멈췄어요" to want) else PlaybackEvents.messages.tryEmit("저장된 곡이 없어요. 와이파이에서 목록을 저장해 두면 여기서도 들을 수 있어요") }
                return
            }
            hit = p.mediaItemCount
            expectAppend = true
            p.addMediaItems(add.map { (id, t) -> t.toMediaItem(id) })
        }
        lastItemUrl = ""
        p.seekTo(hit, 0L)
        p.prepare()
        val now = SystemClock.elapsedRealtime()
        if (now - hopNoteAt > 5 * 60_000L || !must) { hopNoteAt = now; if (DataGuard.saving && want >= 0) PlaybackEvents.skipped.tryEmit(why to want) else PlaybackEvents.messages.tryEmit(why) }
    }

    // ---------------- 완전 무작위 셔플 ----------------
    /** 지금 곡을 맨 앞에 두고 나머지는 매번 새로 섞어요 */
    private fun freshShuffle(p: ExoPlayer) {
        val n = p.mediaItemCount
        if (n < 2) return
        val cur = p.currentMediaItemIndex.coerceIn(0, n - 1)
        val rnd = Random(System.nanoTime() xor java.security.SecureRandom().nextLong())
        val others = (0 until n).filter { it != cur }
        val urlAt = { i: Int -> urlOf(p.getMediaItemAt(i).mediaId) }
        val rest = when {
            // 건너뛴 곡 기억: 자주 넘긴 곡은 뒤로, 끝까지 듣는 곡은 앞으로 (확률적으로)
            prefs.getBoolean("smart_shuffle", true) -> ShuffleSmart.weightedOrder(others, urlAt, rnd)
            else -> others.shuffled(rnd)
        }.let { order ->
            if (!prefs.getBoolean("artist_gap", true)) order else {
                val names = Array(n) { i -> TitleClean.artist(p.getMediaItemAt(i).mediaMetadata.artist?.toString() ?: "").lowercase() }
                ShuffleSmart.spread(order, names[cur]) { names[it] }
            }
        }
        val arr = IntArray(n)
        arr[0] = cur
        rest.forEachIndexed { i, v -> arr[i + 1] = v }
        p.setShuffleOrder(DefaultShuffleOrder(arr, rnd.nextLong()))
    }

    // ---------------- 비슷한 곡 이어 재생 ----------------
    private fun maybeExtendQueue(atEnd: Boolean) {
        val p = exo ?: return
        val force = prefs.getBoolean("radio_force", false)
        if (!force) {
            if (!prefs.getBoolean("autoplay_related", true)) return
            if (p.repeatMode != Player.REPEAT_MODE_OFF) return
            if (p.hasNextMediaItem()) return
        }
        if (radioBusy) return
        // 데이터·오프라인: 추천을 받지 않고, 대기열이 끝나면 저장된 곡으로 이어요
        if (DataGuard.savedOnly) {
            if (force) prefs.edit().putBoolean("radio_force", false).apply()
            if (atEnd) hop("저장된 곡으로 이어가요", false)
            return
        }
        val item = p.currentMediaItem ?: return
        val url = urlOf(item.mediaId)
        if (videoIdOf(url) == null) return
        radioBusy = true
        if (force) prefs.edit().putBoolean("radio_force", false).apply()
        val existing = (0 until p.mediaItemCount).map { urlOf(p.getMediaItemAt(it).mediaId) }.toSet()
        io.execute {
            val tracks = runCatching { YtRepo.related(url) }.getOrDefault(emptyList())
                .filter { it.url !in existing && !Blocked.has(it.url) && !Blocked.hasArtist(it.artist) }
                .distinctBy { it.url }
                .take(12)
            handler.post {
                radioBusy = false
                val pl = exo ?: return@post
                if (tracks.isEmpty()) return@post
                val start = pl.mediaItemCount
                expectAppend = true
                pl.addMediaItems(tracks.map { it.toMediaItem(RADIO_PID) })
                if (pl.shuffleModeEnabled) {
                    // 새 곡은 지금까지 순서 뒤에 이어 붙여요
                    val order = ArrayList<Int>()
                    val tl = pl.currentTimeline
                    var i = tl.getFirstWindowIndex(true)
                    while (i != C.INDEX_UNSET && order.size < pl.mediaItemCount) {
                        if (i < start) order.add(i)
                        i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
                    }
                    for (k in start until pl.mediaItemCount) order.add(k)
                    if (order.size == pl.mediaItemCount) {
                        expectAppend = true
                        pl.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), Random.nextLong()))
                    }
                }
                PlaybackEvents.messages.tryEmit("비슷한 곡 ${tracks.size}개를 이어서 재생해요")
                if (atEnd || pl.playbackState == Player.STATE_ENDED) {
                    pl.seekTo(start, 0L)
                    pl.prepare()
                    pl.play()
                }
            }
        }
    }

    // ---------------- 알림·잠금화면 좋아요 버튼 ----------------
    private fun reloadFavs() {
        favUrls = Store.load(prefs).firstOrNull { it.id == FAV_ID }?.tracks?.map { it.url }?.toSet() ?: emptySet()
    }

    private fun updateFavButton() {
        val s = session ?: return
        val url = exo?.currentMediaItem?.mediaId?.let { urlOf(it) } ?: ""
        val on = url.isNotEmpty() && url in favUrls
        val btn = CommandButton.Builder()
            .setDisplayName(if (on) "좋아요 취소" else "좋아요")
            .setIconResId(if (on) R.drawable.ic_fav_on else R.drawable.ic_fav_off)
            .setSessionCommand(favCommand)
            .build()
        runCatching { s.setCustomLayout(listOf(btn)) }
        updateWidget()
    }

    private fun toggleFavFromNotification() {
        val p = exo ?: return
        val item = p.currentMediaItem ?: return
        val url = urlOf(item.mediaId)
        val all = Store.load(prefs).toMutableList()
        var fav = all.firstOrNull { it.id == FAV_ID } ?: Playlist(FAV_ID, "좋아요", "", emptyList()).also { all.add(0, it) }
        val on = fav.tracks.any { it.url == url }
        val track = all.flatMap { it.tracks }.firstOrNull { it.url == url } ?: Track(
            url,
            item.mediaMetadata.title?.toString().orEmpty(),
            item.mediaMetadata.artist?.toString().orEmpty(),
            item.mediaMetadata.artworkUri?.toString(),
            p.duration.takeIf { it != C.TIME_UNSET }?.div(1000) ?: 0L
        )
        fav = fav.copy(tracks = if (on) fav.tracks.filterNot { it.url == url } else listOf(track) + fav.tracks)
        val updated = all.map { if (it.id == FAV_ID) fav else it }
        Store.save(prefs, updated)
        favUrls = fav.tracks.map { it.url }.toSet()
        updateFavButton()
        PlaybackEvents.favChangedByService.tryEmit(Unit)
        PlaybackEvents.messages.tryEmit(if (on) "좋아요를 취소했어요" else "좋아요에 추가했어요")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AlarmScheduler.ACTION_ALARM) {
            startAlarmForeground()
            startAlarmPlayback()
            AlarmScheduler.schedule(this) // 다음 날 알람 다시 예약
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    // ---------------- 알람 ----------------
    private fun startAlarmForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel("alarm", "음악 알람", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "alarm")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("음악 알람")
            .setContentText("좋은 아침이에요. 음악을 틀고 있어요")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(open)
            .build()
        ServiceCompat.startForeground(
            this, 2001, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        )
        alarmNotif = true
    }

    private fun cancelAlarmNotif() {
        if (!alarmNotif) return
        getSystemService(NotificationManager::class.java)?.cancel(2001)
        alarmNotif = false
    }

    private fun startAlarmPlayback() {
        val p = exo ?: return
        val all = Store.load(prefs)
        val pid = prefs.getString("alarm_pid", null)
        val pl = all.firstOrNull { it.id == pid && it.tracks.isNotEmpty() }
            ?: all.firstOrNull { it.tracks.isNotEmpty() } ?: return
        p.shuffleModeEnabled = true
        p.setMediaItems(pl.tracks.map { it.toMediaItem(pl.id) }, Random.nextInt(pl.tracks.size), 0L)
        p.volume = 0.08f
        alarmRampStart = SystemClock.elapsedRealtime()
        p.prepare()
        p.play()
    }

    // ---------------- 0.1초 타이머 ----------------
    private fun onTick() {
        val p = exo ?: return
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastTickAt == 0L) 0L else (now - lastTickAt).coerceAtMost(1000L)
        lastTickAt = now
        val pos = p.currentPosition
        val dur = p.duration

        // 0) 다음 곡이 저장 안 된 곡이면, 끝나기 직전에 저장된 곡으로 바로 이어요 (빈 곡을 기다리며 멈추지 않게)
        if (DataGuard.savedOnly && p.isPlaying && dur != C.TIME_UNSET && dur - pos in 0L..350L && p.repeatMode != Player.REPEAT_MODE_ONE && !SleepTimer.endOfTrack) {
            val n = p.nextMediaItemIndex
            if (n != C.INDEX_UNSET && !DataGuard.canPlay(this, urlOf(p.getMediaItemAt(n).mediaId))) {
                SongPrefs.markDone(item0Url(p))
                SleepTimer.onSongDone()
                hop("데이터라서 저장된 곡만 재생해요".takeIf { DataGuard.saving } ?: "인터넷이 없어서 저장된 곡으로 이어가요", true)
                return
            }
        }

        // 1) 뮤직비디오의 음악 아닌 구간 건너뛰기
        if (prefs.getBoolean("skip_offtopic", true)) {
            val seg = segments.firstOrNull { pos >= it.first && pos < it.last - 500 }
            if (seg != null) {
                p.seekTo(seg.last)
                PlaybackEvents.messages.tryEmit("음악이 아닌 구간을 건너뛰었어요")
                return
            }
        }

        // 1-1) 이 곡에서 빼 둔 부분 건너뛰기
        val cut = item0Url(p).let { u -> if (SongPrefs.cuts.containsKey(u)) SongPrefs.cutsOf(u).firstOrNull { pos >= it.first && pos < it.last - 300 } else null }
        if (cut != null) {
            if (dur != C.TIME_UNSET && cut.last >= dur - 1500L && p.hasNextMediaItem() && p.repeatMode != Player.REPEAT_MODE_ONE) p.seekToNextMediaItem()
            else p.seekTo(if (dur != C.TIME_UNSET) cut.last.coerceAtMost(dur) else cut.last)
            return
        }

        // 1-2) A-B 구간 반복
        if (AbLoop.active && item0Url(p) == AbLoop.url && pos >= AbLoop.b) {
            p.seekTo(AbLoop.a)
            return
        }

        // 1-3) 긴 곡 위치 기억 (5초마다)
        if (dur != C.TIME_UNSET && dur > 10 * 60_000L && now - lastLongSave > 5_000L) {
            lastLongSave = now
            val u = item0Url(p)
            if (u.isNotEmpty()) {
                LongPositions.put(prefs, u, if (pos > 30_000L && dur - pos > 60_000L) pos else 0L)
            }
        }

        if (dt > 0 && prefs.getBoolean("ear_break", false)) EarBreak.tick(this, now, dt)

        // 2) 청취 통계 (30초 이상 들으면 1회로 셈)
        val item = p.currentMediaItem
        if (item != null && dt > 0) {
            listenedThisItem += dt
            val count = !countedThisItem && listenedThisItem >= 30_000L
            if (count) {
                countedThisItem = true
            }
            val md = p.mediaMetadata
            Stats.addListen(
                prefs, urlOf(item.mediaId), pidOf(item.mediaId),
                md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), md.artworkUri?.toString(),
                dt, count
            )
            if (now - lastStatsSave > 30_000L) {
                Stats.save(prefs)
                lastStatsSave = now
            }
        }

        // 3) 볼륨: 곡 처음/끝 페이드 + 알람 볼륨 서서히 키우기
        if (!SleepTimer.fading) {
            var v = 1f
            val fade = prefs.getInt("fade_ms", 0)
            if (fade > 0) {
                if (pos < fade) v = min(v, pos / fade.toFloat())
                if (dur != C.TIME_UNSET && dur > 0 && dur - pos < fade) v = min(v, (dur - pos) / fade.toFloat())
            }
            if (alarmRampStart > 0L) {
                val r = (now - alarmRampStart) / 40_000f
                if (r >= 1f) alarmRampStart = 0L else v = min(v, 0.08f + 0.92f * r)
            }
            Tone.watchVolume(this)
            PlayerHolder.gain = Loudness.gain(item0Url(p)) * NightVolume.gain(this, prefs)
            v = (v * PlayerHolder.gain).coerceIn(0f, 1f)
            if (abs(p.volume - v) > 0.01f) p.volume = v
        }
    }

    /** 곡마다 정해 둔 시작 지점부터 */
    private fun startAtSaved(player: Player, url: String, reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        val st = SongPrefs.startMs[url] ?: return
        if (st > 0 && player.currentPosition < st) player.seekTo(st)
    }

    /**
     * 0.1초마다 (재생 중일 때만): 잠금화면 가사 한 줄
     */
    private val extraTick = object : Runnable {
        override fun run() {
            val p = exo
            var next = 500L
            if (p != null && p.isPlaying) {
                next = 100L
                // 잠금화면 가사
                if (prefs.getBoolean("lock_lyrics", false)) updateLyricNotif(p)
            } else if (lastLyricIdx != -2) {
                getSystemService(NotificationManager::class.java)?.cancel(LYRIC_NOTIF)
                lastLyricIdx = -2
            }
            handler.postDelayed(this, next)
        }
    }

    /** 지금 부르는 가사 한 줄을 조용한 알림으로 (잠금화면에도 보여요) */
    private fun updateLyricNotif(p: Player) {
        val url = item0Url(p)
        val lines = LyricsBridge.lines
        if (LyricsBridge.url != url || lines.isEmpty()) return
        val pos = p.currentPosition + (SongPrefs.lyricOffset[url] ?: 0L) + 250L
        val idx = lines.indexOfLast { it.ms <= pos }
        if (idx == lastLyricIdx) return
        lastLyricIdx = idx
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("lyrics") == null) {
            nm.createNotificationChannel(
                android.app.NotificationChannel("lyrics", "잠금화면 가사", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
            )
        }
        val line = lines.getOrNull(idx)?.text?.ifBlank { "♪" } ?: "♪"
        val nextLine = lines.getOrNull(idx + 1)?.text.orEmpty()
        val n = androidx.core.app.NotificationCompat.Builder(this, "lyrics")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(line)
            .setContentText(nextLine)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this, 7, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        runCatching { nm.notify(LYRIC_NOTIF, n) }
    }

    /** 모바일 데이터처럼 요금이 드는 연결인지 */
    private fun isMetered(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }

    private fun item0Url(p: Player): String = p.currentMediaItem?.mediaId?.let { urlOf(it) } ?: ""

    private fun loadSegments() {
        val item = exo?.currentMediaItem ?: return
        val id = videoIdOf(urlOf(item.mediaId))
        if (id == null) {
            segments = emptyList()
            segmentsFor = ""
            return
        }
        if (segmentsFor == id) return
        segmentsFor = id
        segments = emptyList()
        if (!prefs.getBoolean("skip_offtopic", true)) return
        io.execute {
            val s = SponsorBlock.fetch(id)
            handler.post { if (segmentsFor == id) { segments = s; if (s.isEmpty() && DataGuard.savedOnly) segmentsFor = "" } }
        }
    }

    private fun loadWidgetArt(uri: String?) {
        if (uri == null) return
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try {
                    val req = ImageRequest.Builder(this@PlaybackService).data(uri).size(192).allowHardware(false).build()
                    (applicationContext.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
                } catch (e: Exception) {
                    null
                }
            }
            if (bmp != null) {
                WidgetUpdater.art = bmp
                updateWidget()
            }
        }
    }

    private fun saveResume() {
        val p = exo ?: return
        if (p.mediaItemCount == 0) return
        val item = p.currentMediaItem ?: return
        val pid = pidOf(item.mediaId)
        if (pid.isEmpty()) return
        prefs.edit()
            .putString("resume_pid", pid)
            .putString("resume_url", urlOf(item.mediaId))
            .putLong("resume_pos", p.currentPosition)
            .putString("lp_$pid", "${p.currentPosition}|${urlOf(item.mediaId)}") // 목록마다 듣던 자리
            .apply()
    }

    private fun updateWidget() {
        val p = exo ?: return
        val url = p.currentMediaItem?.let { urlOf(it.mediaId) }
        runCatching {
            WidgetUpdater.update(
                this,
                p.mediaMetadata.title?.toString().orEmpty(),
                p.mediaMetadata.artist?.toString().orEmpty(),
                p.isPlaying,
                url != null && url in favUrls
            )
        }
    }

    /** 다음 곡을 미리 캐시에 받아두기 (곡 사이 끊김 방지, 오프라인에 강해짐) */
    private fun schedulePrefetch() {
        prefetchWriter?.cancel()
        val p = exo ?: return
        if (!prefs.getBoolean("prefetch", true) || DataGuard.savedOnly) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val net = cm.activeNetwork ?: return
        val caps = cm.getNetworkCapabilities(net) ?: return
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return
        if (prefs.getBoolean("prefetch_wifi", false) && cm.isActiveNetworkMetered) return

        val idx = p.nextMediaItemIndex
        if (idx == C.INDEX_UNSET) return
        val uri = p.getMediaItemAt(idx).localConfiguration?.uri ?: return
        val key = uri.toString()
        if (CacheProvider.isFullyCached(CacheProvider.get(this), key) ||
            CacheProvider.isFullyCached(CacheProvider.getPinned(this), key)
        ) return

        prefetchExecutor.execute {
            val writer = CacheWriter(prefetchFactory.createDataSource(), DataSpec(uri), null, null)
            prefetchWriter = writer
            try {
                writer.cache()
            } catch (e: Exception) {
                // 실패해도 재생에는 영향 없음
            } finally {
                if (prefetchWriter === writer) prefetchWriter = null
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        instance = null
        saveResume()
        Stats.save(prefs)
        runCatching { getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(deviceCallback) }
        scope.cancel()
        io.shutdownNow()
        handler.removeCallbacksAndMessages(null)
        SleepTimer.cancel()
        prefetchWriter?.cancel()
        prefetchExecutor.shutdownNow()
        handler.removeCallbacks(makeStems)
        PlayerHolder.player = null
        AudioFx.release()
        SoundFx.release()
        handler.removeCallbacks(extraTick)
        Loudness.songDone(lastItemUrl)
        getSystemService(NotificationManager::class.java)?.cancel(LYRIC_NOTIF)
        session?.run {
            player.release()
            release()
        }
        session = null
        exo = null
        super.onDestroy()
    }
}
