package com.example.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 기능 사전 (PC): 모든 기능을 이름·설명·위치·찾을 말과 함께 한 곳에.
 * 검색 패널(기능도 함께 찾기)과 설정의 '모든 기능 둘러보기'가 같이 써요.
 */
data class Feature(
    val group: String,
    val name: String,
    val desc: String,
    val where: String,
    val keys: String = "",
    val open: String? = null
)

object Features {
    val groups = listOf("재생", "단축키", "재생 화면", "소리", "목록·검색", "자동으로", "화면·설정")

    val all = listOf(
        Feature("재생", "대기열", "다음에 나올 곡 보기·순서 바꾸기", "아래 재생 막대 → 대기열", "다음 곡 순서 큐", "queue"),
        Feature("재생", "섞어 듣기", "여러 플레이리스트를 골라 한꺼번에 섞어 재생", "홈 → 섞어 듣기", "믹스 셔플 여러 목록", "mix"),
        Feature("재생", "수면 타이머", "정해진 시간 뒤에 멈춰요", "재생 막대 → 더보기", "잠 자기 끄기 타이머", "player"),
        Feature("재생", "구간 반복", "A·B 지점을 찍어 그 부분만 반복", "재생 막대 → 더보기", "AB 반복 루프 연습", "player"),
        Feature("재생", "곡 메뉴", "곡을 오른쪽 클릭하면 좋아요·담기·다음에 재생", "곡 줄 오른쪽 클릭", "우클릭 담기 좋아요"),
        Feature("단축키", "재생 / 일시정지", "스페이스", "어디서나", "스페이스 키보드"),
        Feature("단축키", "5초 앞으로·뒤로", "← →", "어디서나", "방향키 건너뛰기 키보드"),
        Feature("단축키", "다음 곡·이전 곡", "Ctrl + ← →", "어디서나", "다음 이전 키보드"),
        Feature("단축키", "볼륨", "↑ ↓ · 음소거 M", "어디서나", "소리 크기 음소거 키보드"),
        Feature("단축키", "섞기·반복", "S 섞기 · R 반복", "어디서나", "셔플 반복 키보드"),
        Feature("단축키", "찾기", "Ctrl + F", "어디서나", "검색 키보드", "search"),
        Feature("단축키", "재생 화면 열기·닫기", "L 열기 · Esc 닫기", "어디서나", "가사 전체 키보드", "player"),
        Feature("재생 화면", "가사", "곡에 맞춰 흐르는 가사", "재생 화면", "노래 가사", "player"),
        Feature("재생 화면", "비주얼라이저", "소리에 맞춰 움직이는 파동", "재생 화면", "시각화 파동", "player"),
        Feature("소리", "이퀄라이저", "음역대별 소리 조절", "재생 막대 → 더보기", "EQ 저음 음질", "eq"),
        Feature("소리", "목소리 끄기", "노래방처럼 반주만. '바로'는 몇 초, AI는 더 깨끗해요", "재생 막대 → 더보기", "노래방 반주 AI MR 보컬 제거", "vocal"),
        Feature("소리", "AI 반주 저절로 만들기", "듣는 곡과 다음 곡을 미리 만들어 둬요", "재생 막대 → 더보기 → 목소리 끄기", "자동 반주 노래방 AI", "vocal"),
        Feature("소리", "재생 속도", "빠르게·느리게 듣기", "재생 막대 → 더보기", "배속 속도", "player"),
        Feature("소리", "곡 전환 페이드", "곡이 바뀔 때 부드럽게 겹치기", "설정 → 재생", "크로스페이드 전환", "settings"),
        Feature("목록·검색", "유튜브에서 찾기", "노래·가수·앨범·뮤비로 나눠 찾기", "Ctrl + F", "검색 찾기", "search"),
        Feature("목록·검색", "나를 위한 곡·차트", "들은 기록으로 고른 곡, 인기 차트, 새 앨범", "홈에서 아래로", "추천 차트 인기 신곡 앨범"),
        Feature("목록·검색", "나만의 믹스·장르", "자주 듣는 가수의 믹스와 장르별 목록", "홈에서 아래로", "믹스 장르 분위기 추천"),
        Feature("목록·검색", "음원 버전으로 바꾸기", "뮤비로 담긴 곡을 정식 음원으로", "플레이리스트 오른쪽 클릭", "음원 뮤비 원곡 바꾸기"),
        Feature("목록·검색", "사라진 곡 찾기", "유튜브에서 지워진 곡을 대신할 곡", "플레이리스트 오른쪽 클릭", "삭제 비공개 사라진"),
        Feature("목록·검색", "청취 통계", "많이 들은 곡과 시간", "통계", "통계 기록 순위", "stats"),
        Feature("목록·검색", "폰과 백업 맞추기", "폰 앱과 같은 백업 파일로 목록 옮기기", "설정 → 백업", "백업 내보내기 가져오기 폰 동기화", "settings"),
        Feature("자동으로", "비슷한 곡 이어 재생", "목록이 끝나면 비슷한 곡을 계속", "설정 → 재생", "자동재생 추천 라디오", "settings"),
        Feature("자동으로", "이어 듣기", "앱을 다시 열면 듣던 곳부터", "설정 → 재생", "이어듣기 재개", "settings"),
        Feature("자동으로", "긴 곡 이어 듣기", "긴 곡은 멈춘 곳을 기억해요", "설정 → 재생", "긴 곡 위치 기억", "settings"),
        Feature("자동으로", "다음 곡 미리 받기", "끊기지 않게 다음 곡을 미리 받아 둬요", "설정 → 재생", "미리 받기 버퍼", "settings"),
        Feature("자동으로", "음악 알람", "정한 시간에 플레이리스트 재생", "설정 → 음악 알람", "알람 기상 아침", "settings"),
        Feature("화면·설정", "테마·강조 색상", "밝게·어둡게, 포인트 색 바꾸기", "설정 → 화면", "다크 라이트 색상 테마", "settings"),
        Feature("화면·설정", "곡 제목 깔끔하게", "제목의 [MV] 같은 군더더기 정리", "설정 → 화면", "제목 정리", "settings"),
        Feature("화면·설정", "창을 닫으면 트레이로", "닫아도 계속 재생", "설정 → 화면", "트레이 백그라운드", "settings"),
        Feature("화면·설정", "저장 공간", "자동 캐시 크기·비우기", "설정 → 저장 공간", "용량 캐시 삭제", "settings")
    )

    fun match(q: String, limit: Int = 4): List<Feature> {
        val t = q.trim().lowercase()
        if (t.length < 2) return emptyList()
        fun score(f: Feature): Int = when {
            f.name.lowercase().contains(t) -> 3
            f.keys.lowercase().split(' ').any { it.isNotEmpty() && (it.contains(t) || t.contains(it)) } -> 2
            f.desc.lowercase().contains(t) -> 1
            else -> 0
        }
        return all.map { it to score(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.take(limit).map { it.first }
    }
}

/** 기능 열기 (패널 바꾸기·재생 화면 열기). mix 는 Main.kt 가 FeatureNav 로 받아요 */
object FeatureNav {
    var mixRequest by mutableStateOf(0)
    fun open(state: AppState, key: String?) {
        when (key) {
            null -> {}
            "settings" -> state.panel = Panel.SETTINGS
            "stats" -> state.panel = Panel.STATS
            "search" -> state.panel = Panel.SEARCH
            "queue" -> state.panel = Panel.QUEUE
            "eq" -> state.panel = Panel.EQ
            "vocal" -> state.panel = Panel.VOCAL
            "features" -> state.panel = Panel.FEATURES
            "player" -> { state.panel = Panel.NONE; state.expandRequest++ }
            "mix" -> { state.panel = Panel.NONE; mixRequest++ }
        }
    }
}

@Composable
fun FeatureRow(f: Feature, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(f.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            Text(f.where, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        }
        if (f.open != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
    }
}

@Composable
fun ColumnScope.FeaturesBody(state: AppState) {
    var q by remember { mutableStateOf("") }
    OutlinedTextField(
        value = q,
        onValueChange = { q = it },
        placeholder = { Text("하고 싶은 걸 적어 보세요 (예: 타이머, 단축키)") },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(6.dp))
    val list = if (q.isBlank()) null else Features.match(q, 30)
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (list != null) {
            if (list.isEmpty()) item { Text("찾는 기능이 없어요. 다른 말로 적어 보세요", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(list, key = { "q" + it.name }) { f -> FeatureRow(f, { FeatureNav.open(state, f.open) }) }
        } else {
            Features.groups.forEach { g ->
                item(key = "g$g") {
                    Text(g, Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(Features.all.filter { it.group == g }, key = { it.group + it.name }) { f -> FeatureRow(f, { FeatureNav.open(state, f.open) }) }
            }
        }
    }
}

/** 설정 맨 위에 두는 '모든 기능 둘러보기' 줄 */
@Composable
fun AllFeaturesEntry(state: AppState) {
    FeatureRow(
        Feature("", "모든 기능 둘러보기", "어디에 뭐가 있는지 한눈에 · 단축키 · 이름으로 찾기", "기능 ${Features.all.size}개", open = "features"),
        { FeatureNav.open(state, "features") },
        Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
    )
}
