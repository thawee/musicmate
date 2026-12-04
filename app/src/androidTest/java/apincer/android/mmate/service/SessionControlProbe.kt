package apincer.android.mmate.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Bundle
import android.service.media.MediaBrowserService
import android.os.IBinder
import androidx.media3.session.MediaSession
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import apincer.music.core.Settings
import apincer.music.core.model.AudioTag
import apincer.music.core.playback.ExternalAndroidPlayer
import apincer.music.core.playback.PlaybackState
import apincer.music.core.repository.QueueManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Drives the playback session the way car and Bluetooth buttons do, as transport controls on the
 * platform session.
 * Run with `-e sessionControlProbe true`.
 */
@RunWith(AndroidJUnit4::class)
class SessionControlProbe {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private lateinit var service: MusicMateServiceImpl
    private lateinit var connection: ServiceConnection
    private val directory = File(context.cacheDir, "session-control-probe")

    @Before
    fun bind() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("sessionControlProbe") == "true")
        val bound = CompletableFuture<MusicMateServiceImpl>()
        connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                bound.complete((binder as MusicMateServiceImpl.MusicMateServiceImplBinder).service)
            }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        check(context.bindService(Intent(context, MusicMateServiceImpl::class.java), connection, Context.BIND_AUTO_CREATE))
        service = bound.get(30, TimeUnit.SECONDS)
        // The saved queue loads in the background; a copy taken earlier is empty and each test's restore would wipe it
        CompletableFuture<Unit>().also { loaded -> service.queueManager.whenLoaded { loaded.complete(Unit) } }.get(30, TimeUnit.SECONDS)
    }

    @After
    fun unbind() {
        if (!::service.isInitialized) return
        instrumentation.runOnMainSync { service.stopPlaying() }
        // The queue saves with apply(); the runner kills the app right after the last test, before the restore reaches disk
        context.getSharedPreferences("mmate_playing_queue", Context.MODE_PRIVATE).edit().commit()
        context.unbindService(connection)
        directory.deleteRecursively()
    }

    @Test
    fun platformTransportControls_playPauseNextPrevious() {
        val tracks = probeTracks()
        val queue = service.queueManager
        val originalQueue = queue.songs.toList()
        val originalRepeat = queue.repeatMode
        val originalShuffle = queue.isShuffle
        try {
            instrumentation.runOnMainSync {
                service.switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true)
                queue.setPlayingQueue(tracks)
                queue.setRepeatMode(QueueManager.RepeatMode.OFF)
                queue.setShuffle(false)
                queue.setPlaybackTrack(tracks[0])
                service.playSong(tracks[0])
            }
            awaitState("start") { it.currentTrack?.id == tracks[0].id && it.currentPositionSecond >= 1 }
            val field = MusicMateServiceImpl::class.java.getDeclaredField("mediaLibrarySession").apply { isAccessible = true }
            val token = (field.get(service) as MediaSession).platformToken
            val controls = MediaController(context, token).transportControls

            controls.pause()
            awaitState("pause") { it.currentState == PlaybackState.State.PAUSED }
            controls.play()
            awaitState("play") { it.currentState == PlaybackState.State.PLAYING }
            Thread.sleep(1500)
            controls.skipToNext()
            awaitState("next") { it.currentTrack?.id == tracks[1].id }
            assertEquals(tracks[1].id, service.nowPlayingSong.id)
            controls.skipToPrevious()
            awaitState("previous") { it.currentTrack?.id == tracks[0].id }
            assertEquals(tracks[0].id, service.nowPlayingSong.id)
        } finally {
            instrumentation.runOnMainSync {
                service.stopPlaying()
                if (originalQueue.isEmpty()) tracks.forEach { queue.removeTrackById(it.id) } else queue.setPlayingQueue(originalQueue)
                queue.setRepeatMode(originalRepeat)
                queue.setShuffle(originalShuffle)
            }
        }
    }

    @Test
    fun playAfterQueueEndsAndAfterStop_startsTheTrackAgain() {
        val tracks = probeTracks().take(1)
        val queue = service.queueManager
        val originalQueue = queue.songs.toList()
        val originalRepeat = queue.repeatMode
        val originalShuffle = queue.isShuffle
        try {
            instrumentation.runOnMainSync {
                service.switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true)
                queue.setPlayingQueue(tracks)
                queue.setRepeatMode(QueueManager.RepeatMode.OFF)
                queue.setShuffle(false)
                queue.setPlaybackTrack(tracks[0])
                service.playSong(tracks[0])
            }
            awaitState("start") { it.currentTrack?.id == tracks[0].id && it.currentPositionSecond >= 1 }
            instrumentation.runOnMainSync { service.seekTo(18_500) }
            val field = MusicMateServiceImpl::class.java.getDeclaredField("mediaLibrarySession").apply { isAccessible = true }
            val stopped = (1..40).any {
                Thread.sleep(250)
                var idle = false
                instrumentation.runOnMainSync { idle = (field.get(service) as MediaSession).player.playbackState == androidx.media3.common.Player.STATE_IDLE }
                idle
            }
            assertTrue("the queue ends and the player stops", stopped)
            val controls = MediaController(context, (field.get(service) as MediaSession).platformToken).transportControls

            controls.play()
            awaitState("car play after queue end") { it.currentState == PlaybackState.State.PLAYING && it.currentTrack?.id == tracks[0].id }
            Thread.sleep(2500)
            awaitState("still playing from the start") { it.currentState == PlaybackState.State.PLAYING && it.currentPositionSecond in 1..10 }

            instrumentation.runOnMainSync { service.stopPlaying() }
            awaitState("stop") { it.currentState != PlaybackState.State.PLAYING }
            instrumentation.runOnMainSync { service.resumePlayer() }
            awaitState("app play after stop") { it.currentState == PlaybackState.State.PLAYING }
        } finally {
            instrumentation.runOnMainSync {
                service.stopPlaying()
                if (originalQueue.isEmpty()) tracks.forEach { queue.removeTrackById(it.id) } else queue.setPlayingQueue(originalQueue)
                queue.setRepeatMode(originalRepeat)
                queue.setShuffle(originalShuffle)
            }
        }
    }

    @Test
    fun continueSong_startsWhereThePauseWasSaved() {
        val tracks = probeTracks().take(1)
        val queue = service.queueManager
        val originalQueue = queue.songs.toList()
        val id = tracks[0].id.toString()
        try {
            instrumentation.runOnMainSync {
                service.switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true)
                queue.setPlayingQueue(tracks)
                Settings.setResumePoint(context, id, 8_000)
                service.continueSong(tracks[0])
            }
            awaitState("continue at the saved pause") { it.currentState == PlaybackState.State.PLAYING && it.currentPositionSecond in 8..12 }

            instrumentation.runOnMainSync { service.pausePlayer() }
            awaitState("pause") { it.currentState == PlaybackState.State.PAUSED }
            instrumentation.waitForIdleSync()
            val savedMs = Settings.getResumePositionMs(context, id)
            assertTrue("pause saves the position, saved $savedMs", savedMs in 8_000..13_000)

            instrumentation.runOnMainSync {
                Settings.setResumePoint(context, id, 17_000)
                service.continueSong(tracks[0])
            }
            awaitState("a pause near the end starts from the top") { it.currentState == PlaybackState.State.PLAYING && it.currentPositionSecond in 0..4 }
            Thread.sleep(2000)
            awaitState("still near the top") { it.currentState == PlaybackState.State.PLAYING && it.currentPositionSecond in 1..6 }

            instrumentation.runOnMainSync { service.stopPlaying() }
            instrumentation.waitForIdleSync()
            assertEquals("stop clears the saved position", 0L, Settings.getResumePositionMs(context, id))
        } finally {
            instrumentation.runOnMainSync {
                service.stopPlaying()
                if (originalQueue.isEmpty()) tracks.forEach { queue.removeTrackById(it.id) } else queue.setPlayingQueue(originalQueue)
            }
        }
    }

    @Test
    fun systemResumeBrowser_connectsAndFindsThePlayableSong() {
        val tracks = probeTracks().take(1)
        val queue = service.queueManager
        val originalQueue = queue.songs.toList()
        try {
            instrumentation.runOnMainSync {
                queue.setPlayingQueue(tracks)
                queue.setPlaybackTrack(tracks[0])
            }
            val root = CompletableFuture<String>()
            val children = CompletableFuture<List<MediaBrowser.MediaItem>>()
            lateinit var browser: MediaBrowser
            instrumentation.runOnMainSync {
                browser = MediaBrowser(context, ComponentName(context, MusicMateServiceImpl::class.java), object : MediaBrowser.ConnectionCallback() {
                    override fun onConnected() {
                        root.complete(browser.root)
                        browser.subscribe(browser.root, object : MediaBrowser.SubscriptionCallback() {
                            override fun onChildrenLoaded(parentId: String, items: List<MediaBrowser.MediaItem>) { children.complete(items) }
                            override fun onError(parentId: String) { children.completeExceptionally(IllegalStateException("children refused")) }
                        })
                    }
                    override fun onConnectionFailed() { root.completeExceptionally(IllegalStateException("connection refused")) }
                }, Bundle().apply { putBoolean(MediaBrowserService.BrowserRoot.EXTRA_RECENT, true) })
                browser.connect()
            }
            try {
                assertEquals("root", root.get(15, TimeUnit.SECONDS))
                val items = children.get(15, TimeUnit.SECONDS)
                assertEquals(listOf(tracks[0].id.toString()), items.map { it.mediaId })
                assertTrue("the resume card needs a playable song", items[0].isPlayable)
            } finally {
                instrumentation.runOnMainSync { browser.disconnect() }
            }
        } finally {
            instrumentation.runOnMainSync {
                if (originalQueue.isEmpty()) tracks.forEach { queue.removeTrackById(it.id) } else queue.setPlayingQueue(originalQueue)
            }
        }
    }

    private fun awaitState(step: String, predicate: (PlaybackState) -> Boolean) {
        val reached = runBlocking { withTimeoutOrNull(15000) { service.playbackStateFlow.first(predicate) } }
        var player = ""
        instrumentation.runOnMainSync {
            val session = MusicMateServiceImpl::class.java.getDeclaredField("mediaLibrarySession").apply { isAccessible = true }.get(service) as MediaSession
            player = "exoState=${session.player.playbackState} posMs=${session.player.currentPosition} pos=${service.playbackStateFlow.value.currentPositionSecond} playWhenReady=${session.player.playWhenReady} item=${session.player.currentMediaItem?.mediaMetadata?.title} controllers=${session.connectedControllers.map { it.packageName }}"
        }
        assertTrue("$step: state is ${service.playbackStateFlow.value.currentState} on ${service.playbackStateFlow.value.currentTrack?.title}; session $player", reached != null)
    }

    private fun probeTracks(): List<AudioTag> {
        directory.mkdirs()
        return (1L..3L).map { id ->
            val file = File(directory, "$id.wav")
            val samples = 44100 * 20
            val dataSize = samples * 2
            val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray())
            buffer.putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200)
            buffer.putShort(2).putShort(16).put("data".toByteArray()).putInt(dataSize)
            file.writeBytes(buffer.array())
            AudioTag(id + 810000).apply {
                path = file.absolutePath
                title = "Session probe $id"
                audioDuration = 20.0
                audioSampleRate = 44100
                audioBitsDepth = 16
                audioChannels = "1"
                audioEncoding = "WAV"
            }
        }
    }
}
