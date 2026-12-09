package apincer.android.mmate.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import apincer.music.core.server.spi.MediaServerHub.ServerStatus;

/** While the user wants the media server, MediaServerForegroundService keeps the app's network open. */
public class ServerForegroundTest {

    @Test
    public void wantedServerKeepsTheForegroundThroughNetworkLoss() {
        assertTrue(MusicMateServiceImpl.keepServerForeground(true, ServerStatus.STARTING));
        assertTrue(MusicMateServiceImpl.keepServerForeground(true, ServerStatus.RUNNING));
        assertTrue(MusicMateServiceImpl.keepServerForeground(true, ServerStatus.CAST));
        // The hub stops on network loss and starts again when it returns
        assertTrue(MusicMateServiceImpl.keepServerForeground(true, ServerStatus.STOPPED));
    }

    @Test
    public void failedOrStoppedServerLeavesTheForeground() {
        assertFalse(MusicMateServiceImpl.keepServerForeground(true, ServerStatus.ERROR));
        assertFalse(MusicMateServiceImpl.keepServerForeground(false, ServerStatus.RUNNING));
        assertFalse(MusicMateServiceImpl.keepServerForeground(false, ServerStatus.STOPPED));
        assertFalse(MusicMateServiceImpl.keepServerForeground(false, null));
    }
}
