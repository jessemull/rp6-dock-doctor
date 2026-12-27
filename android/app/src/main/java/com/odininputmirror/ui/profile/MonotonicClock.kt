package com.odininputmirror.ui.profile

/** Milliseconds for timing holds and keep-alives: a wall-clock step never moves it. */
internal fun monotonicMs(): Long = System.nanoTime() / 1_000_000L
