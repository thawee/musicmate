# MusicMate 3.40.1

**The phone stays quiet while another DLNA controller is in charge.** When an app such as BubbleUPnP, or a streamer's own app, plays music from MusicMate's server, MusicMate only follows along. Before this fix, tapping a song in the queue, Play All, a Play button in the web UI, or deleting or moving the song being streamed could start that song on the phone, and then Pause, Next and Stop did nothing. Now these are ignored while the other controller is in charge. To play on the phone instead, tap the output name in Now Playing and pick the phone.

**Controls match what works.** For a stream another controller drives, the notification shows the song without Previous, Play/Pause and Next, and Now Playing disables play, skip and seek. Shuffle, repeat and the sleep timer stay available.

**A failed delete or move keeps the song.** If deleting or moving a song fails, it now stays in the queue and keeps playing instead of being skipped.

**Tested on an Android 16 emulator.** A stream fetched from the Mac with a renderer user agent showed the notification with no buttons, where 3.40.0 showed three. A new instrumented probe covers a queue tap and a delete while a stream is followed, and switching back to the phone; it fails on 3.40.0 and passes now.

**Validation.** 513 app unit tests passed in each flavor, plus 6 instrumented tests on the emulator.

Version code: 173. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.40.1/CHANGELOG.md) for details.
