---
paths:
  - "android/app/src/main/java/com/example/ytplaylist/SoundDsp.kt"
  - "android/app/src/main/java/com/example/ytplaylist/SoundFx.kt"
  - "android/app/src/main/java/com/example/ytplaylist/SoundMore.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Separate.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Stems.kt"
  - "android/app/src/main/java/com/example/ytplaylist/SplitNet.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Tone.kt"
  - "android/app/src/main/java/com/example/ytplaylist/AudioFx.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Loudness.kt"
  - "android/app/src/main/java/com/example/ytplaylist/PlaybackService.kt"
  - "android/app/src/main/java/com/example/ytplaylist/Spectrum.kt"
  - "android/app/src/main/java/com/example/ytplaylist/FeatureSheets.kt"
  - "android/app/src/test/java/com/example/ytplaylist/S*Test.kt"
  - "android/app/src/test/java/com/example/ytplaylist/ToneTest.kt"
  - "tools/karaoke/**"
  - "tools/native/**"
---

# 소리

## 노래방 모드(AI 없이 목소리 빼기)는 꼭 진짜 노래로 재기

`VocalRemover`(`SoundDsp.kt`)는 네 번 고치고도 계속 먹먹했어요. 만들어 낸 시험 소리에만 맞췄기 때문이에요. **값을 바꾸면 `/karaoke-check`로 진짜 노래 점수를 재고, 단위 시험만 보고 올리지 마세요.**

사용자가 한 말(하나를 고치면 다른 게 나빠지니 같이 봐요):

| 버전 | 사용자 말 | 뜻 |
|---|---|---|
| 6.3.2 | "먹먹해져" | 가운데를 다 빼서 드럼·고음이 같이 사라짐 |
| 6.3.3 | "목소리가 너무 남아. 특히 고음이 덜빠져", "일본어 카 발음이 잘 안걸러져" | ㅅ·카를 드럼으로 착각해 남김 |
| 6.3.4~5 | "다 먹먹해졌어", "랩 음악에서 비트가 흐려져" | 고음-저음 균형이 무너짐, 저음을 너무 낮춤 |
| 6.4.2 | "너무 먹먹한데" | 진짜 노래에서 고음 반주 -8~-10dB, 중음 +5dB |

지금(6.4.3) 방식: 주파수로 나눠 가운데 성분만 빼고(`findCenter`), 모든 음역이 똑같이 줄게 맞춰요(`balance`). 킥·스네어·하이햇은 알아보고 남겨요(`findHits`). 카·타는 2~5kHz에만 몰려 있는 걸로 드럼과 구별해요. 목소리가 양옆으로 퍼진 곡은 덜 빠져요 — 이 방식의 한계라, 그런 곡은 AI 반주로.

세기 세 단계는 `SoundFx.karaokeLevel`(반주 살리기·보통·목소리 싹 빼기).

## AI 반주와 악기별 볼륨

- **AI 반주**(6.4, 사용자: "1번부터 6번까지 다 구현해봐"): `Separate.kt`(순수 계산: `Fft`·`Mdx`·`StemPack` 저장 형식·`StemMixer`), `SplitNet.kt`(모델 돌리기, arm64만), `Stems.kt`(모델 내려받기와 sha256 확인·순서·`SplitService` 알림·재생에 끼우는 `StemSink`/`SongAudioRenderer`). 모델은 앱에 넣지 않고 처음 쓸 때 받아요. 나눈 곡은 `filesDir/stems/<영상 id>.stm`(4분에 15~40MB)이고, 있으면 노래방 모드가 저절로 이걸 써요(`Stems.live`일 때 `VocalRemover`는 쉼)
  - 모델 주소나 확인용 값(sha256)을 바꾸면 **앱이 쓰는 그 주소에서 받은 파일**로 값을 재고 `YTM_LIVE=1 gradle testDebugUnitTest --tests '*SeparateTest*'`(`modelsDownload`)를 꼭 돌리기 (6.4에서 다른 곳 파일의 값을 적어 모두 실패했어요)
  - 시험: `AI_DIR=모델·mix.wav·inst.wav 폴더 gradle testDebugUnitTest --tests '*SeparateTest*'`. 재생기에 끼우는 시험(`StemPlaybackTest`, Robolectric)은 `test/**` 브랜치에 push하면 `player-test.yml`이 돌려요
- **저절로 만들기**(6.6, 사용자: "반주 자동으로 만들기"): 설정 `stem_auto`. `PlaybackService.makeStems`가 곡이 바뀌고 5초 뒤 지금·다음 곡을 `Stems.auto`에. 조용히 만들고(알림·오류 안내 없음), 데이터에서는 저장된 곡만, 절전·배터리 20% 아래면 쉬고, 저절로 만든 것만 2GB에서 오래된 것부터 지워요. 직접 누른 게 먼저예요
- **만드는 중에도 듣기**(6.6, 사용자: "아직 느려"): 2개로 나눌 때는 `StemPack.Writer`가 쓰는 족족 `Reader(file, writer)`로 읽어요(`Stems.growing`). 아직 없는 곳은 원래 소리. STFT·리샘플·저장은 `Cores.each`로 여러 코어에
- WAV처럼 압축 안 된 소리는 되감으면 재생기가 곡 바뀜을 늦게 알려요(Media3 1.4.1). 시험에서만 생기고 유튜브 노래(opus·aac)는 괜찮아요

## 그 밖

- **귀에 맞추는 소리**(6.4): `Tone.kt`(이어폰 보정 = AutoEq 자료 `assets/earphones.bin` gzip, 내 귀에 맞추기 `fit`, 작게 들어도 풍성하게 `fill`, 리미터 `ToneChain`), 창은 `SoundMore.kt`(`SoundUi.open`: stems·phone·ear), 누르는 동안 원래 소리는 `HoldOriginal`
- 소리 효과를 새로 만들면 고음이 깎이지 않는지 재고, `effectsOn`(`Ux.kt`)에 이름을 적어요. 소리 창 맨 위에 켜진 효과가 보여요
