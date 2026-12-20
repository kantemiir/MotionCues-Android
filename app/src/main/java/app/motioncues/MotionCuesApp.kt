package app.motioncues

import android.app.Application
import android.content.ComponentCallbacks2
import app.motioncues.engine.AppLog
import app.motioncues.engine.MotionService
import app.motioncues.engine.TripNotifications
import app.motioncues.engine.VehicleDetector
import app.motioncues.settings.Need
import app.motioncues.settings.Permissions
import app.motioncues.settings.SettingsRepository

class MotionCuesApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsRepository.init(this)
        AppLog.init(this)
        MotionService.createChannel(this)
        TripNotifications.createChannel(this)
        // Leftovers of 0.x: the trip journal and the experiment state are not used any more.
        deleteDatabase("journal.db")
        VehicleDetector.refresh(this)
        val perms = Need.entries.joinToString { "${it.title}: ${if (Permissions.isGranted(this, it)) "да" else "нет"}" }
        AppLog.i("PERM", perms)
    }

    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) AppLog.w("MEMORY", "система просит освободить память, уровень $level")
    }
}
