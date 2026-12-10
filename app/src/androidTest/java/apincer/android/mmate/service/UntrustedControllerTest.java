package apincer.android.mmate.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.Player;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Another app's media controller can drive playback but cannot load its own URIs into the player. */
@RunWith(AndroidJUnit4.class)
public class UntrustedControllerTest {
    private static final Player.Commands ALL = new Player.Commands.Builder().addAllCommands().build();

    @Test
    public void cannotLoadMediaItems() {
        Player.Commands commands = MusicMateServiceImpl.withoutMediaItemLoading(ALL);
        assertFalse(commands.contains(Player.COMMAND_SET_MEDIA_ITEM));
        assertFalse(commands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS));
    }

    @Test
    public void keepsTransportControls() {
        Player.Commands commands = MusicMateServiceImpl.withoutMediaItemLoading(ALL);
        assertTrue(commands.contains(Player.COMMAND_PLAY_PAUSE));
        assertTrue(commands.contains(Player.COMMAND_SEEK_TO_NEXT));
        assertTrue(commands.contains(Player.COMMAND_SEEK_TO_PREVIOUS));
        assertTrue(commands.contains(Player.COMMAND_GET_CURRENT_MEDIA_ITEM));
    }
}
