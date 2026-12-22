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
  local focus; focus=$(adb shell dumpsys window | grep mCurrentFocus | tr "\n" " ")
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
t() { adb shell input tap $1 $2; }
# 사용자는 태블릿으로 써요: 가로(1280x800dp)부터
adb shell wm size 1600x1000; adb shell wm density 200; sleep 14
shot 20-listen-home 14
drag2() { adb shell input swipe $1 $2 $3 $4 $5; }
drag2 500 800 500 250 500; shot 21-listen-down 5
t 660 72; sleep 2; shot 22-library 5
t 560 72; sleep 2; t 400 160; sleep 2; adb shell input text IU; shot 23-suggest 6; adb shell input keyevent 66; shot 24-search 9; back 2
t 330 215; shot 25-artists 9
t 300 290; shot 26-artist-page 10
drag2 500 800 500 200 500; shot 27-artist-down 5
back 4; shot 28-back 2
adb shell "am start -a android.intent.action.VIEW -d 'playlist://shuffle' -n $PKG/.MainActivity"
t 440 72; shot 29-home-playing 12
adb shell cmd uimode night no; shot 30-home-light 6; adb shell cmd uimode night yes; sleep 3
adb shell wm size 1000x1600; sleep 8; shot 31-portrait 5
adb shell wm size 720x1600; adb shell wm density 280; sleep 8; shot 32-phone 5
finish
