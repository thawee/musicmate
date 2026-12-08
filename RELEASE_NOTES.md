# MusicMate 3.39.0

**Full media player in the notification.** Playing on the phone now shows the system media player in the notification, lock screen and Quick Settings, with the album cover, play/pause, previous/next, a seek bar, and Shuffle and Repeat buttons for manual queues. Previous and Next follow the MusicMate queue.

**DLNA players in the system controls.** While MusicMate plays to a DLNA player, the lock screen, Quick Settings player, headset buttons and the car now show and control that player, with its track and cover, instead of the stopped phone player. The phone's volume keys change the DLNA player's volume once MusicMate has read it.

**Tidier notifications.** Playback uses the "Players and media server" notification channel, and the old "Now playing" channel is removed. The notification permission request now waits until the local network permission is answered.

**Not yet tested with a DLNA player.** Local playback passed on an Android 16 emulator: cover, Shuffle, Repeat, Next and the foreground service. The DLNA controls have not been tried on a phone with a real DLNA player.

**Validation.** 510 app unit tests passed.

Version code: 170. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.39.0/CHANGELOG.md) for details.
