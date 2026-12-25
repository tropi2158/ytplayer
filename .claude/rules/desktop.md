---
paths:
  - "desktop/**"
---

# PC 버전 메모

모두 `desktop/src/main/kotlin/com/example/playlist/` 안에 있어요. 지금 1.4.0. 안드로이드 6.x를 나눠서 옮기는 중이에요(사용자: "6.6.1 버전을 pc로", 2026-12-25).

- 1.4.0에서 옮김: 음원 찾기(`Music.kt`·`MusicUi.kt`, 노래·가수·앨범 찾기, 음원 버전 바꾸기, 사라진 곡). `Net·Ytm·YtWeb·SongTools·TitleClean`은 **안드로이드 파일을 그대로** 써요(`build.gradle.kts`의 `shared`) → 이 파일들에 안드로이드 전용 코드를 넣지 말 것. 새로 기대는 게 생기면 `com/example/ytplaylist/Shared.kt`에 이어 줘요.
- 남음: 노래방·AI 반주(JavaFX Media는 소리를 만질 수 없어 **재생 엔진부터 바꿔야** 해요), 음악 앱 홈, 6.x 디자인, 나머지 기능.
- PC 컴파일은 `test/**`에 올리면 `desktop-check.yml`이 확인해요(로컬은 JitPack이 막혀 안 돼요).

- 창은 `undecorated` + 자체 제목줄(`Main.kt`의 `AppTitleBar`, `ResizeEdges`). 창 맨 위 32dp는 끌기 영역이라 거기에 버튼을 두지 마세요.
- 모바일에 기능을 넣으면 PC에도 맞춰 달라는 경우가 많아요(라디오, 제목 정리, 추천 줄, 비주얼라이저 등 이미 이식됨).
- PC는 한 곳만 바뀌어도 창 전체를 다시 그려요. 큰 `.blur()`를 움직이는 그림에 걸거나 매 프레임 상태를 바꾸지 마세요 → `rememberPacedClock`, `LocalMotion`, `BlurredArt`.
