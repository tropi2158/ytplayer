---
name: stems-speed
description: AI 반주 속도를 더 올리기(엔진은 6.5.0에서 MNN으로 바꿨어요). 사용자가 반주 만들기가 느리다고 하거나 속도 작업을 이어 하자고 할 때 써요.
---

# AI 반주 속도 이어서 하기

6.5.0에서 엔진을 MNN으로 바꿨어요(`SplitNet.kt`, `tools/native/`, 모델은 `ai-models` 릴리스, 스레드 수는 `ThreadPick`). 먼저 사용자에게 태블릿에서 얼마나 걸리는지 물어봐요.

- 엔진 다시 빌드: `NDK=NDK폴더 tools/native/build.sh`. `test/**`에 push하면 `arm-bench`가 ARM에서 시간과 오차를 재요
- 모델을 바꾸려면 `ai-models.yml`에서 새 파일 이름으로 올려요(덮어쓰지 않기, **`latest`로 표시하지 않기**). 앱 주소에서 받아 sha256을 재요

6.6.0에서 STFT·저장을 여러 코어로 나누고, 만든 데까지 바로 들리게 했어요(처음부터 순서대로).

남은 것:

1. 듣고 있는 자리부터 나누기(`Pcm`에 자리를 골라 적기가 필요)
2. 안 쓰는 x86 `libtranslate_jni.so`를 빼 APK 줄이기
