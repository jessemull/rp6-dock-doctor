"""PASS/FAIL lines, a screenshot for each failure, and the summary."""

import ui
from state import OUT


class Report:
    def __init__(self):
        self.suite = ""
        self.passed = 0
        self.failed = []
        self.skipped = []

    def check(self, name, ok, detail=""):
        label = f"{self.suite}: {name}"
        if ok:
            self.passed += 1
            print(f"PASS {label}", flush=True)
            return True
        self.failed.append(label)
        shot = OUT / "fail" / f"{len(self.failed):02d}-{self.suite}.png"
        shot.parent.mkdir(parents=True, exist_ok=True)
        try:
            ui.screenshot(shot)
        except Exception:  # A lost screenshot must not hide the failure itself.
            shot = "no screenshot"
        print(f"FAIL {label}  [{detail}]  {shot}", flush=True)
        return False

    def skip(self, name, why):
        self.skipped.append(f"{self.suite}: {name}")
        print(f"SKIP {self.suite}: {name}  [{why}]", flush=True)

    def summary(self):
        print(f"\n{self.passed} passed, {len(self.failed)} failed, {len(self.skipped)} skipped")
        for name in self.failed:
            print(f"  FAIL {name}")
