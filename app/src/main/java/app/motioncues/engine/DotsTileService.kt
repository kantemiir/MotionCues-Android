package app.motioncues.engine

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.motioncues.MainActivity
import app.motioncues.StartCuesActivity
import app.motioncues.R

/** Quick Settings tile «Точки»: one tap turns the dots on or off. */
class DotsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh(MotionControl.running.value)
    }

    override fun onClick() {
        super.onClick()
        if (MotionControl.running.value || MotionControl.starting) {
            MotionControl.stop(this, source = "плитка")
            refresh(false)
            return
        }
        if (!MotionControl.canDrawOverlays(this)) {
            openApp(startDots = false)
            return
        }
        refresh(true)
        MotionControl.start(this, source = "плитка") {
            refresh(false)
            openApp(startDots = true)
        }
    }

    private fun refresh(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(if (active) R.string.home_status_on else R.string.home_status_off)
        tile.updateTile()
    }

    // The Intent overload is the only one on Android 12–13 (API 31–33); newer versions use the PendingIntent one.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp(startDots: Boolean) {
        val intent = Intent(this, if (startDots) StartCuesActivity::class.java else MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
