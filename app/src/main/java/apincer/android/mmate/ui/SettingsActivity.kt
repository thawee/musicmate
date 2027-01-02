package apincer.android.mmate.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import apincer.android.mmate.R
import apincer.android.mmate.ui.compose.MusicMateTheme
import apincer.android.mmate.update.AppUpdates
import apincer.android.mmate.ui.compose.SettingsScreen
import apincer.android.mmate.worker.LoudnessWorker
import apincer.music.core.Constants
import apincer.music.core.Settings
import apincer.android.mmate.service.PlayerSongMonitor

class SettingsActivity : ComponentActivity() {
    private var carAutoPlay by mutableStateOf(false)

    /** The car's connect broadcast names the device only with this permission; without it the switch would do nothing. */
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            setPlayWhenCarConnects(false)
            Toast.makeText(this, R.string.toast_car_play_needs_nearby, Toast.LENGTH_LONG).show()
        }
    }

    private var speedLoudness by mutableStateOf(false)

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) backgroundLocationPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else refuseLouderAtSpeed()
    }

    /** Android asks for this one on its own, on a settings page, after the foreground grant. */
    private val backgroundLocationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) refuseLouderAtSpeed()
    }

    private fun refuseLouderAtSpeed() {
        setLouderAtSpeed(false)
        Toast.makeText(this, R.string.toast_speed_volume_needs_location, Toast.LENGTH_LONG).show()
    }

    private fun setLouderAtSpeed(enabled: Boolean) {
        speedLoudness = enabled
        PreferenceManager.getDefaultSharedPreferences(this).edit().putBoolean(Constants.PREF_LOUDER_AT_SPEED, enabled).apply()
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** Google Play requires this notice before the location request; it says what is read, when and why. */
    private fun requestLouderAtSpeed() {
        val hasLocation = granted(Manifest.permission.ACCESS_FINE_LOCATION) && granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        if (hasLocation) {
            setLouderAtSpeed(true)
            if (!granted(Manifest.permission.BLUETOOTH_CONNECT)) {
                bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Use location for Louder at speed")
            .setMessage("MusicMate reads your location to know how fast the car is going, while music plays through your car, " +
                "even when the app is closed or the screen is off. It uses the speed only to raise volume and bass as road noise grows. " +
                "Location is not stored and never leaves your phone.\n\nOn the next screens, allow location, then choose \"Allow all the time\".")
            .setPositiveButton("Continue") { _, _ ->
                setLouderAtSpeed(true)
                if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) backgroundLocationPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                if (!granted(Manifest.permission.BLUETOOTH_CONNECT)) {
                    bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
            }
            .setNegativeButton("No thanks", null)
            .show()
    }

    private fun setPlayWhenCarConnects(enabled: Boolean) {
        carAutoPlay = enabled
        PreferenceManager.getDefaultSharedPreferences(this).edit().putBoolean(Constants.PREF_PLAY_WHEN_CAR_CONNECTS, enabled).apply()
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        carAutoPlay = prefs.getBoolean(Constants.PREF_PLAY_WHEN_CAR_CONNECTS, false)
        speedLoudness = prefs.getBoolean(Constants.PREF_LOUDER_AT_SPEED, false)

        setContent {
            var playerSongDetection by remember {
                mutableStateOf(prefs.getBoolean(PlayerSongMonitor.PREF_ENABLED, false))
            }
            var prefixTrackNumber by remember {
                mutableStateOf(Settings.isShowTrackNumber(this@SettingsActivity))
            }
            var listFollowsNowPlaying by remember {
                mutableStateOf(Settings.isListFollowNowPlaying(this@SettingsActivity))
            }
            var artistAwareSimilarSongs by remember {
                mutableStateOf(Settings.isArtistAwareSimilarSongs(this@SettingsActivity))
            }
            var replayGainMode by remember {
                mutableStateOf(Settings.getReplayGainMode(this@SettingsActivity))
            }
            var replayGainTarget by remember {
                mutableStateOf(Settings.getReplayGainTarget(this@SettingsActivity))
            }
            var replayGainPreamp by remember {
                mutableStateOf(Settings.getReplayGainPreamp(this@SettingsActivity))
            }
            var replayGainPreventClipping by remember {
                mutableStateOf(Settings.isReplayGainPreventClipping(this@SettingsActivity))
            }
            var replayGainUntaggedPolicy by remember {
                mutableStateOf(Settings.getReplayGainUntaggedPolicy(this@SettingsActivity))
            }
            var measureLoudnessWhileCharging by remember {
                mutableStateOf(Settings.isMeasureLoudnessWhileCharging(this@SettingsActivity))
            }
            var tapActionMode by remember {
                mutableStateOf(Settings.getTapActionMode(this@SettingsActivity))
            }
            var studioKeepScreenOn by remember {
                mutableStateOf(Settings.isStudioKeepScreenOn(this@SettingsActivity))
            }
            var rendererVolumeLimit by remember {
                mutableStateOf(Settings.getRendererVolumeLimit(this@SettingsActivity))
            }

            MusicMateTheme {
                SettingsScreen(
                    playerSongDetection = playerSongDetection,
                    onPlayerSongDetectionChange = { enabled ->
                        playerSongDetection = enabled
                        prefs.edit().putBoolean(PlayerSongMonitor.PREF_ENABLED, enabled).apply()
                    },
                    prefixTrackNumber = prefixTrackNumber,
                    onPrefixTrackNumberChange = { checked ->
                        prefixTrackNumber = checked
                        prefs.edit().putBoolean(Constants.PREF_PREFIX_TRACK_NUMBER_ON_TITLE, checked).apply()
                    },
                    listFollowsNowPlaying = listFollowsNowPlaying,
                    onListFollowsNowPlayingChange = { checked ->
                        listFollowsNowPlaying = checked
                        prefs.edit().putBoolean(Constants.PREF_LIST_FOLLOW_NOW_PLAYING, checked).apply()
                    },
                    artistAwareSimilarSongs = artistAwareSimilarSongs,
                    onArtistAwareSimilarSongsChange = { checked ->
                        artistAwareSimilarSongs = checked
                        prefs.edit().putBoolean(Constants.PREF_ARTIST_AWARE_SIMILAR_SONGS, checked).apply()
                    },
                    replayGainMode = replayGainMode,
                    onReplayGainModeChange = { newMode ->
                        replayGainMode = newMode
                        Settings.setReplayGainMode(this@SettingsActivity, newMode)
                    },
                    replayGainTarget = replayGainTarget,
                    onReplayGainTargetChange = { newTarget ->
                        replayGainTarget = newTarget
                        Settings.setReplayGainTarget(this@SettingsActivity, newTarget)
                    },
                    replayGainPreamp = replayGainPreamp,
                    onReplayGainPreampChange = { newPreamp ->
                        replayGainPreamp = newPreamp
                        Settings.setReplayGainPreamp(this@SettingsActivity, newPreamp)
                    },
                    replayGainPreventClipping = replayGainPreventClipping,
                    onReplayGainPreventClippingChange = { checked ->
                        replayGainPreventClipping = checked
                        Settings.setReplayGainPreventClipping(this@SettingsActivity, checked)
                    },
                    measureLoudnessWhileCharging = measureLoudnessWhileCharging,
                    replayGainUntaggedPolicy = replayGainUntaggedPolicy,
                    onReplayGainUntaggedPolicyChange = { policy ->
                        replayGainUntaggedPolicy = policy
                        Settings.setReplayGainUntaggedPolicy(this@SettingsActivity, policy)
                    },
                    onReplayGainQualityPreset = {
                        Settings.applyReplayGainQualityPreset(this@SettingsActivity)
                        replayGainMode = Settings.getReplayGainMode(this@SettingsActivity)
                        replayGainTarget = Settings.getReplayGainTarget(this@SettingsActivity)
                        replayGainPreamp = Settings.getReplayGainPreamp(this@SettingsActivity)
                        replayGainPreventClipping = Settings.isReplayGainPreventClipping(this@SettingsActivity)
                        replayGainUntaggedPolicy = Settings.getReplayGainUntaggedPolicy(this@SettingsActivity)
                    },
                    onMeasureLoudnessWhileChargingChange = { checked ->
                        measureLoudnessWhileCharging = checked
                        Settings.setMeasureLoudnessWhileCharging(this@SettingsActivity, checked)
                        LoudnessWorker.schedule(this@SettingsActivity)
                    },
                    tapActionMode = tapActionMode,
                    onTapActionModeChange = { newMode ->
                        tapActionMode = newMode
                        Settings.setTapActionMode(this@SettingsActivity, newMode)
                    },
                    studioKeepScreenOn = studioKeepScreenOn,
                    onStudioKeepScreenOnChange = { checked ->
                        studioKeepScreenOn = checked
                        Settings.setStudioKeepScreenOn(this@SettingsActivity, checked)
                    },
                    rendererVolumeLimit = rendererVolumeLimit,
                    onRendererVolumeLimitChange = { percent ->
                        rendererVolumeLimit = percent
                        Settings.setRendererVolumeLimit(this@SettingsActivity, percent)
                    },
                    playWhenCarConnects = carAutoPlay,
                    onPlayWhenCarConnectsChange = { enabled ->
                        setPlayWhenCarConnects(enabled)
                        if (enabled && ContextCompat.checkSelfPermission(this@SettingsActivity, Manifest.permission.BLUETOOTH_CONNECT)
                            != PackageManager.PERMISSION_GRANTED) bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    },
                    louderAtSpeed = speedLoudness,
                    onLouderAtSpeedChange = { enabled -> if (enabled) requestLouderAtSpeed() else setLouderAtSpeed(false) },
                    onCalibrateCarClick = { startActivity(android.content.Intent(this@SettingsActivity, CarCalibrationActivity::class.java)) },
                    appUpdate = AppUpdates.settingsCard,
                    onBackClick = { finish() }
                )
            }
        }
    }
}
