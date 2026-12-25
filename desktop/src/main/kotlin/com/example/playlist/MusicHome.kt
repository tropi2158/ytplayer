@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.playlist

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ytplaylist.Ytm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private typealias TrackMenu = (Track, String, Int) -> List<ContextMenuItem>

/** openId 가 이 값이면 가수·앨범·믹스 화면을 크게 보여줘요 */
const val PAGE_ID = "__page__"

/** 음악 앱 홈: 나를 위한 곡·차트·믹스·새 앨범·장르. 내용은 안드로이드와 같은 곳에서 와요 */
class MusicHome(private val app: AppState) {
    var songs by mutableStateOf<List<Track>>(emptyList())
        private set
    var mine by mutableStateOf(false)
        private set
    var chart by mutableStateOf<List<Track>>(emptyList())
        private set
    var fresh by mutableStateOf<List<Ytm.Item>>(emptyList())
        private set
    var shelves by mutableStateOf<List<Ytm.Shelf>>(emptyList())
        private set
    var mixes by mutableStateOf<List<Ytm.Item>>(emptyList())
        private set
    var genres by mutableStateOf<List<Ytm.Genre>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    private var at = 0L

    /** 저장해 둔 홈을 먼저 보여주고, 3시간이 지났으면 새로 불러와요 */
    fun load(force: Boolean = false) {
        if (at == 0L && songs.isEmpty()) runCatching {
            val o = JSONObject(app.prefs.getString("home_cache", null) ?: return@runCatching)
            songs = Store.parseTracks(o.getJSONArray("songs")); mine = o.optBoolean("mine")
            chart = Store.parseTracks(o.getJSONArray("chart"))
            fresh = Ytm.Item.list(o.getJSONArray("new").toString())
            shelves = o.getJSONArray("shelves").let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Ytm.Shelf(it.getString("t"), Ytm.Item.list(it.getJSONArray("l").toString())) } } }
            at = o.getLong("at")
        }
        app.scope.launch { loadMixes() }
        if (busy || !app.online) return
        if (genres.isEmpty()) app.scope.launch {
            genres = withContext(Dispatchers.IO) { runCatching { Ytm.genres() }.getOrDefault(emptyList()) }.flatMap { it.second }
        }
        if (!force && System.currentTimeMillis() - at < 3 * 3600_000L) return
        busy = true
        app.scope.launch {
            // 묶음마다 따로 불러서, 하나가 안 돼도 나머지는 보여요
            fun <T> get(f: () -> List<T>) = async(Dispatchers.IO) { runCatching(f).getOrDefault(emptyList()) }
            val feed = get { Ytm.home() }
            val top = get { Ytm.chart() }
            val albums = get { Ytm.newAlbums() }
            val my = forMe()
            val lists = feed.await()
            val picked = my.ifEmpty { lists.firstOrNull { s -> s.items.all { it.track != null } }?.items?.mapNotNull { it.track }.orEmpty() }
            if (picked.isNotEmpty()) { songs = picked; mine = my.isNotEmpty() }
            top.await().take(40).let { if (it.isNotEmpty()) chart = it }
            albums.await().let { if (it.isNotEmpty()) fresh = it }
            lists.filter { s -> s.items.all { it.kind == Ytm.Kind.LIST } }.take(3).let { if (it.isNotEmpty()) shelves = it }
            if (songs.isNotEmpty() || chart.isNotEmpty()) { at = System.currentTimeMillis(); save() }
            busy = false
        }
    }

    private fun save() {
        fun tracks(l: List<Track>) = JSONArray().apply { l.forEach { put(Store.trackToJson(it)) } }
        val o = JSONObject().put("at", at).put("mine", mine).put("songs", tracks(songs)).put("chart", tracks(chart)).put("new", JSONArray(Ytm.Item.save(fresh)))
            .put("shelves", JSONArray().apply { shelves.forEach { put(JSONObject().put("t", it.title).put("l", JSONArray(Ytm.Item.save(it.items)))) } })
        app.prefs.edit().putString("home_cache", o.toString()).apply()
    }

    /** 자주 들은 곡 셋에서 이어지는 라디오를 번갈아 섞어요 */
    private suspend fun forMe(): List<Track> = coroutineScope {
        val heard = Stats.snapshot(app.prefs).tracks.filter { videoIdOf(it.url) != null }.sortedByDescending { it.ms }.take(12).map { it.url }.shuffled()
        val seeds = heard.ifEmpty { app.playlists.flatMap { it.tracks }.map { it.url }.filter { videoIdOf(it) != null }.shuffled() }.take(3)
        val have = app.playlists.flatMap { it.tracks }.map { it.url }.toSet()
        val pools = seeds.map { u -> async(Dispatchers.IO) { runCatching { Ytm.radio(videoIdOf(u)!!) }.getOrDefault(emptyList()).filter { it.url !in have } } }.awaitAll()
        (0 until (pools.maxOfOrNull { it.size } ?: 0)).flatMap { i -> pools.mapNotNull { it.getOrNull(i) } }.distinctBy { it.url }.take(30)
    }

    /** 자주 들은 가수마다 믹스 하나씩 (여섯 개까지) */
    private suspend fun loadMixes() {
        val lib = app.playlists.flatMap { it.tracks }.distinctBy { it.url }
        mixes = withContext(Dispatchers.IO) {
            val heard = Stats.snapshot(app.prefs).tracks.filter { videoIdOf(it.url) != null && it.artist.isNotBlank() }.groupBy { TitleClean.artist(it.artist) }
                .entries.sortedByDescending { e -> e.value.sumOf { it.ms } }.map { (n, l) -> l.maxBy { it.ms }.let { Triple(n, it.url, it.thumb) } }
            val own = lib.filter { videoIdOf(it.url) != null && it.shownArtist.isNotBlank() }.groupBy { it.shownArtist }
                .entries.sortedByDescending { it.value.size }.take(12).map { (n, l) -> Triple(n, l.first().url, l.first().thumb) }
            (heard + own).filter { it.first.isNotBlank() }.distinctBy { it.first.lowercase() }.take(6)
                .map { (n, url, pic) -> Ytm.Item(Ytm.Kind.LIST, "mix:${videoIdOf(url)}:${n.replace(":", " ")}", "$n 믹스", "비슷한 노래까지", pic) }
        }
    }

    // ----- 가수·앨범·믹스 화면 -----
    var pages by mutableStateOf<List<Ytm.Page>>(emptyList())
        private set
    var opening by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null

    fun open(i: Ytm.Item) = open { Ytm.run { if (i.id.startsWith("mix:")) i.id.split(":", limit = 3).let { mixPage(it[1], it[2]) } else page(i.id) } }
    fun openGenre(g: Ytm.Genre) = open { Ytm.genre(g.params, g.name) }

    private fun open(get: () -> Ytm.Page) {
        job?.cancel()
        if (app.openId != PAGE_ID) pages = emptyList()
        app.openId = PAGE_ID; opening = true; error = null
        job = app.scope.launch {
            try { val p = withContext(Dispatchers.IO) { get() }; pages = pages + p }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = friendlyError(e) }
            opening = false
        }
    }

    fun back() {
        job?.cancel()
        val failed = error != null || opening
        // 홈으로 나갈 때는 내용을 그대로 둬요 (사라지는 동안 빈 화면이 보이지 않게)
        if (pages.size <= (if (failed) 0 else 1)) { app.openId = null; return }
        opening = false; error = null
        if (!failed) pages = pages.dropLast(1)
    }

    fun keep(p: Ytm.Page) {
        app.updatePlaylists(app.playlists + Playlist(Store.newId(), p.title, "", p.tracks.distinctBy { it.url }))
        app.toast("'${p.title}'을(를) 내 목록에 넣었어요")
    }
}

// ======================= 홈의 묶음들 =======================

private val EDGE = 40.dp

/** 격자의 양옆 여백까지 넓혀서, 옆으로 넘길 때 화면 끝까지 이어져 보여요 */
private fun Modifier.bleed(edge: Dp) = layout { m, c ->
    val e = edge.roundToPx(); val w = c.maxWidth + e * 2
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(c.maxWidth, p.height) { p.place(-e, 0) }
}

@Composable
private fun ShelfHead(title: String, scroll: ScrollableState, onRefresh: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onRefresh != null) { GlassIconButton(Icons.Default.Refresh, "새로 고르기", onRefresh, size = 34.dp, iconSize = 17.dp); Spacer(Modifier.width(8.dp)) }
        if (scroll.canScrollBackward || scroll.canScrollForward) {
            GlassIconButton(Icons.Default.KeyboardArrowLeft, "앞으로", { scope.launch { scroll.animateScrollBy(-760f) } }, size = 34.dp, iconSize = 20.dp)
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Default.KeyboardArrowRight, "더 보기", { scope.launch { scroll.animateScrollBy(760f) } }, size = 34.dp, iconSize = 20.dp)
        }
    }
}

/** 곡 묶음: 네 줄씩 옆으로. 누르면 그 곡부터 이어서 재생 */
@Composable
fun SongShelf(state: AppState, title: String, songs: List<Track>, trackMenu: TrackMenu, ranked: Boolean = false, onRefresh: (() -> Unit)? = null) {
    val gs = rememberLazyGridState()
    val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    Column(Modifier.fillMaxWidth()) {
        ShelfHead(title, gs, onRefresh)
        LazyHorizontalGrid(
            rows = GridCells.Fixed(4), state = gs, modifier = Modifier.bleed(EDGE).height(248.dp),
            contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            itemsIndexed(songs, key = { i, t -> "$i${t.url}" }) { i, t ->
                val src = remember { MutableInteractionSource() }
                val hovered by src.collectIsHoveredAsState()
                val now = t.url == state.playingUrl
                ContextMenuArea(items = { trackMenu(t, SEARCH_PID, -1) }) {
                    Row(
                        Modifier.width(340.dp).height(62.dp).clip(RoundedCornerShape(10.dp)).background(subtle(if (hovered) 0.07f else 0f))
                            .hoverable(src).pointerHoverIcon(PointerIcon.Hand).clickable { state.playList(songs, SEARCH_PID, i) }.padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Thumb(t.thumb, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                        if (ranked) Text("${i + 1}", Modifier.width(36.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                        else Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.shownTitle, style = MaterialTheme.typography.bodyMedium, fontWeight = if (now) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.shownArtist, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (now) NowPlayingBars(state.engine.isPlaying, AlbumAccent.color, Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/** 앨범·믹스·목록 묶음: 커버를 옆으로 */
@Composable
fun CardShelf(title: String, list: List<Ytm.Item>, edge: Dp = EDGE, onOpen: (Ytm.Item) -> Unit) {
    val ls = rememberLazyListState()
    Column(Modifier.fillMaxWidth()) {
        ShelfHead(title, ls)
        LazyRow(state = ls, modifier = Modifier.bleed(edge), contentPadding = PaddingValues(horizontal = edge), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            itemsIndexed(list, key = { i, it -> "$i${it.id}" }) { _, item ->
                HoverPress(Modifier.width(168.dp), onClick = { onOpen(item) }) {
                    Column {
                        val round = item.kind == Ytm.Kind.ARTIST
                        Thumb(item.art, Modifier.size(168.dp).clip(if (round) CircleShape else RoundedCornerShape(12.dp)))
                        Spacer(Modifier.height(8.dp))
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.sub.isNotBlank()) Text(item.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
fun GenreShelf(genres: List<Ytm.Genre>, onOpen: (Ytm.Genre) -> Unit) {
    val ls = rememberLazyListState()
    Column(Modifier.fillMaxWidth()) {
        ShelfHead("장르·분위기", ls)
        LazyRow(state = ls, modifier = Modifier.bleed(EDGE), contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(genres) { g ->
                Text(
                    g.name, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(CircleShape).background(subtle(0.08f)).pointerHoverIcon(PointerIcon.Hand).clickable { onOpen(g) }.padding(horizontal = 18.dp, vertical = 11.dp)
                )
            }
        }
    }
}

// ======================= 가수·앨범·믹스 화면 =======================

@Composable
fun MusicPageScreen(state: AppState, trackMenu: TrackMenu) {
    val home = state.home
    val page = home.pages.lastOrNull()
    val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val error = home.error
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(start = 32.dp, top = 8.dp, bottom = 14.dp)) { GlassIconButton(Icons.Default.ArrowBackIosNew, "뒤로", { home.back() }, size = 44.dp, iconSize = 18.dp) }
        when {
            home.opening -> SkeletonList(Modifier.weight(1f).padding(horizontal = 32.dp))
            error != null || page == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text(error ?: "불러오지 못했어요", color = muted, textAlign = TextAlign.Center) }
            else -> key(page) {
                val ls = rememberLazyListState()
                Box(Modifier.weight(1f)) {
                    LazyColumn(state = ls, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 24.dp)) {
                        item {
                            Row(Modifier.padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                val art = page.art ?: page.tracks.firstOrNull()?.thumb
                                if (art != null) {
                                    Thumb(art, Modifier.size(200.dp).clip(if (page.kind == Ytm.Kind.ARTIST) CircleShape else RoundedCornerShape(14.dp)))
                                    Spacer(Modifier.width(28.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(page.title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val sub = listOf(page.artist, page.sub, if (page.tracks.isEmpty()) "" else "${page.tracks.size}곡").filter { it.isNotBlank() }.joinToString(" · ")
                                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (page.tracks.isNotEmpty()) {
                                        Spacer(Modifier.height(16.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            GlassIconButton(Icons.Default.PlayArrow, "모두 재생", { state.engine.setShuffleMode(false); state.playList(page.tracks, SEARCH_PID, 0) }, size = 50.dp, iconSize = 28.dp)
                                            GlassIconButton(Icons.Default.Shuffle, "셔플 재생", { state.engine.setShuffleMode(true); state.playList(page.tracks, SEARCH_PID, page.tracks.indices.random()) }, size = 50.dp, iconSize = 22.dp)
                                            GlassIconButton(Icons.Default.Add, "내 목록에 저장", { home.keep(page) }, size = 50.dp, iconSize = 24.dp)
                                        }
                                    }
                                }
                            }
                        }
                        itemsIndexed(page.tracks, key = { i, t -> "$i${t.url}" }) { i, t -> SongRow(state, t, page.tracks, i, trackMenu) }
                        items(page.shelves) { s ->
                            Spacer(Modifier.height(24.dp))
                            val songs = s.items.mapNotNull { it.track }
                            CardShelf(s.title, s.items, 32.dp) { i -> if (i.track != null) state.playList(songs, SEARCH_PID, songs.indexOf(i.track).coerceAtLeast(0)) else home.open(i) }
                        }
                    }
                    VerticalScrollbar(rememberScrollbarAdapter(ls), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 12.dp))
                }
            }
        }
    }
}
