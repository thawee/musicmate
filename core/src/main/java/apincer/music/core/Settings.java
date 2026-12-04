package apincer.music.core;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Settings {
    private static final String TAG = Settings.class.getSimpleName();


    public static boolean isListFollowNowPlaying(Context context) {
        SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getBoolean(Constants.PREF_LIST_FOLLOW_NOW_PLAYING,true);
    }

    public static boolean isShowTrackNumber(Context context) {
        SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getBoolean(Constants.PREF_PREFIX_TRACK_NUMBER_ON_TITLE,false);
    }


    public static boolean isArtistAwareSimilarSongs(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getBoolean(Constants.PREF_ARTIST_AWARE_SIMILAR_SONGS,false);
    }

    public static void setDirectories(Context context, List<String> dirs) {
        SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(context);
        Set<String> dirsSet = new HashSet<>(dirs);
        SharedPreferences.Editor edit = prefs.edit();
        edit.putStringSet(Constants.PREF_MUSICMATE_DIRECTORIES, dirsSet);
        edit.apply();
    }

    public static boolean checkDirectoriesSet(Context context) {
        SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(context);
        Set<String> dirsSet = new HashSet<>();
        Set<String> dirs = prefs.getStringSet(Constants.PREF_MUSICMATE_DIRECTORIES, dirsSet);
        return !dirs.isEmpty();
    }

    public static SharedPreferences getPreferences(Context context) {
        // The default preference file name is constructed like this
        String defaultPrefsName = context.getPackageName() + "_preferences";

        return context.getSharedPreferences(defaultPrefsName, Context.MODE_PRIVATE);

       // return PreferenceManager.getDefaultSharedPreferences(applicationContext);
    }

    public static void setLastPlayerTargetId(Context context, String targetId) {
        SharedPreferences prefs = getPreferences(context);
        prefs.edit().putString("PREF_LAST_PLAYER_TARGET_ID", targetId).apply();
    }

    public static String getLastPlayerTargetId(Context context) {
        SharedPreferences prefs = getPreferences(context);
        return prefs.getString("PREF_LAST_PLAYER_TARGET_ID", null);
    }

    /** Where local playback last paused, so Play after Android stops the app continues there. */
    public static void setResumePoint(Context context, String trackId, long positionMs) {
        getPreferences(context).edit().putString("PREF_RESUME_TRACK_ID", trackId)
                .putLong("PREF_RESUME_POSITION_MS", positionMs).apply();
    }

    /** The saved pause position in ms for [trackId], or 0 when another track was saved. */
    public static long getResumePositionMs(Context context, String trackId) {
        SharedPreferences prefs = getPreferences(context);
        return trackId.equals(prefs.getString("PREF_RESUME_TRACK_ID", null))
                ? prefs.getLong("PREF_RESUME_POSITION_MS", 0) : 0;
    }

    public static String getReplayGainMode(Context context) {
        if (context == null) return "track";
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getString(Constants.PREF_REPLAYGAIN_MODE, "track");
    }

    public static void setReplayGainMode(Context context, String mode) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString(Constants.PREF_REPLAYGAIN_MODE, mode).apply();
    }

    public static float getReplayGainPreamp(Context context) {
        if (context == null) return 0.0f;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getFloat(Constants.PREF_REPLAYGAIN_PREAMP, 0.0f);
    }

    public static void setReplayGainPreamp(Context context, float preamp) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putFloat(Constants.PREF_REPLAYGAIN_PREAMP, preamp).apply();
    }

    public static float getReplayGainTarget(Context context) {
        if (context == null) return -14.0f;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getFloat(Constants.PREF_REPLAYGAIN_TARGET, -14.0f);
    }

    public static void setReplayGainTarget(Context context, float lufs) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putFloat(Constants.PREF_REPLAYGAIN_TARGET, lufs).apply();
    }

    public static boolean isReplayGainPreventClipping(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getBoolean(Constants.PREF_REPLAYGAIN_PREVENT_CLIPPING, true);
    }

    public static void setReplayGainPreventClipping(Context context, boolean prevent) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putBoolean(Constants.PREF_REPLAYGAIN_PREVENT_CLIPPING, prevent).apply();
    }

    /** Unknown loudness is left unchanged unless the listener explicitly chooses estimated attenuation. */
    public static String getReplayGainUntaggedPolicy(Context context) {
        if (context == null) return "unchanged";
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getString(Constants.PREF_REPLAYGAIN_UNTAGGED_POLICY, "unchanged");
    }

    public static void setReplayGainUntaggedPolicy(Context context, String policy) {
        if (context == null) return;
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(Constants.PREF_REPLAYGAIN_UNTAGGED_POLICY,
                        "attenuate".equals(policy) ? "attenuate" : "unchanged").apply();
    }

    /** Explicit preset; leaves existing preferences alone until selected. */
    public static void applyReplayGainQualityPreset(Context context) {
        if (context == null) return;
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(Constants.PREF_REPLAYGAIN_MODE, "album")
                .putFloat(Constants.PREF_REPLAYGAIN_TARGET, -18.0f)
                .putFloat(Constants.PREF_REPLAYGAIN_PREAMP, 0.0f)
                .putBoolean(Constants.PREF_REPLAYGAIN_PREVENT_CLIPPING, true)
                .putString(Constants.PREF_REPLAYGAIN_UNTAGGED_POLICY, "unchanged").apply();
    }

    public static void markReplayGainTagsChanged(Context context) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putLong(Constants.PREF_REPLAYGAIN_TAGS_CHANGED, System.currentTimeMillis()).apply();
    }

    public static boolean isMeasureLoudnessWhileCharging(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getBoolean(Constants.PREF_MEASURE_LOUDNESS_WHILE_CHARGING, false);
    }

    public static void setMeasureLoudnessWhileCharging(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putBoolean(Constants.PREF_MEASURE_LOUDNESS_WHILE_CHARGING, enabled).apply();
    }

    public static String getTapActionMode(Context context) {
        if (context == null) return Constants.TAP_MODE_LISTEN;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getString(Constants.PREF_TAP_ACTION_MODE, Constants.TAP_MODE_LISTEN);
    }

    public static void setTapActionMode(Context context, String mode) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString(Constants.PREF_TAP_ACTION_MODE, mode).apply();
    }

    public static boolean isStudioKeepScreenOn(Context context) {
        if (context == null) return true;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getBoolean(Constants.PREF_STUDIO_KEEP_SCREEN_ON, true);
    }

    public static void setStudioKeepScreenOn(Context context, boolean keepOn) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putBoolean(Constants.PREF_STUDIO_KEEP_SCREEN_ON, keepOn).apply();
    }

    /** Highest volume MusicMate sets on a network player, in percent; 100 means no limit. */
    public static int getRendererVolumeLimit(Context context) {
        if (context == null) return apincer.music.core.playback.RendererVolume.DEFAULT_LIMIT;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return prefs.getInt(Constants.PREF_RENDERER_VOLUME_LIMIT, apincer.music.core.playback.RendererVolume.DEFAULT_LIMIT);
    }

    public static void setRendererVolumeLimit(Context context, int percent) {
        if (context == null) return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putInt(Constants.PREF_RENDERER_VOLUME_LIMIT, percent).apply();
    }
}
