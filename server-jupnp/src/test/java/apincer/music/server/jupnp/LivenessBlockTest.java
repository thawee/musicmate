package apincer.music.server.jupnp;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;

/** A player must not be blamed when Android itself refused the phone's socket. */
public class LivenessBlockTest {

    @Test
    public void backgroundNetworkBlockIsThePhones() {
        // Android 16 blocks a background app's network: connect and sendto fail with EPERM
        IOException connect = new ConnectException("failed to connect to /192.168.1.42 (port 49152) from /:: (port 0) after 2000ms: connect failed: EPERM (Operation not permitted)");
        assertTrue(MediaServerHubImpl.blockedByPhone(connect));
        IOException wrapped = new IOException("sendto failed: EPERM (Operation not permitted)",
                new Exception("sendto failed: EPERM (Operation not permitted)"));
        assertTrue(MediaServerHubImpl.blockedByPhone(new IOException("send", wrapped)));
        assertTrue(MediaServerHubImpl.blockedByPhone(new ConnectException("connect failed: EACCES (Permission denied)")));
    }

    @Test
    public void silentOrRefusingPlayerIsThePlayers() {
        assertFalse(MediaServerHubImpl.blockedByPhone(new SocketTimeoutException("failed to connect to /192.168.1.42 (port 49152) after 2000ms")));
        assertFalse(MediaServerHubImpl.blockedByPhone(new ConnectException("failed to connect to /192.168.1.42 (port 49152): connect failed: ECONNREFUSED (Connection refused)")));
        assertFalse(MediaServerHubImpl.blockedByPhone(new ConnectException("failed to connect to /192.168.1.42 (port 49152): connect failed: EHOSTUNREACH (No route to host)")));
        assertFalse(MediaServerHubImpl.blockedByPhone(new IOException((String) null)));
    }
}
