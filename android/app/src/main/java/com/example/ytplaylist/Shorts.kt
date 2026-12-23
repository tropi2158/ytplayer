@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.ytplaylist

import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 한 곡에서 들려주는 길이 */
private const val CLIP = 25_000L

/**
 * 훑어듣기: 쇼츠처럼 위로 밀며 새 노래의 후렴을 들어요.
 * 공식 뮤직비디오가 있으면 화면 가득 영상으로, 없으면 커버로 보여줘요.
 */
@Composable
fun ShortsScreen(vm: MainViewModel, onArtist: (String) -> Unit, onExit: () -> Unit) {
    // 영상이 주인공이라 앱 테마와 상관없이 늘 어둡게
    MaterialTheme(colorScheme = remember { monoScheme(true) }, typography = MaterialTheme.typography) { ShortsBody(vm, onArtist, onExit) }
}

@Composable
private fun ShortsBody(vm: MainViewModel, onArtist: (String) -> Unit, onExit: () -> Unit) {
    androidx.activity.compose.BackHandler { onExit() }
    val win = (LocalContext.current as? android.app.Activity)?.window
    DisposableEffect(win) {
        val c = win?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        val was = c?.isAppearanceLightStatusBars ?: false
        c?.isAppearanceLightStatusBars = false
        onDispose { c?.isAppearanceLightStatusBars = was }
    }
    val list = vm.shorts
    val wasPlaying = remember { vm.isPlaying }
    var full by remember { mutableStateOf(false) }
    // 원래 듣던 곡은 멈춰 두고, 나가면 이어서
    DisposableEffect(Unit) {
        if (vm.isPlaying) vm.togglePlay()
        onDispose { if (wasPlaying && !full && !vm.isPlaying) vm.togglePlay() }
    }
    // 데이터에서는 한 번 물어보고, 영상 없이 소리와 커버로만
    var go by remember { mutableStateOf(false) }
    val ok = !DataGuard.savedOnlyUi || go && !DataGuard.offline
    if (ok) DataGuard.Browse()
    LaunchedEffect(ok) { if (ok && list.isEmpty()) vm.loadShorts() }
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    var picking by remember { mutableStateOf<Track?>(null) }
    var liked by remember { mutableStateOf<Track?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            when {
                DataGuard.offline -> Center { EmptyState(Icons.Default.WifiOff, "인터넷이 필요해요", "훑어듣기는 새 노래를 받아 와야 해요") }
                !ok -> Center {
                    EmptyState(Icons.Default.Swipe, "데이터로 훑어들을까요?", "영상 없이 소리와 커버만 받아서 한 곡에 1~2MB쯤 써요", action = { Button(onClick = { go = true }) { Text("데이터로 듣기") } })
                }
                list.isEmpty() && vm.shortsWhy != null -> Center {
                    EmptyState(Icons.Default.Refresh, "노래를 가져오지 못했어요", vm.shortsWhy, action = { Button(onClick = { vm.loadShorts() }) { Text("다시 불러오기") } })
                }
                list.isEmpty() -> Center { CircularProgressIndicator() }
                else -> {
                    val pager = rememberPagerState { list.size }
                    val scope = rememberCoroutineScope()
                    // 끝에 가까워지면 더 가져와요. 방금 좋아한 곡이 있으면 그 곡과 비슷한 노래로
                    LaunchedEffect(pager.currentPage, list.size) { if (pager.currentPage >= list.size - 5) { vm.loadShorts(liked); liked = null } }
                    val tick = rememberTick()
                    LaunchedEffect(pager.settledPage) { if (pager.settledPage > 0) tick() }
                    VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { list[it].url }) { i ->
                        val t = list[i]
                        ShortPage(
                            vm, t, active = pager.settledPage == i, first = i == 0,
                            offset = { (pager.currentPage - i) + pager.currentPageOffsetFraction },
                            onLike = { if (!vm.isFavorite(t.url)) liked = t; vm.toggleFavorite(t) }, onPick = { picking = t },
                            onFull = { full = true; onExit(); vm.startRadio(t, quiet = true) },
                            onArtist = { onExit(); onArtist(t.artist) },
                            onSkip = { if (i + 1 < list.size) scope.launch { pager.animateScrollToPage(i + 1) } }
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("훑어듣기", style = MaterialTheme.typography.titleLarge.copy(shadow = SOFT), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onExit) { Icon(Icons.Default.Close, "닫기") }
            }
        }
    }
    picking?.let { t -> PickTargetSheet(vm, "", listOf(t), onDismiss = { picking = null }) { picking = null } }
}

private val SOFT = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 14f)

@Composable
private fun Center(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }

@Composable
private fun ShortPage(vm: MainViewModel, t: Track, active: Boolean, first: Boolean, offset: () -> Float, onLike: () -> Unit, onPick: () -> Unit, onFull: () -> Unit, onArtist: () -> Unit, onSkip: () -> Unit) {
    val ctx = LocalContext.current
    var hold by remember { mutableStateOf(false) } // 눌러서 멈춤
    var ready by remember { mutableStateOf(false) }
    var video by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var ratio by remember { mutableFloatStateOf(16f / 9f) }
    var at by remember { mutableFloatStateOf(0f) }
    var heart by remember { mutableIntStateOf(0) }
    val player = remember {
        ExoPlayer.Builder(ctx)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(8_000, 20_000, 700, 1_500).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
    }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_READY) ready = true }
            override fun onRenderedFirstFrame() { video = true }
            override fun onVideoSizeChanged(s: VideoSize) { if (s.width > 0 && s.height > 0) ratio = s.width.toFloat() / s.height }
            override fun onPlayerError(e: PlaybackException) { failed = playErrorReason(e) }
        }
        player.addListener(l)
        onDispose { player.release() }
    }
    var from by remember { mutableLongStateOf(0L) }
    // 다음 장까지 미리 준비해 두고, 보고 있는 장만 소리를 내요
    LaunchedEffect(Unit) {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val mv = if (SongMatch.isVideo(t) || DataGuard.saving) null else runCatching { Ytm.video(t) }.getOrNull()
                val use = mv ?: t
                val clip = YtRepo.resolveClip(use.url)
                val ly = runCatching { (Lyrics.fetch(t.url, t.title, t.artist, t.durationSec) as? LyricsState.Synced)?.lines }.getOrNull().orEmpty()
                // 뮤직비디오는 앞에 대사가 있어서 음원과 길이가 다르면, 그만큼 뒤로 밀어요
                val shift = if (mv != null && t.durationSec > 0) (mv.durationSec - t.durationSec).coerceIn(0, 40) * 500 else 0L
                Triple(clip, SongMatch.isVideo(use), Hook.start(ly, t.durationSec * 1000) + shift)
            }
        }
        val (clip, moving, start) = r.getOrElse { failed = friendlyError(it); return@LaunchedEffect }
        val http = DefaultHttpDataSource.Factory().setUserAgent(NewPipeDownloader.USER_AGENT)
        val f = ProgressiveMediaSource.Factory(http)
        val sound = f.createMediaSource(MediaItem.fromUri(clip.first))
        val pic = clip.second.takeIf { moving && !DataGuard.saving }
        from = start
        player.setMediaSource(if (pic != null) MergingMediaSource(f.createMediaSource(MediaItem.fromUri(pic)), sound) else sound, start)
        player.prepare()
    }
    LaunchedEffect(active, hold) { player.playWhenReady = active && !hold }
    // 다른 앱으로 나가거나 화면을 끄면 멈춰요
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(life, active) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && active) hold = true }
        life.lifecycle.addObserver(o)
        onDispose { life.lifecycle.removeObserver(o) }
    }
    // 못 트는 곡은 잠깐 알려주고 알아서 다음으로
    LaunchedEffect(active, failed) { if (active && failed != null) { delay(900); onSkip() } }
    LaunchedEffect(active) {
        if (!active) { if (player.currentPosition != from) player.seekTo(from); hold = false; at = 0f; return@LaunchedEffect }
        while (true) {
            val p = player.currentPosition - from
            at = (p / CLIP.toFloat()).coerceIn(0f, 1f)
            // 처음과 끝은 부드럽게, 끝나면 다시 처음부터
            player.volume = (minOf(p, CLIP - p) / 700f).coerceIn(0f, 1f).let { if (p <= 0L) 0.05f else it }
            if (p >= CLIP || player.playbackState == Player.STATE_ENDED) player.seekTo(from)
            delay(50)
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds()
            // 넘어갈 때 다음 장이 살짝 따라 움직여요
            .graphicsLayer { val o = offset().coerceIn(-1f, 1f); alpha = 1f - 0.35f * kotlin.math.abs(o) }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (!vm.isFavorite(t.url)) onLike(); heart++ }, onTap = { hold = !hold }) }
    ) {
        val wide = maxWidth > maxHeight
        // 뒤: 커버를 크게 흐려서
        HiResImage(t.thumb, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.15f; scaleY = 1.15f; alpha = 0.55f; renderEffect = shortsBlur })
        val drift = rememberInfiniteTransition(label = "drift").animateFloat(1f, 1.06f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse), label = "z")
        if (!video) HiResImage(
            t.thumb, null,
            Modifier.align(Alignment.Center).padding(bottom = if (wide) 0.dp else 90.dp).size(minOf(maxWidth, maxHeight) * (if (wide) 0.62f else 0.78f)).graphicsLayer { scaleX = drift.value; scaleY = drift.value }.clip(RoundedCornerShape(24.dp))
        )
        // 영상: 세로 화면은 꽉 채우고, 가로 화면은 잘리지 않게
        val vw = if (wide) minOf(maxWidth, maxHeight * ratio) else maxHeight * ratio
        AndroidView(
            factory = { TextureView(it).also { v -> player.setVideoTextureView(v) } },
            modifier = Modifier.align(Alignment.Center).requiredSize(vw, vw / ratio).graphicsLayer { alpha = if (video) 1f else 0f }
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.16f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.72f))))

        if (failed != null) Text("이 곡은 들려줄 수 없어서 넘어갈게요", color = Color.White.copy(alpha = 0.8f), modifier = Modifier.align(Alignment.Center))
        else if (!ready && active) CircularProgressIndicator(Modifier.align(Alignment.Center))
        AnimatedVisibility(hold, Modifier.align(Alignment.Center), enter = scaleIn(initialScale = 1.4f) + fadeIn(), exit = scaleOut(targetScale = 1.3f) + fadeOut()) {
            Icon(Icons.Default.PlayArrow, "이어서 듣기", Modifier.size(84.dp), tint = Color.White.copy(alpha = 0.85f))
        }
        val pop = remember { Animatable(0f) }
        LaunchedEffect(heart) { if (heart > 0) { pop.snapTo(0f); pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f)); delay(250); pop.animateTo(0f, tween(180)) } }
        Icon(Icons.Default.Favorite, null, Modifier.align(Alignment.Center).size(120.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = pop.value.coerceIn(0f, 1f) }, tint = Color.White)

        Row(Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 10.dp, bottom = 26.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f).padding(end = 14.dp)) {
                Text(t.shownTitle, style = MaterialTheme.typography.headlineSmall.copy(shadow = SOFT), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    t.shownArtist, style = MaterialTheme.typography.titleMedium.copy(shadow = SOFT), color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onArtist).padding(vertical = 4.dp)
                )
                if (first) Text("위로 밀면 다음 노래", style = MaterialTheme.typography.bodyMedium.copy(shadow = SOFT), color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(top = 2.dp))
            }
            val fav = vm.isFavorite(t.url)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ShortKey(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "좋아요", fav) { if (!fav) heart++; onLike() }
                ShortKey(Icons.Default.PlaylistAdd, "담기", onClick = onPick)
                ShortKey(Icons.Default.PlayArrow, "전체 듣기", onClick = onFull)
            }
        }
        Box(Modifier.align(Alignment.BottomStart).navigationBarsPadding().fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(at).background(Color.White.copy(alpha = 0.9f)))
        }
    }
}

private val shortsBlur by lazy {
    if (android.os.Build.VERSION.SDK_INT >= 31) androidx.compose.ui.graphics.BlurEffect(70f, 70f, androidx.compose.ui.graphics.TileMode.Clamp) else null
}

@Composable
private fun ShortKey(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    val tick = rememberTick()
    Column(Modifier.width(68.dp).springClick { tick(); onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 0.34f else 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(27.dp).popOn(on, on), tint = Color.White)
        }
        Text(label, style = MaterialTheme.typography.labelMedium.copy(shadow = SOFT), fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
    }
}
