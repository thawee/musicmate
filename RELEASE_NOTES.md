# MusicMate 3.37.2

**Car buttons and resume.** Play and Next from the car or a headset did nothing after the last song in the queue had finished; they now start the queue again. When Android has closed MusicMate while a song was paused, Play continues that song where it stopped instead of at 0:00. Android's media resume card can also connect to MusicMate now. MusicMate still offers nothing to browse and is not listed as an Android Auto app.

**Media button log.** Every media button and play, pause, next, previous or stop command is written to the media route log with the app that sent it. After a drive, `adb pull /sdcard/Android/data/apincer.android.mmate/files/media_route_log.txt` shows which buttons reached MusicMate and from where.

Also includes everything in 3.37.1 and 3.37.0: per-side speaker tuning, tuning targets, measurement mic calibration files, and the narrow-phone tile layout.

**Validation.** 916 app and 295 core unit tests passed. On an Android 16 emulator, the session probes passed (media keys, resume from a saved pause, the system resume browser), and a paused song resumed at its saved position after the process was killed and after a fresh launch.

Version code: 168. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.37.2/CHANGELOG.md) for details.
