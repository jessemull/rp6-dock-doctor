package com.odininputmirror

import android.app.Application
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.domain.model.BaselineProblem
import com.odininputmirror.domain.model.RestoreDetail
import com.odininputmirror.domain.model.RestoreStep
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ProblemTextTest {
    private val context: Application = RuntimeEnvironment.getApplication()

    @Test
    fun whatTheLayersBelowReportIsWordedFromResources() {
        assertEquals("Dock Extras", RestoreStep.DockExtras.label(context))
        assertEquals("Could not restore: a, b.", RestoreDetail.ExtrasRemaining(listOf("a", "b")).text(context))
        assertEquals(
            "Saved system-extra baselines could not be read; kept as x.corrupt-1. " +
                "Values changed while docked may need restoring by hand.",
            BaselineProblem.Unreadable("x.corrupt-1").text(context),
        )
        assertEquals("No dock extras for this model", PackProblem.NoPackForModel.notice(context).first)
    }
}
