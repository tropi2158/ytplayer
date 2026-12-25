@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.playlist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.awt.Dimension
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Remove
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import java.io.File

fun main() {
    NewPipe.init(NewPipeDownloader(), Localization("ko", "KR"), ContentCountry("KR"))
    Fx.init()
    application {
        val state = remember { AppState() }
        var visible by remember { mutableStateOf(true) }
        val icon = painterResource("icon.png")
        setSingletonImageLoaderFactory { ctx ->
            ImageLoader.Builder(ctx)
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(AppDirs.local, "images").toOkioPath())
                        .maxSizeBytes(300L * 1024 * 1024)
                        .build()
                }
                .build()
        }
        LaunchedEffect(state.showWindowRequest) { if (state.showWindowRequest > 0) visible = true }

        fun quit() {
            state.shutdown()
            Fx.exit()
            exitApplication()
        }

        Tray(
            icon = icon,
            tooltip = state.engine.current?.track?.title?.let { "Playlist · $it" } ?: "Playlist",
            onAction = { visible = true },
            menu = {
                Item("열기", onClick = { visible = true })
                Item(if (state.engine.isPlaying) "일시정지" else "재생", onClick = { state.engine.togglePlay() })
                Item("다음 곡", onClick = { state.engine.next() })
                Item("이전 곡", onClick = { state.engine.previous() })
                Separator()
                Item("종료", onClick = { quit() })
            }
        )

        val winState = rememberWindowState(width = 1240.dp, height = 840.dp)
        val closeReq = { if (state.closeToTray) visible = false else quit() }
        Window(
            onCloseRequest = closeReq,
            visible = visible,
            title = "Playlist",
            icon = icon,
            state = winState,
            undecorated = true, // 흰 윈도우 제목줄 대신 앱 배경과 이어지는 자체 제목줄
            onKeyEvent = { handleKey(state, it) }
        ) {
            LaunchedEffect(Unit) { window.minimumSize = Dimension(960, 660) }
            CompositionLocalProvider(LocalWindow provides window, LocalMotion provides (visible && !winState.isMinimized)) {
                AppTheme(state) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize()) {
                            AppScreen(state)
                            AppTitleBar(winState, onClose = closeReq)
                            if (winState.placement == WindowPlacement.Floating) ResizeEdges(window)
                        }
                    }
                }
            }
        }
    }
}

/** 단축키 (글자 입력 중에는 입력창이 먼저 받아서 겹치지 않아요) */
private fun handleKey(state: AppState, ev: KeyEvent): Boolean {
    if (ev.type != KeyEventType.KeyDown) return false
    val e = state.engine
    return when {
        ev.key == Key.Spacebar -> { e.togglePlay(); true }
        ev.isCtrlPressed && ev.key == Key.DirectionRight -> { e.next(); true }
        ev.isCtrlPressed && ev.key == Key.DirectionLeft -> { e.previous(); true }
        ev.isCtrlPressed && ev.key == Key.F -> { state.panel = Panel.SEARCH; true }
        ev.key == Key.DirectionRight -> { e.seek((e.livePosition() + 5000).coerceAtMost(e.durationMs)); true }
        ev.key == Key.DirectionLeft -> { e.seek((e.livePosition() - 5000).coerceAtLeast(0)); true }
        ev.key == Key.DirectionUp -> { e.updateVolume(e.volume + 0.05f); true }
        ev.key == Key.DirectionDown -> { e.updateVolume(e.volume - 0.05f); true }
        ev.key == Key.M -> { e.toggleMute(); true }
        ev.key == Key.S -> { e.toggleShuffle(); true }
        ev.key == Key.R -> { e.cycleRepeat(); true }
        ev.key == Key.L -> { state.expandRequest++; true }
        ev.key == Key.Escape -> {
            when {
                state.panel != Panel.NONE -> state.panel = Panel.NONE
                state.expanded -> state.collapseRequest++
                state.openId == PAGE_ID -> state.home.back()
                state.openId != null -> state.openId = null
            }
            true
        }
        else -> false
    }
}

@Composable
fun AppScreen(state: AppState) {
    val e = state.engine
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { state.toasts.collect { snackbar.showSnackbar(it) } }

    var showAdd by remember { mutableStateOf(false) }
    var showNewEmpty by remember { mutableStateOf(false) }
    var newWithTrack by remember { mutableStateOf<Track?>(null) }
    var renameId by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var tagId by remember { mutableStateOf<String?>(null) }
    var showMix by remember { mutableStateOf(false) }
    LaunchedEffect(FeatureNav.mixRequest) { if (FeatureNav.mixRequest > 0) showMix = true }
    val hasCurrent = e.current != null

    // ----- 오른쪽 클릭 메뉴 -----
    val trackMenu: (Track, String, Int) -> List<ContextMenuItem> = { t, pid, index ->
        val owner = state.playlist(pid)
        buildList {
            add(ContextMenuItem("다음에 재생") { state.playNext(t, pid) })
            add(ContextMenuItem("대기열에 추가") { state.addToQueue(t, pid) })
            add(ContextMenuItem(if (state.isFavorite(t.url)) "좋아요 취소" else "좋아요") { state.toggleFavorite(t) })
            add(ContextMenuItem("이 곡으로 라디오 시작") { state.startRadio(t) })
            // 직접 만든 목록 + 유튜브에서 가져온 목록 모두에 담을 수 있어요 (유튜브 원본은 그대로)
            state.playlists.filter { it.id != FAV_ID && it.id != pid }.forEach { p ->
                val has = p.tracks.any { it.url == t.url }
                add(ContextMenuItem("'${p.name}'에 담기" + if (has) " (이미 있음)" else "") { state.copyTo(t, p.id) })
            }
            add(ContextMenuItem("새 플레이리스트에 담기…") { newWithTrack = t })
            if (t.artist.isNotBlank()) add(ContextMenuItem("이 가수 다른 곡 찾기") { state.findArtist(t.artist) })
            add(ContextMenuItem("유튜브에서 열기") { runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(t.url)) } })
            add(ContextMenuItem("링크 복사") {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(t.url), null)
                state.toast("링크를 복사했어요")
            })
            if (owner != null && index >= 0) {
                add(ContextMenuItem("이 목록에서 빼기") { if (pid == FAV_ID) state.toggleFavorite(t) else state.removeFromPlaylist(pid, index) })
            }
        }
    }
    val playlistMenu: (String) -> List<ContextMenuItem> = { pid ->
        val p = state.playlist(pid)
        if (p == null) emptyList() else buildList {
            add(ContextMenuItem("열기") { state.openId = pid })
            if (p.tracks.isNotEmpty()) {
                add(ContextMenuItem("바로 재생") { state.playAllIn(pid) })
                add(ContextMenuItem("셔플 재생") { state.shuffleIn(pid) })
            }
            if (p.url.isNotBlank()) add(ContextMenuItem("새로고침") { state.refreshPlaylist(pid) })
            if (p.tracks.isNotEmpty()) {
                add(ContextMenuItem("음원 버전으로 바꾸기") { state.music.startSwap(pid, false) })
                add(ContextMenuItem("사라진 곡 찾기") { state.music.startSwap(pid, true) })
            }
            if (state.duplicateCount(pid) > 0) add(ContextMenuItem("중복 곡 정리 (${state.duplicateCount(pid)}곡)") { state.removeDuplicates(pid) })
            if (p.tracks.isNotEmpty()) {
                if (state.offlineProgress.containsKey(pid)) add(ContextMenuItem("오프라인 저장 멈추기") { state.cancelOffline(pid) })
                else {
                    add(ContextMenuItem("오프라인에 저장") { state.startOffline(pid) })
                    add(ContextMenuItem("저장한 곡 지우기") { state.removeOffline(pid) })
                }
            }
            if (pid != FAV_ID) {
                add(ContextMenuItem("맨 앞으로 옮기기") { state.movePlaylistToFront(pid) })
                add(ContextMenuItem(if (p.tag.isBlank()) "태그 정하기" else "태그 바꾸기 (#${p.tag})") { tagId = pid })
                add(ContextMenuItem("이름 바꾸기") { renameId = pid })
                add(ContextMenuItem("삭제") { deleteId = pid })
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val expand = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val panelSpring = spring<Float>(dampingRatio = 0.76f, stiffness = 240f)
        val settle: (Float) -> Unit = { v ->
            scope.launch {
                val target = when {
                    v < -1000f -> 1f
                    v > 1000f -> 0f
                    expand.value > 0.45f -> 1f
                    else -> 0f
                }
                expand.animateTo(target, panelSpring, initialVelocity = -v / heightPx)
            }
        }
        val openPlayer: () -> Unit = { if (hasCurrent) scope.launch { expand.animateTo(1f, panelSpring) } }
        val closePlayer: () -> Unit = { scope.launch { expand.animateTo(0f, panelSpring) } }
        LaunchedEffect(hasCurrent) { if (!hasCurrent) expand.snapTo(0f) }
        LaunchedEffect(state.expandRequest) {
            if (state.expandRequest > 0) {
                if (expand.targetValue > 0.5f) closePlayer() else openPlayer()
            }
        }
        LaunchedEffect(state.collapseRequest) { if (state.collapseRequest > 0) closePlayer() }
        LaunchedEffect(Unit) { snapshotFlow { expand.targetValue > 0.5f }.collect { state.expanded = it } }

        // 재생 화면이 다 덮으면 뒤 화면은 그리지도 움직이지도 않아요
        val covered by remember { derivedStateOf { expand.value >= 0.999f } }
        GlassBackground(state.bgColors, Modifier.drawWithContent { if (!covered) drawContent() }, art = state.engine.current?.track?.thumb, moving = !covered)

        Column(
            Modifier.fillMaxSize().graphicsLayer {
                val v = expand.value
                val sc = 1f - 0.05f * v
                scaleX = sc
                scaleY = sc
                alpha = 1f - 0.4f * v
            }.drawWithContent { if (!covered) drawContent() }
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SharedTransitionLayout(Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = state.openId,
                        transitionSpec = {
                            val forward = targetState != null
                            (fadeIn(tween(320, delayMillis = 60)) + scaleIn(spring(0.8f, 260f), initialScale = if (forward) 0.95f else 1.03f)) togetherWith
                                (fadeOut(tween(200)) + scaleOut(tween(260), targetScale = if (forward) 1.03f else 0.95f))
                        },
                        label = "screen"
                    ) { id ->
                        val pl = state.playlist(id)
                        if (id == PAGE_ID) MusicPageScreen(state, trackMenu)
                        else if (pl == null) {
                            HomeScreen(
                                state, this@SharedTransitionLayout, this@AnimatedContent,
                                onPlaylistMenu = playlistMenu,
                                onAdd = { showAdd = true },
                                onMix = { showMix = true },
                                trackMenu = trackMenu
                            )
                            if (id != null) LaunchedEffect(id) { state.openId = null }
                        } else {
                            PlaylistScreen(
                                state, pl, this@SharedTransitionLayout, this@AnimatedContent,
                                trackMenu = trackMenu,
                                playlistMenu = { playlistMenu(pl.id).filterNot { it.label == "열기" } }
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = hasCurrent,
                enter = slideInVertically(spring(0.7f, 300f)) { it } + fadeIn(),
                exit = slideOutVertically(tween(220)) { it } + fadeOut()
            ) {
                Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 4.dp)) {
                    PlayerBar(state, onExpand = openPlayer)
                }
            }
        }

        PlayerOverlay(state, expand, heightPx, settle, closePlayer)

        // ----- 오른쪽 패널 -----
        val panelOpen = state.panel != Panel.NONE
        AnimatedVisibility(visible = panelOpen, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.panel = Panel.NONE }
            )
        }
        AnimatedVisibility(
            visible = panelOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(spring(0.82f, 320f)) { it } + fadeIn(),
            exit = slideOutHorizontally(tween(220)) { it } + fadeOut(tween(180))
        ) {
            var last by remember { mutableStateOf(Panel.SETTINGS) }
            if (state.panel != Panel.NONE) last = state.panel
            GlassSurface(
                Modifier.fillMaxHeight().width(460.dp).padding(12.dp),
                shape = RoundedCornerShape(38.dp), strong = true
            ) {
                AnimatedContent(targetState = last, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "panel") { p ->
                    SidePanelContent(state, p, trackMenu)
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (hasCurrent) 120.dp else 24.dp)) { ToastPill(it) }

        if (!state.onboarded) OnboardingDialog { state.finishOnboarding() }
    }

    // ----- 대화상자 -----
    if (showAdd) AddPlaylistDialog(onDismiss = { showAdd = false }, onAdd = state::addPlaylist, onCreateEmpty = { showNewEmpty = true })
    if (showNewEmpty) NameDialog("새 플레이리스트", "", "만들기", { showNewEmpty = false }) { state.openId = state.createLocalPlaylist(it) }
    newWithTrack?.let { t -> NameDialog("새 플레이리스트", "", "만들고 곡 넣기", { newWithTrack = null }) { state.createLocalPlaylist(it, t) } }
    renameId?.let { rid -> state.playlist(rid)?.let { p -> NameDialog("이름 바꾸기", p.name, "확인", { renameId = null }) { state.renamePlaylist(rid, it) } } }
    tagId?.let { TagDialog(state, it) { tagId = null } }
    if (showMix) MixDialog(state) { showMix = false }
    deleteId?.let { did ->
        state.playlist(did)?.let { p ->
            AlertDialog(
                onDismissRequest = { deleteId = null },
                title = { Text("플레이리스트 삭제") },
                text = { Text("'${p.name}'을(를) 목록에서 삭제할까요? (유튜브의 원본은 그대로예요)") },
                confirmButton = { TextButton(onClick = { state.deletePlaylist(did); deleteId = null }, destructive = true) { Text("삭제") } },
                dismissButton = { TextButton(onClick = { deleteId = null }) { Text("취소") } }
            )
        }
    }
}


// ======================= 자체 제목줄 / 크기 조절 =======================

/** 배경 위에 떠 있는 투명 제목줄: 끌어서 이동, 두 번 눌러 최대화, 오른쪽에 최소화·최대화·닫기 */
@Composable
private fun FrameWindowScope.AppTitleBar(winState: WindowState, onClose: () -> Unit) {
    val maximized = winState.placement == WindowPlacement.Maximized
    fun toggleMax() {
        winState.placement = if (maximized) WindowPlacement.Floating else WindowPlacement.Maximized
    }
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        WindowDraggableArea(
            Modifier.weight(1f).fillMaxHeight().pointerInput(maximized) {
                detectTapGestures(onDoubleTap = { toggleMax() })
            }
        ) { Box(Modifier.fillMaxSize()) }
        CaptionButton(Icons.Default.Remove, "최소화") { winState.isMinimized = true }
        CaptionButton(if (maximized) Icons.Default.FilterNone else Icons.Default.CropSquare, if (maximized) "이전 크기로" else "최대화") { toggleMax() }
        CaptionButton(Icons.Default.Close, "닫기", danger = true, onClick = onClose)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CaptionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, danger: Boolean = false, onClick: () -> Unit) {
    var hover by remember { mutableStateOf(false) }
    val bg = when {
        !hover -> Color.Transparent
        danger -> Color(0xFFE81123)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    }
    Box(
        Modifier.width(46.dp).fillMaxHeight().background(bg)
            .onPointerEvent(PointerEventType.Enter) { hover = true }
            .onPointerEvent(PointerEventType.Exit) { hover = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, desc, Modifier.size(if (icon == Icons.Default.Remove) 16.dp else 14.dp),
            tint = if (hover && danger) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = if (hover) 0.95f else 0.6f)
        )
    }
}

/** 제목줄이 없는 창도 가장자리를 끌어 크기를 바꿀 수 있게 */
@Composable
private fun BoxScope.ResizeEdges(window: ComposeWindow) {
    val t = 5.dp
    @Composable
    fun edge(m: Modifier, cursor: Int, dx: Int, dy: Int) {
        Box(
            m.pointerHoverIcon(PointerIcon(java.awt.Cursor(cursor)))
                .pointerInput(Unit) {
                    var start = java.awt.Point()
                    var bounds = java.awt.Rectangle()
                    detectDragGestures(
                        onDragStart = {
                            start = java.awt.MouseInfo.getPointerInfo().location
                            bounds = window.bounds
                        }
                    ) { ch, _ ->
                        ch.consume()
                        val p = java.awt.MouseInfo.getPointerInfo().location
                        val mx = p.x - start.x
                        val my = p.y - start.y
                        val min = window.minimumSize
                        var x = bounds.x; var y = bounds.y; var w = bounds.width; var h = bounds.height
                        if (dx > 0) w = (bounds.width + mx).coerceAtLeast(min.width)
                        if (dx < 0) { w = (bounds.width - mx).coerceAtLeast(min.width); x = bounds.x + bounds.width - w }
                        if (dy > 0) h = (bounds.height + my).coerceAtLeast(min.height)
                        if (dy < 0) { h = (bounds.height - my).coerceAtLeast(min.height); y = bounds.y + bounds.height - h }
                        window.setBounds(x, y, w, h)
                    }
                }
        )
    }
    edge(Modifier.align(Alignment.CenterStart).width(t).fillMaxHeight(), java.awt.Cursor.W_RESIZE_CURSOR, -1, 0)
    edge(Modifier.align(Alignment.CenterEnd).width(t).fillMaxHeight(), java.awt.Cursor.E_RESIZE_CURSOR, 1, 0)
    edge(Modifier.align(Alignment.TopCenter).height(t).fillMaxWidth(), java.awt.Cursor.N_RESIZE_CURSOR, 0, -1)
    edge(Modifier.align(Alignment.BottomCenter).height(t).fillMaxWidth(), java.awt.Cursor.S_RESIZE_CURSOR, 0, 1)
    val c = 10.dp
    edge(Modifier.align(Alignment.TopStart).size(c), java.awt.Cursor.NW_RESIZE_CURSOR, -1, -1)
    edge(Modifier.align(Alignment.TopEnd).size(c), java.awt.Cursor.NE_RESIZE_CURSOR, 1, -1)
    edge(Modifier.align(Alignment.BottomStart).size(c), java.awt.Cursor.SW_RESIZE_CURSOR, -1, 1)
    edge(Modifier.align(Alignment.BottomEnd).size(c), java.awt.Cursor.SE_RESIZE_CURSOR, 1, 1)
}
