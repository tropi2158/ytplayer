package com.example.ytplaylist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

@Composable
private fun Head(title: String, desc: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text(desc, style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f), modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
}

/** 찾은 곡을 보여주고, 고른 것만 바꿔요. 줄을 누르면 다른 후보를 고르거나 직접 찾을 수 있어요 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapSheet(vm: MainViewModel) {
    val busy = vm.swapDone < vm.swapAll
    val n = vm.swaps.count { it.on && it.new != null }
    var open by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = vm::closeSwap, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            if (vm.swapGone) Head("사라진 곡 찾기", "유튜브에서 지워진 곡을 같은 노래로 바꿔요") else Head("음원 버전으로 바꾸기", "확실한 곡만 체크해 뒀어요. 줄을 누르면 다른 후보를 고를 수 있어요")
            if (busy) {
                LinearProgressIndicator(progress = { vm.swapDone / vm.swapAll.coerceAtLeast(1).toFloat() }, modifier = Modifier.fillMaxWidth().height(3.dp))
                Text("찾는 중 ${vm.swapDone}/${vm.swapAll}", style = MaterialTheme.typography.bodySmall, color = subtle(0.6f), modifier = Modifier.padding(vertical = 8.dp))
            } else if (vm.swaps.isEmpty()) EmptyState(Icons.Default.CheckCircle, if (vm.swapGone) "사라진 곡이 없어요" else "바꿀 곡이 없어요", null)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(vm.swaps, key = { it.old.url }) { s ->
                    Column(Modifier.animateItem()) {
                        val t = s.new
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open = if (open == s.old.url) null else s.old.url }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(model = (t ?: s.old).thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(9.dp)).background(subtle(0.08f)))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(if (t != null) "${t.shownTitle} · ${t.shownArtist}" else if (s.hits.isEmpty()) "못 찾았어요 · 눌러서 직접 찾기" else "후보 중에 골라 주세요", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text((if (t != null && !s.sure && !s.on) "맞는지 봐 주세요 · " else "") + s.old.title, style = MaterialTheme.typography.bodySmall, color = subtle(0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (t != null) IconButton(onClick = { s.on = !s.on }) { Icon(if (s.on) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, if (s.on) "바꿔요" else "그대로 둬요", tint = if (s.on) MaterialTheme.colorScheme.onSurface else subtle(0.35f)) }
                        }
                        if (open == s.old.url) Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(18.dp)).background(subtle(0.06f)).padding(8.dp)) {
                            s.hits.forEach { h ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { s.new = h; s.on = true; open = null }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = h.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                        Text(h.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(h.shownArtist, style = MaterialTheme.typography.bodySmall, color = subtle(0.55f), maxLines = 1)
                                    }
                                    Text(fmtTime(h.durationSec * 1000), style = MaterialTheme.typography.bodySmall, color = subtle(0.55f))
                                }
                            }
                            var q by remember(s.old.url) { mutableStateOf(SongMatch.queries(s.old, null).first()) }
                            TextField(
                                value = q, onValueChange = { q = it }, placeholder = { Text("곡명과 가수") }, singleLine = true,
                                trailingIcon = { IconButton(onClick = { if (q.isNotBlank()) vm.searchSwap(s, q) }) { Icon(Icons.Default.Search, "찾기") } },
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (q.isNotBlank()) vm.searchSwap(s, q) }),
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                            )
                        }
                    }
                }
            }
            if (vm.swaps.isNotEmpty()) Button(onClick = vm::applySwap, enabled = n > 0 && !busy, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(if (busy) "다 찾으면 바꿀 수 있어요" else "${n}곡 바꾸기") }
        }
    }
}

/** 다른 앱의 곡 목록을 글로 붙여넣어 옮기기 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var pairs by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    val lines = remember(text, pairs) { SongMatch.lines(text, pairs) }
    val now = vm.importing
    val set: (String) -> Unit = { text = it.take(30_000); pairs = SongMatch.looksPaired(text) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column { Head("다른 앱의 목록 옮기기", "스포티파이나 멜론의 곡 목록을 글로 복사해 붙여넣으면, 하나씩 찾아서 플레이리스트로 만들어요") }
            if (now != null) {
                LinearProgressIndicator(progress = { now.first / now.second.coerceAtLeast(1).toFloat() }, modifier = Modifier.fillMaxWidth().height(3.dp))
                Text("찾는 중 ${now.first}/${now.second} · 닫아도 계속 찾아요", style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            if (vm.importMiss.isNotEmpty()) {
                Text("못 찾은 곡", fontWeight = FontWeight.SemiBold)
                Text(vm.importMiss.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = subtle(0.65f))
                TextButton(onClick = { set(vm.importMiss.joinToString("\n")); vm.importMiss = emptyList() }) { Text("고쳐서 다시 찾기") }
                return@Column
            }
            TextField(value = name, onValueChange = { name = it }, placeholder = { Text("플레이리스트 이름") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            TextField(value = text, onValueChange = set, placeholder = { Text("밤편지 - 아이유\nDynamite - BTS") }, minLines = 6, maxLines = 12, modifier = Modifier.fillMaxWidth())
            if (text.isBlank()) OutlinedButton(onClick = { clip.getText()?.text?.let(set) }, modifier = Modifier.fillMaxWidth()) { Text("복사한 글 붙여넣기") }
            else Segmented(listOf("한 줄에 한 곡", "두 줄에 한 곡"), if (pairs) 1 else 0, { pairs = it == 1 })
            if (lines.isNotEmpty()) Text("예: " + lines.take(2).joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = subtle(0.6f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Button(onClick = { vm.importText(name, lines) }, enabled = lines.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text(if (lines.isEmpty()) "곡 찾기" else "${lines.size}곡 찾기") }
        }
    }
}

/** 긴 영상의 곡 목록 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val at = run { vm.positionMs; vm.chapterAt(vm.livePosition()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 16.dp)) {
            Column(Modifier.padding(horizontal = 6.dp)) { Head("이 영상의 곡 ${vm.chapters.size}", "다음·이전 버튼도 곡 단위로 넘어가요") }
            LazyColumn(state = rememberLazyListState((at - 2).coerceAtLeast(0))) {
                itemsIndexed(vm.chapters) { i, c ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (i == at) subtle(0.1f) else androidx.compose.ui.graphics.Color.Transparent).clickable { vm.seek(c.ms) }.padding(horizontal = 12.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, fontWeight = if (i == at) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (i == at) NowPlayingBars(vm.isPlaying, MaterialTheme.colorScheme.onSurface, Modifier.padding(horizontal = 10.dp).size(16.dp))
                        Text(fmtTime(c.ms), style = MaterialTheme.typography.bodyMedium, color = subtle(0.55f))
                    }
                }
            }
        }
    }
}

/** 지금 나오는 구간 이름 한 줄 (구간이 있는 긴 영상에서만) */
@Composable
fun ChapterLine(vm: MainViewModel, modifier: Modifier = Modifier) {
    if (vm.chapters.size < 3) return
    val at = run { vm.positionMs; vm.chapterAt(vm.livePosition()) }
    Row(modifier.clip(RoundedCornerShape(8.dp)).clickable { MoreUi.chapters = true }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.QueueMusic, "곡 목록", Modifier.size(17.dp), tint = subtle(0.7f))
        Text(vm.chapters.getOrNull(at)?.name ?: "곡 목록", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false))
    }
}

/** 같은 와이파이의 다른 기기로 넘기기 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbySheet(vm: MainViewModel, onDismiss: () -> Unit) {
    DisposableEffect(Unit) { Nearby.look(); onDispose { Nearby.stopLooking() } }
    var waiting by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Head("다른 기기로 넘기기", "듣던 곡과 위치, 대기열까지 그대로 넘어가요")
            if (Nearby.devices.isEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Text("기기를 찾고 있어요. 받을 기기에서도 이 앱을 열고, 같은 와이파이에 연결해 주세요", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 14.dp))
            } else InsetGroup {
                Nearby.devices.forEachIndexed { i, d ->
                    InsetRow(Icons.Default.Tablet, d.name.substringBefore('|'), if (waiting == d.name) "저쪽에서 '이어 듣기'를 눌러 주세요" else null, divider = i < Nearby.devices.lastIndex) {
                        if (waiting == null) { waiting = d.name; vm.sendTo(d) { ok -> waiting = null; if (ok) onDismiss() } }
                    }
                }
            }
        }
    }
}

/** 다른 기기에서 넘어온 곡을 받을지 */
@Composable
fun OfferDialog(vm: MainViewModel) {
    val o = Nearby.offer ?: return
    val t = o.tracks[o.index]
    AlertDialog(
        onDismissRequest = { o.answer(false) },
        title = { Text("여기서 이어 들을까요?") },
        text = { Text("${o.from}에서 '${t.shownTitle}'을(를) 보냈어요") },
        confirmButton = { TextButton(onClick = { vm.takeOffer(o) }) { Text("이어 듣기") } },
        dismissButton = { TextButton(onClick = { o.answer(false) }) { Text("안 듣기") } }
    )
}

/** 플레이리스트 맨 아래의 어울리는 곡 */
@Composable
fun FitRows(vm: MainViewModel, pl: Playlist, onMenu: (Track) -> Unit) {
    LaunchedEffect(pl.id) { vm.loadFits(pl) }
    val l = vm.fits[pl.id].orEmpty()
    val tick = rememberTick()
    if (l.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("이 목록에 어울리는 곡", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.loadFits(pl, true) }) { Text("다른 곡") }
        }
        l.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SongLine(vm, t, Modifier.weight(1f), onMenu = { onMenu(t) }) { vm.startRadio(t, quiet = true) }
                IconButton(onClick = { tick(); vm.takeFit(pl.id, t) }) { Icon(Icons.Default.AddCircleOutline, "이 목록에 담기") }
            }
        }
    }
}
