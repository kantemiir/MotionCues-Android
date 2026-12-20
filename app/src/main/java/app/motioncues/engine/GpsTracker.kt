package app.motioncues.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest

/** Precise speed for opt-in lab flow or a debug recording. */
object GpsTracker {
    private var listener: LocationListener? = null
    private var manager: LocationManager? = null

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    val isRunning: Boolean get() = listener != null

    fun start(context: Context): Boolean {
        if (listener != null) return true
        if (!hasPermission(context)) return false
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            else -> {
                AppLog.w("GPS", "геолокация выключена в настройках телефона")
                return false
            }
        }
        val request = LocationRequest.Builder(1000L)
            .setMinUpdateIntervalMillis(1000L)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .build()
        val l = LocationListener { location -> MotionEngine.onLocation(location) }
        return try {
            lm.requestLocationUpdates(provider, request, MotionEngine.executor, l)
            listener = l
            manager = lm
            AppLog.i("GPS", "старт, источник $provider")
            true
        } catch (e: SecurityException) {
            AppLog.e("GPS", "нет доступа к геолокации", e)
            false
        } catch (e: IllegalArgumentException) {
            AppLog.e("GPS", "источник $provider недоступен", e)
            false
        }
    }

    fun stop() {
        val l = listener ?: return
        runCatching { manager?.removeUpdates(l) }
        listener = null
        manager = null
        AppLog.i("GPS", "стоп")
    }
}
