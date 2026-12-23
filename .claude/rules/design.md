---
paths:
  - "android/app/src/main/java/com/example/ytplaylist/Simple.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Home.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Library.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Player.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Sheets.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Components.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Glass.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Liquid.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Glow.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Moves.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Morph.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Motion.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Ios.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Tablet.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Listen.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Shorts.kt"
  - "android/app/src/main/java/com/example/ytplaylist/FeatureSheets.kt"
  - "android/app/src/main/java/com/example/ytplaylist/SoundMore.kt"
  - "android/app/src/main/java/com/example/ytplaylist/SongSheets.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Tools.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Extras6.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Theme.kt"
  - "desktop/src/main/kotlin/**/*.kt"
---

# 디자인 원칙

사용자가 여러 번 조정해서 정해진 것들이에요.

- 간결한 미니멀 UI, Apple Music 느낌. 홈에 이것저것 넣지 않기. 난잡해 보이면 싫어해요.
- **5.0 심플 UI**(사용자: "심플한 게 좋다, 색이나 오브젝트가 난잡하지 않게, 리퀴드 글래스는 유지"): 흑백만 쓰고 색은 커버 사진에서만. 홈은 큰 커버 격자(커버 위 유리 재생 버튼), 아래에는 유리 재생 막대 + 탭 세 개(홈·찾기·설정, `Dock`) — 세로 목록만 있던 홈은 "별로", 탭이 없던 배치는 "불편하다"는 반응이었어요. 자주 쓰는 건 엄지가 닿는 아래쪽에. 추천 카드·칩·구분선·그라데이션·커버 콜라주는 쓰지 않아요. 새 기능은 ⋯ 메뉴 안에 넣기. 유리는 떠 있는 버튼·막대·검색 칸·재생 버튼에. **사용자는 주로 태블릿으로 써요.** 태블릿(최소 폭 600dp 이상)은 시안 B(2026-12-22 선택): 가로는 왼쪽 커버 격자 + 오른쪽에 늘 떠 있는 '지금 곡' 옆판(`Tablet.kt`의 `NowSide`, 아래 막대 없음), 세로는 격자 + 아래 긴 재생 막대. 좋아요와 자동 목록은 위 작은 칸(`HomeTiles`), 탭은 아래 가운데(위에 뒀다가 사용자 요청으로 내림). 스포티파이·Apple Music을 섞은 시안은 난잡하다고 접었어요.
- 글꼴은 Pretendard, 자간 살짝 좁게.
- 리퀴드 글래스는 2026-12-22부터 '완전하게': 밝고 맑은 유리 + 가장자리 굴절. **까만 막에 테두리만 두른 모양은 "개짜치는데"라는 반응**이었어요. **유리는 뒤를 어둡게 하면 안 돼요**(사용자 원칙) — 흰빛만 더하고(`GlassSpec.lift`), 뒤가 밝아 글자가 안 읽히면 유리 대신 글자색을 검정으로 바꿔요(`rememberGlassInk`). 글이 많은 메뉴·시트만 예외. 투명 상태는 뒤가 또렷이 비칠수록 좋아해요(5.8에서 흐림·막을 절반 이하로). **전체를 뿌옇게 흐리지 말 것** — 안쪽만 부드럽게(`soft`), 가장자리는 또렷하게 휘게. 균일한 흰 테두리는 "애매하다"는 반응이었어요. 셰이더는 `canvaskit-wasm`으로 PC에서 바로 그려 보며 다듬을 수 있어요(SkSL = AGSL). 유리 뒤로 내용이 실제로 지나가야 해요(목록을 막대 위에서 자르지 말 것).
- 테두리·옅은 배경 색은 `Color.White.copy(...)` 대신 `subtle(alpha)`를 써야 밝은 테마에서도 보여요.
- 빈 화면/오류/못 찾음은 `EmptyState(icon, title, desc)`로 통일.
- 애니메이션은 역동적이고 이어지는 느낌(스프링, 스태거, 공유 전환).
- 기존 UI를 크게 뜯어고치지 말고 다듬는 방향을 선호해요.

## 화면 부품

- **iOS 27 키트 부품**: `Ios.kt` — `Switch`·`Slider`·`TextButton`·`AlertDialog`·`DropdownMenu`·`ModalBottomSheet` 등을 material3와 **같은 이름**으로 다시 만든 것. `material3.*`로 가져오면 이 부품이 쓰이고, 이름을 콕 집어 import하면 Material 모양이 나와요. 탭 화면은 `TabPage`, 묶음은 `InsetGroup`/`InsetRow`, 고르기는 `Segmented` (PC도 같은 이름의 `Ios.kt`, 묶음은 `InsetSection`)
- **디자인**: `Liquid.kt`(리퀴드 글래스 엔진: `Backdrop`/`StackBackdrop`, AGSL 셰이더, `GlassSpecs`, `Modifier.liquidGlass`, 다른 창용 `rememberSceneSnapshot`, 젤리 손맛 `Gel`, 기울기 빛), `Glass.kt`(`GlassSurface`, 앨범 아트 배경 `ArtBackground`, `subtle()`, `sheetColor()`), `Motion.kt`(`expandStagger`, 오버슈트), `Morph.kt`(미니→전체 아트 모핑, `AlbumAccent`), `TitleClean.kt`(제목·가수 정리)
- **이어지는 유리**(5.6): `Liquid.kt`의 `GlassPair`/`Modifier.liquidPair` — 유리 두 장을 한 셰이더로 그려 가까워지면 물방울처럼 합쳐져요. `Simple.kt`의 `Dock`이 탭과 재생 막대를 이걸로 그리고, 목록을 내리면 접혀요(`fold`, 설정 `barFold`). 안의 `MiniPlayer`는 `bare`로 유리 없이 올라가요. 재생 화면 뒤에는 커버 빛 `CoverSpill`(`Glass.kt`)
- **애플식 움직임**(5.9): `Moves.kt` — 누름은 물결 대신 `SpringPress`(앱 전체 `LocalIndication`)·`springClick`(칸 통째로), 끝은 `rubberBand`(`fadeUnderStatusBar`에 포함), 누른 커버에서 자라나는 화면 `Zoom`, 재생 막대·옆판이 그대로 커지는 재생 화면 `RectMorph`+`ArtMorph.bar`, 아이콘 `popOn`·`rememberSlideKick`. 뒤로 밀기는 손가락을 따라와요(`PredictiveBackHandler`, `SeekableTransitionState`)
- **유리 속 빛**: `Glow.kt`(`Modifier.liveGlow`) — iOS 27 시리 구슬 느낌(사용자 요청). 큰 재생 버튼과 재생 막대 테두리에만, 색은 커버에서. 다른 곳에 늘리지 말 것(난잡해져요)
- 모바일 유리는 조각마다 뒤 화면을 다시 그려요. 흐림이 큰 판은 1/3 크기로 그려 흐리고, 배경은 1초 20번만 움직여요(`rememberDrift`). 화면 전체에 `.blur()`를 걸지 마세요.
