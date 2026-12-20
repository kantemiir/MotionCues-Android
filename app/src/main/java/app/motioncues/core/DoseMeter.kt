package app.motioncues.core

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Motion sickness dose of a ride, after the motion sickness dose value (MSDV) of ISO 2631-1:
 * MSDV = (∫ a_w²(t) dt)^½, in m/s^1.5.
 *
 * Approximation, on purpose: the standard weights the acceleration with its filter Wf, whose
 * parameters we could not check in an open source, so — as the project spec says — the dose
 * counts the acceleration in the 0.1–0.5 Hz band (2nd-order high-pass at 0.1 Hz, 2nd-order
 * low-pass at 0.5 Hz), the range where Wf has its peak. Sums longitudinal, lateral, and
 * vertical heave components (ISO 2631-1 vertical Wf + Lee et al. 2025 horizontal axes).
 *
 * Also tracks a sliding band-limited RMS ([recentRms]) over ~[RECENT_WINDOW_S] seconds so the
 * visual cues can smoothly adapt to stop-and-go / wavy rides without fatiguing on calm roads.
 *
 * One instance accumulates for the whole life of the process and is never reset: a trip takes a
 * [Snapshot] at its start and reads the difference. One thread feeds [step]; any thread
 * may read [snapshot] or [recentRms].
 */
class DoseMeter {
    private val lonHp = HighPass2(BAND_LOW_HZ)
    private val latHp = HighPass2(BAND_LOW_HZ)
    private val heaveHp = HighPass2(BAND_LOW_HZ)
    private val lonLp = LowPass2(BAND_HIGH_HZ)
    private val latLp = LowPass2(BAND_HIGH_HZ)
    private val heaveLp = LowPass2(BAND_HIGH_HZ)

    private var sumSq = 0.0
    private var seconds = 0.0
    private var recentMeanSq = 0.0

    @Volatile var recentRms: Double = 0.0
        private set

    @Volatile private var published = Snapshot(0.0, 0.0)

    /** ∫a_w² dt (m²/s³) and the counted time (s) so far. */
    data class Snapshot(val sumSq: Double, val seconds: Double)

    /**
     * Adds one car-frame sample. [weight] 0..1 scales its share (the hand gate: samples taken
     * while the phone is being turned in the hand say nothing about the car).
     */
    fun step(lonMs2: Double, latMs2: Double, dt: Double, weight: Double = 1.0, heaveMs2: Double = 0.0) {
        if (dt <= 0.0) return
        val lon = lonLp.step(lonHp.step(lonMs2, dt), dt)
        val lat = latLp.step(latHp.step(latMs2, dt), dt)
        val heave = heaveLp.step(heaveHp.step(heaveMs2, dt), dt)
        val w = weight.coerceIn(0.0, 1.0)
        val power = lon * lon + lat * lat + heave * heave
        val effDt = dt * w
        sumSq += power * effDt
        seconds += effDt
        if (effDt > 0.0) {
            val k = 1.0 - exp(-effDt / RECENT_WINDOW_S)
            recentMeanSq += (power - recentMeanSq) * k
            recentRms = sqrt(recentMeanSq)
        }
        published = Snapshot(sumSq, seconds)
    }

    /** 0 = calm road, 1 = strong 0.1–0.5 Hz motion-sickness stretch. Thread-safe, zero-allocation. */
    fun adaptationLevel(): Double = adaptationFor(recentRms)

    /** Forgets the filter state (after a gap in the samples); the accumulated dose stays. */
    fun resetFilters() {
        lonHp.reset(); latHp.reset(); heaveHp.reset()
        lonLp.reset(); latLp.reset(); heaveLp.reset()
        recentMeanSq = 0.0
        recentRms = 0.0
    }

    fun snapshot(): Snapshot = published

    companion object {
        const val BAND_LOW_HZ = 0.1
        const val BAND_HIGH_HZ = 0.5
        const val RECENT_WINDOW_S = 18.0
        const val ADAPT_LOW_RMS = 0.22
        const val ADAPT_HIGH_RMS = 0.58

        fun adaptationFor(rms: Double): Double =
            ((rms - ADAPT_LOW_RMS) / (ADAPT_HIGH_RMS - ADAPT_LOW_RMS)).coerceIn(0.0, 1.0)

        /** Dose between two snapshots, m/s^1.5. */
        fun msdv(from: Snapshot, to: Snapshot): Double = sqrt((to.sumSq - from.sumSq).coerceAtLeast(0.0))

        /** Band-limited RMS acceleration between two snapshots, m/s². */
        fun rms(from: Snapshot, to: Snapshot): Double {
            val t = to.seconds - from.seconds
            return if (t < 1.0) 0.0 else sqrt((to.sumSq - from.sumSq).coerceAtLeast(0.0) / t)
        }
    }
}
