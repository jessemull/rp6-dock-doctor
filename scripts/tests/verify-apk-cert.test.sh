#!/usr/bin/env bash
# Host tests for scripts/verify-apk-cert.sh against a fake apksigner: no Android SDK needed.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
FAILED=0
unset ANDROID_CERT_SHA256 ANDROID_HOME ANDROID_SDK_ROOT

# The fake prints $FAKE_CERTS, and fails like a bad signature when FAKE_FAIL is set.
mkdir -p "$WORK/bin" "$WORK/tools" "$WORK/no-sdk"
cat > "$WORK/bin/apksigner" <<'BIN'
#!/bin/sh
[ "$1 $2 $3" = "verify --print-certs -Werr" ] || { echo "unexpected arguments: $*" >&2; exit 64; }
[ -n "${FAKE_FAIL:-}" ] && { echo "DOES NOT VERIFY" >&2; exit 3; }
cat "$FAKE_CERTS"
BIN
chmod +x "$WORK/bin/apksigner"
# A PATH without any installed apksigner, holding only what the script calls.
for tool in bash sh cat find sort tail grep sed tr wc; do
  ln -s "$(command -v "$tool")" "$WORK/tools/$tool"
done

APK="$WORK/app release.apk"
: > "$APK"
DIGEST=0a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f9
UPPER=$(printf '%s' "$DIGEST" | tr 'a-f' 'A-F')
COLONS=$(printf '%s' "$UPPER" | sed 's/../&:/g;s/:$//')
OTHER=ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff

# certs <line>...: what the fake apksigner reports.
certs() {
  printf '%s\n' "$@" > "$WORK/certs"
}

# run <args>: sets OUT and STATUS.
run() {
  STATUS=0
  OUT=$(PATH="$WORK/bin:$WORK/tools" FAKE_CERTS="$WORK/certs" \
    "$ROOT/scripts/verify-apk-cert.sh" "$@" 2>&1) || STATUS=$?
}

# expect <name> <status> <output substring>
expect() {
  if [[ $STATUS -eq $2 && "$OUT" == *"$3"* ]]; then
    echo "ok   $1"
  else
    echo "FAIL $1 (status $STATUS)"
    printf '%s\n' "$OUT" | sed 's/^/     /'
    FAILED=1
  fi
}

certs "Signer #1 certificate DN: CN=Test" "Signer #1 certificate SHA-256 digest: $DIGEST" \
  "Signer #1 certificate SHA-1 digest: 0000"
run "$APK" "$DIGEST"
expect "accepts the expected signer" 0 "Signer matches $DIGEST"
run "$APK" "$UPPER"
expect "accepts an uppercase expected digest" 0 "Signer matches $DIGEST"
run "$APK" "$COLONS"
expect "accepts a colon-separated expected digest" 0 "Signer matches $DIGEST"
ANDROID_CERT_SHA256="$COLONS" run "$APK"
expect "takes the digest from ANDROID_CERT_SHA256" 0 "Signer matches $DIGEST"
ANDROID_CERT_SHA256="$OTHER" run "$APK" "$DIGEST"
expect "the argument overrides ANDROID_CERT_SHA256" 0 "Signer matches $DIGEST"
run "$APK" "$OTHER"
expect "rejects a wrong signer" 1 "does not match the expected certificate"

certs "Signer #1 certificate SHA-256 digest: $UPPER"
run "$APK" "$DIGEST"
expect "accepts an uppercase digest from apksigner" 0 "Signer matches $DIGEST"

certs "Signer #1 certificate SHA-256 digest: $DIGEST" "Signer #2 certificate SHA-256 digest: $OTHER"
run "$APK" "$DIGEST"
expect "rejects a second signer" 1 "more than one signer"
run "$APK" "$OTHER"
expect "rejects a second signer whichever is expected" 1 "more than one signer"
certs "V2 Signer: certificate SHA-256 digest: $DIGEST" "V3 Signer: certificate SHA-256 digest: $DIGEST"
run "$APK" "$DIGEST"
expect "accepts one certificate listed for two schemes" 0 "Signer matches $DIGEST"

certs "Signer #1 certificate DN: CN=Test" "Signer #1 certificate SHA-1 digest: 0000"
run "$APK" "$DIGEST"
expect "rejects output without a SHA-256 digest" 1 "no certificate SHA-256 digest"
certs ""
run "$APK" "$DIGEST"
expect "rejects empty output" 1 "no certificate SHA-256 digest"

certs "Signer #1 certificate SHA-256 digest: $DIGEST"
FAKE_FAIL=1 run "$APK" "$DIGEST"
expect "keeps apksigner's failure" 3 "DOES NOT VERIFY"

run "$APK"
expect "fails without an expected digest" 1 "No expected certificate digest"
run "$WORK/missing.apk" "$DIGEST"
expect "fails on a missing APK" 1 "No APK at $WORK/missing.apk"
run
expect "no argument is bad usage" 2 "usage:"
run "$APK" "$DIGEST" extra
expect "three arguments are bad usage" 2 "usage:"

mv "$WORK/bin/apksigner" "$WORK/apksigner"
ANDROID_SDK_ROOT="$WORK/no-sdk" run "$APK" "$DIGEST"
expect "reports a missing apksigner" 1 "apksigner not found"

# Without one on PATH, the newest build-tools is used: 34 sorts after 9 by version.
mkdir -p "$WORK/sdk/build-tools/9.0.0" "$WORK/sdk/build-tools/34.0.0"
printf '#!/bin/sh\nexit 9\n' > "$WORK/sdk/build-tools/9.0.0/apksigner"
cp "$WORK/apksigner" "$WORK/sdk/build-tools/34.0.0/apksigner"
chmod +x "$WORK/sdk/build-tools/"*/apksigner
ANDROID_SDK_ROOT="$WORK/sdk" run "$APK" "$DIGEST"
expect "finds the newest apksigner in the SDK" 0 "Signer matches $DIGEST"
ANDROID_HOME="$WORK/sdk" run "$APK" "$DIGEST"
expect "falls back to ANDROID_HOME" 0 "Signer matches $DIGEST"

exit $FAILED
