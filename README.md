# MusicMate

MusicMate is a music player and library manager for Android, built for high-resolution collections. It plays each file at its own sample rate through a USB DAC when the DAC supports it, sends files unchanged to DLNA streamers, and shows the real quality of every track: format, bit depth, sample rate and dynamic range. It also helps you keep your tags in order.

<p align="center">
  <img src="docs/screenshots/library.png" width="19%" alt="Library">
  <img src="docs/screenshots/music-center.png" width="19%" alt="Music Center">
  <img src="docs/screenshots/player-picker.png" width="19%" alt="Player picker">
  <img src="docs/screenshots/song-details.png" width="19%" alt="Song details">
  <img src="docs/screenshots/server.png" width="19%" alt="Media server">
</p>

<p align="center">Hi-Res up to 384 kHz and DSD · LDAC and aptX HD shown · ReplayGain leveling at -14 LUFS · Measured EQ for cars and speakers, AutoEQ for headphones</p>

---

## What MusicMate does

### Browse your library

You can scroll through thousands of songs without waiting. Find music by artist, genre, folder, playlist or audio quality, or search for it. Smart playlists such as Studio Masters (Hi-Res) and Audiophile Sanctuary (DR12+) fill themselves from your library.

### Play on the phone or on other players

MusicMate plays on the phone, through a USB DAC, or over Bluetooth. A USB DAC plays each song at the song's own sample rate when the DAC supports that rate. For Bluetooth, MusicMate shows the codec, such as LDAC, aptX HD or AAC. You can also send music to a DLNA renderer, such as a WiiM, Eversolo or HiBy player. One player picker lists the phone outputs and the DLNA players, and the list updates when players appear on the network.

### Build a queue by mood

In the queue, the Mood chip picks Drive, Focus, Wind down or Sleep. MusicMate then keeps adding tracks whose mood or style tags match, in random order. Sleep stops adding tracks after about 45 minutes.

### Keep the volume even

Volume leveling uses ReplayGain tags so that songs play at a similar loudness. Select tracks and choose Measure loudness, and MusicMate measures them and writes ReplayGain tags into the files. The default target is -14 LUFS, the level that streaming services use.

### Tune headphones, a car or a speaker

Each headphone output can have its own EQ. You can search AutoEQ measurements in the app, import AutoEQ or Equalizer APO text, or build your own profile. A crossfeed switch blends a little of each side into the other, so hard-panned recordings are less tiring.

For a car or a Bluetooth speaker, MusicMate plays test sweeps and records them with the phone's microphone, then builds an EQ that corrects the sound. You do not need a USB measurement microphone. You can pick a sound mode: Neutral, Bass, Vocal, Lively, Warm, Night or Custom. The tuning turns on by itself when music plays through that car's Android Auto or Bluetooth, or through that speaker.

In the car, two more settings are available, and both are off by default. Play when the car connects continues the paused song when the car's Bluetooth connects. Louder at speed raises the volume and bass a little as the car goes faster.

### Stream from your phone

MusicMate runs a DLNA media server on the phone. Control apps such as mConnect or BubbleUPnP can browse your library and send songs to a streamer, which plays the original files with no transcoding. The server works on home Wi-Fi and on the phone's own hotspot. A web remote is also available at `http://<phone-ip>:9000` in any browser.

When another control app plays music from your phone, MusicMate shows what is playing, but its play, skip and seek controls are off, because the other app is in control. To play on the phone again, pick the phone in the player picker.

### Check your files

MusicMate finds Hi-Res, DSD and MQA files, measures dynamic range (DR), and marks "Hi-Res" files that are really upsampled CD audio. It finds MQA files but does not decode them. The [Music Quality Guide](docs/MUSIC_QUALITY_GUIDE.md) explains what the labels mean.

### Fix your tags

You can edit title, artist, album, genre, mood and style, with ready-made choices for mood and style. You can also look up details on MusicBrainz, manage cover art, and organize files into folders. To remove a song, open its menu in the library and choose Delete. MusicMate asks before it deletes the file.

---

## Install

1. Download `MusicMate-v<version>.apk` from the latest [GitHub release](https://github.com/thawee/musicmate/releases/latest).
2. Open the file on your phone. If Android asks, allow your browser or file manager to install apps.

MusicMate needs Android 14 or newer.

Releases before 3.24.0 published an unsigned APK, and Android does not install it. If your copy of MusicMate came from somewhere other than these releases, uninstall it once before you install. After that, each new release updates in place and keeps your library.

MusicMate can also update itself. Open **Settings**, go to **App update**, and tap **Check for updates**. MusicMate checks the download before Android asks you to confirm the install.

### MusicMate Pro

MusicMate is not on Google Play yet. The planned Google Play version is free, with a one-time MusicMate Pro purchase. Pro adds the full quality report (the spectrum and the sampled levels), saving tags to many songs at once, MusicBrainz lookup, and Organize. Playing, streaming, quality labels and editing one song at a time stay free.

The version on this page includes every Pro feature, because MusicMate is open source. When the Google Play version is available, buying Pro there will support the project.

---

## Getting started

1. Choose the folders that hold your music and tap Scan. MusicMate asks for storage access so that it can read and edit your files.
2. Tap the player button and choose where to play: the phone, a Bluetooth or USB device, or a DLNA player on your network.
3. Tap a song to play it. In Listen mode, which is the default, press and hold a song to edit its tags.

The [User Guide](docs/USER_GUIDE.md) explains every screen.

---

## A typical setup

```text
  Tablet or phone             Android phone               Hi-Fi streamer
  (control app)               (MusicMate)                 (DLNA renderer)
  mConnect, BubbleUPnP  --->  your music library  <---    plays the stream
                    browse                      fetch       into your DAC
```

Your music stays on the phone. A control app browses it, and the streamer plays the original files with tags and cover art. You can also pick the streamer in MusicMate and control playback from the phone.

---

## More information

*   **[User Guide](docs/USER_GUIDE.md):** How to use each screen.
*   **[Music Quality Guide](docs/MUSIC_QUALITY_GUIDE.md):** Bit depth, sample rate and dynamic range explained.
*   **[Changelog](CHANGELOG.md):** What changed in each release.
*   **[Technical Overview](docs/technical/TECHNICAL.md):** For developers. How the server and streaming engine work, performance figures, and links to the design documents.

---

## License

Copyright 2014–2026 Thawee Prakaipetch. Licensed under the Apache License, Version 2.0.
