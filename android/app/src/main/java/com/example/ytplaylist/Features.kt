package com.example.ytplaylist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/**
 * 기능 사전: 앱의 모든 기능을 이름·설명·위치·찾을 말과 함께 한 곳에 모아 둬요.
 * 검색 창(기능도 함께 찾기)과 '모든 기능 둘러보기'가 이 목록 하나를 같이 써요.
 * open = FeatureNav 가 여는 곳 (null 이면 위치 안내만)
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
    val groups = listOf("재생", "재생 화면", "가사", "소리", "목록·검색", "도구", "자동으로", "화면·설정", "밖에서")

    val all = listOf(
        // 재생
        Feature("재생", "대기열", "다음에 나올 곡 보기·순서 바꾸기", "재생 화면 → 대기열 (손잡이를 끌면 순서가 바뀌어요)", "다음 곡 순서 큐", "queue"),
        Feature("재생", "다음에 재생 / 대기열에 추가", "곡을 오른쪽으로 밀면 바로 다음, 왼쪽으로 밀면 맨 뒤에", "곡 줄을 옆으로 밀기", "스와이프 밀기 끼워넣기"),
        Feature("재생", "수면 타이머", "몇 분 뒤나 몇 곡 뒤에 멈춰요. 정해진 시간이나 이 곡이 끝나면 멈춰요", "재생 화면 → 타이머", "잠 자기 끄기 타이머", "player:timer"),
        Feature("재생", "빨리 감기·되감기", "이전·다음 버튼을 길게 누르는 동안 앞뒤로 넘겨요", "재생 화면 → 이전·다음 길게 누르기", "앞으로 뒤로 건너뛰기 초", "player"),
        Feature("재생", "두 번 탭 좋아요", "재생 화면 앨범 아트를 두 번 탭하면 좋아요", "재생 화면 앨범 아트", "하트 좋아요 즐겨찾기", "player"),
        // 재생 화면 ⋯
        Feature("재생 화면", "구간 반복", "마음에 드는 부분만 되풀이해서 듣기", "재생 화면 → 반복 버튼 길게 누르기, 또는 ⋯", "AB 반복 루프 연습", "player"),
        Feature("재생 화면", "여기부터 시작", "긴 전주를 건너뛰도록 곡마다 시작 지점 저장", "재생 화면 ⋯", "전주 인트로 시작 지점", "player"),
        Feature("재생 화면", "가수 페이지", "인기곡·앨범을 보고 구독하기", "재생 화면 → 가수 이름 누르기", "아티스트", "player"),
        Feature("재생 화면", "이 곡 라디오", "지금 곡과 비슷한 곡을 계속 이어 재생", "재생 화면 ⋯", "추천 비슷한 곡", "player"),
        Feature("재생 화면", "대기열 저장", "지금 대기열을 새 플레이리스트로", "대기열 → 목록으로 저장", "플레이리스트 만들기", "queue"),
        Feature("재생 화면", "링크 공유", "유튜브 링크를 다른 앱으로 보내기", "재생 화면 ⋯", "보내기 공유", "player"),
        Feature("재생 화면", "곡 정보", "조회수·올린 날짜 등 자세한 정보", "재생 화면 ⋯", "정보 상세", "player"),
        // 가사
        Feature("가사", "가사 보기", "곡에 맞춰 흐르는 가사", "재생 화면 → 가사", "노래 가사", "player:lyrics"),
        Feature("가사", "가사 번역·발음", "외국어 가사를 한국어로, 일본어는 발음도", "재생 화면 → 가사 → 번역", "번역 발음 일본어 영어", "player:lyrics"),
        Feature("가사", "가사 싱크 조절", "가사가 빠르거나 느리면 곡마다 맞추기", "재생 화면 → 가사", "싱크 타이밍 밀림", "player:lyrics"),
        Feature("가사", "가사 카드 공유", "가사 한 줄을 예쁜 카드 이미지로", "재생 화면 → 가사 줄 길게 누르기", "이미지 카드 인스타", "player:lyrics"),
        Feature("가사", "잠금화면 가사", "잠금화면 알림에 지금 가사 표시", "설정 → 가사·제목", "락스크린 알림", "settings:가사·제목"),
        // 소리
        Feature("소리", "이퀄라이저", "음역대별 소리 조절과 저음 강화", "재생 화면 → 소리 → 이퀄라이저", "EQ 저음 베이스 음질", "eq"),
        Feature("소리", "울림", "작은 방부터 큰 홀까지 공간감 더하기", "재생 화면 → 소리", "소리 효과 공간 리버브", "player:sound"),
        Feature("소리", "키 바꾸기", "속도는 그대로, 음 높이만 반음씩", "재생 화면 → 소리", "음정 음높이 노래 연습", "player:sound"),
        Feature("소리", "노래방 모드·8D", "목소리만 줄이기(세기 세 단계), 소리가 머리 둘레를 돌기", "재생 화면 → 소리", "노래방 반주 보컬 8D 입체", "player:sound"),
        Feature("소리", "AI 반주", "AI가 목소리와 반주를 깨끗하게 나눠요 (기기 안에서)", "재생 화면 → 소리 → AI 반주", "노래방 MR 보컬 제거 인공지능 분리", "stems"),
        Feature("소리", "반주 저절로 만들기", "듣는 곡과 다음 곡의 AI 반주를 미리 만들어 둬요", "재생 화면 → 소리 → AI 반주", "자동 노래방 미리", "stems"),
        Feature("소리", "악기별 볼륨", "목소리·드럼·베이스·나머지 크기를 따로, 곡마다 기억", "재생 화면 → 소리 → AI 반주", "드럼 베이스 보컬 믹서 스템", "stems"),
        Feature("소리", "나눠 둔 곡", "AI 반주를 만든 곡만 모아 듣고 지우기", "재생 화면 → 소리 → AI 반주", "노래방 목록 저장 삭제", "stemlist"),
        Feature("소리", "내 귀에 맞추기", "'삐' 소리를 듣고 잘 안 들리는 음역 채우기", "재생 화면 → 소리", "청력 개인 맞춤 음향", "ear"),
        Feature("소리", "이어폰 보정", "모델을 고르면 치우친 소리를 바로잡기", "재생 화면 → 소리", "헤드폰 에어팟 버즈 autoeq 음질", "phone"),
        Feature("소리", "작게 들어도 풍성하게", "음량이 작을 때 저음과 고음 채우기", "재생 화면 → 소리", "라우드니스 밤 저음", "player:sound"),
        Feature("소리", "원래 소리와 비교", "누르는 동안 모든 효과 끄기", "재생 화면 → 소리 → 눌러서 원래 소리", "비교 원음", "player:sound"),
        Feature("소리", "편안한 이어폰", "좌우를 살짝 섞어 오래 들어도 덜 피곤하게", "재생 화면 → 소리", "이어폰 헤드폰 크로스피드 피로", "player:sound"),
        Feature("소리", "한쪽 이어폰", "한쪽만 껴도 양쪽 소리가 다 들려요", "재생 화면 → 소리", "모노 한쪽 이어폰", "player:sound"),
        Feature("자동으로", "조용한 구간 건너뛰기", "곡 앞뒤의 빈 시간을 넘겨요", "설정 → 재생", "무음 공백 건너뛰기", "settings:재생"),
        Feature("자동으로", "귀 쉬기 알림", "이어폰으로 한 시간 들으면 알려줘요", "설정 → 재생", "청력 보호 휴식 귀", "settings:재생"),
        Feature("재생", "이 곡 다시 안 듣기", "듣기 싫은 곡을 자동으로 건너뛰어요", "곡 ⋯ (푸는 곳: 설정 → 셔플·추천)", "차단 숨기기 싫어요 건너뛰기", "settings:셔플·추천"),
        Feature("소리", "재생 속도", "빠르게·느리게 듣기", "재생 화면 → 소리", "배속 속도", "player:sound"),
        Feature("소리", "음악 아닌 구간 건너뛰기", "뮤직비디오의 대사·광고 구간을 자동으로 넘겨요", "설정 → 재생", "스폰서 광고 건너뛰기 인트로", "settings:재생"),
        // 목록·검색
        Feature("목록·검색", "유튜브에서 찾기", "곡 제목이나 가수로 검색", "아래 찾기 탭", "검색 찾기", "search"),
        Feature("목록·검색", "플레이리스트 추가", "유튜브 플레이리스트 링크로 가져오기", "보관함 위 + 버튼", "가져오기 링크 추가", "add"),
        Feature("목록·검색", "오프라인 저장", "플레이리스트를 받아 두고 인터넷 없이 듣기", "플레이리스트 ⋯ → 저장", "다운로드 오프라인 데이터"),
        Feature("목록·검색", "당겨서 새로고침", "플레이리스트 화면을 아래로 당겨 새 곡 확인", "플레이리스트 화면", "새로고침 업데이트"),
        Feature("목록·검색", "곡 담기 메뉴", "곡을 길게 누르면 다른 목록에 담기·빼기", "곡 줄 길게 누르기", "추가 담기 복사"),
        Feature("목록·검색", "여러 곡 고르기", "한꺼번에 담기·빼기·다음에 재생", "곡 ⋯ → 이 곡부터 여러 곡 고르기", "선택 다중 한번에 묶음 삭제"),
        Feature("목록·검색", "되돌리기", "곡 빼기·목록 삭제·중복 정리를 바로 취소", "아래에 뜨는 안내 → 되돌리기", "취소 실수 복구 undo"),
        Feature("목록·검색", "최근 들은 곡", "마지막으로 들은 50곡이 저절로 모여요", "보관함 → 자동으로 모은 목록", "기록 히스토리 최근"),
        Feature("목록·검색", "청취 통계", "많이 들은 곡과 시간", "설정 → 청취 통계", "통계 기록 순위", "stats"),
        // 도구
        Feature("도구", "도구 모음", "노래방 화면·결산·저장 공간·PC와 맞추기", "설정 → 도구 모음", "도구", "tools"),
        Feature("도구", "나만의 결산", "많이 들은 곡·가수·시간", "도구 모음", "결산 랩업 연말", "tool:RECAP"),
        Feature("도구", "저장 공간", "캐시·저장한 곡 정리", "도구 모음", "용량 캐시 삭제 정리", "tool:STORAGE"),
        Feature("도구", "PC와 맞추기", "목록 옮기기 · PC에서 이어 듣기 링크", "도구 모음", "PC 컴퓨터 동기화 이어듣기 QR", "tool:SYNC"),
        Feature("도구", "안드로이드 오토", "차 화면에서 플레이리스트를 골라 재생", "차에 연결하면 자동으로", "자동차 오토 차량", "tools"),
        Feature("목록·검색", "조건 목록", "오래 안 들은 곡처럼 조건에 맞는 곡이 저절로 모여요", "보관함 ⋯ → 조건 목록 만들기", "스마트 자동 조건 규칙", "rule"),
        Feature("목록·검색", "가사로 찾기", "기억나는 가사 한 줄로 곡 찾기", "찾기 탭에 가사 쓰기", "가사 검색 한 줄", "search"),
        Feature("목록·검색", "순서 바꾸기", "커버를 길게 눌러 끌면 옮겨져요", "홈", "정렬 이동 드래그", "home"),
        Feature("재생 화면", "뮤직비디오 보기", "커버 자리에 영상이 나와요", "재생 화면 ⋯", "영상 뮤비 비디오", "player"),
        // 자동으로
        Feature("자동으로", "신곡 알림", "자주 듣는 가수의 새 노래를 알려줘요", "설정 → 셔플·추천", "새 노래 발매 알림", "settings:셔플·추천"),
        Feature("소리", "기기별 소리 설정", "이어폰과 스피커마다 이퀄라이저를 따로 기억", "이퀄라이저", "이어폰 블루투스 스피커 음향", "eq"),
        Feature("자동으로", "똑똑한 셔플", "자주 넘긴 곡은 뒤로, 끝까지 듣는 곡은 앞으로", "재생 화면 → 셔플 버튼 길게 누르기", "셔플 섞기 랜덤", "player"),
        Feature("자동으로", "비슷한 곡 이어 재생", "목록이 끝나면 비슷한 곡을 계속", "설정 → 재생", "자동재생 추천", "settings:재생"),
        Feature("자동으로", "이어 듣기", "앱을 다시 열면 듣던 곳부터", "설정 → 재생", "이어듣기 재개", "settings:재생"),
        Feature("자동으로", "다음 곡 미리 받기", "끊기지 않게 다음 곡을 미리 받아 둬요", "설정 → 데이터·저장", "미리 받기 캐시 버퍼", "settings:데이터·저장"),
        Feature("자동으로", "알람", "정한 시간에 플레이리스트로 깨워 줘요", "설정 → 음악 알람", "알람 기상 아침", "settings:음악 알람"),
        // 화면·설정
        Feature("화면·설정", "테마·강조 색상", "밝게·어둡게, 포인트 색 바꾸기", "설정 → 화면", "다크 라이트 색상 테마", "settings:화면"),
        Feature("화면·설정", "리퀴드 글래스", "투명·색조 고르기, 기울이면 움직이는 빛, 끄기", "설정 → 화면", "글래스 유리 효과 투명", "settings:화면"),
        Feature("화면·설정", "글자 크기", "앱 글자 크게·작게", "설정 → 화면", "폰트 글씨 크기", "settings:화면"),
        Feature("화면·설정", "백업·가져오기", "목록과 설정을 파일로 내보내고 가져오기", "설정 → 데이터·저장", "백업 복원 내보내기", "settings:데이터·저장"),
        Feature("자동으로", "알아서 물어보기", "필요한 순간에만 기능을 한 번 물어봐요", "설정 → 재생", "제안 추천 물음 도움", "settings:재생"),
        Feature("자동으로", "크로스페이드", "곡과 곡이 부드럽게 겹쳐 이어져요", "설정 → 재생", "페이드 전환 겹치기", "settings:재생"),
        Feature("자동으로", "이어폰 연결하면 자동 재생", "이어폰을 끼면 듣던 곡부터 바로", "설정 → 재생", "블루투스 이어폰 자동 재생", "settings:재생"),
        Feature("자동으로", "좋아요 곡 자동 저장", "좋아요를 누른 곡을 와이파이에서 받아 둬요", "설정 → 데이터·저장", "다운로드 오프라인 자동", "settings:데이터·저장"),
        Feature("화면·설정", "데이터 절약", "모바일 데이터일 때만 낮은 음질로", "설정 → 데이터·저장", "음질 데이터 모바일 절약", "settings:데이터·저장"),
        Feature("화면·설정", "캐시 비우기", "받아 둔 곡이 차지하는 공간 줄이기", "설정 → 데이터·저장", "용량 캐시 저장 공간 삭제", "settings:데이터·저장"),
        Feature("화면·설정", "제목 깔끔하게", "[MV] 같은 군더더기를 떼고 보여줘요", "설정 → 가사·제목", "제목 정리 이름", "settings:가사·제목"),
        Feature("화면·설정", "스크롤하면 막대 접기", "목록을 내리면 아래 탭이 작아져요", "설정 → 화면", "탭 막대 아래 접기", "settings:화면"),
        Feature("화면·설정", "진동 반응", "버튼을 누를 때 가벼운 진동", "설정 → 화면", "진동 햅틱", "settings:화면"),
        Feature("목록·검색", "나를 위한 곡·차트", "들은 노래로 고른 추천과 인기 차트, 새 앨범", "홈", "추천 차트 인기 새 앨범", "listen"),
        Feature("목록·검색", "좋아하는 장르", "고른 장르에 맞는 새 노래로 홈 추천과 훑어듣기 채우기", "홈 → 나를 위한 곡 옆 단추", "취향 관심 장르 추천 발라드 힙합 인디", "taste"),
        Feature("목록·검색", "훑어듣기", "쇼츠처럼 위로 넘기며 새 노래의 후렴 듣기", "홈 위쪽 · 찾기", "쇼츠 숏폼 하이라이트 미리듣기 추천", "shorts"),
        Feature("목록·검색", "음원 버전으로 바꾸기", "뮤직비디오로 담긴 곡을 정식 음원으로 한 번에", "플레이리스트 ⋯ → 곡 정리", "음원 뮤비 교체", "home"),
        Feature("목록·검색", "사라진 곡 찾기", "유튜브에서 지워진 곡을 같은 노래로 바꾸기", "플레이리스트 ⋯ → 곡 정리", "삭제 비공개 복구", "home"),
        Feature("목록·검색", "어울리는 곡", "플레이리스트에 어울리는 노래를 골라 바로 담기", "플레이리스트 맨 아래", "추천 비슷한", "home"),
        Feature("목록·검색", "다른 앱의 목록 옮기기", "곡 목록을 글로 붙여넣으면 찾아서 만들기", "보관함 ⋯", "스포티파이 멜론 지니 이사 가져오기", "import"),
        Feature("목록·검색", "다른 버전", "라이브·커버·리믹스·연주곡 모아 보기", "곡 ⋯", "라이브 커버 리믹스 반주", "player:more"),
        Feature("목록·검색", "만든 사람", "작곡·작사한 사람과 그 사람의 다른 노래 (정보가 있는 곡만)", "곡 ⋯ → 곡 정보", "작곡가 작사가 프로듀서 크레딧", "player:more"),
        Feature("목록·검색", "이 가수 안 듣기", "가수를 통째로 추천과 셔플에서 빼기", "곡 ⋯ → 안 듣기 · 가수 화면 ⋯", "차단 막기", "blocked"),
        Feature("재생 화면", "긴 영상 곡별로 듣기", "모음 영상을 곡 단위로 넘기고 골라 듣기", "재생 화면 제목 아래", "타임라인 챕터 연속듣기 모음", "player"),
        Feature("재생 화면", "다른 기기로 넘기기", "같은 와이파이의 폰·태블릿에서 이어 듣기", "재생 화면 ⋯", "연동 이동 태블릿 폰", "nearby"),
        Feature("소리", "곡마다 음량 맞추기", "유난히 큰 곡을 비슷한 크기로", "재생 화면 → 소리", "노멀라이즈 볼륨 평준화", "player:sound"),
        Feature("소리", "밤에는 작게", "정한 시간에는 정한 크기까지만", "설정 → 재생", "최대 음량 제한 새벽", "settings:재생"),
        Feature("자동으로", "데이터 아끼기", "저절로 이어지는 건 저장된 곡으로, 누른 건 바로", "설정 → 데이터·저장", "데이터 절약 모바일 LTE 5G", "settings:데이터·저장"),
        Feature("자동으로", "신호가 약하면 저장된 곡으로", "끊기면 멈추지 않고 저장된 곡으로 이어가기", "설정 → 데이터·저장", "지하철 오프라인 끊김", "settings:데이터·저장"),
        Feature("자동으로", "새 곡 자동 저장", "고른 플레이리스트의 새 곡을 와이파이에서 받기", "플레이리스트 ⋯", "오프라인 다운로드", "home"),
        Feature("밖에서", "말로 틀기", "구글 어시스턴트에 'Playlist에서 아이유 틀어줘'", "음성 비서", "음성 구글 시리 빅스비", "home"),
        Feature("화면·설정", "앱 안에서 업데이트", "새 버전이 나오면 알려주고 바로 설치", "설정 → 앱 정보", "새 버전 업데이트", "settings:앱 정보"),
        Feature("목록·검색", "나만의 믹스", "자주 듣는 가수에서 이어지는 믹스", "홈", "믹스 추천 라디오 데일리", "listen"),
        Feature("목록·검색", "장르·분위기", "발라드, 잔잔한 노래처럼 분위기로 고르기", "찾기", "장르 분위기 무드 둘러보기", "search"),
        Feature("목록·검색", "앨범 저장", "앨범을 통째로 받아 인터넷 없이 듣기", "앨범 화면 ⋯ → 오프라인에 저장", "앨범 다운로드 오프라인", "search"),
        Feature("목록·검색", "가수의 모든 노래", "인기곡뿐 아니라 전곡 보기", "가수 화면 → 인기곡 → 모두 보기", "전곡 디스코그래피", "search"),
        Feature("목록·검색", "다시 듣기", "최근에 들은 앨범과 가수로 바로 돌아가기", "홈", "최근 앨범 가수 기록", "listen"),
        Feature("목록·검색", "가수 구독", "새 앨범과 노래가 나오면 홈에 뜨고 알려줘요", "가수 화면 → 구독", "아티스트 팔로우 구독 알림", "search"),
        Feature("목록·검색", "끌어서 담기", "곡을 길게 누른 채 끌어 목록이나 대기열에 놓기", "곡 줄 길게 눌러 끌기", "드래그 담기 추가"),
        Feature("목록·검색", "휴지통", "지운 곡과 목록을 30일 안에 되살리기", "보관함 ⋯ → 휴지통", "삭제 복구 되살리기", "trash"),
        Feature("도구", "노래방 화면", "화면 가득 큰 가사, 곡마다 기억하는 키, AI 반주 만들기", "소리 → 노래방 화면", "노래방 가사 크게 반주", "tool:KARAOKE"),
        Feature("화면·설정", "옆판 접기", "태블릿에서 오른쪽 재생 화면을 밀어 숨기기", "옆판을 오른쪽으로 밀기", "사이드 옆판 숨기기 태블릿"),
        Feature("재생 화면", "작은 창", "다른 앱 위에 가사가 보이는 작은 창 띄우기", "재생 화면 ⋯ → 작은 창으로 띄우기", "PIP 팝업 떠 있는 가사 창 필기", "pip"),
        Feature("재생 화면", "싫은 부분 빼기", "긴 간주나 멘트는 앞으로 건너뛰기", "구간 반복을 정한 뒤 → 이 부분 빼기", "자르기 잘라 듣기 편집 구간", "player"),
        Feature("자동으로", "목록마다 듣던 자리 기억", "목록을 옮겨 다녀도 멈춘 곳부터 이어져요", "설정 → 재생", "이어 듣기 위치 기억", "settings:재생"),
        Feature("자동으로", "같은 가수 띄엄띄엄", "셔플에서 한 가수가 연달아 안 나와요", "설정 → 셔플·추천", "셔플 가수 겹침", "settings:셔플·추천"),
        Feature("밖에서", "키보드 단축키", "스페이스 재생·정지, Ctrl+←→ 이전·다음, Ctrl+F 찾기, Ctrl+L 가사", "키보드를 연결하면", "키보드 단축키 태블릿"),
        // 밖에서
        Feature("밖에서", "홈 화면 위젯", "재생·앨범 아트·플레이리스트 위젯 4종", "폰 홈 화면 길게 누르기 → 위젯", "위젯"),
        Feature("밖에서", "빠른 설정 타일", "알림창에서 바로 재생·정지", "알림창 빠른 설정 편집 → Playlist", "타일 퀵세팅 알림창"),
        Feature("밖에서", "링크로 이어 듣기", "유튜브 링크를 이 앱으로 공유하면 바로 재생", "유튜브 앱 → 공유 → Playlist", "공유 링크 열기")
    )

    /** 검색어에 맞는 기능 (이름 > 찾을 말 > 설명 순으로 우선) */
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

/** 기능 열기 요청 (MainActivity 가 받아서 해당 화면을 열어요) */
object FeatureNav {
    var request by mutableStateOf<String?>(null)
    fun open(key: String?) { if (key != null) request = key }
}

@Composable
fun FeatureRow(f: Feature, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.AutoAwesome, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(f.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            Text(f.where, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f))
        }
        if (f.open != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
    }
}

/** 설정 맨 위 '모든 기능 둘러보기': 묶음별 전체 목록 + 기능 이름으로 찾기 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeaturesSheet(onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var q by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 16.dp)) {
            Text("모든 기능", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("누르면 바로 열려요. 화살표가 없는 건 적힌 곳에서 쓸 수 있어요", style = MaterialTheme.typography.bodySmall, color = subtle(0.6f))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                TextField(
                    value = q,
                    onValueChange = { q = it },
                    placeholder = { Text("하고 싶은 걸 적어 보세요 (예: 타이머, 가사 번역)") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Close, "지우기") } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(6.dp))
            val list = if (q.isBlank()) null else Features.match(q, 30)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (list != null) {
                    if (list.isEmpty()) item {
                        Text("찾는 기능이 없어요. 다른 말로 적어 보세요", Modifier.padding(12.dp), color = subtle(0.6f))
                    }
                    items(list, key = { "q" + it.name }) { f -> FeatureRow(f, { onDismiss(); FeatureNav.open(f.open) }) }
                } else {
                    Features.groups.forEach { g ->
                        item(key = "g$g") {
                            Text(g, Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = subtle(0.6f))
                        }
                        items(Features.all.filter { it.group == g }, key = { it.group + it.name }) { f ->
                            FeatureRow(f, { onDismiss(); FeatureNav.open(f.open) })
                        }
                    }
                }
            }
        }
    }
}
