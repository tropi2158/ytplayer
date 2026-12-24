---
paths:
  - "android/app/src/main/java/com/example/ytplaylist/DataGuard.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Ytm.kt"
  - "android/app/src/main/java/com/example/ytplaylist/YtWeb.kt"
  - "android/app/src/main/java/com/example/ytplaylist/YtRepo.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Taste.kt"
  - "android/app/src/main/java/com/example/ytplaylist/SongTools.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Nearby.kt"
  - "android/app/src/main/java/com/example/ytplaylist/PinnedDownloader.kt"
  - "android/app/src/main/java/com/example/ytplaylist/DownloadService.kt"
  - "android/app/src/main/java/com/example/ytplaylist/MainViewModel.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Listen.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Lyrics.kt"
  - "android/app/src/test/java/com/example/ytplaylist/*Live*.kt"
  - "android/app/src/test/java/com/example/ytplaylist/MatchBench.kt"
  - "android/app/src/test/java/com/example/ytplaylist/TasteTest.kt"
---

# 유튜브와 데이터 쓰기

- **6.2 데이터 규칙**(사용자: "데이터 환경에서는 저장된 곡만 재생, 저장된 곡은 데이터를 쓰지 않게"): `DataGuard.kt` — 데이터에서는 `savedOnly`. 저절로 하는 요청을 새로 넣으면 **꼭 `if (DataGuard.savedOnly) return`**을 먼저. 스트림은 `YtResolver`가, 그림은 `DataGuard.Images`가 막고, 저장 안 된 곡은 `PlaybackService.hop`이 저장된 곡으로 넘겨요. 저장할 때 커버·가사(`lrc/`)·건너뛸 구간도 같이 받아요(`PinnedDownloader.extras`)
  - **직접 누른 건 막지 않기**(6.3.1, 사용자: "데이터 상태에서는 아무것도 못하는데"): 누른 곡은 `DataGuard.allow` → `canPlay`, 찾기·가수 화면 그림은 `DataGuard.Browse()`, 데이터를 꽤 쓰는 일은 `vm.spend`로 한 번 묻기, '데이터로 다 쓰기'는 `usePass`(와이파이에서 저절로 꺼짐). 홈에는 `DataLine`과 저장된 곡 줄
- **유튜브 뮤직이 비는 문제**(6.2.1): 사용자 태블릿(한국)에서는 `Ytm`이 오류 없이 빈 내용을 받아요(로그인 없이는 한국에서 막히는 것으로 추정, 여기 서버에서는 재현 안 됨). 그래서 `Ytm`의 함수는 `orWeb`으로 감싸 비면 `YtWeb.kt`(일반 유튜브)로 가요. **새 `Ytm` 기능을 넣으면 꼭 `YtWeb` 대체 길도 만들고 `WebLiveTest`(`Ytm.webOnly`)로 확인**. 음원 찾기는 `SongMatch.songsOf`(점수제). 한글 제목 영상의 영어·일본어 원곡(6.5, 사용자: "원본 음원이 안찾아지는거라")은 ① 유튜브가 소리로 알아낸 곡명(`YtWeb.credit`) ② 검색 위쪽에 몰린 가수(`lead`)로 같은 가수를 알아보고, 길이만 맞으면 체크하지 않은 후보(`cross`)로. 요청은 `par`로 한꺼번에(사용자: "느리고"), `YtWeb`은 동시에 8개까지. **막힌 길을 차례로 기다리지 않기**(6.6.1, 사용자: "음원 찾기도 느리긴 해"): `orWeb`은 모를 때 둘 다 먼저 보내고, `known`은 `mixAlive` 확인 뒤에만. field mask는 양만 줄고 시간은 같아서 안 써요. 성적은 `YTM_BENCH=파일 [YTM_WEB=1]`로 `MatchBench`
- **관심 장르**(6.3): `Taste.kt` — 장르별 후보(`pool`, 일반 유튜브 플레이리스트에서 사흘에 한 번) → `pick`(겹친 곡·자주 듣는 가수 우선, 가진 곡·최근 추천은 빼기). `MainViewModel.forYou`가 장르 3 : 들은 기록 1로 섞어 홈과 훑어듣기에 써요. 한 장르가 잘 맞는지는 `TasteTest`의 실제 시험으로
