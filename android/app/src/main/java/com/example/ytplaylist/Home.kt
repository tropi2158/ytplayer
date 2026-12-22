@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)

package com.example.ytplaylist

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.random.Random

// ======================= 화면 전환용 공유 요소 =======================

/** 홈의 카드 커버가 플레이리스트 화면의 큰 커버로 이어지며 커지는 스프링 */
val SharedSpring = BoundsTransform { _, _ ->
    spring(dampingRatio = 0.78f, stiffness = 260f, visibilityThreshold = Rect.VisibilityThreshold)
}

@Composable
fun Modifier.sharedEl(key: String, s: SharedTransitionScope?, a: AnimatedVisibilityScope?): Modifier {
    if (s == null || a == null) return this
    return with(s) { this@sharedEl.sharedElement(rememberSharedContentState(key), a, boundsTransform = SharedSpring) }
}

@Composable
fun Modifier.sharedBox(key: String, s: SharedTransitionScope?, a: AnimatedVisibilityScope?): Modifier {
    if (s == null || a == null) return this
    return with(s) { this@sharedBox.sharedBounds(rememberSharedContentState(key), a, boundsTransform = SharedSpring) }
}

/** 화면에 들어올 때 아래에서 스프링으로 떠오르기 */
fun Modifier.riseIn(a: AnimatedVisibilityScope?, delay: Int = 0, divisor: Int = 5): Modifier {
    if (a == null) return this
    return with(a) {
        this@riseIn.animateEnterExit(
            // 순서대로(delay) 아래에서 통통 튀어 오르며 나타나요
            enter = slideInVertically(tween(560, delayMillis = delay, easing = Motion.Overshoot)) { it / divisor } +
                fadeIn(tween(280, delayMillis = delay)) +
                androidx.compose.animation.scaleIn(tween(560, delayMillis = delay, easing = Motion.Overshoot), initialScale = 0.9f),
            exit = fadeOut(tween(140))
        )
    }
}

// ======================= 커버 =======================

/** 플레이리스트 커버: 곡이 4개 이상이면 2x2 콜라주, 아니면 첫 곡 썸네일 */
@Composable
fun PlaylistCover(p: Playlist, modifier: Modifier, corner: Dp = 18.dp) {
    val shape = RoundedCornerShape(corner)
    val cs = MaterialTheme.colorScheme
    Box(modifier.clip(shape).background(cs.surfaceVariant)) {
        when {
            p.cover.startsWith("emoji:") -> {
                val parts = p.cover.split(":")
                val bg = runCatching { Color(android.graphics.Color.parseColor(parts.getOrNull(2) ?: "#7A3CF0")) }.getOrDefault(Color(0xFF7A3CF0))
                BoxWithConstraints(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(bg, bg.copy(alpha = 0.7f)))), contentAlignment = Alignment.Center) {
                    Text(parts.getOrNull(1) ?: "🎵", fontSize = (minOf(maxWidth, maxHeight).value * 0.42f).sp)
                }
            }
            p.cover.startsWith("img:") -> AsyncImage(
                model = java.io.File(p.cover.removePrefix("img:")), contentDescription = null,
                contentScale = ThumbCrop, modifier = Modifier.fillMaxSize()
            )
            p.id == FAV_ID -> FavCover(p)
            isAutoId(p.id) -> AutoCover(p)

            p.tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.LibraryMusic, null, Modifier.fillMaxSize(0.35f), tint = cs.onSurfaceVariant)
            }

            p.tracks.size >= 4 -> Column(Modifier.fillMaxSize()) {
                for (r in 0 until 2) {
                    Row(Modifier.weight(1f)) {
                        for (c in 0 until 2) {
                            AsyncImage(
                                model = p.tracks[r * 2 + c].thumb, contentDescription = null,
                                contentScale = ThumbCrop,
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }
                }
            }

            else -> AsyncImage(
                model = p.tracks.first().thumb, contentDescription = null,
                contentScale = ThumbCrop, modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * 좋아요 커버: 가장 최근에 좋아요한 곡의 아트를 흐리게 깔고, 가운데에 빛나는 하트.
 * 곡이 없을 땐 은은한 장밋빛 그라데이션.
 */
@Composable
private fun FavCover(p: Playlist) {
    // 맑은 장밋빛 → 보랏빛 그라데이션 + 흰 하트 (아트를 섞지 않아 탁해지지 않게)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFFFF5F80), Color(0xFFC93A72), Color(0xFF5B2FA8)))
        ),
        contentAlignment = Alignment.Center
    ) {
        val side = minOf(maxWidth, maxHeight)
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                    radius = with(androidx.compose.ui.platform.LocalDensity.current) { (side * 0.6f).toPx() }
                )
            )
        )
        Icon(Icons.Default.Favorite, null, Modifier.size(side * 0.34f), tint = Color.White)
    }
}

/** 자동 플레이리스트 커버: 맨 앞 곡의 아트를 종류별 색으로 물들이고, 왼쪽 아래에 작은 기호 */
@Composable
private fun AutoCover(p: Playlist) {
    val (tone, icon) = when (p.id) {
        AUTO_TOP -> Color(0xFFE8553F) to Icons.Default.Whatshot
        AUTO_NEW -> Color(0xFF1FA37A) to Icons.Default.AutoAwesome
        AUTO_RECENT -> Color(0xFF4C63D2) to Icons.Default.History
        else -> Color(0xFF55647A) to Icons.Default.Bedtime
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(tone)) {
        val side = minOf(maxWidth, maxHeight)
        AsyncImage(
            model = p.tracks.firstOrNull()?.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.fillMaxSize(),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) })
        )
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tone.copy(alpha = 0.50f), androidx.compose.ui.graphics.lerp(tone, Color.Black, 0.45f).copy(alpha = 0.92f)))))
        Icon(icon, null, Modifier.align(Alignment.BottomStart).padding(side * 0.09f).size(side * 0.2f), tint = Color.White)
    }
}

// ======================= 홈 화면 =======================

fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..10 -> "좋은 아침이에요"
    in 11..16 -> "좋은 오후예요"
    in 17..21 -> "좋은 저녁이에요"
    else -> "늦은 밤이네요"
}

// ======================= 플레이리스트 길게 누르기 메뉴 =======================

@Composable
fun PlaylistMenuSheet(
    vm: MainViewModel,
    pid: String,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onTag: () -> Unit
) {
    val p = vm.playlists.firstOrNull { it.id == pid } ?: run { onDismiss(); return }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val downloading = PinnedDownloader.progress.containsKey(pid)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                PlaylistCover(p, Modifier.size(56.dp), 12.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(if (p.id == FAV_ID) "좋아요" else p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.tracks.size}곡", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider()
            SheetRow(Icons.Default.PlaylistPlay, "열기") { onOpen(); onDismiss() }
            if (p.tracks.isNotEmpty()) {
                SheetRow(Icons.Default.PlayArrow, "바로 재생") { vm.playAllIn(p.id); onDismiss() }
                SheetRow(Icons.Default.Shuffle, "셔플 재생") { vm.shuffleIn(p.id); onDismiss() }
            }
            if (p.id != FAV_ID) SheetRow(Icons.Default.VerticalAlignTop, "맨 앞으로 옮기기") { vm.movePlaylistToFront(p.id); onDismiss() }
            SheetRow(Icons.Default.Image, "커버 바꾸기") { ListUi.coverFor = p.id; onDismiss() }
            if (p.tracks.isNotEmpty()) SheetRow(Icons.Default.QrCode2, "공유하기 (링크·QR)") { ListUi.shareFor = p.id; onDismiss() }
            if (p.url.isNotBlank()) SheetRow(Icons.Default.Refresh, "새로고침") { vm.refreshPlaylist(p.id); onDismiss() }
            val dup = remember(p.tracks) { vm.duplicateCount(p.id) }
            if (dup > 0) SheetRow(Icons.Default.CleaningServices, "중복 곡 정리 (${dup}곡)") { vm.removeDuplicates(p.id); onDismiss() }
            if (p.tracks.isNotEmpty()) {
                if (downloading) SheetRow(Icons.Default.Close, "오프라인 저장 멈추기") { vm.cancelOffline(p.id); onDismiss() }
                else SheetRow(Icons.Default.Download, "오프라인에 저장") { vm.startOffline(p.id); onDismiss() }
            }
            if (p.id != FAV_ID) {
                SheetRow(Icons.Default.Label, if (p.tag.isBlank()) "태그 정하기" else "태그 바꾸기 (#${p.tag})") { onTag(); onDismiss() }
                SheetRow(Icons.Default.Edit, "이름 바꾸기") { onRename(); onDismiss() }
                SheetRow(Icons.Default.Delete, "삭제") { onDelete(); onDismiss() }
            }
        }
    }
}

@Composable
fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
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
