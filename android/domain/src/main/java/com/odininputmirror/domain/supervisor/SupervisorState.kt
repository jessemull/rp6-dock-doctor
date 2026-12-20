package com.odininputmirror.domain.supervisor

/** What the supervisor is doing, as the ongoing notification reports it. */
enum class SupervisorState {
    WaitingForDock,
    Disabled,
    WaitingForInternalController,
    WaitingForExternalController,
    HandheldDocked,
    Starting,
    Active,
    Restarting,
    MirrorStartFailed,
    Error,
    DaemonIncompatible,
    SettingsTooNew,
}
