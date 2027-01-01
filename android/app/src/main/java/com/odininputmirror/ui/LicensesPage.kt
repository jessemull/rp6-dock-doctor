package com.odininputmirror.ui

import android.content.Context
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.odininputmirror.R
import com.odininputmirror.ui.profile.AnchorFocus
import com.odininputmirror.ui.profile.FocusAnchor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The notices and licence texts that have to travel with what the app is built from. */
@Composable
internal fun LicensesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val text by produceState<String?>(null) { value = withContext(Dispatchers.IO) { readLicenses(context) } }
    val backAnchor = remember { FocusAnchor() }
    AnchorFocus(backAnchor, key = Unit)
    BackHandler(onBack = onBack)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HelpBackArrow(onClick = onBack, anchor = backAnchor)
            SectionHeader(stringResource(R.string.settings_licenses))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        text?.let { licenses ->
            PaneColumn(Modifier.weight(1f).testTag(TestIds.LICENSES_PAGE)) { HelpBody(licenses) }
        }
    }
}

internal fun readLicenses(context: Context): String =
    context.assets
        .open("licenses.txt")
        .bufferedReader()
        .use { it.readText() }
        .trim()
