@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.ytplaylist

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlin.math.roundToInt

// ======================= 재생 도구 대화상자 =======================

fun speedLabel(v: Float): String =
    if (v == v.roundToInt().toFloat()) "${v.roundToInt()}.0x" else "${v}x"

@Composable
fun SleepTimerDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val tick = rememberTick()
    fun go(f: () -> Unit) { tick(); f(); onDismiss() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("수면 타이머") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when {
                        SleepTimer.endOfTrack -> "지금 곡이 끝나면 멈춰요"
                        SleepTimer.songsLeft > 0 -> "지금 곡까지 ${SleepTimer.songsLeft}곡 듣고 멈춰요"
                        SleepTimer.active -> "${fmtTime(SleepTimer.remainingMs)} 뒤에 서서히 멈춰요"
                        else -> "언제 멈출까요?"
                    }
                )
                @Composable
                fun line(vararg c: Pair<String, () -> Unit>) = QuickTextRow(c.toList())
                line(*listOf(15, 30, 45).map { m -> "${m}분" to { go { SleepTimer.startMinutes(m); vm.timerUsed(m) } } }.toTypedArray())
                line(*listOf(60, 90, 120).map { m -> "${m / 60}시간${if (m % 60 != 0) " 반" else ""}" to { go { SleepTimer.startMinutes(m); vm.timerUsed(m) } } }.toTypedArray())
                line("이 곡까지" to { go { SleepTimer.startEndOfTrack() } }, "3곡" to { go { SleepTimer.startSongs(3) } }, "5곡" to { go { SleepTimer.startSongs(5) } })
            }
        },
        confirmButton = { if (SleepTimer.active) TextButton(onClick = { go { SleepTimer.cancel() } }) { Text("타이머 끄기") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
    )
}

/** 같은 폭으로 나란히 놓은 글자 버튼 한 줄 */
@Composable
private fun QuickTextRow(items: List<Pair<String, () -> Unit>>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (l, f) ->
            Text(
                l, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(subtle(0.10f)).clickable(onClick = f).padding(vertical = 13.dp)
            )
        }
    }
}

// ======================= 대기열 =======================

/** 대기열 순서를 끌어서 바꾸는 동안의 상태 */
private class QueueDrag(val list: androidx.compose.foundation.lazy.LazyListState) {
    var order by mutableStateOf<List<QueueEntry>?>(null)
    var held by mutableStateOf<Int?>(null)
    var dy by mutableFloatStateOf(0f)

    private fun info(k: Any) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == k }

    fun begin(rows: List<QueueEntry>, key: Int) { order = rows; held = key; dy = 0f }

    /** 손가락 밑으로 온 곡과 자리를 바꿔요 */
    fun settle() {
        val k = held ?: return
        val rows = order ?: return
        val me = info(k) ?: return
        val mid = me.offset + dy + me.size / 2f
        val from = rows.indexOfFirst { it.index == k }
        val t = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key is Int && it.key != k && mid > it.offset && mid < it.offset + it.size } ?: return
        val to = rows.indexOfFirst { it.index == t.key }
        // 방금 바꾼 자리가 화면에 아직 안 그려졌으면 다음에
        if (from < 0 || to < 0 || (t.index > me.index) != (to > from)) return
        order = rows.toMutableList().apply { add(to, removeAt(from)) }
        dy += me.offset - (if (to > from) t.offset + t.size - me.size else t.offset)
    }

    /** 화면 위아래 끝에 닿으면 목록이 따라 움직일 속도 */
    fun edge(): Float {
        val me = held?.let { info(it) } ?: return 0f
        val top = me.offset + dy
        val v = list.layoutInfo
        return when {
            top < v.viewportStartOffset + me.size * 0.3f -> -14f
            top + me.size > v.viewportEndOffset - me.size * 0.3f -> 14f
            else -> 0f
        }
    }
}

@Composable
fun QueueSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val q = vm.queue
    val curPos = q.indexOfFirst { it.index == vm.currentIndex }
    val cur = q.getOrNull(curPos)
    val next = if (curPos >= 0) q.drop(curPos + 1) else q
    val past = if (curPos > 0) q.take(curPos) else emptyList()
    var showPast by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // 방금 뺀 곡: 시트 안에서 바로 되돌리기
    var removed by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(removed) { if (removed != null) { kotlinx.coroutines.delay(5000); removed = null } }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val drag = remember(list) { QueueDrag(list) }
    LaunchedEffect(q) { if (drag.held == null) drag.order = null }
    LaunchedEffect(drag.held) {
        while (drag.held != null) {
            val e = drag.edge()
            if (e != 0f) { drag.dy += list.scrollBy(e); drag.settle() }
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    val rows = drag.order ?: next
    val latest by rememberUpdatedState(next)
    val drop: (QueueEntry) -> Unit = { e -> vm.queueRemove(e.index)?.let { undo -> removed = TitleClean.title(e.title, e.artist) to undo } }

    if (saving) NameDialog("대기열을 플레이리스트로", "대기열 " + java.text.SimpleDateFormat("M/d", java.util.Locale.KOREA).format(java.util.Date()), "저장", onDismiss = { saving = false }) {
        vm.saveQueueAsPlaylist(it); saving = false; onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        if (q.isEmpty()) {
            EmptyState(Icons.Default.QueueMusic, "대기열이 비어 있어요", "곡을 재생하면 다음 곡이 여기에 쌓여요")
            return@ModalBottomSheet
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val r = removed
            Column(Modifier.weight(1f)) {
                Text(if (r == null) "대기열" else "'${r.first}' 뺐어요", style = if (r == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge, fontWeight = if (r == null) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (r != null) TextButton(onClick = { r.second(); removed = null }) { Text("되돌리기") }
            else TextButton(onClick = { saving = true }) { Text("목록으로 저장") }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 640.dp), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp)) {
            if (cur != null) {
                item(key = "now") {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(subtle(0.06f)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(model = cur.art, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(TitleClean.title(cur.title, cur.artist), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(TitleClean.artist(cur.artist), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        NowPlayingBars(vm.isPlaying, MaterialTheme.colorScheme.onSurface, Modifier.size(18.dp))
                    }
                }
            }
            if (rows.isNotEmpty()) {
                item(key = "nexth") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { QueueHeader("다음 곡") }
                        Text(
                            if (vm.shuffle) "셔플 순서 · ${rows.size}곡" else "${rows.size}곡",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)
                        )
                    }
                }
                items(rows, key = { it.index }) { e ->
                    val held = drag.held == e.index
                    QueueRow(
                        vm, e, { drop(e) },
                        (if (held) Modifier.zIndex(1f).graphicsLayer { translationY = drag.dy; scaleX = 1.02f; scaleY = 1.02f } else Modifier.animateItem()),
                        // 손잡이를 잡고 끌면 순서가 바뀌어요 (셔플 중엔 섞인 순서라 옮길 수 없어요)
                        if (vm.shuffle) null else Modifier.pointerInput(e.index) {
                            detectVerticalDragGestures(
                                onDragStart = { drag.begin(latest, e.index) },
                                onDragEnd = {
                                    val to = drag.order?.indexOfFirst { it.index == e.index } ?: -1
                                    val target = latest.getOrNull(to)?.index
                                    drag.held = null; drag.dy = 0f
                                    if (target != null && target != e.index) vm.queueMove(e.index, target) else drag.order = null
                                },
                                onDragCancel = { drag.held = null; drag.order = null; drag.dy = 0f }
                            ) { ch, d -> ch.consume(); drag.dy += d; drag.settle() }
                        }
                    )
                }
            }
            if (past.isNotEmpty()) {
                item(key = "pasth") {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { showPast = !showPast }.padding(top = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("지나간 곡 ${past.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(start = 2.dp))
                        Icon(if (showPast) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (showPast) items(past, key = { "p${it.index}" }) { e -> QueueRow(vm, e, { drop(e) }, Modifier.animateItem().graphicsLayer { alpha = 0.6f }, null) }
            }
        }
    }
}

@Composable
private fun QueueHeader(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp, start = 2.dp))
}

@Composable
private fun QueueRow(vm: MainViewModel, e: QueueEntry, onRemove: () -> Unit, modifier: Modifier, handle: Modifier?) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { vm.queuePlay(e.index) }.padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(model = e.art, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(TitleClean.title(e.title, e.artist), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(TitleClean.artist(e.artist), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Close, "빼기", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (handle != null) Box(handle.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.DragHandle, "끌어서 순서 바꾸기", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ======================= 곡 길게 누르기 메뉴 =======================

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val tick = rememberTick()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { tick(); onClick() }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun TrackMenuSheet(
    vm: MainViewModel,
    t: Track,
    pid: String,
    index: Int,
    onDismiss: () -> Unit,
    onNewPlaylist: (Track) -> Unit,
    onFindArtist: (String) -> Unit = {},
    onInfo: (Track) -> Unit = {}
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uri = LocalUriHandler.current
    val ctx = LocalContext.current
    val fav = vm.isFavorite(t.url)
    val owner = vm.playlists.firstOrNull { it.id == pid }
    val canRemove = owner != null
    var blocking by remember { mutableStateOf(false) }
    var pickTarget by remember { mutableStateOf(false) }
    // 직접 만든 목록 + 유튜브에서 가져온 목록 모두 (지금 목록은 제외)
    val targets = matchLists(vm.playlists.filter { it.id != FAV_ID && it.id != pid }, listOf(t))

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                AsyncImage(
                    model = t.thumb, contentDescription = null, contentScale = ThumbCrop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(t.shownTitle, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(t.shownArtist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(6.dp))
            if (!pickTarget) {
                QuickTiles(
                    listOf(
                        QuickTile(Icons.Default.SkipNext, "다음에") { vm.playNext(t, pid); onDismiss() },
                        QuickTile(Icons.Default.QueueMusic, "맨 뒤에") { vm.addToQueue(t, pid); onDismiss() },
                        QuickTile(Icons.Default.PlaylistAdd, "담기") { pickTarget = true },
                        QuickTile(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "좋아요", fav) { vm.toggleFavorite(t); onDismiss() }
                    )
                )
                Spacer(Modifier.height(8.dp))
                MenuRow(Icons.Default.Radio, "이 곡으로 라디오 시작") { vm.startRadio(t); onDismiss() }
                if (t.artist.isNotBlank()) MenuRow(Icons.Default.PersonSearch, "가수 페이지") { ListUi.artist = t.artist; onDismiss() }
                MenuRow(Icons.Default.LibraryMusic, "다른 버전 (라이브·커버·연주)") { ListUi.versions = t; onDismiss() }
                if (owner != null && index >= 0) MenuRow(Icons.Default.CheckCircle, "이 곡부터 여러 곡 고르기") { ListUi.pickFrom = pid to index; onDismiss() }
                MenuRow(Icons.Default.Info, "곡 정보") { onInfo(t); onDismiss() }
                MenuRow(Icons.Default.OpenInNew, "유튜브에서 열기") {
                    runCatching { uri.openUri(t.url) }
                    onDismiss()
                }
                MenuRow(Icons.Default.Share, "링크 공유") {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t.url)
                    runCatching { ctx.startActivity(Intent.createChooser(send, null)) }
                    onDismiss()
                }
                MenuGap()
                val off = Blocked.has(t.url)
                val who = t.artist.isNotBlank() && Blocked.hasArtist(t.artist)
                when {
                    who -> MenuRow(Icons.Default.PersonOff, "이 가수 다시 듣기") { vm.blockArtist(t.artist, false); onDismiss() }
                    off -> MenuRow(Icons.Default.Block, "이 곡 다시 듣기") { vm.block(t, false); onDismiss() }
                    !blocking -> MenuRow(Icons.Default.Block, "안 듣기") { blocking = true }
                    else -> {
                        MenuRow(Icons.Default.Block, "이 곡만 안 듣기") { vm.block(t, true); onDismiss() }
                        if (t.artist.isNotBlank()) MenuRow(Icons.Default.PersonOff, "${t.shownArtist.take(20)} 노래 모두 안 듣기") { vm.blockArtist(t.artist, true); onDismiss() }
                    }
                }
                if (canRemove) {
                    MenuRow(Icons.Default.RemoveCircleOutline, "이 목록에서 빼기") {
                        if (pid == FAV_ID) vm.toggleFavorite(t) else vm.removeFromPlaylist(pid, index)
                        onDismiss()
                    }
                }
            } else {
                Text(
                    "어느 플레이리스트에 넣을까요?",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                Text(
                    "유튜브에서 가져온 목록에 넣은 곡은 이 앱 안에만 저장돼요. 새로고침해도 그대로 남고, 유튜브 원본은 바뀌지 않아요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                MenuRow(Icons.Default.Add, "새 플레이리스트 만들기") { onNewPlaylist(t); onDismiss() }
                targets.forEach { p ->
                    val has = p.tracks.any { it.url == t.url }
                    MenuRow(
                        if (has) Icons.Default.CheckCircle else if (p.url.isBlank()) Icons.Default.LibraryMusic else Icons.Default.SmartDisplay,
                        "${p.name} · ${p.tracks.size}곡" + if (has) " (이미 있음)" else matchNote(p, listOf(t))
                    ) { vm.copyTo(t, p.id); onDismiss() }
                }
                if (targets.isEmpty()) {
                    Text(
                        "아직 플레이리스트가 없어요. 위에서 새로 만들어 보세요",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                TextButton(onClick = { pickTarget = false }) { Text("뒤로") }
            }
        }
    }
}

// ======================= 이퀄라이저 =======================

@Composable
fun EqualizerSheet(onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("이퀄라이저", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(checked = AudioFx.fxOn, onCheckedChange = { AudioFx.updateOn(it) })
            }
            SwitchRow("기기마다 따로 기억", "지금 기기: ${AudioFx.device} · 이어폰과 스피커를 바꾸면 그 설정으로 돌아와요", AudioFx.perDevice) { AudioFx.updatePerDevice(it) }
            if (!AudioFx.available) {
                Text(
                    "곡을 재생하면 사용할 수 있어요. 일부 기기는 지원하지 않아요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                if (AudioFx.presets.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(onClick = { AudioFx.resetLevels() }, label = { Text("초기화") }, enabled = AudioFx.fxOn)
                        AudioFx.presets.forEachIndexed { i, n ->
                            AssistChip(onClick = { AudioFx.usePreset(i) }, label = { Text(n) }, enabled = AudioFx.fxOn)
                        }
                    }
                }
                AudioFx.levels.forEachIndexed { b, lv ->
                    val hz = AudioFx.freqs.getOrElse(b) { 0 }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (hz >= 1000) "${hz / 1000}kHz" else "${hz}Hz",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(56.dp)
                        )
                        Slider(
                            value = lv.toFloat(),
                            onValueChange = { AudioFx.updateLevel(b, it.roundToInt()) },
                            valueRange = AudioFx.minLevel.toFloat()..AudioFx.maxLevel.toFloat(),
                            enabled = AudioFx.fxOn,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "%+d dB".format(lv / 100),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(52.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("저음 강화", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = AudioFx.bass.toFloat(),
                onValueChange = { AudioFx.updateBass(it.roundToInt()) },
                valueRange = 0f..1000f,
                enabled = AudioFx.fxOn
            )
            Text("음량 키우기", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = AudioFx.boost.toFloat(),
                onValueChange = { AudioFx.updateBoost(it.roundToInt()) },
                valueRange = 0f..1500f,
                enabled = AudioFx.fxOn
            )
            Text(
                "작게 녹음된 곡을 크게 들을 때 써요. 너무 높이면 소리가 깨질 수 있어요",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ======================= 설정 =======================

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
    )
}

/** 접고 펼 수 있는 설정 묶음 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SettingsGroup(
    title: String,
    icon: ImageVector,
    summary: String,
    initiallyOpen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    // 검색이나 기능 안내에서 이 묶음을 골랐으면 펼치고 그 자리로
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(SettingsUi.open) {
        if (SettingsUi.open != title) return@LaunchedEffect
        open = true
        kotlinx.coroutines.delay(380)
        bring.bringIntoView()
        SettingsUi.open = null
    }
    val rot by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "grpArrow")
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(bring).padding(vertical = 4.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(subtle(0.08f))
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = cs.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1)
            }
            Icon(Icons.Default.ExpandMore, if (open) "접기" else "펼치기", Modifier.graphicsLayer { rotationZ = rot }, tint = cs.onSurfaceVariant)
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = open,
            enter = androidx.compose.animation.expandVertically(spring(dampingRatio = 0.85f, stiffness = 320f)) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically(spring(dampingRatio = 0.9f, stiffness = 380f)) + androidx.compose.animation.fadeOut()
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                content = content
            )
        }
    }
}

@Composable
fun SettingsPage(vm: MainViewModel, bottomInset: androidx.compose.ui.unit.Dp, onBack: (() -> Unit)?) {
    val dynamicAvailable = Build.VERSION.SDK_INT >= 31
    val ctxSet = LocalContext.current
    val dynamicOn = vm.dynamicColor && dynamicAvailable
    val glass = LocalGlass.current
    val tick = rememberTick()

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) vm.exportTo(u)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) vm.importFrom(u)
    }

    TabPage("설정", bottomInset, onBack) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // 무엇을 바꾸고 싶은지 쓰면 그 자리로 데려가요
            var find by remember { mutableStateOf("") }
            TextField(
                value = find, onValueChange = { find = it },
                placeholder = { Text("설정과 기능 찾기") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (find.isNotEmpty()) IconButton(onClick = { find = "" }) { Icon(Icons.Default.Close, "지우기") } },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
            )
            if (find.trim().length >= 2) {
                val hits = Features.match(find, 8)
                val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                if (hits.isEmpty()) Text("찾는 게 없어요. 다른 말로 적어 보세요", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
                hits.forEach { f -> FeatureRow(f, { kb?.hide(); find = ""; FeatureNav.open(f.open) }) }
                return@Column
            }
            InsetGroup(Modifier.padding(vertical = 4.dp)) {
                InsetRow(Icons.Default.BarChart, "청취 통계", "많이 들은 곡과 시간", divider = true) { FeatureNav.open("stats") }
                InsetRow(Icons.Default.Apps, "도구 모음", "노래방 화면 · 결산 · 저장 공간 · PC와 맞추기", divider = true) { FeatureNav.open("tools") }
                InsetRow(
                    Icons.Default.AutoAwesome, "모든 기능 둘러보기",
                    "어디에 뭐가 있는지 한눈에 · 기능 ${Features.all.size}개", divider = false
                ) { FeatureNav.open("features") }
            }
            SettingsGroup("화면", Icons.Default.Palette, "테마 · 색 · 글자 크기 · 유리") {
                Text("테마", style = MaterialTheme.typography.titleSmall)
                Segmented(listOf("시스템", "라이트", "다크", "시간 예약"), vm.themeMode, { tick(); vm.updateThemeMode(it) })
                if (vm.themeMode == 3) {
                    HourStepper("다크 모드 시작", vm.nightStart) { vm.updateNight(it, vm.nightEnd) }
                    HourStepper("다크 모드 끝", vm.nightEnd) { vm.updateNight(vm.nightStart, it) }
                }

                Text("강조 색상", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ACCENTS.forEachIndexed { i, (name, color) ->
                        val selected = vm.accent == i
                        val bg: Modifier = if (color == MONO) {
                            Modifier.background(
                                Brush.horizontalGradient(
                                    0f to Color.Black, 0.5f to Color.Black, 0.5f to Color.White, 1f to Color.White
                                )
                            )
                        } else Modifier.background(color)
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .alpha(if (dynamicOn) 0.35f else 1f)
                                .then(bg)
                                .border(
                                    if (selected) 3.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                    CircleShape
                                )
                                .clickable { tick(); vm.updateAccent(i) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) Icon(Icons.Default.Check, name, tint = if (color == MONO) Color.Gray else Color.White)
                        }
                    }
                }
                SwitchRow(
                    "앨범 아트 색 따라가기",
                    "배경과 포인트가 듣는 곡의 앨범 색으로 물들어요. 끄면 깔끔한 흑백이에요",
                    vm.useArtColor, vm::updateArtColor
                )
                if (dynamicAvailable) {
                    SwitchRow("배경화면 색상 사용", "폰 배경화면에서 색을 가져와요 (다른 색 설정보다 우선)", vm.dynamicColor, vm::updateDynamic)
                }
                SwitchRow("리퀴드 글래스", "떠 있는 버튼과 막대를 진짜 유리처럼 보여줘요", vm.glass, vm::updateGlass)
                if (vm.glass) {
                    Segmented(listOf("투명", "색조"), if (vm.glassClear) 0 else 1, { tick(); vm.updateGlassClear(it == 0) })
                    Text(
                        if (vm.glassClear) "뒤가 맑게 비치고 가장자리가 또렷하게 휘어요" else "유리를 더 불투명하게 해서 글자가 잘 읽혀요",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SwitchRow("유리 속 흐르는 빛", "노래가 나오면 재생 버튼과 막대에 커버 색 빛이 흘러요", vm.liveGlow, vm::updateLiveGlow)
                    SwitchRow("기울이면 빛 움직이기", "폰을 기울이면 유리에 비친 빛이 따라 돌아요", vm.glassTilt, vm::updateGlassTilt)
                }
                SwitchRow("스크롤하면 막대 접기", "목록을 내리면 탭이 동그랗게 줄고, 올리면 다시 펴져요", vm.barFold, vm::updateBarFold)
                if (remember { Pip.supported(ctxSet) }) SwitchRow("다른 앱으로 가면 작은 창", "노래가 나오는 동안 앱을 나가면 가사가 보이는 작은 창이 떠요", vm.pipAuto, vm::updatePipAuto)
                Text("글자 크기", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                val scales = listOf(0.9f, 1f, 1.15f, 1.3f)
                Segmented(listOf("작게", "보통", "크게", "아주 크게"), scales.indexOf(vm.fontScale), { tick(); vm.updateFontScale(scales[it]) })
                SwitchRow("진동 반응", "버튼을 누르거나 밀 때 가볍게 진동해요", vm.haptics, vm::updateHaptics)
            }
            SettingsGroup("재생", Icons.Default.PlayCircle, "이어듣기 · 크로스페이드 · 자동 재생", initiallyOpen = false) {
                SwitchRow("이어듣기", "앱을 다시 열면 마지막으로 듣던 곡과 위치부터 이어져요", vm.resumeEnabled, vm::updateResume)
                SwitchRow(
                    "이어폰 연결하면 자동 재생",
                    "유선·블루투스 이어폰을 연결하면 이어서 재생해요 (앱이 켜져 있거나 최근에 재생했을 때)",
                    vm.autoPlayConnect, vm::updateAutoPlayConnect
                )
                SwitchRow(
                    "긴 곡 이어듣기",
                    "10분이 넘는 믹스·라이브 영상은 들은 위치를 기억했다가 다음에 이어서 재생해요",
                    vm.longResume, vm::updateLongResume
                )
                SwitchRow("조용한 구간 건너뛰기", "곡 앞뒤의 빈 시간을 넘겨서 끊김 없이 이어져요", vm.skipSilence, vm::updateSkipSilence)
                SwitchRow("목록마다 듣던 자리 기억", "다른 목록을 듣다 돌아와도 멈춘 곡과 위치부터 이어져요", vm.listSpot, vm::updateListSpot)
                SwitchRow("알아서 물어보기", "앞부분을 자꾸 넘기거나 같은 곳을 되돌려 들으면, 필요한 기능을 한 번 물어봐요", vm.suggestOn, vm::updateSuggest)
                SwitchRow("밤에는 작게", "정한 시간에는 폰 음량을 올려도 정한 크기까지만 나와요", vm.nightVol) { vm.updateNightVol(on = it) }
                if (vm.nightVol) {
                    HourStepper("시작", vm.nightVolFrom) { vm.updateNightVol(from = it) }
                    HourStepper("끝", vm.nightVolTo) { vm.updateNightVol(to = it) }
                    val caps = listOf(20, 30, 40, 50, 60)
                    Text("가장 큰 소리", style = MaterialTheme.typography.titleSmall)
                    Segmented(caps.map { "$it%" }, caps.indexOf(vm.nightVolMax), { tick(); vm.updateNightVol(max = caps[it]) })
                }
                SwitchRow("귀 쉬기 알림", "이어폰으로 한 시간을 이어 들으면 잠깐 쉬라고 알려줘요", vm.earBreak, vm::updateEarBreak)
                Text("크로스페이드 (곡 전환 페이드)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                Text(
                    "곡 끝에서 소리가 서서히 작아지고, 다음 곡은 서서히 커지며 부드럽게 이어져요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val fades = listOf(0, 2000, 4000, 6000, 8000, 12000)
                Segmented(fades.map { if (it == 0) "끄기" else "${it / 1000}초" }, fades.indexOf(vm.fadeMs), { tick(); vm.updateFadeMs(fades[it]) })
                SwitchRow(
                    "음악 아닌 구간 건너뛰기",
                    "뮤직비디오의 인트로 대사, 아웃트로 같은 부분을 SponsorBlock 데이터로 찾아 넘겨요",
                    vm.skipOfftopic, vm::updateSkipOfftopic
                )
                SwitchRow(
                    "비슷한 곡 이어 재생",
                    "대기열이 끝나면 비슷한 음악을 찾아 계속 틀어줘요 (반복이 꺼져 있을 때)",
                    vm.autoplayRelated, vm::updateAutoplayRelated
                )
            }
            SettingsGroup("셔플·추천", Icons.Default.Shuffle, "건너뛴 곡 기억 · 신곡 알림 · 새 곡 확인", initiallyOpen = false) {
                if (Blocked.songs.isNotEmpty() || Blocked.artists.isNotEmpty()) InsetRow(Icons.Default.Block, "다시 안 듣는 곡 ${Blocked.songs.size} · 가수 ${Blocked.artists.size}", "눌러서 다시 듣기로 바꿔요", divider = false) { MoreUi.blocked = true }
                SwitchRow("같은 가수 띄엄띄엄", "셔플할 때 한 가수가 연달아 나오지 않게 섞어요", vm.artistGap, vm::updateArtistGap)
                SwitchRow("신곡 알림", "자주 듣는 가수가 새 노래를 올리면 알려줘요 (하루 두 번 확인)", vm.releaseAlert, vm::updateReleaseAlert)
                SwitchRow(
                    "건너뛴 곡 기억",
                    "자주 넘기는 곡은 셔플에서 덜 나오고, 끝까지 듣는 곡은 더 자주 나와요",
                    vm.smartShuffle, vm::updateSmartShuffle
                )
                SwitchRow(
                    "열 때 새 곡 확인",
                    "앱을 열면 유튜브 플레이리스트에 새로 추가된 곡이 있는지 확인해서 알려줘요",
                    vm.checkUpdates, vm::updateCheckUpdates
                )
            }
            SettingsGroup("가사·제목", Icons.Default.Lyrics, "제목 정리 · 잠금화면 가사", initiallyOpen = false) {
                SwitchRow(
                    "곡 제목 깔끔하게",
                    "[MV], (Official Video), | 뒤 설명 같은 군더더기를 떼고 보여줘요. 곡 정보에선 원래 제목이 보여요",
                    vm.cleanTitles, vm::updateCleanTitles
                )
                SwitchRow(
                    "잠금화면 가사",
                    "지금 부르는 가사 한 줄을 알림으로 띄워요 (잠금화면에서도 보여요)",
                    vm.lockLyrics, vm::updateLockLyrics
                )
            }
            SettingsGroup("데이터·저장", Icons.Default.Storage, "데이터 아끼기 · 오프라인 · 백업", initiallyOpen = false) {
                SwitchRow(
                    "데이터 아끼기",
                    "모바일 데이터에서 저절로 이어지는 곡은 저장된 곡만, 추천·커버도 저절로 받지 않아요. 직접 누른 곡과 찾기는 그대로 돼요",
                    DataGuard.enabled, vm::updateDataSaved
                )
                SwitchRow("신호가 약하면 저장된 곡으로", "와이파이가 약해서 12초 넘게 멈추면 저장된 곡으로 이어가요", vm.weakHop, vm::updateWeakHop)
                SwitchRow("다음 곡 미리 받기", "곡 사이 끊김이 줄고, 인터넷이 끊겨도 다음 곡까지 들을 수 있어요", vm.prefetch, vm::updatePrefetch)
                if (vm.prefetch) {
                    SwitchRow("와이파이에서만 미리 받기", "모바일 데이터를 아껴요", vm.prefetchWifi, vm::updatePrefetchWifi)
                }
                SwitchRow(
                    "데이터 절약 음질",
                    "모바일 데이터일 때만 낮은 음질로 받아요. Wi-Fi에선 그대로 (새로 재생하는 곡부터 적용)",
                    vm.lowQuality, vm::updateLowQuality
                )
                SwitchRow(
                    "좋아요 곡 자동 저장",
                    "좋아요를 누른 곡을 Wi-Fi에서 오프라인으로 받아둬요 (앱을 닫아도 받아요)",
                    vm.autoSaveFav, vm::updateAutoSaveFav
                )
                Text("자동 캐시 크기", style = MaterialTheme.typography.titleSmall)
                val sizes = listOf(512, 1024, 2048, 5120)
                Segmented(
                    sizes.map { if (it >= 1024) "${it / 1024}GB" else "${it}MB" },
                    sizes.indexOf(vm.cacheMb), { tick(); vm.updateCacheMb(sizes[it]) }
                )
                Text(
                    "자동 캐시 ${mb(vm.cacheBytes)} 사용 중 · 한 번 끝까지 들은 곡은 인터넷 없이 재생돼요. 꽉 차면 오래된 곡부터 지워져요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "오프라인 저장 ${mb(vm.pinnedBytes)} 사용 중 · 플레이리스트 ⋯ 메뉴의 '저장'으로 받은 곡은 자동으로 지워지지 않아요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::clearCache) { Text("자동 캐시 비우기") }
                    OutlinedButton(onClick = vm::clearPinned) { Text("저장 곡 모두 삭제") }
                }

                Text(
                    "플레이리스트 목록과 좋아요를 파일로 저장해 두면, 폰을 바꿔도 그대로 가져올 수 있어요 (곡 파일은 포함되지 않아요)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch("ytplaylist_backup.json") }) {
                        Icon(Icons.Default.FileDownload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("내보내기")
                    }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                        Icon(Icons.Default.FileUpload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("가져오기")
                    }
                }
            }
            SettingsGroup("음악 알람", Icons.Default.Alarm, "정한 시간에 음악으로 깨우기", initiallyOpen = false) {
                SwitchRow(
                    "음악으로 깨우기",
                    if (vm.alarmOn) "다음 알람: ${vm.alarmLabel()} · 소리가 40초에 걸쳐 서서히 커져요" else "매일 정한 시간에 플레이리스트를 틀어줘요",
                    vm.alarmOn
                ) { vm.updateAlarm(on = it) }
                if (vm.alarmOn) {
                    HourStepper("시", vm.alarmHour) { vm.updateAlarm(h = it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("분", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.updateAlarm(m = vm.alarmMinute - 5) }) { Icon(Icons.Default.Remove, "5분 빼기") }
                        Text("%02d".format(vm.alarmMinute), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(64.dp))
                        IconButton(onClick = { vm.updateAlarm(m = vm.alarmMinute + 5) }) { Icon(Icons.Default.Add, "5분 더하기") }
                    }
                    Text("틀어줄 플레이리스트", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        vm.playlists.filter { it.tracks.isNotEmpty() }.forEach { p ->
                            FilterChip(
                                selected = vm.alarmPid == p.id,
                                onClick = { tick(); vm.updateAlarm(pid = p.id) },
                                label = { Text(if (p.id == FAV_ID) "좋아요" else p.name, maxLines = 1) }
                            )
                        }
                    }
                }
            }
            SettingsGroup("앱 정보", Icons.Default.Info, "새 버전 · 연락처 · 기록 지우기", initiallyOpen = false) {
                val ctx = LocalContext.current
                val clipboard = LocalClipboardManager.current
                val version = remember {
                    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
                }
                GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), strong = true) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Playlist $version", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(Ytm.state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val v = vm.newVersion
                        val p = Updater.progress
                        if (p != null) {
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(3.dp))
                            Text("새 버전을 받는 중 ${(p * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        } else if (v != null) {
                            if (v.note.isNotBlank()) Text(v.note, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = vm::installUpdate, modifier = Modifier.fillMaxWidth()) { Text("${v.name} 설치") }
                        } else OutlinedButton(onClick = vm::lookForUpdate, modifier = Modifier.fillMaxWidth()) { Text("새 버전 확인") }
                        Text(
                            "이 앱은 유튜브 공식 API가 아니라 공개 라이브러리(NewPipeExtractor)로 유튜브 정보를 읽어요. " +
                                "그래서 유튜브가 구조를 바꾸면 갑자기 플레이리스트를 못 불러오거나 재생이 안 될 수 있어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "그런 때에도 이미 받아둔 곡(자동 캐시·오프라인 저장), 플레이리스트 목록, 좋아요, 통계는 그대로예요. " +
                                "가사와 음악 아닌 구간 건너뛰기도 유튜브와 별개라 계속 작동해요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "대부분 라이브러리를 최신 버전으로 올린 새 버전을 설치하면 해결돼요. 문제가 생기면 아래로 연락해주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        GlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = { clipboard.setText(AnnotatedString("tropicalgd2158")) }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Contact / discord : tropicalgd2158",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.Default.ContentCopy, "아이디 복사", Modifier.size(18.dp))
                            }
                        }
                        Text(
                            "글꼴: Pretendard © Kil Hyung-jin · SIL Open Font License 1.1",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "누르면 디스코드 아이디가 복사돼요",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                TextButton(onClick = { vm.clearRecent() }) { Text("최근 들은 곡 기록 지우기") }
                TextButton(onClick = { vm.showOnboardingAgain() }) { Text("사용법 안내 다시 보기") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HourStepper(label: String, hour: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange((hour + 23) % 24) }) { Icon(Icons.Default.Remove, "1시간 빼기") }
        Text("%02d:00".format(hour), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(64.dp))
        IconButton(onClick = { onChange((hour + 1) % 24) }) { Icon(Icons.Default.Add, "1시간 더하기") }
    }
}

// ======================= 입력 대화상자 =======================

@Composable
fun AddPlaylistDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit, onCreateEmpty: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("플레이리스트 추가") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("유튜브 플레이리스트 링크") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { clipboard.getText()?.text?.let { text = it } }) {
                            Icon(Icons.Default.ContentPaste, "붙여넣기")
                        }
                    }
                )
                Text(
                    "팁: 유튜브 앱에서 플레이리스트 → 공유 → Playlist를 고르면 바로 추가돼요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
                TextButton(onClick = { onCreateEmpty(); onDismiss() }) { Text("링크 없이 빈 플레이리스트 만들기") }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text); onDismiss() }, enabled = text.isNotBlank()) { Text("추가") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("이름") }) },
        confirmButton = {
            TextButton(onClick = { onConfirm(text); onDismiss() }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}


// ======================= 곡 정보 =======================

private fun countLabel(n: Long): String = when {
    n < 0 -> "-"
    n >= 100_000_000 -> "%.1f억".format(n / 100_000_000.0)
    n >= 10_000 -> "%.1f만".format(n / 10_000.0)
    else -> "%,d".format(n)
}

@Composable
fun TrackInfoSheet(vm: MainViewModel, t: Track, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(t.url) { vm.loadInfo(t.url); vm.loadMakers(t) }
    val (plays, ms) = remember(t.url) { vm.playCountOf(t.url) }
    val info = vm.info
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = t.thumb, contentDescription = null, contentScale = ThumbCrop,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(14.dp))
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(t.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoTile("길이", fmtTime(t.durationSec * 1000), Modifier.weight(1f))
                InfoTile("내가 들은 횟수", "${plays}회", Modifier.weight(1f))
                InfoTile("들은 시간", "${ms / 60_000}분", Modifier.weight(1f))
            }
            // 만든 사람: 누르면 그 사람이 만든 다른 노래
            vm.makers?.takeIf { it.isNotEmpty() }?.let { l ->
                InsetGroup {
                    val rows = l.groupBy { it.name }.entries.toList().take(10)
                    rows.forEachIndexed { i, (who, r) ->
                        InsetRow(Icons.Default.Edit, who, r.joinToString(" · ") { it.role }, divider = i < rows.lastIndex) { vm.search(who, Ytm.Find.SONG); vm.requestSearchSheet(); onDismiss() }
                    }
                }
            }
            when {
                vm.infoError != null -> Text(vm.infoError ?: "", color = MaterialTheme.colorScheme.error)
                info == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoTile("조회수", countLabel(info.views), Modifier.weight(1f))
                        InfoTile("좋아요", countLabel(info.likes), Modifier.weight(1f))
                        InfoTile("올린 날", info.uploaded.ifBlank { "-" }, Modifier.weight(1f))
                    }
                    if (info.uploader.isNotBlank()) Text("채널: ${info.uploader}", style = MaterialTheme.typography.bodyMedium)
                    if (info.category.isNotBlank()) Text("분류: ${info.category}", style = MaterialTheme.typography.bodyMedium)
                    if (info.description.isNotBlank()) {
                        GlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), strong = true) {
                            Text(
                                info.description, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoTile(label: String, value: String, modifier: Modifier) {
    GlassSurface(modifier = modifier, shape = RoundedCornerShape(16.dp), strong = true) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
