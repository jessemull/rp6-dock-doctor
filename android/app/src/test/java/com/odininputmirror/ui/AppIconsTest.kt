package com.odininputmirror.ui

import androidx.compose.ui.graphics.ImageBitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppIconsTest {
    private var loads = 0

    @Before
    fun startEmpty() = AppIcons.forget()

    private fun load(): ImageBitmap {
        loads++
        return ImageBitmap(1, 1)
    }

    @Test
    fun anIconIsDrawnOnceUntilTheAppsMayHaveChanged() {
        val first = AppIcons.read("org.a.one", ::load)
        assertSame(first, AppIcons.kept("org.a.one"))
        assertSame(first, AppIcons.read("org.a.one", ::load))
        assertEquals(1, loads)

        AppIcons.forget()

        assertNull(AppIcons.kept("org.a.one"))
        AppIcons.read("org.a.one", ::load)
        assertEquals(2, loads)
    }

    @Test
    fun anIconThatFailedIsTriedAgain() {
        assertNull(AppIcons.read("org.a.one") { error("not installed") })
        assertNotNull(AppIcons.read("org.a.one", ::load))
    }

    @Test
    fun aLongListOfAppsDoesNotKeepEveryIcon() {
        repeat(200) { AppIcons.read("org.a.app$it", ::load) }
        assertNull(AppIcons.kept("org.a.app0"))
        assertNotNull(AppIcons.kept("org.a.app199"))
    }
}
