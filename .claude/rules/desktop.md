---
paths:
  - "desktop/**"
---

# PC 버전 메모

모두 `desktop/src/main/kotlin/com/example/playlist/` 안에 있어요. 지금 1.5.0. 안드로이드 6.x를 나눠서 옮기는 중이에요(사용자: "6.6.1 버전을 pc로", 2026-12-25).

- 1.4.0에서 옮김: 음원 찾기(`Music.kt`·`MusicUi.kt`, 노래·가수·앨범 찾기, 음원 버전 바꾸기, 사라진 곡). `Net·Ytm·YtWeb·SongTools·TitleClean`은 **안드로이드 파일을 그대로** 써요(`build.gradle.kts`의 `shared`) → 이 파일들에 안드로이드 전용 코드를 넣지 말 것. 새로 기대는 게 생기면 `com/example/ytplaylist/Shared.kt`에 이어 줘요.
- 1.5.0에서 옮김: 목소리 끄기(`Backing.kt` 화면·순서, `BackingMaker.kt` 계산). JavaFX Media는 재생 중에 소리를 만질 수 없어서 **목소리를 뺀 wav를 만들어 두고** `Engine.swapSource()`로 같은 자리부터 바꿔 틀어요. `Separate·SoundDsp`도 안드로이드 파일 그대로, 모델만 ONNX(`onnxruntime` 윈도우용만 골라 담음).
- `desktop.yml`의 "Check backing track"이 설치본의 자바로 진짜 모델을 돌려 봐요. `test/pc*`에서도 돌아요(내보내기는 main만).
- 남음: 악기별 볼륨, 키 바꾸기·울림·이어폰 보정, 만드는 중에 듣기, 음악 앱 홈, 6.x 디자인, 나머지 기능.
- PC 컴파일은 `test/**`에 올리면 `desktop-check.yml`이 확인해요(로컬은 JitPack이 막혀 안 돼요).

- 창은 `undecorated` + 자체 제목줄(`Main.kt`의 `AppTitleBar`, `ResizeEdges`). 창 맨 위 32dp는 끌기 영역이라 거기에 버튼을 두지 마세요.
- 모바일에 기능을 넣으면 PC에도 맞춰 달라는 경우가 많아요(라디오, 제목 정리, 추천 줄, 비주얼라이저 등 이미 이식됨).
- PC는 한 곳만 바뀌어도 창 전체를 다시 그려요. 큰 `.blur()`를 움직이는 그림에 걸거나 매 프레임 상태를 바꾸지 마세요 → `rememberPacedClock`, `LocalMotion`, `BlurredArt`.
