package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.odininputmirror.R
import com.odininputmirror.ui.profile.AnchorFocus
import com.odininputmirror.ui.profile.FocusAnchor

private data class HelpTopic(
    val id: String,
    @param:StringRes val label: Int,
)

private data class HelpGroup(
    @param:StringRes val label: Int,
    @param:StringRes val description: Int,
    val topics: List<HelpTopic>,
)

private val helpGroups =
    listOf(
        HelpGroup(
            R.string.help_start,
            R.string.help_start_description,
            listOf(
                HelpTopic("about-app", R.string.help_what_this_app_is),
                HelpTopic("first-session", R.string.help_first_session),
                HelpTopic("forwarding", R.string.help_how_forwarding_works),
            ),
        ),
        HelpGroup(
            R.string.help_tabs,
            R.string.help_tabs_description,
            listOf(
                HelpTopic("dock", R.string.help_dock_settings),
                HelpTopic("gestures", R.string.app_rail_gestures),
                HelpTopic("controllers", R.string.app_rail_controllers),
                HelpTopic("extras", R.string.app_rail_extras),
                HelpTopic("emulators", R.string.app_rail_emulators),
                HelpTopic("settings", R.string.app_rail_settings),
            ),
        ),
        HelpGroup(
            R.string.help_use,
            R.string.help_use_description,
            listOf(
                HelpTopic("tasks", R.string.help_common_tasks),
                HelpTopic("problems", R.string.help_if_something_is_wrong),
                HelpTopic("recovery", R.string.help_recovery_and_uninstall),
                HelpTopic("support", R.string.help_about_and_support),
            ),
        ),
    )

private val helpTopics = helpGroups.flatMap { it.topics }.associateBy { it.id }

@Composable
internal fun HelpPane() {
    var topicId by rememberSaveable { mutableStateOf<String?>(null) }
    var restoreTopicId by rememberSaveable { mutableStateOf<String?>(null) }
    val topic = topicId?.let { helpTopics[it] }

    if (topic == null) {
        HelpContents(
            restoreTopicId = restoreTopicId,
            onRestored = { restoreTopicId = null },
            onOpen = { id ->
                restoreTopicId = id
                topicId = id
            },
        )
    } else {
        HelpTopicPage(topic = topic, onBack = { topicId = null })
    }
}

@Composable
private fun HelpContents(
    restoreTopicId: String?,
    onRestored: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val restoreAnchor = remember { FocusAnchor() }
    AnchorFocus(restoreAnchor, key = restoreTopicId, enabled = restoreTopicId != null)
    PaneColumn {
        helpGroups.forEachIndexed { index, group ->
            SectionHeader(stringResource(group.label), stringResource(group.description), spaced = index > 0)
            SettingsGroup {
                group.topics.forEachIndexed { topicIndex, topic ->
                    if (topicIndex > 0) SettingsGroupDivider()
                    val restore = topic.id == restoreTopicId
                    HelpTopicRow(
                        label = stringResource(topic.label),
                        anchor = if (restore) restoreAnchor else null,
                        onFocused = if (restore) onRestored else null,
                        modifier = Modifier.testTag(TestIds.helpTopic(topic.id)),
                    ) { onOpen(topic.id) }
                }
            }
        }
    }
}

@Composable
private fun HelpTopicPage(
    topic: HelpTopic,
    onBack: () -> Unit,
) {
    val backAnchor = remember { FocusAnchor() }
    AnchorFocus(backAnchor, key = topic.id)
    BackHandler(onBack = onBack)
    Column(modifier = Modifier.fillMaxWidth()) {
        // The header stays put while the text scrolls under it, so Back is always one press away.
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HelpBackArrow(onClick = onBack, anchor = backAnchor)
            SectionHeader(stringResource(topic.label))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        PaneColumn(Modifier.weight(1f).testTag(TestIds.helpPage(topic.id))) {
            when (topic.id) {
                "about-app" -> AboutAppTopic()
                "first-session" -> FirstSessionTopic()
                "forwarding" -> ForwardingTopic()
                "dock" -> DockSettingsTopic()
                "controllers" -> ControllersTopic()
                "gestures" -> GesturesTopic()
                "extras" -> ExtrasTopic()
                "emulators" -> EmulatorsTopic()
                "settings" -> SettingsTopic()
                "tasks" -> TasksTopic()
                "problems" -> ProblemsTopic()
                "recovery" -> RecoveryTopic()
                "support" -> SupportTopic()
            }
        }
    }
}
