package apincer.music.core.utils;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresPermission;

/**
 * Tells its listener, on the main thread, when the interfaces the media server can use change:
 * Wi-Fi, Ethernet, tethering, or this phone's own hotspot.
 * <p>
 * Android does not report the hotspot as a network, and its broadcast can arrive before the hotspot
 * has an address. So every event only prompts a look at the interfaces, repeated for a few seconds.
 */
public final class ServerNetworkWatcher {
    private static final long[] LOOK_AFTER_MS = {0, 1_000, 3_000, 8_000};

    private final Context context;
    private final Runnable onChanged;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable look = this::look;
    private String last;
    private boolean started;

    private final BroadcastReceiver hotspotReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            lookSoon();
        }
    };

    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onLinkPropertiesChanged(@NonNull Network network, @NonNull LinkProperties properties) {
            lookSoon();
        }

        @Override
        public void onLost(@NonNull Network network) {
            lookSoon();
        }
    };

    public ServerNetworkWatcher(@NonNull Context context, @NonNull Runnable onChanged) {
        this.context = context.getApplicationContext();
        this.onChanged = onChanged;
    }

    /** Starts from the interfaces as they are now; only later changes are reported. */
    @RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
    public synchronized void start() {
        if (started) return;
        started = true;
        last = NetworkUtils.getServerInterfaceSignature();
        IntentFilter filter = new IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED");
        filter.addAction("android.net.conn.TETHER_STATE_CHANGED");
        // Only the system sends these
        context.registerReceiver(hotspotReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        context.getSystemService(ConnectivityManager.class).registerNetworkCallback(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build(), networkCallback);
    }

    public synchronized void stop() {
        if (!started) return;
        started = false;
        context.unregisterReceiver(hotspotReceiver);
        context.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
        main.removeCallbacks(look);
    }

    private synchronized void lookSoon() {
        if (!started) return;
        main.removeCallbacks(look);
        for (long delay : LOOK_AFTER_MS) main.postDelayed(look, delay);
    }

    private void look() {
        synchronized (this) {
            if (!started) return;
            String now = NetworkUtils.getServerInterfaceSignature();
            if (now.equals(last)) return;
            last = now;
        }
        onChanged.run();
    }
}
