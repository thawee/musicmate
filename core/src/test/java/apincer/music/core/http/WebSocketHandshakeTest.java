package apincer.music.core.http;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WebSocketHandshakeTest {

    @Test
    public void webUiServedFromThePhoneConnects() {
        assertTrue(WebSocketHandshake.isAllowed("192.168.1.39:9000", "http://192.168.1.39:9000"));
        assertTrue(WebSocketHandshake.isAllowed("[fe80::1]:9000", "http://[fe80::1]:9000"));
        assertTrue(WebSocketHandshake.isAllowed("localhost:9000", "http://localhost:9000"));
        assertTrue(WebSocketHandshake.isAllowed("pixel.lan:9000", "http://pixel.lan:9000"));
        assertTrue(WebSocketHandshake.isAllowed("pixel:9000", "http://pixel:9000"));
    }

    @Test
    public void nonBrowserClientWithoutOriginConnects() {
        assertTrue(WebSocketHandshake.isAllowed("192.168.1.39:9000", null));
    }

    @Test
    public void pageFromAnotherSiteIsRejected() {
        assertFalse(WebSocketHandshake.isAllowed("192.168.1.39:9000", "http://attacker.example"));
        assertFalse(WebSocketHandshake.isAllowed("192.168.1.39:9000", "http://192.168.1.50:8080"));
        assertFalse(WebSocketHandshake.isAllowed("192.168.1.39:9000", "null"));
    }

    @Test
    public void dnsRebindingHostIsRejected() {
        assertFalse(WebSocketHandshake.isAllowed("attacker.example:9000", "http://attacker.example:9000"));
        assertFalse(WebSocketHandshake.isAllowed("attacker.example:9000", null));
        assertFalse(WebSocketHandshake.isAllowed(null, null));
    }
}
