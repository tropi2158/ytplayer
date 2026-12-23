package com.example.ytplaylist

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

// ======================= 끌어서 담기 =======================

/** 곡을 길게 눌러 끄는 동안의 상태. 놓을 곳은 "next" · "queue" · "pl:<목록 id>" */
object DragHub {
    var track by mutableStateOf<Track?>(null)
    var pos by mutableStateOf(Offset.Zero)
    val spots = mutableStateMapOf<String, Rect>()
    var onDrop: (Track, String) -> Unit = { _, _ -> }
    val over: String? get() = if (track == null) null else spots.entries.firstOrNull { it.value.contains(pos) }?.key
}

/** 길게 누르면 메뉴, 길게 누른 채 끌면 담을 곳이 나타나요 */
@Composable
fun Modifier.dragSong(t: Track, onMenu: () -> Unit): Modifier {
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val longTick = rememberLongTick()
    val menu by rememberUpdatedState(onMenu)
    return onGloballyPositioned { at[0] = it }.pointerInput(t.url) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // 움직이거나 떼지 않고 버티면 '길게 누름'
            val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
            } == null
            if (!held) return@awaitEachGesture
            longTick()
            var moved = false
            try {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    c.consume()
                    val p = at[0]?.takeIf { it.isAttached }?.localToRoot(c.position) ?: break
                    if (!moved && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) { moved = true; DragHub.track = t }
                    if (moved) DragHub.pos = p
                    if (!c.pressed) {
                        if (!moved) menu() else DragHub.over?.let { DragHub.onDrop(t, it) }
                        break
                    }
                }
            } finally {
                if (moved) DragHub.track = null
            }
        }
    }
}

/** 끄는 동안 아래에 나타나는 '담을 곳' 줄 + 손가락을 따라다니는 곡 */
@Composable
fun BoxScope.DropShelf(vm: MainViewModel, bottom: androidx.compose.ui.unit.Dp, end: androidx.compose.ui.unit.Dp) {
    val t = DragHub.track
    val last = remember { mutableStateOf<Track?>(null) }
    if (t != null) last.value = t
    val longTick = rememberLongTick()
    val over by remember { derivedStateOf { DragHub.over } }
    LaunchedEffect(over) { if (over != null) longTick() }
    AnimatedVisibility(
        t != null, Modifier.align(Alignment.BottomCenter).padding(end = end).navigationBarsPadding().padding(horizontal = 14.dp).padding(bottom = bottom),
        enter = slideInVertically(spring(0.8f, 380f)) { it } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()
    ) {
        DisposableEffect(Unit) { onDispose { DragHub.spots.keys.filter { it != "side" }.forEach { DragHub.spots.remove(it) } } }
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val n = ((maxWidth - 20.dp) / 92.dp).toInt().coerceIn(3, 9)
            val lists = remember(last.value, vm.playlists) { matchLists(vm.playlists.filter { it.id != FAV_ID }, listOfNotNull(last.value)) }.take(n - 3)
            GlassSurface(shape = RoundedCornerShape(28.dp), strong = true) {
                Row(Modifier.padding(10.dp)) {
                    DropCell("next", "다음에", over) { DropIcon(Icons.Default.SkipNext) }
                    DropCell("queue", "대기열", over) { DropIcon(Icons.Default.QueueMusic) }
                    DropCell("pl:$FAV_ID", "좋아요", over) { DropIcon(Icons.Default.Favorite) }
                    lists.forEach { p -> DropCell("pl:" + p.id, p.shownName(), over) { PlaylistCover(p, Modifier.size(56.dp), 14.dp) } }
                }
            }
        }
    }
    if (t != null) Row(
        Modifier.offset { IntOffset(DragHub.pos.x.roundToInt() - 30.dp.roundToPx(), DragHub.pos.y.roundToInt() - 72.dp.roundToPx()) }
            .widthIn(max = 240.dp).clip(RoundedCornerShape(16.dp)).background(sheetColor()).padding(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
        Text(t.shownTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
    }
}

@Composable
private fun DropIcon(i: ImageVector) = Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(subtle(0.14f)), contentAlignment = Alignment.Center) { Icon(i, null, Modifier.size(26.dp)) }

@Composable
private fun DropCell(id: String, name: String, over: String?, content: @Composable () -> Unit) {
    val k by animateFloatAsState(if (over == id) 1.16f else 1f, spring(0.5f, 500f), label = "drop")
    Column(
        Modifier.width(88.dp).onGloballyPositioned { DragHub.spots[id] = it.boundsInRoot() }.graphicsLayer { scaleX = k; scaleY = k }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        content()
        Text(name, style = MaterialTheme.typography.labelMedium, fontWeight = if (over == id) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 3.dp, end = 3.dp))
    }
}

/** 담으려는 곡과 같은 가수가 많은 목록부터. 나머지는 원래 순서 그대로 */
fun matchLists(lists: List<Playlist>, songs: List<Track>): List<Playlist> {
    val names = songs.map { it.shownArtist.lowercase() }.filter { it.isNotBlank() }.toSet()
    return if (names.isEmpty()) lists else lists.sortedByDescending { sameArtist(it, names) }
}

private fun sameArtist(p: Playlist, names: Set<String>) = p.tracks.count { it.shownArtist.lowercase() in names }

/** "이 가수 3곡" 처럼 왜 위에 있는지 */
fun matchNote(p: Playlist, songs: List<Track>): String {
    val n = sameArtist(p, songs.map { it.shownArtist.lowercase() }.filter { it.isNotBlank() }.toSet())
    return if (n > 0) " · 이 가수 ${n}곡" else ""
}

// ======================= 휴지통 =======================

/** 지운 곡과 목록을 30일 동안 간직해요 */
object Trash {
    /** pid 가 비어 있으면 목록 통째, 아니면 그 목록에서 뺀 곡들 */
    data class Entry(val at: Long, val pid: String, val list: Playlist)

    private const val KEEP = 30 * 86_400_000L
    var items by mutableStateOf<List<Entry>>(emptyList())
        private set

    fun load(p: SharedPreferences) {
        val now = System.currentTimeMillis()
        items = runCatching {
            val a = JSONArray(p.getString("trash", "[]"))
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                Store.parsePlaylists(JSONArray().put(o.getJSONObject("l"))).firstOrNull()?.let { Entry(o.getLong("at"), o.optString("p"), it) }
            }.filter { now - it.at < KEEP }
        }.getOrDefault(emptyList())
    }

    private fun save(p: SharedPreferences, l: List<Entry>) {
        items = l
        p.edit().putString("trash", JSONArray().apply { l.forEach { put(JSONObject().put("at", it.at).put("p", it.pid).put("l", Store.toJson(listOf(it.list)).getJSONObject(0))) } }.toString()).apply()
    }

    fun add(p: SharedPreferences, pid: String, list: Playlist) = save(p, (listOf(Entry(System.currentTimeMillis(), pid, list)) + items).take(100))
    fun remove(p: SharedPreferences, e: Entry) = save(p, items - e)
    fun clear(p: SharedPreferences) = save(p, emptyList())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val now = System.currentTimeMillis()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("휴지통", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (Trash.items.isNotEmpty()) TextButton(onClick = vm::clearTrash) { Text("비우기") }
            }
            if (Trash.items.isEmpty()) EmptyState(Icons.Default.DeleteOutline, "비어 있어요", "지운 곡과 목록은 30일 동안 여기에 있어요")
            else androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 520.dp)) {
                items(Trash.items.size) { i ->
                    val e = Trash.items[i]
                    val whole = e.pid.isEmpty()
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlaylistCover(e.list, Modifier.size(50.dp), 11.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(
                                if (whole) e.list.name else e.list.tracks.first().shownTitle + if (e.list.tracks.size > 1) " 외 ${e.list.tracks.size - 1}곡" else "",
                                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            val left = 30 - ((now - e.at) / 86_400_000L)
                            Text((if (whole) "플레이리스트 · ${e.list.tracks.size}곡" else "'${e.list.name}'에서 뺀 곡") + " · ${left}일 남음", style = MaterialTheme.typography.bodySmall, color = subtle(0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(onClick = { vm.restoreTrash(e) }) { Text("되살리기") }
                    }
                }
            }
        }
    }
}

// ======================= 노래방 화면 =======================

/** 화면 가득 큰 가사. 부르는 만큼 글자가 왼쪽부터 밝아져요 */
@Composable
fun KaraokeScreen(vm: MainViewModel, onExit: () -> Unit) {
    // 들어오면 목소리를 줄이고, 나가면 원래대로
    DisposableEffect(Unit) {
        SoundFx.enterKaraoke()
        onDispose { vm.updatePitch(SoundFx.leaveKaraoke()) }
    }
    val base = remember { SoundFx.pitchSemis }
    val id = videoIdOf(vm.playingUrl).orEmpty()
    // 곡마다 맞춰 둔 키로
    LaunchedEffect(id) { val k = SoundFx.songKey(id) ?: base; if (k != SoundFx.pitchSemis) vm.updatePitch(k) }
    fun key(d: Int) { val k = SoundFx.pitchSemis + d; if (k in -6..6) { vm.updatePitch(k); SoundFx.saveSongKey(id, k) } }
    val ctx = LocalContext.current
    LaunchedEffect(vm.playingUrl) { vm.loadLyrics() }
    val clock = rememberFrameClock(vm.isPlaying)
    val lines = (vm.lyrics as? LyricsState.Synced)?.lines.orEmpty()
    val off = SongPrefs.lyricOffset[vm.playingUrl] ?: 0L
    val slow = rememberSlowClock(vm.isPlaying)
    val at = run { slow.value; vm.positionMs; val p = vm.livePosition() + off; lines.indexOfLast { it.ms <= p } }
    val white = Color.White
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        CoverSpill(vm.nowArt)
        val big = if (maxWidth > 700.dp) 46.sp else 30.sp
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 28.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(TitleClean.title(vm.nowTitle, vm.nowArtist), color = white, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TitleClean.artist(vm.nowArtist), color = white.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
                // 이 곡의 AI 반주: 없으면 여기서 바로 만들기
                val mine = Stems.working?.id == id; val wait = Stems.queue.any { it.id == id }
                val label = when {
                    Stems.ready.containsKey(id) -> "AI 반주"
                    mine -> "AI 반주 ${(Stems.progress * 100).toInt()}%"
                    wait -> "AI 반주 기다리는 중"
                    remember { Stems.blocked(ctx) } != null || id.isEmpty() -> ""
                    else -> "AI 반주 만들기"
                }
                if (label.isNotEmpty()) {
                    val can = label == "AI 반주 만들기"
                    Box(
                        Modifier.heightIn(min = 44.dp).then(if (can) Modifier.springClick {
                            // 데이터에서는 받을지 물어봐야 해서 소리 창으로 보내요
                            if (DataGuard.savedOnly && !(Stems.modelsReady(ctx, false) && DataGuard.isSaved(ctx, vm.playingUrl))) { onExit(); SoundUi.open = "stems" } else vm.splitNow(false)
                        } else Modifier).clip(CircleShape).background(white.copy(alpha = if (can) 0.16f else 0.07f)).padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(label, color = white.copy(alpha = if (can) 1f else 0.7f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
                    Spacer(Modifier.width(10.dp))
                }
                KaraKey(Icons.Default.Close, "나가기", onClick = onExit)
            }
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                if (lines.isEmpty()) Text(if (vm.lyrics is LyricsState.Loading) "가사를 찾고 있어요" else "이 곡은 박자에 맞는 가사가 없어요\n반주만 틀어 드릴게요", color = white.copy(alpha = 0.7f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                else for (d in -1..2) {
                    val l = lines.getOrNull(at + d)
                    val now = d == 0
                    val style = TextStyle(fontSize = if (now) big else big * 0.56f, lineHeight = if (now) big * 1.25f else big * 0.75f, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, fontFamily = Pretendard)
                    if (now && l != null) {
                        clock.value
                        val end = lines.getOrNull(at + 1)?.ms ?: (l.ms + 5000L)
                        // 다음 줄까지 시간이 길면 노래는 먼저 끝나 있으니 6초 안에 다 채워요
                        val f = ((vm.livePosition() + off - l.ms).toFloat() / (end - l.ms).coerceIn(600L, 6000L)).coerceIn(0f, 1f)
                        Text(l.text.ifBlank { "♪" }, style = style.copy(brush = Brush.horizontalGradient(0f to white, f to white, (f + 0.04f).coerceAtMost(1f) to white.copy(alpha = if (f >= 1f) 1f else 0.36f), 1f to white.copy(alpha = if (f >= 1f) 1f else 0.36f))), modifier = Modifier.padding(vertical = 20.dp))
                    } else Text(l?.text.orEmpty(), color = white.copy(alpha = if (d < 0) 0.22f else 0.42f), style = style, modifier = Modifier.padding(vertical = 8.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                KaraKey(Icons.Default.Remove, "키 내리기") { key(-1) }
                Text(if (SoundFx.pitchSemis == 0) "원래 키" else "키 %+d".format(SoundFx.pitchSemis), color = white, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.width(66.dp))
                KaraKey(Icons.Default.Add, "키 올리기") { key(1) }
                Spacer(Modifier.width(6.dp))
                KaraKey(Icons.Default.Replay, "처음부터") { vm.seek(0L) }
                KaraKey(if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "재생", true, vm::togglePlay)
                KaraKey(Icons.Default.SkipNext, "다음 곡", onClick = vm::next)
                Spacer(Modifier.width(6.dp))
                KaraKey(if (SoundFx.karaoke) Icons.Default.MicOff else Icons.Default.Mic, if (SoundFx.karaoke) "가수 목소리 켜기" else "가수 목소리 줄이기", SoundFx.karaoke) { SoundFx.updateKaraoke(!SoundFx.karaoke) }
            }
        }
    }
}

@Composable
private fun KaraKey(icon: ImageVector, name: String, on: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.size(54.dp).springClick(onClick = onClick).clip(CircleShape).background(Color.White.copy(alpha = if (on) 0.92f else 0.14f)), contentAlignment = Alignment.Center
) { Icon(icon, name, Modifier.size(26.dp), tint = if (on) Color.Black else Color.White) }
