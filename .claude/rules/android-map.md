---
paths:
  - "android/**/*.kt"
---

# 안드로이드 코드 지도

모두 `android/app/src/main/java/com/example/ytplaylist/` 안에 있어요. 소리·인터넷·디자인은 따로 적은 규칙(`sound`·`net`·`design`)이 있어요.

- **데이터·재생**: `YtRepo.kt`(트랙·플레이리스트 모델, 추출, 관련 곡), `Store.kt`(저장), `PlaybackService.kt`(MediaSessionService, 셔플·스마트 셔플, 오디오 프로세서), `MainViewModel.kt`(거의 모든 상태와 동작), `SongPrefs.kt`(곡별 시작 지점·뺀 부분·가사 싱크), `DownloadService.kt`(오프라인 저장, foreground dataSync)
- **화면**: `Simple.kt`(5.0 심플 UI: 홈 목록, 찾기, `PlainBackground`, 아래 막대 `Dock`, 태블릿 세로 `WideBar`, 태블릿 아래 가운데 탭 `TopTabs`), `Home.kt`(커버, 공유 전환, 플레이리스트 메뉴), `Library.kt`(플레이리스트 화면, 태블릿 2단, 당겨서 새로고침), `Player.kt`(전체 재생 화면, 가사, ⋯ 묶음 시트), `Sheets.kt`(대기열·설정·각종 시트), `Extras.kt`(검색·통계), `Components.kt`(TrackRow, MiniPlayer, `EmptyState` 등 공용), `FeatureSheets.kt`, `Tools.kt`
- **자연스럽게 쓰기**(5.7): `Ux.kt` — `Suggest`(같은 행동을 되풀이할 때만 기능을 한 번 물어봐요: 앞부분 넘기기→시작 지점, 되감기→구간 반복, 자주 넘김→안 듣기, 밤→타이머), `QuickTiles`(메뉴 맨 위 자주 쓰는 네 칸), `PlayerUi.ask`("sound"·"timer"·"lyrics"·"more"), `SettingsUi.open`(설정 묶음 바로 펼치기). 재생 화면 아래 막대는 가사·소리·타이머·대기열이고, 소리에 관한 건 모두 `SoundSheet` 하나에. 새 기능을 넣으면 `Features.kt`에 위치와 `open` 키도 적어요(설정 찾기가 이걸 써요)
- **5.8 기능**: `Pip.kt`(다른 앱 위 작은 가사 창), 곡에서 싫은 부분 빼기(`SongPrefs.cuts`), 목록마다 듣던 자리(`lp_<목록 id>`, `playOrResume`), 같은 가수 띄엄띄엄(`ShuffleSmart.spread`), 키보드 단축키(`MainActivity.onKeyDown`). 화면이 돌아가거나 작은 창이 돼도 액티비티를 다시 만들지 않아요(`configChanges`)
- **일반 음악 앱**(6.0, 사용자: "플레이리스트보다도 일반 음악 앱처럼"): 탭은 홈·찾기·보관함(`AppTab.bar`), 설정은 톱니바퀴. `Ytm.kt`(YouTube Music 비공식 통로: 홈·차트·검색·라디오·가수/앨범. `YTM_LIVE=1 gradle testDebugUnitTest`로 실제 서버 시험), `Listen.kt`(홈 `ListenHome`, 가수·앨범 `RemoteScreen`), 보관함은 `Simple.kt`의 `HomeScreen`. 화면 id가 `yt:<id>`면 원격 화면이고 `NavStack`에 쌓여요. 추천은 `YtRepo.related`→음악 라디오만(일반 영상으로 채우지 않기). 가수 구독은 `follows`+`NewReleases.checkFollows`
- **6.1**: 장르·분위기(`Ytm.genres`/`genre`, 화면 id `yt:genre:<값>:<이름>`), 나만의 믹스(`homeMixes`, `yt:mix:<영상>:<이름>`), 다시 듣기(`again`), 앨범 통째로 오프라인(`saveOffline`), 가수 모든 노래(`Page.allId`). 사용자와 정해서 뺀 기능은 `CLAUDE.md`에
- **6.2 기능**: `Shorts.kt`(훑어듣기: 쇼츠처럼 위로 넘기기, 후렴 자리는 `Hook`), `SongTools.kt`(`SongMatch` 같은 노래 찾기·`Chapters` 긴 영상 구간·`Credits` 만든 사람·`Spoken` 말로 틀기), `SongSheets.kt`(곡 바꾸기·목록 옮기기·기기 넘기기 시트, `FitRows`), `Loudness.kt`(곡마다 음량, `NightVolume`), `Nearby.kt`(같은 와이파이 기기 `Nearby`, 앱 안 업데이트 `Updater` — 릴리스 설명의 versionCode를 읽으니 build.yml의 NOTES 형식을 지키기). 유튜브 목록 새로고침은 `mergeRemote`로(내가 넣고 뺀 곡·사라진 곡 지키기). 화면 id `yt:ver:<영상>:<가수>:<제목>`은 다른 버전
- **메뉴가 길어지지 않게**(6.3.2): 플레이리스트 ⋯의 가끔 쓰는 건 '곡 정리' 안에, 곡 ⋯의 막기는 '안 듣기' 하나로. 홈은 내용이 있는 줄만 보이고, 데이터 아낄 때는 받아야 하는 줄을 접어요(`rich`). 최근 찾은 말은 검색 칸을 눌렀을 때만
- **빈틈 보완**(6.4.2, 사용자: "기능들 좀 더 보완해봐"): 악기 볼륨은 곡마다(`Stems.mix`, 설정 `mix_<id>`), 나눠 둔 곡 모아 보기(`StemListSheet`, 제목은 `stem_info`), 노래방 화면은 나가거나 도중에 꺼져도 원래대로(`SoundFx.enterKaraoke`/`leaveKaraoke`, `kara_was`)이고 곡마다 키를 기억(`songkey_<id>`), 이어폰 보정은 이어폰에서만, 새 이어폰의 보정은 한 번만 물어보기(`Tone.guess`), 원래 소리와 비교할 때 크기 맞추기(`Tone.rawGain`)
  - 백업에 설정도 들어가요(`Backup.kt`의 `SettingsBackup`). **새 설정을 만들면 거기에 이름을 적기**
- **6.0 도구**: `Extras6.kt`(끌어서 담기 `DragHub`/`dragSong`, 휴지통 `Trash`, 노래방 화면, `matchLists`)
- **5.2 기능**: `More.kt`(조건 목록 `SmartRule`, 신곡 알림 `NewReleases`, 뮤직비디오 `VideoPane`), 홈 커버 끌어 옮기기 `GridDrag`(`Simple.kt`), 안드로이드 오토 목록(`PlaybackService`의 `MediaLibrarySession`), 기기별 이퀄라이저(`AudioFx.onDevicesChanged`), 가사 저장·검색(`Lyrics.find`)
- **기타**: `Spectrum.kt`(FFT), `SoundFx.kt`(소리 효과 스위치·처리기), `SoundDsp.kt`(노래방 목소리 빼기·8D·편안한 이어폰 계산, `gradle testDebugUnitTest`로 확인), `LyricsExtra.kt`(번역·발음), `PlayerWidget.kt`(홈 화면 위젯 4종), `PlayTileService.kt`

## 새 기능을 넣을 때 같이 할 일

- `Features.kt`에 이름·위치·`open` 키 적기 (설정 찾기가 써요)
- 새 설정 이름은 `Backup.kt`의 `SettingsBackup`에 적기 (안 적으면 백업에서 빠져요)
- 저절로 인터넷을 쓰면 `if (DataGuard.savedOnly) return` 먼저

## 자주 걸렸던 컴파일 함정

- `Int * Dp`는 안 돼요 → `Dp * Int` 또는 `180.dp`처럼 상수로.
- 전환 스펙의 `spring()`은 타입 추론이 실패하면 `spring<IntOffset>()`처럼 명시.
- material3 실험 API(`ModalBottomSheet`, `PullToRefreshBox` 등)는 `@OptIn(ExperimentalMaterial3Api::class)` 필요.
- `import androidx.compose.foundation.clickable` 같은 import 누락이 잦아요. 새 코드 넣으면 import부터 확인.
- 최상위 함수 이름 중복 주의 (`videoIdOf`는 `Net.kt`에 있음). `NameDialog`는 `Sheets.kt`에 이미 있음.
- 위젯(RemoteViews)에는 일반 `View`를 못 넣어요 → `FrameLayout` 등.
- `delay`는 `kotlinx.coroutines.delay`로.
