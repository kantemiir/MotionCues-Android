package app.motioncues.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.motioncues.R
import app.motioncues.engine.VehicleDetector
import app.motioncues.settings.Need
import app.motioncues.settings.Permissions
import app.motioncues.settings.SettingsRepository

private const val PAGES = 3

/** First run: what the app does, the permissions, and the one system notice that cannot be hidden by the app. */
@Composable
fun OnboardingScreen(resumeTick: Int, onDone: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = page > 0) { page-- }
    val finish = {
        SettingsRepository.update { it.copy(onboarded = true) }
        onDone()
    }

    ScreenFrame(title = null, onBack = null) {
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until PAGES) {
                Box(
                    Modifier
                        .size(if (i == page) 10.dp else 7.dp)
                        .clip(CircleShape)
                        .background(if (i == page) app.motioncues.ui.theme.Mc.Amber else app.motioncues.ui.theme.Mc.Text4),
                )
            }
        }
        when (page) {
            0 -> WhatPage()
            1 -> PermissionsPage(resumeTick)
            else -> NoticePage()
        }
        Spacer(Modifier.height(4.dp))
        if (page < PAGES - 1) {
            AmberButton(stringResource(R.string.nav_next).uppercase(), filled = true, onClick = { page++ })
        } else {
            AmberButton(stringResource(R.string.onb_notice_done).uppercase(), filled = true, onClick = finish)
        }
        if (page > 0) {
            Text(
                stringResource(R.string.nav_back),
                color = app.motioncues.ui.theme.Mc.Text3,
                fontSize = 14.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .androidClickable { page-- }
                    .padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

private fun Modifier.androidClickable(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick))

@Composable
private fun PageTitle(text: String) {
    CapsText(text.uppercase(), color = app.motioncues.ui.theme.Mc.Text, size = 20.sp, spacing = 0.12.em, bold = true)
}

@Composable
private fun Body(text: String, color: androidx.compose.ui.graphics.Color = app.motioncues.ui.theme.Mc.Text2) {
    Text(text, color = color, fontSize = 16.sp, lineHeight = 23.sp)
}

@Composable
private fun WhatPage() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PageTitle(stringResource(R.string.onb_what_title))
        Body(stringResource(R.string.onb_what_body))
        Body(stringResource(R.string.onb_what_works))
        Body(stringResource(R.string.onb_what_private), color = app.motioncues.ui.theme.Mc.Text3)
    }
}

@Composable
private fun PermissionsPage(resumeTick: Int) {
    val context = LocalContext.current
    // Bumped after a system dialog answers, so the check marks refresh without leaving the page.
    var tick by remember { mutableIntStateOf(0) }
    val overlay = remember(resumeTick, tick) { Permissions.isGranted(context, Need.OVERLAY) }
    val notif = remember(resumeTick, tick) { Permissions.isGranted(context, Need.NOTIFICATIONS) }
    val activity = remember(resumeTick, tick) { Permissions.isGranted(context, Need.ACTIVITY) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        tick++
    }
    val activityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) VehicleDetector.refresh(context)
        tick++
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageTitle(stringResource(R.string.onb_perm_title))
        Body(stringResource(R.string.onb_perm_body))
        PermRow(stringResource(R.string.onb_perm_overlay), stringResource(R.string.onb_perm_overlay_why), overlay) {
            Permissions.open(context, Need.OVERLAY)
        }
        PermRow(stringResource(R.string.onb_perm_notif), stringResource(R.string.onb_perm_notif_why), notif) {
            if (android.os.Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else Permissions.open(context, Need.NOTIFICATIONS)
        }
        PermRow(stringResource(R.string.onb_perm_activity), stringResource(R.string.onb_perm_activity_why), activity) {
            activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
    }
}

@Composable
private fun PermRow(title: String, why: String, granted: Boolean, onAllow: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), borderColor = if (granted) app.motioncues.ui.theme.Mc.AmberEdge else app.motioncues.ui.theme.Mc.Line) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = app.motioncues.ui.theme.Mc.Text, fontSize = 16.sp)
                Text(why, color = app.motioncues.ui.theme.Mc.Text3, fontSize = 13.sp, lineHeight = 17.sp)
            }
            if (granted) {
                McIcon(IconKind.CHECK, app.motioncues.ui.theme.Mc.Amber, 26.dp)
            } else {
                Box(
                    Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
                        .background(app.motioncues.ui.theme.Mc.AmberDeep)
                        .androidBorder()
                        .androidClickable(onAllow)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    CapsText(
                        stringResource(R.string.onb_perm_allow),
                        color = app.motioncues.ui.theme.Mc.AmberLight, size = 13.sp, spacing = 0.14.em, bold = true,
                    )
                }
            }
        }
    }
}

private fun Modifier.androidBorder(): Modifier = this.then(
    Modifier.border(1.dp, app.motioncues.ui.theme.Mc.Amber, androidx.compose.foundation.shape.RoundedCornerShape(18.dp)),
)

@Composable
private fun NoticePage() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PageTitle(stringResource(R.string.onb_notice_title))
        Body(stringResource(R.string.onb_notice_body))
        Panel(Modifier.fillMaxWidth(), borderColor = app.motioncues.ui.theme.Mc.AmberEdge) {
            Text(
                stringResource(R.string.onb_notice_how),
                color = app.motioncues.ui.theme.Mc.Text,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                modifier = Modifier.padding(16.dp),
            )
        }
        Body(stringResource(R.string.onb_notice_medical), color = app.motioncues.ui.theme.Mc.Text3)
    }
}
