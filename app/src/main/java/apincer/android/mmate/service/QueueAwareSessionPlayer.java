package apincer.android.mmate.service;

import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.media3.common.ForwardingSimpleBasePlayer;
import androidx.media3.common.Player;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * Player handed to the MediaLibrarySession (notification, lock screen, headset, Bluetooth).
 * ExoPlayer only holds the playing track and at most one gapless follower, so its own
 * Next/Previous/Shuffle/Repeat cannot follow the MusicMate queue. This wrapper routes them
 * (and paused DLNA-to-local handoff resumes) to the service queue.
 */
final class QueueAwareSessionPlayer extends ForwardingSimpleBasePlayer {

    private final Runnable skipToNext;
    private final Runnable skipToPrevious;
    private final BooleanSupplier isShuffle;
    private final IntSupplier getRepeatMode;
    private final Consumer<Boolean> setShuffle;
    private final IntConsumer setRepeatMode;
    private final BooleanSupplier handlePendingResume;
    private final Handler handler;

    QueueAwareSessionPlayer(Player player, Runnable skipToNext, Runnable skipToPrevious) {
        this(player, skipToNext, skipToPrevious,
                () -> false, () -> REPEAT_MODE_OFF, s -> {}, r -> {}, () -> false);
    }

    QueueAwareSessionPlayer(Player player,
                            Runnable skipToNext,
                            Runnable skipToPrevious,
                            BooleanSupplier isShuffle,
                            IntSupplier getRepeatMode,
                            Consumer<Boolean> setShuffle,
                            IntConsumer setRepeatMode,
                            BooleanSupplier handlePendingResume) {
        super(player);
        this.skipToNext = skipToNext;
        this.skipToPrevious = skipToPrevious;
        this.isShuffle = isShuffle;
        this.getRepeatMode = getRepeatMode;
        this.setShuffle = setShuffle;
        this.setRepeatMode = setRepeatMode;
        this.handlePendingResume = handlePendingResume;
        this.handler = new Handler(player.getApplicationLooper());
    }

    /** Runs a queue skip after the seek call returns, since the skip replaces ExoPlayer's playlist. */
    private ListenableFuture<?> runQueueSkip(Runnable skip) {
        handler.post(skip);
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected State getState() {
        State state = super.getState();
        return state.buildUpon()
                .setShuffleModeEnabled(isShuffle.getAsBoolean())
                .setRepeatMode(getRepeatMode.getAsInt())
                .setAvailableCommands(state.availableCommands.buildUpon()
                        .addAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                                COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                                COMMAND_SET_SHUFFLE_MODE, COMMAND_SET_REPEAT_MODE)
                        .build())
                .build();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSetPlayWhenReady(boolean playWhenReady) {
        if (playWhenReady && handlePendingResume.getAsBoolean()) {
            return Futures.immediateVoidFuture();
        }
        return super.handleSetPlayWhenReady(playWhenReady);
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSetShuffleModeEnabled(boolean shuffleModeEnabled) {
        handler.post(() -> setShuffle.accept(shuffleModeEnabled));
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSetRepeatMode(int repeatMode) {
        handler.post(() -> setRepeatMode.accept(repeatMode));
        return Futures.immediateVoidFuture();
    }

    @NonNull
    @Override
    protected ListenableFuture<?> handleSeek(int mediaItemIndex, long positionMs, int seekCommand) {
        switch (seekCommand) {
            case COMMAND_SEEK_TO_NEXT:
            case COMMAND_SEEK_TO_NEXT_MEDIA_ITEM:
                return runQueueSkip(skipToNext);
            case COMMAND_SEEK_TO_PREVIOUS:
                // Standard behaviour: past the threshold, Previous restarts the current track
                if (getPlayer().getCurrentPosition() > getPlayer().getMaxSeekToPreviousPosition()) {
                    return super.handleSeek(getPlayer().getCurrentMediaItemIndex(), 0,
                            COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM);
                }
                return runQueueSkip(skipToPrevious);
            case COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM:
                return runQueueSkip(skipToPrevious);
            default:
                return super.handleSeek(mediaItemIndex, positionMs, seekCommand);
        }
    }
}
