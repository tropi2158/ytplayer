@file:OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)

package com.example.ytplaylist

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * 익숙한 음악 앱 구성 (2026-12-22 새 UI):
 * 홈(바로가기 칸 → 최근 → 자동 목록 → 비슷한 곡) · 찾기 · 보관함 · 설정.
 * 바탕은 담백한 검정 + 커버 색이 위에서 번지는 그라데이션, 유리는 떠 있는 것(버튼·미니 플레이어·탭)에만.
 */

// ======================= 커버에서 번지는 색 =======================

@Composable
private fun darkUi() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** 배경에 깔기 좋은 톤으로: 어두운 테마는 깊게, 밝은 테마는 옅게 */
fun toneOf(c: Color, dark: Boolean): Color {
    val f = FloatArray(3)
    android.graphics.Color.colorToHSV(android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()), f)
    if (f[1] > 0.12f) f[1] = if (dark) f[1].coerceIn(0.40f, 0.72f) else f[1].coerceIn(0.22f, 0.38f)
    // 노랑·연두는 어둡게 하면 탁한 올리브색이 돼요 → 노랑은 호박색, 연두는 초록 쪽으로
    if (dark && f[0] in 38f..62f) f[0] = 34f else if (dark && f[0] in 62f..100f) f[0] = 130f
    f[2] = if (dark) 0.46f else 0.93f
    return Color(android.graphics.Color.HSVToColor(f))
}

private val toneCache = java.util.concurrent.ConcurrentHashMap<String, Color>()

/** 썸네일의 대표 색 (한 번 뽑으면 기억해요). 아직 모르면 null */
@Composable
fun rememberCoverColor(url: String?): Color? {
    val ctx = LocalContext.current
    val c by produceState(url?.let { toneCache[it] }, url) {
        if (url == null) { value = null; return@produceState }
        toneCache[url]?.let { value = it; return@produceState }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val r = coil.request.ImageRequest.Builder(ctx).data(url).allowHardware(false).size(96).build()
                val b = (coil.ImageLoader(ctx).execute(r).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@runCatching null
                val pal = androidx.palette.graphics.Palette.from(b).maximumColorCount(16).generate()
                (pal.vibrantSwatch ?: pal.darkVibrantSwatch ?: pal.dominantSwatch)?.rgb?.let { Color(it) }
            }.getOrNull()
        }?.also { toneCache[url] = it }
    }
    return c
}

/** 목록을 내린 만큼(0~1) 맨 뒤 배경의 커버 색을 옅게 */
object ListWash { var fade by mutableFloatStateOf(0f) }

/** 플레이리스트 화면에 번질 색 */
@Composable
fun listTone(vm: MainViewModel, p: Playlist?): Color? {
    val c = rememberCoverColor(p?.tracks?.firstOrNull()?.thumb)
    return when {
        p == null || !vm.useArtColor -> null
        p.id == FAV_ID -> Color(0xFFC93A72)
        else -> c
    }
}

/**
 * 바탕: 담백한 단색 위에 톤이 위에서 아래로 번져요. 움직이지 않아서 아주 가벼워요.
 * reach = 색이 닿는 높이 비율, strength = 맨 위 진하기
 */
@Composable
fun WashBackground(color: Color?, modifier: Modifier = Modifier, reach: Float = 0.42f, strength: Float = 0.75f, fade: () -> Float = { 0f }) {
    val dark = darkUi()
    val base = if (dark) Color(0xFF0E0E12) else Color(0xFFFAF9FB)
    val tone by animateColorAsState(color?.let { toneOf(it, dark) } ?: base, tween(900), label = "wash")
    Box(modifier.fillMaxSize().drawBehind {
        drawRect(base)
        val h = size.height * reach
        val k = strength * (1f - fade())
        // 눈에 자연스러운 곡선으로 옅어지게 (딱 끊긴 선이 안 보이도록)
        drawRect(
            Brush.verticalGradient(
                0f to tone.copy(alpha = k), 0.35f to tone.copy(alpha = k * 0.66f),
                0.7f to tone.copy(alpha = k * 0.22f), 1f to tone.copy(alpha = 0f), endY = h
            ),
            size = Size(size.width, h)
        )
    })
}

// ======================= 조각 =======================

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).then(if (onClick != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick) else Modifier), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (onClick != null) Icon(Icons.Default.ChevronRight, "모두 보기", Modifier.size(24.dp), tint = subtle(0.5f))
        }
        action?.invoke()
    }
}

fun Playlist.shownName() = if (id == FAV_ID) "좋아요" else name

/** 홈 맨 위 바로가기 한 칸: 왼쪽에 커버, 오른쪽에 이름 */
@Composable
private fun QuickTile(p: Playlist, playing: Boolean, live: Boolean, s: SharedTransitionScope?, a: AnimatedVisibilityScope?, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    GlassSurface(modifier.height(58.dp), shape = RoundedCornerShape(16.dp), onClick = onClick, onLongClick = onLongClick) { Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        PlaylistCover(p, Modifier.sharedEl("cover-${p.id}", s, a).size(58.dp), 0.dp)
        Text(
            p.shownName(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 11.dp)
        )
        if (playing) NowPlayingBars(live, AlbumAccent.color, Modifier.padding(end = 12.dp).size(16.dp))
    } }
}

/** 옆으로 넘기는 카드: 네모 커버 + 두 줄 */
@Composable
private fun CoverCard(title: String, sub: String, width: Dp, onClick: () -> Unit, onLongClick: () -> Unit, cover: @Composable (Modifier) -> Unit) {
    val tick = rememberTick()
    val longTick = rememberLongTick()
    Column(Modifier.width(width).clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = { tick(); onClick() }, onLongClick = { longTick(); onLongClick() })) {
        cover(Modifier.fillMaxWidth().aspectRatio(1f))
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(sub, style = MaterialTheme.typography.bodySmall, color = subtle(0.62f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
    }
}

/** 큼직한 추천 카드: 커버가 카드 전체를 채우고, 그 위에 뜬 유리 판이 커버를 비춰요 */
@Composable
private fun HeroCard(label: String, title: String, sub: String, thumb: String?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val tick = rememberTick()
    val longTick = rememberLongTick()
    val dark = darkUi()
    val tone = toneOf(rememberCoverColor(thumb) ?: Color(0xFF4A4A55), true)
    val drop = rememberBackdrop()
    Box(
        Modifier.width(248.dp).height(290.dp).clip(RoundedCornerShape(24.dp))
            .combinedClickable(onClick = { tick(); onClick() }, onLongClick = { longTick(); onLongClick() })
    ) {
        Box(Modifier.fillMaxSize().backdropSource(drop).background(tone)) {
            AsyncImage(model = thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.fillMaxSize())
        }
        CompositionLocalProvider(LocalBackdrop provides drop) {
            Column(
                Modifier.align(Alignment.BottomCenter).padding(9.dp).fillMaxWidth().glassPlate(RoundedCornerShape(17.dp), if (dark) lerp(tone, Color.Black, 0.35f) else null)
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                val ink = MaterialTheme.colorScheme.onSurface
                Text(label, style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = 0.8f), maxLines = 1)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 곡 한 줄 (밀기 동작 없는 간단한 것): 썸네일 · 제목 · ⋯ */
@Composable
private fun SongLine(t: Track, now: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, onMore: () -> Unit) {
    val tick = rememberTick()
    val longTick = rememberLongTick()
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = { tick(); onClick() }, onLongClick = { longTick(); onMore() }).hairline(60.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.shownTitle, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (now) AlbumAccent.color else MaterialTheme.colorScheme.onSurface)
            Text(t.shownArtist, style = MaterialTheme.typography.bodySmall, color = subtle(0.62f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onMore) { Icon(Icons.Default.MoreHoriz, "${t.shownTitle} 메뉴", tint = subtle(0.62f)) }
    }
}

/** 고르는 칩: 켜지면 꽉 찬 색 */
@Composable
private fun PickChip(label: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tick = rememberTick()
    val m = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    if (on) Text(
        label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, color = cs.surface,
        modifier = Modifier.clip(CircleShape).background(cs.onSurface).clickable { tick(); onClick() }.then(m)
    ) else GlassSurface(shape = CircleShape, onClick = onClick) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = m)
    }
}

@Composable
private fun PageHead(title: String, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        content()
    }
}

@Composable
private fun pagePad(bottomInset: Dp) = PaddingValues(
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp,
    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + bottomInset + 24.dp
)

private val SIDE = 20.dp

// ======================= 홈 =======================

@Composable
fun HomeScreen(
    vm: MainViewModel, s: SharedTransitionScope?, a: AnimatedVisibilityScope?, bottomInset: Dp,
    onOpen: (String) -> Unit, onPlaylistMenu: (String) -> Unit, onAdd: () -> Unit, onMix: () -> Unit, onTrackMenu: (Track) -> Unit
) {
    LaunchedEffect(vm.playingUrl, vm.online) {
        delay(1200)
        vm.loadRecs()
    }
    LaunchedEffect(Unit) { vm.refreshAutoLists() }
    val recent = remember(vm.recent) { vm.recent.distinctBy { it.track.url }.take(20) }
    // 자동 목록이 먼저, 모자라면 곡 많은 내 목록으로 채워요
    val heroes = remember(vm.autoLists, vm.playlists) {
        (vm.autoLists + vm.playlists.filter { it.id != FAV_ID }.sortedByDescending { it.tracks.size }).filter { it.tracks.isNotEmpty() }.take(5)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cols = when { maxWidth >= 1000.dp -> 4; maxWidth >= 620.dp -> 3; else -> 2 }
        val cardW = if (maxWidth >= 620.dp) 168.dp else 142.dp
        val quick = vm.playlists.take(if (cols == 2) 6 else cols * 2)
        val rest = vm.playlists.drop(quick.size)
        LazyColumn(Modifier.fillMaxSize().fadeUnderStatusBar(), contentPadding = pagePad(bottomInset), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            item(key = "head") {
                Column(Modifier.padding(horizontal = SIDE), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    PageHead(if (vm.online) greeting() else "오프라인") {
                        GlassIconButton(Icons.Default.Shuffle, "모두 섞어 듣기", onMix, iconSize = 21.dp)
                        GlassIconButton(Icons.Default.Add, "새 플레이리스트", onAdd, iconSize = 23.dp)
                    }
                    if (!vm.online) Text("저장한 곡만 재생돼요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.62f))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        quick.chunked(cols).forEach { line ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                line.forEach { p ->
                                    QuickTile(p, vm.playingPid == p.id, vm.isPlaying, s, a, Modifier.weight(1f), { onOpen(p.id) }, { onPlaylistMenu(p.id) })
                                }
                                repeat(cols - line.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (!vm.hasUserPlaylists) EmptyState(
                        Icons.Default.LibraryMusic, "플레이리스트를 가져와 보세요", "유튜브 플레이리스트 링크를 넣으면 바로 들을 수 있어요",
                        action = { Button(onClick = onAdd) { Text("플레이리스트 추가") } }
                    )
                }
            }
            if (heroes.isNotEmpty()) item(key = "hero") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("오늘의 추천", Modifier.padding(horizontal = SIDE))
                    LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        recent.firstOrNull()?.let { r ->
                            item(key = "radio") {
                                HeroCard("라디오", "${r.track.shownArtist} · 비슷한 곡", "${r.track.shownTitle}에서 이어져요", r.track.thumb, { vm.startRadio(r.track) }, { onTrackMenu(r.track) })
                            }
                        }
                        items(heroes, key = { it.id }) { p ->
                            HeroCard(
                                if (isAutoId(p.id)) "자동으로 모은 목록" else "내 플레이리스트", p.shownName(),
                                p.tracks.take(3).joinToString(", ") { it.shownArtist }, p.tracks.firstOrNull()?.thumb,
                                { onOpen(p.id) }, { if (isAutoId(p.id)) onOpen(p.id) else onPlaylistMenu(p.id) }
                            )
                        }
                    }
                }
            }
            if (recent.isNotEmpty()) item(key = "recent") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("최근 들은 곡", Modifier.padding(horizontal = SIDE), onClick = vm.autoLists.firstOrNull { it.id == AUTO_RECENT }?.let { l -> { onOpen(l.id) } })
                    LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(recent, key = { it.track.url }) { r ->
                            CoverCard(r.track.shownTitle, r.track.shownArtist, cardW, { vm.playTrackIn(r.pid, r.track.url) }, { onTrackMenu(r.track) }) { m ->
                                AsyncImage(model = r.track.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = m.clip(RoundedCornerShape(12.dp)))
                            }
                        }
                    }
                }
            }
            if (rest.isNotEmpty()) item(key = "rest") {
                ListRow("내 플레이리스트", rest, cardW, onOpen, onPlaylistMenu)
            }
            if (vm.recs.isNotEmpty()) item(key = "recs") {
                Column(Modifier.padding(horizontal = SIDE)) {
                    SectionTitle("지금 곡과 비슷한 곡") {
                        IconButton(onClick = { vm.loadRecs(force = true) }) { Icon(Icons.Default.Refresh, "다시 추천", tint = subtle(0.62f)) }
                    }
                    val n = if (cols == 2) 1 else 2
                    vm.recs.take(8).chunked(n).forEach { line ->
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            line.forEach { t -> SongLine(t, t.url == vm.playingUrl, Modifier.weight(1f), { vm.startRadio(t) }, { onTrackMenu(t) }) }
                            repeat(n - line.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListRow(title: String, lists: List<Playlist>, cardW: Dp, onOpen: (String) -> Unit, onMenu: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(title, Modifier.padding(horizontal = SIDE))
        LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(lists, key = { it.id }) { p ->
                CoverCard(p.shownName(), "${p.tracks.size}곡", cardW, { onOpen(p.id) }, { onMenu(p.id) }) { m -> PlaylistCover(p, m, 12.dp) }
            }
        }
    }
}

// ======================= 찾기 =======================

private data class TopArtist(val name: String, val thumb: String?, val ms: Long)

@Composable
fun SearchPage(vm: MainViewModel, bottomInset: Dp, onTrackMenu: (Track, String, Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf(vm.lastQuery) }
    LaunchedEffect(vm.lastQuery) { if (vm.lastQuery.isNotEmpty()) text = vm.lastQuery }
    val keyboard = LocalSoftwareKeyboardController.current
    val go: (String) -> Unit = { q ->
        keyboard?.hide()
        // 유튜브 링크를 넣으면 바로 재생하거나 플레이리스트로 가져와요
        if (extractUrl(q) != null) { vm.handleSharedText(q); text = "" } else { text = q; vm.search(q) }
    }
    val artists by produceState(emptyList<TopArtist>(), vm.playingUrl) {
        value = withContext(Dispatchers.Default) {
            vm.statsSnapshot().tracks.filter { it.artist.isNotBlank() }.groupBy { TitleClean.artist(it.artist) }
                .map { (n, l) -> TopArtist(n, l.maxByOrNull { it.ms }?.thumb, l.sumOf { it.ms }) }.sortedByDescending { it.ms }.take(12)
        }
    }
    val feats = remember(text) { Features.match(text, 3) }
    val results = vm.searchResults
    val showing = text.isNotEmpty() && (vm.searching || vm.searchError != null || results.isNotEmpty())
    LazyColumn(Modifier.fillMaxSize().fadeUnderStatusBar(), contentPadding = pagePad(bottomInset)) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = SIDE), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PageHead("찾기") {}
                TextField(
                    value = text, onValueChange = { text = it; if (it.isEmpty()) vm.clearSearch() },
                    placeholder = { Text("곡, 가수, 유튜브 링크") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = ""; vm.clearSearch() }) { Icon(Icons.Default.Close, "지우기") } },
                    singleLine = true, glass = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(text) }),
                    modifier = Modifier.fillMaxWidth()
                )
                feats.forEach { f -> FeatureRow(f, { FeatureNav.open(f.open) }) }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (showing) {
            when {
                vm.searching -> item(key = "wait") { SkeletonList(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) }
                vm.searchError != null -> item(key = "err") { EmptyState(Icons.Default.SearchOff, "검색하지 못했어요", vm.searchError) }
                else -> itemsIndexed(results, key = { i, t -> "$i${t.url}" }) { i, t ->
                    val cur = vm.playingPid == SEARCH_PID && t.url == vm.playingUrl
                    TrackRow(
                        t = t, selected = cur, playing = cur && vm.isPlaying, cached = false, pinned = false, favorite = vm.isFavorite(t.url), dimmed = false,
                        onClick = { vm.playList(results, SEARCH_PID, i) }, onLongClick = { onTrackMenu(t, SEARCH_PID, i) },
                        onSwipeRight = { vm.playNext(t, SEARCH_PID) }, onSwipeLeft = { vm.addToQueue(t, SEARCH_PID) },
                        modifier = Modifier.animateItem().padding(horizontal = 12.dp)
                    )
                }
            }
            return@LazyColumn
        }
        if (vm.recentQueries.isNotEmpty()) item(key = "rq") {
            Column(Modifier.padding(top = 12.dp)) {
                SectionTitle("최근 찾은 말", Modifier.padding(horizontal = SIDE)) { TextButton(onClick = vm::clearQueries) { Text("지우기") } }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = SIDE, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.recentQueries.forEach { q -> PickChip(q, false) { go(q) } }
                }
            }
        }
        if (artists.isNotEmpty()) item(key = "artists") {
            Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle("자주 듣는 가수", Modifier.padding(horizontal = SIDE))
                LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(artists, key = { it.name }) { ar ->
                        Column(Modifier.width(92.dp).clip(RoundedCornerShape(16.dp)).clickable { ListUi.artist = ar.name }, horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(model = ar.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(92.dp).clip(CircleShape))
                            Text(ar.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        }
                    }
                }
            }
        }
        if (vm.recs.isNotEmpty()) {
            item(key = "recT") { SectionTitle("추천 곡", Modifier.padding(start = SIDE, end = SIDE, top = 20.dp, bottom = 4.dp)) }
            items(vm.recs.take(10), key = { "r" + it.url }) { t ->
                SongLine(t, t.url == vm.playingUrl, Modifier.padding(horizontal = SIDE), { vm.startRadio(t) }, { onTrackMenu(t, SEARCH_PID, -1) })
            }
        }
        if (vm.recs.isEmpty() && artists.isEmpty() && vm.recentQueries.isEmpty()) item(key = "none") {
            EmptyState(Icons.Default.Search, "무엇을 들어볼까요?", "곡 제목이나 가수 이름으로 유튜브에서 찾아요")
        }
    }
}

// ======================= 보관함 =======================

@Composable
fun LibraryPage(
    vm: MainViewModel, s: SharedTransitionScope?, a: AnimatedVisibilityScope?, bottomInset: Dp,
    onOpen: (String) -> Unit, onMenu: (String) -> Unit, onAdd: () -> Unit
) {
    LaunchedEffect(Unit) { vm.refreshAutoLists() }
    var pick by rememberSaveable { mutableStateOf("all") }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var sortOpen by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    // 목록마다 오프라인으로 저장된 곡 수
    val saved by produceState(emptyMap<String, Int>(), vm.playlists, vm.pinnedBytes) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pin = CacheProvider.getPinned(ctx)
                val ok = HashMap<String, Boolean>()
                vm.playlists.associate { p -> p.id to p.tracks.count { t -> ok.getOrPut(t.url) { CacheProvider.isFullyCached(pin, t.url) } } }
            }.getOrDefault(emptyMap())
        }
    }
    val base = when {
        pick == "auto" -> vm.autoLists
        pick == "offline" -> vm.playlists.filter { (saved[it.id] ?: 0) > 0 }
        pick.startsWith("#") -> vm.playlists.filter { it.tag == pick.drop(1) }
        else -> vm.playlists
    }
    val shown = when (sort) {
        1 -> base.sortedWith(compareBy({ it.id != FAV_ID }, { it.shownName().lowercase() }))
        2 -> base.sortedWith(compareBy({ it.id != FAV_ID }, { -it.tracks.size }))
        else -> base
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val two = maxWidth >= 760.dp
        LazyColumn(Modifier.fillMaxSize().fadeUnderStatusBar(), contentPadding = pagePad(bottomInset)) {
            item(key = "head") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.padding(horizontal = SIDE)) {
                        PageHead("보관함") {
                            Box {
                                GlassIconButton(Icons.Default.Sort, "정렬", { sortOpen = true }, iconSize = 21.dp)
                                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                                    listOf("내 순서", "이름순", "곡 많은 순").forEachIndexed { i, l ->
                                        DropdownMenuItem(text = { Text(l) }, trailingIcon = { if (sort == i) Icon(Icons.Default.Check, null) }, onClick = { sort = i; sortOpen = false })
                                    }
                                }
                            }
                            GlassIconButton(Icons.Default.Add, "새 플레이리스트", onAdd, iconSize = 23.dp)
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PickChip("플레이리스트", pick == "all") { pick = "all" }
                        PickChip("자동 목록", pick == "auto") { pick = "auto" }
                        PickChip("오프라인", pick == "offline") { pick = "offline" }
                        vm.tags.forEach { t -> PickChip("#$t", pick == "#$t") { pick = if (pick == "#$t") "all" else "#$t" } }
                    }
                    Spacer(Modifier.height(2.dp))
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                when (pick) {
                    "auto" -> EmptyState(Icons.Default.AutoAwesome, "아직 모인 목록이 없어요", "음악을 들으면 많이 들은 곡, 최근 들은 곡이 저절로 모여요")
                    "offline" -> EmptyState(Icons.Default.Download, "저장한 목록이 없어요", "플레이리스트 화면의 저장 버튼을 누르면 인터넷 없이 들을 수 있어요")
                    else -> EmptyState(Icons.Default.LibraryMusic, "플레이리스트가 없어요", "+ 를 눌러 새로 만들거나 가져와 보세요")
                }
            }
            items(shown.chunked(if (two) 2 else 1), key = { it.first().id }) { line ->
                Row(Modifier.animateItem().padding(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    line.forEach { p -> LibraryRow(vm, p, saved[p.id] ?: 0, s, a, Modifier.weight(1f), { onOpen(p.id) }) { if (isAutoId(p.id)) onOpen(p.id) else onMenu(p.id) } }
                    if (two && line.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LibraryRow(vm: MainViewModel, p: Playlist, saved: Int, s: SharedTransitionScope?, a: AnimatedVisibilityScope?, modifier: Modifier, onOpen: () -> Unit, onMenu: () -> Unit) {
    val now = vm.playingPid == p.id
    val down = PinnedDownloader.progress[p.id]
    val tick = rememberTick()
    val longTick = rememberLongTick()
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = { tick(); onOpen() }, onLongClick = { longTick(); onMenu() }).hairline(78.dp).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaylistCover(p, Modifier.sharedEl("cover-${p.id}", s, a).size(64.dp), 10.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.shownName(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (now) AlbumAccent.color else MaterialTheme.colorScheme.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (saved > 0 && down == null) {
                    Icon(Icons.Default.DownloadForOffline, "오프라인 저장됨", Modifier.size(15.dp), tint = AlbumAccent.color)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    listOfNotNull(
                        "${p.tracks.size}곡",
                        if (down != null) "저장 중 ${down.first}/${down.second}" else if (p.url.isNotBlank()) "유튜브" else null,
                        p.tag.takeIf { it.isNotBlank() }?.let { "#$it" }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = subtle(0.62f), maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onMenu) { Icon(if (isAutoId(p.id)) Icons.Default.ChevronRight else Icons.Default.MoreHoriz, "${p.shownName()} 메뉴", tint = subtle(0.62f)) }
    }
}

// ======================= 태블릿: 왼쪽 막대 · 아래 재생 막대 =======================

/** 왼쪽 고정 막대: 탭 + 내 플레이리스트. 좁으면(slim) 아이콘과 커버만 */
@Composable
fun SideBar(vm: MainViewModel, tab: AppTab, openId: String?, slim: Boolean, bottomInset: Dp, onTab: (AppTab) -> Unit, onOpen: (String) -> Unit, onMenu: (String) -> Unit, onAdd: () -> Unit, modifier: Modifier) {
    val tick = rememberTick()
    val longTick = rememberLongTick()
    Column(
        modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding().padding(start = 12.dp, top = 12.dp, bottom = bottomInset)
            .glassPlate(RoundedCornerShape(26.dp)).padding(8.dp)
    ) {
        AppTab.entries.forEach { t ->
            val on = t == tab && openId == null
            Row(
                Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(if (on) subtle(0.10f) else Color.Transparent)
                    .clickable { tick(); onTab(t) }.padding(horizontal = if (slim) 0.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (slim) Arrangement.Center else Arrangement.Start
            ) {
                Icon(t.icon, t.label, Modifier.size(24.dp), tint = if (on) AlbumAccent.color else MaterialTheme.colorScheme.onSurface)
                if (!slim) Text(t.label, fontWeight = FontWeight.SemiBold, color = if (on) AlbumAccent.color else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 14.dp))
            }
        }
        Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp).fillMaxWidth().height(1.dp).background(subtle(0.10f)))
        if (!slim) Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("내 플레이리스트", style = MaterialTheme.typography.labelLarge, color = subtle(0.62f), modifier = Modifier.weight(1f))
            IconButton(onClick = onAdd) { Icon(Icons.Default.Add, "새 플레이리스트", tint = subtle(0.7f)) }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(vm.playlists, key = { it.id }) { p ->
                val on = openId == p.id
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) subtle(0.10f) else Color.Transparent)
                        .combinedClickable(onClick = { tick(); onOpen(p.id) }, onLongClick = { longTick(); onMenu(p.id) }).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (slim) Arrangement.Center else Arrangement.Start
                ) {
                    PlaylistCover(p, Modifier.size(46.dp), 8.dp)
                    if (!slim) Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(p.shownName(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (vm.playingPid == p.id) AlbumAccent.color else MaterialTheme.colorScheme.onSurface)
                        Text("${p.tracks.size}곡", style = MaterialTheme.typography.bodySmall, color = subtle(0.62f))
                    }
                }
            }
        }
    }
}

val WIDE_BAR_HEIGHT = 84.dp

/** 태블릿 아래 재생 막대: 왼쪽 지금 곡 · 가운데 조작과 재생 바 · 오른쪽 대기열/펼치기 */
@Composable
fun WideBar(vm: MainViewModel, onOpen: () -> Unit, onQueue: () -> Unit, modifier: Modifier = Modifier) {
    val slow = rememberSlowClock(vm.isPlaying)
    GlassSurface(modifier.fillMaxWidth().height(WIDE_BAR_HEIGHT), shape = RoundedCornerShape(24.dp), strong = true) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = vm.nowArt, contentDescription = null, contentScale = ThumbCrop,
                    modifier = Modifier.size(56.dp).onGloballyPositioned { ArtMorph.mini = it.boundsInRoot() }
                        .graphicsLayer { alpha = if (ArtMorph.flying) 0f else 1f }.clip(RoundedCornerShape(10.dp))
                )
                Column(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp)) {
                    Text(TitleClean.title(vm.nowTitle, vm.nowArtist), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TitleClean.artist(vm.nowArtist), style = MaterialTheme.typography.bodySmall, color = subtle(0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.weight(1.35f).widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = vm::toggleShuffle) { Icon(Icons.Default.Shuffle, "셔플", Modifier.size(20.dp), tint = if (vm.shuffle) AlbumAccent.color else subtle(0.7f)) }
                    IconButton(onClick = vm::previous) { Icon(Icons.Default.SkipPrevious, "이전", Modifier.size(28.dp)) }
                    Box(contentAlignment = Alignment.Center) {
                        IconButton(onClick = vm::togglePlay) { PlayPauseIcon(vm.isPlaying, 34.dp) }
                        if (vm.isBuffering) CircularProgressIndicator(Modifier.size(42.dp), strokeWidth = 2.dp)
                    }
                    IconButton(onClick = vm::next) { Icon(Icons.Default.SkipNext, "다음", Modifier.size(28.dp)) }
                    IconButton(onClick = vm::cycleRepeat) {
                        Icon(if (vm.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "반복", Modifier.size(20.dp), tint = if (vm.repeatMode == Player.REPEAT_MODE_OFF) subtle(0.7f) else AlbumAccent.color)
                    }
                }
                var drag by remember { mutableStateOf<Float?>(null) }
                val pos = run { slow.value; vm.positionMs; vm.livePosition() }
                val f = drag ?: if (vm.durationMs > 0) (pos.toFloat() / vm.durationMs).coerceIn(0f, 1f) else 0f
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(fmtTime((f * vm.durationMs).toLong()), style = MaterialTheme.typography.labelSmall, color = subtle(0.72f))
                    val ink = MaterialTheme.colorScheme.onSurface
                    Box(
                        Modifier.weight(1f).height(22.dp)
                            .pointerInput(Unit) { detectTapGestures { o -> vm.seek((o.x / size.width * vm.durationMs).toLong()) } }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                                    onDragEnd = { drag?.let { vm.seek((it * vm.durationMs).toLong()) }; drag = null },
                                    onDragCancel = { drag = null }
                                ) { ch, d -> ch.consume(); drag = ((drag ?: 0f) + d / size.width).coerceIn(0f, 1f) }
                            }
                            .drawBehind {
                                val h = 6.dp.toPx()
                                val y = (size.height - h) / 2f
                                drawRoundRect(ink.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2f))
                                drawRoundRect(ink, Offset(0f, y), Size(size.width * f, h), CornerRadius(h / 2f))
                            }
                    )
                    Text(fmtTime(vm.durationMs), style = MaterialTheme.typography.labelSmall, color = subtle(0.72f))
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = vm::toggleFavoriteCurrent) {
                    val fav = vm.isFavorite(vm.playingUrl)
                    Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "좋아요", tint = if (fav) AlbumAccent.color else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = onQueue) { Icon(Icons.Default.QueueMusic, "대기열") }
                IconButton(onClick = onOpen) { Icon(Icons.Default.OpenInFull, "재생 화면 펼치기", Modifier.size(20.dp)) }
            }
        }
    }
}

// ======================= 재생 화면 아래 가사 카드 =======================

/** 지금 부르는 줄 앞뒤로 몇 줄만 보여주는 카드. 누르면 전체 가사. 가사가 없으면 아무것도 안 그려요 */
@Composable
fun LyricsCard(vm: MainViewModel, onOpen: () -> Unit, modifier: Modifier = Modifier, lines: Int = 5) {
    val st = vm.lyrics
    val slow = rememberSlowClock(vm.isPlaying)
    val dark = darkUi()
    val ink = MaterialTheme.colorScheme.onSurface
    val card = toneOf(vm.bgColors.firstOrNull() ?: AlbumAccent.color, true).let { lerp(it, Color.White, if (dark) 0.06f else 0f) }
    val shown: List<Pair<String, Boolean>> = when (st) {
        is LyricsState.Synced -> {
            val pos = run { slow.value; vm.positionMs; vm.livePosition() + (SongPrefs.lyricOffset[vm.playingUrl] ?: 0L) }
            val cur = st.lines.indexOfLast { it.ms <= pos + 250 }
            val from = (cur - 1).coerceIn(0, (st.lines.size - lines).coerceAtLeast(0))
            st.lines.drop(from).take(lines).mapIndexed { i, l -> l.text.ifBlank { "♪" } to (from + i == cur) }
        }
        is LyricsState.Plain -> st.text.lines().filter { it.isNotBlank() }.take(lines).map { it to true }
        else -> return
    }
    Column(modifier.fillMaxWidth().glassPlate(RoundedCornerShape(24.dp), if (dark) card else null).clickable(onClickLabel = "가사 전체 보기", onClick = onOpen).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("가사", fontWeight = FontWeight.Bold, color = ink, modifier = Modifier.weight(1f))
            Icon(Icons.Default.OpenInFull, null, Modifier.size(17.dp), tint = ink.copy(alpha = 0.8f))
        }
        shown.forEach { (t, on) ->
            val c by animateColorAsState(ink.copy(alpha = if (on) 1f else 0.56f), tween(260), label = "lyricLine")
            Text(t, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = c, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
