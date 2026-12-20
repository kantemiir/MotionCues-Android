package app.motioncues.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.motioncues.BuildInfo
import app.motioncues.R
import app.motioncues.ui.theme.Mc

@Composable
private fun AboutBlock(title: String, body: String) {
    Panel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CapsText(title, color = Mc.AmberLight, size = 12.sp, bold = true)
            Text(body, color = Mc.Text2, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val noBrowser = stringResource(R.string.about_no_browser)
    ScreenFrame(stringResource(R.string.about_title), onBack) {
        AboutBlock(stringResource(R.string.about_what_title), stringResource(R.string.about_what))
        AboutBlock(stringResource(R.string.about_privacy_title), stringResource(R.string.about_privacy))
        AboutBlock(stringResource(R.string.about_notice_title), stringResource(R.string.about_notice))
        AboutBlock(stringResource(R.string.about_disclaimer_title), stringResource(R.string.about_disclaimer))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AmberButton(stringResource(R.string.about_feedback_button), filled = false, onClick = {
                val uri = Uri.parse("https://github.com/kantemiir/MotionCues-Android/issues/new")
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(ctx, noBrowser, Toast.LENGTH_SHORT).show()
                }
            })
            Text(stringResource(R.string.about_feedback_note), color = Mc.Text3, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Panel {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CapsText(stringResource(R.string.about_sources_title), color = Mc.AmberLight, size = 12.sp, bold = true)
                for (id in listOf(
                    R.string.about_src_1, R.string.about_src_2, R.string.about_src_3,
                    R.string.about_src_4, R.string.about_src_5, R.string.about_src_6,
                )) Text(stringResource(id), color = Mc.Text2, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        CapsText(stringResource(R.string.about_version, BuildInfo.VERSION_LABEL), color = Mc.Text4)
    }
}
