package apincer.music.core.http;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

/** RFC 6455 opening handshake: computes Sec-WebSocket-Accept for an Upgrade request. */
final class WebSocketHandshake {
    private static final String WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final String[] LOCAL_SUFFIXES =
            {".local", ".lan", ".home", ".internal", ".localdomain", ".home.arpa"};
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");

    static NioHttpServer.HttpResponse createHandshakeResponse(NioHttpServer.HttpRequest request) throws NoSuchAlgorithmException {
        if (!isAllowed(request.getHeader("host", null), request.getHeader("origin", null))) {
            return new NioHttpServer.HttpResponse().setStatus(403, "Forbidden");
        }
        String clientKey = request.getHeader("sec-websocket-key", null);
        if (clientKey == null) {
            return new NioHttpServer.HttpResponse().setStatus(NioHttpServer.HTTP_BAD_REQUEST, "Bad Request").setBody("Missing Sec-WebSocket-Key header".getBytes());
        }
        String acceptKey = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest((clientKey + WEBSOCKET_GUID).getBytes(StandardCharsets.UTF_8))
        );
        return new NioHttpServer.HttpResponse()
                .setStatus(NioHttpServer.HTTP_SWITCHING_PROTOCOLS, "Switching Protocols")
                .addHeader("Upgrade", "websocket")
                .addHeader("Connection", "Upgrade")
                .addHeader("Sec-WebSocket-Accept", acceptKey);
    }

    /**
     * Blocks cross-site WebSocket hijacking and DNS rebinding: a browser page may connect only when it
     * was served from the host it connects to, and that host must be an address or a local name, never
     * a public domain an attacker could point at the phone. Clients without an Origin header are not browsers.
     */
    static boolean isAllowed(String host, String origin) {
        String hostName = hostName(host);
        if (hostName == null || !isLocalName(hostName)) return false;
        if (origin == null || origin.isEmpty()) return true;
        int scheme = origin.indexOf("://");
        if (scheme < 0) return false;
        String originHost = hostName(origin.substring(scheme + 3));
        return hostName.equals(originHost);
    }

    /** The host part of "host[:port]" or "[v6][:port]", lower-cased, or null when malformed. */
    private static String hostName(String authority) {
        if (authority == null) return null;
        String a = authority.trim().toLowerCase(Locale.ROOT);
        int slash = a.indexOf('/');
        if (slash >= 0) a = a.substring(0, slash);
        if (a.startsWith("[")) {
            int end = a.indexOf(']');
            return end > 1 ? a.substring(0, end + 1) : null;
        }
        int colon = a.indexOf(':');
        String name = colon >= 0 ? a.substring(0, colon) : a;
        return name.isEmpty() ? null : name;
    }

    /** Addresses, dot-free names and home-network suffixes; a rebinding attack needs a public domain. */
    private static boolean isLocalName(String name) {
        if (name.startsWith("[") || IPV4.matcher(name).matches() || name.indexOf('.') < 0) return true;
        for (String suffix : LOCAL_SUFFIXES) {
            if (name.endsWith(suffix)) return true;
        }
        return false;
    }
}
