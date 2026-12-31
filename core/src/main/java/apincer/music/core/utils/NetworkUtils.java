package apincer.music.core.utils;

import android.Manifest;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresPermission;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class NetworkUtils {
    private static final String TAG = "NetworkUtils";
    // This pattern should be defined in your class
    public static final Pattern IPV4_PATTERN = Pattern.compile(
            "^(" + "([0-9]|[1-9][0-9]|1[0-9]{2}|2[0-4][0-9]|25[0-5])\\." +
                    "([0-9]|[1-9][0-9]|1[0-9]{2}|2[0-4][0-9]|25[0-5])\\." +
                    "([0-9]|[1-9][0-9]|1[0-9]{2}|2[0-4][0-9]|25[0-5])\\." +
                    "([0-9]|[1-9][0-9]|1[0-9]{2}|2[0-4][0-9]|25[0-5])" + ")$");

    private static final String NO_ADDRESS = "0.0.0.0";

    /** An interface the media server can serve on, with its IPv4 address. */
    private record ServerAddress(String interfaceName, String ip) { }

    /**
     * Single entry-point for the media server to decide if it can run: some interface on a local
     * network (Wi-Fi, this phone's hotspot, Ethernet or tethering) has an IPv4 address.
     */
    public static boolean isServerNetworkAvailable() {
        return !serverAddresses().isEmpty();
    }

    /**
     * The one rule for which interfaces the server uses. The start check, the address in URLs and the
     * UPnP binding all follow it, so the server cannot report a network that it does not bind.
     * <p>
     * Hotspot interface names differ per phone (ap0, swlan0, wlan1, softap0, br0...), so the rule
     * leaves out what is known not to be a local network instead of listing hotspot names.
     */
    public static boolean isServerInterface(NetworkInterface ni) {
        try {
            return ni.isUp() && !ni.isLoopback() && !ni.isPointToPoint() && ni.supportsMulticast()
                    && isLocalNetworkName(ni.getName());
        } catch (SocketException e) {
            return false; // the interface went away while it was read
        }
    }

    /** False for cellular, VPN and other virtual interfaces. */
    static boolean isLocalNetworkName(String name) {
        return name != null && !isCellularName(name) && !isVirtualOrVpnName(name);
    }

    @NonNull
    private static List<ServerAddress> serverAddresses() {
        List<ServerAddress> found = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!isServerInterface(ni)) continue;
                for (InetAddress address : Collections.list(ni.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        found.add(new ServerAddress(ni.getName(), address.getHostAddress()));
                    }
                }
            }
        } catch (SocketException ex) {
            Log.e(TAG, "Error retrieving network interfaces", ex);
        }
        // Usual Wi-Fi, hotspot and Ethernet names first; the sort keeps the system order otherwise
        found.sort(Comparator.comparing(a -> !isUsualLanName(a.interfaceName())));
        return found;
    }

    private static boolean isUsualLanName(String name) {
        return name.startsWith("wlan") || name.startsWith("wslan") || name.startsWith("ap")
                || name.startsWith("swlan") || name.startsWith("eth") || name.startsWith("usb");
    }

    /**
     * The IPv4 address other devices on the local network reach this phone at, or "0.0.0.0" when
     * there is no local network. Mobile data and VPN addresses are never returned.
     */
    @NonNull
    public static String getIpAddress() {
        List<ServerAddress> addresses = serverAddresses();
        return addresses.isEmpty() ? NO_ADDRESS : addresses.get(0).ip();
    }

    /**
     * The usable server interfaces and their IPv4 addresses, sorted, e.g.
     * "swlan0=10.221.118.194,wlan0=192.168.1.51"; empty without a local network. The UPnP stack binds
     * these once at startup, so a change (a hotspot coming up next to Wi-Fi) needs a restart even when
     * the primary IP is unchanged.
     */
    @NonNull
    public static String getServerInterfaceSignature() {
        return serverAddresses().stream().map(a -> a.interfaceName() + "=" + a.ip()).sorted()
                .collect(Collectors.joining(","));
    }

    /**
     * True when the server's address belongs to this phone's own hotspot or tethering: Android lists
     * every network the phone joined, and an interface it shares out is not one of them.
     */
    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    public static boolean isServingOwnHotspot(@NonNull Context context) {
        List<ServerAddress> addresses = serverAddresses();
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (addresses.isEmpty() || manager == null) return false;
        String name = addresses.get(0).interfaceName();
        for (Network network : manager.getAllNetworks()) {
            LinkProperties link = manager.getLinkProperties(network);
            if (link != null && name.equals(link.getInterfaceName())) return false;
        }
        return true;
    }

    private static boolean isCellularName(String name) {
        String lower = name.toLowerCase(Locale.US);
        return lower.contains("rmnet") // also r_rmnet_data0 and rev_rmnet0
                || lower.startsWith("ccmni")
                || lower.startsWith("pdp")
                || lower.startsWith("wwan")
                || lower.startsWith("sipc")
                || lower.startsWith("spipe")
                || lower.startsWith("lte")
                || lower.startsWith("ppp");
    }

    private static boolean isVirtualOrVpnName(String name) {
        String lower = name.toLowerCase(Locale.US);
        return lower.startsWith("tun")
                || lower.startsWith("tap")
                || lower.startsWith("wg")
                || lower.startsWith("p2p")
                || lower.startsWith("dummy")
                || lower.startsWith("v4-") // IPv4 over an IPv6-only network (464XLAT)
                || lower.contains("vpn")
                || lower.startsWith("ipsec");
    }

    /**
     * Extracts a clean IPv4 address from a target location/IP string.
     * Strips scheme, leading slashes, ports, paths, and capability descriptions.
     */
    public static String extractIpAddress(String location) {
        if (location == null || location.isEmpty()) {
            return "";
        }
        String clean = location.trim();
        // Remove leading slashes if present e.g. "/192.168.1.50:53210" -> "192.168.1.50:53210"
        while (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        // Remove scheme if present
        int schemeIdx = clean.indexOf("://");
        if (schemeIdx >= 0) {
            clean = clean.substring(schemeIdx + 3);
        }
        // Remove space-separated descriptions
        int spaceIdx = clean.indexOf(' ');
        if (spaceIdx >= 0) {
            clean = clean.substring(0, spaceIdx);
        }
        // Remove path if present
        int slashIdx = clean.indexOf('/');
        if (slashIdx >= 0) {
            clean = clean.substring(0, slashIdx);
        }
        // Remove port if present (e.g. "192.168.1.50:8080" -> "192.168.1.50")
        int colonIdx = clean.indexOf(':');
        if (colonIdx >= 0) {
            clean = clean.substring(0, colonIdx);
        }

        // Validate IPv4 format
        if (IPV4_PATTERN.matcher(clean).matches()) {
            return clean;
        }

        return "";
    }
}
