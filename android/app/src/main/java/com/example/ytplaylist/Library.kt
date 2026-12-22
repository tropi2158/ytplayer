@file:OptIn(ExperimentalSharedTransitionApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.ytplaylist

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val SORTS = listOf("기본 순서", "제목순", "짧은 곡부터", "최근 추가된 순")

private fun totalLabel(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return if (h > 0) "${h}시간 ${m}분" else "${m}분"
}

@Composable
fun PlaylistScreen(
    vm: MainViewModel,
    pl: Playlist,
    s: SharedTransitionScope?,
    a: AnimatedVisibilityScope?,
    bottomInset: Dp,
    onBack: () -> Unit,
    onTrackMenu: (Track, String, Int) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onAddSongs: () -> Unit = {}
) {
    BackHandler { onBack() }
    // 여러 곡 고르기 (null = 평소)
    var picks by remember(pl.id) { mutableStateOf<Set<Int>?>(null) }
    var pickTarget by remember { mutableStateOf(false) }
    BackHandler(enabled = picks != null) { picks = null }
    LaunchedEffect(pl.tracks.size) { if (picks != null) picks = emptySet() }
    val picked = picks?.sorted()?.mapNotNull { pl.tracks.getOrNull(it) }.orEmpty()
    if (pickTarget) PickTargetSheet(vm, pl.id, picked, onDismiss = { pickTarget = false }) { pickTarget = false; picks = null }
    var sort by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val name = if (pl.id == FAV_ID) "좋아요" else pl.name
    val total = remember(pl.tracks) { pl.tracks.sumOf { it.durationSec } }
    val downloading = PinnedDownloader.progress[pl.id]

    // 목록은 화면 끝에서 끝까지 흐르고, 위 버튼과 아래 막대는 그 위에 유리로 떠 있어요
    val topPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp
    val botPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + bottomInset
    val listDrop = rememberBackdrop()
    val bgDrop = LocalBackdrop.current
    val over = remember(bgDrop, listDrop) { if (bgDrop == null) listDrop else StackBackdrop(listOf(bgDrop, listDrop)) }
    Box(Modifier.fillMaxSize()) {
        // ----- 하나로 스크롤되는 화면: 커버 → 이름 → 재생/셔플 → 검색 → 곡 -----
        val shown = remember(pl.tracks, query, sort) {
            val base = pl.tracks.withIndex().filter {
                query.isBlank() ||
                    it.value.title.contains(query, ignoreCase = true) ||
                    it.value.artist.contains(query, ignoreCase = true)
            }
            when (sort) {
                1 -> base.sortedBy { it.value.shownTitle.lowercase() }
                2 -> base.sortedBy { it.value.durationSec }
                3 -> base.reversed()
                else -> base
            }
        }
        val listState = rememberLazyListState()
        LaunchedEffect(sort) { if (listState.firstVisibleItemIndex > 1) listState.scrollToItem(1) }
        val curPos = if (vm.playingPid == pl.id) shown.indexOfFirst { it.value.url == vm.playingUrl } else -1
        val headerCount = 2
        val showJump by remember(curPos) {
            derivedStateOf { curPos >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == curPos + headerCount } }
        }
        val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // 태블릿·가로 화면: 왼쪽에 커버·버튼 고정, 오른쪽에 곡 목록
            val twoPane = maxWidth >= 840.dp
            val coverSize = if (twoPane) 280.dp else (maxWidth * 0.56f).coerceIn(180.dp, 260.dp)
            // 커버 색이 위에서 번져요 (스크롤하면 목록과 함께 올라가며 옅어짐). 태블릿은 맨 뒤 배경이 화면 전체에 칠해요
            val cover = listTone(vm, pl)
            val tablet = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600
            val headGone by remember { derivedStateOf { if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / 900f).coerceIn(0f, 1f) } }
            val headContent: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 6.dp)) {
                    PlaylistCover(
                        pl,
                        Modifier.align(Alignment.CenterHorizontally).sharedEl("cover-${pl.id}", s, a).size(coverSize)
                            .shadow(24.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black, spotColor = Color.Black),
                        14.dp
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Text(
                        buildString {
                            append(
                                when {
                                    isAutoId(pl.id) -> "자동으로 모은 목록"
                                    pl.id == FAV_ID -> "좋아요한 곡"
                                    pl.url.isBlank() -> "내가 만든 목록"
                                    else -> "유튜브"
                                }
                            )
                            append(" · ${pl.tracks.size}곡")
                            if (total > 0) append(" · ${totalLabel(total)}")
                        },
                        style = MaterialTheme.typography.bodyMedium, color = muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    )
                    // ----- 셔플 · 큰 재생 · 저장 · 곡 추가 (Apple Music 배치) -----
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val mine = vm.playingPid == pl.id
                        if (pl.tracks.isNotEmpty()) {
                            GlassIconButton(Icons.Default.Shuffle, "셔플", { if (mine) vm.toggleShuffle() else vm.shuffleIn(pl.id) }, iconSize = 21.dp, tint = if (mine && vm.shuffle) AlbumAccent.color else Color.Unspecified)
                            BigPlay(mine && vm.isPlaying, Modifier.weight(1f)) { if (mine) vm.togglePlay() else vm.playAllIn(pl.id) }
                            val all = pl.tracks.all { it.url in vm.pinnedUrls }
                            GlassIconButton(
                                if (downloading != null) Icons.Default.Close else if (all) Icons.Default.DownloadForOffline else Icons.Default.Download,
                                if (downloading != null) "오프라인 저장 멈추기" else if (all) "오프라인 저장됨" else "오프라인에 저장",
                                { if (downloading != null) vm.cancelOffline(pl.id) else vm.startOffline(pl.id) }, iconSize = 21.dp, tint = if (all) AlbumAccent.color else Color.Unspecified
                            )
                        } else Spacer(Modifier.weight(1f))
                        if (!isAutoId(pl.id)) GlassIconButton(Icons.Default.Add, "곡 찾아서 추가", onAddSongs, iconSize = 23.dp)
                    }
                    if (downloading != null) {
                        val (done, all) = downloading
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            LinearProgressIndicator(
                                progress = { if (all > 0) done / all.toFloat() else 0f },
                                modifier = Modifier.weight(1f).height(3.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("저장 중 $done/$all", style = MaterialTheme.typography.labelSmall, color = muted)
                            TextButton(onClick = { vm.cancelOffline(pl.id) }) { Text("멈추기") }
                        }
                    }
                    vm.error?.let {
                        Spacer(Modifier.height(8.dp))
                        ErrorCard(it, vm.retry, vm::clearError)
                    }
                }
            }
            Row(Modifier.fillMaxSize()) {
            if (twoPane) {
                Column(
                    Modifier.width(400.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 12.dp, top = topPad, bottom = botPad),
                    verticalArrangement = Arrangement.Center
                ) { headContent() }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
            val canPull = pl.url.isNotBlank()
            val refreshing = canPull && vm.loading && pl.tracks.isNotEmpty()
            val pull = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { if (canPull) vm.refreshPlaylist(pl.id) },
                state = pull,
                indicator = {
                    androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                        state = pull, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter).padding(top = topPad)
                    )
                },
                modifier = Modifier.fillMaxSize().backdropSource(listDrop)
            ) {
            if (!tablet) WashBackground(cover, Modifier.graphicsLayer { alpha = 1f - headGone; translationY = -size.height * 0.25f * headGone }, reach = 0.62f, strength = 0.95f)
            LazyColumn(
                state = listState,
                modifier = Modifier.fadeUnderStatusBar().fillMaxSize().widthIn(max = 760.dp).align(Alignment.TopCenter),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = topPad + (if (twoPane) 8.dp else 0.dp), bottom = botPad + 24.dp)
            ) {
                item(key = "__head__") {
                    if (twoPane) Spacer(Modifier.height(1.dp)) else headContent()
                }
                item(key = "__search__") {
                    if (pl.tracks.size > 8) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .background(iosFill())
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = muted)
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.weight(1f).padding(vertical = 11.dp)) {
                                if (query.isEmpty()) Text("이 목록에서 찾기", color = muted, style = MaterialTheme.typography.bodyMedium)
                                androidx.compose.foundation.text.BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.onSurface),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (query.isNotEmpty()) {
                                Icon(
                                    Icons.Default.Close, "지우기",
                                    Modifier.size(18.dp).clip(CircleShape).clickable { query = "" }, tint = muted
                                )
                            }
                        }
                    } else Spacer(Modifier.height(8.dp))
                }

                when {
                    pl.tracks.isEmpty() && vm.loading -> item(key = "__skel__") { SkeletonList(Modifier.fillMaxWidth().height(400.dp)) }
                    pl.tracks.isEmpty() -> item(key = "__empty__") {
                        when {
                            pl.id == FAV_ID -> EmptyState(Icons.Default.FavoriteBorder, "좋아요한 곡이 없어요", "플레이어에서 ♥를 누르면 여기에 모여요")
                            pl.url.isBlank() -> EmptyState(Icons.Default.LibraryMusic, "빈 플레이리스트예요", "다른 목록의 곡을 길게 눌러 '내 플레이리스트에 추가'로 담아보세요")
                            else -> EmptyState(Icons.Default.Refresh, "곡이 없어요", "아래로 당기거나 ⋯ 메뉴의 새로고침을 눌러보세요")
                        }
                    }
                    else -> itemsIndexed(shown, key = { _, it -> it.index }, contentType = { _, _ -> "track" }) { pos, (i, t) ->
                        val isCurrent = vm.playingPid == pl.id && t.url == vm.playingUrl
                        val cached = t.url in vm.cachedUrls
                        val pinned = t.url in vm.pinnedUrls
                        TrackRow(
                            t = t,
                            selected = isCurrent,
                            playing = isCurrent && vm.isPlaying,
                            cached = cached,
                            pinned = pinned,
                            favorite = pl.id != FAV_ID && vm.isFavorite(t.url),
                            dimmed = !vm.online && !cached && !pinned,
                            onClick = {
                                val s0 = picks
                                if (s0 == null) vm.playIn(pl.id, i) else picks = if (i in s0) s0 - i else s0 + i
                            },
                            onLongClick = { if (picks == null) onTrackMenu(t, pl.id, i) },
                            onSwipeRight = { vm.playNext(t, pl.id) },
                            onSwipeLeft = { vm.addToQueue(t, pl.id) },
                            // 처음 보이는 곡들이 위에서부터 차례로 떠올라요
                            modifier = Modifier.animateItem().riseIn(a, 140 + 28 * pos.coerceAtMost(14), 2),
                            isNew = t.url in vm.newUrls,
                            picked = picks?.contains(i)
                        )
                    }
                }
            }
            }
                CompositionLocalProvider(LocalBackdrop provides over) {
                picks?.let { sel ->
                    val visible = shown.map { it.index }.toSet()
                    PickBar(
                        count = sel.size, all = sel.isNotEmpty() && sel.containsAll(visible), canRemove = !isAutoId(pl.id),
                        onAll = { picks = if (sel.containsAll(visible)) emptySet() else sel + visible },
                        onNext = { vm.playNextMany(picked, pl.id); picks = null },
                        onAdd = { pickTarget = true },
                        onRemove = { vm.removeMany(pl.id, sel); picks = null },
                        onDone = { picks = null },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = botPad + 8.dp)
                    )
                }
                if (showJump && picks == null) Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = botPad + 8.dp)) {
                    PillButton(Icons.Default.MyLocation, "현재 곡", Modifier) {
                        scope.launch { listState.animateScrollToItem((curPos + headerCount - 2).coerceAtLeast(0)) }
                    }
                }
            }
            }
            }
        }

        CompositionLocalProvider(LocalBackdrop provides over) {
        // ----- 상단 막대 -----
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(Icons.Default.ArrowBackIosNew, "뒤로", onBack, iconSize = 18.dp)
            Spacer(Modifier.weight(1f))
            Box {
                GlassIconButton(Icons.Default.Sort, "정렬", { sortOpen = true })
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    SORTS.forEachIndexed { i, label ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            trailingIcon = { if (sort == i) Icon(Icons.Default.Check, null) },
                            onClick = { sort = i; sortOpen = false }
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Box {
                GlassIconButton(Icons.Default.MoreHoriz, "메뉴", { menuOpen = true })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (pl.url.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text("새로고침") },
                            leadingIcon = { Icon(Icons.Default.Refresh, null) },
                            onClick = { menuOpen = false; vm.refreshPlaylist(pl.id) }
                        )
                    }
                    if (pl.tracks.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text("여러 곡 고르기") },
                            leadingIcon = { Icon(Icons.Default.CheckCircle, null) },
                            onClick = { menuOpen = false; picks = emptySet() }
                        )
                        if (downloading != null) {
                            DropdownMenuItem(
                                text = { Text("오프라인 저장 멈추기") },
                                leadingIcon = { Icon(Icons.Default.Close, null) },
                                onClick = { menuOpen = false; vm.cancelOffline(pl.id) }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("오프라인에 저장") },
                                leadingIcon = { Icon(Icons.Default.Download, null) },
                                onClick = { menuOpen = false; vm.startOffline(pl.id) }
                            )
                            DropdownMenuItem(
                                text = { Text("저장한 곡 지우기") },
                                leadingIcon = { Icon(Icons.Default.DeleteSweep, null) },
                                onClick = { menuOpen = false; vm.removeOffline(pl.id) }
                            )
                        }
                    }
                    if (vm.duplicateCount(pl.id) > 0) {
                        DropdownMenuItem(
                            text = { Text("중복 곡 정리") },
                            leadingIcon = { Icon(Icons.Default.CleaningServices, null) },
                            onClick = { menuOpen = false; vm.removeDuplicates(pl.id) }
                        )
                    }
                    if (!isAutoId(pl.id)) {
                        DropdownMenuItem(
                            text = { Text("커버 바꾸기") },
                            leadingIcon = { Icon(Icons.Default.Image, null) },
                            onClick = { menuOpen = false; ListUi.coverFor = pl.id }
                        )
                        if (pl.tracks.isNotEmpty()) DropdownMenuItem(
                            text = { Text("공유하기 (링크·QR)") },
                            leadingIcon = { Icon(Icons.Default.QrCode2, null) },
                            onClick = { menuOpen = false; ListUi.shareFor = pl.id }
                        )
                    }
                    if (isAutoId(pl.id)) {
                        DropdownMenuItem(
                            text = { Text("내 플레이리스트로 저장") },
                            leadingIcon = { Icon(Icons.Default.LibraryAdd, null) },
                            onClick = { menuOpen = false; vm.saveTracksAsPlaylist(pl.name, pl.tracks) }
                        )
                    }
                    if (pl.id != FAV_ID && !isAutoId(pl.id)) {
                        DropdownMenuItem(
                            text = { Text("맨 앞으로 옮기기") },
                            leadingIcon = { Icon(Icons.Default.VerticalAlignTop, null) },
                            onClick = { menuOpen = false; vm.movePlaylistToFront(pl.id) }
                        )
                        DropdownMenuItem(
                            text = { Text("이름 바꾸기") },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { menuOpen = false; onRename() }
                        )
                        DropdownMenuItem(
                            text = { Text("삭제", color = IosRed) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = IosRed) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
            }
        }
        }
    }
}


/** 큰 재생 알약: 글자색으로 꽉 채워 화면에서 가장 또렷하게 */
@Composable
fun BigPlay(playing: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tick = rememberTick()
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 650f), label = "bigPlay")
    val cs = MaterialTheme.colorScheme
    val ink = if (cs.onSurface.luminance() > 0.5f) Color(0xFF121214) else Color.White
    Row(
        modifier.height(50.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(CircleShape).background(cs.onSurface)
            .clickable(interactionSource = src, indication = null) { tick(); onClick() },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size(25.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (playing) "일시정지" else "재생", fontWeight = FontWeight.Bold)
        }
    }
}

/** 유리 알약 버튼 (현재 곡) */
@Composable
fun PillButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    GlassSurface(modifier = modifier.heightIn(min = 50.dp), shape = CircleShape, onClick = onClick) {
        Row(
            Modifier.heightIn(min = 50.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = AlbumAccent.color)
            Spacer(Modifier.width(6.dp))
            Text(label, fontWeight = FontWeight.SemiBold, color = AlbumAccent.color)
        }
    }
}

/** 여러 곡 고르기 막대: 목록 위에 떠서 뒤 곡들이 비쳐요 */
@Composable
private fun PickBar(count: Int, all: Boolean, canRemove: Boolean, onAll: () -> Unit, onNext: () -> Unit, onAdd: () -> Unit, onRemove: () -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val on = count > 0
    GlassSurface(modifier.widthIn(max = 460.dp).fillMaxWidth().height(60.dp), shape = CircleShape, strong = true) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (on) "${count}곡" else "곡을 골라요", fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            IconButton(onClick = onAll) { Icon(if (all) Icons.Default.RemoveDone else Icons.Default.DoneAll, if (all) "모두 해제" else "모두 고르기") }
            IconButton(onClick = onNext, enabled = on) { Icon(Icons.Default.SkipNext, "다음에 재생") }
            IconButton(onClick = onAdd, enabled = on) { Icon(Icons.Default.PlaylistAdd, "플레이리스트에 담기") }
            if (canRemove) IconButton(onClick = onRemove, enabled = on) { Icon(Icons.Default.RemoveCircleOutline, "이 목록에서 빼기", tint = if (on) IosRed else LocalContentColor.current) }
            IconButton(onClick = onDone) { Icon(Icons.Default.Close, "고르기 끝내기") }
        }
    }
}

/** 고른 곡들을 담을 플레이리스트 고르기 */
@Composable
private fun PickTargetSheet(vm: MainViewModel, from: String, tracks: List<Track>, onDismiss: () -> Unit, onDone: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        NameDialog("새 플레이리스트", "", "만들고 담기", onDismiss = { naming = false; onDismiss() }) {
            vm.saveTracksAsPlaylist(it.ifBlank { "새 플레이리스트" }, tracks)
            onDone()
        }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("${tracks.size}곡을 어디에 담을까요?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
            @Composable
            fun line(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, null)
                    Spacer(Modifier.width(16.dp))
                    Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            line(Icons.Default.Add, "새 플레이리스트 만들기") { naming = true }
            vm.playlists.filter { it.id != from }.forEach { p ->
                line(if (p.id == FAV_ID) Icons.Default.Favorite else Icons.Default.LibraryMusic, "${if (p.id == FAV_ID) "좋아요" else p.name} · ${p.tracks.size}곡") {
                    vm.copyMany(tracks, p.id)
                    onDone()
                }
            }
        }
    }
}
