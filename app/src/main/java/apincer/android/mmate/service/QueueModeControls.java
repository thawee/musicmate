package apincer.android.mmate.service;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.CommandButton;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;

import com.google.common.collect.ImmutableList;

import apincer.android.mmate.R;
import apincer.music.core.repository.QueueManager;
import apincer.music.core.repository.QueueManager.RepeatMode;

/** Shuffle and Repeat buttons on the media notification, lock screen and car. */
@OptIn(markerClass = UnstableApi.class)
final class QueueModeControls {

    static final SessionCommand TOGGLE_SHUFFLE =
            new SessionCommand("apincer.android.mmate.session.TOGGLE_SHUFFLE", Bundle.EMPTY);
    static final SessionCommand CYCLE_REPEAT =
            new SessionCommand("apincer.android.mmate.session.CYCLE_REPEAT", Bundle.EMPTY);

    private QueueModeControls() {}

    static SessionCommands withQueueModes(SessionCommands commands) {
        return commands.buildUpon().add(TOGGLE_SHUFFLE).add(CYCLE_REPEAT).build();
    }

    /** Smart sources force Shuffle and Repeat off, so they get no buttons that would do nothing. */
    static ImmutableList<CommandButton> buttons(Context context, QueueManager.Source source, boolean shuffle, RepeatMode repeat) {
        if (source != QueueManager.Source.MANUAL) return ImmutableList.of();
        return ImmutableList.of(
                new CommandButton.Builder(shuffle ? CommandButton.ICON_SHUFFLE_ON : CommandButton.ICON_SHUFFLE_OFF)
                        .setDisplayName(context.getString(shuffle ? R.string.session_shuffle_on : R.string.session_shuffle_off))
                        .setSessionCommand(TOGGLE_SHUFFLE)
                        .build(),
                new CommandButton.Builder(repeatIcon(repeat))
                        .setDisplayName(context.getString(repeatName(repeat)))
                        .setSessionCommand(CYCLE_REPEAT)
                        .build());
    }

    static RepeatMode next(RepeatMode mode) {
        return switch (mode) {
            case OFF -> RepeatMode.ALL;
            case ALL -> RepeatMode.ONE;
            case ONE -> RepeatMode.OFF;
        };
    }

    private static int repeatIcon(RepeatMode mode) {
        return switch (mode) {
            case OFF -> CommandButton.ICON_REPEAT_OFF;
            case ALL -> CommandButton.ICON_REPEAT_ALL;
            case ONE -> CommandButton.ICON_REPEAT_ONE;
        };
    }

    private static int repeatName(RepeatMode mode) {
        return switch (mode) {
            case OFF -> R.string.session_repeat_off;
            case ALL -> R.string.session_repeat_all;
            case ONE -> R.string.session_repeat_one;
        };
    }
}
