# MusicMate 3.40.5

**Deleting songs that share a file works.** When two library entries pointed at the same file and you deleted both, the file stayed on storage. Now the file is deleted.

**Deleting several songs updates the queue once.** The queue removes all the deleted songs together and then moves on, so it does not start a song that is also being deleted.

**Other apps cannot empty your queue.** Before, any app on the phone could remove songs from MusicMate's queue. Now MusicMate removes a song only when it is gone from your library. Other apps can still send play and skip commands, as they can to any music player.

**Clearer delete message.** The delete sheet says that only the library entry is removed when another entry uses the same file.

**Icon colors by sample rate.** A 16-bit file at 96 kHz now gets the high sample rate color instead of the 44.1/48 kHz one.

**Tested on an Android 16 emulator.** A test deleted the playing song, the next song and two entries that share a file. The old version left the shared file on storage in 3 of 3 runs, and this version passed 3 of 3. It also checked that a delete notice for a song still in the library changes nothing. The old race, where the next song started before its file was gone, did not reproduce in that test, so that part is a design fix. If a song is deleted in the first moment after it starts, the player can still skip ahead until the queue update arrives.

**Validation.** All unit tests passed in both builds, plus 5 instrumented test classes on the emulator.

Version code: 177. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.40.5/CHANGELOG.md) for details.
