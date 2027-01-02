package apincer.android.mmate.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview
import apincer.android.mmate.R

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefixTrackNumber: Boolean,
    onPrefixTrackNumberChange: (Boolean) -> Unit,
    listFollowsNowPlaying: Boolean,
    onListFollowsNowPlayingChange: (Boolean) -> Unit,
    artistAwareSimilarSongs: Boolean,
    onArtistAwareSimilarSongsChange: (Boolean) -> Unit,
    replayGainMode: String = "track",
    onReplayGainModeChange: (String) -> Unit = {},
    replayGainTarget: Float = -14.0f,
    onReplayGainTargetChange: (Float) -> Unit = {},
    replayGainPreamp: Float = 0.0f,
    onReplayGainPreampChange: (Float) -> Unit = {},
    replayGainPreventClipping: Boolean = true,
    onReplayGainPreventClippingChange: (Boolean) -> Unit = {},
    replayGainUntaggedPolicy: String = "unchanged",
    onReplayGainUntaggedPolicyChange: (String) -> Unit = {},
    onReplayGainQualityPreset: () -> Unit = {},
    measureLoudnessWhileCharging: Boolean = false,
    onMeasureLoudnessWhileChargingChange: (Boolean) -> Unit = {},
    tapActionMode: String = "listen",
    onTapActionModeChange: (String) -> Unit = {},
    studioKeepScreenOn: Boolean = true,
    onStudioKeepScreenOnChange: (Boolean) -> Unit = {},
    rendererVolumeLimit: Int = 80,
    onRendererVolumeLimitChange: (Int) -> Unit = {},
    playerSongDetection: Boolean = false,
    onPlayerSongDetectionChange: (Boolean) -> Unit = {},
    playWhenCarConnects: Boolean = false,
    onPlayWhenCarConnectsChange: (Boolean) -> Unit = {},
    louderAtSpeed: Boolean = false,
    onLouderAtSpeedChange: (Boolean) -> Unit = {},
    onCalibrateCarClick: (() -> Unit)? = null,
    appUpdate: (@Composable ColumnScope.() -> Unit)? = null,
    onBackClick: () -> Unit
) {
    val scrollState = rememberScrollState()
    val configuration = LocalConfiguration.current
    val useTwoColumns = UiLayoutPolicy.useTwoColumnSettings(configuration.screenWidthDp)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Settings",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_baseline_arrow_back_24),
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MusicMateDesignTokens.Surfaces.Canvas
                )
            )
        },
        containerColor = Color(0xFF0A0A0A)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            FlowRow(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                maxItemsInEachRow = if (useTwoColumns) 2 else 1
            ) {
            // Put the setting that changes everyday behavior first.
            SettingsCard(
                title = "INTERACTION",
                modifier = if (useTwoColumns) Modifier.weight(1f) else Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "When I tap a track",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (tapActionMode == "listen")
                        "Play it immediately. Long-press opens the tag editor."
                    else
                        "Open the tag editor. Tap the album art to play.",
                    color = Color(0xFF9E9E9E),
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                AdaptiveChoiceGroup(
                    options = listOf(
                        "listen" to "Play tracks",
                        "curate" to "Edit tags"
                    ),
                    selected = { tapActionMode.equals(it, ignoreCase = true) },
                    onSelect = onTapActionModeChange
                )
            }

            SettingsCard(
                title = "PLAYER INTEGRATIONS",
                modifier = if (useTwoColumns) Modifier.weight(1f) else Modifier.fillMaxWidth()
            ) {
                SettingsSwitchRow(
                    title = "Show song from other players",
                    subtitle = "Show the song that players which broadcast it, such as Poweramp or Neutron, report while MusicMate is open. No notification access needed. Controls and MateTune stay with MusicMate playback.",
                    checked = playerSongDetection,
                    onCheckedChange = onPlayerSongDetectionChange
                )
            }

            // ── Section 2: Audiophile Playback (ReplayGain) ───────────────────
            SettingsCard(
                title = "AUDIOPHILE PLAYBACK (REPLAYGAIN)",
                modifier = if (useTwoColumns) Modifier.weight(1f) else Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.leveling_title),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.leveling_settings_summary),
                    color = Color(0xFF9E9E9E),
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                AdaptiveChoiceGroup(
                    options = listOf(
                        "off" to stringResource(R.string.leveling_mode_off),
                        "track" to stringResource(R.string.leveling_mode_track),
                        "album" to stringResource(R.string.leveling_mode_album)
                    ),
                    selected = { replayGainMode.equals(it, ignoreCase = true) },
                    onSelect = onReplayGainModeChange
                )

                if (!replayGainMode.equals("off", ignoreCase = true)) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.leveling_settings_target),
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.leveling_target_summary),
                        color = MusicMateDesignTokens.Text.Muted,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    AdaptiveChoiceGroup(
                        options = LEVELING_TARGETS.map {
                            it to stringResource(if (it > -16f) R.string.leveling_target_streaming else R.string.leveling_target_reference)
                        },
                        selected = { kotlin.math.abs(replayGainTarget - it) < 0.1f },
                        onSelect = onReplayGainTargetChange
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.leveling_settings_preamp, signedDb(replayGainPreamp.toDouble(), 0)),
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    AdaptiveChoiceGroup(
                        options = LEVELING_PREAMPS.map {
                            it to stringResource(R.string.leveling_preamp_value, signedDb(it.toDouble(), 0))
                        },
                        selected = { kotlin.math.abs(replayGainPreamp - it) < 0.1f },
                        onSelect = onReplayGainPreampChange
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    SettingsSwitchRow(
                        title = stringResource(R.string.leveling_prevent_clipping),
                        subtitle = stringResource(R.string.leveling_prevent_clipping_summary),
                        checked = replayGainPreventClipping,
                        onCheckedChange = onReplayGainPreventClippingChange
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.leveling_untagged_title), color = Color.White,
                        fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.leveling_untagged_summary),
                        color = MusicMateDesignTokens.Text.Muted, fontSize = 12.sp)
                    AdaptiveChoiceGroup(
                        options = listOf(
                            "unchanged" to stringResource(R.string.leveling_untagged_unchanged),
                            "attenuate" to stringResource(R.string.leveling_untagged_estimate)
                        ),
                        selected = { replayGainUntaggedPolicy == it },
                        onSelect = onReplayGainUntaggedPolicyChange
                    )
                }
                TextButton(onClick = onReplayGainQualityPreset) {
                    Text(stringResource(R.string.leveling_quality_preset))
                }
                Text(stringResource(R.string.leveling_quality_preset_summary),
                    color = MusicMateDesignTokens.Text.Muted, fontSize = 12.sp)

                Spacer(modifier = Modifier.height(12.dp))
                SettingsSwitchRow(
                    title = stringResource(R.string.measure_loudness_while_charging),
                    subtitle = stringResource(R.string.measure_loudness_while_charging_summary),
                    checked = measureLoudnessWhileCharging,
                    onCheckedChange = onMeasureLoudnessWhileChargingChange
                )
            }

            // ── Network players: a ceiling for the volume MusicMate sets ─────
            SettingsCard(
                title = "NETWORK PLAYERS",
                modifier = if (useTwoColumns) Modifier.weight(1f) else Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Maximum Volume",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "The highest level MusicMate's slider and volume buttons set on a DLNA player. The player's own knob or remote is not limited.",
                    color = MusicMateDesignTokens.Text.Muted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                AdaptiveChoiceGroup(
                    options = listOf(60 to "60%", 70 to "70%", 80 to "80%", 90 to "90%", 100 to "100%"),
                    selected = { rendererVolumeLimit == it },
                    onSelect = onRendererVolumeLimitChange
                )
            }

            SettingsCard(
                title = "IN THE CAR",
                modifier = if (useTwoColumns) Modifier.weight(1f) else Modifier.fillMaxWidth()
            ) {
                SettingsSwitchRow(
                    title = "Play when the car connects",
                    subtitle = "When your car's Bluetooth connects, continue the paused song once the car's audio is ready, through Android Auto or the car's Bluetooth. With no song to continue, play the Drive mood. Never through the phone speaker.",
                    checked = playWhenCarConnects,
                    onCheckedChange = onPlayWhenCarConnectsChange
                )
                SettingsSwitchRow(
                    title = "Louder at speed",
                    subtitle = "Raises volume and bass in small steps, up to 4 dB each, as the car goes faster and road noise grows. Reads GPS speed only while music plays through the car.",
                    checked = louderAtSpeed,
                    onCheckedChange = onLouderAtSpeedChange
                )
                if (onCalibrateCarClick != null) {
                    HorizontalDivider(color = MusicMateDesignTokens.Surfaces.BorderSubtle, modifier = Modifier.padding(vertical = 8.dp))
                    TextButton(
                        onClick = onCalibrateCarClick,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Calibrate car or speaker",
                                color = MusicMateDesignTokens.Text.Primary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Measure with the phone microphone in MateTune",
                                color = MusicMateDesignTokens.Text.Muted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // ── Section 3: Library & User Interface ───────────────────────────
            SettingsCard(
                title = "USER INTERFACE",
                modifier = if (useTwoColumns) Modifier.weight(1f) else Modifier.fillMaxWidth()
            ) {
                SettingsSwitchRow(
                    title = "Show Track Number",
                    subtitle = "Prefix track number to song title in library",
                    checked = prefixTrackNumber,
                    onCheckedChange = onPrefixTrackNumberChange
                )
                HorizontalDivider(color = Color(0x14FFFFFF), modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    title = "Auto Scroll to Now Playing",
                    subtitle = "Automatically scroll music list to currently playing track",
                    checked = listFollowsNowPlaying,
                    onCheckedChange = onListFollowsNowPlayingChange
                )
                HorizontalDivider(color = Color(0x14FFFFFF), modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    title = "Artist-Aware Similar Songs",
                    subtitle = "Matches title and artist (Turn off for title-only matching)",
                    checked = artistAwareSimilarSongs,
                    onCheckedChange = onArtistAwareSimilarSongsChange
                )
                HorizontalDivider(color = Color(0x14FFFFFF), modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    title = "Keep Screen Awake During Playback",
                    subtitle = "Keeps the screen on in the playback screen and Studio Console",
                    checked = studioKeepScreenOn,
                    onCheckedChange = onStudioKeepScreenOnChange
                )
            }

            if (appUpdate != null) {
                SettingsCard(
                    title = stringResource(R.string.settings_app_update),
                    modifier = if (useTwoColumns) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                    content = appUpdate
                )
            }
        }
        }
    }
}

@Composable
private fun <T> AdaptiveChoiceGroup(
    options: List<Pair<T, String>>,
    selected: (T) -> Boolean,
    onSelect: (T) -> Unit
) {
    val configuration = LocalConfiguration.current
    val fontScale = LocalDensity.current.fontScale
    val stackChoices = UiLayoutPolicy.stackChoiceControls(
        windowWidthDp = configuration.screenWidthDp,
        fontScale = fontScale
    )

    if (stackChoices) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (value, label) ->
                SettingsChoice(
                    label = label,
                    selected = selected(value),
                    onClick = { onSelect(value) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (value, label) ->
                SettingsChoice(
                    label = label,
                    selected = selected(value),
                    onClick = { onSelect(value) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SettingsChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(if (selected) Color(0x33FFD700) else Color(0xFF1F1F28))
            .border(
                width = 1.dp,
                color = if (selected) MusicMateDesignTokens.Brand.Gold else Color(0x1FFFFFFF),
                shape = shape
            )
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(horizontal = 4.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        // One line: five chips share a phone-width row, and "100%" broke after the digits
        Text(
            text = label,
            color = if (selected) MusicMateDesignTokens.Brand.Gold else Color.White,
            maxLines = 1,
            softWrap = false,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF16161E),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x1FFFFFFF)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = title,
                color = MusicMateDesignTokens.Brand.Gold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = Color(0xFF9E9E9E),
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = MusicMateDesignTokens.Brand.Gold,
                // Off state needs a visible outline and thumb on the dark cards
                uncheckedThumbColor = Color(0xFFBDBDBD),
                uncheckedTrackColor = Color(0xFF2C2C36),
                uncheckedBorderColor = Color(0xFF8A8A94)
            )
        )
    }
}

@Preview(name = "Settings phone", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Settings large text", widthDp = 360, heightDp = 800, fontScale = 2f, showBackground = true)
@Preview(name = "Settings tablet", widthDp = 1000, heightDp = 700, showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    SettingsScreen(
        prefixTrackNumber = false,
        onPrefixTrackNumberChange = {},
        listFollowsNowPlaying = true,
        onListFollowsNowPlayingChange = {},
        artistAwareSimilarSongs = true,
        onArtistAwareSimilarSongsChange = {},
        onBackClick = {}
    )
}
