package apincer.music.core.codec;

/**
 * Quoting for FFmpegKit.execute(String), which splits on spaces and honors single and double
 * quotes but has no escape character; a quote right after a backslash is kept as text.
 */
public final class FFmpegArgs {
    private FFmpegArgs() {
    }

    /** {@code path} as one ffmpeg-kit argument; throws when the parser cannot express it. */
    public static String quote(String path) {
        if (path.endsWith("\\")) {
            throw new IllegalArgumentException("Path ends with a backslash: " + path);
        }
        if (path.indexOf('"') < 0) {
            return "\"" + path + "\"";
        }
        if (path.indexOf('\'') < 0) {
            return "'" + path + "'";
        }
        throw new IllegalArgumentException("Path has both quote characters: " + path);
    }
}
