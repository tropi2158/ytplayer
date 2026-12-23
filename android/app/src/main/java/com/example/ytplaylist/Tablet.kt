package com.example.ytplaylist

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/*
 * 태블릿 배치 (5.8, 사용자가 고른 시안 B)
 * - 가로: 왼쪽 커버 격자(목록·찾기·설정도 여기) + 오른쪽에 늘 떠 있는 '지금 곡' 옆판. 아래 막대는 없어요
 * - 세로: 옆판 대신 아래 긴 재생 막대(WideBar)
 * - 탭(홈·찾기·보관함)은 아래 가운데 유리 막대
 */

/** 옆판이 차지하는 폭 (바깥 여백 포함) */
fun sidePaneWidth(screenDp: Int) = if (screenDp < 1100) 352.dp else 400.dp

/** 홈 맨 위 작은 칸: 좋아요와 저절로 모인 목록 */
@Composable
fun HomeTiles(vm: MainViewModel, lists: List<Playlist>, side: androidx.compose.ui.unit.Dp, onOpen: (String) -> Unit, onMenu: (String) -> Unit) {
    val tick = rememberTick()
    val longTick = rememberLongTick()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        lists.forEach { p ->
            val (zoom, mark) = rememberZoomSource()
            Row(
                zoom.widthIn(min = 190.dp).height(62.dp).springClick(onLongClick = { longTick(); onMenu(p.id) }) { tick(); mark(); onOpen(p.id) }
                    .clip(RoundedCornerShape(18.dp)).background(subtle(0.08f)).padding(start = 11.dp, end = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlaylistCover(p, Modifier.size(40.dp), 11.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(p.shownName(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("${p.tracks.size}곡", style = MaterialTheme.typography.bodySmall, color = subtle(0.55f))
                }
                if (vm.playingPid == p.id) NowPlayingBars(vm.isPlaying, MaterialTheme.colorScheme.onSurface, Modifier.padding(start = 14.dp).size(16.dp))
            }
        }
    }
}

/** 오른쪽 옆판: 커버 · 제목 · 재생 바 · 조작 · 다음 곡/가사. 커버를 누르면 큰 재생 화면 */
@Composable
fun NowSide(
    vm: MainViewModel, modifier: Modifier, onOpen: () -> Unit, onQueue: () -> Unit, onEq: () -> Unit, onArtist: () -> Unit, onInfo: () -> Unit, onFold: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val on = cs.onSurface
    val dim = on.copy(alpha = 0.5f)
    val longTick = rememberLongTick()
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var sound by remember { mutableStateOf(false) }
    var sleep by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(lyrics, vm.playingUrl) { if (lyrics) vm.loadLyrics() }
    val shape = RoundedCornerShape(28.dp)
    val drop = rememberBackdrop()
    // 오른쪽으로 밀면 접혀요
    val slide = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val far = with(androidx.compose.ui.platform.LocalDensity.current) { 110.dp.toPx() }
    BoxWithConstraints(
        modifier.onGloballyPositioned { ArtMorph.bar(it.boundsInRoot(), 28f); DragHub.spots["side"] = it.boundsInRoot() }.graphicsLayer { translationX = slide.value }
            .draggable(
                rememberDraggableState { d -> scope.launch { slide.snapTo((slide.value + d).coerceAtLeast(0f)) } }, androidx.compose.foundation.gestures.Orientation.Horizontal,
                onDragStopped = { v -> if (slide.value > far || v > 1400f) onFold() else slide.animateTo(0f, androidx.compose.animation.core.spring(0.75f, 400f)) }
            ).clip(shape)
    ) {
        DisposableEffect(Unit) { onDispose { DragHub.spots.remove("side") } }
        // 낮은 화면(작은 태블릿)에서는 커버를 작게 해서 다음 곡이 보이게
        val low = maxHeight < 660.dp
        Box(Modifier.fillMaxSize().backdropSource(drop)) {
            Box(Modifier.fillMaxSize().background(cs.background))
            CoverSpill(vm.nowArt)
            Box(Modifier.fillMaxSize().background(subtle(0.05f)))
        }
        CompositionLocalProvider(LocalBackdrop provides drop) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).padding(top = 18.dp)) {
                val art: @Composable (Modifier) -> Unit = { m ->
                    HiResImage(
                        vm.nowArt, "재생 화면 펼치기",
                        m.onGloballyPositioned { ArtMorph.mini = it.boundsInRoot() }.graphicsLayer { alpha = if (ArtMorph.flying) 0f else 1f }
                            .clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen)
                    )
                }
                if (!low) { art(Modifier.fillMaxWidth().aspectRatio(16f / 9f)); Spacer(Modifier.height(14.dp)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (low) { art(Modifier.width(96.dp).aspectRatio(16f / 9f)); Spacer(Modifier.width(12.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(TitleClean.title(vm.nowTitle, vm.nowArtist), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            TitleClean.artist(vm.nowArtist), style = MaterialTheme.typography.bodyMedium, color = on.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onArtist)
                        )
                        ChapterLine(vm)
                    }
                    val fav = vm.isFavorite(vm.playingUrl)
                    IconButton(onClick = { longTick(); vm.toggleFavoriteCurrent() }) { Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "좋아요", tint = if (fav) AlbumAccent.color else on) }
                    IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreHoriz, "더보기") }
                }
                SeekBar(vm, bubble = false)
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    PlainControl(44.dp, vm::toggleShuffle) { Icon(Icons.Default.Shuffle, "셔플", Modifier.popOn(vm.shuffle).size(21.dp), tint = if (vm.shuffle) on else dim) }
                    PlainControl(54.dp, vm::previous, onHold = { vm.nudge(-it) }, slide = -1) { Icon(Icons.Default.SkipPrevious, "이전", Modifier.size(34.dp)) }
                    GlassSurface(Modifier.size(68.dp).liveGlow(vm, 34.dp, thin = false), shape = CircleShape, onClick = vm::togglePlay) {
                        PlayPauseIcon(vm.isPlaying, 38.dp)
                        if (vm.isBuffering) CircularProgressIndicator(Modifier.size(62.dp), strokeWidth = 1.5.dp, color = dim)
                    }
                    PlainControl(54.dp, vm::next, onHold = { vm.nudge(it) }, slide = 1) { Icon(Icons.Default.SkipNext, "다음", Modifier.size(34.dp)) }
                    PlainControl(44.dp, vm::cycleRepeat) {
                        Icon(if (vm.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "반복", Modifier.popOn(vm.repeatMode).size(21.dp), tint = if (vm.repeatMode == Player.REPEAT_MODE_OFF) dim else on)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Segmented(listOf("다음 곡", "가사"), if (lyrics) 1 else 0, { lyrics = it == 1 }, Modifier.weight(1f))
                    Spacer(Modifier.width(4.dp))
                    SideIcon(Icons.Default.GraphicEq, "소리", soundLabel(vm.speed, vm.playingUrl).isNotEmpty()) { sound = true }
                    SideIcon(Icons.Default.Bedtime, "타이머", SleepTimer.active) { sleep = true }
                    SideIcon(Icons.Default.QueueMusic, "대기열 고치기", false, onQueue)
                    SideIcon(Icons.Default.KeyboardDoubleArrowRight, "옆판 접기", false, onFold)
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (lyrics) LyricsView(vm, Modifier.fillMaxSize(), side = true) else SideQueue(vm)
                }
            }
        }
    }
    val t = Track(vm.playingUrl, vm.nowTitle, vm.nowArtist, vm.nowArt, vm.durationMs / 1000)
    if (sound) SoundSheet(vm, { sound = false }, onEq)
    if (sleep) SleepTimerDialog(vm) { sleep = false }
    if (more) PlayerMoreSheet(vm, { more = false }, onInfo, onArtist, onAdd = { adding = true })
    if (adding) PickTargetSheet(vm, "", listOf(t), onDismiss = { adding = false }) { adding = false }
}

@Composable
private fun SideIcon(icon: ImageVector, name: String, on: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) subtle(0.18f) else subtle(0f), label = "sideIcon")
    Box(Modifier.size(40.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, name, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 1f else 0.75f))
    }
}

@Composable
private fun SideQueue(vm: MainViewModel) {
    val q = vm.queue
    val at = q.indexOfFirst { it.index == vm.currentIndex }
    val next = if (at >= 0) q.drop(at + 1).take(60) else emptyList()
    val list = rememberLazyListState()
    LaunchedEffect(vm.currentIndex) { list.scrollToItem(0) }
    if (next.isEmpty()) {
        Text(
            if (vm.autoplayRelated) "마지막 곡이에요. 끝나면 비슷한 곡을 이어서 틀어요" else "마지막 곡이에요",
            style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f), modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp)
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(next, key = { it.index }) { e ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { vm.queuePlay(e.index) }.padding(vertical = 6.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(model = e.art, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(9.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(TitleClean.title(e.title, e.artist), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TitleClean.artist(e.artist), style = MaterialTheme.typography.bodySmall, color = subtle(0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
