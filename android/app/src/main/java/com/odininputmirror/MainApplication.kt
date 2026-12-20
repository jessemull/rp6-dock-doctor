package com.odininputmirror

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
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
        // First, so the supervisor's start and everything after it is on record.
        AppLog.init(File(filesDir, "logs"))
        AppLog.i(
            TAG,
            "App started: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.BUILD_TYPE}",
        )
        // Started unconditionally, and the service decides. Asking here whether the device ships
        // PServerBinder meant a BLOCKING binder transact on the main thread at process start — and on
        // hardware that publishes the service without answering it (the Odin 2 Mini) that is a
        // synchronous call to something dead, on the thread that draws. The supervisor makes the same
        // check on its worker and stands itself down if there is nothing to drive.
        startSupervisor()
    }

    private fun startSupervisor() {
        // Application.onCreate also runs when the process is spawned in the background (e.g. for a
        // broadcast); if that context isn't exempt from the FGS-from-background restriction the
        // start throws — never crash the whole app over it, the next foreground entry retries.
        runCatching {
            val intent = Intent(this, InputMirrorSupervisorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }.onFailure { AppLog.w(TAG, "Could not start supervisor from Application.onCreate", it) }
    }

    private companion object {
        const val TAG = "MainApplication"
    }
}

/** The process's [InputMirrorGraph], for the Android entry points that cannot take constructor arguments. */
internal val Context.appGraph: InputMirrorGraph
    get() = (applicationContext as MainApplication).graph
