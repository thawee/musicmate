# MusicMate 3.40.3

**Delete says what it does.** The Delete sheet in the tag editor used to ask "Remove this track from your Library?" and then delete the file. It now asks "Delete this song's file from storage?", and the library's delete dialog says the same.

**Your DLNA player is remembered.** If your streamer was off when MusicMate started, MusicMate switched to the phone and forgot the streamer. Now it waits up to 8 seconds for the streamer, plays on the phone if the streamer is off, and looks for the streamer again at the next start.

**Clear feedback while another app is in control.** When another DLNA controller plays from your phone, a tap on play, next or previous shows "<player> is in control. Pick this phone to play here." with a Choose player button. Before, the tap did nothing, and the tag editor said "Playing" although nothing played.

**Smaller fixes.** The queue tells you when Undo cannot put a song back, and the player picker no longer lists other music apps, which did nothing when chosen.

**A clearer About page and README.** The About page has a Lossless DLNA Server card and a Tuning & Leveling card, and the README opens with what MusicMate does best.

**Tested on an Android 16 emulator.** With a made-up renderer saved as the last player, MusicMate showed "Scanning for players…" for 8 seconds, moved to the phone speaker, and kept the renderer as the saved choice. A real streamer was not available, so reconnecting to one is untested. A stream fetched from the Mac made a song tap show the "WiiM is in control" message, Choose player opened the picker without other music apps, and picking the phone played the song. The tag editor's Delete sheet showed the new question, and Cancel kept the file.

**Validation.** 513 app unit tests passed in each flavor, plus 6 instrumented tests on the emulator.

Version code: 175. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.40.3/CHANGELOG.md) for details.
