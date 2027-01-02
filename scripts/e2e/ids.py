"""The app's fixed control IDs, as in android/app/src/main/java/com/odininputmirror/ui/TestIds.kt.

scripts/tests/e2e-ids.test.sh checks that each one is still in the app.
"""

MASTER = "dock:master"
RETROID_CONTROLS = "dock:retroid_controls"
OPEN_SETUP = "dock:setup"
ADD_TILE = "dock:add_tile"

GESTURE_HOME_AS_BACK = "gestures:home_as_back"
GESTURE_SELECT_L1 = "gestures:select_l1_back"
GESTURE_SELECT_R1 = "gestures:select_r1_home"
GESTURE_VIRTUAL_MOUSE = "gestures:virtual_mouse"

BLUETOOTH = "controllers:bluetooth"
MAP_BUTTONS = "controllers:map_buttons"
MENU = "menu"
MENU_NONE = "menu:none"
MENU_AWAY = "menu:away"

USE_EXTRAS = "extras:use"

AUTO_CLOSE_ADD = "autoclose:add"
PICKER_DONE = "autoclose:picker_done"

NOTIFICATIONS = "settings:notifications"
CONNECT_DELAY = "settings:connect_delay"
BLUETOOTH_RECONNECT = "settings:bluetooth_reconnect"
DISCONNECT_DELAY = "settings:disconnect_delay"
SAVE_BACKUP = "settings:save_backup"
RESTORE_BACKUP = "settings:restore_backup"
SHARE_REPORT = "settings:share_report"
SAVE_REPORT = "settings:save_report"
CLEAR_LOGS = "settings:clear_logs"
RESET_APP = "settings:reset"
CHECK_UPDATES = "settings:check_updates"
LICENSES = "settings:licenses"
LICENSES_PAGE = "licenses:page"

WIZARD_LEAVE = "wizard:leave"
WIZARD_BACK = "wizard:back"
WIZARD_NEXT = "wizard:next"
WIZARD_DONE = "wizard:done"
WIZARD_DEVICE = "wizard:device:"
WIZARD_NOTIFICATIONS = "wizard:notifications"
WIZARD_NOTIFICATIONS_STATE = "wizard:notifications:"

DIALOG_LEAVE_SETUP = "dialog:leave_setup"
DIALOG_MAP_BUTTONS = "dialog:map_buttons"
DIALOG_ADD_APP = "dialog:add_app"
DIALOG_TURN_OFF_APP = "dialog:turn_off_app"
DIALOG_CLEAR_LOGS = "dialog:clear_logs"
DIALOG_SETTINGS_TOO_NEW = "dialog:settings_too_new"
DIALOG_SAVE_MAPPING = "dialog:save_mapping"
DIALOG_CHOOSE_BACKUP = "dialog:choose_backup"
DIALOG_RESTORE_BACKUP = "dialog:restore_backup"
DIALOG_RENAME = "dialog:rename"
DIALOG_ORIGINAL_NAME = "dialog:original_name"
DIALOG_CANCEL = "dialog:cancel"
DIALOG_CONFIRM = "dialog:confirm"
DIALOG_KEEP_OFF = "dialog:keep_off"

SETUP_MAP_ALL = "setup:map_all"
SETUP_RENAME = "setup:rename"
SETUP_CLOSE = "setup:close"
SETUP_NEXT = "setup:next"
SETUP_STEP = "setup:step"
RESET_FOOTER = "reset:footer"
RESET_CONFIRM = "reset:confirm"
PRESET_FIELD = "preset:field"
CHANGE_CANCEL = "change:cancel"
CHANGE_DONE = "change:done"

HEADLINE = "dock:headline"


def part(owner, name):
    """A number row's lower, field or raise, or a backup by its file name."""
    return f"{owner}:{name}"


def rail(tab):
    return f"rail:{tab}"


def slot(player, part="card"):
    return f"controllers:slot:{player}:{part}"


def extra(id):
    return f"extras:extra:{id}"


def extra_option(extra_id, option):
    return f"extras:option:{extra_id}:{option}"


def extra_number(extra_id):
    return f"extras:number:{extra_id}"


def auto_close_app(package):
    return f"autoclose:app:{package}"


def auto_close_pick(package):
    return f"autoclose:pick:{package}"


def help_topic(id):
    return f"help:topic:{id}"


def help_page(id):
    return f"help:page:{id}"


def wizard_step(step):
    return f"wizard:step:{step}"


def preset(index):
    return f"preset:field:{index}"


def change(role, direction=0):
    return f"change:{role}:{direction}"


def callout(icon):
    return f"callout:{icon}"


def headline(string_name):
    """[string_name] is the headline's name in strings.xml."""
    return f"dock:headline:{string_name}"


def summary(string_name):
    return f"dock:summary:{string_name}"


def value(row, string_name):
    """A Dock status table value; [row] is display, forwarding or controller."""
    return f"dock:value:dock_{row}:{string_name}"


def detail(row, string_name):
    return f"dock:detail:dock_{row}:{string_name}"
