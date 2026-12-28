"""A pretend TV: Android's simulated secondary display counts as an external one."""

import time

import device

# A density under 120 is silently ignored by Android.
DISPLAY = "640x360/120"


def dock(wait=8):
    device.sh(f"settings put global overlay_display_devices {DISPLAY}")
    time.sleep(wait)


def undock(wait=6):
    device.sh("settings delete global overlay_display_devices")
    time.sleep(wait)


def sleep(wait=3):
    device.sh("input keyevent KEYCODE_SLEEP")
    time.sleep(wait)


def wake(wait=3):
    device.sh("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    time.sleep(wait)
