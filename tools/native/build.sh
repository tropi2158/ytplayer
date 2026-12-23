#!/bin/bash
# AI 반주의 네이티브 파일 만들기 → android/app/src/main/jniLibs/arm64-v8a
# 쓰는 법: NDK=안드로이드_NDK_폴더 tools/native/build.sh
set -e
V=3.6.2; HERE=$(cd "$(dirname "$0")" && pwd); OUT=$HERE/../../android/app/src/main/jniLibs/arm64-v8a; W=$(mktemp -d); mkdir -p "$OUT"
curl -sSfL -o $W/a.zip https://github.com/alibaba/MNN/releases/download/$V/mnn_${V}_android_armv7_armv8_cpu_opencl_vulkan.zip
curl -sSfL -o $W/s.tgz https://github.com/alibaba/MNN/archive/refs/tags/$V.tar.gz
unzip -qj $W/a.zip '*/arm64-v8a/libMNN.so' '*/arm64-v8a/libc++_shared.so' -d "$OUT"; tar xzf $W/s.tgz -C $W
"$NDK"/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang++ -O2 -std=c++17 -shared -fPIC -fvisibility=hidden -Wl,-z,max-page-size=16384 -Wl,--gc-sections -s \
  -I $W/MNN-$V/include "$HERE/split.cpp" -o "$OUT/libsplit.so" -L "$OUT" -lMNN
rm -r $W; ls -l "$OUT"; (cd "$OUT" && sha256sum *)
