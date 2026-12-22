#!/usr/bin/env bash
# 에뮬레이터(pixel_6, 1080x2400, 420dpi)에서 앱 화면을 찍어요. ui-check.yml 이 불러요.
# 시험용 목록(ui-seed.xml)을 미리 넣어 둬서 늘 같은 화면이 나와요.
set -u
mkdir -p shots
PKG=com.example.ytplaylist
BAD=0
# 찍기 전에 우리 앱이 맨 앞인지 확인해요. 다른 창(예: 런처 응답 없음)이 가리면 사진이 쓸모없으니 실패로 알려요
shot() {
  sleep "${2:-2}"
  local focus; focus=$(adb shell dumpsys window | grep -m1 mCurrentFocus)
  # 런처 '응답 없음' 창이면 '기다리기'를 눌러 치우고 이어 가요
  case "$focus" in *"Application Not Responding"*) adb shell input tap 380 978; sleep 2; focus=$(adb shell dumpsys window | grep -m1 mCurrentFocus);; esac
  case "$focus" in *"Application Not Responding"*|*"Application Error"*) BAD=1; echo "covered at $1: $focus";; *"$PKG"*|*"Pop-Up Window"*|*"PopupWindow"*) ;; *) BAD=1; echo "not our window at $1: $focus";; esac
  adb exec-out screencap -p > "shots/$1.png"
}
# 그래픽 카드가 없는 에뮬레이터가 버티도록 720x1600으로 그려요 (배치는 pixel_6 와 같음). 좌표는 1080x2400 기준으로 적어요
s() { echo $(( $1 * 2 / 3 )); }
tap() { adb shell input tap $(s $1) $(s $2); }
back() { adb shell input keyevent BACK; sleep "${1:-1}"; }
hold() { adb shell input motionevent DOWN $(s $1) $(s $2); }
move() { adb shell input motionevent MOVE $(s $1) $(s $2); }
up() { adb shell input motionevent UP $(s $1) $(s $2); }
drag() { adb shell input swipe $(s $1) $(s $2) $(s $3) $(s $4) "${5:-400}"; }
# 애니메이션을 켜고 6초 동안 한 프레임에 걸린 시간 재기 (그래픽 카드가 없어서 절대값은 크고, 버전끼리 비교용)
perf() {
  adb shell settings put global animator_duration_scale 1; sleep 2
  adb shell dumpsys gfxinfo $PKG reset >/dev/null; sleep 6
  { echo "== $1"; adb shell dumpsys gfxinfo $PKG | grep -E "Total frames|50th percentile|90th percentile"; } | tee -a shots/perf.txt
  adb shell settings put global animator_duration_scale 0; sleep 2
}
finish() {
  # 앱이 죽었으면 실패로 알려요 (셰이더처럼 네이티브에서 죽은 것도)
  adb logcat -d -b crash > shots/crash-native.txt
  adb logcat -d -s AndroidRuntime:E > shots/crash.txt
  if grep -q "FATAL EXCEPTION" shots/crash.txt; then cat shots/crash.txt; exit 1; fi
  adb logcat -d -s ActivityManager:E | grep -A3 "ANR in $PKG" > shots/anr.txt && { cat shots/anr.txt; exit 1; }
  adb shell pidof $PKG || exit 1
  exit $BAD
}

adb install -r android/app/build/outputs/apk/debug/app-debug.apk || exit 1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb push .github/ui-seed.xml /data/local/tmp/yt.xml
adb shell "run-as $PKG mkdir -p shared_prefs; run-as $PKG cp /data/local/tmp/yt.xml shared_prefs/yt.xml"
adb shell cmd uimode night yes
adb shell settings put global hide_error_dialogs 1; adb shell wm size 720x1600; adb shell wm density 280; sleep 15; adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
# 부팅 직후 느린 런처가 띄우는 '응답 없음' 창이 화면을 가리지 않게 (우리 앱의 ANR은 로그로 확인)
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity
BAR=2203
# 탭 가운데: 홈 160 · 찾기 412 · 보관함 667 · 설정 920
shot 01-home 10
tap 790 365; shot 02-list 4
adb shell "am start -a android.intent.action.VIEW -d 'playlist://shuffle' -n $PKG/.MainActivity"
shot 03-list-mini 8
[ "${1:-}" = perf ] && finish
drag 540 1700 540 800 500; shot 04-list-scrolled 3
drag 540 800 540 2000 200; sleep 2
back 2; shot 05-home-mini 3
drag 540 1600 540 600 500; shot 06-home-folded 3
drag 540 700 540 2000 200; sleep 2
tap 412 $BAR; shot 07-search 4
tap 667 $BAR; shot 08-library 4
tap 920 $BAR; shot 09-settings 3
tap 540 420; shot 10-settings-sub 3
back 2; tap 160 $BAR; sleep 2
tap 400 2030; shot 11-player 7
drag 540 1700 540 700 500; shot 12-player-lyrics 3
drag 540 700 540 2000 300; sleep 1; drag 540 700 540 2200 200; shot 13-player-closed 3
adb shell cmd uimode night no; shot 14-light-home 5
tap 790 365; shot 15-light-list 4
back 2; adb shell cmd uimode night yes; sleep 3
# ----- 태블릿 (1280x800dp 가로 / 800x1280dp 세로) -----
t() { adb shell input tap $1 $2; }
adb shell wm size 1600x1000; adb shell wm density 200; sleep 8
shot 20-tab-home 4
t 150 495; shot 21-tab-list 4
t 150 211; shot 22-tab-library 4
t 150 149; shot 23-tab-search 4
t 150 86; sleep 2; t 480 900; shot 24-tab-player 6
back 3
adb shell wm size 1000x1600; sleep 8; shot 25-tab-portrait 4
finish
