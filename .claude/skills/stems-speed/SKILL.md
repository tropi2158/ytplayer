---
name: stems-speed
description: AI 반주 속도를 더 올리기(엔진은 6.5.0에서 MNN으로 바꿨어요). 사용자가 반주 만들기가 느리다고 하거나 속도 작업을 이어 하자고 할 때 써요.
---

# AI 반주 속도 이어서 하기

6.5.0에서 엔진을 MNN으로 바꿨어요(`SplitNet.kt`, `tools/native/`, 모델은 `ai-models` 릴리스, 스레드 수는 `ThreadPick`). 먼저 사용자에게 태블릿에서 얼마나 걸리는지 물어봐요.

- 엔진 다시 빌드: `NDK=NDK폴더 tools/native/build.sh`. `test/**`에 push하면 `arm-bench`가 ARM에서 시간과 오차를 재요
- 모델을 바꾸려면 `ai-models.yml`에서 새 파일 이름으로 올려요(덮어쓰지 않기, **`latest`로 표시하지 않기**). 앱 주소에서 받아 sha256을 재요

남은 것:

1. 앞뒤 계산 겹치기: STFT·되돌리기를 모델 도는 동안 다른 스레드에서
2. 듣고 있는 자리부터 나눠 바로 들리게(저장 형식 `StemPack`에 조각 번호가 필요)
3. 안 쓰는 x86 `libtranslate_jni.so`를 빼 APK 줄이기
