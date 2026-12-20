package app.motioncues.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Stage 6, «Малые модули» (ТЗ, table «Остальные модули»): small helpers that can be switched on one at
 * a time and compared in the experiment. All thresholds below are this app's choice, to be tuned on
 * rides; the studies give only the idea (named per module).
 */
enum class Module {
    /** Kuiper 2018: a screen at eye level makes less sick than one held low. */
    LIFT,
    /** CDC: looking at the horizon. */
    PAUSES,
    /** Stromberg 2015: slow diaphragmatic breathing, 6 breaths a minute. */
    BREATHING,
    /** Nagoya 2025: a 100 Hz tone for a minute before the ride. */
    TONE,
    /** Bos 2015: a mental task by ear (remembering letters). */
    AUDIO_TASK,
    ;

    companion object {
        fun parse(name: String?): Module? = entries.firstOrNull { it.name == name }
    }
}
/**
 * «Поднять телефон»: the phone counts as held low when its screen is tilted less than [LOW_DEG] from
 * horizontal (on the lap; at eye level it stands nearly upright). Low for [LOW_FOR_S] with the screen
 * on → a reminder, then a [COOLDOWN_S] pause. The placebo reminds at random moments with the screen on
 * ([PLACEBO_MIN_S]…[PLACEBO_MAX_S] apart), whatever the tilt. Feed it once a second.
 */
class LiftDetector(private val placebo: Boolean, private val random: Random = Random.Default) {
    var lowSeconds = 0.0
        private set
    var screenSeconds = 0.0
        private set
    var reminders = 0
        private set
    private var lowRun = 0.0
    private var sinceReminder = Double.MAX_VALUE
    private var placeboDue = nextPlacebo()

    /** True when a reminder should show now. [elevationDeg] = screen tilt from horizontal, null if unknown. */
    fun step(dt: Double, screenOn: Boolean, elevationDeg: Double?): Boolean {
        sinceReminder += dt
        if (!screenOn) {
            lowRun = 0.0
            return false
        }
        screenSeconds += dt
        val low = elevationDeg != null && elevationDeg < LOW_DEG
        if (low) lowSeconds += dt
        lowRun = if (low) lowRun + dt else 0.0
        val due = if (placebo) {
            placeboDue -= dt
            placeboDue <= 0
        } else {
            lowRun >= LOW_FOR_S && sinceReminder >= COOLDOWN_S
        }
        if (!due) return false
        reminders++
        sinceReminder = 0.0
        lowRun = 0.0
        placeboDue = nextPlacebo()
        return true
    }

    private fun nextPlacebo() = PLACEBO_MIN_S + random.nextDouble() * (PLACEBO_MAX_S - PLACEBO_MIN_S)

    companion object {
        const val LOW_DEG = 40.0
        /** ТЗ: «лежит низко дольше 30 секунд». */
        const val LOW_FOR_S = 30.0
        const val COOLDOWN_S = 120.0
        const val PLACEBO_MIN_S = 90.0
        const val PLACEBO_MAX_S = 300.0

        /** Tilt of the screen from horizontal from a gravity vector in phone axes: 0° flat, 90° upright. */
        fun elevationDeg(gx: Double, gy: Double, gz: Double): Double? {
            val n = sqrt(gx * gx + gy * gy + gz * gz)
            if (n < 5.0) return null
            // Screen normal = phone z: its angle from the vertical is the screen's tilt from horizontal.
            return acos((abs(gz) / n).coerceIn(0.0, 1.0)) * 180.0 / PI
        }
    }
}

/**
 * «Паузы на дорогу»: asks for a [PAUSE_S] look at the road when the motion dose since the last pause
 * reaches [DOSE_SUMSQ] (∫a² in the dose band, m²/s³ — MSDV² of that stretch), or after [MAX_GAP_S]; never
 * sooner than [MIN_GAP_S] after the previous one, and only with the screen on (with it off the user is
 * already looking elsewhere). Feed it once a second.
 */
class PauseScheduler {
    var pauses = 0
        private set
    private var sinceLast = 0.0
    private var doseAtLast = Double.NaN

    /** [doseSumSq] = the trip's ∫a² so far. True when a pause should start now. */
    fun step(dt: Double, screenOn: Boolean, doseSumSq: Double): Boolean {
        if (doseAtLast.isNaN()) doseAtLast = doseSumSq
        sinceLast += dt
        if (!screenOn || sinceLast < MIN_GAP_S) return false
        val due = doseSumSq - doseAtLast >= DOSE_SUMSQ || sinceLast >= MAX_GAP_S
        if (!due) return false
        pauses++
        sinceLast = 0.0
        doseAtLast = doseSumSq
        return true
    }

    companion object {
        /** ТЗ: «просит 20 секунд смотреть на дорогу». */
        const val PAUSE_S = 20.0
        /** MSDV 2 m/s^1.5 since the last pause. */
        const val DOSE_SUMSQ = 4.0
        const val MIN_GAP_S = 4 * 60.0
        const val MAX_GAP_S = 10 * 60.0
    }
}

/**
 * «Дыхание»: a pacer. One breath = inhale [INHALE_S] + exhale (the rest of the period); [level] is
 * 0 at the bottom and 1 at the top of the breath, eased with a half cosine. ON: 6 breaths a minute
 * (ТЗ, Stromberg 2015). PLACEBO: the same pacer at an ordinary 12 a minute — a guided breath that is not
 * slow; this app's choice of control.
 */
object BreathPacer {
    const val ON_PER_MIN = 6.0
    const val PLACEBO_PER_MIN = 12.0
    /** Inhale share of the breath: shorter in than out. */
    const val INHALE_SHARE = 0.4
    /** One session, then it stops by itself. */
    const val SESSION_S = 180.0

    fun period(perMin: Double) = 60.0 / perMin

    /** Breathing level at [t] seconds into the session. */
    fun level(t: Double, perMin: Double): Double {
        val p = period(perMin)
        val x = ((t % p) + p) % p
        val inhale = p * INHALE_SHARE
        return if (x < inhale) {
            (1 - cos(PI * x / inhale)) / 2
        } else {
            (1 + cos(PI * (x - inhale) / (p - inhale))) / 2
        }
    }

    fun inhaling(t: Double, perMin: Double): Boolean {
        val p = period(perMin)
        val x = ((t % p) + p) % p
        return x < p * INHALE_SHARE
    }
}

/**
 * «Аудиозадачка» (after Bos 2015, a letter-memory task by ear): a letter every [STEP_S] seconds, the
 * user taps when it repeats the previous one (1-back). About [REPEAT_SHARE] of letters repeat.
 */
class LetterTask(private val random: Random = Random.Default, private val letters: String = LETTERS) {
    var hits = 0
        private set
    var misses = 0
        private set
    var falseTaps = 0
        private set
    var current: Char? = null
        private set
    private var previous: Char? = null
    private var tapped = false

    /** The next letter; scores the one before it (a repeat nobody tapped is a miss). */
    fun next(): Char {
        if (isRepeat() && !tapped) misses++
        previous = current
        val repeat = previous != null && random.nextDouble() < REPEAT_SHARE
        val letter = if (repeat) previous!! else letters.filter { it != previous }[random.nextInt(letters.length - if (previous != null) 1 else 0)]
        current = letter
        tapped = false
        return letter
    }

    /** A tap on the current letter. True = right (it repeated). */
    fun tap(): Boolean {
        if (tapped || current == null) return false
        tapped = true
        return if (isRepeat()) {
            hits++
            true
        } else {
            falseTaps++
            false
        }
    }

    /** Scores the last letter at the end of the session. */
    fun finish() {
        if (isRepeat() && !tapped) misses++
        tapped = true
    }

    private fun isRepeat() = current != null && current == previous

    companion object {
        /** Letters that sound unlike each other in Russian. */
        const val LETTERS = "АКМОРСТУЛН"
        /** Letters that sound unlike each other in English. */
        const val LETTERS_EN = "BFHJKLMQRX"
        const val STEP_S = 2.5
        const val REPEAT_SHARE = 0.25
        const val SESSION_S = 180.0
    }
}
