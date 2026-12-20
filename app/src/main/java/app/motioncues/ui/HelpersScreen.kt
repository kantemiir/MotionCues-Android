package app.motioncues.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.motioncues.R
import app.motioncues.core.Module
import app.motioncues.engine.ModuleEngine
import app.motioncues.settings.SettingsRepository
import app.motioncues.ui.theme.Mc

@Composable
fun HelpersScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val dots by SettingsRepository.dots.collectAsState()
    ScreenFrame(stringResource(R.string.helpers_title), onBack) {
        Text(stringResource(R.string.helpers_intro), color = Mc.Text2, fontSize = 15.sp, lineHeight = 21.sp)
        for (m in Module.entries) {
            val (title, desc, src) = when (m) {
                Module.LIFT -> Triple(R.string.helpers_lift_title, R.string.helpers_lift_desc, R.string.helpers_lift_src)
                Module.PAUSES -> Triple(R.string.helpers_pauses_title, R.string.helpers_pauses_desc, R.string.helpers_pauses_src)
                Module.BREATHING -> Triple(R.string.helpers_breathing_title, R.string.helpers_breathing_desc, R.string.helpers_breathing_src)
                Module.TONE -> Triple(R.string.helpers_tone_title, R.string.helpers_tone_desc, R.string.helpers_tone_src)
                Module.AUDIO_TASK -> Triple(R.string.helpers_audio_title, R.string.helpers_audio_desc, R.string.helpers_audio_src)
            }
            val on = m in dots.modules
            Panel(borderColor = if (on) Mc.AmberEdge else Mc.Line) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    McSwitchRow(
                        title = stringResource(title),
                        checked = on,
                        onChange = { v ->
                            SettingsRepository.update { it.copy(modules = if (v) it.modules + m else it.modules - m) }
                            ModuleEngine.syncSettings(ctx)
                        },
                    )
                    Text(stringResource(desc), color = Mc.Text2, fontSize = 14.sp, lineHeight = 19.sp)
                    if (m == Module.BREATHING) {
                        McSwitchRow(
                            title = stringResource(R.string.helpers_breathing_vibration),
                            checked = dots.breathVibration,
                            onChange = { v ->
                                SettingsRepository.update { it.copy(breathVibration = v) }
                                ModuleEngine.syncSettings(ctx)
                            },
                        )
                    }
                    CapsText(stringResource(R.string.helpers_based_on), modifier = Modifier.padding(top = 4.dp), color = Mc.Text4)
                    Text(stringResource(src), color = Mc.Text3, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}
