package app.motioncues.settings

import android.Manifest
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import app.motioncues.R

/**
 * The permissions the dots need. [title] is a fixed name for logs only; the screen shows [titleRes] / [whyRes].
 */
enum class Need(
    val title: String,
    @StringRes val titleRes: Int,
    @StringRes val whyRes: Int,
    val required: Boolean,
    val manual: Boolean,
) {
    OVERLAY("Поверх других окон", R.string.perm_overlay_title, R.string.perm_overlay_why, required = true, manual = false),
    NOTIFICATIONS("Уведомления", R.string.perm_notif_title, R.string.perm_notif_why, required = false, manual = false),
    BATTERY("Батарея без ограничений", R.string.perm_battery_title, R.string.perm_battery_why, required = false, manual = false),
    AUTOSTART("Автозапуск (HyperOS)", R.string.perm_autostart_title, R.string.perm_autostart_why, required = false, manual = true),
    POPUPS("Окна в фоне (HyperOS)", R.string.perm_popups_title, R.string.perm_popups_why, required = false, manual = true),
    LOCATION("Геолокация", R.string.perm_location_title, R.string.perm_location_why, required = false, manual = false),
    ACTIVITY("Физическая активность", R.string.perm_activity_title, R.string.perm_activity_why, required = false, manual = false),
}

object Permissions {

    fun isGranted(context: Context, need: Need): Boolean = when (need) {
        Need.OVERLAY -> Settings.canDrawOverlays(context)
        // Covers both the Android 13+ runtime permission and notifications switched off in settings.
        Need.NOTIFICATIONS -> context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        Need.BATTERY -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        Need.AUTOSTART -> SettingsRepository.manual.value.autostart
        Need.POPUPS -> SettingsRepository.manual.value.backgroundPopups
        Need.LOCATION -> context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        Need.ACTIVITY -> context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
    }

    /** Xiaomi, Redmi and POCO phones (MIUI / HyperOS): only they have the autostart and background pop-up switches. */
    private val isXiaomi: Boolean =
        android.os.Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
            android.os.Build.BRAND.lowercase().let { it == "xiaomi" || it == "redmi" || it == "poco" }

    /** The permissions this phone has at all. */
    val shown: List<Need> get() = Need.entries.filter { isXiaomi || (it != Need.AUTOSTART && it != Need.POPUPS) }

    /**
     * Whether a missing [need] is worth the badge on the home screen: the dots always need the
     * overlay and the notification; the rest only for auto start or the lab feature that uses them.
     */
    private fun matters(need: Need): Boolean {
        val s = SettingsRepository.dots.value
        return when (need) {
            Need.OVERLAY, Need.NOTIFICATIONS -> true
            Need.BATTERY, Need.AUTOSTART, Need.POPUPS, Need.ACTIVITY -> s.autoStart
            Need.LOCATION -> LabFeature.SPEED_FLOW in s.lab
        }
    }

    fun missingCount(context: Context): Int = shown.count { matters(it) && !isGranted(context, it) }

    /** Opens the system screen for [need]. Returns false if nothing could be opened. */
    fun open(context: Context, need: Need): Boolean {
        val pkg = context.packageName
        val candidates: List<Intent> = when (need) {
            Need.OVERLAY -> listOf(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")),
            )
            Need.NOTIFICATIONS -> listOf(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg),
            )
            Need.BATTERY -> listOf(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            )
            Need.AUTOSTART -> listOf(
                Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", pkg),
            )
            Need.POPUPS -> listOf(
                Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", pkg),
            )
            Need.LOCATION, Need.ACTIVITY -> emptyList()
        } + Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                continue
            }
        }
        return false
    }
}
