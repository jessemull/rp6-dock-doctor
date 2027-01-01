package com.odininputmirror.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/**
 * This flow while a screen is collecting [state], with the latest value again each time one starts.
 * The supervisor publishes all through a game, and a screen nobody sees has nothing to read for.
 */
internal fun <T> Flow<T>.whileShown(state: MutableStateFlow<*>): Flow<T> {
    val shown = state.subscriptionCount.map { it > 0 }.distinctUntilChanged()
    return combine(shown) { value, isShown -> value to isShown }
        .filter { (_, isShown) -> isShown }
        .map { (value, _) -> value }
}
