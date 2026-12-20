package app.motioncues.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.motioncues.R
import app.motioncues.engine.GpsTracker
import app.motioncues.engine.LabEngine
import app.motioncues.settings.LabFeature
import app.motioncues.settings.SettingsRepository
import app.motioncues.ui.theme.Mc

@Composable
fun LabScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val dots by SettingsRepository.dots.collectAsState()
    var denied by remember { mutableStateOf(!GpsTracker.hasPermission(ctx)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        denied = !GpsTracker.hasPermission(ctx)
        LabEngine.syncSettings(ctx)
    }
    ScreenFrame(stringResource(R.string.lab_title), onBack) {
        Panel(borderColor = Mc.AmberEdge) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                McIcon(IconKind.ALERT, Mc.Amber, 22.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CapsText(stringResource(R.string.lab_warning_title), color = Mc.AmberLight, size = 13.sp, bold = true)
                    Text(stringResource(R.string.lab_warning), color = Mc.Text2, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
        }
        for (f in LabFeature.entries) {
            val (title, desc) = when (f) {
                LabFeature.TRUE_HORIZON -> R.string.lab_horizon_title to R.string.lab_horizon_desc
                LabFeature.SOUND_CUES -> R.string.lab_sound_title to R.string.lab_sound_desc
                LabFeature.HAPTIC_CUES -> R.string.lab_haptic_title to R.string.lab_haptic_desc
                LabFeature.DIM_ON_SHAKE -> R.string.lab_dim_title to R.string.lab_dim_desc
                LabFeature.FRESH_AIR -> R.string.lab_air_title to R.string.lab_air_desc
                LabFeature.SPEED_FLOW -> R.string.lab_flow_title to R.string.lab_flow_desc
            }
            val on = f in dots.lab
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    McSwitchRow(
                        title = stringResource(title),
                        checked = on,
                        onChange = { v ->
                            SettingsRepository.update { it.copy(lab = if (v) it.lab + f else it.lab - f) }
                            LabEngine.syncSettings(ctx)
                            if (f == LabFeature.SPEED_FLOW && v) {
                                if (GpsTracker.hasPermission(ctx)) {
                                    denied = false
                                } else {
                                    launcher.launch(
                                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                                    )
                                }
                            }
                        },
                    )
                    Text(stringResource(desc), color = Mc.Text2, fontSize = 14.sp, lineHeight = 19.sp)
                    if (f == LabFeature.SPEED_FLOW && on && denied && !GpsTracker.hasPermission(ctx)) {
                        Text(stringResource(R.string.lab_flow_no_location), color = Mc.AmberLight, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
