package apincer.android.mmate.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import apincer.android.mmate.worker.FileOperationTask
import apincer.music.core.model.AudioTag
import apincer.music.core.model.Track
import apincer.music.core.playback.ExternalAndroidPlayer
import apincer.music.core.playback.PlaybackState
import apincer.music.core.playback.spi.PlaybackService
import apincer.music.core.repository.FileRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Deleting the playing song together with the next one: the phone never starts the next one, it moves
 * on to the first song that stays, and two entries that share a file delete that file. A deletion notice
 * for a track that is still in the library changes nothing. Run with -e deleteBatchProbe true.
 */
@RunWith(AndroidJUnit4::class)
class DeleteBatchProbe {
    @Test
    fun deletingSongsTogether_skipsStraightToTheFirstSongThatStays() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("deleteBatchProbe") == "true")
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
        val directory = File(context.getExternalFilesDir(null), "delete-batch-probe").apply { mkdirs() }
        fun entry(id: Long, file: File, key: String) = AudioTag(id).apply {
            path = file.absolutePath
            uniqueKey = key
            title = "Delete probe $key"
            artist = "Probe"
            audioDuration = 30.0
            audioSampleRate = 44100
            audioBitsDepth = 16
            audioChannels = "1"
            audioEncoding = "WAV"
        }
        val files = (1..4).map { File(directory, "$it.wav").apply { writeBytes(wav(30)) } }
        val a = entry(840001, files[0], "a")
        val b = entry(840002, files[1], "b")
        val c = entry(840003, files[2], "c")
        // Two library entries for one file
        val shared1 = entry(840004, files[3], "shared-1")
        val shared2 = entry(840005, files[3], "shared-2")
        val all = listOf(a, b, c, shared1, shared2)
        val queue = service.queueManager
        val originalQueue = queue.songs.toList()
        val originalPlayer = service.currentPlayerFlow.value.orElse(null)?.targetId
        val seen = Collections.synchronizedSet(LinkedHashSet<Long>())
        val watching = java.util.concurrent.atomic.AtomicBoolean(true)
        val watcher = Thread {
            while (watching.get()) {
                service.nowPlayingSong?.id?.let { seen.add(it) }
                SystemClock.sleep(10)
            }
        }
        try {
            all.forEach { service.tagRepos.saveTag(it.copy()) }
            instrumentation.runOnMainSync {
                service.switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true)
                queue.setPlayingQueue(listOf(a, b, c).map { it.copy() })
                service.playSong(queue.songs[0])
            }
            // Played for a while, so the player has the file open, as when a person deletes the playing song
            waitForPlaying(service, a.id, minPositionSec = 2)
            watcher.start()

            val task = FileOperationTask(FileRepository(context, service.tagRepos), service.tagRepos)
            val finished = CompletableFuture<Unit>()
            task.deleteFiles(context, listOf(a, b, shared1, shared2), object : FileOperationTask.ProgressCallback {
                override fun onProgress(tag: Track, progress: Int, status: String) = Unit
                override fun onComplete() { finished.complete(Unit) }
            })
            finished.get(30, TimeUnit.SECONDS)
            waitForPlaying(service, c.id)
            SystemClock.sleep(500)
            watching.set(false)
            assertFalse("the deleted next song must never start, saw $seen", seen.contains(b.id))
            assertFalse("the deleted songs leave the queue", queue.containsTrack(a.id) || queue.containsTrack(b.id))
            assertFalse("entries that share a file delete it when both go", files[3].exists())
            assertFalse(files[0].exists() || files[1].exists())

            // A notice for a song still in the library, as another app could send
            ContextCompat.startForegroundService(context, Intent(context, MusicMateServiceImpl::class.java)
                .setAction(PlaybackService.ACTION_SKIP_TO_NEXT).putExtra(PlaybackService.EXTRA_MUSIC_ID, c.id))
            SystemClock.sleep(1500)
            assertTrue("a forged notice must not remove a song", queue.containsTrack(c.id))
            assertEquals("a forged notice must not skip the playing song", c.id, service.nowPlayingSong?.id)
        } finally {
            watching.set(false)
            instrumentation.runOnMainSync {
                service.stopPlaying()
                if (originalQueue.isEmpty()) all.forEach { queue.removeTrackById(it.id) } else queue.setPlayingQueue(originalQueue)
                if (originalPlayer != null) service.switchPlayer(originalPlayer, true)
            }
            all.forEach { service.tagRepos.removeTag(it) }
            context.unbindService(connection)
            directory.deleteRecursively()
        }
    }

    private fun waitForPlaying(service: MusicMateServiceImpl, trackId: Long, minPositionSec: Long = 0) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val state = service.playbackStateFlow.value
            if (service.nowPlayingSong?.id == trackId && state?.currentState == PlaybackState.State.PLAYING
                && state.currentPositionSecond >= minPositionSec) return
            SystemClock.sleep(50)
        }
        error("track $trackId did not start: now ${service.nowPlayingSong?.id}, state ${service.playbackStateFlow.value?.currentState}")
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
