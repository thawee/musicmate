package apincer.android.mmate.service;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.BitmapLoader;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSourceBitmapLoader;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.util.function.LongFunction;

import apincer.android.mmate.coil3.CoverartFetcher;
import apincer.android.mmate.utils.BitmapHelper;
import apincer.music.core.model.Track;
import apincer.music.core.utils.MusicMateExecutors;
import coil3.BitmapImage;
import coil3.Image;
import coil3.SingletonImageLoader;
import coil3.target.Target;

/**
 * Loads a track's cover for the media session, so the notification, lock screen, Quick Settings
 * player and car show the same artwork as the app. Tracks carry a {@code musicmate-cover://track/<id>}
 * artwork URI; any other URI or embedded artwork goes to Media3's own loader.
 */
@OptIn(markerClass = UnstableApi.class)
final class TrackArtworkLoader implements BitmapLoader {

    private static final String SCHEME = "musicmate-cover";
    private static final String AUTHORITY = "track";
    private static final int SIZE_PX = 720;

    static Uri uriFor(@NonNull Track track) {
        return new Uri.Builder().scheme(SCHEME).authority(AUTHORITY)
                .appendPath(String.valueOf(track.getId())).build();
    }

    private final Context context;
    private final LongFunction<Track> findTrack;
    private final BitmapLoader fallback;

    TrackArtworkLoader(@NonNull Context context, @NonNull LongFunction<Track> findTrack) {
        this.context = context.getApplicationContext();
        this.findTrack = findTrack;
        this.fallback = new DataSourceBitmapLoader.Builder(this.context).build();
    }

    @Override
    public boolean supportsMimeType(@NonNull String mimeType) {
        return fallback.supportsMimeType(mimeType);
    }

    @NonNull
    @Override
    public ListenableFuture<Bitmap> decodeBitmap(@NonNull byte[] data) {
        return fallback.decodeBitmap(data);
    }

    @NonNull
    @Override
    public ListenableFuture<Bitmap> loadBitmap(@NonNull Uri uri) {
        if (!SCHEME.equals(uri.getScheme())) return fallback.loadBitmap(uri);
        SettableFuture<Bitmap> result = SettableFuture.create();
        MusicMateExecutors.execute(() -> {
            Track track = findTrack(uri);
            if (track == null) {
                result.setException(new IllegalArgumentException("No track for " + uri));
                return;
            }
            SingletonImageLoader.get(context).enqueue(CoverartFetcher.builder(context, track)
                    .data(track)
                    .size(SIZE_PX, SIZE_PX)
                    .target(new Target() {
                        @Override
                        public void onSuccess(@NonNull Image image) {
                            Bitmap bitmap = image instanceof BitmapImage bitmapImage
                                    ? BitmapHelper.ensureSoftwareBitmap(bitmapImage.getBitmap()) : null;
                            if (bitmap != null) {
                                result.set(bitmap);
                            } else {
                                result.setException(new IllegalStateException("No bitmap cover for " + uri));
                            }
                        }

                        @Override
                        public void onError(@Nullable Image error) {
                            result.setException(new IllegalStateException("Cannot load the cover for " + uri));
                        }
                    })
                    .build());
        });
        return result;
    }

    @Nullable
    private Track findTrack(Uri uri) {
        try {
            return AUTHORITY.equals(uri.getAuthority())
                    ? findTrack.apply(Long.parseLong(uri.getLastPathSegment())) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
