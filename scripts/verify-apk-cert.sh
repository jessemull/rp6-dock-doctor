#!/usr/bin/env bash
# Check that an APK is signed by the expected certificate. Used by release.yml; run it locally on
# any signed APK before tagging.
# Usage: scripts/verify-apk-cert.sh <apk> [expected-sha256]
# The expected digest defaults to $ANDROID_CERT_SHA256, colon-separated or bare hex, any case.
set -euo pipefail

if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo "usage: $0 <apk> [expected-sha256]" >&2
  exit 2
fi
apk="$1"
expected="${2:-${ANDROID_CERT_SHA256:-}}"
if [[ -z "$expected" ]]; then
  echo "No expected certificate digest: pass one or set ANDROID_CERT_SHA256." >&2
  exit 1
fi
if [[ ! -f "$apk" ]]; then
  echo "No APK at $apk" >&2
  exit 1
fi

sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
# `|| true` keeps a missing SDK or an unexpected output format from ending the script (set -e)
# before the message below says what was wrong.
apksigner="$(command -v apksigner || find "$sdk/build-tools" -type f -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)"
if [[ -z "$apksigner" ]]; then
  echo "apksigner not found on PATH or under $sdk/build-tools" >&2
  exit 1
fi

certs="$("$apksigner" verify --print-certs -Werr "$apk")"
printf '%s\n' "$certs"

# One line per signer and scheme, e.g. "Signer #1 certificate SHA-256 digest: <hex>" or
# "V2 Signer: certificate SHA-256 digest: <hex>". The digest is the text after the last colon;
# the label itself contains hex letters, so it must not be included.
digests="$(printf '%s\n' "$certs" | grep -F 'certificate SHA-256 digest:' | sed 's/.*://' | tr -d '[:blank:]\r:' | tr 'A-F' 'a-f' | sort -u || true)"
want="$(printf '%s' "$expected" | tr -d '[:space:]:' | tr 'A-F' 'a-f')"

if [[ -z "$digests" ]]; then
  echo "apksigner reported no certificate SHA-256 digest." >&2
  exit 1
fi
if [[ "$(printf '%s\n' "$digests" | wc -l | tr -d ' ')" != 1 ]]; then
  echo "APK has more than one signer certificate:" >&2
  printf '  %s\n' $digests >&2
  exit 1
fi
if [[ "$digests" != "$want" ]]; then
  echo "APK signer SHA-256 does not match the expected certificate." >&2
  echo "  signer   $digests" >&2
  echo "  expected $want" >&2
  exit 1
fi
echo "Signer matches $want"
