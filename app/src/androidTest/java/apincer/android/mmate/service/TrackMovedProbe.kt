package apincer.android.mmate.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.content.ContextCompat
import apincer.music.core.model.AudioTag
import apincer.music.core.model.Track
import apincer.music.core.playback.spi.PlaybackService
import apincer.music.core.playback.ExternalAndroidPlayer
import apincer.music.core.playback.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Moving a song's file (Organize) keeps it in the queue and keeps it playing: a seek after the move
 * reads the new file, and a moved next song still plays when the current one ends.
 * Run with -e trackMovedProbe true. Add -e skipMoveNotice true to see the failure without the notice.
 */
@RunWith(AndroidJUnit4::class)
class TrackMovedProbe {
    @Test
    fun movedSongs_stayQueuedAndKeepPlaying() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("trackMovedProbe") == "true")
        val notify = args.getString("skipMoveNotice") != "true"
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
        val incoming = File(context.getExternalFilesDir(null), "track-moved-probe/incoming").apply { mkdirs() }
        val organized = File(context.getExternalFilesDir(null), "track-moved-probe/organized").apply { mkdirs() }
        val seconds = listOf(180, 20)
        val tracks = seconds.mapIndexed { i, length ->
            val file = File(incoming, "${i + 1}.wav")
            file.writeBytes(wav(length))
            AudioTag(830001L + i).apply {
                path = file.absolutePath
                uniqueKey = "track-moved-probe-${i + 1}"
                title = "Moved probe ${i + 1}"
                artist = "Probe"
                audioDuration = length.toDouble()
                audioSampleRate = 44100
                audioBitsDepth = 16
                audioChannels = "1"
                audioEncoding = "WAV"
            }
        }
        val queue = service.queueManager
        val originalQueue = queue.songs.toList()
        val originalPlayer = service.currentPlayerFlow.value.orElse(null)?.targetId
        fun move(track: AudioTag) {
            val target = File(organized, File(track.path).name)
            check(File(track.path).renameTo(target)) { "rename failed" }
            track.path = target.absolutePath
            service.tagRepos.saveTag(track)
            // What FileOperationTask.moveFiles sends after a successful move
            if (notify) ContextCompat.startForegroundService(context, Intent(context, MusicMateServiceImpl::class.java)
                .setAction(PlaybackService.ACTION_TRACK_MOVED).putExtra(PlaybackService.EXTRA_MUSIC_ID, track.id))
            SystemClock.sleep(1500)
        }
        try {
            tracks.forEach { service.tagRepos.saveTag(it.copy()) }
            instrumentation.runOnMainSync {
                service.switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true)
                queue.setPlayingQueue(tracks.map { it.copy() })
                service.playSong(queue.songs[0])
            }
            waitForPlaying(service, tracks[0].id, 1_000)
            // Hand the next song to the player now, as the preload timer does at 60% of a track
            service.setNextSongInQueue()
            SystemClock.sleep(500)
            assertEquals("the next song is handed to the player", tracks[1].id, handedNext(service)?.id)

            // The playing song moves, then a seek outside the buffered data reopens the file
            move(tracks[0])
            if (notify) {
                assertEquals("the playing song keeps its new path", tracks[0].path, service.nowPlayingSong?.path)
                assertEquals("the queue keeps the moved song with its new path", tracks[0].path,
                    queue.songs.firstOrNull { it.id == tracks[0].id }?.path)
            }
            if (notify) assertEquals("re-pointing the playing song keeps the handed next song", tracks[1].id, handedNext(service)?.id)
            instrumentation.runOnMainSync { service.seekTo(150_000) }
            waitForPlaying(service, tracks[0].id, 152_000)

            // The next song moves while the first plays; it must still play when the first ends
            move(tracks[1])
            assertEquals("the moved next song stays in the queue", 2, queue.songs.count { s -> tracks.any { it.id == s.id } })
            if (notify) assertEquals("the handed next song names its new file", tracks[1].path, handedNext(service)?.path)
            instrumentation.runOnMainSync { service.seekTo(177_000) }
            waitForPlaying(service, tracks[1].id, 1_000, timeoutMs = 15_000)
            assertEquals(tracks[1].path, service.nowPlayingSong?.path)
        } finally {
            instrumentation.runOnMainSync {
                service.stopPlaying()
                if (originalQueue.isEmpty()) tracks.forEach { queue.removeTrackById(it.id) } else queue.setPlayingQueue(originalQueue)
                if (originalPlayer != null) service.switchPlayer(originalPlayer, true)
            }
            tracks.forEach { service.tagRepos.removeTag(it) }
            context.unbindService(connection)
            File(context.getExternalFilesDir(null), "track-moved-probe").deleteRecursively()
        }
    }

    /** The gapless follower that the phone player holds, read from AndroidPlayerController.nextTrack. */
    private fun handedNext(service: MusicMateServiceImpl): Track? {
        val player = MusicMateServiceImpl::class.java.getDeclaredField("androidPlayer").apply { isAccessible = true }.get(service)
        return AndroidPlayerController::class.java.getDeclaredField("nextTrack").apply { isAccessible = true }.get(player) as Track?
    }

    /** Waits until the track plays past minPositionMs, which needs the file to be readable there. */
    private fun waitForPlaying(service: MusicMateServiceImpl, trackId: Long, minPositionMs: Long, timeoutMs: Long = 10_000) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var last: PlaybackState? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            last = service.playbackStateFlow.value
            if (service.nowPlayingSong?.id == trackId && last?.currentState == PlaybackState.State.PLAYING
                && last.currentPositionSecond * 1000 >= minPositionMs) return
            SystemClock.sleep(250)
        }
        error("track $trackId did not play past ${minPositionMs} ms: now ${service.nowPlayingSong?.id}, " +
            "state ${last?.currentState}, position ${last?.currentPositionSecond} s")
    }

    private fun wav(seconds: Int): ByteArray {
        val dataSize = 44100 * seconds * 2
        val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray())
        buffer.putInt(16).putShort(1).putShort(1).putInt(44100).putInt(88200)
        buffer.putShort(2).putShort(16).put("data".toByteArray()).putInt(dataSize)
        return buffer.array()
    }
}
