#!/bin/sh
set -eu

# Select the device with ANDROID_SERIAL when more than one is connected.
apk=${1:-app/build/outputs/apk/debug/app-debug.apk}
pkg=dev.burakgon.glide
service=$pkg/.RemoteService
ime=$pkg/.PhoneKeyboard
adb get-state >/dev/null
adb install --no-incremental -r "$apk"
adb shell am start -W -n "$pkg/.MainActivity" >/dev/null
adb shell ime enable "$ime"
existing=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')
case ":$existing:" in
    *":$service:"*|*":$pkg/$pkg.RemoteService:"*) ;;
    :null:|::) adb shell settings put secure enabled_accessibility_services "$service" ;;
    *) adb shell settings put secure enabled_accessibility_services "$existing:$service" ;;
esac
adb shell settings put secure accessibility_enabled 1
echo "Open the address in the corner of the display on your phone."
