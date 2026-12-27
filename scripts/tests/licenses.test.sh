#!/usr/bin/env bash
# third-party/licenses.txt is the notice text shipped to users: it must carry every bundled
# asset's copyright lines and license text.
set -euo pipefail

cd "$(dirname "$0")/../../third-party"
FAILED=0
for license in */LICENSE.txt; do
  while IFS= read -r line; do
    # The OFL's preamble and its headings differ slightly between the two font releases; the
    # copyright lines must match exactly, the body is included once.
    case "$license" in
      inter/*|promptfont/*) [[ "$line" == Copyright* ]] || continue ;;
    esac
    [[ -z "${line//[[:space:]]/}" ]] && continue
    trimmed="${line%"${line##*[![:space:]]}"}"
    if ! grep -qF -- "$trimmed" licenses.txt; then
      echo "FAIL licenses.txt lacks a line of $license: $trimmed"
      FAILED=1
    fi
  done < <(tr -d '\r' < "$license")
done
grep -qF "SIL OPEN FONT LICENSE Version 1.1" licenses.txt || { echo "FAIL licenses.txt lacks the OFL"; FAILED=1; }
[ "$FAILED" -eq 0 ] && echo "ok   licenses.txt covers every third-party license"
exit $FAILED
