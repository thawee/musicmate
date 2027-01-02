package apincer.android.mmate.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import apincer.android.mmate.R
import apincer.android.mmate.ui.compose.MusicMateDesignTokens
import apincer.music.core.utils.ApplicationUtils

/** GitHub build: the app updates itself from its GitHub releases. */
object AppUpdates {
    val settingsCard: (@Composable ColumnScope.() -> Unit)? = { UpdateCard() }

    @JvmStatic
    fun onAppVisible(context: Context) = Updates.onAppVisible(context)

    /** A newer version is known, for a hint on the way to Settings. */
    @Composable
    fun isUpdateWaiting(): Boolean {
        val state by Updates.state.collectAsState()
        return state is UpdateState.Available || state is UpdateState.Ready
    }
}

@Composable
private fun UpdateCard() {
    val context = LocalContext.current
    val state by Updates.state.collectAsState()
    var daily by remember { mutableStateOf(Updates.isDailyCheckOn(context)) }
    val installed = remember { ApplicationUtils.getVersionNumber(context).toString() }

    // Android may restore the app straight into Settings, without the main screen
    LaunchedEffect(Unit) { Updates.onAppVisible(context) }

    val (title, detail) = when (val s = state) {
        UpdateState.Unchecked -> stringResource(R.string.update_installed, installed) to null
        UpdateState.Checking -> stringResource(R.string.update_checking) to null
        UpdateState.Current -> stringResource(R.string.update_current) to stringResource(R.string.update_installed, installed)
        is UpdateState.Available -> stringResource(R.string.update_available, s.release.name) to stringResource(R.string.update_installed, installed)
        is UpdateState.Downloading -> stringResource(R.string.update_downloading, s.release.name) to null
        is UpdateState.Ready -> stringResource(R.string.update_ready, s.release.name) to stringResource(R.string.update_ready_detail)
        is UpdateState.Installing -> stringResource(R.string.update_installing) to null
        is UpdateState.Failed -> stringResource(R.string.update_failed) to stringResource(s.message, s.detail.orEmpty())
    }
    Text(
        text = title,
        color = MusicMateDesignTokens.Text.Primary,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
    if (detail != null) {
        Spacer(Modifier.height(2.dp))
        Text(detail, color = MusicMateDesignTokens.Text.Muted, fontSize = 12.sp, lineHeight = 16.sp)
    }
    Spacer(Modifier.height(10.dp))

    when (val s = state) {
        UpdateState.Unchecked, UpdateState.Current -> TextButton(onClick = { Updates.check(context) }) { Text(stringResource(R.string.update_check)) }
        UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = MusicMateDesignTokens.Brand.Gold)
        is UpdateState.Available -> {
            GoldButton(stringResource(R.string.update_download, Formatter.formatShortFileSize(context, s.release.size))) { Updates.download(context, s.release) }
            WhatsNew(s.release)
        }
        is UpdateState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(progress = { s.percent / 100f }, Modifier.fillMaxWidth(), color = MusicMateDesignTokens.Brand.Gold)
            TextButton(onClick = { Updates.cancelDownload(context) }) { Text(stringResource(android.R.string.cancel)) }
        }
        is UpdateState.Ready -> {
            GoldButton(stringResource(R.string.update_install)) { Updates.install(context, s.release) }
            WhatsNew(s.release)
        }
        // Android's screen can be left without an answer, so asking again stays possible
        is UpdateState.Installing -> TextButton(onClick = { Updates.install(context, s.release) }) { Text(stringResource(R.string.update_ask_again)) }
        // Trying again cannot change who signed this copy, so always offer Check for updates as well
        is UpdateState.Failed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.release != null && s.message != R.string.update_error_other_signer) {
                TextButton(onClick = { Updates.download(context, s.release) }) { Text(stringResource(R.string.update_try_again)) }
            }
            TextButton(onClick = { Updates.check(context) }) { Text(stringResource(R.string.update_check)) }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = daily, role = Role.Switch) {
                daily = it
                Updates.setDailyCheck(context, it)
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.update_daily_check),
            color = MusicMateDesignTokens.Text.Primary,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = daily,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MusicMateDesignTokens.Surfaces.Canvas,
                checkedTrackColor = MusicMateDesignTokens.Brand.Gold,
                uncheckedThumbColor = MusicMateDesignTokens.Text.Secondary,
                uncheckedTrackColor = MusicMateDesignTokens.Surfaces.SurfaceElevated,
                uncheckedBorderColor = MusicMateDesignTokens.Text.Muted
            )
        )
    }
}

@Composable
private fun GoldButton(text: String, onClick: () -> Unit) = Button(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth(),
    colors = ButtonDefaults.buttonColors(
        containerColor = MusicMateDesignTokens.Brand.Gold,
        contentColor = MusicMateDesignTokens.Surfaces.Canvas
    )
) { Text(text, fontWeight = FontWeight.Bold) }

@Composable
private fun WhatsNew(release: Release) {
    val context = LocalContext.current
    TextButton(onClick = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$RELEASES/tag/${release.tag}"))) }
    }) { Text(stringResource(R.string.update_whats_new)) }
}
