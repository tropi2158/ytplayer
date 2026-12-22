package com.example.ytplaylist

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/*
 * 일반 음악 앱 화면 (6.0): 홈(나를 위한 곡 · 구독한 가수 · 차트 · 새 앨범), 가수/앨범/목록 화면.
 * 데이터는 Ytm, 상태는 MainViewModel 의 '음악 앱 홈' 부분에 있어요.
 * 모양은 5.0 심플 UI 그대로: 흑백, 색은 커버에서만, 제목 한 줄 + 가로로 넘기는 커버/곡.
 */

private val EDGE = 18.dp

@Composable
private fun topBottom(bottomInset: Dp) = PaddingValues(
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + bottomInset + 24.dp
)

/** 묶음 제목. onAll 이 있으면 오른쪽에 '모두 재생' */
@Composable
fun ShelfHead(title: String, label: String = "모두 재생", onAll: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = EDGE, end = 10.dp, top = 26.dp, bottom = 6.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (onAll != null) TextButton(onClick = onAll) { Text(label) }
    }
}

/** 곡 한 줄: 커버(또는 순위) · 제목 · 가수 · ⋯ . 길게 누르면 메뉴, 길게 눌러 끌면 담기 */
@Composable
fun SongLine(vm: MainViewModel, t: Track, modifier: Modifier = Modifier, number: Int? = null, art: Boolean = true, onMenu: () -> Unit, onClick: () -> Unit) {
    val tick = rememberTick()
    val now = t.url == vm.playingUrl
    Row(
        modifier.fillMaxWidth().dragSong(t, onMenu).clip(RoundedCornerShape(14.dp)).clickable { tick(); onClick() }.padding(start = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (number != null) Text("$number", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = subtle(0.6f), textAlign = TextAlign.Center, modifier = Modifier.width(34.dp))
        if (art) {
            AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(50.dp).clip(RoundedCornerShape(9.dp)).background(subtle(0.08f)))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(t.shownTitle, style = MaterialTheme.typography.bodyLarge, fontWeight = if (now) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.shownArtist, style = MaterialTheme.typography.bodySmall, color = subtle(0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (now) NowPlayingBars(vm.isPlaying, MaterialTheme.colorScheme.onSurface, Modifier.size(16.dp))
        IconButton(onClick = onMenu) { Icon(Icons.Default.MoreHoriz, "메뉴", Modifier.size(20.dp), tint = subtle(0.55f)) }
    }
}

/** 곡을 네 줄씩 옆으로 넘기는 묶음 */
@Composable
fun SongShelf(vm: MainViewModel, tracks: List<Track>, ranked: Boolean, onMenu: (Track) -> Unit, onPlay: (Int) -> Unit) {
    val rows = 4.coerceAtMost(tracks.size.coerceAtLeast(1))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = if (maxWidth < 480.dp) maxWidth - 52.dp else 330.dp
        LazyHorizontalGrid(
            GridCells.Fixed(rows), Modifier.fillMaxWidth().height(62.dp * rows), contentPadding = PaddingValues(horizontal = EDGE - 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            gridItemsIndexed(tracks, key = { i, t -> "$i${t.url}" }) { i, t ->
                SongLine(vm, t, Modifier.width(w), number = if (ranked) i + 1 else null, onMenu = { onMenu(t) }) { onPlay(i) }
            }
        }
    }
}

/** 커버를 옆으로 넘기는 묶음. 가수는 동그랗게, 영상은 넓게 */
@Composable
fun CoverShelf(vm: MainViewModel, items: List<Ytm.Item>, onOpen: (String) -> Unit, onMenu: (Track) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(items, key = { it.kind.name + it.id }) { x -> CoverItem(vm, x, Modifier.width(if (x.kind == Ytm.Kind.SONG) 230.dp else 152.dp), onOpen, onMenu) }
    }
}

@Composable
fun CoverItem(vm: MainViewModel, x: Ytm.Item, modifier: Modifier, onOpen: (String) -> Unit, onMenu: (Track) -> Unit) {
    val (zoom, mark) = rememberZoomSource()
    val round = x.kind == Ytm.Kind.ARTIST
    val t = x.track
    Column(
        modifier.springClick(onLongClick = { if (t != null) onMenu(t) }) { if (t != null) vm.startRadio(t, quiet = true) else { mark(); onOpen("yt:" + x.id) } },
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start
    ) {
        AsyncImage(
            model = x.art, contentDescription = null, contentScale = ThumbCrop,
            modifier = zoom.fillMaxWidth().aspectRatio(if (t != null) 16f / 9f else 1f).clip(if (round) CircleShape else RoundedCornerShape(18.dp)).background(subtle(0.08f))
        )
        Text(
            if (t != null) t.shownTitle else x.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth().padding(start = 2.dp, top = 9.dp)
        )
        if (x.sub.isNotBlank()) Text(
            x.sub, style = MaterialTheme.typography.bodySmall, color = subtle(0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth().padding(start = 2.dp)
        )
    }
}

/** 홈: 플레이리스트가 없어도 바로 들을 수 있는 화면 */
@Composable
fun ListenHome(vm: MainViewModel, bottomInset: Dp, onOpen: (String) -> Unit, onPlaylistMenu: (String) -> Unit, onTrackMenu: (Track) -> Unit, onSettings: () -> Unit) {
    LaunchedEffect(vm.online, DataGuard.savedOnlyUi) { vm.refreshAutoLists(); if (DataGuard.savedOnlyUi) vm.loadSaved(); vm.loadHome() }
    val hold: (String) -> Unit = { id -> if (isAutoId(id)) onOpen(id) else onPlaylistMenu(id) }
    // 자주 가는 곳: 좋아요 · 최근 들은 곡 · 내 목록 몇 개
    val quick = vm.playlists.filter { it.id == FAV_ID } + vm.autoLists.filter { it.id == AUTO_RECENT } + vm.playlists.filter { it.id != FAV_ID }.take(5)
    LazyColumn(Modifier.fillMaxSize().fadeUnderStatusBar(), contentPadding = topBottom(bottomInset)) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(horizontal = EDGE).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("홈", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                GlassIconButton(Icons.Default.Swipe, "훑어듣기", { MoreUi.shorts = true }, iconSize = 22.dp)
                Spacer(Modifier.width(10.dp))
                GlassIconButton(Icons.Default.Settings, "설정", onSettings, iconSize = 21.dp)
            }
            DataLine(Modifier.padding(horizontal = EDGE).padding(top = 10.dp))
            Spacer(Modifier.height(14.dp))
        }
        item(key = "quick") { HomeTiles(vm, quick, EDGE, onOpen, hold) }
        // 데이터·오프라인: 바로 들을 수 있는 곡부터
        if (DataGuard.savedOnlyUi && vm.savedReady) item(key = "saved") {
            if (vm.savedSongs.isEmpty()) {
                ShelfHead("저장된 곡")
                Text("아직 없어요. 플레이리스트 ⋯ → 오프라인 저장을 해 두면 여기서 데이터 없이 들어요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), modifier = Modifier.padding(horizontal = EDGE))
            } else {
                ShelfHead("저장된 곡 ${vm.savedSongs.size}") { vm.playList(vm.savedSongs, SEARCH_PID, 0) }
                SongShelf(vm, vm.savedSongs.take(80), false, onTrackMenu) { vm.playList(vm.savedSongs, SEARCH_PID, it) }
            }
        }
        if (vm.again.isNotEmpty()) item(key = "again") { ShelfHead("다시 듣기"); CoverShelf(vm, vm.again, onOpen, onTrackMenu) }
        if (vm.homeMixes.isNotEmpty()) item(key = "mix") { ShelfHead("나만의 믹스"); CoverShelf(vm, vm.homeMixes, onOpen, onTrackMenu) }
        // 장르를 아직 안 골랐으면 한 줄로만
        if (!vm.tasteAsked) item(key = "taste") {
            Row(
                Modifier.padding(horizontal = EDGE).padding(top = 24.dp).fillMaxWidth().springClick { Taste.open = true }.clip(RoundedCornerShape(22.dp)).background(subtle(0.08f)).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("좋아하는 장르를 골라 주세요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("취향에 맞는 새 노래로 추천을 채워요", style = MaterialTheme.typography.bodySmall, color = subtle(0.6f))
                }
                Icon(Icons.Default.ChevronRight, null, tint = subtle(0.5f))
            }
        }
        if (vm.homeSongs.isNotEmpty()) item(key = "me") {
            Row(Modifier.fillMaxWidth().padding(start = EDGE, end = 10.dp, top = 26.dp, bottom = 6.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (vm.homeMine) "나를 위한 곡" else "지금 듣기 좋은 노래", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (vm.tasteBusy) Text("새로 고르고 있어요", style = MaterialTheme.typography.bodySmall, color = subtle(0.55f))
                    else if (vm.taste.isNotEmpty()) Text(vm.taste.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = subtle(0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { Taste.open = true }) { Icon(Icons.Default.Tune, "좋아하는 장르 고르기", Modifier.size(21.dp)) }
                IconButton(onClick = vm::refreshForMe, enabled = !vm.tasteBusy) { Icon(Icons.Default.Refresh, "다른 곡으로", Modifier.size(21.dp)) }
                TextButton(onClick = { vm.playShelf(vm.homeSongs, "foryou", "나를 위한 곡", 0) }) { Text("모두 재생") }
            }
            SongShelf(vm, vm.homeSongs, false, onTrackMenu) { vm.playShelf(vm.homeSongs, "foryou", "나를 위한 곡", it) }
        }
        // 구독 중인 가수. 아직 없으면 어디서 하는지 알려줘요
        item(key = "following") {
            ShelfHead("구독 중인 가수")
            if (vm.follows.isEmpty()) Text("찾기에서 가수를 열고 '구독'을 누르면 여기에 모여요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f), modifier = Modifier.padding(horizontal = EDGE))
            else CoverShelf(vm, vm.follows.map { it.copy(sub = "") }, onOpen, onTrackMenu)
        }
        if (vm.followNew.isNotEmpty()) item(key = "follow") { ShelfHead("구독한 가수의 새 음악"); CoverShelf(vm, vm.followNew, onOpen, onTrackMenu) }
        if (vm.homeChart.isNotEmpty()) item(key = "chart") {
            ShelfHead("인기 차트") { vm.playShelf(vm.homeChart, "chart", "인기 차트", 0) }
            SongShelf(vm, vm.homeChart, true, onTrackMenu) { vm.playShelf(vm.homeChart, "chart", "인기 차트", it) }
        }
        if (vm.homeNew.isNotEmpty()) item(key = "new") { ShelfHead("새로 나온 앨범"); CoverShelf(vm, vm.homeNew, onOpen, onTrackMenu) }
        vm.homeShelves.forEachIndexed { n, s -> item(key = "s$n" + s.title) { ShelfHead(s.title); CoverShelf(vm, s.items, onOpen, onTrackMenu) } }
        if (vm.homeSongs.isEmpty() && vm.homeChart.isEmpty()) item(key = "wait") {
            when {
                vm.homeBusy -> SkeletonList(Modifier.fillMaxWidth().height(420.dp).padding(horizontal = 10.dp, vertical = 24.dp))
                DataGuard.savedOnlyUi -> {} // 위의 저장된 곡으로 충분해요
                !vm.online -> EmptyState(Icons.Default.WifiOff, "오프라인이에요", "보관함에서 저장한 곡을 들을 수 있어요")
                else -> EmptyState(Icons.Default.Refresh, "추천을 불러오지 못했어요", vm.homeWhy.ifBlank { "잠시 뒤에 다시 해 주세요" }, action = { Button(onClick = { vm.loadHome(true) }) { Text("다시 불러오기") } })
            }
        }
    }
}

/** 가수 · 앨범 · 유튜브 뮤직 목록 화면 */
@Composable
fun RemoteScreen(vm: MainViewModel, id: String, bottomInset: Dp, onBack: () -> Unit, onOpen: (String) -> Unit, onTrackMenu: (Track) -> Unit) {
    DataGuard.Browse()
    LaunchedEffect(id) { vm.loadPage(id) }
    val p = vm.pages[id]
    val err = vm.pageErrors[id]
    val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val artist = p?.kind == Ytm.Kind.ARTIST
    val list = rememberBackdrop()
    val bg = LocalBackdrop.current
    val over = remember(bg, list) { if (bg == null) list else StackBackdrop(listOf(bg, list)) }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 60.dp
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().backdropSource(list).then(if (artist) Modifier.rubberBand() else Modifier.fadeUnderStatusBar()),
            contentPadding = PaddingValues(top = if (artist) 0.dp else top, bottom = topBottom(bottomInset).calculateBottomPadding())
        ) {
            if (p == null) item(key = "wait") {
                Spacer(Modifier.height(if (artist) top else 0.dp))
                if (err != null) EmptyState(Icons.Default.CloudOff, "불러오지 못했어요", err, action = { Button(onClick = { vm.loadPage(id, true) }) { Text("다시 불러오기") } })
                else SkeletonList(Modifier.fillMaxWidth().height(520.dp).padding(horizontal = 10.dp, vertical = 20.dp))
                return@item
            }
            if (p == null) return@LazyColumn
            val pid = "yt:$id"
            val play: (Int) -> Unit = { i -> vm.playShelf(p.tracks, id, p.title, i) }
            val mine = vm.playingPid == pid
            val buttons: @Composable (Modifier) -> Unit = { m ->
                Row(m, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (p.tracks.isNotEmpty()) {
                        PillButton(if (mine && vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, if (mine && vm.isPlaying) "일시정지" else "재생", Modifier.weight(1f)) { if (mine) vm.togglePlay() else if (artist) vm.playArtist(p) else play(0) }
                        PillButton(Icons.Default.Shuffle, "셔플", Modifier.weight(1f)) { if (artist) vm.playArtist(p, true) else vm.playShelf(p.tracks, id, p.title, p.tracks.indices.random(), shuffle = true) }
                    }
                    val on = if (artist) vm.isFollowing(p.id) else vm.isSaved(p.id)
                    if (!id.startsWith("mix:") && !id.startsWith("ver:")) PillButton(
                        if (artist) (if (on) Icons.Default.NotificationsActive else Icons.Default.PersonAdd) else if (on) Icons.Default.Check else Icons.Default.Add,
                        if (artist) (if (on) "구독 중" else "구독") else if (on) "담음" else "담기", Modifier.weight(1f).popOn(on, on)
                    ) { val x = Ytm.Item(p.kind, p.id, p.title, if (artist) p.sub else p.artist.ifBlank { p.sub }, p.art); if (artist) vm.toggleFollow(x) else vm.toggleSaved(x) }
                }
            }
            item(key = "head") {
                if (id.startsWith("genre:") || id.startsWith("ver:")) Text(if (id.startsWith("ver:")) "${p.title}, 다른 버전" else p.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = EDGE))
                else if (artist) Column {
                    Box(Modifier.fillMaxWidth().height(if (tablet) 340.dp else 320.dp), contentAlignment = Alignment.BottomStart) {
                        // 사진이 아래로 갈수록 배경에 스며들어요
                        AsyncImage(
                            model = p.art, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                                drawContent()
                                drawRect(Brush.verticalGradient(0f to Color.Black, 0.45f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                            }
                        )
                        Column(Modifier.padding(horizontal = EDGE)) {
                            Text(p.title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p.sub.isNotBlank()) Text(p.sub, style = MaterialTheme.typography.bodyMedium, color = subtle(0.7f))
                        }
                    }
                    buttons(Modifier.widthIn(max = 480.dp).padding(horizontal = EDGE).padding(top = 14.dp))
                } else if (tablet) Row(Modifier.fillMaxWidth().padding(horizontal = EDGE), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(model = p.art, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(210.dp).clip(RoundedCornerShape(22.dp)).background(subtle(0.08f)))
                    Spacer(Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        PageTitle(p, false, onOpen)
                        buttons(Modifier.widthIn(max = 440.dp).padding(top = 16.dp))
                    }
                } else Column(Modifier.fillMaxWidth().padding(horizontal = EDGE), horizontalAlignment = Alignment.CenterHorizontally) {
                    AsyncImage(model = p.art, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(220.dp).clip(RoundedCornerShape(22.dp)).background(subtle(0.08f)))
                    Spacer(Modifier.height(16.dp))
                    PageTitle(p, true, onOpen)
                    buttons(Modifier.fillMaxWidth().padding(top = 16.dp))
                }
                Spacer(Modifier.height(if (artist) 0.dp else 14.dp))
            }
            if (artist && p.tracks.isNotEmpty()) item(key = "topT") { ShelfHead("인기곡", "모두 보기", p.allId?.let { all -> { onOpen("yt:$all") } }) }
            itemsIndexed(p.tracks, key = { i, t -> "$i${t.url}" }) { i, t ->
                SongLine(vm, t, Modifier.padding(horizontal = EDGE - 6.dp), number = if (p.kind == Ytm.Kind.ALBUM) i + 1 else null, art = p.kind != Ytm.Kind.ALBUM, onMenu = { onTrackMenu(t) }) { if (artist) vm.startRadio(t, quiet = true) else play(i) }
            }
            if (!artist && p.tracks.isEmpty() && p.shelves.isEmpty()) item(key = "none") { EmptyState(Icons.Default.MusicOff, if (id.startsWith("ver:")) "다른 버전을 찾지 못했어요" else "들을 수 있는 곡이 없어요", null) }
            p.shelves.forEachIndexed { n, s -> item(key = "s$n" + s.title) { ShelfHead(if (s.title == "동영상") "뮤직비디오" else s.title); CoverShelf(vm, s.items, onOpen, onTrackMenu) } }
            if (artist) {
                val have = vm.songsBy(p.title)
                if (have.isNotEmpty()) {
                    item(key = "haveT") { ShelfHead("내 목록에 있는 곡") }
                    itemsIndexed(have, key = { i, t -> "h$i${t.url}" }) { i, t ->
                        SongLine(vm, t, Modifier.padding(horizontal = EDGE - 6.dp), onMenu = { onTrackMenu(t) }) { vm.playShelf(have, "$id-mine", p.title, i) }
                    }
                }
            }
        }
        CompositionLocalProvider(LocalBackdrop provides over) {
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp)) {
                GlassIconButton(Icons.Default.ArrowBackIosNew, "뒤로", onBack, iconSize = 18.dp)
                Spacer(Modifier.weight(1f))
                if (p != null && p.tracks.isNotEmpty()) Box {
                    val off = artist && Blocked.hasArtist(p.title)
                    GlassIconButton(Icons.Default.MoreHoriz, "메뉴", { menu = true })
                    DropdownMenu(menu, { menu = false }) {
                        if (!artist) DropdownMenuItem({ Text("오프라인에 저장") }, { menu = false; vm.saveOffline(p) }, leadingIcon = { Icon(Icons.Default.Download, null) })
                        if (artist) DropdownMenuItem({ Text(if (off) "이 가수 다시 듣기" else "이 가수 안 듣기") }, { menu = false; vm.blockArtist(p.title, !off) }, leadingIcon = { Icon(Icons.Default.Block, null) })
                        DropdownMenuItem({ Text("내 플레이리스트로 저장") }, { menu = false; vm.saveTracksAsPlaylist(p.title, p.tracks) }, leadingIcon = { Icon(Icons.Default.LibraryAdd, null) })
                        DropdownMenuItem({ Text("대기열에 모두 추가") }, { menu = false; p.tracks.forEach { vm.addToQueue(it, "yt:$id", quiet = true) }; vm.toast("${p.tracks.size}곡을 대기열에 넣었어요") }, leadingIcon = { Icon(Icons.Default.QueueMusic, null) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PageTitle(p: Ytm.Page, center: Boolean, onOpen: (String) -> Unit) {
    val al = if (center) TextAlign.Center else TextAlign.Start
    Text(p.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = al)
    if (p.artist.isNotBlank()) Row(
        Modifier.padding(top = 3.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen("yt:artist:" + p.artist) }, verticalAlignment = Alignment.CenterVertically
    ) {
        Text(p.artist, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = subtle(0.5f))
    }
    val n = if (p.tracks.isNotEmpty()) "${p.tracks.size}곡" else ""
    Text(listOf(p.sub, n).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f), textAlign = al, modifier = Modifier.padding(top = 3.dp))
}

/** 데이터일 때 한 줄: 지금 어떻게 듣고 있는지와 바꾸는 단추 */
@Composable
fun DataLine(modifier: Modifier = Modifier) {
    if (!DataGuard.onData) return
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(subtle(0.08f)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (DataGuard.pass) "데이터로 듣는 중" else "데이터를 아끼는 중", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(if (DataGuard.pass) "와이파이에 연결되면 저절로 꺼져요" else "누른 곡은 바로 틀고, 이어지는 곡은 저장된 곡으로", style = MaterialTheme.typography.bodySmall, color = subtle(0.6f))
        }
        TextButton(onClick = { DataGuard.usePass(!DataGuard.pass) }) { Text(if (DataGuard.pass) "다시 아끼기" else "데이터로 다 쓰기") }
    }
}
