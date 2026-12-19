package apincer.android.mmate.ui.compose

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import apincer.music.core.model.Track
import apincer.music.core.playback.PlaybackState

class NowPlayingState {
    val playerSong = mutableStateOf<apincer.android.mmate.service.PlayerSong?>(null)
    val track = mutableStateOf<Track?>(null)
    val albumArt = mutableStateOf<Bitmap?>(null)
    
    // Playback state
    val playbackState = mutableStateOf<PlaybackState>(PlaybackState().apply { currentState = PlaybackState.State.STOPPED })
    val progressMs = mutableStateOf(0L)
    val durationMs = mutableStateOf(0L)
    
    // Tech Specs
    val specsVerdict = mutableStateOf("")
    val specsFormat = mutableStateOf("")
    val specsBitrate = mutableStateOf("")
    val specsDr = mutableStateOf("")
    val specsFileSize = mutableStateOf("")
    
    // Controls
    val isShuffle = mutableStateOf(false)
    val repeatMode = mutableStateOf(0) // 0: None, 1: All, 2: One
    
    // Volume & Timer
    val volume = mutableStateOf(0f)
    // False while a network player's level is unknown or unreliable
    val volumeEnabled = mutableStateOf(true)
    val volumeIsWriteOnly = mutableStateOf(false)
    val volumeNeedsInitialization = mutableStateOf(false)
    val volumeStartAvailable = mutableStateOf(false)
    val volumeInitializing = mutableStateOf(false)
    // Highest level the slider may set, 0..1 (1 = no limit); network players only
    val volumeLimit = mutableStateOf(1f)
    val sleepTimerText = mutableStateOf("")
    val isSleepTimerActive = mutableStateOf(false)
    val sleepTimerMinutes = mutableStateOf(0L) // the chosen countdown; 0 for none or end of track
    
    // Signal Path
    val signalPathSteps = mutableStateListOf<String>()
    val targetTitle = mutableStateOf("")
    val targetBadge = mutableStateOf("")
    val targetDetails = mutableStateOf("")
    /** Local playback that is not on a USB DAC, where Car DSP can run. */
    val carDspAvailable = mutableStateOf(false)
    /** The renderer or app playing instead of this phone, where on-device tuning cannot run. */
    val remoteTarget = mutableStateOf<String?>(null)
    /** False while another controller drives the stream: play, skip and seek would be ignored. */
    val transportEnabled = mutableStateOf(true)
}
