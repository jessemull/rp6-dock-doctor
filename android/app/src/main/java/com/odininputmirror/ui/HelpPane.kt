package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.ui.profile.AnchorFocus
import com.odininputmirror.ui.profile.FocusAnchor

private data class HelpTopic(
    val id: String,
    val label: String,
)

private data class HelpGroup(
    val label: String,
    val topics: List<HelpTopic>,
)

private val helpGroups =
    listOf(
        HelpGroup(
            "Start",
            listOf(
                HelpTopic("about-app", "What This App Is"),
                HelpTopic("first-session", "First Session"),
                HelpTopic("forwarding", "How Forwarding Works"),
            ),
        ),
        HelpGroup(
            "Settings",
            listOf(
                HelpTopic("dock", "Dock Settings"),
                HelpTopic("controllers", "Controllers"),
                HelpTopic("gestures", "Gestures"),
                HelpTopic("extras", "Extras"),
                HelpTopic("emulators", "Emulators"),
                HelpTopic("settings", "Settings"),
            ),
        ),
        HelpGroup(
            "Use",
            listOf(
                HelpTopic("tasks", "Common Tasks"),
                HelpTopic("problems", "If Something Is Wrong"),
                HelpTopic("recovery", "Recovery and Uninstall"),
                HelpTopic("support", "About and Support"),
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
    HelpScrollColumn(spacing = 4.dp) {
        Text(
            "Help",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        helpGroups.forEachIndexed { index, group ->
            Column(
                modifier = Modifier.padding(top = if (index == 0) 10.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(3.dp)
                                .height(16.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(MaterialTheme.colorScheme.primary),
                    )
                    Text(
                        group.label,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                group.topics.forEach { topic ->
                    val restore = topic.id == restoreTopicId
                    HelpTopicRow(
                        label = topic.label,
                        anchor = if (restore) restoreAnchor else null,
                        onFocused = if (restore) onRestored else null,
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
    HelpScrollColumn {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HelpBackArrow(onClick = onBack, anchor = backAnchor)
            Text(
                topic.label,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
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
