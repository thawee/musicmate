package apincer.android.mmate.audio.headphones

import android.media.AudioDeviceInfo
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import apincer.android.mmate.audio.calibration.CalibrationOutput
import apincer.android.mmate.audio.UsbOutputFormat
import apincer.android.mmate.audio.dsp.CarDspSettings
import apincer.android.mmate.audio.dsp.SoundMode
import apincer.android.mmate.audio.dsp.QuietListening
import apincer.android.mmate.audio.dsp.CarDspPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

data class HeadphoneEndpoint(val key: String, val name: String, val usb: Boolean, val wired: Boolean = false,
                             val speaker: Boolean = false) {
    val output: CalibrationOutput get() = if (speaker) CalibrationOutput.SPEAKER else CalibrationOutput.HEADPHONE
    /** Bluetooth and USB identify a transport; the listener identifies what it drives. */
    fun supports(output: CalibrationOutput): Boolean = usb || key.startsWith("bt:") || this.output == output
    companion object {
        fun current(context: Context): HeadphoneEndpoint? {
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            return of(context.getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(attributes).map {
                Triple(it.type, it.address, it.productName?.toString())
            })
        }
        /** A mixed route is deliberately ineligible: the same PCM would reach both outputs. */
        fun of(devices: List<Triple<Int, String?, String?>>): HeadphoneEndpoint? {
            val (type, address, productName) = devices.singleOrNull() ?: return null
            val name = productName?.trim().orEmpty()
            if (UsbOutputFormat.isUsbType(type)) {
                if (name.isBlank() || address.isNullOrBlank()) return null
                return HeadphoneEndpoint("usb:$address:$name", name, usb = true)
            }
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                return HeadphoneEndpoint("wired", name.ifBlank { "Wired headphones" }, usb = false, wired = true)
            }
            if (type in setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST)) {
                if (address.isNullOrBlank()) return null
                return HeadphoneEndpoint("bt:${address.uppercase(Locale.ROOT)}", name.ifBlank { "Bluetooth output" }, usb = false,
                    speaker = type == AudioDeviceInfo.TYPE_BLE_SPEAKER || type == AudioDeviceInfo.TYPE_BLE_BROADCAST)
            }
            if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE) {
                return HeadphoneEndpoint("speaker:built-in", name.ifBlank { "Phone speaker" }, usb = false, speaker = true)
            }
            if (type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX) {
                return HeadphoneEndpoint("speaker:android-auto", name.ifBlank { "Android Auto" }, usb = false, speaker = true)
            }
            if (type == AudioDeviceInfo.TYPE_BUS ||
                type == AudioDeviceInfo.TYPE_LINE_ANALOG || type == AudioDeviceInfo.TYPE_LINE_DIGITAL) {
                // Anonymous remote routes cannot safely distinguish two external speakers.
                if (address.isNullOrBlank()) return null
                return HeadphoneEndpoint("speaker:$type:$address", name.ifBlank { "Speaker output" }, usb = false, speaker = true)
            }
            return null
        }
    }
}

data class HeadphoneStatus(
    val endpoint: HeadphoneEndpoint? = null,
    val binding: HeadphoneBinding = HeadphoneBinding(),
    val profile: HeadphoneProfile? = null,
    val active: Boolean = false,
    val comparingCustom: Boolean = false
)

/** Route changes and settings publish one decision; audio blocks never read preferences or files. */
object HeadphoneDsp {
    data class Selection(
        val handlesRoute: Boolean,
        val settings: CarDspSettings?,
        val speakerEligible: Boolean = false,
        val driveEligible: Boolean = !handlesRoute && speakerEligible,
        val usbBypassed: Boolean = false
    )

    @Volatile
    private var selection = Selection(false, null)
    val current: Selection get() = selection
    private val status = MutableStateFlow(HeadphoneStatus())
    val state: StateFlow<HeadphoneStatus> = status
    private var devices = emptyList<Triple<Int, String?, String?>>()
    private var library = HeadphoneLibrary()
    private var modeComparison: Pair<String, Boolean>? = null

    @Synchronized
    fun setModeComparison(endpointKey: String, hearCorrection: Boolean?) {
        if (status.value.endpoint?.key != endpointKey) return
        comparisonEndpoint = null
        modeComparison = hearCorrection?.let { endpointKey to it }.takeIf { status.value.active }
        publish()
    }

    private var comparisonEndpoint: String? = null
    private var preview: Pair<String, HeadphoneBinding>? = null

    @Synchronized
    fun setCustomComparison(endpointKey: String, comparing: Boolean) {
        if (status.value.endpoint?.key != endpointKey) return
        modeComparison = null
        comparisonEndpoint = endpointKey.takeIf { comparing && status.value.active && status.value.binding.soundMode == SoundMode.CUSTOM }
        publish()
    }

    @Synchronized
    fun clearCustomPreview(endpointKey: String) {
        if (preview?.first != endpointKey) return
        preview = null
        publish()
    }

    /** Applies a slider gesture immediately; the caller saves once the gesture finishes. */
    @Synchronized
    fun previewCustomTrims(endpointKey: String, bassDb: Double, trebleDb: Double) {
        if (status.value.endpoint?.key != endpointKey) return
        require(bassDb.isFinite() && trebleDb.isFinite())
        val binding = library.bindings[endpointKey] ?: return
        preview = endpointKey to binding.copy(soundMode = SoundMode.CUSTOM,
            bassDb = bassDb.coerceIn(-6.0, 6.0), trebleDb = trebleDb.coerceIn(-6.0, 6.0))
        modeComparison = null
        comparisonEndpoint = null
        publish()
    }

    fun updateRoute(routed: List<AudioDeviceInfo>) = updateDevices(routed.map {
        if (it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE)
            Triple(it.type, null, "Phone speaker")
        else Triple(it.type, it.address, it.productName?.toString())
    })

    @Synchronized
    internal fun updateDevices(next: List<Triple<Int, String?, String?>>) {
        if (devices == next) return
        modeComparison = null
        comparisonEndpoint = null
        preview = null
        CarDspPreferences.onRouteChanged()
        devices = next.toList()
        publish()
    }

    @Synchronized
    fun updateLibrary(next: HeadphoneLibrary) {
        if (library == next && comparisonEndpoint == null && modeComparison == null && preview == null) return
        modeComparison = null
        comparisonEndpoint = null
        preview = null
        library = next
        publish()
    }

    private fun publish() {
        val endpoint = HeadphoneEndpoint.of(devices)
        val binding = endpoint?.let { device -> preview?.takeIf { it.first == device.key }?.second ?: library.bindings[device.key] }
        val profile = library.profiles.firstOrNull { it.id == binding?.profileId }
        val handles = endpoint != null && (endpoint.usb || endpoint.wired || binding != null)
        val usbConsent = endpoint?.usb == true && binding?.usbEqAllowed == true
        val usbBypassed = (endpoint?.usb == true && !usbConsent) ||
            (endpoint == null && devices.any { UsbOutputFormat.isUsbType(it.first) })
        val active = handles && binding?.enabled == true && (binding.profileId == null || profile != null) && (!endpoint.usb || binding.usbEqAllowed)
        val isSpeaker = endpoint?.speaker == true || profile?.output == CalibrationOutput.SPEAKER
        val comparing = active && comparisonEndpoint == endpoint?.key && binding?.soundMode == SoundMode.CUSTOM
        val selected = if (active) settingsFor(profile, binding!!, comparing, speaker = isSpeaker) else null
        val match = modeComparison?.takeIf { it.first == endpoint?.key }
        val settings = if (selected != null && match != null)
            apincer.android.mmate.audio.dsp.ModeLevelMatch.select(selected,
                settingsFor(profile, binding!!.copy(soundMode = SoundMode.REFERENCE), speaker = isSpeaker), match.second) else selected
        // Mixed multi-device routes (endpoint == null) stay ineligible so DSP never runs while UI shows Unavailable.
        val speakerEligible = endpoint != null && !endpoint.usb && devices.none { UsbOutputFormat.isUsbType(it.first) }
        val driveEligible = speakerEligible && !endpoint.wired
        selection = Selection(handles, settings, speakerEligible, driveEligible, usbBypassed)
        status.value = HeadphoneStatus(endpoint, binding ?: HeadphoneBinding.defaultForNew(), profile, active, comparing)
    }

    /** Shared by the playback decision and the curve preview. */
    fun settingsFor(profile: HeadphoneProfile?, binding: HeadphoneBinding, comparingCustom: Boolean = false,
                    speaker: Boolean = profile?.output == CalibrationOutput.SPEAKER): CarDspSettings {
        val mode = binding.soundMode
        val personal = if (mode == SoundMode.CUSTOM) {
            if (comparingCustom) emptyList() else HeadphoneTone(bassDb = binding.bassDb, trebleDb = binding.trebleDb).bands()
        } else mode.bands()
        val correction = profile?.manual?.settings() ?: profile?.stereo?.settings(profile.bands)
            ?: CarDspSettings(profile?.bands.orEmpty(), requestedPreampDb = profile?.preampDb ?: 0.0)
        return correction.with(personal + QuietListening.bands(binding.quietListening), compress = binding.nightListening,
            crossfeed = if (speaker) false else binding.crossfeed)
    }
}
