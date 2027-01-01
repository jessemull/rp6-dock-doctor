package com.odininputmirror

import android.app.Application
import android.content.Context
import android.content.Intent
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.LogSalt
import java.io.File

class MainApplication : Application() {
    /**
     * The one graph for this process, shared by the supervisor, the tile and every screen. They
     * have to agree about whether a dock is present, and one graph also means one cached PServer
     * verdict. Built on first use, off the paths that run before anything needs it.
     */
    val graph: InputMirrorGraph by lazy {
        InputMirrorGraph(this, forceDockMode = BuildConfig.FORCE_DOCK_MODE_FOR_DEV)
    }

    override fun onCreate() {
        super.onCreate()
        // First, so everything after it is on record.
        AppLog.init(File(filesDir, "logs"))
        LogSalt.init(this)
        AppLog.later(
            TAG,
            "App started: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}",
        )
        BluetoothEventLog.register(this)
    }

    private companion object {
        const val TAG = "MainApplication"
    }
}

/** The process's [InputMirrorGraph], for the Android entry points that cannot take constructor arguments. */
internal val Context.appGraph: InputMirrorGraph
    get() = (applicationContext as MainApplication).graph

/**
 * Starts the supervisor from an entry point that may start a foreground service: the activity, the
 * boot and package-replaced broadcasts, or a tile tap. A process spawned in the background for
 * anything else (another broadcast, the device-check receiver) must not, because Android refuses it
 * with ForegroundServiceStartNotAllowedException. The service itself decides whether there is
 * anything to supervise, so no PServer probe runs on the caller's thread.
 */
internal fun Context.startSupervisor(
    tag: String,
    intent: Intent = Intent(this, InputMirrorSupervisorService::class.java),
): Boolean =
    runCatching { startForegroundService(intent) }
        .onFailure { AppLog.w(tag, "Could not start the supervisor", it) }
        .isSuccess

/**
 * Has the supervisor act now on something the app changed, starting it if need be. The start itself
 * wakes one that is running, so it is woken here only when Android refused the start.
 */
internal fun Context.wakeSupervisor(tag: String) {
    if (!startSupervisor(tag)) MirrorStateStore.wake()
}
