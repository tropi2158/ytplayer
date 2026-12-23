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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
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
import androidx.compose.ui.focus.onFocusChanged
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
    vm: MainViewModel, s: SharedTransitionScope?, a: AnimatedVisibilityScope?, bottomInset: Dp, tablet: Boolean = false,
    onOpen: (String) -> Unit, onPlaylistMenu: (String) -> Unit, onAdd: () -> Unit, onSettings: () -> Unit, onTrackMenu: (Track) -> Unit
) {
    LaunchedEffect(Unit) { vm.refreshAutoLists() }
    var part by rememberSaveable { mutableIntStateOf(0) } // 플레이리스트 · 가수 · 앨범 · 노래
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
    val head: @Composable () -> Unit = {
        PageHead(if (tag.isEmpty()) "보관함" else "#$tag") {
            GlassIconButton(Icons.Default.Add, "새 플레이리스트", onAdd, iconSize = 23.dp)
            Box {
                GlassIconButton(Icons.Default.MoreHoriz, "메뉴", { menu = true }, iconSize = 21.dp)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    fun item(f: () -> Unit): () -> Unit = { menu = false; f() }
                    DropdownMenuItem(text = { Text("조건 목록 만들기") }, leadingIcon = { Icon(Icons.Default.AutoAwesome, null) }, onClick = item { MoreUi.rule = SmartRule() })
                    DropdownMenuItem(text = { Text("다른 앱의 목록 옮기기") }, leadingIcon = { Icon(Icons.Default.PlaylistAdd, null) }, onClick = item { MoreUi.importText = true })
                    DropdownMenuItem(text = { Text("휴지통") }, leadingIcon = { Icon(Icons.Default.DeleteOutline, null) }, onClick = item { MoreUi.trash = true })
                    if (tag.isNotEmpty()) DropdownMenuItem(text = { Text("전체 보기") }, leadingIcon = { Icon(Icons.Default.Close, null) }, onClick = item { tag = "" })
                    tags.filter { it != tag }.forEach { t -> DropdownMenuItem(text = { Text("#$t") }, leadingIcon = { Icon(Icons.Default.Label, null) }, onClick = item { tag = t }) }
                }
            }
            GlassIconButton(Icons.Default.Settings, "설정", onSettings, iconSize = 21.dp)
        }
        Segmented(listOf("목록", "가수", "앨범", "노래"), part, { part = it }, Modifier.widthIn(max = 460.dp).padding(horizontal = SIDE, vertical = 8.dp))
        DataLine(Modifier.padding(horizontal = SIDE).padding(bottom = 8.dp))
        if (DataGuard.offline) Text("오프라인이에요. 저장한 곡만 재생돼요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), modifier = Modifier.padding(horizontal = SIDE))
    }
    val none: @Composable () -> Unit = {
        EmptyState(
            Icons.Default.LibraryMusic, "플레이리스트를 가져와 보세요", "유튜브 플레이리스트 링크를 넣으면 바로 들을 수 있어요",
            action = { Button(onClick = onAdd) { Text("플레이리스트 추가") } }
        )
    }
    val songs = remember(vm.playlists, part) { if (part != 3) emptyList() else vm.playlists.flatMap { it.tracks }.distinctBy { it.url }.sortedBy { it.shownTitle.lowercase() } }
    // 태블릿: 좋아요와 저절로 모인 목록은 위에 작은 칸으로, 아래에는 내 커버만
    val tiles = tablet && tag.isEmpty()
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
        GridCells.Adaptive(if (tablet) 172.dp else 150.dp),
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
        if (part == 1) {
            // 구독한 가수 먼저, 그다음 내 목록에 두 곡 넘게 있는 가수
            val known = vm.follows.map { it.title.lowercase() }.toSet()
            val local = vm.playlists.flatMap { it.tracks }.distinctBy { it.url }.groupBy { it.shownArtist }.filter { (n, l) -> n.isNotBlank() && l.size >= 2 && n.lowercase() !in known }
                .entries.sortedByDescending { it.value.size }.take(60).map { (n, l) -> Ytm.Item(Ytm.Kind.ARTIST, "artist:$n", n, "${l.size}곡", l.first().thumb) }
            if (vm.follows.isEmpty() && local.isEmpty()) item(key = "noA", span = full) { EmptyState(Icons.Default.PersonAdd, "구독한 가수가 없어요", "찾기에서 가수를 찾아 구독해 보세요") }
            if (vm.follows.isNotEmpty()) item(key = "fT", span = full) { Box(bleed) { ShelfHead("구독 중 ${vm.follows.size}") } }
            gridItems(vm.follows, key = { "f" + it.id }) { x -> CoverItem(vm, x, Modifier.animateItem(), onOpen, onTrackMenu) }
            if (local.isNotEmpty()) item(key = "lT", span = full) { Box(bleed) { ShelfHead("내 목록의 가수") } }
            gridItems(local, key = { "l" + it.id }) { x -> CoverItem(vm, x, Modifier.animateItem(), onOpen, onTrackMenu) }
            return@LazyVerticalGrid
        }
        if (part == 2) {
            if (vm.saved.isEmpty()) item(key = "noB", span = full) { EmptyState(Icons.Default.Album, "담은 앨범이 없어요", "앨범 화면에서 '담기'를 누르면 여기에 모여요") }
            gridItems(vm.saved, key = { "b" + it.id }) { x -> CoverItem(vm, x, Modifier.animateItem(), onOpen, onTrackMenu) }
            return@LazyVerticalGrid
        }
        if (part == 3) {
            if (songs.isEmpty()) item(key = "noC", span = full) { EmptyState(Icons.Default.MusicNote, "아직 곡이 없어요", "좋아요를 누르거나 목록에 담은 곡이 모두 모여요") }
            else item(key = "allS", span = full) { Box(bleed) { ShelfHead("${songs.size}곡") { vm.playShelf(songs, "songs", "내 노래", 0) } } }
            items(songs.size, key = { "s" + songs[it].url }, span = { full() }) { i -> Box(bleed) { SongLine(vm, songs[i], Modifier.padding(horizontal = SIDE - 6.dp), onMenu = { onTrackMenu(songs[i]) }) { vm.playShelf(songs, "songs", "내 노래", i) } } }
            return@LazyVerticalGrid
        }
        if (tiles) item(key = "tiles", span = full) { Box(bleed) { HomeTiles(vm, lists.filter { it.id == FAV_ID } + vm.autoLists, SIDE, onOpen, hold) } }
        gridItems(if (tiles) lists.filter { it.id != FAV_ID } else lists, key = { it.id }) { p ->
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
        if (!tablet && tag.isEmpty() && vm.autoLists.isNotEmpty()) {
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
    val (zoom, mark) = rememberZoomSource()
    Column(modifier) {
        Box(zoom.fillMaxWidth().aspectRatio(1f).springClick(onLongClick = { longTick(); onMenu() }) { tick(); mark(); onOpen() }) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).backdropSource(drop)
            ) { PlaylistCover(p, Modifier.sharedEl("cover-${p.id}", s, a).fillMaxSize(), 22.dp) }
            if (p.tracks.isNotEmpty()) CompositionLocalProvider(LocalBackdrop provides drop) {
                GlassSurface(
                    Modifier.align(Alignment.BottomEnd).padding(9.dp).size(46.dp), shape = CircleShape, inkOver = true,
                    onClick = { if (mine) vm.togglePlay() else vm.playOrResume(p.id) }
                ) { PlayPauseIcon(mine && vm.isPlaying, 25.dp) }
            }
        }
        Text(p.shownName(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp, top = 9.dp))
        Text(if (down != null) "저장 중 ${down.first}/${down.second}" else "${p.tracks.size}곡", style = MaterialTheme.typography.bodySmall, color = subtle(0.55f), modifier = Modifier.padding(start = 3.dp))
    }
}

// ======================= 찾기 =======================

@Composable
fun SearchPage(vm: MainViewModel, bottomInset: Dp, onOpen: (String) -> Unit, onTrackMenu: (Track, String, Int) -> Unit) {
    LaunchedEffect(vm.playingUrl, vm.online, DataGuard.savedOnlyUi) { vm.loadRecs(); vm.loadGenres() }
    DataGuard.Browse()
    var text by rememberSaveable { mutableStateOf(vm.lastQuery) }
    LaunchedEffect(vm.lastQuery) { if (vm.lastQuery.isNotEmpty()) text = vm.lastQuery }
    val keyboard = LocalSoftwareKeyboardController.current
    // 검색 칸을 누르면 최근 찾은 말을, 아니면 둘러보기를
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(typing) { focus.clearFocus() }
    val go: (String) -> Unit = { q ->
        keyboard?.hide(); focus.clearFocus()
        // 유튜브 링크를 넣으면 바로 재생하거나 플레이리스트로 가져와요
        if (extractUrl(q) != null) { vm.handleSharedText(q); text = "" } else { text = q; vm.search(q) }
    }
    val feats = remember(text) { Features.match(text, 3) }
    val results = vm.searchItems
    // 내 목록과 유튜브를 한 번에: 내 곡은 쓰는 동안 바로 떠요
    val mine = remember(text, vm.playlists) {
        val q = text.trim()
        if (q.isEmpty()) emptyList() else vm.playlists.flatMap { p -> p.tracks.map { p.id to it } }.distinctBy { it.second.url }
            .filter { (_, t) -> t.title.contains(q, true) || t.artist.contains(q, true) }.take(6)
    }
    val showing = text.isNotEmpty() && vm.suggestions.isEmpty() && (vm.searching || vm.searchError != null || results.isNotEmpty())
    val thumb: @Composable (Track) -> Unit = { t ->
        AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)))
    }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 760.dp).fadeUnderStatusBar(), contentPadding = pagePad(bottomInset)) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PageHead("찾기")
                TextField(
                    value = text, onValueChange = { text = it; if (it.isEmpty()) vm.clearSearch() else vm.suggest(it) },
                    placeholder = { Text("노래, 가수, 앨범, 유튜브 링크") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = ""; vm.clearSearch() }) { Icon(Icons.Default.Close, "지우기") } },
                    singleLine = true, glass = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(text) }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = SIDE).onFocusChanged { typing = it.hasFocus }
                )
                if (showing) Segmented(
                    Ytm.Find.entries.map { it.label } + "유튜브 전체", vm.find?.ordinal ?: Ytm.Find.entries.size, { keyboard?.hide(); vm.findAs(Ytm.Find.entries.getOrNull(it)) },
                    Modifier.widthIn(max = 620.dp).padding(horizontal = SIDE)
                )
                // 쓰는 동안 이어질 말
                vm.suggestions.forEach { q ->
                    Row(Modifier.fillMaxWidth().clickable { go(q) }.padding(horizontal = SIDE, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = subtle(0.5f))
                        Spacer(Modifier.width(14.dp))
                        Text(q, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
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
            if (mine.isNotEmpty() || vm.lyricHits.isNotEmpty()) item(key = "ytT") { Caption("찾은 음악") }
            when {
                vm.searching -> item(key = "wait") { SkeletonList(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) }
                vm.searchError != null -> item(key = "err") { EmptyState(Icons.Default.SearchOff, "검색하지 못했어요", vm.searchError) }
                else -> itemsIndexed(results, key = { i, x -> "$i${x.id}" }) { _, x ->
                    val t = x.track
                    if (t != null) SongLine(vm, t, Modifier.animateItem().padding(horizontal = SIDE - 6.dp), onMenu = { onTrackMenu(t, SEARCH_PID, -1) }) { vm.startRadio(t, quiet = true) }
                    else PlainRow(x.title, x.sub, Modifier.animateItem(), onClick = { onOpen("yt:" + x.id) }, onLongClick = { onOpen("yt:" + x.id) }) {
                        AsyncImage(model = x.art, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(56.dp).clip(if (x.kind == Ytm.Kind.ARTIST) CircleShape else RoundedCornerShape(10.dp)))
                    }
                }
            }
            return@LazyColumn
        }
        if (typing && text.isEmpty() && vm.recentQueries.isNotEmpty()) {
            item(key = "rqT") { Caption("최근 찾은 말") }
            items(vm.recentQueries.take(8), key = { "q$it" }) { q ->
                Text(q, style = MaterialTheme.typography.titleMedium, modifier = Modifier.animateItem().fillMaxWidth().clickable { go(q) }.padding(horizontal = SIDE, vertical = 12.dp))
            }
            item(key = "rqC") { Text("모두 지우기", style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), modifier = Modifier.clickable { vm.clearQueries() }.padding(horizontal = SIDE, vertical = 12.dp)) }
            return@LazyColumn
        }
        item(key = "shorts") {
            Row(
                Modifier.padding(horizontal = SIDE).padding(top = 18.dp).fillMaxWidth().springClick { MoreUi.shorts = true }.clip(RoundedCornerShape(22.dp)).background(subtle(0.08f)).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Swipe, null, Modifier.size(28.dp))
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text("훑어듣기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("위로 넘기며 새 노래의 후렴을 들어요", style = MaterialTheme.typography.bodySmall, color = subtle(0.6f))
                }
                Icon(Icons.Default.ChevronRight, null, tint = subtle(0.5f))
            }
        }
        // 장르·분위기: 색 없이 글자 칸만
        vm.genres.forEachIndexed { n, (head, list) ->
            item(key = "g$n") {
                ShelfHead(if (head.startsWith("분위기")) "분위기" else head)
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = SIDE)) {
                    val cols = (maxWidth / 165.dp).toInt().coerceIn(2, 5)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        list.chunked(cols).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { g ->
                                    val (zoom, mark) = rememberZoomSource()
                                    Box(zoom.weight(1f).height(56.dp).springClick { mark(); onOpen("yt:genre:${g.params}:${g.name}") }.clip(RoundedCornerShape(16.dp)).background(subtle(0.08f)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                                        Text(g.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        if (vm.genres.isEmpty()) item(key = "gWait") {
            ShelfHead("장르·분위기")
            val why = vm.genreWhy
            if (why == null) Text("불러오고 있어요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), modifier = Modifier.padding(horizontal = SIDE))
            else EmptyState(Icons.Default.CloudOff, "장르를 불러오지 못했어요", why, action = { Button(onClick = { vm.loadGenres() }) { Text("다시 불러오기") } })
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

/**
 * 폰 아래: 지금 곡 유리 막대 + 그 밑에 탭 세 개 (엄지로 한 번에).
 * 목록을 내리면 탭이 왼쪽 동그라미로 줄고 재생 막대가 그 옆자리로 내려와요. 두 유리는 한 덩어리라
 * 가까워지는 동안 물방울처럼 이어졌다가 끊어져요. fold = 0 펼침 / 1 접힘
 */
@Composable
fun Dock(selected: AppTab?, onTab: (AppTab) -> Unit, fold: State<Float>, onUnfold: () -> Unit, player: (@Composable (compact: Float, bare: Gel?) -> Unit)?) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val behind = LocalBackdrop.current
    val liquid = LocalGlass.current && liquidSupported && behind != null && behind.usableIn(LocalView.current)
    val clear = LocalGlassClear.current
    val spec = remember(dark, clear) { GlassSpecs.bar(dark, clear) }
    val glass = rememberBackdrop()
    val pair = remember { GlassPair() }
    val gelTabs = rememberGel()
    val gelPlayer = rememberGel()
    // 재생 막대가 없으면 접지 않아요 (동그라미만 덩그러니 남으니까요)
    val f: () -> Float = if (player == null) ({ 0f }) else ({ fold.value })
    Layout(
        contents = listOf(
            { if (liquid) Box(Modifier.liquidPair(behind!!, pair, spec, dark, glass, gelTabs, if (player != null) gelPlayer else null)) },
            { LensTabs(selected, onTab, f, onUnfold, if (liquid) glass else null, gelTabs) },
            { if (player != null) player(fold.value, if (liquid) gelPlayer else null) }
        ),
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
    ) { (under, tabs, bar), c ->
        val w = c.maxWidth
        val t = f()                       // 살짝 넘치는 값까지 그대로 써서 출렁이게
        val k = t.coerceIn(0f, 1f)
        val small = BAR_COMPACT_HEIGHT.toPx()
        val gap = 8.dp.toPx()
        fun mix(a: Float, b: Float, v: Float) = a + (b - a) * v
        val tabW = mix(w.toFloat(), small, t).coerceIn(small * 0.86f, w.toFloat()).roundToInt()
        val tabH = mix(DOCK_HEIGHT.toPx(), small, k).roundToInt()
        val barX = mix(0f, small + gap, t).coerceAtLeast(0f).roundToInt()
        val tp = tabs.first().measure(Constraints.fixed(tabW, tabH))
        val bp = bar.firstOrNull()?.measure(Constraints.fixedWidth(w - barX))
        val lift = mix(tabH + gap, 0f, t)  // 재생 막대 바닥이 탭 바닥에서 떠 있는 높이
        val h = if (bp == null) tabH else maxOf(tabH, (bp.height + lift).roundToInt())
        val tabY = h - tabH
        val barY = if (bp == null) 0 else (h - lift - bp.height).roundToInt()
        val gp = under.firstOrNull()?.measure(Constraints.fixed(w, h))
        layout(w, h) {
            pair.a = Rect(0f, tabY.toFloat(), tabW.toFloat(), (tabY + tabH).toFloat())
            pair.b = bp?.let { Rect(barX.toFloat(), barY.toFloat(), (barX + it.width).toFloat(), (barY + it.height).toFloat()) }
            // 가만히 있을 땐 거의 떨어져 있고, 움직이는 동안 끈끈해져요
            pair.join = (10f + 46f * 4f * k * (1f - k)).dp.toPx()
            gp?.place(0, 0)
            tp.place(0, tabY)
            bp?.place(barX, barY)
        }
    }
}

/** 태블릿 아래 가운데 탭 (글자 옆에 아이콘, 낮은 유리 막대) */
@Composable
fun TopTabs(selected: AppTab?, onTab: (AppTab) -> Unit, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val behind = LocalBackdrop.current
    val liquid = LocalGlass.current && liquidSupported && behind != null && behind.usableIn(LocalView.current)
    val clear = LocalGlassClear.current
    val spec = remember(dark, clear) { GlassSpecs.bar(dark, clear) }
    val glass = rememberBackdrop()
    val pair = remember { GlassPair() }
    val gel = rememberGel()
    Box(modifier.width(270.dp).height(46.dp)) {
        if (liquid) Box(Modifier.fillMaxSize().onSizeChanged { pair.a = Rect(0f, 0f, it.width.toFloat(), it.height.toFloat()) }.liquidPair(behind!!, pair, spec, dark, glass, gel))
        LensTabs(selected, onTab, { 0f }, {}, if (liquid) glass else null, gel, inline = true)
    }
}

/**
 * 탭 막대. 누르거나 끌면 선택 표시가 투명한 렌즈로 부풀어 미끄러지고, 지나가는 아이콘이 휘어 보여요.
 * 접히면 지금 탭 아이콘만 가운데 남고, 누르면 다시 펴져요. glass = Dock이 그린 유리 (없으면 납작한 판)
 */
@Composable
private fun LensTabs(selected: AppTab?, onTab: (AppTab) -> Unit, fold: () -> Float, onUnfold: () -> Unit, glass: LayerBackdrop?, gel: Gel, inline: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val tick = rememberTick()
    val scope = rememberCoroutineScope()
    val tabs = AppTab.bar
    val behind = LocalBackdrop.current
    val lensSpec = remember(dark) { GlassSpecs.lens(dark) }
    val home = (selected ?: AppTab.HOME).ordinal
    val at = remember { Animatable(home.toFloat()) }
    var touching by remember { mutableStateOf(false) }
    val lens = animateFloatAsState(if (touching) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 380f), label = "tabLens")
    LaunchedEffect(home, touching) { if (!touching) at.animateTo(home.toFloat(), spring(dampingRatio = 0.7f, stiffness = 360f)) }
    val near by remember { derivedStateOf { if (touching) at.value.roundToInt().coerceIn(0, tabs.size - 1) else -1 } }
    val pick by rememberUpdatedState(onTab)
    val unfold by rememberUpdatedState(onUnfold)
    val foldNow by rememberUpdatedState(fold)
    val icons = rememberBackdrop()
    val under = remember(behind, glass, icons) { StackBackdrop(listOfNotNull(behind, glass, icons)) }
    val (inkMod, flip) = rememberGlassInk(glass != null && dark)
    val ink by animateColorAsState(if (flip) Color(0xFF141416) else cs.onSurface, tween(260), label = "dockInk")
    val flat = sheetColor()
    val folded by remember { derivedStateOf { foldNow() > 0.5f } }
    var full by remember { mutableIntStateOf(0) } // 펼쳤을 때의 폭
    Box(
        (if (inline) Modifier.fillMaxSize() else Modifier).then(inkMod)
            .onSizeChanged { if (foldNow() <= 0f) full = it.width }
            .then(if (glass == null) Modifier.glassShadow(CircleShape, 24.dp, 0.14f) else Modifier)
            .semantics { if (folded) { contentDescription = "탭 펼치기"; onClick { unfold(); true } } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    down.consume()
                    gel.at = down.position
                    scope.launch { gel.press.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 900f)) }
                    fun release() { scope.launch { gel.press.animateTo(0f, spring(dampingRatio = 0.38f, stiffness = 420f)) } }
                    if (foldNow() > 0.5f) {
                        // 동그라미: 누르면 펴지기만 해요
                        tick()
                        while (true) {
                            val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            ch.consume()
                            if (!ch.pressed) { unfold(); break }
                        }
                        release()
                        return@awaitEachGesture
                    }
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
                        gel.at = ch.position
                        goal = slot(ch.position.x)
                        if (goal.roundToInt() != last) { last = goal.roundToInt(); tick() }
                        scope.launch { at.animateTo(goal, spring(dampingRatio = 0.85f, stiffness = 1400f)) }
                    }
                    release()
                    pick(tabs[goal.roundToInt().coerceIn(0, tabs.size - 1)])
                    // 톡 누른 것도 렌즈가 미끄러지는 게 보이도록 조금 더 유리로
                    scope.launch { delay(190); touching = false }
                }
            }
    ) {
        val inner = if (inline) 4.dp else 5.dp
        // 선택 표시 + 아이콘: 렌즈가 유리와 함께 다시 굴절시켜요. 접히는 동안에도 펼친 폭 그대로 두고 옆으로 밀기만 해서 아이콘이 찌그러지지 않아요
        Box(Modifier.fillMaxSize().backdropSource(icons).clip(CircleShape).then(if (glass == null) Modifier.background(flat.copy(alpha = 0.96f)) else Modifier)) {
            Box(Modifier.fillMaxSize().layout { m, c ->
                val w = maxOf(full, c.maxWidth)
                val p = m.measure(Constraints.fixed(w, c.maxHeight))
                layout(c.maxWidth, c.maxHeight) {
                    val k = foldNow().coerceIn(0f, 1f)
                    val cell = (w - inner.toPx() * 2) / tabs.size
                    val center = inner.toPx() + cell * (home + 0.5f)
                    p.place((k * (c.maxWidth / 2f - center)).roundToInt(), 0)
                }
            }.padding(inner).drawBehind {
                val cw = size.width / tabs.size
                val a = (if (glass != null) (1f - lens.value * 0.85f).coerceIn(0f, 1f) else 1f) * (1f - foldNow() * 1.6f).coerceIn(0f, 1f)
                if (a > 0f) drawRoundRect(ink.copy(alpha = 0.13f * a), Offset(at.value * cw, 0f), Size(cw, size.height), CornerRadius(size.height / 2f))
            }) {
                Row(Modifier.fillMaxSize()) {
                    tabs.forEach { t ->
                        val on = if (near >= 0) t.ordinal == near else t == selected
                        val mine = t.ordinal == home
                        val m = Modifier.weight(1f).fillMaxHeight()
                                .graphicsLayer { alpha = if (mine) 1f else (1f - foldNow() * 2.4f).coerceIn(0f, 1f) }
                                .then(
                                    if (folded) Modifier.clearAndSetSemantics {} else Modifier.selectable(
                                        selected = t == selected, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = null, role = androidx.compose.ui.semantics.Role.Tab, onClick = { onTab(t) }
                                    )
                                )
                        if (inline) Row(m, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Icon(t.icon, null, Modifier.popOn(on, on).size(18.dp), tint = if (on) ink else ink.copy(alpha = 0.72f))
                            Spacer(Modifier.width(7.dp))
                            Text(t.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (on) ink else ink.copy(alpha = 0.72f), maxLines = 1)
                        } else Column(m, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(t.icon, null, Modifier.popOn(on, on).size(23.dp).graphicsLayer { translationY = foldNow().coerceIn(0f, 1f) * 8.dp.toPx() }, tint = if (on) ink else ink.copy(alpha = 0.72f))
                            Text(
                                t.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = if (on) ink else ink.copy(alpha = 0.72f), maxLines = 1, softWrap = false,
                                modifier = Modifier.graphicsLayer { alpha = (1f - foldNow() * 2.4f).coerceIn(0f, 1f) }
                            )
                        }
                    }
                }
            }
        }
        if (glass != null && !folded) Box(
            Modifier
                .layout { m, c ->
                    val cell = (c.maxWidth - inner.toPx() * 2) / tabs.size
                    val p = m.measure(Constraints.fixed(cell.roundToInt().coerceAtLeast(0), (c.maxHeight - inner.roundToPx() * 2).coerceAtLeast(0)))
                    layout(p.width, p.height) { p.place((inner.toPx() + at.value * cell).roundToInt(), inner.roundToPx()) }
                }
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

val WIDE_BAR_HEIGHT = 84.dp

/** 태블릿 아래 재생 막대: 왼쪽 지금 곡 · 가운데 조작과 재생 바 · 오른쪽 대기열/펼치기 */
@Composable
fun WideBar(vm: MainViewModel, onOpen: () -> Unit, onQueue: () -> Unit, modifier: Modifier = Modifier, onSide: (() -> Unit)? = null) {
    val slow = rememberSlowClock(vm.isPlaying)
    GlassSurface(modifier.fillMaxWidth().height(WIDE_BAR_HEIGHT).onGloballyPositioned { ArtMorph.bar(it.boundsInRoot(), 24f) }.liveGlow(vm, 24.dp, thin = true), shape = RoundedCornerShape(24.dp), strong = true) {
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
                            .pointerInput(Unit) { detectTapGestures { o -> vm.userSeek((o.x / size.width * vm.durationMs).toLong()) } }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                                    onDragEnd = { drag?.let { vm.userSeek((it * vm.durationMs).toLong()) }; drag = null },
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
                if (onSide != null) IconButton(onClick = onSide) { Icon(Icons.Default.ViewSidebar, "옆판 펴기") }
                IconButton(onClick = onOpen) { Icon(Icons.Default.OpenInFull, "재생 화면 펼치기", Modifier.size(20.dp)) }
            }
        }
    }
}
