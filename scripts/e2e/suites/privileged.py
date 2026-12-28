"""The existing on-device checks of the privileged service, the daemon update and reconcile."""

import subprocess

import device
import state

ORDER = 0


def run(report):
    script = state.ROOT.parent / "device-check.sh"
    done = subprocess.run(
        [str(script), "all", str(state.APK)], capture_output=True, text=True, timeout=600,
        env={**__import__("os").environ, "PKG": device.PKG},
    )
    lines = [line for line in done.stdout.splitlines() if line.startswith(("PASS", "FAIL"))]
    for line in lines:
        report.check(line.split(" ", 1)[1], line.startswith("PASS"), line)
    report.check("device-check.sh completed", done.returncode == 0 and bool(lines),
                 (done.stdout + done.stderr)[-300:])
