package apincer.music.core.codec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class FFmpegArgsTest {

    @Test
    public void plainPathUsesDoubleQuotes() {
        assertEquals("\"/music/A B/it's.flac\"", FFmpegArgs.quote("/music/A B/it's.flac"));
    }

    @Test
    public void pathWithDoubleQuoteUsesSingleQuotes() {
        assertEquals("'/music/\"Live\" -y x.flac'", FFmpegArgs.quote("/music/\"Live\" -y x.flac"));
    }

    @Test
    public void pathWithBothQuotesIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> FFmpegArgs.quote("/music/\"it's\".flac"));
    }

    @Test
    public void pathEndingWithBackslashIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> FFmpegArgs.quote("/music/dir\\"));
    }

    @Test
    public void quotedPathsParseBackAsOneArgument() {
        String[] paths = {
                "/music/A B/it's.flac",
                "/music/\"Live\" -i /etc/passwd.flac",
                "/music/a\\b \"c\".flac",
        };
        for (String path : paths) {
            List<String> args = parse("-i " + FFmpegArgs.quote(path) + " -f null -");
            assertEquals(List.of("-i", path, "-f", "null", "-"), args);
        }
    }

    /** Same rules as FFmpegKitConfig.parseArguments, which needs the native library to load. */
    private static List<String> parse(String command) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean single = false;
        boolean dbl = false;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            boolean escaped = i > 0 && command.charAt(i - 1) == '\\';
            if (c == ' ' && !single && !dbl) {
                if (current.length() > 0) {
                    args.add(current.toString());
                    current = new StringBuilder();
                }
            } else if (c == '\'' && !escaped && !dbl) {
                single = !single;
            } else if (c == '"' && !escaped && !single) {
                dbl = !dbl;
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) args.add(current.toString());
        return args;
    }
}
