# MusicMate 3.40.4

**Moved songs keep playing.** When you organized or moved a song, MusicMate treated it like a deleted song. It left the queue, and if it was playing, the phone skipped to the next song. Now the song stays in the queue with its new location and keeps playing. On the phone you may hear a short pause while the player switches to the new file at the same position.

**Tested on an Android 16 emulator.** A test played a 3-minute WAV file, moved it, seeked to 2:30, and let the next song, which was also moved, start from its new file. Without the fix, the seek broke the playing song. ALAC, AIFF and DSD files play through a different decoder and were not tested.

**Validation.** All unit tests passed in both builds, plus 4 instrumented test classes on the emulator.

Version code: 176. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.40.4/CHANGELOG.md) for details.
