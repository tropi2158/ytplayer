---
name: karaoke-check
description: 노래방 모드(AI 없이 목소리 빼기)를 진짜 노래로 재기. SoundDsp.kt의 VocalRemover를 고쳤거나, 사용자가 먹먹하다·목소리가 남는다·비트가 흐려진다고 할 때 써요.
---

# 노래방 소리 재기

만들어 낸 소리로만 맞춰서 네 번 연속 실패했어요. 고치기 **전**과 **후**를 같은 노래로 재서 비교해요.

1. 노래 준비 (처음 한 번). 저장소 밖 폴더에 두고 올리지 않아요.
   ```bash
   pip install --break-system-packages numpy scipy onnxruntime
   python3 tools/karaoke/make_refs.py /tmp/songs 노래1.mp3 노래2.wav
   ```
   노래가 없으면 `tools/karaoke/README.md`의 시험 노래를 받아요.
2. 재기
   ```bash
   (cd android && REAL_DIR=/tmp/songs ./gradlew testDebugUnitTest --tests '*karaokeOnRealSongs*' > /tmp/g.log 2>&1; grep -E "^e:|BUILD|FAILED" /tmp/g.log)
   python3 tools/karaoke/score.py /tmp/songs
   ```
   gradle이 "UP-TO-DATE"라며 건너뛰면 `--rerun`을 붙여요.
3. 보는 법

   | 값 | 좋은 쪽 | 나쁘면 사용자가 하는 말 |
   |---|---|---|
   | 고음-중음 | 0에 가깝게 | "먹먹해" |
   | 목소리 | 낮을수록(-15dB쯤) | "목소리가 남아", "고음이 덜 빠져" |
   | 반주 중음·고음 | 0에 가깝게 | "비트가 흐려져" |

   하나만 좋아지고 다른 게 나빠지면 고친 게 아니에요. 평균 말고 노래마다 봐요.
4. `gradle … --tests '*SoundDspTest*'`로 드럼·카 발음 시험까지 통과하면 끝이에요.

점수가 좋아도 이어폰으로 들은 느낌은 사용자만 알아요. 그렇게 말해 주세요.
