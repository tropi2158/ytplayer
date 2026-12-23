#!/bin/bash
# 클라우드 세션에 안드로이드 SDK 준비하기 (.claude/settings.json이 세션을 열 때 불러요)
#   기본: 있으면 연결만 하고, 없으면 뒤에서 받아요
#   --wait: 다 받을 때까지 기다려요
# 내 PC에서는 아무것도 하지 않아요. dl.google.com에 접속할 수 있어야 해요.
[ "$CLAUDE_CODE_REMOTE" = "true" ] || exit 0
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
LOG=/tmp/asdk.log
TOOLS=commandlinetools-linux-11076708_latest.zip

ready() { [ -f "$1/platforms/android-35/android.jar" ] && [ -x "$1/build-tools/34.0.0/aapt2" ]; }
link() { echo "sdk.dir=$1" > "$ROOT/android/local.properties"; }

# Maven Central이 있는 파일도 가끔 없다고(404) 해서 빌드가 깨져요. 구글이 둔 복사본에서 받게 해요
mkdir -p ~/.gradle/init.d
cat > ~/.gradle/init.d/central-mirror.gradle <<'G'
def swap = { repos ->
    repos.withType(MavenArtifactRepository).configureEach { r ->
        if (r.url.host in ["repo.maven.apache.org", "repo1.maven.org"]) r.url = "https://maven-central.storage-download.googleapis.com/maven2/"
    }
}
beforeSettings { s -> swap(s.pluginManagement.repositories); swap(s.dependencyResolutionManagement.repositories) }
G

for d in "$ASDK_DIR" "$ANDROID_HOME" /opt/asdk "$HOME/asdk"; do
  if [ -n "$d" ] && ready "$d"; then link "$d"; echo "안드로이드 SDK 준비됨: $d"; exit 0; fi
done

SDK=${ASDK_DIR:-$HOME/asdk}
install_sdk() {
  curl -sSfL -o /tmp/asdk-tools.zip "https://dl.google.com/android/repository/$TOOLS" || return 1
  mkdir -p "$SDK/cmdline-tools" && rm -rf "$SDK/cmdline-tools/latest" "$SDK/cmdline-tools/cmdline-tools"
  unzip -q /tmp/asdk-tools.zip -d "$SDK/cmdline-tools" && mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest" || return 1
  M="$SDK/cmdline-tools/latest/bin/sdkmanager"
  P=()
  if [ -n "$HTTPS_PROXY" ]; then h=${HTTPS_PROXY#*://}; h=${h##*@}; h=${h%/}; P=(--proxy=http "--proxy_host=${h%:*}" "--proxy_port=${h##*:}"); fi
  yes 2> /dev/null | "$M" "${P[@]}" --licenses > /dev/null
  "$M" "${P[@]}" "platforms;android-35" "build-tools;34.0.0" "platform-tools" > /dev/null || return 1
  ready "$SDK" || return 1
  link "$SDK"
  echo "안드로이드 SDK 준비됨: $SDK"
}

if [ "$1" = "--wait" ]; then
  # 뒤에서 받는 중이면 끝날 때까지 기다렸다가 확인해요
  exec 9> /tmp/asdk.lock; flock 9
  if ready "$SDK"; then link "$SDK"; echo "안드로이드 SDK 준비됨: $SDK"; exit 0; fi
  if install_sdk 2> "$LOG"; then exit 0; fi
  echo "안드로이드 SDK를 못 받았어요. 환경의 네트워크 설정에 dl.google.com이 있는지 봐 주세요. 그동안은 test/** 브랜치에 push해 CI로 확인해요."
  tail -5 "$LOG"; exit 1
fi

if ! curl -sSf -m 10 -o /dev/null -I "https://dl.google.com/android/repository/$TOOLS" 2> "$LOG"; then
  echo "안드로이드 SDK가 없고 dl.google.com에도 접속할 수 없어요. 빌드 확인은 test/** 브랜치에 push해 CI로 하고, 사용자에게 환경 네트워크에 dl.google.com을 넣어 달라고 알려 주세요 (README.md)."
  exit 0
fi
( setsid nohup bash "$0" --wait > "$LOG.out" 2>&1 & )
echo "안드로이드 SDK를 뒤에서 받고 있어요(1~3분). 빌드하기 전에: bash tools/setup/cloud.sh --wait"
exit 0
