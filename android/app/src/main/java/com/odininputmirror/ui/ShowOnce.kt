package com.odininputmirror.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/**
 * Show [message] in [host], then call [onShown] so the owner clears it and the same words can be
 * shown again later. Cleared only after the snackbar closes: clearing first would change the key
 * and cancel the snackbar the moment it appeared.
 */
@Composable
internal fun ShowOnce(
    message: String?,
    host: SnackbarHostState,
    onShown: () -> Unit,
) {
    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        host.showSnackbar(text)
        onShown()
    }
}
