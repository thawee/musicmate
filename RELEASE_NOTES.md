# MusicMate 3.39.1

**Media server stays reachable while the phone sleeps.** On Android 16 and later, the phone cut MusicMate's network 10 minutes after music stopped, so DLNA players such as the HiBy R3 disappeared from the output list and TVs and streamers lost the server. While the media server is on, MusicMate now shows a second notification, "Media server on", which keeps it reachable until you stop the server.

**Players are not dropped when the phone blocks the network.** A player check that the phone itself blocks no longer counts as the player going away.

**Tested on an Android 16 emulator.** With music paused and the screen off for 15 minutes, the server stayed in the foreground and its network stayed open. Not yet checked on a phone, or across a Wi-Fi drop.

**Validation.** 512 app and 47 server unit tests passed.

Version code: 171. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.39.1/CHANGELOG.md) for details.
