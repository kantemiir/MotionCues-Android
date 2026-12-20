package app.motioncues.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import app.motioncues.core.LetterTask
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioTaskState(
    val running: Boolean = false,
    /** Seconds left in the session. */
    val leftS: Int = 0,
    val hits: Int = 0,
    val misses: Int = 0,
    val falseTaps: Int = 0,
    /** No speech voice for the app language is installed. */
    val noVoice: Boolean = false,
    /** The last tap was right (true), wrong (false), or no tap yet (null) — for a flash on screen. */
    val lastTapRight: Boolean? = null,
)

/**
 * «Аудиозадачка» (Bos 2015): Android's text-to-speech says a letter every [LetterTask.STEP_S] seconds
 * in the headphones; the user taps anywhere on the task screen when a letter repeats the previous one.
 * [LetterTask.SESSION_S] long. Main thread.
 */
object AudioTask {
    /** How the letters are spoken: a bare «К» is often read badly. */
    private val SPOKEN = mapOf(
        'А' to "а", 'К' to "ка", 'М' to "эм", 'О' to "о", 'Р' to "эр",
        'С' to "эс", 'Т' to "тэ", 'У' to "у", 'Л' to "эль", 'Н' to "эн",
    )

    private var letters = LetterTask.LETTERS
    private var spoken: Map<Char, String> = SPOKEN

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var task: LetterTask? = null
    private var leftMs = 0L

    private val _state = MutableStateFlow(AudioTaskState())
    val state: StateFlow<AudioTaskState> = _state.asStateFlow()

    fun start(context: Context) {
        if (_state.value.running) return
        val app = context.applicationContext
        val ru = Locale.getDefault().language == "ru"
        letters = if (ru) LetterTask.LETTERS else LetterTask.LETTERS_EN
        spoken = if (ru) SPOKEN else emptyMap()
        task = LetterTask(letters = letters)
        leftMs = (LetterTask.SESSION_S * 1000).toLong()
        _state.value = AudioTaskState(running = true, leftS = (leftMs / 1000).toInt())
        AppLog.i("TASK", "аудиозадачка: старт")
        val language = if (ru) Locale.forLanguageTag("ru-RU") else Locale.US
        val session = task
        tts = TextToSpeech(app) { status ->
            main.post {
                if (task !== session) return@post
                val t = tts ?: return@post
                val ok = status == TextToSpeech.SUCCESS && runCatching {
                    val voice = t.voices.orEmpty().filter {
                        it.locale.language == language.language && !it.isNetworkConnectionRequired &&
                            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                    }.maxByOrNull { if (it.locale == language) 1 else 0 }
                    voice != null && t.setVoice(voice) == TextToSpeech.SUCCESS
                }.getOrDefault(false)
                if (!ok) {
                    AppLog.w("TASK", "нет голоса синтеза речи для языка ${Locale.getDefault().language} (статус $status)")
                    _state.value = _state.value.copy(running = false, noVoice = true)
                    task = null
                    releaseVoice()
                } else if (_state.value.running) {
                    scheduleNext(0L)
                }
            }
        }
    }

    private fun releaseVoice() {
        val voice = tts ?: return
        tts = null
        voice.stop()
        voice.shutdown()
    }

    private val step = object : Runnable {
        override fun run() {
            val t = task ?: return
            if (leftMs <= 0) {
                finish()
                return
            }
            val letter = t.next()
            tts?.speak(spoken[letter] ?: letter.toString(), TextToSpeech.QUEUE_FLUSH, null, "letter")
            publish(t)
            scheduleNext((LetterTask.STEP_S * 1000).toLong())
        }
    }

    private fun scheduleNext(delayMs: Long) {
        leftMs -= delayMs
        main.postDelayed(step, delayMs)
    }

    fun tap() {
        val t = task ?: return
        val right = t.tap()
        publish(t, right)
    }

    private fun publish(t: LetterTask, right: Boolean? = _state.value.lastTapRight) {
        _state.value = _state.value.copy(
            leftS = (leftMs / 1000).toInt().coerceAtLeast(0),
            hits = t.hits, misses = t.misses, falseTaps = t.falseTaps, lastTapRight = right,
        )
    }

    /** Ends the session now (also from the screen's «Хватит»). */
    fun finish() {
        val t = task ?: return
        main.removeCallbacks(step)
        releaseVoice()
        t.finish()
        task = null
        publish(t)
        _state.value = _state.value.copy(running = false, leftS = 0)
        AppLog.i("TASK", "аудиозадачка: конец — верно ${t.hits}, пропущено ${t.misses}, лишних нажатий ${t.falseTaps}")
    }
}
