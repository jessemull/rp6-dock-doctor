#!/usr/bin/env bash
# Host tests for scripts/device-check.sh against a fake adb: no handheld needed.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
FAILED=0

# The fake handheld: adb shell runs in a local sh whose PATH holds these stand-ins.
mkdir -p "$WORK/bin" "$WORK/device-bin"
cat > "$WORK/bin/adb" <<'ADB'
#!/bin/sh
case "${FAKE_ADB:-}" in
  down) echo "error: no devices/emulators found" >&2; exit 1 ;;
esac
case "$1" in
  shell) shift; cd "$FAKE_DEVICE" && PATH="$FAKE_DEVICE_BIN:$PATH" exec sh -c "$*" ;;
  *) exit 0 ;;
esac
ADB
cat > "$WORK/device-bin/run-as" <<'BIN'
#!/bin/sh
shift
exec "$@"
BIN
cat > "$WORK/device-bin/settings" <<'BIN'
#!/bin/sh
case "$1 $3" in
  "get bluetooth_on") echo 1 ;;
  "get screen_off_timeout") cat "$FAKE_DEVICE/timeout" ;;
  "put screen_off_timeout") echo "$4" > "$FAKE_DEVICE/timeout" ;;
esac
BIN
# Starting the app consumes the pending-enable flag, as the supervisor does.
cat > "$WORK/device-bin/am" <<'BIN'
#!/bin/sh
prefs="$FAKE_DEVICE/shared_prefs/known_bt_pads.xml"
if [ "$1" = start ] && [ -f "$prefs" ] && [ -z "${FAKE_APP_IDLE:-}" ]; then
  sed 's#<boolean name="pending_enable" value="true" />##' "$prefs" > "$prefs.new" && mv "$prefs.new" "$prefs"
fi
BIN
printf '#!/bin/sh\necho isForeground=true\n' > "$WORK/device-bin/dumpsys"
printf '#!/bin/sh\n' > "$WORK/device-bin/input"
printf '#!/bin/sh\n' > "$WORK/bin/sleep"
chmod +x "$WORK/bin/"* "$WORK/device-bin/"*

new_device() {
  FAKE_DEVICE="$(mktemp -d "$WORK/device.XXXXXX")"
  echo 60000 > "$FAKE_DEVICE/timeout"
}

# run <check>: sets OUT and STATUS.
run() {
  STATUS=0
  OUT=$(PATH="$WORK/bin:$PATH" FAKE_DEVICE="$FAKE_DEVICE" FAKE_DEVICE_BIN="$WORK/device-bin" \
    DEVICE_CHECK_POLLS=2 "$ROOT/scripts/device-check.sh" "$@" 2>&1) || STATUS=$?
}

expect() {
  local name=$1
  shift
  if "$@"; then
    echo "ok   $name"
  else
    echo "FAIL $name"
    printf '%s\n' "$OUT" | sed 's/^/     /'
    FAILED=1
  fi
}
says() { [[ "$OUT" == *"$1"* ]]; }
lacks() { [[ "$OUT" != *"$1"* ]]; }

for check in reads probe reconcile btflag; do
  new_device
  FAKE_ADB=down run "$check"
  expect "$check fails when adb is disconnected" test "$STATUS" -ne 0
  expect "$check reports no pass when adb is disconnected" lacks "PASS"
done

new_device
run reads
expect "reads fails when the receiver never answers" says "FAIL reads"
expect "reads never passes without results" lacks "PASS"

new_device
mkdir -p "$FAKE_DEVICE/files"
echo '{"version":1,"extras":{"real":[{"kind":"setprop","key":"a","value":"1"}]}}' > "$FAKE_DEVICE/files/system_extras_baselines.json"
cp "$FAKE_DEVICE/files/system_extras_baselines.json" "$WORK/before.json"
run reconcile
expect "reconcile refuses to overwrite real baselines" says "unrestored baselines"
expect "reconcile leaves real baselines alone" cmp -s "$WORK/before.json" "$FAKE_DEVICE/files/system_extras_baselines.json"
expect "reconcile leaves the timeout alone" grep -qx 60000 "$FAKE_DEVICE/timeout"

# The fake app never restores, so the check fails and must put the handheld back itself.
new_device
run reconcile
expect "reconcile fails when nothing restores" says "FAIL reconcile"
expect "reconcile restores the timeout after failing" grep -qx 60000 "$FAKE_DEVICE/timeout"
expect "reconcile removes the planted baseline" test ! -e "$FAKE_DEVICE/files/system_extras_baselines.json"

for map in '<map />' '<map></map>' missing; do
  new_device
  mkdir -p "$FAKE_DEVICE/shared_prefs"
  [ "$map" = missing ] || echo "$map" > "$FAKE_DEVICE/shared_prefs/known_bt_pads.xml"
  FAKE_APP_IDLE=1 run btflag
  expect "btflag sets the flag in $map" grep -q 'name="pending_enable" value="true"' "$FAKE_DEVICE/shared_prefs/known_bt_pads.xml"
  expect "btflag fails for $map when the flag stays" says "FAIL btflag"
  run btflag
  expect "btflag passes for $map when the app clears the flag" says "PASS btflag"
done

exit $FAILED
