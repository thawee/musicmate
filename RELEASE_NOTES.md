# MusicMate 3.41.0

**The media server works on your phone's hotspot again.** If you turned the hotspot on while MusicMate was open, the Start button stayed disabled. The Server tab now follows the hotspot and Wi-Fi as you switch them. If you start the server before any network is on, it waits and starts by itself.

**Hotspots on more phones.** Some phones give the hotspot a name MusicMate did not know. The server then showed as running, but no device could connect. MusicMate now serves on any local network, and tells you if the server cannot start.

**Update from inside the app.** Open **Settings** and go to **App update**. MusicMate finds the newest release on GitHub and downloads it when you tap **Download**. It checks that the file is complete and signed with the same key, and Android asks you before it installs. MusicMate also looks once a day when you open it. You can turn that off in the same place.

**Install this version by hand.** Older versions have no updater, so download the APK below one last time. Later versions can install from Settings.

**Validation.** All unit tests passed for both app variants. The hotspot cases and a complete update were checked on an Android 14 emulator. They have not been checked on a phone yet.

Version code 180. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.41.0/CHANGELOG.md) for details.
