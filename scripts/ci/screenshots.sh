#!/usr/bin/env bash
# Takes the store screenshots of Clock on an Android emulator, run by the Screenshots workflow.
# It sets up alarms and timers through Android's standard clock requests (the ones voice
# assistants use), then saves each main screen as a numbered PNG in "$RUNNER_TEMP/shots".
# A step whose button can't be found is reported and skipped; the pictures are checked by eye
# before they're kept.
#
# Usage: screenshots.sh APK
set -u
APK=$1
OUT=${RUNNER_TEMP:-/tmp}/shots
mkdir -p "$OUT"
DUMP=/sdcard/ui.xml
N=0

# Prints the centre of the first on-screen element whose text or description is exactly $1 (or,
# with "containing TEXT", whose text contains TEXT), as "x y".
find_node() {
  adb shell uiautomator dump "$DUMP" > /dev/null 2>&1 || return 1
  adb exec-out cat "$DUMP" > "$OUT/ui.xml" 2> /dev/null || return 1
  python3 - "$OUT/ui.xml" "$@" <<'PY'
import re, sys, xml.etree.ElementTree as ET
path, mode = sys.argv[1], sys.argv[2]
try:
    nodes = list(ET.parse(path).iter("node"))
except ET.ParseError:
    sys.exit(1)
for n in nodes:
    m = re.findall(r"\d+", n.get("bounds", ""))
    if len(m) != 4:
        continue
    x1, y1, x2, y2 = map(int, m)
    hit = (sys.argv[3] in (n.get("text") or "")) if mode == "containing" else mode in (n.get("text"), n.get("content-desc"))
    if hit:
        print((x1 + x2) // 2, (y1 + y2) // 2); sys.exit(0)
sys.exit(1)
PY
}

# Taps what find_node finds; says so either way.
tap() {
  local at
  if at=$(find_node "$@"); then
    adb shell input tap $at
    echo "Tapped: $*"
    return 0
  fi
  echo "::warning title=Screenshots::Couldn't find \"$*\" on screen; skipped that step."
  return 1
}

# Saves the screen as the next numbered picture, named after what it shows.
save_shot() {
  N=$((N + 1))
  local file
  file=$(printf '%s/%02d-%s.png' "$OUT" "$N" "$1")
  adb exec-out screencap -p > "$file"
  echo "Saved $(basename "$file")"
}

# A tidy status bar, as in store pictures: full battery and signal, no notification icons. The
# clock is left real, so it agrees with any time the app shows.
demo_mode() {
  adb shell settings put global sysui_demo_allowed 1
  adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e mobile show -e datatype none -e level 4 > /dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null
}
PKG=app.time.clock
ALARM=android.intent.extra.alarm

# Root, because only it may send Android's clock requests from the shell; apps need the
# SET_ALARM permission for them, and the shell doesn't have it.
adb root > /dev/null 2>&1; sleep 4; adb wait-for-device

# The phone's zone, read by the app when it starts; the status bar's clock is set to match it
# before each picture.
set_zone() {
  adb shell settings put global auto_time_zone 0
  adb shell setprop persist.sys.timezone "$1"
  SHOW_TZ=$1
  sleep 1
}
plain_shot() { save_shot "$@"; }
shot() {
  adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm "$(TZ=$SHOW_TZ date +%H%M)" > /dev/null
  sleep 1
  plain_shot "$@"
}

adb install "$APK" || { echo "::error::Couldn't install the APK."; exit 1; }
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
# Lets a ring cover the screen, so the first start doesn't ask for it.
adb shell appops set "$PKG" USE_FULL_SCREEN_INTENT allow || true
# Home is New York: the first start keeps the phone's zone as home.
set_zone America/New_York
demo_mode

# Alarms and timers, set the way an assistant sets them. Each one needs the app's request
# screen, so the app is opened first and then each request is sent.
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
sleep 6
set_alarm() { # hour minute label days(comma list or empty)
  local days=()
  [ -n "$4" ] && days=(--eial "$ALARM.DAYS" "$4")
  # Named outright: the emulator has another clock app, which would bring up a chooser.
  adb shell am start -n "$PKG/.api.ApiActivity" -a android.intent.action.SET_ALARM \
    --ei "$ALARM.HOUR" "$1" --ei "$ALARM.MINUTES" "$2" --es "$ALARM.MESSAGE" "'$3'" \
    "${days[@]}" --ez "$ALARM.SKIP_UI" true > /dev/null || echo "::warning::Couldn't set the $1:$2 alarm."
  sleep 2
}
set_alarm 6 30 "Morning run" 2,3,4,5,6
set_alarm 7 45 "Work" 2,3,4,5,6
set_alarm 9 0 "Weekend" 1,7
set_alarm 14 15 "Pick up kids" ""
adb shell am start -n "$PKG/.api.ApiActivity" -a android.intent.action.SET_TIMER --ei "$ALARM.LENGTH" 1500 --es "$ALARM.MESSAGE" "Pasta" --ez "$ALARM.SKIP_UI" true > /dev/null
sleep 2
adb shell am start -n "$PKG/.api.ApiActivity" -a android.intent.action.SET_TIMER --ei "$ALARM.LENGTH" 420 --es "$ALARM.MESSAGE" "Eggs" --ez "$ALARM.SKIP_UI" true > /dev/null
sleep 3

# Away from home, in Paris: the Clock tab adds the home time. The app is restarted so it reads
# the new zone; its start puts the alarms and timers back.
set_zone Europe/Paris
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
sleep 4
sleep 3
tap Clock && sleep 3 && shot clock
tap Alarm && sleep 3 && shot alarms
tap Timer && sleep 3 && shot timers
if tap Stopwatch; then
  sleep 2
  tap Start && sleep 6
  tap Lap && sleep 4
  tap Lap && sleep 3
  shot stopwatch
fi

# The shade, with the ticking timer and stopwatch notifications, their group opened.
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible true > /dev/null
adb shell cmd statusbar expand-notifications
sleep 3
tap Expand || true
sleep 3
shot notifications
adb shell cmd statusbar collapse
sleep 2

if tap Settings; then
  sleep 3
  shot settings
  adb shell input keyevent KEYCODE_BACK
  sleep 2
fi

# A timer's ring screen: a short timer, then the screen goes off and the ring turns it on.
adb shell am start -n "$PKG/.api.ApiActivity" -a android.intent.action.SET_TIMER --ei "$ALARM.LENGTH" 8 --es "$ALARM.MESSAGE" "Tea" --ez "$ALARM.SKIP_UI" true > /dev/null
sleep 2
adb shell input keyevent KEYCODE_SLEEP
sleep 12
adb shell input keyevent KEYCODE_WAKEUP
sleep 3
shot ring
tap Dismiss
sleep 3

# The screen saver.
adb shell settings put secure screensaver_components "$PKG/.dream.NightClockDream"
adb shell settings put secure screensaver_enabled 1
adb shell am start -n com.android.systemui/.Somnambulator > /dev/null 2>&1 || true
sleep 2
adb shell cmd dreams start-dreaming > /dev/null 2>&1 || true
sleep 8
shot screensaver
adb shell input keyevent KEYCODE_WAKEUP
adb shell input keyevent KEYCODE_BACK
sleep 2

# Dark mode.
adb shell cmd uimode night yes
sleep 3
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
sleep 3
tap Alarm && sleep 3 && shot alarms-dark
adb shell cmd uimode night no

ls -la "$OUT"/*.png
