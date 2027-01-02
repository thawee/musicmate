package apincer.android.mmate.service;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.DeviceInfo;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.SimpleBasePlayer;
import androidx.media3.common.util.UnstableApi;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import apincer.music.core.model.Track;
import apincer.music.core.playback.PlaybackState;
import apincer.music.core.playback.spi.PlaybackService;

/**
 * The media session's player while a DLNA renderer is the active target, so the lock screen, Quick Settings,
 * headset buttons, car and volume keys show and control the renderer instead of the stopped local player.
 * It holds no playback of its own: the service reports the renderer through {@link #show}, and every
 * command goes back to the service. With nothing to show it is empty and idle, which hides the session.
 */
@OptIn(markerClass = UnstableApi.class)
final class RendererSessionPlayer extends SimpleBasePlayer {

    /** What the renderer is doing, as last reported; position is measured from {@code atRealtimeMs}. */
    private record Snapshot(@NonNull Track track, PlaybackState.State state, long positionMs, long atRealtimeMs,
                            long durationMs, int volume) {
        boolean isPlaying() {
            return state == PlaybackState.State.PLAYING || state == PlaybackState.State.BUFFERING;
        }

        long positionNow() {
            return state == PlaybackState.State.PLAYING
                    ? positionMs + SystemClock.elapsedRealtime() - atRealtimeMs : positionMs;
        }

        Snapshot with(PlaybackState.State newState, long newPositionMs, int newVolume) {
            return new Snapshot(track, newState, newPositionMs, SystemClock.elapsedRealtime(), durationMs, newVolume);
        }

        /** Same as {@code other} apart from the position moving on as expected. */
        boolean sameAs(Snapshot other) {
            return track.getId() == other.track.getId() && state == other.state && durationMs == other.durationMs
                    && volume == other.volume && Math.abs(positionNow() - other.positionNow()) < 2_000;
        }
    }

    private static final int MAX_VOLUME = 100;
    private static final long RESTART_THRESHOLD_MS = 3_000;

    private final PlaybackService service;
    private final Handler handler;
    @Nullable private Snapshot snapshot;

    RendererSessionPlayer(Looper looper, PlaybackService service) {
        super(looper);
        this.service = service;
        this.handler = new Handler(looper);
    }

    /**
     * Shows the renderer's state, or nothing when {@code state} has no track. {@code volume} is the renderer
     * volume in percent, or negative while it is unknown. Runs on the player's looper.
     */
    void show(@Nullable PlaybackState state, int volume) {
        Snapshot next = null;
        if (state != null && state.currentTrack != null) {
            Track track = state.currentTrack;
            long durationMs = state.durationSecond > 0 ? state.durationSecond * 1000
                    : (long) (track.getAudioDuration() * 1000);
            next = new Snapshot(track, state.currentState, state.currentPositionSecond * 1000,
                    SystemClock.elapsedRealtime(), durationMs, volume);
        }
        Snapshot current = snapshot;
        if (next == null ? current == null : current != null && next.sameAs(current)) return;
        snapshot = next;
        invalidateState();
    }

    @NonNull
    @Override
    protected State getState() {
        Snapshot s = snapshot;
        if (s == null) return new State.Builder().build();

        Track track = s.track();
        MediaItem item = new MediaItem.Builder()
                .setMediaId(String.valueOf(track.getId()))
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(track.getTitle())
                        .setArtist(track.getArtist())
                        .setAlbumTitle(track.getAlbum())
                        .setArtworkUri(TrackArtworkLoader.uriFor(track))
                        .build())
                .build();
        boolean seekable = s.durationMs() > 0;
        Commands.Builder commands = new Commands.Builder().addAll(
                COMMAND_PLAY_PAUSE, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA,
                COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM);
        if (service.getQueueManager() != null
                && service.getQueueManager().getSource() == apincer.music.core.repository.QueueManager.Source.MANUAL) {
            commands.addAll(COMMAND_SET_SHUFFLE_MODE, COMMAND_SET_REPEAT_MODE);
        }
        if (seekable) commands.add(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM);
        boolean volumeKnown = s.volume() >= 0;
        if (volumeKnown) {
            commands.addAll(COMMAND_GET_DEVICE_VOLUME, COMMAND_SET_DEVICE_VOLUME, COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
                    COMMAND_ADJUST_DEVICE_VOLUME, COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS);
        }
        long position = Math.max(0, s.positionNow());
        boolean shuffle = service.getQueueManager() != null && service.getQueueManager().isShuffle();
        int repeat = REPEAT_MODE_OFF;
        if (service.getQueueManager() != null) {
            switch (service.getQueueManager().getRepeatMode()) {
                case ALL -> repeat = REPEAT_MODE_ALL;
                case ONE -> repeat = REPEAT_MODE_ONE;
                default -> repeat = REPEAT_MODE_OFF;
            }
        }
        return new State.Builder()
                .setAvailableCommands(commands.build())
                .setShuffleModeEnabled(shuffle)
                .setRepeatMode(repeat)
                .setPlaylist(ImmutableList.of(new MediaItemData.Builder(track.getId())
                        .setMediaItem(item)
                        .setDurationUs(seekable ? s.durationMs() * 1000 : C.TIME_UNSET)
                        .setIsSeekable(seekable)
                        .build()))
                .setCurrentMediaItemIndex(0)
                .setPlaybackState(s.state() == PlaybackState.State.BUFFERING ? STATE_BUFFERING : STATE_READY)
                .setPlayWhenReady(s.isPlaying(), PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setContentPositionMs(s.state() == PlaybackState.State.PLAYING
                        ? PositionSupplier.getExtrapolating(position, 1f) : PositionSupplier.getConstant(position))
                .setDeviceInfo(new DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(MAX_VOLUME).build())
                .setDeviceVolume(volumeKnown ? Math.min(s.volume(), MAX_VOLUME) : 0)
                .build();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSetPlayWhenReady(boolean playWhenReady) {
        Snapshot s = snapshot;
        if (s != null) {
            // Shown at once, so the button does not flip back until the renderer reports
            snapshot = s.with(playWhenReady ? PlaybackState.State.PLAYING : PlaybackState.State.PAUSED, s.positionNow(), s.volume());
        }
        if (playWhenReady) service.resumePlayer(); else service.pausePlayer();
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSetShuffleModeEnabled(boolean shuffleModeEnabled) {
        handler.post(() -> service.setShuffleMode(shuffleModeEnabled));
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSetRepeatMode(int repeatMode) {
        handler.post(() -> {
            String mode = repeatMode == REPEAT_MODE_ALL ? "ALL" : repeatMode == REPEAT_MODE_ONE ? "ONE" : "OFF";
            service.setRepeatMode(mode);
        });
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSeek(int mediaItemIndex, long positionMs, int seekCommand) {
        Snapshot s = snapshot;
        switch (seekCommand) {
            case COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> handler.post(service::skipToNextInQueue);
            case COMMAND_SEEK_TO_PREVIOUS -> {
                if (s != null && s.positionNow() > RESTART_THRESHOLD_MS) {
                    seekRenderer(s, 0);
                } else {
                    handler.post(service::skipToPrevious);
                }
            }
            case COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> handler.post(service::skipToPrevious);
            default -> {
                if (s != null && positionMs != C.TIME_UNSET) seekRenderer(s, positionMs);
            }
        }
        return Futures.immediateVoidFuture();
    }

    private void seekRenderer(Snapshot s, long positionMs) {
        snapshot = s.with(s.state(), positionMs, s.volume());
        service.seekTo(positionMs);
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSetDeviceVolume(int deviceVolume, int flags) {
        Snapshot s = snapshot;
        if (s != null) snapshot = s.with(s.state(), s.positionNow(), deviceVolume);
        service.setVolume(deviceVolume);
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleIncreaseDeviceVolume(int flags) {
        service.adjustVolume(1);
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleDecreaseDeviceVolume(int flags) {
        service.adjustVolume(-1);
        return Futures.immediateVoidFuture();
    }
}
