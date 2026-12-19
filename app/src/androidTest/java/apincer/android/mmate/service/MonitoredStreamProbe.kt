package apincer.android.mmate.service

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import apincer.music.core.model.AudioTag
import apincer.music.core.playback.ExternalAndroidPlayer
import apincer.music.core.playback.WebStreamingPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * A stream that another DLNA controller drives: the notification offers no transport buttons, and deleting
 * the streamed track must not start the queue's next track on the phone.
 * Run with -e monitoredStreamProbe true.
 */
@RunWith(AndroidJUnit4::class)
class MonitoredStreamProbe {
    @Test
    fun deletingTheStreamedTrack_keepsThePhoneSilentAndTheNotificationButtonless() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("monitoredStreamProbe") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val bound = CompletableFuture<MusicMateServiceImpl>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                bound.complete((binder as MusicMateServiceImpl.MusicMateServiceImplBinder).service)
            }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        check(context.bindService(Intent(context, MusicMateServiceImpl::class.java), connection, Context.BIND_AUTO_CREATE))
        val service = bound.get(30, TimeUnit.SECONDS)
        CompletableFuture<Unit>().also { loaded -> service.queueManager.whenLoaded { loaded.complete(Unit) } }.get(30, TimeUnit.SECONDS)
        val directory = File(context.cacheDir, "monitored-stream-probe").apply { mkdirs() }
        val tracks = (1L..3L).map { id ->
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
                title = "Monitored probe $id"
                artist = "Probe"
                audioDuration = 20.0
                audioSampleRate = 44100
                audioBitsDepth = 16
                audioChannels = "1"
                audioEncoding = "WAV"
            }
        }
        val queue = service.queueManager
        val originalQueue = queue.songs.toList()
        val stream = WebStreamingPlayer.Factory.create("10.0.2.250", "WiiM/1.0 UPnP/1.0 DLNADOC/1.50", "10.0.2.250")
        try {
            instrumentation.runOnMainSync {
                service.stopPlaying()
                queue.setPlayingQueue(tracks)
                queue.setPlaybackTrack(tracks[0])
            }
            // The media server calls this from a worker thread when a client fetches a track
            service.onStreamAccess(stream, tracks[0])
            instrumentation.waitForIdleSync()
            val active = service.currentPlayerFlow.value.orElse(null)
            assertNotNull("the stream should become the active player", active)
            assertTrue("the active player should be the outside stream", active!!.isStreaming && !service.isControllable(active))
            assertEquals(tracks[0].id, service.nowPlayingSong?.id)

            val notification = waitForNotification(context, tracks[0].title)
            assertTrue("a monitored stream ignores transport, so its notification has no buttons",
                notification.actions.isNullOrEmpty())

            // A queue tap, library play or web UI Play while the outside controller is in charge
            instrumentation.runOnMainSync { service.playSong(tracks[2]) }
            instrumentation.waitForIdleSync()
            assertEquals("play must not take over a monitored stream", tracks[0].id, service.nowPlayingSong?.id)
            assertEquals(active.targetId, service.currentPlayerFlow.value.orElse(null)?.targetId)

            // What a delete of the streamed file sends (FileOperationTask.notifyService with ACTION_SKIP_TO_NEXT)
            instrumentation.runOnMainSync { service.onTrackDeleted(tracks[0].id) }
            instrumentation.waitForIdleSync()
            SystemClock.sleep(1500)
            assertFalse("the deleted track leaves the queue", queue.containsTrack(tracks[0].id))
            assertEquals("the outside controller keeps the player", active.targetId,
                service.currentPlayerFlow.value.orElse(null)?.targetId)
            assertTrue("the phone must not start the next queue track",
                service.nowPlayingSong?.id != tracks[1].id)

            // Choosing this phone in the player picker hands playback back to MusicMate
            instrumentation.runOnMainSync {
                service.switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true)
                service.playSong(tracks[2])
            }
            instrumentation.waitForIdleSync()
            assertEquals(ExternalAndroidPlayer.LOCAL_TARGET_ID, service.currentPlayerFlow.value.orElse(null)?.targetId)
            assertEquals("after picking the phone, play works again", tracks[2].id, service.nowPlayingSong?.id)
        } finally {
            instrumentation.runOnMainSync {
                service.switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true)
                service.stopPlaying()
                if (originalQueue.isEmpty()) tracks.forEach { queue.removeTrackById(it.id) } else queue.setPlayingQueue(originalQueue)
            }
            context.getSharedPreferences("mmate_playing_queue", Context.MODE_PRIVATE).edit().commit()
            context.unbindService(connection)
            directory.deleteRecursively()
        }
    }

    private fun waitForNotification(context: Context, title: String): android.app.Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            manager.activeNotifications.firstOrNull {
                it.id == MusicMateServiceImpl.SERVICE_ID && it.notification.extras.getString("android.title") == title
            }?.let { return it.notification }
            SystemClock.sleep(250)
        }
        error("no playback notification titled '$title' within 10 s")
    }
}
