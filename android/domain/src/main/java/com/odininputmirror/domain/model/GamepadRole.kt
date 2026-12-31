package com.odininputmirror.domain.model

/**
 * The standard gamepad's controls, named exactly as SDL's GameControllerDB names them, and the
 * Retroid's own Home and Back buttons.
 *
 * This is the vocabulary profiles and remaps speak: a profile says which of the pad's controls plays
 * each role, a remap says which role the user wants a role to act as. Neither mentions raw codes on
 * the target side, so both survive the target being a different handheld.
 */
enum class GamepadRole(
    val sdlName: String,
) {
    A("a"),
    B("b"),
    X("x"),
    Y("y"),
    BACK("back"),
    START("start"),
    LEFTSTICK("leftstick"),
    RIGHTSTICK("rightstick"),
    LEFTSHOULDER("leftshoulder"),
    RIGHTSHOULDER("rightshoulder"),
    DPUP("dpup"),
    DPDOWN("dpdown"),
    DPLEFT("dpleft"),
    DPRIGHT("dpright"),
    LEFTX("leftx"),
    LEFTY("lefty"),
    RIGHTX("rightx"),
    RIGHTY("righty"),
    LEFTTRIGGER("lefttrigger"),
    RIGHTTRIGGER("righttrigger"),

    // The rear buttons, by SDL's paddle names: paddle1 is under the right hand and paddle2 under the
    // left, which is where the Retroid has its M1 and M2.
    M1("paddle1"),
    M2("paddle2"),

    // The Retroid's own Home and Back. Only ever what a control acts as, never one of the pad's own, so
    // the names are ours: SDL's `guide` would make a database profile claim the pad's Home button.
    SYSTEM_HOME("retroid_home"),
    SYSTEM_BACK("retroid_back"),
    ;

    /** One of the Retroid's own buttons: something to act as, but not a control on a pad. */
    val isSystem: Boolean get() = this == SYSTEM_HOME || this == SYSTEM_BACK

    /** One of the two rear buttons, which only some handhelds and controllers have. */
    val isRearKey: Boolean get() = this == M1 || this == M2

    /** A stick axis: its source is a whole axis, and it fills two direction slots. */
    val isStick: Boolean get() = this == LEFTX || this == LEFTY || this == RIGHTX || this == RIGHTY

    companion object {
        private val bySdl = entries.associateBy { it.sdlName }

        /** The role SDL calls [name], or null for one this app has no slot for (`guide`, `misc1`…). */
        fun fromSdl(name: String): GamepadRole? = bySdl[name]
    }
}
