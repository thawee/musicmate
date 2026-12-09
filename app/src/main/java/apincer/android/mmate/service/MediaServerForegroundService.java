package apincer.android.mmate.service;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import apincer.android.mmate.R;
import apincer.android.mmate.ui.MainActivity;
import apincer.music.core.Constants;

/**
 * Keeps MusicMate in the foreground while the media server runs, so Android does not block the
 * app's network while the phone sleeps and TVs, streamers and players can still reach the server.
 * The playback service cannot do it: Android 16+ takes it out of the foreground 10 minutes after
 * its media session stops playing. This service has its own non-media notification and the
 * connectedDevice type only, which that rule does not touch. The server itself lives in
 * {@link MusicMateServiceImpl}; this service only holds the process in the foreground.
 */
public class MediaServerForegroundService extends Service {
    private static final String TAG = "MediaServerForeground";
    static final int NOTIFICATION_ID = 2;

    /** Starts or stops the service; returns whether it now runs. */
    static boolean sync(Context context, boolean keep) {
        Intent intent = new Intent(context, MediaServerForegroundService.class);
        if (!keep) {
            context.stopService(intent);
            return false;
        }
        try {
            ContextCompat.startForegroundService(context, intent);
            return true;
        } catch (Exception e) {
            // Android refuses a foreground start from the background; the server then sleeps with the phone
            Log.w(TAG, "Cannot keep the media server in the foreground", e);
            return false;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (Exception e) {
            Log.w(TAG, "Cannot enter the foreground", e);
            stopSelf();
        }
        // After process death the server is gone, so nothing to keep
        return START_NOT_STICKY;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, MusicMateServiceImpl.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_default)
                .setContentTitle(Constants.getPresentationName())
                .setContentText(getString(R.string.notification_media_server_running))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
