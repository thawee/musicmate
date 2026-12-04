package apincer.music.core;

import static apincer.music.core.server.BaseServer.WEB_SERVER_PORT;

import java.util.ArrayList;
import java.util.List;

import apincer.music.core.utils.ApplicationUtils;
import apincer.music.core.utils.NetworkUtils;

public final class Constants {
    public static final String QUALITY_AUDIOPHILE = "Audiophile";
    public static final String QUALITY_RECOMMENDED = "Recommended";
    public static final String QUALITY_BAD = "Unsatisfactory";
    public static final String QUALITY_FAVORITE = "Favorite";
    public static final String FILTER_TYPE_ARTIST = "Artist";
    public static final String FILTER_TYPE_ALBUM = "Album";
    public static final String FILTER_TYPE_GENRE = "Genre";
    public static final String FILTER_TYPE_PUBLISHER = "Publisher";
    public static final String FILTER_TYPE_PATH = "Folder";
    public static final String FILTER_TYPE_ALBUM_ARTIST = "Album Artist";
    public static final String DEFAULT_ALBUM_TEXT = "Single";

    public static final int FLAC_BALANCE_COMPRESS_LEVEL = 4;
    public static final int FLAC_FAST_COMPRESS_LEVEL = 0;
    public static final int FLAC_MAXIMUM_COMPRESS_LEVEL = 8;
   public static final long QUALITY_SAMPLING_RATE_96 = 96000;
    public static final int QUALITY_SAMPLING_RATE_44 = 44100;
    public static final int QUALITY_BIT_DEPTH_HD = 24;
    public static final int QUALITY_BIT_CD = 16;
    public static final int QUALITY_BIT_DEPTH_DSD = 1;

   public static final String UNKNOWN = "Unknown";
    public static final String NONE = "Unknown";
    public static final String EMPTY = "";
    public static final String ARTIST_SEP = ",";
    public static final String ARTIST_SEP_SPACE = ", ";
    //public static final String ARTIST_SEP_ALT = ",";
    //public static final String ARTIST_SEP_ALT_SPACE = ", ";

    public static final String TITLE_LIBRARY = "Library"; //""Collections";
    public static final String TITLE_PLAYLIST = "Playlists";
    public static final String TITLE_QUALITY = "Sound Grade";
    public static final String TITLE_CODEC = "Sound Grade";
    public static final String TITLE_GENRE = "Genres";
    public static final String TITLE_ARTIST = "Artists";
    public static final String TITLE_NO_COVERART = "No Embed Coverart";

    public static final String TITLE_DUPLICATE = "Similar Songs";
    public static final String TITLE_TO_ANALYST_DR = "Pending Analysis";
    public static final String TITLE_INCOMING_SONGS = "Incoming Tracks";
    public static final String TITLE_ALL_SONGS = "All Songs";
    public static final String TITLE_DSD = "DSD"; //""Direct Stream Digital";
    public static final String TITLE_HIRES_QUALITY = "Hi-Res Lossless"; //"Hi-Res Quality";

    public static final String TITLE_CD_QUALITY = "Lossless"; // 16-bit, CD quality
    public static final String TITLE_CD_EXT_QUALITY = "24-Bit Lossless"; // 24-bit below 96 kHz
   // public static final String TITLE_HIFI_LOSSLESS = "Standard Quality"; //""Hi-Fi Lossless";
    public static final String TITLE_HIGH_QUALITY = "Lossy"; // Display name for the stored "Compressed" grade.
    public static final String TITLE_MQA_MASTER_QUALITY = "MQA Master"; //"MQA Master Quality";
    //public static final String TITLE_MASTER_QUALITY = "Master Quality"; //""Studio Masters";  // Industry standard term //"Master Recordings";
    //public static final String TITLE_MASTER_STUDIO_AUDIO = "Master Studio Recordings";

   // public static final String TITLE_PCM = "PCM";
   public static final String LEGEND_HIRES = "HI-RES";
    public static final String LEGEND_CD = "CD"; // stored code; shown as "LOSSLESS"
    public static final String LEGEND_STUDIO = "24-BIT"; // CD-Extended
    public static final String LEGEND_DSD = "DSD";
    public static final String LEGEND_MQA = "MQA";
    public static final String LEGEND_LOSSY = "LOSSY"; //""LC"; //Lossy Codec

    public static final String TITLE_PLAYER_LOCAL = "This Device";
    public static final String TITLE_PLAYER_CAST = "Casting";

    public static final List<String> IMAGE_COVERS = new ArrayList<>();
    public static final List<String> RELATED_FILE_TYPES = new ArrayList<>();


    static {
        //png
        IMAGE_COVERS.add("front.png");
        IMAGE_COVERS.add("cover.png");
        IMAGE_COVERS.add("folder.png"); // not supported by UAPP
        // jpg
        IMAGE_COVERS.add("front.jpg"); // support by neplayer
        IMAGE_COVERS.add("cover.jpg");
        IMAGE_COVERS.add("folder.jpg"); // not supported by UAPP

        RELATED_FILE_TYPES.add("png");
        RELATED_FILE_TYPES.add("jpg");
        RELATED_FILE_TYPES.add("lrc");
        RELATED_FILE_TYPES.add("pdf");
        RELATED_FILE_TYPES.add("md5");
        RELATED_FILE_TYPES.add("txt");
        RELATED_FILE_TYPES.add("md");
        RELATED_FILE_TYPES.add("json"); // tags, override to embed iso

    }

   public static final String KEY_SEARCH_TYPE="search_criteria_type";
    public static final String KEY_SEARCH_KEYWORD="search_criteria_keyword";
    public static final String KEY_FILTER_TYPE="search_filter_type";
    public static final String KEY_FILTER_KEYWORD="search_filter_keyword";
   // public static final String KEY_COVER_ART_PATH = "coverArtPath";

    public static final String MEDIA_ENC_AAC="AAC";
    public static final String MEDIA_ENC_MPEG="MPEG";
    public static final String MEDIA_ENC_FLAC="FLAC";
    public static final String MEDIA_ENC_ALAC="ALAC";
    public static final String MEDIA_ENC_WAVE = "WAVE";
    public static final String MEDIA_ENC_DSF = "DSF";
    public static final String MEDIA_ENC_DFF = "DFF";
    public static final String MEDIA_ENC_AIFF = "AIFF";
    public static final String MEDIA_ENC_AIFF_ALT = "AIF";
    public static final String MEDIA_ENC_SACD = "SACD";
    //public static final String MEDIA_ENC_MQA = "MQA";

   // public static final String PREF_VIBRATE_ON_NEXT_SONG = "preference_vibrate_on_next_song";
    public static final String PREF_PREFIX_TRACK_NUMBER_ON_TITLE = "preference_prefix_title_with_track_number";
   // public static final String PREF_NIGHT_MODE_ONLY = "preference_night_mode_only";
    public static final String PREF_LIST_FOLLOW_NOW_PLAYING = "preference_list_follows_now_playing";
    public static final String PREF_MUSICMATE_DIRECTORIES = "preference_musicmate_directories";
    //public static final String PREF_MUSICMATE_NEXT_STEP = "preference_musicmate_next_step";

    public static final String PREF_MEDIA_SERVER_UUID_KEY = "preference_dlna_media_server_uuid_key";
    public static final String PREF_ARTIST_AWARE_SIMILAR_SONGS = "preference_similar_songs_match_artist";
    public static final String PREF_PLAY_WHEN_CAR_CONNECTS = "preference_play_when_car_connects";
    public static final String PREF_LOUDER_AT_SPEED = "preference_louder_at_speed";
    public static final String PREF_REPLAYGAIN_MODE = "preference_replaygain_mode";
    public static final String PREF_REPLAYGAIN_PREAMP = "preference_replaygain_preamp";
    public static final String PREF_REPLAYGAIN_PREVENT_CLIPPING = "preference_replaygain_prevent_clipping";
    public static final String PREF_REPLAYGAIN_UNTAGGED_POLICY = "preference_replaygain_untagged_policy";
    /** Loudness, in LUFS, that leveling brings every track to. */
    public static final String PREF_REPLAYGAIN_TARGET = "preference_replaygain_target";
    /** Bumped after ReplayGain tags are written, so the player and the leveling status reread them. */
    public static final String PREF_REPLAYGAIN_TAGS_CHANGED = "preference_replaygain_tags_changed";
    public static final String PREF_MEASURE_LOUDNESS_WHILE_CHARGING = "preference_measure_loudness_while_charging";
    public static final String PREF_TAP_ACTION_MODE = "preference_tap_action_mode";
    public static final String TAP_MODE_CURATE = "curate";
    public static final String TAP_MODE_LISTEN = "listen";
    public static final String PREF_STUDIO_KEEP_SCREEN_ON = "preference_studio_keep_screen_on";
    public static final String PREF_RENDERER_VOLUME_LIMIT = "preference_renderer_volume_limit";

    // Source
    public static final String PUBLISHER_JOOX = "Joox";
    public static final String PUBLISHER_QOBUZ = "Qobuz";
    public static final String PUBLISHER_APPLE = "Apple Music";
    public static final String PUBLISHER_SPOTIFY = "Spotify";
    public static final String PUBLISHER_TIDAL = "Tidal";

    public static final String COVER_ARTS = "/Covers/";
    public static final String DEFAULT_COVERART = "no_cover.png";

    public static final String LIBRARIES_INFO_FILE = "libraries.info";

    public static final String PATH_MISSING_TRACK = "MissingTrack";

    public static String getPresentationName() {
        // Get the clean, friendly device model name
        String deviceModel = ApplicationUtils.getFriendlyDeviceName(); // e.g., "Galaxy S25"

        // Format it for presentation
        return "MusicMate (" + deviceModel + ")";
    }

    public static String getPresentationUrl() {
        return  "http://" + NetworkUtils.getIpAddress() + ":" + WEB_SERVER_PORT + "/index.html";
    }
}
