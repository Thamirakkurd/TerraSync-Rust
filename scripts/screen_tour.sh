#!/usr/bin/env bash
# Screen tour: drives the debug app on the emulator (see ScreenTour.kt) and saves a
# screenshot of every screen, in three rounds: day English, night English, Kurdish (RTL).
# Usage: scripts/screen_tour.sh [apk] [out_dir]
set -uo pipefail

APK="${1:-app/build/outputs/apk/debug/app-debug.apk}"
OUT="${2:-tour}"
PKG=com.terrasync.rust
ACT="$PKG/com.terrasync.app.MainActivity"
LOG="$OUT/tour_log.txt"
mkdir -p "$OUT"

# Erbil (longitude first for the emulator console).
GPS_LNG=44.0094
GPS_LAT=36.1911

STEPS=(
  map map_street map_overview
  pin_card pin_card_short pin_more pin_edit stacked pin_history
  place_card route
  search search_name search_name_ku search_paste search_category
  folders pins_list history_all
  filter layers daily_report import_pick lasso ruler
  settings settings_map settings_lang settings_nav settings_data settings_offline about
)
# Steps that leave a dialog open: Back closes it before the next step.
BACK_AFTER=" pin_more pin_edit layers daily_report "

wait_for() { # pattern, seconds
  local pat="$1" t="$2" i=0
  while [ "$i" -lt "$t" ]; do
    grep -q -- "$pat" "$LOG" && return 0
    sleep 1
    i=$((i + 1))
  done
  echo "timeout waiting for: $pat"
  return 1
}

# The emulator's own launcher sometimes stops responding; its "isn't responding" box would
# cover every screenshot. Tap "Wait" when it is there.
dismiss_anr() {
  adb shell dumpsys window 2> /dev/null | grep -E "mCurrentFocus|mFocusedWindow" | grep -q "Not Responding" || return 0
  adb shell uiautomator dump /sdcard/ts_ui.xml > /dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ts_ui.xml 2> /dev/null | tr '>' '\n' | grep -E 'text="(Wait|Close app)"' | head -1 | grep -o 'bounds="[^"]*"')
  if [ -n "$b" ]; then
    local nums x1 y1 x2 y2
    nums=$(echo "$b" | grep -o '[0-9]\+' | tr '\n' ' ')
    read -r x1 y1 x2 y2 <<< "$nums"
    adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
    echo "closed an 'isn't responding' box"
    sleep 1
  fi
}

# Taps the first element whose text starts with $1 (or whose resource id is $1).
tap_ui() {
  adb shell uiautomator dump /sdcard/ts_ui.xml > /dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ts_ui.xml 2> /dev/null | tr '>' '\n' | grep -F -e "text=\"$1" -e "resource-id=\"$1\"" | head -1 | grep -o 'bounds="[^"]*"')
  if [ -z "$b" ]; then
    echo "nothing to tap: $1"
    return 1
  fi
  local nums x1 y1 x2 y2
  nums=$(echo "$b" | grep -o '[0-9]\+' | tr '\n' ' ')
  read -r x1 y1 x2 y2 <<< "$nums"
  adb shell input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2))
  sleep 0.6
}

shot() { # file
  dismiss_anr
  adb exec-out screencap -p > "$1" || echo "screencap failed: $1"
}

adb install -r -g "$APK" || exit 1
# Hide system "isn't responding" boxes (emulator launcher), so they don't cover the app.
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure anr_show_background 0 || true
dismiss_anr
adb emu geo fix "$GPS_LNG" "$GPS_LAT" || true
adb logcat -c
adb logcat -v time TS_TOUR:I AndroidRuntime:E '*:S' > "$LOG" 2>&1 &
LOGPID=$!

echo "== setup"
adb shell am start -W -n "$ACT" --es ts_tour setup
wait_for "setup_done" 180
echo "== waiting for the Kurdistan map (download in the app)"
if ! wait_for "map_ready" 900; then
  echo "map not ready; the tour goes on without it"
fi
grep "TS_TOUR" "$LOG" | tail -25
shot "$OUT/setup.png"

id=0
for ROUND in day_en night_en ku; do
  echo "== round $ROUND"
  mkdir -p "$OUT/$ROUND"
  adb shell am start -n "$ACT" --es ts_tour round --es ts_round "$ROUND" > /dev/null
  wait_for "round_set $ROUND" 30
  adb shell am force-stop "$PKG"
  sleep 2
  adb emu geo fix "$GPS_LNG" "$GPS_LAT" || true
  adb shell am start -W -n "$ACT" > /dev/null
  sleep 12
  adb emu geo fix "$GPS_LNG" "$GPS_LAT" || true
  shot "$OUT/$ROUND/00_start.png"
  n=1
  for STEP in "${STEPS[@]}"; do
    id=$((id + 1))
    adb shell am start -n "$ACT" --es ts_tour step --es ts_step "$STEP" --ei ts_id "$id" > /dev/null
    wait_for "ready $id " 45 || true
    sleep 0.6
    shot "$OUT/$ROUND/$(printf %02d "$n")_$STEP.png"
    if [ "$STEP" = "import_pick" ]; then
      # Tick both visit sheets, continue, and photograph the column setup with its name boxes.
      tap_ui "2nd visits"; tap_ui "Sent before"; tap_ui "android:id/button1"
      sleep 4
      shot "$OUT/$ROUND/$(printf %02d "$n")b_import_setup.png"
      adb shell input keyevent 4
      sleep 1
    fi
    case "$BACK_AFTER" in *" $STEP "*) dismiss_anr; adb shell input keyevent 4; sleep 1 ;; esac
    n=$((n + 1))
  done
done

adb logcat -d -v time > "$OUT/logcat_full.txt" 2>&1 || true
echo "== tour log (steps that failed or found nothing)"
grep -E "failed|no view|no text|unknown|error|FATAL|AndroidRuntime" "$LOG" | head -60
kill "$LOGPID" 2> /dev/null || true
echo "== done: $(find "$OUT" -name '*.png' | wc -l) screenshots"
