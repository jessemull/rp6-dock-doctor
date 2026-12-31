#!/usr/bin/env bash
# Every fixed ID the device tests use must still be in the app.
set -euo pipefail

cd "$(dirname "$0")/../.."

python3 -I - <<'PY'
import ast
import pathlib
import sys

ui = pathlib.Path("android/app/src/main/java/com/odininputmirror/ui")
app = "\n".join(path.read_text() for path in ui.rglob("*.kt"))
tree = ast.parse(pathlib.Path("scripts/e2e/ids.py").read_text())

missing = []
parts = 0
for node in ast.walk(tree):
    # Docstrings are sentences; IDs have no spaces.
    if isinstance(node, ast.Constant) and isinstance(node.value, str) and node.value and " " not in node.value:
        parts += 1
        # An ID is written whole in the app, or as the start of a template such as "rail:$tab".
        # Some are joined in the app, as "$PRESET_FIELD_TAG:$index" is, so the ending may be missing.
        forms = (node.value, node.value.removesuffix(":dock_").removesuffix(":"))
        if not node.value.startswith((":", "dock_")) and not any('"' + form in app for form in forms):
            missing.append(node.value)

if missing or not parts:
    sys.exit(f"ids.py names IDs the app does not have: {missing}")
print(f"e2e ids: {parts} found in the app")
PY
