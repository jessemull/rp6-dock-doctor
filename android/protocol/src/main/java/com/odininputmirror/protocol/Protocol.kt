package com.odininputmirror.protocol

/**
 * Version of the app ↔ daemon contract: the command line, the control fifo, and the config,
 * heartbeat and hidden-state formats. `input_mirror.c` defines the same number as
 * `INPUT_MIRROR_PROTOCOL_VERSION`, and the golden files under `src/test/resources/golden/` are read
 * by both test suites, so the two ends cannot drift apart silently.
 *
 * Version 1 is every daemon that predates the handshake (it reports no version at all).
 */
const val PROTOCOL_VERSION = 2
