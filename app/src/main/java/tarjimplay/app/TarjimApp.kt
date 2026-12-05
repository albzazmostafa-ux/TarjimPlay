package tarjimplay.app

import android.app.Application

/** Starts the log and records any crash before the app closes. */
class TarjimApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            AppLog.crash(thread.name, error)
            previous?.uncaughtException(thread, error)
        }
    }
}
