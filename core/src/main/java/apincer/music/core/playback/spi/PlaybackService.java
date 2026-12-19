package apincer.music.core.playback.spi;

import java.util.List;
import java.util.Optional;

import apincer.music.core.model.Track;
import apincer.music.core.playback.PlaybackState;
import java.util.function.Consumer;

public interface PlaybackService {
    // Define custom action strings for the Intent
   // String ACTION_PLAY = "apincer.android.mmate.playback.ACTION_PLAY";
    String ACTION_SKIP_TO_NEXT = "apincer.android.mmate.playback.ACTION_SKIP_TO_NEXT";
    String ACTION_PLAY_NEXT = "apincer.android.mmate.playback.ACTION_PLAY_NEXT";
    /** A track's file moved; EXTRA_MUSIC_ID names it, and the service reads the new path from the library. */
    String ACTION_TRACK_MOVED = "apincer.android.mmate.playback.ACTION_TRACK_MOVED";
   // String ACTION_SET_DLNA_PLAYER = "apincer.android.mmate.playback.ACTION_SET_DLNA_PLAYER";
    String EXTRA_MUSIC_ID = "EXTRA_MUSIC_ID";
    /** With ACTION_SKIP_TO_NEXT: the ids of tracks that were deleted together. */
    String EXTRA_MUSIC_IDS = "EXTRA_MUSIC_IDS";


    void skipToPrevious();

    void stopPlaying();

    void setShuffleMode(boolean enabled);

    void setRepeatMode(String mode);

    void switchPlayer(PlaybackTarget newTarget, boolean controlled);

    void switchPlayer(String targetId, boolean controlled);

    void playSong(Track song);

    /** Plays [song] from where it last paused, or from the top. */
    default void continueSong(Track song) {
        playSong(song);
    }
    void pausePlayer();
    default void resumePlayer() {}
    void seekTo(long positionMs);
    void setVolume(int volumePercent);
    void adjustVolume(int direction);
    /** The driven renderer's volume 0-100 as it changes, or -1 when the current target has none. */
    default AutoCloseable subscribeRendererVolume(Consumer<Integer> consumer, Consumer<Throwable> onErrorConsumer) {
        consumer.accept(-1);
        return () -> {};
    }
    void setSleepTimer(long minutes, boolean endOfTrack);
    long getSleepTimerRemainingMs();
    /** The minutes chosen for the running countdown, or 0 when none is running. */
    default long getSleepTimerMinutes() { return 0; }

   void skipToNextInQueue();

   void setNextSongInQueue();

    void onPlaybackStateChanged(PlaybackState state);

    void onPlaybackStateElapsedTime(long elapsedTimeMS);

    AutoCloseable subscribePlaybackState(Consumer<PlaybackState> consumer, Consumer<Throwable> onErrorConsumer);

    AutoCloseable subscribeNowPlayingSong(
            Consumer<Optional<Track>> onNextConsumer,
            Consumer<Throwable> onErrorConsumer
    );

    AutoCloseable subscribePlaybackTarget(
            Consumer<Optional<PlaybackTarget>> consumer,
            Consumer<Throwable> onErrorConsumer);

    List<PlaybackTarget> getPlaybackTargets();

    void addLocalPlaybackTarget(PlaybackTarget playbackTarget, boolean purgeExisting);

    Track getNowPlayingSong();

    PlaybackTarget getPlayer();

    /** The player that another controller drives while MusicMate only follows its stream, or null when this phone's play commands reach the player. */
    default PlaybackTarget getFollowedStream() {
        return null;
    }

    apincer.music.core.repository.QueueManager getQueueManager();

    void onMediaTrackChanged(Track tag);

    void onAccessMediaTrack(Track tag);

    /**
     * A client (TV, browser, renderer) is streaming {@code tag} from MusicMate's server. The
     * service decides whether that stream becomes the current target (it never interrupts music
     * that is playing) and only then follows it in Now Playing.
     */
    default void onStreamAccess(apincer.music.core.playback.spi.PlaybackTarget client, Track tag) {
        switchPlayer(client, false);
        onAccessMediaTrack(tag);
    }

    void onTrackDeleted(Track tag);

    void onTrackDeleted(long trackId);

    /** Trigger an immediate UPnP M-SEARCH to rediscover all DLNA/UPnP renderers on the network. */
    void refreshPlayerDiscovery();
}
