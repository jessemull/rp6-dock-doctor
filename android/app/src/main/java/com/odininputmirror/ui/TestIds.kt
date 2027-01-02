package com.odininputmirror.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId

/**
 * Fixed IDs for the controls the device tests use (`scripts/e2e/ids.py`), so that rewording or
 * moving a control does not break a test. A change here needs the same change there.
 */
internal object TestIds {
    const val MASTER = "dock:master"
    const val RETROID_CONTROLS = "dock:retroid_controls"
    const val OPEN_SETUP = "dock:setup"
    const val ADD_TILE = "dock:add_tile"

    const val GESTURE_HOME_AS_BACK = "gestures:home_as_back"
    const val GESTURE_SELECT_L1 = "gestures:select_l1_back"
    const val GESTURE_SELECT_R1 = "gestures:select_r1_home"
    const val GESTURE_VIRTUAL_MOUSE = "gestures:virtual_mouse"

    const val BLUETOOTH = "controllers:bluetooth"
    const val MAP_BUTTONS = "controllers:map_buttons"
    const val MENU = "menu"
    const val MENU_NONE = "menu:none"
    const val MENU_AWAY = "menu:away"

    const val USE_EXTRAS = "extras:use"

    const val AUTO_CLOSE_ADD = "autoclose:add"
    const val PICKER_DONE = "autoclose:picker_done"

    const val NOTIFICATIONS = "settings:notifications"
    const val CONNECT_DELAY = "settings:connect_delay"
    const val BLUETOOTH_RECONNECT = "settings:bluetooth_reconnect"
    const val DISCONNECT_DELAY = "settings:disconnect_delay"
    const val SAVE_BACKUP = "settings:save_backup"
    const val RESTORE_BACKUP = "settings:restore_backup"
    const val SHARE_REPORT = "settings:share_report"
    const val SAVE_REPORT = "settings:save_report"
    const val CLEAR_LOGS = "settings:clear_logs"
    const val RESET_APP = "settings:reset"
    const val CHECK_UPDATES = "settings:check_updates"
    const val LICENSES = "settings:licenses"
    const val LICENSES_PAGE = "licenses:page"
    const val BACK_ARROW = "back_arrow"

    const val WIZARD_LEAVE = "wizard:leave"
    const val WIZARD_BACK = "wizard:back"
    const val WIZARD_NEXT = "wizard:next"
    const val WIZARD_DONE = "wizard:done"
    const val WIZARD_DEVICE = "wizard:device:"
    const val WIZARD_NOTIFICATIONS = "wizard:notifications"
    const val WIZARD_NOTIFICATIONS_STATE = "wizard:notifications:"

    const val DIALOG_LEAVE_SETUP = "dialog:leave_setup"
    const val DIALOG_MAP_BUTTONS = "dialog:map_buttons"
    const val DIALOG_ADD_APP = "dialog:add_app"
    const val DIALOG_TURN_OFF_APP = "dialog:turn_off_app"
    const val DIALOG_CLEAR_LOGS = "dialog:clear_logs"
    const val DIALOG_RESET = "dialog:reset"
    const val DIALOG_TURN_OFF_FAILED = "dialog:turn_off_failed"
    const val DIALOG_SETTINGS_TOO_NEW = "dialog:settings_too_new"
    const val DIALOG_SAVE_MAPPING = "dialog:save_mapping"
    const val DIALOG_RESTORE_BACKUP = "dialog:restore_backup"
    const val LOWER = "lower"
    const val FIELD = "field"
    const val RAISE = "raise"
    const val BACKUP = "backup"
    const val DIALOG_CHOOSE_BACKUP = "dialog:choose_backup"
    const val DIALOG_RENAME = "dialog:rename"
    const val DIALOG_ORIGINAL_NAME = "dialog:original_name"
    const val DIALOG_CANCEL = "dialog:cancel"
    const val DIALOG_CONFIRM = "dialog:confirm"
    const val DIALOG_KEEP_OFF = "dialog:keep_off"
    const val DIALOG_DISCARD = "dialog:discard"

    const val SETUP_TEST = "setup:test"
    const val SETUP_MAP_ALL = "setup:map_all"
    const val SETUP_RENAME = "setup:rename"
    const val SETUP_CLOSE = "setup:close"
    const val SETUP_PREVIOUS = "setup:previous"
    const val SETUP_NEXT = "setup:next"
    const val SETUP_DONE = "setup:done"
    const val CHANGE_CANCEL = "change:cancel"

    fun rail(tab: String): String = "rail:$tab"

    fun slot(
        player: Int,
        part: String = "card",
    ): String = "controllers:slot:$player:$part"

    fun extra(id: String): String = "extras:extra:$id"

    fun extraOption(
        extraId: String,
        optionId: String,
    ): String = "extras:option:$extraId:$optionId"

    /** One part of [owner]: a number row's [LOWER], [FIELD] or [RAISE], or a [BACKUP] by its file name. */
    fun part(
        owner: String,
        name: String,
    ): String = "$owner:$name"

    fun extraNumber(extraId: String): String = "extras:number:$extraId"

    fun autoCloseApp(packageName: String): String = "autoclose:app:$packageName"

    fun autoClosePick(packageName: String): String = "autoclose:pick:$packageName"

    fun helpTopic(id: String): String = "help:topic:$id"

    fun helpPage(id: String): String = "help:page:$id"

    fun wizardStep(step: Int): String = "wizard:step:$step"

    fun mappingStep(
        role: String,
        direction: Int,
    ): String = "setup:step:$role:$direction"
}

/**
 * An ID that says which string is showing, as `dock:headline:dock_overall_playing`, so a test can
 * check the state without reading the sentence.
 */
@Composable
internal fun stateTag(
    prefix: String,
    @StringRes shown: Int,
): String = "$prefix:${LocalResources.current.getResourceEntryName(shown)}"

/** Lets `uiautomator` see test tags as resource IDs. Each window needs its own. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.exposeTestIds(): Modifier = semantics { testTagsAsResourceId = true }
