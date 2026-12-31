#!/usr/bin/env bash
# Chạy app thật trên máy ảo: test, chụp màn hình, rồi thử bản release đã qua R8.
set -e
P=vn.deadline.app
adb shell wm size 720x1600; adb shell wm density 320
adb install -r -g apk/app-debug.apk >/dev/null
adb install -r apk/app-debug-androidTest.apk >/dev/null
adb logcat -c
adb shell am instrument -w $P.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/ins.txt
mkdir -p anh
adb pull /sdcard/Android/data/$P/files/anh/. anh/ || true
if ! grep -q '^OK (' /tmp/ins.txt; then echo "Error: test trên máy ảo FAILED"; adb logcat -d -s AndroidRuntime:E | tail -40; exit 1; fi
adb uninstall $P.test >/dev/null; adb uninstall $P >/dev/null
adb install apk/app-release.apk >/dev/null
adb logcat -c
adb shell am start -W -n $P/.ui.MainActivity | grep -E 'TotalTime|Status'
sleep 6
adb exec-out screencap -p > anh/99-ban-release.png
adb shell pidof $P >/dev/null || { echo "Error: bản release tự tắt"; adb logcat -d -s AndroidRuntime:E | tail -40; exit 1; }
