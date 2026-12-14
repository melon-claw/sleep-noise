#!/usr/bin/env bash
# Installs the debug APK, presses play, checks the foreground media service and lock-screen session,
# changes the timer, and saves screenshots (Chinese + English) for review / the store listing.
set -euxo pipefail
APK=$1; OUT=$2; PKG=io.github.melonclaw.sleepnoise
mkdir -p "$OUT"
trap 'set +x; echo "=== logcat (app) ==="; adb logcat -d -v brief | grep -iE "sleepnoise|AndroidRuntime|AudioTrack|NoiseService|FATAL" | tail -150' ERR
adb logcat -c || true
# Slow CI emulators show "Pixel Launcher isn't responding" over the app, which swallows taps.
# The setting is only re-read on a configuration change, so toggle night mode to apply it.
adb shell settings put global hide_error_dialogs 1
adb shell cmd uimode night yes || true; adb shell cmd uimode night no || true  # no-op on old Android
adb install -r -g "$APK"
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
shot() {
  sleep 2; adb exec-out screencap -p > "$OUT/$1.png"
  # also print into the job log so screenshots can be read without artifact storage access
  set +x; echo "B64BEGIN $1"; base64 -w0 "$OUT/$1.png"; echo; echo "B64END"; set -x
}
find_node() { # prints center "x y" of the first view whose content-desc/text matches regex $1
  for i in 1 2 3 4 5; do  # dump can fail with "could not get idle state" while the countdown ticks
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb shell ls /sdcard/ui.xml >/dev/null 2>&1 && break
    sleep 1
  done
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null || true
  python3 - "$1" "$OUT/ui.xml" <<'PY'
import re,sys
want,f=sys.argv[1],sys.argv[2]
try: x=open(f,encoding='utf-8').read()
except Exception: x=''
for m in re.finditer(r'<node [^>]*>',x):
    n=m.group(0)
    if re.search(r'(content-desc|text)="(' + want + ')',n):
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()))
        print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
}
wait_node() { # like find_node, but retries and dismisses system dialogs; fails if never found
  for attempt in 1 2 3; do
    b=$(find_node "$1")
    if [ -n "$b" ]; then echo "$b"; return 0; fi
    # emulator system ANR dialogs ("Pixel Launcher isn't responding") can cover the app
    w=$(find_node "Wait|等待")
    [ -n "$w" ] && adb shell input tap $w
    sleep 3
  done
  echo "not found: $1" >&2; return 1
}
tap_desc() { local at; at=$(wait_node "$1"); adb shell input tap $at; }
if [ "$API" -ge 33 ]; then adb shell cmd locale set-app-locales $PKG --locales zh-CN || true; fi
adb shell am start -W -n $PKG/.MainActivity
PKGS=$(adb shell pm list packages -U)
AUID=$(echo "$PKGS" | tr -d '\r' | sed -n "s/^package:$PKG uid:\([0-9]*\).*/\1/p")
echo "app uid=$AUID"; [ -n "$AUID" ]
audio_playing() { adb shell dumpsys audio | grep "u/pid:$AUID/" | tee -a "$OUT/audio.txt" | grep -q "state:started"; }
shot 01-idle-zh
# privacy / contact / open-source links each open a dialog
for link in "隐私声明|Privacy" "联系我们|Contact us" "开源|Open source"; do
  tap_desc "$link"
  wait_node "关闭|Close|CLOSE"
  tap_desc "关闭|Close|CLOSE"
  sleep 1
done
tap_desc "播放|Play"
sleep 4
shot 02-playing-zh
wait_node 'v[0-9]+[.][0-9]+[.][0-9]+' # version label is visible
adb shell dumpsys activity services $PKG | tee "$OUT/services.txt"
grep -q "isForeground=true" "$OUT/services.txt"
adb shell dumpsys media_session | tee "$OUT/media_session.txt"
grep -A12 "package=$PKG" "$OUT/media_session.txt" | grep -q "active=true"
grep -A12 "package=$PKG" "$OUT/media_session.txt" | grep -q "state=PLAYING\|state=3,"
audio_playing
# screen off for 20 s, service must still be playing
adb shell input keyevent KEYCODE_SLEEP; sleep 20; adb shell input keyevent KEYCODE_WAKEUP
adb shell dumpsys activity services $PKG | grep -q "isForeground=true"
audio_playing
adb shell wm dismiss-keyguard || true
adb shell am start -W -n $PKG/.MainActivity
# open timer picker, choose custom
tap_desc "定时关闭|Sleep timer"
shot 03-timer-menu-zh
tap_desc "自定义|Custom"
shot 04-custom-zh
tap_desc "确定|OK"
shot 05-after-custom-zh
adb shell cmd statusbar expand-notifications || true
shot 06-notification-zh
adb shell cmd statusbar collapse || true
# stop
tap_desc "暂停|Pause"
sleep 2
! adb shell dumpsys activity services $PKG | grep -q "isForeground=true"
if [ "$API" -ge 33 ]; then
  adb shell cmd locale set-app-locales $PKG --locales en-US
  sleep 2
  adb shell am start -W -n $PKG/.MainActivity
  shot 07-idle-en
  tap_desc Play
  sleep 3
  shot 08-playing-en
  tap_desc Pause
fi
echo SMOKE_OK
