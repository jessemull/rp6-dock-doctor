"""Every Help page opens, shows its text, and Back returns to the list."""

import state
import ui

ORDER = 90

TOPICS = [
    "What Is Dock Doctor?", "Initial Setup", "How Forwarding Works", "Dock", "Gestures",
    "Controllers", "Extras", "Auto-Close", "Settings", "Common Tasks", "Troubleshooting",
    "Reset & Uninstall", "Support",
]
# Text right of this is in the pane, not in the tab rail.
PANE = 300


def find_topic(title):
    """The topic's row in the list; some titles are also tab names in the rail."""
    ui.scroll(down=False, times=4)
    for _ in range(6):
        rows = [node for node in ui.nodes() if node.text == title and node.centre[0] > PANE
                and node.centre[1] < 1000]
        if rows:
            return rows[-1]
        ui.scroll()
    return None


def help_pages(report):
    state.launch()
    ui.tap("Help", wait=2, index=0)
    for title in TOPICS:
        row = find_topic(title)
        if not row:
            report.check(f"Help: {title} is listed", False, str(ui.texts()[-10:]))
            continue
        ui.tap_at(*row.centre, wait=2)
        words = sum(len(node.text.split()) for node in ui.nodes() if node.centre[0] > PANE)
        ui.key("BACK", wait=1.5)
        back = ui.has("Getting Started") or ui.has("Get Help") or ui.has("Tabs")
        report.check(f"Help: {title} opens, and Back returns", words > 20 and back,
                     f"{words} words, back at the list: {back}")


def run(report):
    help_pages(report)
