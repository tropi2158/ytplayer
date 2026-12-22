# Playlist — 유튜브 플레이리스트를 음악 앱처럼 재생하는 플레이어

사용자는 한국어로 소통해요. **답변·커밋 설명·앱 안의 문구는 모두 한국어**(부드러운 해요체)로 써 주세요.

## 구성

| 폴더 | 내용 | 빌드 |
|---|---|---|
| `android/` | 안드로이드 앱 (Kotlin, Jetpack Compose, Media3 ExoPlayer, NewPipeExtractor) | `.github/workflows/build.yml` |
| `desktop/` | Windows PC 버전 (Compose Desktop + JavaFX 오디오) | `.github/workflows/desktop.yml` |

- `main`에 push하면 바뀐 폴더에 맞는 워크플로가 자동으로 돌아요 (`android/**` → APK, `desktop/**` → PC).
- 결과물은 GitHub Release로 올라가요. 사용자에게는 이 링크로 알려 주세요.
  - APK: https://github.com/tropi2158/ytplayer/releases/download/latest/Playlist.apk
  - PC 설치: https://github.com/tropi2158/ytplayer/releases/download/pc-latest/Playlist-PC-setup.exe
  - PC 포터블: https://github.com/tropi2158/ytplayer/releases/download/pc-latest/Playlist-PC-portable.zip
- 로컬 빌드: `cd android && ./gradlew assembleDebug` (Android SDK 필요), `cd desktop && ./gradlew run`.
  로컬에 SDK가 없으면 push 후 `gh run watch`로 CI 결과를 확인하고, 실패하면 `gh run view <id> --log-failed | grep "e: file"`로 오류 줄만 뽑아 고쳐요.

## 버전

- 안드로이드: `android/app/build.gradle.kts`의 `versionCode`/`versionName` (현재 30 / "5.0"). 기능을 내보낼 때마다 올려요.
- PC: `desktop/build.gradle.kts`의 `version`과 `packageVersion` (현재 1.3.0). 둘을 같이 올려요.
- 서명: 같은 키 하나로 계속 서명해요. 바꾸면 기존 설치본 위에 업데이트가 안 되니 건드리지 마세요.
  키는 저장소에 없어요(`.gitignore`). CI는 Secrets `ANDROID_KEYSTORE_B64`·`ANDROID_KEYSTORE_PASSWORD`·`ANDROID_KEY_ALIAS`·`ANDROID_KEY_PASSWORD`로 서명하고,
  올라가 있는 APK와 인증서가 다르면 릴리스에 올리지 않아요. 사용자 PC 백업: `C:\Users\acehc\Documents\playlist-keystore\`.
  예전 커밋 기록에는 키와 비밀번호가 남아 있어요(공개 저장소) — 알고 정한 일이에요.

## 안드로이드 코드 지도 (`android/app/src/main/java/com/example/ytplaylist/`)

- **데이터·재생**: `YtRepo.kt`(트랙·플레이리스트 모델, 추출, 관련 곡), `Store.kt`(저장), `PlaybackService.kt`(MediaSessionService, 셔플·스마트 셔플, 오디오 프로세서), `MainViewModel.kt`(거의 모든 상태와 동작), `SongPrefs.kt`(곡별 시작 지점·메모·가사 싱크), `DownloadService.kt`(오프라인 저장, foreground dataSync)
- **화면**: `Familiar.kt`(5.0 새 UI: 홈·찾기·보관함 탭, `WashBackground`, 태블릿 `SideBar`/`WideBar`, `LyricsCard`), `Home.kt`(커버, 공유 전환, 플레이리스트 메뉴), `Library.kt`(플레이리스트 화면, 태블릿 2단, 당겨서 새로고침), `Player.kt`(전체 재생 화면, 가사, 비주얼라이저, ⋯ 묶음 시트), `Sheets.kt`(대기열·설정·각종 시트), `Extras.kt`(검색·통계), `Components.kt`(TrackRow, MiniPlayer, `EmptyState` 등 공용), `FeatureSheets.kt`, `Tools.kt`
- **iOS 27 키트 부품**: `Ios.kt` — `Switch`·`Slider`·`TextButton`·`AlertDialog`·`DropdownMenu`·`ModalBottomSheet` 등을 material3와 **같은 이름**으로 다시 만든 것. `material3.*`로 가져오면 이 부품이 쓰이고, 이름을 콕 집어 import하면 Material 모양이 나와요. 탭 화면은 `TabPage`, 묶음은 `InsetGroup`/`InsetRow`, 고르기는 `Segmented` (PC도 같은 이름의 `Ios.kt`, 묶음은 `InsetSection`)
- **디자인**: `Liquid.kt`(리퀴드 글래스 엔진: `Backdrop`/`StackBackdrop`, AGSL 셰이더, `GlassSpecs`, `Modifier.liquidGlass`, 다른 창용 `rememberSceneSnapshot`, 젤리 손맛 `Gel`, 기울기 빛), `Glass.kt`(`GlassSurface`, 앨범 아트 배경 `ArtBackground`, `subtle()`, `sheetColor()`), `Motion.kt`(`expandStagger`, 오버슈트), `Morph.kt`(미니→전체 아트 모핑, `AlbumAccent`), `TitleClean.kt`(제목·가수 정리)
- **기타**: `Spectrum.kt`(FFT), `SoundFx.kt`, `LyricsExtra.kt`(번역·발음), `PlayerWidget.kt`(홈 화면 위젯 4종), `PlayTileService.kt`

## 디자인 원칙 (사용자가 여러 번 조정해서 정해진 것)

- 간결한 미니멀 UI, Apple Music 느낌. 홈에 이것저것 넣지 않기. 난잡해 보이면 싫어해요.
- 5.0부터 스포티파이처럼 **익숙한 음악 앱 구성**(사용자 요청): 탭은 홈·찾기·보관함·설정, 통계·도구는 설정 안. 바탕은 검정에 커버 색이 위에서 번지는 그라데이션(`WashBackground`), 강조색은 `AlbumAccent` 하나. 유리는 적극적으로(사용자 요청): 바로가기 칸·추천 카드 글판·칩·검색 칸·재생 조작·가사 카드·태블릿 옆 막대까지(`GlassSurface`, 누르지 않는 판은 `glassPlate`). 유리가 비출 게 있도록 탭 화면 뒤에는 흐린 앨범 아트를 멈춘 채(`still`) 깔아요. 태블릿(최소 폭 600dp 이상)은 왼쪽 막대 + 아래 긴 재생 막대.
- 5.0에는 Apple Music 요소도 섞었어요(사용자 요청): 재생 화면은 흐린 앨범 아트 배경 + 손잡이 없는 굵은 재생 바, 목록은 가운데 제목 + 큰 재생 알약 + 얇은 구분선, 홈은 큰 추천 카드(`HeroCard`).
- 글꼴은 Pretendard, 자간 살짝 좁게.
- 리퀴드 글래스는 2026-12-22부터 '완전하게': 밝고 맑은 유리 + 가장자리 굴절. **까만 막에 테두리만 두른 모양은 "개짜치는데"라는 반응**이었어요. 유리 뒤로 내용이 실제로 지나가야 해요(목록을 막대 위에서 자르지 말 것).
- 테두리·옅은 배경 색은 `Color.White.copy(...)` 대신 `subtle(alpha)`를 써야 밝은 테마에서도 보여요.
- 빈 화면/오류/못 찾음은 `EmptyState(icon, title, desc)`로 통일.
- 애니메이션은 역동적이고 이어지는 느낌(스프링, 스태거, 공유 전환).
- 기존 UI를 크게 뜯어고치지 말고 다듬는 방향을 선호해요.

## 자주 걸렸던 컴파일 함정

- `Int * Dp`는 안 돼요 → `Dp * Int` 또는 `180.dp`처럼 상수로.
- 전환 스펙의 `spring()`은 타입 추론이 실패하면 `spring<IntOffset>()`처럼 명시.
- material3 실험 API(`ModalBottomSheet`, `PullToRefreshBox` 등)는 `@OptIn(ExperimentalMaterial3Api::class)` 필요.
- `import androidx.compose.foundation.clickable` 같은 import 누락이 잦아요. 새 코드 넣으면 import부터 확인.
- 최상위 함수 이름 중복 주의 (`videoIdOf`는 `Net.kt`에 있음). `NameDialog`는 `Sheets.kt`에 이미 있음.
- 위젯(RemoteViews)에는 일반 `View`를 못 넣어요 → `FrameLayout` 등.
- `delay`는 `kotlinx.coroutines.delay`로.

## PC 버전 메모 (`desktop/src/main/kotlin/com/example/playlist/`)

- 창은 `undecorated` + 자체 제목줄(`Main.kt`의 `AppTitleBar`, `ResizeEdges`). 창 맨 위 32dp는 끌기 영역이라 거기에 버튼을 두지 마세요.
- 모바일에 기능을 넣으면 PC에도 맞춰 달라는 경우가 많아요(라디오, 제목 정리, 추천 줄, 비주얼라이저 등 이미 이식됨).
- PC는 한 곳만 바뀌어도 창 전체를 다시 그려요. 큰 `.blur()`를 움직이는 그림에 걸거나 매 프레임 상태를 바꾸지 마세요 → `rememberPacedClock`, `LocalMotion`, `BlurredArt`.
- 모바일 유리는 조각마다 뒤 화면을 다시 그려요. 흐림이 큰 판은 1/3 크기로 그려 흐리고, 배경은 1초 20번만 움직여요(`rememberDrift`). 화면 전체에 `.blur()`를 걸지 마세요.
- 화면 확인: `ui/**` 브랜치에 push하면 릴리스 없이 컴파일하고 모바일 화면 사진(`android-shots`)과 PC 점검 도구(`pc-probe`, `UiCheck.kt`)를 올려요.
- 실기기 테스트는 사용자가 해요. 확인 못 한 부분은 솔직하게 알려 주세요.
