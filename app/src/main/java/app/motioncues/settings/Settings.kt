package app.motioncues.settings

import android.content.Context
import android.content.SharedPreferences
import app.motioncues.core.Module
import app.motioncues.core.Tuning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How strong the cues are: three presets and the user's own mix ([CUSTOM] → [CustomCues]). */
enum class CueStrength { QUIET, NORMAL, STRONG, CUSTOM }

/**
 * Everything the overlay needs to know about the strength of the cues.
 * [depth] and [trail] scale how far the field reaches inward while it moves and how long the
 * dots' trails are (1 = the «Норма» look).
 */
data class CueParams(
    val dotSizeDp: Float,
    /** Whole-window opacity; at most 0.79, just below Android's 0.8 limit, so touches always pass through. */
    val windowAlpha: Float,
    /** Field acceleration per 1 m/s² of vehicle acceleration beyond the dead zone, dp/s². */
    val accelGain: Double,
    val depth: Float,
    val trail: Float,
) {
    companion object {
        const val MAX_WINDOW_ALPHA = 0.79f

        fun preset(s: CueStrength, custom: CustomCues): CueParams = when (s) {
            CueStrength.QUIET -> CueParams(5.5f, 0.6f, 40.0, 0.6f, 0.7f)
            CueStrength.NORMAL -> CueParams(6.5f, 0.75f, 60.0, 1f, 1f)
            CueStrength.STRONG -> CueParams(8f, MAX_WINDOW_ALPHA, 85.0, 1.3f, 1.3f)
            CueStrength.CUSTOM -> custom.params()
        }
    }
}

/** «Своя» strength: sliders on the home screen. Ranges are clamped in [params]. */
data class CustomCues(
    val gain: Float = 60f,
    val dotSizeDp: Float = 6.5f,
    val opacity: Float = 0.75f,
    val depth: Float = 1f,
    val trail: Float = 1f,
) {
    fun params() = CueParams(
        dotSizeDp = dotSizeDp.coerceIn(MIN_SIZE, MAX_SIZE),
        windowAlpha = opacity.coerceIn(MIN_OPACITY, CueParams.MAX_WINDOW_ALPHA),
        accelGain = gain.coerceIn(MIN_GAIN, MAX_GAIN).toDouble(),
        depth = depth.coerceIn(0f, MAX_DEPTH),
        trail = trail.coerceIn(0f, MAX_TRAIL),
    )

    companion object {
        const val MIN_GAIN = 20f
        const val MAX_GAIN = 160f
        const val MIN_SIZE = 4f
        const val MAX_SIZE = 12f
        const val MIN_OPACITY = 0.3f
        const val MAX_DEPTH = 2f
        const val MAX_TRAIL = 2f
    }
}

/** How the overlay shows the vehicle's motion. Same motion model, different look. */
enum class OverlayStyle {
    DOTS,
    /** Short horizon segments in the left and right bands: up/down with braking/acceleration, tilted in turns. */
    HORIZON,
    /** Dashed lane lines along the edges, sliding with the motion like the dots. */
    MARKING,
}

/** «Лаборатория»: ideas without studies behind them, all off by default. */
enum class LabFeature {
    /** A thin line at the side edges where the real horizon is while the phone tilts in the hand. */
    TRUE_HORIZON,
    /** A soft sound in the headphones on braking and turns, on the side the body is pushed to. */
    SOUND_CUES,
    /** A short buzz at the start of a hard brake or turn. */
    HAPTIC_CUES,
    /** The screen darkens a little while the ride is shaky. */
    DIM_ON_SHAKE,
    /** A reminder to open the window when a lot of shaking has built up. */
    FRESH_AIR,
    /** The dots drift slowly along the edges at the car's speed (GPS). */
    SPEED_FLOW,
}

data class DotSettings(
    val strength: CueStrength = CueStrength.NORMAL,
    val custom: CustomCues = CustomCues(),
    /** Debug only: flips the direction of the shift if it ever feels reversed in the car. */
    val invert: Boolean = false,
    /** Switch the dots on and off by themselves when a car ride is detected. */
    val autoStart: Boolean = true,
    /** Helpers switched on (see [Module]). */
    val modules: Set<Module> = emptySet(),
    val lab: Set<LabFeature> = emptySet(),
    val style: OverlayStyle = OverlayStyle.DOTS,
    /** Breathing pacer by vibration instead of the glowing screen edge. */
    val breathVibration: Boolean = false,
    /** The first-run introduction was shown. */
    val onboarded: Boolean = false,
) {
    val cue: CueParams = CueParams.preset(strength, custom)
}

/** Settings, tuning and manual permission marks, stored in SharedPreferences. */
object SettingsRepository {
    private lateinit var prefs: SharedPreferences
    private val _dots = MutableStateFlow(DotSettings())
    val dots: StateFlow<DotSettings> = _dots.asStateFlow()

    private val _manual = MutableStateFlow(ManualMarks())
    val manual: StateFlow<ManualMarks> = _manual.asStateFlow()

    private val _tuning = MutableStateFlow(Tuning.DEFAULT)
    /** Filter and field parameters; read by the sensor and frame threads on every sample. */
    val tuning: StateFlow<Tuning> = _tuning.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("motioncues", Context.MODE_PRIVATE)
        fun f(key: String, def: Float) = prefs.getFloat(key, def)
        val dc = CustomCues()
        _dots.value = DotSettings(
            strength = CueStrength.entries.firstOrNull { it.name == prefs.getString("strength", null) } ?: CueStrength.NORMAL,
            custom = CustomCues(
                gain = f("c_gain", dc.gain),
                dotSizeDp = f("c_size", dc.dotSizeDp),
                opacity = f("c_opacity", dc.opacity),
                depth = f("c_depth", dc.depth),
                trail = f("c_trail", dc.trail),
            ),
            invert = prefs.getBoolean("invert", false),
            autoStart = prefs.getBoolean("auto_start", true),
            modules = names(prefs.getString("modules", null)).mapNotNull { Module.parse(it) }.toSet(),
            lab = names(prefs.getString("lab", null)).mapNotNull { n -> LabFeature.entries.firstOrNull { it.name == n } }.toSet(),
            style = OverlayStyle.entries.firstOrNull { it.name == prefs.getString("style", null) } ?: OverlayStyle.DOTS,
            breathVibration = prefs.getBoolean("breath_vibration", false),
            onboarded = prefs.getBoolean("onboarded", false),
        )
        _manual.value = ManualMarks(
            autostart = prefs.getBoolean("m_autostart", false),
            backgroundPopups = prefs.getBoolean("m_popups", false),
        )
        // Tuning v4 (no yaw flow, dead zone 0.35, hand gate 0.5; 2026-11-19): older saved values are dropped once.
        if (prefs.getInt("tuning_version", 1) < TUNING_VERSION) {
            prefs.edit().putInt("tuning_version", TUNING_VERSION).apply()
            updateTuning { Tuning.DEFAULT }
            return
        }
        val d = Tuning.DEFAULT
        fun dbl(key: String, def: Double) = prefs.getFloat(key, def.toFloat()).toDouble()
        _tuning.value = Tuning(
            lowPassHz = dbl("t_lp", d.lowPassHz),
            highPassHz = dbl("t_hp", d.highPassHz),
            fieldDamping = dbl("t_damp", d.fieldDamping),
            deadZoneMs2 = dbl("t_dead", d.deadZoneMs2),
            handGateRadS = dbl("t_gate", d.handGateRadS),
            ownGravity = prefs.getBoolean("t_own_gravity", d.ownGravity),
            gravityTauS = dbl("t_grav_tau", d.gravityTauS),
        )
    }

    private fun names(s: String?) = s.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun update(transform: (DotSettings) -> DotSettings) {
        val next = transform(_dots.value)
        _dots.value = next
        prefs.edit()
            .putString("strength", next.strength.name)
            .putFloat("c_gain", next.custom.gain)
            .putFloat("c_size", next.custom.dotSizeDp)
            .putFloat("c_opacity", next.custom.opacity)
            .putFloat("c_depth", next.custom.depth)
            .putFloat("c_trail", next.custom.trail)
            .putBoolean("invert", next.invert)
            .putBoolean("auto_start", next.autoStart)
            .putString("modules", next.modules.joinToString(",") { it.name })
            .putString("lab", next.lab.joinToString(",") { it.name })
            .putString("style", next.style.name)
            .putBoolean("breath_vibration", next.breathVibration)
            .putBoolean("onboarded", next.onboarded)
            .apply()
    }

    fun updateTuning(transform: (Tuning) -> Tuning) {
        val t = transform(_tuning.value)
        _tuning.value = t
        prefs.edit()
            .putFloat("t_lp", t.lowPassHz.toFloat())
            .putFloat("t_hp", t.highPassHz.toFloat())
            .putFloat("t_damp", t.fieldDamping.toFloat())
            .putFloat("t_dead", t.deadZoneMs2.toFloat())
            .putFloat("t_gate", t.handGateRadS.toFloat())
            .putBoolean("t_own_gravity", t.ownGravity)
            .putFloat("t_grav_tau", t.gravityTauS.toFloat())
            .apply()
    }

    fun setManual(transform: (ManualMarks) -> ManualMarks) {
        val next = transform(_manual.value)
        _manual.value = next
        prefs.edit()
            .putBoolean("m_autostart", next.autostart)
            .putBoolean("m_popups", next.backgroundPopups)
            .apply()
    }

    private const val TUNING_VERSION = 4
}

/** HyperOS settings the app cannot read back; the user confirms them by hand. */
data class ManualMarks(
    val autostart: Boolean = false,
    val backgroundPopups: Boolean = false,
)
