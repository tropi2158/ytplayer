@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package com.example.ytplaylist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 도구 모음의 항목 */
enum class Tool(val label: String, val desc: String) {
    KARAOKE("노래방 화면", "화면 가득 큰 가사와 반주"),
    RECAP("나만의 결산", "많이 들은 곡·가수·시간"),
    STORAGE("저장 공간", "캐시·저장한 곡 정리"),
    SYNC("PC와 맞추기", "목록 옮기기 · 이어 듣기 링크")
}

private fun toolIcon(t: Tool) = when (t) {
    Tool.KARAOKE -> Icons.Default.Mic
    Tool.RECAP -> Icons.Default.AutoAwesome
    Tool.STORAGE -> Icons.Default.Storage
    Tool.SYNC -> Icons.Default.Devices
}

// ======================= 도구 모음 =======================

@Composable
fun ToolsPage(bottomInset: androidx.compose.ui.unit.Dp, onBack: () -> Unit, onPick: (Tool) -> Unit) {
    TabPage("도구 모음", bottomInset, onBack) {
        // 듣기 / 기록 / 관리로 나눠 담아요
        listOf(
            "듣기" to listOf(Tool.KARAOKE),
            "기록" to listOf(Tool.RECAP),
            "관리" to listOf(Tool.STORAGE, Tool.SYNC)
        ).forEach { (title, tools) ->
            Text(
                title, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = subtle(0.6f),
                modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 8.dp)
            )
            InsetGroup {
                tools.forEachIndexed { i, t -> InsetRow(toolIcon(t), t.label, t.desc, divider = i < tools.lastIndex) { onPick(t) } }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun ToolSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

// ======================= 결산 카드 =======================

@Composable
fun RecapSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snap = remember { vm.statsSnapshot() }
    val now = Calendar.getInstance()
    val ym = SimpleDateFormat("yyyyMM", Locale.US).format(now.time)
    val y = SimpleDateFormat("yyyy", Locale.US).format(now.time)
    val monthMs = snap.daily.filterKeys { it.startsWith(ym) }.values.sum()
    val yearMs = snap.daily.filterKeys { it.startsWith(y) }.values.sum()
    val top = snap.tracks.sortedByDescending { it.count }.filter { it.count > 0 }.take(5)
    val artists = snap.tracks.groupBy { TitleClean.artist(it.artist).ifBlank { "알 수 없음" } }
        .mapValues { (_, v) -> v.sumOf { it.ms } }.entries.sortedByDescending { it.value }.take(3)
    val peak = snap.hourly.withIndex().maxByOrNull { it.value }?.index ?: 21
    val peakLabel = when (peak) { in 5..10 -> "아침형 리스너"; in 11..16 -> "낮의 리스너"; in 17..21 -> "저녁의 리스너"; else -> "밤의 리스너" }
    val l0 = rememberGraphicsLayer(); val l1 = rememberGraphicsLayer(); val l2 = rememberGraphicsLayer(); val l3 = rememberGraphicsLayer()
    val layers = listOf(l0, l1, l2, l3)
    val pager = rememberPagerState { 4 }
    val bgArt = top.firstOrNull()?.thumb
    ToolSheet("나만의 결산", onDismiss) {
        Text("넘겨 보고, 마음에 드는 카드를 저장하거나 공유해요", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalPager(state = pager, contentPadding = PaddingValues(horizontal = 12.dp), pageSpacing = 12.dp) { page ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ShareCardFrame(layers[page]) {
                    AsyncImage(model = bgArt, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.matchParentSize().blur(40.dp))
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.75f)))))
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Text("Playlist 결산 · ${now.get(Calendar.MONTH) + 1}월", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        when (page) {
                            0 -> Column {
                                Text("이번 달", color = Color.White.copy(alpha = 0.8f))
                                Text("${monthMs / 60_000}분", color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.ExtraBold)
                                Text("올해는 ${yearMs / 3_600_000}시간 ${(yearMs / 60_000) % 60}분 들었어요", color = Color.White.copy(alpha = 0.8f))
                            }
                            1 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("가장 많이 들은 곡", color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                                top.forEachIndexed { i, t ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("${i + 1}", color = AlbumAccent.color, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(22.dp))
                                        AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)))
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(TitleClean.title(t.title, t.artist), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                            Text("${t.count}회", color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                if (top.isEmpty()) Text("아직 기록이 부족해요", color = Color.White.copy(alpha = 0.7f))
                            }
                            2 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("가장 많이 들은 가수", color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                                artists.forEachIndexed { i, (a, ms) ->
                                    Column {
                                        Text("${i + 1}. $a", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${ms / 60_000}분", color = Color.White.copy(alpha = 0.6f))
                                    }
                                }
                            }
                            else -> Column {
                                Text("나는", color = Color.White.copy(alpha = 0.8f))
                                Text(peakLabel, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 46.sp)
                                Text("주로 ${peak}시쯤 음악을 들어요", color = Color.White.copy(alpha = 0.8f))
                            }
                        }
                        Text("Playlist", color = Color.White.copy(alpha = 0.5f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CardActions(scope, layers[pager.currentPage], ctx, "recap_${pager.currentPage}_${System.currentTimeMillis()}") {}
        }
    }
}

// ======================= 저장 공간 =======================

@Composable
fun StorageSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pinnedAll by remember { mutableStateOf<List<Track>?>(null) }
    var stale by remember { mutableStateOf<List<Track>>(emptyList()) }
    suspend fun scan() {
        val lib = vm.playlists.flatMap { it.tracks }.distinctBy { it.url }
        val snap = vm.statsSnapshot()
        val last = snap.tracks.associate { it.url to it.last }
        val now = System.currentTimeMillis()
        val pinned = withContext(Dispatchers.Default) {
            val c = CacheProvider.getPinned(ctx)
            lib.filter { CacheProvider.isFullyCached(c, it.url) }
        }
        pinnedAll = pinned
        stale = pinned.filter { now - (last[it.url] ?: 0L) > 60L * 86_400_000L }
        vm.refreshCacheInfo()
    }
    LaunchedEffect(Unit) { scan() }
    fun mb(b: Long) = "%.0fMB".format(b / 1_048_576.0)
    ToolSheet("저장 공간", onDismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StorageTile("자동 캐시", mb(vm.cacheBytes), Modifier.weight(1f))
            StorageTile("오프라인 저장", mb(vm.pinnedBytes), Modifier.weight(1f))
        }
        Text("자동 캐시는 들은 곡이 저절로 쌓이는 공간이에요. 비워도 다시 들으면 또 쌓여요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { vm.clearCache(); scope.launch { delay(500); scan() } }, modifier = Modifier.fillMaxWidth()) { Text("자동 캐시 비우기") }
        HorizontalDivider(color = subtle(0.08f))
        if (Stems.ready.isNotEmpty() || Stems.modelBytes(ctx) > 0) {
            var models by remember { mutableLongStateOf(Stems.modelBytes(ctx)) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StorageTile("AI 반주 ${Stems.ready.size}곡", mb(Stems.bytes), Modifier.weight(1f))
                StorageTile("AI 모델", mb(models), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { onDismiss(); SoundUi.open = "list" }, enabled = Stems.ready.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("골라서 지우기") }
                OutlinedButton(onClick = { Stems.removeModels(ctx); models = Stems.modelBytes(ctx) }, enabled = models > 0 && Stems.working == null, modifier = Modifier.weight(1f)) { Text("AI 모델 지우기") }
            }
            HorizontalDivider(color = subtle(0.08f))
        }
        val p = pinnedAll
        if (p == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Text("오프라인 저장한 곡 ${p.size}개", fontWeight = FontWeight.SemiBold)
            vm.playlists.filter { pl -> pl.tracks.any { t -> p.any { it.url == t.url } } }.forEach { pl ->
                val n = pl.tracks.count { t -> p.any { it.url == t.url } }
                Text("· ${if (pl.id == FAV_ID) "좋아요" else pl.name}: ${n}/${pl.tracks.size}곡", style = MaterialTheme.typography.bodyMedium)
            }
            if (stale.isNotEmpty()) {
                Text("두 달 넘게 안 들은 저장 곡 ${stale.size}개", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(stale.take(30), key = { it.url }) { t ->
                        AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                    }
                }
                Button(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { CacheProvider.removePinned(ctx, stale.map { it.url }) }
                        android.widget.Toast.makeText(ctx, "${stale.size}곡을 지웠어요", android.widget.Toast.LENGTH_SHORT).show()
                        scan()
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("안 들은 저장 곡 지우기") }
            }
        }
    }
}

@Composable
private fun StorageTile(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(subtle(0.06f)).padding(14.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

// ======================= PC와 맞추기 =======================

@Composable
fun SyncSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) vm.exportTo(u) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.importFrom(u) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ToolSheet("PC와 맞추기", onDismiss) {
        Text("플레이리스트 옮기기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("파일 하나로 폰과 PC의 목록·좋아요·직접 넣은 곡을 맞춰요. PC 버전 설정의 '가져오기/내보내기'와 같은 파일을 써요. 가져오면 기존 목록은 그대로 두고 없는 것만 더해요.", style = MaterialTheme.typography.bodySmall, color = muted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { export.launch("playlist-backup.json") }, modifier = Modifier.weight(1f)) { Text("내보내기") }
            OutlinedButton(onClick = { import.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.weight(1f)) { Text("가져오기") }
        }
        HorizontalDivider(color = subtle(0.08f))
        Text("이어 듣기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("지금 듣는 곡과 위치를 링크로 넘겨요. PC의 '플레이리스트 추가' 칸에 붙여 넣으면 그 위치부터 이어서 재생돼요. 반대로 PC에서 복사한 링크는 아래 '붙여 넣어 열기'로 이어 들어요.", style = MaterialTheme.typography.bodySmall, color = muted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                val link = vm.handoffLink()
                if (link == null) {
                    android.widget.Toast.makeText(ctx, "재생 중인 곡이 없어요", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("이어 듣기", link))
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "이어 듣기 링크").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }, modifier = Modifier.weight(1f)) { Text("링크 보내기") }
            OutlinedButton(onClick = {
                val t = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString()
                if (t.isNullOrBlank()) android.widget.Toast.makeText(ctx, "복사한 링크가 없어요", android.widget.Toast.LENGTH_SHORT).show()
                else { vm.handleSharedText(t); onDismiss() }
            }, modifier = Modifier.weight(1f)) { Text("붙여 넣어 열기") }
        }
    }
}
