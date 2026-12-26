#!/usr/bin/env bash
set -euo pipefail

if [ $# -lt 1 ]; then
  echo "Usage: ./setup.sh <FIRE_TV_IP>"
  echo "Example: ./setup.sh 192.168.1.42"
  echo "(Find IP on Fire TV: Settings -> My Fire TV -> About -> Network)"
  exit 1
fi

FIRE_TV_IP="$1"
PKG="com.screentime.firetv"
APK_PATH="$(dirname "$0")/ScreenTimeGuard.apk"

if [ ! -f "$APK_PATH" ]; then
  APK_PATH="$(dirname "$0")/app/build/outputs/apk/release/app-release.apk"
fi

if [ ! -f "$APK_PATH" ]; then
  echo "Error: APK not found. Build it first or place ScreenTimeGuard.apk next to this script."
  exit 1
fi

echo "==> Connecting to Fire TV at ${FIRE_TV_IP}:5555 ..."
adb connect "${FIRE_TV_IP}:5555"
echo "    (If a prompt appears on your TV screen, check 'Always allow' and click OK!)"
sleep 2

echo "==> Installing ScreenTime Guard APK ..."
adb -s "${FIRE_TV_IP}:5555" install -r "$APK_PATH"

echo "==> Granting Usage Access (detects YouTube watching) ..."
adb -s "${FIRE_TV_IP}:5555" shell appops set "$PKG" GET_USAGE_STATS allow

echo "==> Granting Display Over Other Apps (shows Time's Up lock screen) ..."
adb -s "${FIRE_TV_IP}:5555" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow

echo "==> Exempting from battery optimization so timer stays alive ..."
adb -s "${FIRE_TV_IP}:5555" shell dumpsys deviceidle whitelist +"$PKG" >/dev/null 2>&1 || true

echo "==> Launching ScreenTime Guard on your Fire TV ..."
adb -s "${FIRE_TV_IP}:5555" shell am start -n "${PKG}/.ui.MainActivity"

echo ""
echo "Done! Look at your TV screen for the QR code and 6-digit setup code,"
echo "then scan it on your phone (connected to the same home Wi-Fi)!"
