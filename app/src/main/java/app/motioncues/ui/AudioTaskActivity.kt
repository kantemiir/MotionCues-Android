package app.motioncues.ui

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import app.motioncues.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.motioncues.engine.AudioTask
import app.motioncues.engine.AudioTaskState
import app.motioncues.ui.theme.CondensedBold
import app.motioncues.ui.theme.Mc
import app.motioncues.ui.theme.MotionCuesTheme

/** «Аудиозадачка»: the whole screen is one tap target; letters are spoken by [AudioTask]. */
class AudioTaskActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        AudioTask.start(this)
        setContent {
            MotionCuesTheme {
                AudioTaskScreen(onClose = { finish() })
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && AudioTask.state.value.running) AudioTask.finish()
    }
}

@Composable
private fun counts(s: AudioTaskState): String = stringResource(R.string.task_counts, s.hits, s.misses, s.falseTaps)

private fun clock(leftS: Int): String {
    val t = leftS.coerceAtLeast(0)
    return "${t / 60}:${(t % 60).toString().padStart(2, '0')}"
}

@Composable
private fun AudioTaskScreen(onClose: () -> Unit) {
    val state by AudioTask.state.collectAsState()
    var wasRunning by remember { mutableStateOf(false) }
    var taps by remember { mutableIntStateOf(0) }
    if (state.running) wasRunning = true
    val done = wasRunning && !state.running
    val flash = remember { Animatable(Color.Black) }

    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        val c = if (state.lastTapRight == true) Mc.Amber.copy(alpha = 0.55f) else Color(0xFF7A1F1F)
        flash.snapTo(c)
        flash.animateTo(Color.Black, tween(350))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .background(flash.value)
            .pointerInput(state.running) {
                detectTapGestures {
                    if (state.running) {
                        AudioTask.tap()
                        taps++
                    }
                }
            },
    ) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            CapsText(stringResource(R.string.task_title).uppercase(), color = Mc.AmberLight, size = 12.sp, spacing = 0.16.em, bold = true)
            when {
                state.noVoice -> {
                    Text(stringResource(R.string.task_no_voice), color = Mc.Text, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
                    AmberButton(stringResource(R.string.task_close).uppercase(), filled = true, onClick = onClose)
                }
                done -> {
                    Text(stringResource(R.string.task_done), color = Mc.Text, fontSize = 40.sp, fontFamily = CondensedBold)
                    Text(counts(state), color = Mc.Text2, fontSize = 15.sp, textAlign = TextAlign.Center)
                    AmberButton(stringResource(R.string.task_close).uppercase(), filled = true, onClick = onClose)
                }
                else -> {
                    Text(
                        stringResource(R.string.task_instructions),
                        color = Mc.Text2, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                    )
                    Text(clock(state.leftS), color = Mc.Text, fontSize = 72.sp, fontFamily = CondensedBold)
                    Text(counts(state), color = Mc.Text3, fontSize = 13.sp, textAlign = TextAlign.Center)
                    AmberButton(stringResource(R.string.task_stop).uppercase(), filled = false, onClick = { AudioTask.finish() })
                }
            }
        }
    }
}
