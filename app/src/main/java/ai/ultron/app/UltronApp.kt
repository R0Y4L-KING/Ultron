package ai.ultron.app

import android.app.Application

class UltronApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
