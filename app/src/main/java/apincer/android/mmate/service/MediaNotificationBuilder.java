package apincer.android.mmate.service;

import static apincer.android.mmate.service.MusicMateServiceImpl.CHANNEL_ID;
import static apincer.android.mmate.service.MusicMateServiceImpl.SERVER_STATUS_OFFLINE;
import static apincer.android.mmate.service.MusicMateServiceImpl.SERVER_STATUS_ONLINE_PREFIX;
import static apincer.android.mmate.service.MusicMateServiceImpl.SERVICE_ID;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.media.app.NotificationCompat.MediaStyle;
import androidx.palette.graphics.Palette;

import com.google.android.material.color.MaterialColors;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;

import apincer.android.mmate.R;
import apincer.android.mmate.coil3.CoverartFetcher;
import apincer.android.mmate.ui.MainActivity;
import apincer.android.mmate.utils.BitmapHelper;
import apincer.music.core.Constants;
import apincer.music.core.model.Track;
import apincer.music.core.playback.spi.PlaybackTarget;
import apincer.music.core.server.spi.MediaServerHub;
import coil3.BitmapImage;
import coil3.Image;
import coil3.SingletonImageLoader;
import coil3.request.ImageRequest;
import coil3.size.Scale;
import coil3.target.Target;

/**
 * The notification whenever the media session has nothing loaded: server status, a connected player with no
 * track, a monitored stream, or a player MusicMate does not drive. Media3 posts it for local playback and a
 * driven DLNA renderer.
 * Covers and colours load asynchronously, so each update carries a generation and only the latest
 * one may post.
 */
public class MediaNotificationBuilder {

    private static final AtomicLong GENERATION = new AtomicLong();

    /** Drops notifications still loading, for when Media3 takes the notification over or the service ends. */
    public static void cancelPending() {
        GENERATION.incrementAndGet();
    }

    public static void updateNotification(
            @NonNull Context context,
            @Nullable Track track,
            @Nullable PlaybackTarget player,
            MediaServerHub.ServerStatus status,
            boolean isPlaying,
            boolean transportEnabled) {
        long generation = GENERATION.incrementAndGet();
        if (player == null) {
            showServerStatusNotification(context, generation, status);
        } else if (track == null) {
            showPlayerNotification(context, generation, player, status);
        } else {
            showPlaybackNotification(context, generation, track, player, isPlaying, transportEnabled);
        }
    }

    private static PendingIntent createContentIntent(Context context) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent createPendingIntent(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, MusicMateServiceImpl.class);
        intent.setAction(action);
        return PendingIntent.getService(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void showPlaybackNotification(Context context, long generation, Track track, PlaybackTarget player,
                                                 boolean isPlaying, boolean transportEnabled) {
        Target target = new Target() {
            @Override
            public void onSuccess(@NonNull Image result) {
                Bitmap bitmap = result instanceof BitmapImage bitmapImage ? bitmapImage.getBitmap() : null;
                showPlaybackNotification(context, generation, player, bitmap != null ? bitmap : loadDefaultAlbumArt(context), track, isPlaying, transportEnabled);
            }

            @Override
            public void onError(@Nullable Image errorDrawable) {
                showPlaybackNotification(context, generation, player, loadDefaultAlbumArt(context), track, isPlaying, transportEnabled);
            }
        };

        ImageRequest request = CoverartFetcher.builder(context, track)
                .data(track)
                .scale(Scale.FIT)
                .size(640, 320)
                .target(target)
                .build();
        SingletonImageLoader.get(context).enqueue(request);
    }

    private static void showPlaybackNotification(Context context, long generation, PlaybackTarget player,
                                                 @Nullable Bitmap albumArt, Track track, boolean isPlaying,
                                                 boolean transportEnabled) {
        if (generation != GENERATION.get()) return;
        int surface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.DKGRAY);
        Bitmap art = BitmapHelper.ensureSoftwareBitmap(albumArt);
        if (art == null) {
            notify(context, generation, buildPlaybackNotification(context, player, null, track, isPlaying, transportEnabled, surface));
            return;
        }
        Palette.from(art).generate(palette -> {
            int dominant = palette != null ? palette.getDominantColor(surface) : surface;
            int color = withAlpha(blendColors(dominant, surface, 0.6f), 0.85f);
            notify(context, generation, buildPlaybackNotification(context, player, art, track, isPlaying, transportEnabled, color));
        });
    }

    private static Notification buildPlaybackNotification(Context context, PlaybackTarget player, @Nullable Bitmap art,
                                                          Track track, boolean isPlaying, boolean transportEnabled, int color) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setSmallIcon(R.drawable.ic_notification_default)
                .setTicker(track.getTitle())
                .setContentTitle(track.getTitle())
                .setContentText(track.getArtist())
                .setLargeIcon(art)
                .setSubText("with " + player.getDisplayName())
                .setColor(color)
                .setColorized(true)
                .setContentIntent(createContentIntent(context));
        // A stream another controller drives ignores every transport command, so it gets no buttons
        if (!transportEnabled) return builder.setStyle(new MediaStyle()).build();
        PendingIntent prevIntent = createPendingIntent(context, MusicMateServiceImpl.ACTION_SKIP_PREVIOUS, 1);
        PendingIntent toggleIntent = createPendingIntent(context, MusicMateServiceImpl.ACTION_TOGGLE_PLAYBACK, 2);
        PendingIntent nextIntent = createPendingIntent(context, MusicMateServiceImpl.ACTION_SKIP_NEXT, 3);
        return builder
                .addAction(R.drawable.ic_previous, "Previous", prevIntent)
                .addAction(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow, isPlaying ? "Pause" : "Play", toggleIntent)
                .addAction(R.drawable.ic_next, "Next", nextIntent)
                .setStyle(new MediaStyle().setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    @Nullable
    private static Bitmap loadDefaultAlbumArt(Context context) {
        try (InputStream inputStream = context.getAssets().open("Covers/no_cover.png")) {
            return BitmapFactory.decodeStream(inputStream);
        } catch (IOException e) {
            Log.e("MusicMateService", "Failed to load default album art from assets", e);
            return null;
        }
    }

    private static void showPlayerNotification(
            Context context,
            long generation,
            @NonNull PlaybackTarget player,
            @Nullable MediaServerHub.ServerStatus status) {
        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_default)
                .setContentTitle(Constants.getPresentationName())
                .setContentText("Connected with " + player.getDisplayName())
                .setSubText(serverStatusText(status))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(createContentIntent(context))
                .setOnlyAlertOnce(true)
                .build();
        notify(context, generation, notification);
    }

    private static void showServerStatusNotification(
            Context context,
            long generation,
            @Nullable MediaServerHub.ServerStatus status) {
        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_default)
                .setContentTitle(Constants.getPresentationName())
                .setSubText(serverStatusText(status))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(createContentIntent(context))
                .setOnlyAlertOnce(true)
                .build();
        notify(context, generation, notification);
    }

    private static String serverStatusText(@Nullable MediaServerHub.ServerStatus status) {
        return status != null && status.isOnline() ? SERVER_STATUS_ONLINE_PREFIX : SERVER_STATUS_OFFLINE;
    }

    private static void notify(Context context, long generation, Notification notification) {
        if (generation != GENERATION.get()) return;
        NotificationManager nm = ContextCompat.getSystemService(context, NotificationManager.class);
        if (nm != null) {
            nm.notify(SERVICE_ID, notification);
        }
    }

    private static int withAlpha(int color, float alphaFraction) {
        int alpha = Math.round(255 * alphaFraction);
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static int blendColors(int color1, int color2, float ratio) {
        final float inverseRation = 1f - ratio;
        float r = Color.red(color1) * ratio + Color.red(color2) * inverseRation;
        float g = Color.green(color1) * ratio + Color.green(color2) * inverseRation;
        float b = Color.blue(color1) * ratio + Color.blue(color2) * inverseRation;
        return Color.rgb((int) r, (int) g, (int) b);
    }
}
