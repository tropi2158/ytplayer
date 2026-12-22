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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.selection.selectable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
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
 * 심플 UI (2026-12-22): 흑백 + 커버 사진만. 홈은 큰 커버 두 줄(커버 위 유리 재생 버튼), 아래에는 재생 막대와 탭 세 개.
 * 색 번짐·추천 카드·칩·구분선은 일부러 넣지 않아요. 새 요소를 더할 때는 먼저 ⋯ 메뉴에 넣을 수 있는지 보세요.
 */

private val SIDE = 20.dp

/** 바탕: 색 없는 아주 옅은 명암 하나 (위가 살짝 밝아서 유리 가장자리에 빛이 맺혀요) */
@Composable
fun PlainBackground(modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val top = if (dark) Color(0xFF1D1D21) else Color(0xFFFFFFFF)
    val end = if (dark) Color(0xFF0C0C0E) else Color(0xFFF3F3F5)
    Box(modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(listOf(top, end), endY = size.height * 0.6f)) })
}

@Composable
private fun pagePad(bottomInset: Dp) = PaddingValues(
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + bottomInset + 24.dp
)

@Composable
private fun PageHead(title: String, content: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = SIDE).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        content()
    }
}

/** 화면의 모든 줄: 네모 그림 하나 · 이름 · 한 줄 설명. 길게 누르면 메뉴 */
@Composable
private fun PlainRow(title: String, sub: String, modifier: Modifier = Modifier, on: Boolean = false, live: Boolean? = null, onClick: () -> Unit, onLongClick: () -> Unit, cover: @Composable () -> Unit) {
    val tick = rememberTick()
    val longTick = rememberLongTick()
    Row(
        modifier.fillMaxWidth().padding(horizontal = SIDE - 10.dp).clip(RoundedCornerShape(16.dp)).background(if (on) subtle(0.08f) else Color.Transparent)
            .combinedClickable(onClick = { tick(); onClick() }, onLongClick = { longTick(); onLongClick() }).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        cover()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (live != null) NowPlayingBars(live, MaterialTheme.colorScheme.onSurface, Modifier.padding(start = 12.dp).size(16.dp))
    }
}

fun Playlist.shownName() = if (id == FAV_ID) "좋아요" else name

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = subtle(0.55f), modifier = modifier.padding(start = SIDE, end = SIDE, top = 26.dp, bottom = 6.dp))

// ======================= 홈: 내 목록 =======================

/** 폰에서는 홈 화면, 태블릿에서는 왼쪽에 늘 떠 있는 목록 */
@Composable
fun HomeScreen(
    vm: MainViewModel, s: SharedTransitionScope?, a: AnimatedVisibilityScope?, bottomInset: Dp, selected: String? = null,
    onOpen: (String) -> Unit, onPlaylistMenu: (String) -> Unit, onAdd: () -> Unit, onMix: () -> Unit, onSearch: (() -> Unit)? = null
) {
    LaunchedEffect(Unit) { vm.refreshAutoLists() }
    var menu by remember { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf("") }
    val tags = vm.tags
    LaunchedEffect(tags) { if (tag.isNotEmpty() && tag !in tags) tag = "" }
    // 자동 목록을 길게 누르면: 조건 목록은 고치기, 나머지는 열기
    val hold: (String) -> Unit = { id ->
        when {
            id.startsWith(AUTO_RULE) -> MoreUi.rule = vm.rules.firstOrNull { AUTO_RULE + it.id == id }
            isAutoId(id) -> onOpen(id)
            else -> onPlaylistMenu(id)
        }
    }
    val lists = if (tag.isEmpty()) vm.playlists else vm.playlists.filter { it.tag == tag }
    val row: @Composable (Playlist, Modifier) -> Unit = { p, m ->
        val down = PinnedDownloader.progress[p.id]
        PlainRow(
            p.shownName(), if (down != null) "저장 중 ${down.first}/${down.second}" else "${p.tracks.size}곡", m,
            on = selected == p.id, live = if (vm.playingPid == p.id) vm.isPlaying else null,
            onClick = { onOpen(p.id) }, onLongClick = { hold(p.id) }
        ) { PlaylistCover(p, Modifier.sharedEl("cover-${p.id}", s, a).size(60.dp), 12.dp) }
    }
    val pane = onSearch != null // 태블릿 왼쪽 목록
    val head: @Composable () -> Unit = {
        PageHead(if (tag.isEmpty()) "내 음악" else "#$tag") {
            if (onSearch != null) GlassIconButton(Icons.Default.Search, "찾기", onSearch, iconSize = 21.dp)
            else GlassIconButton(Icons.Default.Add, "새 플레이리스트", onAdd, iconSize = 23.dp)
            Box {
                GlassIconButton(Icons.Default.MoreHoriz, "메뉴", { menu = true }, iconSize = 21.dp)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    fun item(f: () -> Unit): () -> Unit = { menu = false; f() }
                    if (pane) DropdownMenuItem(text = { Text("새 플레이리스트") }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = item(onAdd))
                    DropdownMenuItem(text = { Text("조건 목록 만들기") }, leadingIcon = { Icon(Icons.Default.AutoAwesome, null) }, onClick = item { MoreUi.rule = SmartRule() })
                    DropdownMenuItem(text = { Text("모두 섞어 듣기") }, leadingIcon = { Icon(Icons.Default.Shuffle, null) }, onClick = item(onMix))
                    if (tag.isNotEmpty()) DropdownMenuItem(text = { Text("전체 보기") }, leadingIcon = { Icon(Icons.Default.Close, null) }, onClick = item { tag = "" })
                    tags.filter { it != tag }.forEach { t -> DropdownMenuItem(text = { Text("#$t") }, leadingIcon = { Icon(Icons.Default.Label, null) }, onClick = item { tag = t }) }
                    if (pane) DropdownMenuItem(text = { Text("설정") }, leadingIcon = { Icon(Icons.Default.Settings, null) }, onClick = item { FeatureNav.open("settings") })
                }
            }
        }
        if (!vm.online) Text("오프라인이에요. 저장한 곡만 재생돼요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), modifier = Modifier.padding(horizontal = SIDE))
    }
    val none: @Composable () -> Unit = {
        EmptyState(
            Icons.Default.LibraryMusic, "플레이리스트를 가져와 보세요", "유튜브 플레이리스트 링크를 넣으면 바로 들을 수 있어요",
            action = { Button(onClick = onAdd) { Text("플레이리스트 추가") } }
        )
    }
    if (pane) {
        LazyColumn(Modifier.fillMaxSize().fadeUnderStatusBar(), contentPadding = pagePad(bottomInset)) {
            item(key = "head") { Column { head(); Spacer(Modifier.height(10.dp)) } }
            items(lists, key = { it.id }) { p -> row(p, Modifier.animateItem()) }
            if (!vm.hasUserPlaylists) item(key = "none") { none() }
            if (tag.isEmpty() && vm.autoLists.isNotEmpty()) {
                item(key = "autoT") { Caption("자동으로 모은 목록") }
                items(vm.autoLists, key = { it.id }) { p -> row(p, Modifier.animateItem()) }
            }
        }
        return
    }
    // 폰: 큰 커버 두 줄. 커버를 누르면 열리고, 커버 위 유리 버튼을 누르면 바로 재생
    val drag = remember { GridDrag() }
    val card: @Composable (Playlist, Modifier) -> Unit = { p, m ->
        CoverCard(vm, p, m, s, a, { onOpen(p.id) }) { if (tag.isEmpty() && !isAutoId(p.id)) drag.begin(p.id) else hold(p.id) }
    }
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> androidx.compose.foundation.lazy.grid.GridItemSpan = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
    // 줄 전체를 쓰는 칸은 그리드 여백을 되돌려서 다른 화면과 같은 위치에 맞춰요
    val bleed = Modifier.layout { me, c ->
        val e = SIDE.roundToPx()
        val pl = me.measure(c.copy(minWidth = c.maxWidth + e * 2, maxWidth = c.maxWidth + e * 2))
        layout(c.maxWidth, pl.height) { pl.place(-e, 0) }
    }
    val pad = pagePad(bottomInset)
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp),
        Modifier.fillMaxSize().fadeUnderStatusBar().onGloballyPositioned { drag.grid = it }.pointerInput(Unit) {
            // 길게 눌러 집은 뒤: 끌면 옮기기, 그대로 떼면 메뉴
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                drag.at = down.position
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    drag.at = c.position
                    val id = drag.id
                    if (id != null) {
                        if (!drag.moved && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) drag.moved = true
                        if (drag.moved) drag.over()?.let { t -> vm.movePlaylist(id, t) }
                        c.consume()
                    }
                    if (!c.pressed) {
                        if (id != null && !drag.moved) hold(id)
                        break
                    }
                }
                drag.id = null
            }
        },
        contentPadding = PaddingValues(start = SIDE, end = SIDE, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding()),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "head", span = full) { Column(bleed) { head() } }
        gridItems(lists, key = { it.id }) { p ->
            val held = drag.id == p.id
            card(
                p, (if (held) Modifier.zIndex(1f) else Modifier.animateItem())
                    .onGloballyPositioned { drag.spots[p.id] = it }
                    .graphicsLayer {
                        if (held) {
                            val o = drag.shift(p.id)
                            translationX = o.x; translationY = o.y; scaleX = 1.05f; scaleY = 1.05f; alpha = 0.94f
                        }
                    }
            )
        }
        if (!vm.hasUserPlaylists) item(key = "none", span = full) { none() }
        if (tag.isEmpty() && vm.autoLists.isNotEmpty()) {
            item(key = "autoT", span = full) { Box(bleed) { Caption("자동으로 모은 목록") } }
            gridItems(vm.autoLists, key = { it.id }) { p -> card(p, Modifier.animateItem()) }
        }
    }
}

/** 홈 커버를 끌어 옮기는 동안의 상태 */
private class GridDrag {
    var id by mutableStateOf<String?>(null)
    var at by mutableStateOf(Offset.Zero)
    var moved = false
    var grid: androidx.compose.ui.layout.LayoutCoordinates? = null
    val spots = HashMap<String, androidx.compose.ui.layout.LayoutCoordinates>()
    private var grab = Offset.Zero
    private var lastSwap = 0L

    private fun spot(id: String): Offset? {
        val g = grid?.takeIf { it.isAttached } ?: return null
        return spots[id]?.takeIf { it.isAttached }?.let { g.localPositionOf(it, Offset.Zero) }
    }

    fun begin(p: String) { moved = false; grab = at - (spot(p) ?: return); id = p }

    /** 손가락을 따라가도록 원래 자리에서 옮길 거리 */
    fun shift(p: String): Offset = if (!moved) Offset.Zero else spot(p)?.let { at - grab - it } ?: Offset.Zero

    /** 손가락 밑의 다른 목록 (자리가 바뀌는 동안 왔다 갔다 하지 않게 잠깐 쉬어요) */
    fun over(): String? {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastSwap < 260) return null
        val t = spots.entries.firstOrNull { (k, c) ->
            k != id && c.isAttached && spot(k)?.let { o -> androidx.compose.ui.geometry.Rect(o, Size(c.size.width.toFloat(), c.size.height.toFloat())).contains(at) } == true
        }?.key ?: return null
        lastSwap = now
        return t
    }
}

/** 커버 한 장 + 그 위에 뜬 유리 재생 버튼 + 이름 */
@Composable
private fun CoverCard(vm: MainViewModel, p: Playlist, modifier: Modifier, s: SharedTransitionScope?, a: AnimatedVisibilityScope?, onOpen: () -> Unit, onMenu: () -> Unit) {
    val tick = rememberTick()
    val longTick = rememberLongTick()
    val drop = rememberBackdrop()
    val mine = vm.playingPid == p.id
    val down = PinnedDownloader.progress[p.id]
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).combinedClickable(onClick = { tick(); onOpen() }, onLongClick = { longTick(); onMenu() }).backdropSource(drop)
            ) { PlaylistCover(p, Modifier.sharedEl("cover-${p.id}", s, a).fillMaxSize(), 22.dp) }
            if (p.tracks.isNotEmpty()) CompositionLocalProvider(LocalBackdrop provides drop) {
                GlassSurface(
                    Modifier.align(Alignment.BottomEnd).padding(9.dp).size(46.dp), shape = CircleShape, inkOver = true,
                    onClick = { if (mine) vm.togglePlay() else vm.playAllIn(p.id) }
                ) { PlayPauseIcon(mine && vm.isPlaying, 25.dp) }
            }
        }
        Text(p.shownName(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp, top = 9.dp))
        Text(if (down != null) "저장 중 ${down.first}/${down.second}" else "${p.tracks.size}곡", style = MaterialTheme.typography.bodySmall, color = subtle(0.55f), modifier = Modifier.padding(start = 3.dp))
    }
}

// ======================= 찾기 =======================

@Composable
fun SearchPage(vm: MainViewModel, bottomInset: Dp, onTrackMenu: (Track, String, Int) -> Unit) {
    LaunchedEffect(vm.playingUrl, vm.online) { vm.loadRecs() }
    var text by rememberSaveable { mutableStateOf(vm.lastQuery) }
    LaunchedEffect(vm.lastQuery) { if (vm.lastQuery.isNotEmpty()) text = vm.lastQuery }
    val keyboard = LocalSoftwareKeyboardController.current
    val go: (String) -> Unit = { q ->
        keyboard?.hide()
        // 유튜브 링크를 넣으면 바로 재생하거나 플레이리스트로 가져와요
        if (extractUrl(q) != null) { vm.handleSharedText(q); text = "" } else { text = q; vm.search(q) }
    }
    val feats = remember(text) { Features.match(text, 3) }
    val results = vm.searchResults
    // 내 목록과 유튜브를 한 번에: 내 곡은 쓰는 동안 바로 떠요
    val mine = remember(text, vm.playlists) {
        val q = text.trim()
        if (q.isEmpty()) emptyList() else vm.playlists.flatMap { p -> p.tracks.map { p.id to it } }.distinctBy { it.second.url }
            .filter { (_, t) -> t.title.contains(q, true) || t.artist.contains(q, true) }.take(6)
    }
    val showing = text.isNotEmpty() && (vm.searching || vm.searchError != null || results.isNotEmpty())
    val thumb: @Composable (Track) -> Unit = { t ->
        AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)))
    }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 760.dp).fadeUnderStatusBar(), contentPadding = pagePad(bottomInset)) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PageHead("찾기")
                TextField(
                    value = text, onValueChange = { text = it; if (it.isEmpty()) vm.clearSearch() },
                    placeholder = { Text("곡, 가수, 유튜브 링크") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = ""; vm.clearSearch() }) { Icon(Icons.Default.Close, "지우기") } },
                    singleLine = true, glass = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(text) }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = SIDE)
                )
                if (text.trim().length >= 6 && text.trim().contains(' ') && extractUrl(text) == null) Row(
                    Modifier.fillMaxWidth().clickable { keyboard?.hide(); vm.searchByLyric(text.trim()) }.padding(horizontal = SIDE, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Lyrics, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("이 문장을 가사로 찾기", fontWeight = FontWeight.SemiBold)
                }
                feats.forEach { f -> Box(Modifier.padding(horizontal = SIDE)) { FeatureRow(f, { FeatureNav.open(f.open) }) } }
            }
        }
        if (mine.isNotEmpty()) {
            item(key = "mineT") { Caption("내 목록에서") }
            items(mine, key = { "m" + it.second.url }) { (pid, t) ->
                PlainRow(t.shownTitle, t.shownArtist, live = if (t.url == vm.playingUrl) vm.isPlaying else null, onClick = { vm.playTrackIn(pid, t.url) }, onLongClick = { onTrackMenu(t, pid, -1) }) { thumb(t) }
            }
        }
        if (vm.lyricHits.isNotEmpty()) {
            item(key = "lyT") { Caption("이 가사가 들어간 내 곡") }
            items(vm.lyricHits, key = { "l" + it.url }) { t ->
                PlainRow(t.shownTitle, t.shownArtist, onClick = { vm.playList(vm.lyricHits, SEARCH_PID, vm.lyricHits.indexOf(t).coerceAtLeast(0)) }, onLongClick = { onTrackMenu(t, SEARCH_PID, -1) }) { thumb(t) }
            }
        }
        if (showing) {
            if (mine.isNotEmpty() || vm.lyricHits.isNotEmpty()) item(key = "ytT") { Caption("유튜브에서") }
            when {
                vm.searching -> item(key = "wait") { SkeletonList(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) }
                vm.searchError != null -> item(key = "err") { EmptyState(Icons.Default.SearchOff, "검색하지 못했어요", vm.searchError) }
                else -> itemsIndexed(results, key = { i, t -> "$i${t.url}" }) { i, t ->
                    val cur = vm.playingPid == SEARCH_PID && t.url == vm.playingUrl
                    PlainRow(
                        t.shownTitle, t.shownArtist, Modifier.animateItem().padding(top = if (i == 0) 10.dp else 0.dp), live = if (cur) vm.isPlaying else null,
                        onClick = { vm.playList(results, SEARCH_PID, i) }, onLongClick = { onTrackMenu(t, SEARCH_PID, i) }
                    ) { thumb(t) }
                }
            }
            return@LazyColumn
        }
        if (vm.recentQueries.isNotEmpty()) {
            item(key = "rqT") { Caption("최근 찾은 말") }
            items(vm.recentQueries.take(5), key = { "q$it" }) { q ->
                Text(q, style = MaterialTheme.typography.titleMedium, modifier = Modifier.animateItem().fillMaxWidth().clickable { go(q) }.padding(horizontal = SIDE, vertical = 12.dp))
            }
            item(key = "rqC") { Text("모두 지우기", style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), modifier = Modifier.clickable { vm.clearQueries() }.padding(horizontal = SIDE, vertical = 12.dp)) }
        }
        if (vm.recs.isNotEmpty()) {
            item(key = "recT") { Caption("듣던 곡과 비슷한 곡") }
            items(vm.recs.take(10), key = { "r" + it.url }) { t ->
                PlainRow(t.shownTitle, t.shownArtist, live = if (t.url == vm.playingUrl) vm.isPlaying else null, onClick = { vm.startRadio(t) }, onLongClick = { onTrackMenu(t, SEARCH_PID, -1) }) { thumb(t) }
            }
        }
    }
}

// ======================= 아래 유리 막대 =======================

val DOCK_HEIGHT = 60.dp

/** 폰 아래: 지금 곡 유리 막대 + 그 밑에 늘 보이는 탭 세 개 (엄지로 한 번에) */
@Composable
fun Dock(selected: AppTab?, onTab: (AppTab) -> Unit, player: (@Composable () -> Unit)?) {
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (player != null) player()
        LensTabs(selected, onTab)
    }
}

/** 탭 막대. 누르거나 끌면 선택 표시가 투명한 렌즈로 부풀어 미끄러지고, 지나가는 아이콘이 휘어 보여요 */
@Composable
private fun LensTabs(selected: AppTab?, onTab: (AppTab) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val tick = rememberTick()
    val scope = rememberCoroutineScope()
    val tabs = AppTab.entries
    val behind = LocalBackdrop.current
    val liquid = LocalGlass.current && liquidSupported && behind != null && behind.usableIn(LocalView.current)
    val spec = GlassSpecs.bar(dark, LocalGlassClear.current)
    val lensSpec = remember(dark) { GlassSpecs.lens(dark) }
    val home = (selected ?: AppTab.HOME).ordinal
    val at = remember { Animatable(home.toFloat()) }
    var touching by remember { mutableStateOf(false) }
    val lens = animateFloatAsState(if (touching) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "tabLens")
    LaunchedEffect(home, touching) { if (!touching) at.animateTo(home.toFloat(), spring(dampingRatio = 0.7f, stiffness = 360f)) }
    val near by remember { derivedStateOf { if (touching) at.value.roundToInt().coerceIn(0, tabs.size - 1) else -1 } }
    val pick by rememberUpdatedState(onTab)
    val bar = rememberBackdrop()
    val under = remember(behind, bar) { if (behind == null) bar else StackBackdrop(listOf(behind, bar)) }
    val (inkMod, flip) = rememberGlassInk(liquid && dark)
    val ink by animateColorAsState(if (flip) Color(0xFF141416) else cs.onSurface, tween(260), label = "dockInk")
    val flat = sheetColor()
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(DOCK_HEIGHT).then(inkMod)
            .graphicsLayer { val g = 1f + 0.018f * lens.value; scaleX = g; scaleY = g }
            .glassShadow(CircleShape, spec.shadow, spec.shadowAlpha)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    down.consume()
                    fun slot(x: Float) = (x / size.width * tabs.size - 0.5f).coerceIn(-0.10f, tabs.size - 0.90f)
                    var goal = slot(down.position.x)
                    touching = true
                    tick()
                    scope.launch { at.animateTo(goal, spring(dampingRatio = 0.72f, stiffness = 520f)) }
                    var last = goal.roundToInt()
                    while (true) {
                        val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        ch.consume()
                        if (!ch.pressed) break
                        goal = slot(ch.position.x)
                        if (goal.roundToInt() != last) { last = goal.roundToInt(); tick() }
                        scope.launch { at.animateTo(goal, spring(dampingRatio = 0.85f, stiffness = 1400f)) }
                    }
                    pick(tabs[goal.roundToInt().coerceIn(0, tabs.size - 1)])
                    // 톡 누른 것도 렌즈가 미끄러지는 게 보이도록 조금 더 유리로
                    scope.launch { delay(190); touching = false }
                }
            }
    ) {
        val inner = 5.dp
        val w = (maxWidth - inner * 2) / tabs.size
        // 막대 한 장 (유리 + 선택 표시 + 아이콘): 렌즈가 이걸 다시 굴절시켜요
        Box(Modifier.fillMaxSize().backdropSource(bar)) {
            Box(
                Modifier.fillMaxSize().then(
                    if (liquid) Modifier.liquidGlass(behind, CircleShape, spec, dark) else Modifier.clip(CircleShape).background(flat.copy(alpha = 0.96f))
                )
            )
            Box(Modifier.fillMaxSize().padding(inner).drawBehind {
                val cw = size.width / tabs.size
                val a = if (liquid) (1f - lens.value * 0.85f).coerceIn(0f, 1f) else 1f
                drawRoundRect(ink.copy(alpha = 0.13f * a), Offset(at.value * cw, 0f), Size(cw, size.height), CornerRadius(size.height / 2f))
            })
            Row(Modifier.fillMaxSize().padding(inner)) {
                tabs.forEach { t ->
                    val on = if (near >= 0) t.ordinal == near else t == selected
                    Column(
                        Modifier.weight(1f).fillMaxHeight().selectable(
                            selected = t == selected, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null, role = androidx.compose.ui.semantics.Role.Tab, onClick = { onTab(t) }
                        ),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(t.icon, null, Modifier.size(23.dp), tint = if (on) ink else ink.copy(alpha = 0.72f))
                        Text(t.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = if (on) ink else ink.copy(alpha = 0.72f))
                    }
                }
            }
        }
        if (liquid) Box(
            Modifier
                .offset { IntOffset((inner.toPx() + at.value * w.toPx()).roundToInt(), inner.roundToPx()) }
                .width(w).height(maxHeight - inner * 2)
                .graphicsLayer {
                    val l = lens.value
                    val v = (abs(at.velocity) * 0.022f).coerceAtMost(0.22f)
                    scaleX = (1f + 0.12f * l) * (1f + v)
                    scaleY = (1f + 0.26f * l) * (1f - v * 0.55f)
                }
                .glassShadow(CircleShape, 10.dp, 0.18f) { lens.value }
                .liquidGlass(under, CircleShape, lensSpec, dark, visible = { lens.value })
        )
    }
}

// ======================= 태블릿 =======================

/** 태블릿에서 목록을 고르기 전 오른쪽: 지금 곡 커버 하나만 크게 */
@Composable
fun NowPane(vm: MainViewModel, bottomInset: Dp, onOpen: () -> Unit) {
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(bottom = bottomInset).padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (vm.currentIndex < 0) {
            EmptyState(Icons.Default.MusicNote, "무엇을 들을까요?", "왼쪽에서 플레이리스트를 골라 보세요")
            return@Column
        }
        HiResImage(vm.nowArt, null, Modifier.weight(1f, fill = false).widthIn(max = 520.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(24.dp)).clickable(onClick = onOpen))
        Spacer(Modifier.height(28.dp))
        Text(TitleClean.title(vm.nowTitle, vm.nowArtist), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(TitleClean.artist(vm.nowArtist), style = MaterialTheme.typography.bodyLarge, color = subtle(0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

val WIDE_BAR_HEIGHT = 84.dp

/** 태블릿 아래 재생 막대: 왼쪽 지금 곡 · 가운데 조작과 재생 바 · 오른쪽 대기열/펼치기 */
@Composable
fun WideBar(vm: MainViewModel, onOpen: () -> Unit, onQueue: () -> Unit, modifier: Modifier = Modifier) {
    val slow = rememberSlowClock(vm.isPlaying)
    GlassSurface(modifier.fillMaxWidth().height(WIDE_BAR_HEIGHT).liveGlow(vm, 24.dp, thin = true), shape = RoundedCornerShape(24.dp), strong = true) {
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
