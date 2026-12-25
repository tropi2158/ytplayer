package com.example.playlist

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ytplaylist.Ytm

internal typealias TrackMenu = (Track, String, Int) -> List<ContextMenuItem>

@Composable
internal fun ColumnScope.SearchBody(state: AppState, trackMenu: TrackMenu) {
    val music = state.music
    var text by remember { mutableStateOf(music.query) }
    LaunchedEffect(music.query) { if (music.query.isNotEmpty()) text = music.query }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; music.suggest(it) },
        placeholder = { Text("곡 제목이나 가수 이름 (Enter)") },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { music.search(text) }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus)
    )
    Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (Ytm.Find.values().toList() + listOf<Ytm.Find?>(null)).forEach { f ->
            FilterChip(selected = music.find == f, onClick = { music.findAs(f) }, label = { Text(f?.label ?: "전체") })
        }
    }
    Spacer(Modifier.height(4.dp))
    // 기능도 함께 찾기 ("타이머", "단축키"처럼 적으면 앱 기능이 위에 떠요)
    val feats = remember(text) { Features.match(text, 3) }
    feats.forEach { f -> FeatureRow(f, { FeatureNav.open(state, f.open) }) }
    val page = music.pages.lastOrNull()
    val error = music.error
    when {
        music.suggestions.isNotEmpty() -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(music.suggestions) { q ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { text = q; music.search(q) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(10.dp))
                    Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        music.searching -> SkeletonList(Modifier.weight(1f))
        error != null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(error, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        page != null -> PageBody(state, page, trackMenu)
        else -> {
            val songs = music.items.mapNotNull { it.track }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                itemsIndexed(music.items, key = { i, it -> "$i${it.id}" }) { _, item ->
                    val t = item.track
                    if (t == null) ItemRow(item) { music.open(item) }
                    else SongRow(state, t, songs, songs.indexOf(t), trackMenu)
                }
            }
        }
    }
}

@Composable
internal fun SongRow(state: AppState, t: Track, list: List<Track>, i: Int, trackMenu: TrackMenu) {
    val isCurrent = state.playingPid == SEARCH_PID && t.url == state.playingUrl
    TrackRow(
        number = i + 1, t = t, selected = isCurrent, playing = isCurrent && state.engine.isPlaying,
        saved = false, favorite = state.isFavorite(t.url), isNew = false,
        onClick = { state.playList(list, SEARCH_PID, i) },
        onPlayNext = { state.playNext(t, SEARCH_PID) },
        onQueue = { state.addToQueue(t, SEARCH_PID) },
        onFav = { state.toggleFavorite(t) },
        menu = { trackMenu(t, SEARCH_PID, i) }
    )
}

/** 가수·앨범·목록 한 줄 */
@Composable
private fun ItemRow(item: Ytm.Item, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumb(item.art, Modifier.size(48.dp).clip(if (item.kind == Ytm.Kind.ARTIST) CircleShape else RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.sub.isNotBlank()) Text(item.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ColumnScope.PageBody(state: AppState, page: Ytm.Page, trackMenu: TrackMenu) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { state.music.back() }) { Icon(Icons.Default.ArrowBack, "뒤로") }
        Column(Modifier.weight(1f)) {
            Text(page.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (page.sub.isNotBlank()) Text(page.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (page.tracks.isNotEmpty()) TextButton(onClick = { state.playList(page.tracks, SEARCH_PID, 0) }) { Text("모두 재생") }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        itemsIndexed(page.tracks, key = { i, t -> "t$i${t.url}" }) { i, t -> SongRow(state, t, page.tracks, i, trackMenu) }
        page.shelves.forEach { shelf ->
            item { Text(shelf.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) }
            val songs = shelf.items.mapNotNull { it.track }
            items(shelf.items) { item ->
                val t = item.track
                if (t == null) ItemRow(item) { state.music.open(item) }
                else SongRow(state, t, songs, songs.indexOf(t), trackMenu)
            }
        }
    }
}

@Composable
fun ColumnScope.SwapBody(state: AppState) {
    val music = state.music
    val running = music.swapDone < music.swapAll
    Text(
        when {
            running -> "찾는 중이에요… ${music.swapDone}/${music.swapAll}"
            music.swaps.isEmpty() -> if (music.swapGone) "사라진 곡이 없어요" else "바꿀 영상 곡이 없어요"
            else -> "바꿀 곡에 체크하세요. 확실한 것은 미리 체크했어요"
        },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(6.dp))
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        items(music.swaps) { s ->
            val new = s.new ?: s.hits.firstOrNull()
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = s.on && s.new != null, onCheckedChange = { v -> s.on = v; if (v && s.new == null) s.new = s.hits.firstOrNull() }, enabled = s.hits.isNotEmpty())
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(s.old.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (new == null) Text("음원을 찾지 못했어요", style = MaterialTheme.typography.bodyMedium)
                    else {
                        Text(new.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(new.artist + if (new.durationSec > 0) " · ${fmtTime(new.durationSec * 1000)}" else "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (new != null) IconButton(onClick = { state.playList(listOf(new), SEARCH_PID, 0) }) { Icon(Icons.Default.PlayArrow, "들어 보기") }
                if (s.hits.size > 1) TextButton(onClick = { s.new = s.hits[(s.hits.indexOf(new) + 1) % s.hits.size] }) { Text("다른 후보") }
            }
        }
    }
    val n = music.swaps.count { it.on && it.new != null }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = { music.closeSwap() }) { Text("닫기") }
        TextButton(onClick = { music.applySwap() }, enabled = n > 0) { Text("${n}곡 바꾸기") }
    }
}
