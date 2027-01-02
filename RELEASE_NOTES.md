# MusicMate 3.41.2

**Safer tag editing, storage and audio tests.** Headphone tests and speaker calibration sweeps now pause playback and hold audio focus. Tag Editor keeps edits consistent across tab switches and rotation, protects batch file operations while busy, preserves DR/MQA metadata across rescans, serializes concurrent writes, and blocks ungranted cross-volume duplicate moves.

**More reliable audio, DSP and car playback.** Unconsented USB DACs stay bit-exact, ReplayGain supports positive boost when Prevent Clipping is off, Louder at speed works reliably for bound or calibrated cars, Crossfeed behaves properly across Android Auto and speaker routes, and car auto-play and cold-start resume handle DLNA startup cleanly.

**Queue, MediaSession and server fixes.** Improved FIFO smart queuing, swipe-Undo, drag-reorder under shuffle, queue persistence and refresh, MediaSession seeking for trusted controllers, HTTP HEAD handling, WebUI resume/repeat, and UPnP recovery after offline, stop, restart, or deleted tracks.

**Navigation and polish.** Fixed search vs. filter precedence, Back order, wide-screen drawer handling, Smart Playlist Live Match, mood filtering, filtered header counts, Fullscreen Studio and Now Playing controls, Volume Leveling sync, headphone profile management, Settings car calibration link, Play Pro restore/cold-start purchase, and GitHub updater states.

**Updating.** From 3.41.0 or later, open **Settings** and go to **App update**. From older versions, download the APK below.

**Validation.** All unit tests passed for both app variants (`github` and `play`). Hardware and device-specific flows (USB DAC, Bluetooth/Android Auto, Play Billing, SAF folder grants, and live mic calibration) were not tested in this environment.

Version code 182. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.41.2/CHANGELOG.md) for details.
