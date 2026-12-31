package apincer.music.core.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NetworkUtilsTest {

    @Test
    public void hotspotsUnderAnyNameCountAsLocalNetworks() {
        for (String name : new String[] {"wlan0", "wlan1", "wslan0", "ap0", "swlan0", "ap_br_wlan2", "softap0", "br0",
                "wifi_br0", "eth0", "usb0", "rndis0", "bt-pan"}) {
            assertTrue(name, NetworkUtils.isLocalNetworkName(name));
        }
    }

    @Test
    public void mobileDataAndVpnAreNotLocalNetworks() {
        for (String name : new String[] {"rmnet_data0", "r_rmnet_data0", "v4-rmnet_data0", "ccmni1", "v4-ccmni1", "pdp0",
                "tun0", "tap0", "wg0", "p2p0", "dummy0", "ipsec1", "myvpn0"}) {
            assertFalse(name, NetworkUtils.isLocalNetworkName(name));
        }
        assertFalse(NetworkUtils.isLocalNetworkName(null));
    }

    @Test
    public void extractIpAddress_handlesVariousFormats() {
        assertEquals("192.168.1.50", NetworkUtils.extractIpAddress("http://192.168.1.50:8080/desc.xml"));
        assertEquals("192.168.1.50", NetworkUtils.extractIpAddress("/192.168.1.50:8080"));
        assertEquals("192.168.1.50", NetworkUtils.extractIpAddress("192.168.1.50:8080"));
        assertEquals("192.168.1.50", NetworkUtils.extractIpAddress("192.168.1.50 (Hi-Res Lossless)"));
        assertEquals("", NetworkUtils.extractIpAddress(""));
        assertEquals("", NetworkUtils.extractIpAddress(null));
    }
}
