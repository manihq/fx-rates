#!/usr/bin/env bash
# Runs on the CI emulator: Espresso UI tests (including the screenshot tour), then pulls the screenshots.
set -euo pipefail

adb shell settings put global hide_error_dialogs 1 || true
# Clean status bar for screenshots: fixed clock, full battery and signal, no notifications.
adb shell settings put global sysui_demo_allowed 1 || true
adb shell am broadcast -a com.android.systemui.demo -e command enter || true
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200 || true
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false || true
adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 || true
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false || true
sleep 10

./gradlew :app:connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true --stacktrace

mkdir -p docs/screenshots
adb pull /sdcard/Android/data/io.github.manihq.fxrates/files/screenshots/. docs/screenshots/
ls -la docs/screenshots
