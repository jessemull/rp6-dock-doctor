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

TMP=$(mktemp -d)
# Set while check_reconcile has the handheld in a planted state.
PLANTED_TIMEOUT=
PLANTED_BASELINES=files/system_extras_baselines.json

unplant_reconcile() {
  [ -n "$PLANTED_TIMEOUT" ] || return 0
  sh_ am force-stop "$(q "$PKG")" || true
  sh_ run-as "$(q "$PKG")" rm -f "$PLANTED_BASELINES" || true
  sh_ settings put system screen_off_timeout "$PLANTED_TIMEOUT" ||
    echo "WARNING: set screen_off_timeout back to $PLANTED_TIMEOUT by hand" >&2
  PLANTED_TIMEOUT=
}
on_exit() {
  unplant_reconcile
  rm -rf "$TMP"
}
trap on_exit EXIT
trap 'exit 130' INT TERM

# pserver MODE RUNS CMD: prints the output of each run, one per line. Fails unless the receiver
# reports every run and then DONE, so no answer is never mistaken for a good one.
pserver() {
  local mode=$1 runs=$2 cmd=$3 id="c$RANDOM$RANDOM" log="$TMP/logcat" done_seen= answered
  printf '%s' "$cmd" > "$TMP/cmd"
  adb push "$TMP/cmd" /data/local/tmp/device-check-cmd >/dev/null || { echo "adb push failed" >&2; return 1; }
  adb logcat -c || { echo "adb logcat -c failed" >&2; return 1; }
  sh_ "am broadcast -n $(q "$RECEIVER") --es id $(q "$id") --es mode $(q "$mode") --ei n $(q "$runs") --es cmd \"\$(cat /data/local/tmp/device-check-cmd)\"; rm -f /data/local/tmp/device-check-cmd" >/dev/null ||
    { echo "broadcast to $RECEIVER failed" >&2; return 1; }
  for _ in $(seq 1 "${DEVICE_CHECK_POLLS:-120}"); do
    adb logcat -d -s DeviceCheck:I > "$log" || { echo "adb logcat failed" >&2; return 1; }
    if grep -q "DONE $id" "$log"; then done_seen=1; break; fi
    sleep 0.5
  done
  [ -n "$done_seen" ] || { echo "no DONE from the DeviceCheckReceiver (is this a debug build?)" >&2; return 1; }
  answered=$(grep -c "RESULT $id " "$log" || true)
  [ "$answered" -eq "$runs" ] || { echo "$answered of $runs results logged" >&2; return 1; }
  sed -n "s/.*RESULT $id [0-9]* \{0,1\}//p" "$log"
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
  local runs=20 bad
  if pserver read "$runs" 'settings get system screen_off_timeout' > "$TMP/out"; then
    bad=$(grep -cvE '^[0-9]+$' "$TMP/out" || true)
    [ "$bad" -eq 0 ] && pass reads "$runs slow reads, all answered" || fail reads "$bad of $runs settings reads empty"
  else
    fail reads "settings reads did not run"
  fi
  if pserver read "$runs" 'echo "v=$(getprop ro.build.display.id)"' > "$TMP/out"; then
    bad=$(grep -cv '^v=RP6' "$TMP/out" || true)
    [ "$bad" -eq 0 ] && pass reads "$runs fast reads, all answered" || fail reads "$bad of $runs getprop reads empty"
  else
    fail reads "getprop reads did not run"
  fi
}

check_probe() {
  local bin out
  bin="/data/user/0/${PKG}/files/bin/input_mirror"
  if ! pserver first 1 "pids=; for p in \$(pidof input_mirror 2>/dev/null); do case \"\$(readlink /proc/\$p/exe 2>/dev/null)\" in '$bin'|'$bin (deleted)') pids=\"\$pids \$p\";; esac; done; [ -n \"\$pids\" ] && echo BUSY || echo CLEAR" > "$TMP/out"; then
    fail probe "daemon probe did not run"
    return
  fi
  out=$(cat "$TMP/out")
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
  if supervisor_up && [ -n "$before" ] && [ -n "$after" ] && [ "$after" != "$before" ]; then
    pass update "supervisor restarted after the update"
  else
    fail update "supervisor not running after the update"
  fi
}

check_reconcile() {
  local stock seeded json saved now left
  sh_ am force-stop "$(q "$PKG")" || { fail reconcile "could not stop the app"; return; }
  # Never overwrite baselines the app still has to restore: losing them leaves docked values behind.
  if ! saved=$(sh_ "run-as $(q "$PKG") sh -c 'if [ -f $PLANTED_BASELINES ]; then cat $PLANTED_BASELINES; fi'" | tr -d ' \r\n'); then
    fail reconcile "could not read the app's baselines"
    return
  fi
  if [ -n "$saved" ] && [[ "$saved" != *'"extras":{}'* ]]; then
    fail reconcile "the app holds unrestored baselines; undock or open the app first"
    return
  fi
  stock=$(sh_ settings get system screen_off_timeout | tr -d '\r')
  [[ "$stock" =~ ^[0-9]+$ ]] || { fail reconcile "could not read screen_off_timeout"; return; }
  seeded=$((stock == 15000 ? 16000 : 15000))
  json="{\"extras\":{\"device_check_planted\":[{\"kind\":\"settings\",\"namespace\":\"system\",\"key\":\"screen_off_timeout\",\"value\":\"$stock\"}]}}"
  PLANTED_TIMEOUT=$stock
  sh_ "echo $(q "$json") | run-as $(q "$PKG") sh -c 'mkdir -p files; cat > $PLANTED_BASELINES'"
  sh_ settings put system screen_off_timeout $seeded
  start_app
  for _ in $(seq 1 30); do
    now=$(sh_ settings get system screen_off_timeout | tr -d '\r')
    if left=$(sh_ run-as "$(q "$PKG")" cat "$PLANTED_BASELINES" | tr -d '\r'); then
      [[ "$now" == "$stock" && "$left" != *device_check_planted* ]] && break
    else
      left=unreadable
    fi
    sleep 1
  done
  if [[ "$now" == "$stock" && "$left" != unreadable && "$left" != *device_check_planted* ]]; then
    PLANTED_TIMEOUT=
    pass reconcile "restored $stock and dropped the verified baseline"
  else
    unplant_reconcile
    fail reconcile "timeout=$now baselines=$left"
  fi
}

check_btflag() {
  [ "$(sh_ settings get global bluetooth_on | tr -d '\r')" = 1 ] || { fail btflag "Bluetooth is off; not touching it"; return; }
  local prefs=shared_prefs/known_bt_pads.xml content flag='<boolean name="pending_enable" value="true" />'
  sh_ am force-stop "$(q "$PKG")"
  if ! content=$(sh_ "run-as $(q "$PKG") sh -c 'if [ -f $prefs ]; then cat $prefs; fi'" | tr -d '\r'); then
    fail btflag "could not read the app's preferences"
    return
  fi
  [ -n "$content" ] || content='<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map />'
  # Android writes an empty preference map as a self-closing element.
  content=$(printf '%s' "$content" |
    sed -e 's#<boolean name="pending_enable" value="[a-z]*" />##' -e 's#<map */>#<map></map>#' -e "s#</map>#$flag</map>#")
  [[ "$content" == *"$flag"* ]] || { fail btflag "could not set the pending-enable flag"; return; }
  printf '%s' "$content" | adb shell "run-as $(q "$PKG") sh -c 'mkdir -p shared_prefs; cat > $prefs'"
  if ! sh_ run-as "$(q "$PKG")" cat "$prefs" | grep -q pending_enable; then
    fail btflag "the pending-enable flag was not written"
    return
  fi
  start_app
  for _ in $(seq 1 20); do
    if content=$(sh_ run-as "$(q "$PKG")" cat "$prefs"); then
      [[ "$content" == *pending_enable* ]] || break
    else
      content=
    fi
    sleep 1
  done
  if [ -z "$content" ]; then
    fail btflag "could not read the app's preferences back"
  elif [[ "$content" == *pending_enable* ]]; then
    fail btflag "pending-enable flag still set with Bluetooth on"
  else
    pass btflag "pending-enable flag cleared without touching Bluetooth"
  fi
}

case "${1:-all}" in
  pserver) pserver "$2" "$3" "$4" ;;
  all) for c in reads probe update reconcile btflag; do "check_$c"; done ;;
  reads|probe|update|reconcile|btflag) "check_$1" ;;
  *) sed -n '2,10p' "$0"; exit 2 ;;
esac
exit $FAILED
