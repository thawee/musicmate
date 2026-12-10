# MusicMate 3.40.0

**Delete a track from its menu.** The menu on each song in the library now has Delete in place of Open in External App. It asks before removing the file and shows which file it is. The label and red color match Delete in the tag editor's More actions menu.

**Security fixes from an OWASP Mobile Top 10 review.**
- A web page from another site can no longer connect to the web UI's live connection. The web UI itself still works by IP address, device name, `.local` or `.lan`.
- Only MusicMate can start or stop the media server.
- Other apps can still play, pause and skip, but cannot load their own files or links into the player.
- Backups keep your library and settings but leave out the Bluetooth route log and crash reports.
- The DLNA browse cache has a size limit, file paths passed to ffmpeg are quoted safely, and an unknown search type from another app no longer crashes MusicMate.
- Release builds pin their GitHub Actions and verify the Gradle download.

**Tested on an Android 16 emulator.** Foreign-origin web connections were refused, the web UI still loaded and connected, a start request from the shell was ignored while the in-app Start worked, and Delete removed only the chosen file.

**Validation.** 304 core, 47 server and 512 app unit tests passed, plus 2 instrumented tests on the emulator.

Version code: 172. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.40.0/CHANGELOG.md) for details.
