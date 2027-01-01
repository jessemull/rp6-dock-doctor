package com.odininputmirror.data

import com.odininputmirror.data.fixtures.RecordingShell
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.Layout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.concurrent.thread

/** The repository's /proc-backed reads, through its injected shell. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidInputDeviceRepositoryReadsTest {
    private var proc = pad(keys = "3", abs = "3")
    private val shell =
        RecordingShell(readResult = { command -> if ("/proc/bus/input/devices" in command) proc else "" })
    private val repository = AndroidInputDeviceRepository(shell = shell, pathExists = { true })

    @Test
    fun aNodesLayoutFollowsItsCapabilitiesWhenNothingElseAboutItChanges() {
        assertEquals(Layout(setOf(0, 1), setOf(0, 1)), repository.readNodeLayout(PATH))

        proc = pad(keys = "5", abs = "3")

        assertEquals(Layout(setOf(0, 2), setOf(0, 1)), repository.readNodeLayout(PATH))
    }

    private fun listReads() = shell.reads.count { "/proc/bus/input/devices" in it }

    @Test
    fun everythingAskedInOneReadComesFromASingleCommand() {
        val key = MappingKey.of(0x2dc8, 0x301b)
        repository.inOneRead {
            repository.identity(key)
            repository.sourceTraits(key)
            repository.twinPassesCodesThrough()
            // One inside another is still the same read.
            repository.inOneRead { repository.readNodeLayout(PATH) }
            proc = pad(keys = "5", abs = "3")
            assertEquals(setOf(0, 1), repository.readNodeLayout(PATH)?.keys)
        }
        assertEquals(1, listReads())

        // Over: the next question is asked afresh.
        assertEquals(setOf(0, 2), repository.readNodeLayout(PATH)?.keys)
        assertEquals(2, listReads())
    }

    @Test
    fun androidsListIsAlsoReadOnceInOneRead() {
        repository.inOneRead {
            repository.frameworkDevices()
            repository.frameworkDevice(PATH)
        }
        assertEquals(1, shell.reads.count { "dumpsys input" in it })
    }

    @Test
    fun oneThreadsHeldReadNeverAnswersAnother() {
        repository.inOneRead {
            repository.readNodeLayout(PATH)
            proc = pad(keys = "5", abs = "3")
            var elsewhere: Layout? = null
            thread { elsewhere = repository.readNodeLayout(PATH) }.join()
            assertEquals(setOf(0, 2), elsewhere?.keys)
            assertEquals(setOf(0, 1), repository.readNodeLayout(PATH)?.keys)
        }
    }

    @Test
    fun aFailureInsideOneReadStillEndsIt() {
        runCatching { repository.inOneRead { error("boom") } }
        repository.readNodeLayout(PATH)
        repository.readNodeLayout(PATH)
        assertEquals(2, listReads())
    }

    @Test
    fun aNodeWithNoCapabilitiesOrNoEntryHasNoLayout() {
        proc = pad(keys = null, abs = null)
        assertNull(repository.readNodeLayout(PATH))
        assertNull(repository.readNodeLayout("/dev/input/event99"))
    }

    @Test
    fun aPadsTraitsAndIdentityComeFromItsOwnEntry() {
        val key = MappingKey.of(0x2dc8, 0x301b)

        assertEquals(setOf(0, 1), repository.sourceTraits(key)?.keys)
        val identity = repository.identity(key)
        assertEquals("Pad", identity?.name)
        assertEquals(0x0111, identity?.version)
        assertEquals("aa:bb", identity?.uniqueId)
        assertEquals(PATH, identity?.path)

        proc = pad(keys = null, abs = null)
        assertNull(repository.sourceTraits(key))
        assertNull(repository.sourceTraits(MappingKey.of(1, 1)))
        assertNull(repository.identity(MappingKey.of(1, 1)))
    }

    @Test
    fun theBuiltInPadsTraitsAreKeptUntilTheControllersChange() {
        // Android lists nothing on a JVM, so the pad is listed the way a mirrored, hidden one is.
        val hidden =
            AndroidInputDeviceRepository(
                shell = shell,
                pathExists = { false },
                hiddenSourcePathProvider = { PATH },
                mirrorRunningProvider = { true },
                // An unrecognised pad is the built-in one only when picked.
                manualInternalIdProvider = { "uniq/aa:bb" },
            )
        assertEquals(setOf(0, 1), hidden.targetTraits()?.keys)

        proc = pad(keys = "5", abs = "3")
        assertEquals(setOf(0, 1), hidden.targetTraits()?.keys)
        hidden.controllersChanged()
        assertEquals(setOf(0, 2), hidden.targetTraits()?.keys)
    }

    @Test
    fun theBuiltInPadsTraitsSayWhetherTheHandheldHasRearButtons() {
        for (rear in listOf(true, false)) {
            val hidden =
                AndroidInputDeviceRepository(
                    shell = shell,
                    pathExists = { false },
                    hiddenSourcePathProvider = { PATH },
                    mirrorRunningProvider = { true },
                    manualInternalIdProvider = { "uniq/aa:bb" },
                    rearKeys = rear,
                )
            assertEquals(rear, hidden.targetTraits()?.rearKeys)
            assertEquals(rear, hidden.dockPadTraits().rearKeys)
        }
    }

    @Test
    fun aBuiltInPadWithNoCapabilitiesHasNoTraits() {
        proc = pad(keys = null, abs = null)
        val hidden =
            AndroidInputDeviceRepository(
                shell = shell,
                pathExists = { false },
                hiddenSourcePathProvider = { PATH },
                mirrorRunningProvider = { true },
                manualInternalIdProvider = { "uniq/aa:bb" },
            )
        assertNull(hidden.targetTraits())
    }

    private fun pad(
        keys: String?,
        abs: String?,
    ): String =
        listOfNotNull(
            "I: Bus=0005 Vendor=2dc8 Product=301b Version=0111",
            "N: Name=\"Pad\"",
            "U: Uniq=aa:bb",
            "H: Handlers=event9",
            keys?.let { "B: KEY=$it" },
            abs?.let { "B: ABS=$it" },
        ).joinToString("\n")

    private companion object {
        const val PATH = "/dev/input/event9"
    }
}
