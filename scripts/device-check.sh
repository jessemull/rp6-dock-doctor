#!/usr/bin/env bash
# On-device checks for a debug build on a connected handheld. Prints one PASS/FAIL line per check.
#
#   scripts/device-check.sh pserver <exec|first|read> <runs> <command>   run a privileged command
#   scripts/device-check.sh all [apk]                                    run every check below
#   scripts/device-check.sh <check> [apk]                                run one check
#
# Checks: reads, probe, update, reconcile, btflag. None of them docks, bounces Bluetooth, or
# touches a controller. Uses $ANDROID_SERIAL when set. Needs a debug build (run-as and the
# DeviceCheckReceiver), installed or given as [apk]. The debug build's id carries a .debug suffix;
# set $PKG to check another id.
set -euo pipefail

PKG=${PKG:-com.jessemull.rp6dockdoctor.debug}
RECEIVER=$PKG/com.odininputmirror.data.DeviceCheckReceiver
ACTIVITY=$PKG/com.odininputmirror.MainActivity
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK="${2:-$ROOT/android/app/build/outputs/apk/debug/app-debug.apk}"
FAILED=0

sh_() { adb shell "$@"; }
q() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")"; }
pass() { echo "PASS $1${2:+ — $2}"; }
fail() { echo "FAIL $1${2:+ — $2}"; FAILED=1; }

# pserver MODE RUNS CMD: prints the output of each run, one per line.
pserver() {
  local mode=$1 runs=$2 cmd=$3 id="c$RANDOM$RANDOM"
  printf '%s' "$cmd" > "${TMPDIR:-/tmp}/device-check-cmd"
  adb push "${TMPDIR:-/tmp}/device-check-cmd" /data/local/tmp/device-check-cmd >/dev/null
  adb logcat -c
  sh_ "am broadcast -n $(q "$RECEIVER") --es id $(q "$id") --es mode $(q "$mode") --ei n $(q "$runs") --es cmd \"\$(cat /data/local/tmp/device-check-cmd)\"; rm -f /data/local/tmp/device-check-cmd" >/dev/null
  for _ in $(seq 1 120); do
    if adb logcat -d -s DeviceCheck:I | grep -q "DONE $id"; then break; fi
    sleep 0.5
  done
  adb logcat -d -s DeviceCheck:I | sed -n "s/.*RESULT $id [0-9]* //p"
}

app_running() { [ -n "$(sh_ pidof "$(q "$PKG")" | tr -d '\r' || true)" ]; }
supervisor_up() { sh_ dumpsys activity services "$(q "$PKG")" | grep -q 'isForeground=true' || return 1; }
# HOME only once the supervisor is foreground: sent earlier (a slow cold start), the app comes up
# in the background, where Android refuses to start the service.
start_app() {
  sh_ am start -W -n "$(q "$ACTIVITY")" >/dev/null
  for _ in $(seq 1 20); do supervisor_up && break; sleep 1; done
  sh_ input keyevent HOME
}

check_reads() {
  local runs=20 empty
  empty=$(pserver read "$runs" 'settings get system screen_off_timeout' | grep -cvE '^[0-9]+$' || true)
  [ "$empty" -eq 0 ] && pass reads "$runs slow reads, all answered" || fail reads "$empty of $runs settings reads empty"
  empty=$(pserver read "$runs" 'echo "v=$(getprop ro.build.display.id)"' | grep -cv '^v=RP6' || true)
  [ "$empty" -eq 0 ] && pass reads "$runs fast reads, all answered" || fail reads "$empty of $runs getprop reads empty"
}

check_probe() {
  local bin out
  bin="/data/user/0/${PKG}/files/bin/input_mirror"
  out=$(pserver first 1 "pids=; for p in \$(pidof input_mirror 2>/dev/null); do case \"\$(readlink /proc/\$p/exe 2>/dev/null)\" in '$bin'|'$bin (deleted)') pids=\"\$pids \$p\";; esac; done; [ -n \"\$pids\" ] && echo BUSY || echo CLEAR")
  [[ "$out" == BUSY || "$out" == CLEAR ]] && pass probe "daemon probe answered $out" || fail probe "daemon probe answered '$out'"
}

check_update() {
  app_running || start_app
  sleep 3
  local before after
  before=$(sh_ pidof "$(q "$PKG")" | tr -d '\r' || true)
  adb install -r "$APK" >/dev/null || { fail update "install failed"; return; }
  for _ in $(seq 1 20); do supervisor_up && break; sleep 1; done
  after=$(sh_ pidof "$(q "$PKG")" | tr -d '\r' || true)
  if supervisor_up && [ -n "$after" ] && [ "$after" != "$before" ]; then
    pass update "supervisor restarted after the update"
  else
    fail update "supervisor not running after the update"
  fi
}

check_reconcile() {
  local stock seeded json
  stock=$(sh_ settings get system screen_off_timeout | tr -d '\r')
  seeded=$((stock == 15000 ? 16000 : 15000))
  json="{\"extras\":{\"handheld_screen_dim\":[{\"kind\":\"settings\",\"namespace\":\"system\",\"key\":\"screen_off_timeout\",\"value\":\"$stock\"}]}}"
  sh_ am force-stop "$(q "$PKG")"
  sh_ "echo $(q "$json") | run-as $(q "$PKG") sh -c 'cat > files/system_extras_baselines.json'"
  sh_ settings put system screen_off_timeout $seeded
  start_app
  local now left
  for _ in $(seq 1 30); do
    now=$(sh_ settings get system screen_off_timeout | tr -d '\r')
    left=$(sh_ run-as "$(q "$PKG")" cat files/system_extras_baselines.json 2>/dev/null | tr -d '\r')
    [[ "$now" == "$stock" && "$left" != *handheld_screen_dim* ]] && break
    sleep 1
  done
  if [[ "$now" == "$stock" && "$left" != *handheld_screen_dim* ]]; then
    pass reconcile "restored $stock and dropped the verified baseline"
  else
    sh_ settings put system screen_off_timeout "$stock"
    fail reconcile "timeout=$now baselines=$left"
  fi
}

check_btflag() {
  [ "$(sh_ settings get global bluetooth_on | tr -d '\r')" = 1 ] || { fail btflag "Bluetooth is off; not touching it"; return; }
  local prefs=shared_prefs/known_bt_pads.xml content
  sh_ am force-stop "$(q "$PKG")"
  content=$(sh_ run-as "$(q "$PKG")" cat "$(q "$prefs")" 2>/dev/null | tr -d '\r' || true)
  [ -n "$content" ] || content='<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map></map>'
  content=$(printf '%s' "$content" | sed 's#<boolean name="pending_enable" value="[a-z]*" />##; s#</map>#<boolean name="pending_enable" value="true" /></map>#')
  printf '%s' "$content" | adb shell "run-as $(q "$PKG") sh -c 'mkdir -p shared_prefs; cat > $(q "$prefs")'"
  start_app
  for _ in $(seq 1 20); do
    sh_ run-as "$(q "$PKG")" cat "$(q "$prefs")" | grep -q pending_enable || break
    sleep 1
  done
  sh_ run-as "$(q "$PKG")" cat "$(q "$prefs")" | grep -q pending_enable \
    && fail btflag "pending-enable flag still set with Bluetooth on" \
    || pass btflag "pending-enable flag cleared without touching Bluetooth"
}

case "${1:-all}" in
  pserver) pserver "$2" "$3" "$4" ;;
  all) for c in reads probe update reconcile btflag; do "check_$c"; done ;;
  reads|probe|update|reconcile|btflag) "check_$1" ;;
  *) sed -n '2,10p' "$0"; exit 2 ;;
esac
exit $FAILED
