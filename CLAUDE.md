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

- 안드로이드: `android/app/build.gradle.kts`의 `versionCode`/`versionName` (현재 58 / "6.4.3"). 기능을 내보낼 때마다 올려요.
- PC: `desktop/build.gradle.kts`의 `version`과 `packageVersion` (현재 1.3.0). 둘을 같이 올려요.
- 서명: 같은 키 하나로 계속 서명해요. 바꾸면 기존 설치본 위에 업데이트가 안 되니 건드리지 마세요.
  키는 저장소에 없어요(`.gitignore`). CI는 Secrets `ANDROID_KEYSTORE_B64`·`ANDROID_KEYSTORE_PASSWORD`·`ANDROID_KEY_ALIAS`·`ANDROID_KEY_PASSWORD`로 서명하고,
  올라가 있는 APK와 인증서가 다르면 릴리스에 올리지 않아요. 사용자 PC 백업: `C:\Users\acehc\Documents\playlist-keystore\`.
  예전 커밋 기록에는 키와 비밀번호가 남아 있어요(공개 저장소) — 알고 정한 일이에요.

## 안드로이드 코드 지도 (`android/app/src/main/java/com/example/ytplaylist/`)

- **데이터·재생**: `YtRepo.kt`(트랙·플레이리스트 모델, 추출, 관련 곡), `Store.kt`(저장), `PlaybackService.kt`(MediaSessionService, 셔플·스마트 셔플, 오디오 프로세서), `MainViewModel.kt`(거의 모든 상태와 동작), `SongPrefs.kt`(곡별 시작 지점·뺀 부분·가사 싱크), `DownloadService.kt`(오프라인 저장, foreground dataSync)
- **화면**: `Simple.kt`(5.0 심플 UI: 홈 목록, 찾기, `PlainBackground`, 아래 막대 `Dock`, 태블릿 세로 `WideBar`, 태블릿 아래 가운데 탭 `TopTabs`), `Home.kt`(커버, 공유 전환, 플레이리스트 메뉴), `Library.kt`(플레이리스트 화면, 태블릿 2단, 당겨서 새로고침), `Player.kt`(전체 재생 화면, 가사, ⋯ 묶음 시트), `Sheets.kt`(대기열·설정·각종 시트), `Extras.kt`(검색·통계), `Components.kt`(TrackRow, MiniPlayer, `EmptyState` 등 공용), `FeatureSheets.kt`, `Tools.kt`
- **iOS 27 키트 부품**: `Ios.kt` — `Switch`·`Slider`·`TextButton`·`AlertDialog`·`DropdownMenu`·`ModalBottomSheet` 등을 material3와 **같은 이름**으로 다시 만든 것. `material3.*`로 가져오면 이 부품이 쓰이고, 이름을 콕 집어 import하면 Material 모양이 나와요. 탭 화면은 `TabPage`, 묶음은 `InsetGroup`/`InsetRow`, 고르기는 `Segmented` (PC도 같은 이름의 `Ios.kt`, 묶음은 `InsetSection`)
- **디자인**: `Liquid.kt`(리퀴드 글래스 엔진: `Backdrop`/`StackBackdrop`, AGSL 셰이더, `GlassSpecs`, `Modifier.liquidGlass`, 다른 창용 `rememberSceneSnapshot`, 젤리 손맛 `Gel`, 기울기 빛), `Glass.kt`(`GlassSurface`, 앨범 아트 배경 `ArtBackground`, `subtle()`, `sheetColor()`), `Motion.kt`(`expandStagger`, 오버슈트), `Morph.kt`(미니→전체 아트 모핑, `AlbumAccent`), `TitleClean.kt`(제목·가수 정리)
- **이어지는 유리**(5.6): `Liquid.kt`의 `GlassPair`/`Modifier.liquidPair` — 유리 두 장을 한 셰이더로 그려 가까워지면 물방울처럼 합쳐져요. `Simple.kt`의 `Dock`이 탭과 재생 막대를 이걸로 그리고, 목록을 내리면 접혀요(`fold`, 설정 `barFold`). 안의 `MiniPlayer`는 `bare`로 유리 없이 올라가요. 재생 화면 뒤에는 커버 빛 `CoverSpill`(`Glass.kt`)
- **자연스럽게 쓰기**(5.7): `Ux.kt` — `Suggest`(같은 행동을 되풀이할 때만 기능을 한 번 물어봐요: 앞부분 넘기기→시작 지점, 되감기→구간 반복, 자주 넘김→안 듣기, 밤→타이머), `QuickTiles`(메뉴 맨 위 자주 쓰는 네 칸), `PlayerUi.ask`("sound"·"timer"·"lyrics"·"more"), `SettingsUi.open`(설정 묶음 바로 펼치기). 재생 화면 아래 막대는 가사·소리·타이머·대기열이고, 소리에 관한 건 모두 `SoundSheet` 하나에. 새 기능을 넣으면 `Features.kt`에 위치와 `open` 키도 적어요(설정 찾기가 이걸 써요)
- **5.8 기능**: `Pip.kt`(다른 앱 위 작은 가사 창), 곡에서 싫은 부분 빼기(`SongPrefs.cuts`), 목록마다 듣던 자리(`lp_<목록 id>`, `playOrResume`), 같은 가수 띄엄띄엄(`ShuffleSmart.spread`), 키보드 단축키(`MainActivity.onKeyDown`). 화면이 돌아가거나 작은 창이 돼도 액티비티를 다시 만들지 않아요(`configChanges`)
- **애플식 움직임**(5.9): `Moves.kt` — 누름은 물결 대신 `SpringPress`(앱 전체 `LocalIndication`)·`springClick`(칸 통째로), 끝은 `rubberBand`(`fadeUnderStatusBar`에 포함), 누른 커버에서 자라나는 화면 `Zoom`, 재생 막대·옆판이 그대로 커지는 재생 화면 `RectMorph`+`ArtMorph.bar`, 아이콘 `popOn`·`rememberSlideKick`. 뒤로 밀기는 손가락을 따라와요(`PredictiveBackHandler`, `SeekableTransitionState`)
- **일반 음악 앱**(6.0, 사용자: "플레이리스트보다도 일반 음악 앱처럼"): 탭은 홈·찾기·보관함(`AppTab.bar`), 설정은 톱니바퀴. `Ytm.kt`(YouTube Music 비공식 통로: 홈·차트·검색·라디오·가수/앨범. `YTM_LIVE=1 gradle testDebugUnitTest`로 실제 서버 시험), `Listen.kt`(홈 `ListenHome`, 가수·앨범 `RemoteScreen`), 보관함은 `Simple.kt`의 `HomeScreen`. 화면 id가 `yt:<id>`면 원격 화면이고 `NavStack`에 쌓여요. 추천은 `YtRepo.related`→음악 라디오만(일반 영상으로 채우지 않기). 가수 구독은 `follows`+`NewReleases.checkFollows`
- **6.1**: 장르·분위기(`Ytm.genres`/`genre`, 화면 id `yt:genre:<값>:<이름>`), 나만의 믹스(`homeMixes`, `yt:mix:<영상>:<이름>`), 다시 듣기(`again`), 앨범 통째로 오프라인(`saveOffline`), 가수 모든 노래(`Page.allId`). **사용자와 정해서 뺀 기능(다시 넣지 말 것)**: 인트로 퀴즈, 색으로 둘러보기, 청취 달력, 작년 오늘, 집중 모드, 곡 메모, 흔들어 넘기기, 베이스 진동, 스탠바이, 운전 모드, 분위기 셔플, 파형 비주얼라이저, 섞어 듣기
- **6.2 데이터 규칙**(사용자: "데이터 환경에서는 저장된 곡만 재생, 저장된 곡은 데이터를 쓰지 않게"): `DataGuard.kt` — 데이터에서는 `savedOnly`. 저절로 하는 요청을 새로 넣으면 **꼭 `if (DataGuard.savedOnly) return`**을 먼저. 스트림은 `YtResolver`가, 그림은 `DataGuard.Images`가 막고, 저장 안 된 곡은 `PlaybackService.hop`이 저장된 곡으로 넘겨요. 저장할 때 커버·가사(`lrc/`)·건너뛸 구간도 같이 받아요(`PinnedDownloader.extras`)
  - **직접 누른 건 막지 않기**(6.3.1, 사용자: "데이터 상태에서는 아무것도 못하는데"): 누른 곡은 `DataGuard.allow` → `canPlay`, 찾기·가수 화면 그림은 `DataGuard.Browse()`, 데이터를 꽤 쓰는 일은 `vm.spend`로 한 번 묻기, '데이터로 다 쓰기'는 `usePass`(와이파이에서 저절로 꺼짐). 홈에는 `DataLine`과 저장된 곡 줄
- **6.2 기능**: `Shorts.kt`(훑어듣기: 쇼츠처럼 위로 넘기기, 후렴 자리는 `Hook`), `SongTools.kt`(`SongMatch` 같은 노래 찾기·`Chapters` 긴 영상 구간·`Credits` 만든 사람·`Spoken` 말로 틀기), `SongSheets.kt`(곡 바꾸기·목록 옮기기·기기 넘기기 시트, `FitRows`), `Loudness.kt`(곡마다 음량, `NightVolume`), `Nearby.kt`(같은 와이파이 기기 `Nearby`, 앱 안 업데이트 `Updater` — 릴리스 설명의 versionCode를 읽으니 build.yml의 NOTES 형식을 지키기). 유튜브 목록 새로고침은 `mergeRemote`로(내가 넣고 뺀 곡·사라진 곡 지키기). 화면 id `yt:ver:<영상>:<가수>:<제목>`은 다른 버전
- **유튜브 뮤직이 비는 문제**(6.2.1): 사용자 태블릿(한국)에서는 `Ytm`이 오류 없이 빈 내용을 받아요(로그인 없이는 한국에서 막히는 것으로 추정, 여기 서버에서는 재현 안 됨). 그래서 `Ytm`의 함수는 `orWeb`으로 감싸 비면 `YtWeb.kt`(일반 유튜브)로 가요. **새 `Ytm` 기능을 넣으면 꼭 `YtWeb` 대체 길도 만들고 `WebLiveTest`(`Ytm.webOnly`)로 확인**. 음원 찾기는 `SongMatch.songsOf`(점수제), 성적은 `YTM_BENCH=파일 [YTM_WEB=1]`로 `MatchBench`
- **관심 장르**(6.3): `Taste.kt` — 장르별 후보(`pool`, 일반 유튜브 플레이리스트에서 사흘에 한 번) → `pick`(겹친 곡·자주 듣는 가수 우선, 가진 곡·최근 추천은 빼기). `MainViewModel.forYou`가 장르 3 : 들은 기록 1로 섞어 홈과 훑어듣기에 써요. 한 장르가 잘 맞는지는 `TasteTest`의 실제 시험으로
- **메뉴가 길어지지 않게**(6.3.2): 플레이리스트 ⋯의 가끔 쓰는 건 '곡 정리' 안에, 곡 ⋯의 막기는 '안 듣기' 하나로. 홈은 내용이 있는 줄만 보이고, 데이터 아낄 때는 받아야 하는 줄을 접어요(`rich`). 최근 찾은 말은 검색 칸을 눌렀을 때만
- **노래방이 먹먹하지 않게**(6.3.3): `VocalRemover`는 가운데를 통째로 빼지 않아요. 드럼처럼 넓게 퍼지는 순간음은 남기고(`hit`), 비어 버린 음역은 남은 반주로 채워요(`lift`). 목소리를 더 세게 빼면 다시 먹먹해지니 둘을 같이 보고 고치기
  - 6.3.4(사용자: "고음이 덜빠져", "일본어 카 발음이 잘 안걸러져"): ㅅ은 천천히 커지는지(`listen`), 카·타는 2~5kHz에만 몰렸는지(`findHits`의 `snare`/`hat`)로 드럼과 구별. 세기 세 단계 `SoundFx.karaokeLevel`(반주 살리기·보통·목소리 싹 빼기)
  - 6.3.5(사용자: "다 먹먹해졌어"): 먹먹함은 드럼 크기가 아니라 **고음-저음 균형**으로 재요(`karaokeStaysBright`). `lift`로 옆 악기를 키우고, 모자라면 `lowGain`으로 저음을 같이 낮춰요. 이 방식(가운데 빼기)은 목소리 제거와 음질이 서로 당기는 한계가 있어요 → 더 좋게 하려면 AI 음원 분리
  - 6.3.6(사용자: "랩 음악에서 비트가 흐려져"): 120Hz 아래가 같이 커지면 킥으로 보고 남기기(`kick`), 스네어는 새로 커진 소리만 보고 판단, 저음은 1.5dB 넘게 낮추지 않기
  - 6.4.3(사용자: "너무 먹먹한데"): **새로 설계했어요.** 위의 `lift`·`lowGain`·대역 규칙은 만들어 낸 소리에만 맞아서, 진짜 노래에서는 고음 반주가 8~10dB 줄고 중음은 5dB 커졌어요. 지금은 가운데 성분만 빼고(`findCenter`) 모든 음역이 똑같이 줄게 맞춰요(`balance`). **값을 바꿀 때는 꼭 진짜 노래로 재기**: `tools/karaoke/README.md`. '편안한 이어폰'과 '작게 들어도 풍성하게'도 고음을 깎지 않게 바꿨어요
- **AI 반주**(6.4, 사용자: "1번부터 6번까지 다 구현해봐"): `Separate.kt`(순수 계산: `Fft`·`Mdx`·`StemPack` 저장 형식·`StemMixer`), `OnnxNet.kt`(모델 돌리기, arm64만), `Stems.kt`(모델 내려받기와 sha256 확인·순서·`SplitService` 알림·재생에 끼우는 `StemSink`/`SongAudioRenderer`). 모델은 앱에 넣지 않고 처음 쓸 때 받아요. 나눈 곡은 `filesDir/stems/<영상 id>.stm`(4분에 15~40MB)이고, 있으면 노래방 모드가 저절로 이걸 써요(`Stems.live`일 때 `VocalRemover`는 쉼)
  - 모델 주소나 확인용 값(sha256)을 바꾸면 **앱이 쓰는 그 주소에서 받은 파일**로 값을 재고 `YTM_LIVE=1 gradle testDebugUnitTest --tests '*SeparateTest*'`(`modelsDownload`)를 꼭 돌리기 (6.4에서 다른 곳 파일의 값을 적어 모두 실패했어요)
  - 시험: `AI_DIR=모델·mix.wav·inst.wav 폴더 gradle testDebugUnitTest --tests '*SeparateTest*'`. 재생기에 끼우는 시험(`StemPlaybackTest`, Robolectric)은 `test/**` 브랜치에 push하면 `player-test.yml`이 돌려요
- **귀에 맞추는 소리**(6.4): `Tone.kt`(이어폰 보정 = AutoEq 자료 `assets/earphones.bin` gzip, 내 귀에 맞추기 `fit`, 작게 들어도 풍성하게 `fill`, 리미터 `ToneChain`), 창은 `SoundMore.kt`(`SoundUi.open`: stems·phone·ear), 누르는 동안 원래 소리는 `HoldOriginal`
- **빈틈 보완**(6.4.2, 사용자: "기능들 좀 더 보완해봐"): 악기 볼륨은 곡마다(`Stems.mix`, 설정 `mix_<id>`), 나눠 둔 곡 모아 보기(`StemListSheet`, 제목은 `stem_info`), 노래방 화면은 나가거나 도중에 꺼져도 원래대로(`SoundFx.enterKaraoke`/`leaveKaraoke`, `kara_was`)이고 곡마다 키를 기억(`songkey_<id>`), 이어폰 보정은 이어폰에서만, 새 이어폰의 보정은 한 번만 물어보기(`Tone.guess`), 원래 소리와 비교할 때 크기 맞추기(`Tone.rawGain`)
  - 백업에 설정도 들어가요(`Backup.kt`의 `SettingsBackup`). **새 설정을 만들면 거기에 이름을 적기**
- **6.0 도구**: `Extras6.kt`(끌어서 담기 `DragHub`/`dragSong`, 휴지통 `Trash`, 노래방 화면, `matchLists`)
- **유리 속 빛**: `Glow.kt`(`Modifier.liveGlow`) — iOS 27 시리 구슬 느낌(사용자 요청). 큰 재생 버튼과 재생 막대 테두리에만, 색은 커버에서. 다른 곳에 늘리지 말 것(난잡해져요)
- **5.2 기능**: `More.kt`(조건 목록 `SmartRule`, 신곡 알림 `NewReleases`, 뮤직비디오 `VideoPane`), 홈 커버 끌어 옮기기 `GridDrag`(`Simple.kt`), 안드로이드 오토 목록(`PlaybackService`의 `MediaLibrarySession`), 기기별 이퀄라이저(`AudioFx.onDevicesChanged`), 가사 저장·검색(`Lyrics.find`)
- **기타**: `Spectrum.kt`(FFT), `SoundFx.kt`(소리 효과 스위치·처리기), `SoundDsp.kt`(노래방 목소리 빼기·8D·편안한 이어폰 계산, `gradle testDebugUnitTest`로 확인), `LyricsExtra.kt`(번역·발음), `PlayerWidget.kt`(홈 화면 위젯 4종), `PlayTileService.kt`

## 디자인 원칙 (사용자가 여러 번 조정해서 정해진 것)

- 간결한 미니멀 UI, Apple Music 느낌. 홈에 이것저것 넣지 않기. 난잡해 보이면 싫어해요.
- **5.0 심플 UI**(사용자: "심플한 게 좋다, 색이나 오브젝트가 난잡하지 않게, 리퀴드 글래스는 유지"): 흑백만 쓰고 색은 커버 사진에서만. 홈은 큰 커버 격자(커버 위 유리 재생 버튼), 아래에는 유리 재생 막대 + 탭 세 개(홈·찾기·설정, `Dock`) — 세로 목록만 있던 홈은 "별로", 탭이 없던 배치는 "불편하다"는 반응이었어요. 자주 쓰는 건 엄지가 닿는 아래쪽에. 추천 카드·칩·구분선·그라데이션·커버 콜라주는 쓰지 않아요. 새 기능은 ⋯ 메뉴 안에 넣기. 유리는 떠 있는 버튼·막대·검색 칸·재생 버튼에. **사용자는 주로 태블릿으로 써요.** 태블릿(최소 폭 600dp 이상)은 시안 B(2026-12-22 선택): 가로는 왼쪽 커버 격자 + 오른쪽에 늘 떠 있는 '지금 곡' 옆판(`Tablet.kt`의 `NowSide`, 아래 막대 없음), 세로는 격자 + 아래 긴 재생 막대. 좋아요와 자동 목록은 위 작은 칸(`HomeTiles`), 탭은 아래 가운데(위에 뒀다가 사용자 요청으로 내림). 스포티파이·Apple Music을 섞은 시안은 난잡하다고 접었어요.
- 글꼴은 Pretendard, 자간 살짝 좁게.
- 리퀴드 글래스는 2026-12-22부터 '완전하게': 밝고 맑은 유리 + 가장자리 굴절. **까만 막에 테두리만 두른 모양은 "개짜치는데"라는 반응**이었어요. **유리는 뒤를 어둡게 하면 안 돼요**(사용자 원칙) — 흰빛만 더하고(`GlassSpec.lift`), 뒤가 밝아 글자가 안 읽히면 유리 대신 글자색을 검정으로 바꿔요(`rememberGlassInk`). 글이 많은 메뉴·시트만 예외. 투명 상태는 뒤가 또렷이 비칠수록 좋아해요(5.8에서 흐림·막을 절반 이하로). **전체를 뿌옇게 흐리지 말 것** — 안쪽만 부드럽게(`soft`), 가장자리는 또렷하게 휘게. 균일한 흰 테두리는 "애매하다"는 반응이었어요. 셰이더는 `canvaskit-wasm`으로 PC에서 바로 그려 보며 다듬을 수 있어요(SkSL = AGSL). 유리 뒤로 내용이 실제로 지나가야 해요(목록을 막대 위에서 자르지 말 것).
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
- **화면 사진 테스트는 줄여 주세요**(사용자: "보는 건 내가 할게"). 컴파일이 되면 바로 `main`에 올리고, 화면 점검은 돌리지 않아요(2026-12-22 "화면점검 하지마").
- 실기기 테스트는 사용자가 해요. 확인 못 한 부분은 솔직하게 알려 주세요.
