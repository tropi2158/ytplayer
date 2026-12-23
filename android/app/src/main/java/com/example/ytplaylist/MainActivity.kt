@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)

package com.example.ytplaylist

import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // 배경이 상태 표시줄·내비게이션 막대 뒤까지 이어지게
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            YtTheme(vm) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // 작은 창일 때는 가사 한 줄만. 돌아오면 보던 화면 그대로
                    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                    if (Pip.on) PipScreen(vm) else holder.SaveableStateProvider("app") { PlayerScreen(vm) }
                    LaunchedEffect(vm.isPlaying, vm.pipAuto) { Pip.update(this@MainActivity, vm.isPlaying, vm.pipAuto) }
                    LaunchedEffect(Pip.ask) {
                        if (Pip.ask > 0) { delay(300); Pip.enter(this@MainActivity, vm.isPlaying, vm.pipAuto) } // 시트가 닫힌 뒤에
                    }
                }
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Pip.on = isInPictureInPictureMode
    }

    /** 안드로이드 11 이하: 홈으로 나갈 때 직접 작은 창으로 (12부터는 시스템이 알아서) */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (android.os.Build.VERSION.SDK_INT < 31 && vm.pipAuto && vm.isPlaying) Pip.enter(this, true, true)
    }

    /** 태블릿 키보드: 스페이스 재생/정지, Ctrl+←→ 이전/다음, Ctrl+F 찾기, Ctrl+L 가사 */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (event.repeatCount == 0) when {
            keyCode == android.view.KeyEvent.KEYCODE_SPACE && !event.isCtrlPressed -> { vm.togglePlay(); return true }
            event.isCtrlPressed && keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { vm.next(); return true }
            event.isCtrlPressed && keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { vm.previous(); return true }
            event.isCtrlPressed && keyCode == android.view.KeyEvent.KEYCODE_F -> { FeatureNav.open("search"); return true }
            event.isCtrlPressed && keyCode == android.view.KeyEvent.KEYCODE_L -> { FeatureNav.open("player:lyrics"); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStart() { super.onStart(); Nearby.open(this) }
    override fun onStop() { super.onStop(); Nearby.close() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** 유튜브 앱 '공유' 또는 링크 열기로 들어온 플레이리스트 추가 */
    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val data = i.data
        // "Playlist에서 아이유 틀어줘"
        if (i.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH") { vm.playSpoken(i.getStringExtra(android.app.SearchManager.QUERY).orEmpty()); return }
        if (i.action == Intent.ACTION_VIEW && data?.scheme == "playlist" && data.host == "import") {
            vm.importShared(data.toString())
            return
        }
        if (i.action == Intent.ACTION_VIEW && data?.scheme == "playlist") {
            if (data.host == "play") vm.pendingPlayPid = data.pathSegments.firstOrNull()
            vm.handleShortcut(data.host ?: "")
            return
        }
        val text = when (i.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> i.dataString
            else -> null
        } ?: return
        vm.handleSharedText(text)
    }
}

/** 들어간 화면이 차곡차곡 쌓여요 (가수 → 앨범 → 뒤로 → 가수). 비어 있으면 탭 화면 */
private class NavStack(first: List<String> = emptyList()) {
    var list by mutableStateOf(first)
    var top: String?
        get() = list.lastOrNull()
        set(v) { list = if (v == null) emptyList() else if (v == list.lastOrNull()) list else (list - v) + v }
    val below: String? get() = list.getOrNull(list.size - 2)
    fun pop() { list = list.dropLast(1) }
}

private data class MenuTarget(val track: Track, val pid: String, val index: Int)

@Composable
fun PlayerScreen(vm: MainViewModel) {
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val askNotif: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(Unit) { if (vm.onboarded) askNotif() }
    LaunchedEffect(Unit) { while (true) { vm.refreshPosition(); delay(1000) } }
    LaunchedEffect(vm.selectedId, vm.playingUrl, vm.tracks.size) { vm.refreshCacheInfo() }
    LaunchedEffect(Unit) { while (true) { delay(8000); vm.refreshCacheInfo() } }
    LaunchedEffect(vm.isPlaying) { while (vm.isPlaying) { delay(60_000); vm.checkNight() } }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.toasts.collect { n ->
            if (n.undo == null) snackbar.showSnackbar(n.text)
            else if (snackbar.showSnackbar(n.text, n.action, duration = androidx.compose.material3.SnackbarDuration.Long) == androidx.compose.material3.SnackbarResult.ActionPerformed) n.undo.invoke()
            else n.onIgnore?.invoke()
        }
    }

    val nav = rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver({ it.list }, { NavStack(it) })) { NavStack() }
    var openId by nav::top
    var lastTab by rememberSaveable { mutableStateOf(AppTab.HOME) } // 설정에서 돌아갈 탭
    var showQueue by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    var showAdd by remember { mutableStateOf(false) }
    var showNewEmpty by remember { mutableStateOf(false) }
    var newWithTrack by remember { mutableStateOf<Track?>(null) }
    var renameId by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var plMenuId by remember { mutableStateOf<String?>(null) }
    var menuTarget by remember { mutableStateOf<MenuTarget?>(null) }
    var infoTrack by remember { mutableStateOf<Track?>(null) }
    // 설정 안의 하위 화면: 통계 / 도구
    var sub by rememberSaveable { mutableStateOf<String?>(null) }
    var showFeatures by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf<Tool?>(null) }
    var tagId by remember { mutableStateOf<String?>(null) }

    val hasCurrent = vm.currentIndex >= 0
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    // 태블릿 가로: 왼쪽 커버 격자 + 오른쪽 '지금 곡' 옆판 / 세로: 아래에 긴 재생 막대
    val tablet = conf.smallestScreenWidthDp >= 600
    val roomy = tablet && conf.screenWidthDp >= 900 && conf.screenWidthDp > conf.screenHeightDp
    val pane = roomy && hasCurrent && vm.sideOpen
    val sideW by androidx.compose.animation.core.animateDpAsState(if (pane) sidePaneWidth(conf.screenWidthDp) else 0.dp, spring(dampingRatio = 0.9f, stiffness = 260f), label = "side")
    val bottomInset = if (tablet) (if (hasCurrent && !pane) WIDE_BAR_HEIGHT + 78.dp else 66.dp) else DOCK_HEIGHT + 22.dp + (if (hasCurrent) 88.dp else 0.dp)
    val openSettings: () -> Unit = { lastTab = tab; tab = AppTab.SETTINGS; sub = null }
    val open: (String) -> Unit = { id ->
        if (!id.startsWith("yt:")) vm.select(id)
        openId = id
    }

    // 시트·메뉴·알림창 유리가 비출 화면 전체
    val sceneDrop = rememberBackdrop()
    DisposableEffect(sceneDrop) {
        GlassScene.root = sceneDrop
        onDispose { if (GlassScene.root === sceneDrop) GlassScene.root = null }
    }
    GlassLightSensor(vm.glass && vm.glassTilt)
    // 유리 위 글자색을 정하려고 화면 밝기를 가끔 살펴요 (어두운 테마, 화면이 켜져 있을 때만)
    val inkOn = vm.glass && liquidSupported && MaterialTheme.colorScheme.background.luminance() < 0.5f
    val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(inkOn, act) {
        if (inkOn && act != null) life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { InkSampler.run(act.window) }
    }

    // 목록을 내리면 아래 막대가 접히고, 올리면 펴져요 (탭·화면이 바뀌면 펼친 채로 시작)
    var folded by remember { mutableStateOf(false) }
    LaunchedEffect(tab, openId, sub, vm.barFold) { folded = false }
    val foldPx = with(androidx.compose.ui.platform.LocalDensity.current) { 28.dp.toPx() }
    val foldScroll = remember(foldPx) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var acc = 0f
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                val y = consumed.y
                if (y != 0f) {
                    if (y * acc < 0f) acc = 0f
                    acc += y
                    if (acc < -foldPx) folded = true else if (acc > foldPx) folded = false
                } else if (available.y > 0f) folded = false // 맨 위에 닿음
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    val fold = androidx.compose.animation.core.animateFloatAsState(
        if (folded && vm.barFold && !tablet && hasCurrent) 1f else 0f, spring(dampingRatio = 0.76f, stiffness = 280f), label = "fold"
    )

    BoxWithConstraints(Modifier.fillMaxSize().backdropSource(sceneDrop)) {
        val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val expand = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        // 살짝 튕기며 자리를 잡는 스프링
        // 살짝 튕기며 자리 잡는 패널 (손을 놓은 속도를 그대로 이어받아요)
        val panelSpring = spring<Float>(dampingRatio = 0.72f, stiffness = 260f)

        // 손을 뗀 순간의 속도와 위치를 이어받아 펼치거나 접기
        val rest = remember { floatArrayOf(0f) } // 마지막으로 멈춰 있던 자리 (0 접힘 / 1 펼침)
        LaunchedEffect(Unit) { snapshotFlow { expand.value }.collect { if (it == 0f || it == 1f) rest[0] = it } }
        val settle: (Float) -> Unit = { v ->
            scope.launch {
                val target = when {
                    v < -1000f -> 1f
                    v > 1000f -> 0f
                    // 어디서 끌기 시작했는지 기준으로 1/5만 움직여도 넘어가요
                    expand.value > (if (rest[0] == 1f) 0.8f else 0.2f) -> 1f
                    else -> 0f
                }
                expand.animateTo(target, panelSpring, initialVelocity = -v / heightPx)
            }
        }
        val openPlayer: () -> Unit = { scope.launch { expand.animateTo(1f, panelSpring) } }
        LaunchedEffect(vm.openSearchRequest) {
            if (vm.openSearchRequest > 0) {
                openId = null
                tab = AppTab.SEARCH
                expand.animateTo(0f, panelSpring)
            }
        }
        // 기능 사전에서 고른 기능 열기
        LaunchedEffect(FeatureNav.request) {
            val r = FeatureNav.request ?: return@LaunchedEffect
            FeatureNav.request = null
            val goTab: (AppTab) -> Unit = { t ->
                openId = null
                if (t == AppTab.SETTINGS && tab != AppTab.SETTINGS) lastTab = tab
                tab = t
                scope.launch { expand.animateTo(0f, panelSpring) }
            }
            when {
                r == "player" -> if (hasCurrent) openPlayer() else vm.toast("곡을 재생하면 재생 화면에서 쓸 수 있어요")
                r.startsWith("player:") -> if (hasCurrent) { PlayerUi.ask = r.removePrefix("player:"); openPlayer() } else vm.toast("곡을 재생하면 재생 화면에서 쓸 수 있어요")
                r.startsWith("settings:") -> { goTab(AppTab.SETTINGS); sub = null; SettingsUi.open = r.removePrefix("settings:") }
                r == "pip" -> if (hasCurrent) Pip.ask++ else vm.toast("곡을 재생하면 작은 창으로 띄울 수 있어요")
                r == "queue" -> showQueue = true
                r == "eq" -> showEq = true
                r == "settings" -> goTab(AppTab.SETTINGS)
                r == "stats" -> { goTab(AppTab.SETTINGS); sub = "stats" }
                r == "tools" -> { goTab(AppTab.SETTINGS); sub = "tools" }
                r == "search" -> goTab(AppTab.SEARCH)
                r == "home" -> goTab(AppTab.LIBRARY)
                r == "listen" -> goTab(AppTab.HOME)
                r == "trash" -> MoreUi.trash = true
                r == "shorts" -> MoreUi.shorts = true
                r == "taste" -> Taste.open = true
                r == "import" -> MoreUi.importText = true
                r == "nearby" -> if (hasCurrent) MoreUi.nearby = true else vm.toast("곡을 재생하면 넘길 수 있어요")
                r == "stems" -> if (hasCurrent) SoundUi.open = "stems" else vm.toast("곡을 재생하면 쓸 수 있어요")
                r == "stemlist" -> SoundUi.open = "list"
                r == "phone" -> SoundUi.open = "phone"
                r == "ear" -> SoundUi.open = "ear"
                r == "blocked" -> MoreUi.blocked = true
                r == "rule" -> MoreUi.rule = SmartRule()
                r == "add" -> showAdd = true
                r == "features" -> showFeatures = true
                r.startsWith("tool:") -> runCatching { Tool.valueOf(r.removePrefix("tool:")) }.getOrNull()?.let { tool = it }
            }
        }
        // 가수 이름을 누르면 어디서든 가수 화면으로
        LaunchedEffect(ListUi.versions) {
            val v = ListUi.versions ?: return@LaunchedEffect
            ListUi.versions = null
            val id = videoIdOf(v.url) ?: return@LaunchedEffect
            openId = "yt:ver:$id:${SongMatch.names(v.artist).firstOrNull().orEmpty()}:${TitleClean.title(v.title, v.artist)}"
            scope.launch { expand.animateTo(0f, panelSpring) }
        }
        LaunchedEffect(ListUi.artist) {
            val a = ListUi.artist ?: return@LaunchedEffect
            ListUi.artist = null
            openId = "yt:artist:" + TitleClean.artist(a)
            if (expand.value > 0f) expand.animateTo(0f, panelSpring)
        }
        LaunchedEffect(Unit) {
            DragHub.onDrop = { t, to ->
                when {
                    to == "next" -> vm.playNext(t, SEARCH_PID)
                    to == "queue" || to == "side" -> vm.addToQueue(t, SEARCH_PID)
                    to == "pl:$FAV_ID" -> if (!vm.isFavorite(t.url)) vm.toggleFavorite(t) else vm.toast("이미 좋아요한 곡이에요")
                    to.startsWith("pl:") -> vm.copyTo(t, to.removePrefix("pl:"))
                }
            }
        }
        val closePlayer: () -> Unit = { scope.launch { expand.animateTo(0f, panelSpring) } }
        LaunchedEffect(hasCurrent) { if (!hasCurrent) expand.snapTo(0f) }

        // 리퀴드 글래스가 굴절시킬 뒤 화면: 배경만(목록 속 유리) / 배경+화면 내용(위에 떠 있는 미니 플레이어)
        val bgBackdrop = rememberBackdrop()
        val screenBackdrop = rememberBackdrop()
        Box(Modifier.fillMaxSize().backdropSource(screenBackdrop)) {
        // 한 장의 배경 (화면이 바뀌어도 그대로, 곡이 바뀌면 색만 번짐)
        Box(Modifier.fillMaxSize().backdropSource(bgBackdrop)) {
            if (vm.useArtColor) GlassBackground(vm.bgColors, art = vm.nowArt, still = true) else PlainBackground()
        }
        CompositionLocalProvider(LocalBackdrop provides bgBackdrop) {

        // ----- 화면: 홈 <-> 플레이리스트 -----
        Box(
            Modifier.fillMaxSize().padding(end = sideW).nestedScroll(foldScroll).graphicsLayer {
                // 플레이어가 펼쳐질수록 뒤 화면이 살짝 작아지고 흐려져요
                val e = expand.value
                val sc = 1f - 0.06f * e
                scaleX = sc
                scaleY = sc
                alpha = 1f - 0.4f * e
            }
        ) {
            // 뒤로 미는 손가락을 따라 화면이 미리 움직여요 (안드로이드 14부터)
            val seek = remember { androidx.compose.animation.core.SeekableTransitionState(openId) }
            val screen = androidx.compose.animation.core.rememberTransition(seek, "screen")
            LaunchedEffect(openId) { if (seek.targetState != openId || seek.currentState != openId) seek.animateTo(openId) }
            androidx.activity.compose.PredictiveBackHandler(enabled = openId != null) { p ->
                val here = openId
                val back = nav.below
                try {
                    p.collect { b -> seek.seekTo((b.progress * 0.45f).coerceIn(0f, 1f), back) }
                    nav.pop()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    scope.launch { seek.animateTo(here) }
                }
            }
            SharedTransitionLayout(Modifier.fillMaxSize().onGloballyPositioned { Zoom.area = it }) {
                screen.AnimatedContent(
                    transitionSpec = {
                        // 누른 커버 자리에서 새 화면이 자라나고, 뒤로 가면 그 자리로 모여요 (커버는 그 사이를 날아가요)
                        val o = Zoom.origin
                        val z = spring<Float>(dampingRatio = 0.84f, stiffness = 300f)
                        if (targetState != null) {
                            (scaleIn(z, initialScale = 0.72f, transformOrigin = o) + fadeIn(tween(200))) togetherWith
                                (scaleOut(z, targetScale = 1.16f, transformOrigin = o) + fadeOut(tween(180)))
                        } else {
                            (scaleIn(z, initialScale = 1.12f, transformOrigin = o) + fadeIn(tween(220))) togetherWith
                                (scaleOut(z, targetScale = 0.70f, transformOrigin = o) + fadeOut(tween(190)))
                        }.apply { targetContentZIndex = if (targetState != null) 1f else 0f }
                    }
                ) { id ->
                    if (id != null && id.startsWith("yt:")) {
                        RemoteScreen(vm, id.removePrefix("yt:"), bottomInset, onBack = { nav.pop() }, onOpen = open) { t -> menuTarget = MenuTarget(t, SEARCH_PID, -1) }
                        return@AnimatedContent
                    }
                    val pl = id?.let { pid -> vm.playlists.firstOrNull { it.id == pid } ?: vm.autoLists.firstOrNull { it.id == pid } }
                    if (pl == null) {
                        val screenScope = this@AnimatedContent
                        androidx.activity.compose.BackHandler(enabled = tab != AppTab.HOME) { if (tab == AppTab.SETTINGS && sub != null) sub = null else if (tab == AppTab.SETTINGS) tab = lastTab else tab = AppTab.HOME }
                        // 탭끼리는 제자리에서 부드럽게 바뀌어요
                        AnimatedContent(
                            targetState = tab to (if (tab == AppTab.SETTINGS) sub else null),
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                            label = "tab"
                        ) { (t, inner) ->
                            when (t) {
                                AppTab.HOME -> ListenHome(vm, bottomInset, open, { plMenuId = it }, { t -> menuTarget = MenuTarget(t, SEARCH_PID, -1) }, openSettings)
                                AppTab.LIBRARY -> HomeScreen(
                                    vm, this@SharedTransitionLayout, screenScope, bottomInset, tablet,
                                    onOpen = open, onPlaylistMenu = { plMenuId = it }, onAdd = { showAdd = true }, onSettings = openSettings, onTrackMenu = { t -> menuTarget = MenuTarget(t, SEARCH_PID, -1) }
                                )
                                AppTab.SEARCH -> SearchPage(vm, bottomInset, open) { tr, pid, i -> menuTarget = MenuTarget(tr, pid, i) }
                                AppTab.SETTINGS -> when (inner) {
                                    "stats" -> StatsPage(vm, bottomInset) { sub = null }
                                    "tools" -> ToolsPage(bottomInset, { sub = null }) { tool = it }
                                    else -> SettingsPage(vm, bottomInset, { tab = lastTab })
                                }
                            }
                        }
                        if (id != null) LaunchedEffect(id) { openId = null }
                    } else {
                        PlaylistScreen(
                            vm = vm,
                            pl = pl,
                            s = this@SharedTransitionLayout,
                            a = this@AnimatedContent,
                            bottomInset = bottomInset,
                            onBack = { nav.pop() },
                            onTrackMenu = { t, pid, i -> menuTarget = MenuTarget(t, pid, i) },
                            onRename = { renameId = pl.id },
                            onDelete = { deleteId = pl.id },
                            onAddSongs = { openId = null; tab = AppTab.SEARCH }
                        )
                    }
                }
            }
        }

        }
        }

        if (tablet) {
            val hide = Modifier.graphicsLayer { alpha = (1f - expand.value * 2f).coerceIn(0f, 1f) }
            // 오른쪽 옆판: 재생 화면이 늘 떠 있어요
            androidx.compose.animation.AnimatedVisibility(
                pane, Modifier.align(Alignment.CenterEnd), enter = androidx.compose.animation.slideInHorizontally { it } + fadeIn(), exit = androidx.compose.animation.slideOutHorizontally { it } + fadeOut()
            ) {
                NowSide(
                    vm, Modifier.systemBarsPadding().padding(top = 8.dp, bottom = 12.dp, end = 12.dp).width(sidePaneWidth(conf.screenWidthDp) - 12.dp).fillMaxHeight().then(hide),
                    onOpen = openPlayer, onQueue = { showQueue = true }, onEq = { showEq = true }, onArtist = { ListUi.artist = vm.nowArtist },
                    onInfo = { if (vm.playingUrl.isNotEmpty()) infoTrack = Track(vm.playingUrl, vm.nowTitle, vm.nowArtist, vm.nowArt, vm.durationMs / 1000) },
                    onFold = { vm.updateSideOpen(false) }
                )
            }
            // 아래 가운데 탭 (세로일 땐 재생 막대가 이 위에 놓여요)
            CompositionLocalProvider(LocalBackdrop provides screenBackdrop) {
                Box(Modifier.fillMaxWidth().padding(end = sideW).align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp).then(hide), contentAlignment = Alignment.BottomCenter) {
                    TopTabs(if (tab == AppTab.SETTINGS) lastTab else tab, { openId = null; sub = null; tab = it })
                }
            }
        }

        // ----- 아래 유리 막대 (재생 화면이 펼쳐지면 사라져요) -----
        Box(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(horizontal = if (tablet) 12.dp else 16.dp).padding(bottom = if (tablet) 64.dp else 10.dp)
                .graphicsLayer {
                    val e = expand.value
                    alpha = (1f - e * 6f).coerceIn(0f, 1f)
                }
        ) {
            CompositionLocalProvider(LocalBackdrop provides screenBackdrop) {
                if (tablet) {
                    if (hasCurrent && !pane) WideBar(vm, onOpen = openPlayer, onQueue = { showQueue = true }, onSide = if (roomy) ({ vm.updateSideOpen(true) }) else null)
                } else {
                    Dock(if (tab == AppTab.SETTINGS) lastTab else tab, { openId = null; sub = null; tab = it }, fold, { folded = false }, if (!hasCurrent) null else ({ compact, bare ->
                        MiniPlayer(
                            vm, onOpen = openPlayer,
                            onVerticalDrag = { dy -> scope.launch { expand.snapTo((expand.value - dy / heightPx).coerceIn(0f, 1f)) } },
                            onVerticalEnd = settle, compact = compact, bare = bare
                        )
                    }))
                }
            }
        }

        PlayerOverlay(
            vm = vm,
            expand = expand,
            heightPx = heightPx,
            onSettle = settle,
            onCollapse = closePlayer,
            onOpenQueue = { showQueue = true },
            onOpenEq = { showEq = true },
            onFindArtist = { ListUi.artist = vm.nowArtist },
            onInfo = {
                if (vm.playingUrl.isNotEmpty()) infoTrack = Track(vm.playingUrl, vm.nowTitle, vm.nowArtist, vm.nowArt, vm.durationMs / 1000)
            }
        )

        // 안내는 재생 화면보다 위에: 펼쳐져 있으면 위쪽, 아니면 아래 막대 바로 위
        val inPlayer by remember { derivedStateOf { expand.value > 0.5f } }
        CompositionLocalProvider(LocalBackdrop provides if (inPlayer) PlayerUi.backdrop else screenBackdrop) {
            SnackbarHost(
                snackbar,
                if (inPlayer) Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 60.dp)
                else Modifier.align(Alignment.BottomCenter).padding(end = sideW).navigationBarsPadding().padding(bottom = bottomInset + 8.dp)
            ) { ToastPill(it) }
        }

        LaunchedEffect(vm.artColors) { AlbumAccent.update(vm.artColors) }
        CompositionLocalProvider(LocalBackdrop provides screenBackdrop) { DropShelf(vm, 14.dp, sideW) }

        // ----- 펼치고 접는 동안 날아다니는 아트 한 장 -----
        LaunchedEffect(Unit) {
            snapshotFlow { expand.value > 0.002f && expand.value < 0.998f }.collect { ArtMorph.flying = it }
        }
        if (ArtMorph.flying && ArtMorph.mini != androidx.compose.ui.geometry.Rect.Zero && ArtMorph.big != androidx.compose.ui.geometry.Rect.Zero) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            Box(
                Modifier
                    .layout { m, c ->
                        val e = androidx.compose.animation.core.FastOutSlowInEasing.transform(expand.value.coerceIn(0f, 1f))
                        val r = androidx.compose.ui.geometry.lerp(ArtMorph.mini, ArtMorph.big, e)
                        val pl = m.measure(
                            androidx.compose.ui.unit.Constraints.fixed(
                                r.width.toInt().coerceAtLeast(1), r.height.toInt().coerceAtLeast(1)
                            )
                        )
                        layout(c.maxWidth, c.maxHeight) { pl.place(r.left.toInt(), r.top.toInt()) }
                    }
                    .graphicsLayer {
                        val e = expand.value.coerceIn(0f, 1f)
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(with(density) { (10f + 4f * e).dp.toPx() })
                        clip = true
                    }
            ) {
                coil.compose.AsyncImage(
                    model = vm.nowArt, contentDescription = null,
                    contentScale = ThumbCrop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (MoreUi.shorts) ShortsScreen(vm, onArtist = { ListUi.artist = it }) { MoreUi.shorts = false }

        if (!vm.onboarded) {
            Onboarding {
                vm.finishOnboarding()
                askNotif()
            }
        }
    }

    // ----- 시트와 대화상자 -----
    if (showQueue) QueueSheet(vm) { showQueue = false }
    if (showEq) EqualizerSheet { showEq = false }
    if (showFeatures) FeaturesSheet { showFeatures = false }
    plMenuId?.let { pid ->
        PlaylistMenuSheet(
            vm, pid,
            onDismiss = { plMenuId = null },
            onOpen = { open(pid) },
            onRename = { renameId = pid },
            onDelete = { deleteId = pid },
            onTag = { tagId = pid }
        )
    }
    // 메모 / 가수 페이지 / 커버 / 목록 공유
    if (MoreUi.trash) TrashSheet(vm) { MoreUi.trash = false }
    ListUi.coverFor?.let { id -> CoverDialog(vm, id) { ListUi.coverFor = null } }
    ListUi.shareFor?.let { id -> ShareListSheet(vm, id) { ListUi.shareFor = null } }
    when (tool) {
        Tool.RECAP -> RecapSheet(vm) { tool = null }
        Tool.STORAGE -> StorageSheet(vm) { tool = null }
        Tool.SYNC -> SyncSheet(vm) { tool = null }
        else -> Unit
    }
    if (vm.swapPid != null) SwapSheet(vm)
    if (Taste.open) TasteSheet(vm) { Taste.open = false }
    if (MoreUi.importText) ImportSheet(vm) { MoreUi.importText = false }
    if (MoreUi.chapters) ChapterSheet(vm) { MoreUi.chapters = false }
    if (MoreUi.nearby) NearbySheet(vm) { MoreUi.nearby = false }
    SoundWindows(vm)
    LaunchedEffect(AudioFx.device) { kotlinx.coroutines.delay(4000); vm.offerEarphone() }
    OfferDialog(vm)
    if (MoreUi.blocked) BlockedSheet(vm) { MoreUi.blocked = false }
    MoreUi.rule?.let { r -> SmartRuleSheet(vm, r) { MoreUi.rule = null } }
    if (tool == Tool.KARAOKE) androidx.compose.ui.window.Dialog(
        onDismissRequest = { tool = null },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) { KaraokeScreen(vm) { tool = null } }
    tagId?.let { TagDialog(vm, it) { tagId = null } }
    menuTarget?.let { m ->
        TrackMenuSheet(
            vm, m.track, m.pid, m.index,
            onDismiss = { menuTarget = null },
            onNewPlaylist = { newWithTrack = it },
            onFindArtist = { artist -> ListUi.artist = artist },
            onInfo = { infoTrack = it }
        )
    }
    infoTrack?.let { TrackInfoSheet(vm, it) { infoTrack = null } }
    if (showAdd) {
        AddPlaylistDialog(
            onDismiss = { showAdd = false },
            onAdd = vm::addPlaylist,
            onCreateEmpty = { showNewEmpty = true }
        )
    }
    if (showNewEmpty) {
        NameDialog("새 플레이리스트", "", "만들기", onDismiss = { showNewEmpty = false }) {
            open(vm.createLocalPlaylist(it))
        }
    }
    newWithTrack?.let { t ->
        NameDialog("새 플레이리스트", "", "만들고 곡 넣기", onDismiss = { newWithTrack = null }) {
            vm.createLocalPlaylist(it, t)
        }
    }
    renameId?.let { rid ->
        val p = vm.playlists.firstOrNull { it.id == rid }
        if (p != null) {
            NameDialog("이름 바꾸기", p.name, "확인", onDismiss = { renameId = null }) { vm.renamePlaylist(rid, it) }
        }
    }
    deleteId?.let { did ->
        val p = vm.playlists.firstOrNull { it.id == did }
        if (p != null) {
            AlertDialog(
                onDismissRequest = { deleteId = null },
                title = { Text("플레이리스트 삭제") },
                text = { Text("'${p.name}'을(를) 목록에서 삭제할까요? (유튜브의 원본은 그대로예요)") },
                confirmButton = {
                    TextButton(destructive = true, onClick = {
                        if (openId == did) openId = null
                        vm.deletePlaylist(did)
                        deleteId = null
                    }) { Text("삭제") }
                },
                dismissButton = { TextButton(onClick = { deleteId = null }) { Text("취소") } }
            )
        }
    }
}
