package com.odininputmirror

import android.app.Application
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.data.pack.PackFault
import com.odininputmirror.data.pack.PackIssue
import com.odininputmirror.data.pack.PackLoader
import com.odininputmirror.domain.model.BaselineProblem
import com.odininputmirror.domain.model.RestoreDetail
import com.odininputmirror.domain.model.RestoreStep
import com.odininputmirror.domain.pack.HookAction
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowBuild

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

    @Test
    fun theShippedPackLoadsAndItsNoticesReadAsBefore() {
        ShadowBuild.setModel("Retroid Pocket 6")
        val loader = PackLoader(context)

        val pack = checkNotNull(loader.loadDevicePack())

        assertEquals(
            listOf("RP6 Dock Doctor" to "Display connected.", "RP6 Dock Doctor" to "Display disconnected."),
            (pack.dockHooks + pack.undockHooks).map { it.notice(context) },
        )
        assertEquals(true, "notify" in loader.loadActionCatalog().allowedTypes)
        assertEquals(emptyList<PackIssue>(), loader.problems())
    }

    @Test
    fun aKeyThisBuildLacksLeavesThePacksOwnWords() {
        val notice = HookAction("notify", title = "Own title", text = "Own text", textKey = "from_a_newer_build")

        assertEquals("Own title" to "Own text", notice.notice(context))
    }

    @Test
    fun packRejectionsReadAsBefore() {
        val problem =
            PackProblem.PacksNotLoaded(
                listOf(
                    PackIssue.Rejected("packs/devices/a.json", PackFault.WrongVersion(2, 1)),
                    PackIssue.NoDevicePack("Pixel"),
                ),
            )

        assertEquals(
            "packs/devices/a.json rejected: version 2 (this build reads version 1)\n" +
                "no device pack names model \"Pixel\"; device hooks and extras are off",
            problem.notice(context).second,
        )
    }
}
