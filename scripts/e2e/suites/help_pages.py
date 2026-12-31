"""Every Help page opens, shows its text, and Back returns to the list."""

import ids
import state
import ui

ORDER = 90

TOPICS = [
    "about-app", "first-session", "forwarding", "dock", "gestures", "controllers", "extras",
    "emulators", "settings", "tasks", "problems", "recovery", "support",
]


def find_topic(topic):
    """Whether the topic's row is in the list, scrolled into view."""
    ui.scroll(down=False, times=4)
    for _ in range(6):
        node = ui.find(ids.help_topic(topic))
        if node and node.centre[1] < 1000:
            return True
        ui.scroll()
    return False


def help_pages(report):
    state.launch()
    ui.tap_id(ids.rail("Help"), wait=2)
    for topic in TOPICS:
        if not find_topic(topic):
            report.check(f"Help: {topic} is listed", False, str(ui.texts()[-10:]))
            continue
        ui.tap_id(ids.help_topic(topic), wait=2)
        words = sum(len(text.split()) for text in ui.words(ids.help_page(topic)))
        ui.key("BACK", wait=1.5)
        back = not ui.has_id(ids.help_page(topic)) and any(id.startswith(ids.help_topic("")) for id in ui.ids_shown())
        report.check(f"Help: {topic} opens, and Back returns", words > 20 and back,
                     f"{words} words, back at the list: {back}")


def run(report):
    help_pages(report)
