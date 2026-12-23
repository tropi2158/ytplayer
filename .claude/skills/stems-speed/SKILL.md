---
name: stems-speed
description: 멈춰 있는 AI 반주 속도 올리기 작업 이어서 하기(모델 엔진을 ONNX Runtime에서 MNN으로 바꾸기). 사용자가 반주 만들기가 느리다고 하거나 속도 작업을 이어 하자고 할 때 써요.
---

# AI 반주 속도 이어서 하기

`test/stems` 브랜치에 엔진 부분까지 끝나 있어요. 잰 값은 `docs/HANDOFF.md`에 있어요. 앱 코드는 아직 옛 엔진(`OnnxNet.kt`)을 써요.

## 시작

```bash
git fetch origin test/stems && git log --oneline origin/main..origin/test/stems
git diff --stat origin/main...origin/test/stems
```

브랜치는 6.4.3보다 앞에서 갈라졌을 수 있으니, `main`에서 새로 시작해 필요한 파일(`tools/native`, `tools/bench`, `jniLibs`, `arm-bench.yml`)만 가져와요:
`git checkout origin/test/stems -- tools/native tools/bench android/app/src/main/jniLibs .github/workflows/arm-bench.yml`

## 만들어 둔 다리 (`tools/native/split.cpp` → `libsplit.so`)

JNI 클래스 `com.example.ytplaylist.SplitNet`의 정적 함수 셋이에요. 이름과 모양을 꼭 맞춰요.

- `open(path: String, bins: Int, times: Int, threads: Int): Long`
- `run(handle: Long, in: ByteBuffer, out: ByteBuffer): Int` — 둘 다 direct 버퍼
- `close(handle: Long)`

다시 빌드: `NDK=NDK폴더 tools/native/build.sh` (MNN 3.6.2를 받아요)

## 남은 일 (순서대로)

1. **모델 올리기**: `.onnx` 세 개를 `.mnn`으로 바꿔 따로 릴리스(예: `ai-models`)에 올려요. **`latest`로 표시하지 않기** — 앱 받는 링크가 깨져요.
   `mnnconvert -f ONNX --modelFile X.onnx --MNNModel X.mnn --bizCode ytplayer --fp16` (`pip install MNN==3.6.2`)
   x86 러너에서는 변환이 실패했고 `ubuntu-24.04-arm` 러너에서는 됐어요. 크기는 반쯤(약 15·11·15MB).
   클라우드 세션은 태그를 push하지 못하니 CI에서 `gh release create`로 만들어요.
2. **앱에 끼우기**: `SplitNet.kt`를 만들어 `Stems.kt`가 쓰게 하고, `onnxruntime-android`는 빼요. JVM용은 시험에만(`testImplementation`) 남겨요.
3. **주소와 sha256**: 올린 그 주소에서 다시 받아 값을 재고 `modelsDownload` 시험을 돌려요. (6.4에서 다른 곳 값을 적어 전부 실패했어요)
4. **옛 모델 지우기**: `filesDir/ai`의 `.onnx`를 지워요. 이미 나눠 둔 곡(`filesDir/stems/*.stm`)은 그대로 써야 해요.
5. **스레드 수**: 처음 몇 조각의 시간을 재서 기기에 맞게 골라요.
6. **앞뒤 계산 겹치기**: STFT·되돌리기를 모델 도는 동안 다른 스레드에서 해요.
7. 여유가 되면: 듣고 있는 자리부터 나눠 바로 들리게(저장 형식 `StemPack`에 조각 번호가 필요), 안 쓰는 x86 `libtranslate_jni.so`를 빼 APK 줄이기.
8. `test/**`에 push해 `StemPlaybackTest`(player-test.yml)와 `arm-bench`가 통과하면 `/release`.

걸린 시간은 서버 값이에요. 태블릿에서 얼마나 빨라졌는지는 사용자에게 물어봐요.
