package app.forge3d.studio

import android.app.Application
import java.io.File
import java.io.PrintWriter

class ForgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Crash recovery: remember the crash so the next launch can offer to restore the autosave.
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { PrintWriter(File(filesDir, "last_crash.txt")).use { e.printStackTrace(it) } } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
    }
}
