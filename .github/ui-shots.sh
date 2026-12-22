#!/usr/bin/env bash
# 에뮬레이터(pixel_6, 1080x2400, 420dpi)에서 앱 화면을 찍어요. ui-check.yml 이 불러요.
set -u
mkdir -p shots
PKG=com.example.ytplaylist
BAD=0
# 찍기 전에 우리 앱이 맨 앞인지 확인해요. 다른 창(예: 런처 응답 없음)이 가리면 사진이 쓸모없으니 실패로 알려요
shot() {
  sleep "${2:-2}"
  local focus; focus=$(adb shell dumpsys window | grep -m1 mCurrentFocus)
  case "$focus" in *"Application Not Responding"*|*"Application Error"*) BAD=1; echo "covered at $1: $focus";; *"$PKG"*|*"Pop-Up Window"*) ;; *) BAD=1; echo "not our window at $1: $focus";; esac
  adb exec-out screencap -p > "shots/$1.png"
}
tap() { adb shell input tap "$1" "$2"; }

adb install -r android/app/build/outputs/apk/debug/app-debug.apk || exit 1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb shell cmd uimode night yes
# 부팅 직후 느린 런처가 띄우는 '응답 없음' 창이 화면을 가리지 않게 (우리 앱의 ANR은 아래에서 로그로 확인)
adb shell settings put global hide_error_dialogs 1
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity
shot 00-onboarding 6
# 안내 4쪽 넘기기
for _ in 1 2 3 4; do tap 540 2177; sleep 1; done
BAR=2203
shot 01-home 3
perf() { adb shell dumpsys gfxinfo $PKG reset >/dev/null; sleep 6; { echo "== $1"; adb shell dumpsys gfxinfo $PKG | grep -E "Total frames|50th|90th|50th gpu|90th gpu"; } | tee -a shots/perf.txt; }
perf home
# 여기서 이미 꺼졌으면 로그만 남기고 바로 끝내요
if ! adb shell pidof $PKG >/dev/null; then adb logcat -d -b crash > shots/crash.txt; adb logcat -d | grep -E "ActivityManager|DEBUG|libc|AndroidRuntime|HWUI|OpenGLRenderer|skia" | tail -300 > shots/system.txt; exit 1; fi
tap 968 178; shot 02-home-menu
adb shell input keyevent BACK; sleep 1
tap 352 $BAR; shot 03-stats
tap 543 $BAR; shot 04-tools
tap 735 $BAR; shot 05-settings
tap 540 560; shot 06-settings-open
adb shell input swipe 540 1700 540 700 300; shot 07-settings-scrolled
tap 945 $BAR; shot 08-search 3
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
tap 160 $BAR
# 시험용 목록을 넣고 섞어 듣기 → 미니 플레이어가 탭 막대 위에 놓이는지 (소리가 막혀도 막대는 떠요)
adb shell "am start -a android.intent.action.VIEW -d 'playlist://import?n=Test&v=jNQXAC9IVRw,aqz-KE-bpKQ,dQw4w9WgXcQ,9bZkp7q19f0,kJQP7kiw5Fk,OPf0YbXqDm0,JGwWNGJdvx8,RgKAFK5djSk,fJ9rUzIMcZQ,hT_nvWreIhg,YQHsXMglC9A,CevxZvSJLk8,L_jWHffIx5E,gdZLi9oWNZg' $PKG"
sleep 10
adb shell "am start -a android.intent.action.VIEW -d 'playlist://shuffle' -n $PKG/.MainActivity"
shot 09-mini 4
perf mini
tap 735 $BAR; shot 09b-mini-settings
tap 160 $BAR; sleep 1
tap 828 750; shot 12-list 3; shot 12b-list-later 8
adb shell input keyevent BACK; sleep 1
tap 400 2030; shot 13-player 3; shot 13b-player-later 8
perf player
adb shell input keyevent BACK; sleep 2
# ----- 리퀴드 글래스: 렌즈, 접히는 막대, 메뉴, 시트, 여러 곡 고르기 -----
hold() { adb shell input motionevent DOWN "$1" "$2"; }
move() { adb shell input motionevent MOVE "$1" "$2"; }
up() { adb shell input motionevent UP "$1" "$2"; }
hold 160 $BAR; sleep 0.3; move 260 $BAR; sleep 0.3; move 448 $BAR; shot 20-lens 1; up 160 $BAR; sleep 1
tap 828 750; sleep 3
adb shell input swipe 540 1700 540 1000 500; shot 21-folded 2
adb shell input swipe 540 1000 540 1500 500; shot 22-unfolded 2
adb shell input swipe 540 700 540 1900 300; sleep 1
tap 968 178; shot 23-list-menu 2
tap 760 260; shot 24-pick 2
tap 540 1450; tap 540 1650; shot 25-picked 2
adb shell input keyevent BACK; sleep 1
adb shell input swipe 540 1500 540 1500 900; shot 26-track-sheet 2
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
tap 735 $BAR; sleep 1; tap 540 560; sleep 1
adb shell input swipe 540 1700 540 900 400; sleep 1; shot 27-settings-glass 1
tap 160 2203; sleep 1
adb shell cmd uimode night no; shot 10-light-home 3
tap 828 750; shot 28-light-list 3; adb shell input keyevent BACK; sleep 1
tap 735 $BAR; shot 11-light-settings
# 앱이 죽었으면 실패로 알려요 (셰이더처럼 네이티브에서 죽은 것도)
adb logcat -d -b crash > shots/crash-native.txt
adb logcat -d | grep -E "ActivityManager.*$PKG|ytplaylist.*(died|crash)|Choreographer.*Skipped|Davey" | tail -200 > shots/system.txt
adb logcat -d -s AndroidRuntime:E > shots/crash.txt
if grep -q "FATAL EXCEPTION" shots/crash.txt; then cat shots/crash.txt; exit 1; fi
adb logcat -d -s ActivityManager:E | grep -A3 "ANR in $PKG" > shots/anr.txt && { cat shots/anr.txt; exit 1; }
adb shell pidof $PKG || exit 1
exit $BAD
