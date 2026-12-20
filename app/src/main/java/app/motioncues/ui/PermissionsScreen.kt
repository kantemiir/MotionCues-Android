package app.motioncues.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.motioncues.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.motioncues.settings.ManualMarks
import app.motioncues.settings.Need
import app.motioncues.settings.Permissions
import app.motioncues.settings.SettingsRepository
import app.motioncues.engine.VehicleDetector
import app.motioncues.ui.theme.Mc

@Composable
fun PermissionsScreen(resumeTick: Int, manual: ManualMarks, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var localTick by remember { mutableIntStateOf(0) }
    var declined by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(listOf<String>()) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) declined = declined + Need.NOTIFICATIONS.name
        localTick++
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] != true) declined = declined + Need.LOCATION.name
        app.motioncues.engine.LabEngine.syncSettings(context)
        localTick++
    }
    val activityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) declined = declined + Need.ACTIVITY.name
        VehicleDetector.refresh(context)
        localTick++
    }
    val granted = remember(resumeTick, localTick, manual) {
        Need.entries.associateWith { Permissions.isGranted(context, it) }
    }

    ScreenFrame(title = stringResource(R.string.perm_screen_title), onBack = onBack) {
        Text(
            stringResource(R.string.perm_intro),
            color = Mc.Text2,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )

        Permissions.shown.forEach { need ->
            val ok = granted[need] == true
            Panel(Modifier.fillMaxWidth(), borderColor = if (!ok && need.required) Mc.AmberEdge else Mc.Line) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (ok) Mc.Line else Mc.Amber),
                        contentAlignment = Alignment.Center,
                    ) { McIcon(if (ok) IconKind.CHECK else IconKind.ALERT, if (ok) Mc.Text else Mc.AmberInk, 16.dp) }

                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(need.titleRes), color = Mc.Text, fontSize = 16.sp)
                        Text(stringResource(need.whyRes), color = Mc.Text3, fontSize = 13.sp, lineHeight = 18.sp)
                        val status = when {
                            ok && need.manual -> stringResource(R.string.perm_status_marked)
                            ok -> stringResource(R.string.perm_status_granted)
                            need.required -> stringResource(R.string.perm_status_required)
                            need.manual -> stringResource(R.string.perm_status_manual)
                            else -> stringResource(R.string.perm_status_needed)
                        }
                        CapsText(status.uppercase(), color = if (ok) Mc.Text2 else Mc.AmberLight, size = 12.sp, spacing = 0.12.em, bold = true)

                        if (!ok) {
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SmallButton(stringResource(R.string.perm_open), filled = true) {
                                    when {
                                        need.name in declined -> Permissions.open(context, need)
                                        need == Need.NOTIFICATIONS && Build.VERSION.SDK_INT >= 33 ->
                                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        need == Need.LOCATION -> locationLauncher.launch(LOCATION_PERMISSIONS)
                                        need == Need.ACTIVITY -> activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                                        else -> Permissions.open(context, need)
                                    }
                                }
                                if (need.manual) {
                                    SmallButton(stringResource(R.string.perm_done_manual), filled = false) {
                                        SettingsRepository.setManual {
                                            if (need == Need.AUTOSTART) it.copy(autostart = true) else it.copy(backgroundPopups = true)
                                        }
                                    }
                                }
                            }
                        } else if (need.manual) {
                            Text(
                                stringResource(R.string.perm_reset_mark),
                                color = Mc.Text3,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .clickable(role = Role.Button) {
                                        SettingsRepository.setManual {
                                            if (need == Need.AUTOSTART) it.copy(autostart = false) else it.copy(backgroundPopups = false)
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CapsText(stringResource(R.string.perm_tile_title).uppercase(), color = Mc.AmberLight, size = 12.sp, spacing = 0.16.em, bold = true)
                Text(
                    stringResource(R.string.perm_tile_body),
                    color = Mc.Text2,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
        }

        val overlayOk = granted[Need.OVERLAY] == true
        AmberButton(
            stringResource(if (overlayOk) R.string.perm_btn_done else R.string.perm_btn_overlay_first).uppercase(),
            filled = overlayOk,
            onClick = { if (overlayOk) onDone() else Permissions.open(context, Need.OVERLAY) },
        )
        Text(
            stringResource(R.string.perm_footnote),
            color = Mc.Text4,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

@Composable
private fun SmallButton(text: String, filled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    var m = Modifier
        .height(40.dp)
        .clip(shape)
    m = if (filled) m.background(Mc.Amber) else m.border(1.dp, Mc.Line, shape)
    Box(
        m
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        CapsText(text, color = if (filled) Mc.AmberInk else Mc.Text, size = 13.sp, spacing = 0.14.em, bold = true)
    }
}
