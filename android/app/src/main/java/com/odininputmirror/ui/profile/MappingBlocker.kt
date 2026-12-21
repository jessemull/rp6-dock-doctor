package com.odininputmirror.ui.profile

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

/** Why a mapping screen can't go on. Kept as an id so the controllers stay free of a Context. */
enum class MappingBlocker(
    @param:StringRes val text: Int,
) {
    TestNeedsForwarding(R.string.mapping_blocker_test_needs_forwarding),
    WizardNeedsForwarding(R.string.mapping_blocker_wizard_needs_forwarding),
    NotMappable(R.string.mapping_blocker_not_mappable),
    ControllersUnreadable(R.string.mapping_blocker_controllers_unreadable),
    BuiltInUnreadable(R.string.mapping_blocker_built_in_unreadable),
}

@Composable
fun MappingBlocker.label(): String = stringResource(text)
