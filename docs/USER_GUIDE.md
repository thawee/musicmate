# MusicMate User Guide

This guide walks through MusicMate screen by screen: adding your music, playing it, sending it to other players, and keeping your tags in order. For installing the app, see the [README](../README.md).

## Contents

1. [Getting started](#1-getting-started)
2. [Finding music](#2-finding-music)
3. [Playing music](#3-playing-music)
4. [The queue](#4-the-queue)
5. [Choosing where to play](#5-choosing-where-to-play)
6. [Streaming to other devices](#6-streaming-to-other-devices)
7. [Song details and tags](#7-song-details-and-tags)
8. [Working with many songs](#8-working-with-many-songs)
9. [Audio quality and dynamic range](#9-audio-quality-and-dynamic-range)
10. [Settings](#10-settings)
11. [Troubleshooting](#11-troubleshooting)

---

## 1. Getting started

**Add your music.** On first launch MusicMate asks for the folders that hold your music. Download and Music on internal storage are suggested. Tap **Scan** to build the library. You can change folders later from the menu under **Music Folders & Scan**. **Full Rescan** there reads every file again, which helps after editing tags in another app.

**Grant access.** MusicMate asks for two Android permissions, and you can check both under **System Access** in the menu. On Android 17 it also asks for **Local network access** the first time the media server starts.

- **Full Storage Access** is required. MusicMate needs it to read your files, edit tags, organize folders and save cover art.
- **External Player Access** is optional. It lets MusicMate see and control other music apps. Playing on the phone and streaming to network players work without it.
- **Local network access** (Android 17 and later) is needed for the media server and network players. Without it, players cannot find MusicMate and MusicMate cannot find them.

**After the scan.** The header shows `Scanning: 1200/8302 files` while files are read, then `Analyzing: 900/5400 tracks` while MusicMate measures dynamic range and other details. You can use the app during both. Analysis continues in the background and picks up where it stopped if Android pauses it.

---

## 2. Finding music

<p align="center">
  <img src="screenshots/library.png" width="32%" alt="Library">
  <img src="screenshots/menu.png" width="32%" alt="Menu">
  <img src="screenshots/audio-quality.png" width="32%" alt="Audio Quality">
</p>

The main screen lists your songs with their quality badge (such as `HI-RES 24/96` or `LOSSLESS 16/44.1`), dynamic range (`DR12`) and length. Song list headers show the track count and total play time. The About screen shows the library's storage size.

Drag the slim scrollbar at the right edge to move through a long song list.

**Search** from the box at the top.

**Open the menu** with the MusicMate logo at the top left. It has three groups.

- **Core Library.** All Songs, Artists, Genres and Playlists.
- **Discover & Audiophile.**
  - **Audio Quality** groups songs into DSD, MQA, Hi-Res Lossless, 24-Bit Lossless and other tiers.
  - **Similar Tracks** finds possible duplicates: songs with the same title, and by default the same artist.
  - **Incoming Tracks** lists songs that have arrived but are not organized yet, such as downloads.
- **Settings & System.** Music Folders & Scan, Settings, System Access and Diagnostics. Diagnostics is a crash log that is useful when reporting a problem.

Category cards (an artist, a genre, a playlist) have their own **Play** and **Add to queue** buttons. Tap the card itself to see its songs.

**Playlists.** Built-in smart playlists fill themselves from your library. *Audiophile Sanctuary (DR12+)* requires lossless audio with DR12 or higher, and *Studio Masters (Hi-Res)* requires lossless audio tagged 24-bit and 48 kHz or higher. *Lossless Master Vault* and *Pure DSD Archive* are also included. Tap **New smart playlist** to make your own from rules such as minimum DR, Hi-Res only or lossless only. Press and hold one of your own playlists to delete it.

---

## 3. Playing music

**Tap a song to play it.** Playback starts at that song and continues through the list you are looking at. Tapping the cover art also plays the song. Press and hold a song to open its details instead. You can swap these in [Settings](#10-settings).

**The player bar** appears at the bottom once something is playing. It shows the song, where it is playing (for example *Phone Speaker* or *HiBy R3*), Play/Pause and Next. Tap it to open Music Center. Press and hold it to scroll the list to the song that is playing.

<p align="center">
  <img src="screenshots/music-center.png" width="32%" alt="Music Center, Playback">
  <img src="screenshots/queue.png" width="32%" alt="Music Center, Queue">
  <img src="screenshots/server.png" width="32%" alt="Music Center, Server">
</p>

**Music Center** has three tabs. Tap a tab or swipe between them.

- **Playback.** Cover art, the song's quality and where it is playing (for example `Phone Speaker · THIS PHONE`), a seek bar, volume, and shuffle, repeat and sleep timer controls. Tap the song title to find the song in your list, or press and hold it to open the song's details.
  - **Volume** shows the phone's media volume or a DLNA player's reported volume. HiBy R3 reports 100% over DLNA even when its output volume is low. If MusicMate is only following an R3 stream, choose **Select HiBy R3 to control volume** and select it in the output picker. Then choose **Tap to set HiBy volume to 5%** for a low starting level. After the R3 acknowledges it, the app's controls show the level MusicMate has set. The starting action appears again after reconnecting.
  - **Sleep timer** pauses after 15 to 60 minutes, or at the end of the current song. Open it again to see the time left and the option that is running. It works on players MusicMate drives; a player that another app controls cannot be paused from MusicMate.
- **Queue.** The songs coming up. See [The queue](#4-the-queue).
- **Server.** The media server that lets other devices play your music. See [Streaming](#6-streaming-to-other-devices).

The icons at the top of Music Center pick a player, open the Studio Console, and close the sheet.

**Studio Console** is a full-screen, landscape player with analog VU meters, a tape deck view or large cover art, and the song's format and DR. It is made for leaving on a desk or stand. A setting keeps the screen awake while it is open.

<p align="center">
  <img src="screenshots/studio-console.png" width="80%" alt="Studio Console">
</p>

**Headphones and Bluetooth.** Playback pauses when wired or Bluetooth headphones, a Bluetooth DAC or a car disconnects, so music never jumps to the phone speaker by surprise.

**File formats.** MusicMate plays FLAC, WAV, MP3, AAC, ALAC, AIFF and DSD (DSF and DFF) on this phone. ALAC, AIFF and DSD are decoded by the built-in FFmpeg, because Android cannot play AIFF or DSD and some phones play ALAC as silence. ALAC and AIFF stay lossless. DSD is converted to 88.2 kHz PCM.

---

## 4. The queue

Open **Music Center**, then **Queue**.

- **Swipe** a song left or right to remove it.
- **Drag** the handle on the right to reorder.
- The buttons at the top **load a playlist**, **jump to the song that is playing**, and **clear the queue**.

**Play Next** and anything you add yourself always come before automatic suggestions. Songs added with Play Next show a badge in the queue, which stays after you close and reopen the app.

**Starting other music keeps what you added.** When you tap a song or play an artist, genre or playlist, its songs replace the queue. Songs you added yourself and have not heard yet stay, and play right after the song you started. **Undo** in the message puts the previous queue back. To empty the queue completely, use **clear the queue**.

**Automatic sources.** The row of buttons under the header decides what MusicMate adds when the queue runs low.

| Source | What it adds |
|:---|:---|
| **Manual** | Nothing. The queue only changes when you change it. Shuffle and repeat work in this mode. |
| **New** | Songs in the New category, which are songs not yet organized. |
| **Downloads** | Songs from your download folders, including ones you have heard. |
| **Discover** | Songs you have never finished playing in MusicMate. Counting starts from when you began using this version. |
| **Rediscover** | Songs you finished before but have not played for at least 30 days, oldest first. |
| **Playlist ▾** | Songs from a smart playlist or one of your own. |

An automatic source keeps up to 20 songs ready, adds them without interrupting what is playing, and never adds a song you removed. Shuffle and repeat stay off so the order is predictable. When there is nothing left to add, the queue says so instead of starting over.

**Loading a playlist** offers three choices: **Play All** starts the playlist and keeps the songs you added, as above, **+ Queue** adds the playlist to the end, and **Auto** makes it the automatic source.

Your queue, source and current song are kept when you close the app. Playback does not resume on its own.

---

## 5. Choosing where to play

<p align="center">
  <img src="screenshots/player-picker.png" width="32%" alt="Player picker">
</p>

Tap the player icon in Music Center to choose where music plays.

- **Network Streamers.** DLNA/UPnP players on your network or on the phone's hotspot, such as a HiBy, WiiM or Eversolo, shown with their address.
- **This Device.** The phone speaker, a USB DAC, or Bluetooth headphones. USB devices show *USB audio output*, or the format the DAC runs at, for example *USB 96 kHz / 32-bit*. MusicMate asks Android to run a USB DAC at each song's own sample rate when the DAC offers it, so a 96 kHz song reaches the DAC at 96 kHz instead of Android's usual 48 kHz, and 24-bit songs keep their full resolution. Songs at a rate the DAC doesn't offer, such as 44.1 kHz on some DACs, are converted by Android as usual. Android still mixes in other sounds and applies the volume, so this is high-resolution playback, not bit-perfect playback. Bluetooth devices show the codec, for example *Bluetooth · LDAC*.
- **Installed Music Apps.** Other players such as HiByMusic, Poweramp or UAPP. These need External Player Access.
- **Songs from other players.** Turn on **Show song from other players** in Settings to see what Poweramp, Neutron, USB Audio Player Pro or HiBy is playing in Music Center while MusicMate is open, with the player's name. It needs no notification access. Controls and MateTune stay with MusicMate's own playback.
- **Bluetooth / System Output…** opens Android's output panel to connect or switch Bluetooth devices.

The list keeps updating while it is open, so a player that has just been switched on appears without closing the picker. MusicMate also notices when you turn the phone's hotspot on or off, and finds players on the new network by itself.

If a network player refuses a song, for example a format it cannot play, MusicMate skips to the next one. After three refusals in a row it stops and leaves the queue as it is.

### MateTune

MateTune brings sound modes, headphone and speaker correction, and personal tuning together. It processes playback on this phone; it does not process playback on DLNA players. USB EQ requires your explicit choice for that DAC.

- **Tune a speaker.** Tap the MateTune chip in Now Playing, open **Manage MateTune**, then **Tune a speaker**, or use **MateTune** in the navigation drawer. Play through the car (Android Auto) or the speaker, sit where you usually listen, and follow the steps: a 10-second sweep plays through each side of the speaker in turn at five spots around your head while the phone listens. The centre spot counts for half the result, and MusicMate boosts less where the five spots disagree, because a dip that moves when you lean cannot be fixed by EQ. On the result, choose what the tuning aims for: **Car** adds bass and softens treble to carry over road noise, **Room** uses the extra bass and softer treble listeners preferred in a 2013 listening-room study, and **Flat** adds neither. Changing it refits the same sweeps, so you do not measure again. Each side gets its own correction; **Both**, **Left** and **Right** show them on the graph. The result also says whether one side waits a little so both reach you together, and whether the louder side plays quieter to match the other once each side's correction is on. If only one side made sound, one correction serves both. With a measurement microphone, choose it under **Measurement microphone**, then tap **Import calibration file** under **Microphone calibration** and pick the file that came with it; for a microphone pointing at the roof, use its 90 degree file. MusicMate leaves the microphone's own response out of every sweep and remembers the file for that microphone; **Remove** forgets it. In a car, park with the engine off or idling. Set the car's or speaker's own EQ to flat first. On phones that only offer the voice microphone the result is marked approximate, and MusicMate only cuts peaks up to 4 kHz, because that microphone is not accurate enough to boost by. After you save, tap **Start check** to play one more sweep from the centre spot with the tuning on; MusicMate compares it with your first centre sweep and shows **Check passed** when the change is within 3 dB of what was fitted. If noise drowned some frequencies, only the clean ones are checked and the result says **Reliable frequencies passed**. Tap **Skip check** to finish without it.
- **Pick a sound mode.** The chip shows the active speaker and mode, for example *MU-X · DRIVE*. Tap it to choose a mode, or to turn tuning off: **Reference** (the tuning target with nothing added, the audiophile choice), **Bass**, **Vocal**, **Drive**, **Relax** (softer highs, warm), **Focus** (voices set back for work or study), **Sleep** (soft treble, and loud moments are turned down so they don't wake you) or **Custom** (your own bass and treble, up to 4 dB each). Every mode works on every speaker. Each speaker remembers its own mode.
- **Several cars and speakers.** Each one you tune is listed in the dialog; tap one to switch. MusicMate follows where the music plays: a Bluetooth speaker's tuning turns on when music plays through that speaker, and a car's tuning turns on when music plays through Android Auto in that car. On the phone speaker, headphones or anything not tuned, **No correction** returns, so an EQ never follows you elsewhere. A speaker you pick by hand stays until the music moves to another output. To be recognised in Android Auto, tune the car while Android Auto is playing. With two tuned cars, MusicMate tells them apart by the Bluetooth link each car makes when the drive starts, so allow MusicMate's Nearby devices permission.
- **Headphones.** Use **Personal tuning** to adjust by listening, or import a correction profile for your exact model. The phone's microphone cannot measure headphones.

### Crossfeed and the Limiting light

- **Crossfeed.** In headphone tuning, **Crossfeed** blends a little of each side into the other, the way each ear hears both speakers in a room. Hard-panned old stereo recordings sound less tiring. It works on Bluetooth headphones and, once you allow processing, on a USB DAC, while tuning is on for that output. Each output remembers it. The tuning chip shows *Crossfeed* next to the profile while it is on.
- **Limiting.** While tuning is on, the tuning chip shows **Limiting** for a few seconds when MusicMate turned a peak down by more than 1 dB to keep it from distorting. A moment now and then is harmless. If it keeps lighting up with a bass boost or a high Pre-Amp Gain, lower one of them.
- **Peak protection.** Tuning looks slightly ahead to catch peaks between digital samples and turns both channels down together to keep the stereo balance. This adds about 6 ms at 48 kHz. Very loud recordings may play a little quieter; quieter passages are unchanged by the limiter. If loud passages sound flattened or seem to pump, reduce the EQ boost or Pre-Amp Gain. The protection applies while tuning is active, and also with tuning off when volume leveling and Prevent Clipping are enabled. The leveling controls show peak reduction in dB when protection intervenes.
- **Clipping.** The chip shows **Clipping** in red when a peak went past full scale and had to be cut. Lower the Pre-Amp Gain or turn on Prevent Clipping.

---

## 6. Streaming to other devices

MusicMate runs a DLNA media server on your phone, so other devices can browse and play your library directly. Audio is sent unchanged, with no transcoding.

**Server tab.** Music Center's Server tab shows whether the server is running, the network it is on and its port (9000). While music streams it shows live activity, for example `2 streams • 9.0 MB/s • 1,204 requests`.

- Tap **Stop** to turn the server off. It stays off, even after reopening the app, until you tap **Start**. Choosing a network player starts it again when needed.
- **Control apps** such as mConnect or BubbleUPnP see MusicMate as a media server. Browse your library there and play to any renderer, with full tags and cover art.
- **Web remote.** Open the address shown under *Web Interface & Remote*, for example `http://192.168.1.20:9000/index.html`, in a browser on the same network. **Open WebUI** and **Copy** help with that, and the QR code opens it on another phone.

Streaming works on home Wi-Fi and on the phone's own hotspot, including both at once. If you start the server before Wi-Fi or the hotspot is on, it waits and starts by itself when one comes up.

---

## 7. Song details and tags

<p align="center">
  <img src="screenshots/song-details.png" width="32%" alt="Song details">
  <img src="screenshots/tag-editor.png" width="32%" alt="Tag editor">
  <img src="screenshots/tech-info.png" width="32%" alt="Tech Info">
</p>

Press and hold a song to open its details. The screen shows the cover, quality and DR, the genre, and shortcuts to the same artist, album and folder. The play button on the cover plays the song. While that song plays, the button shows an equalizer; tap it, or **Open player** in the bar that appears, to go to Now Playing. From Now Playing, tap the info button beside the song title to come back to its details.

**Edit Song Info** opens the editor.

- Fields are grouped under **Song Info**: title, artist, album, album artist, genre, style, mood and more.
- Genre, Style, Mood and Origin open a list of ready-made choices. The current value is ticked, and typing filters the list. To give a song several genres, separate them with commas.
- **Save** lights up once something has changed. Back asks before discarding unsaved edits.
- **Tidy Tags** cleans up the tag text. Press and hold it to run the full clean-up.
- **From File** reads tags from the file name and its folders. **Source** shows the file name with its two parent folders, for example `Queen / A Night at the Opera / 11 - Bohemian Rhapsody`. Write a pattern with tokens such as `%artist%`, `%album%`, `%track%` and `%title%`, using `/` for each folder, as in `%artist%/%album%/%track% - %title%`. MusicMate picks a pattern that fits your files to start with, and the preview shows the tags each song will get before you apply them.

**Tech Info** shows a tag check (which important tags are present), ReplayGain loudness values, and embedded cover art size. **Reload Tags** reads the file again.

**More…** has further actions:

- **Add to Playlist…**
- **Search & Match Tags** looks the song up on MusicBrainz. Matches become unsaved edits you can review before saving.
- **Smart Clean & Format**
- **Analyze audio** shows the library DR measurement and scans the whole track for loudness (LUFS) and true peak. Open **Technical details** for the peak level and measurement notes. Peaks reaching full scale flag possible clipping; lower peaks do not prove an earlier master was unclipped. **Verify lossless source** opens the separate file-fidelity check. Analysis does not change the file or its tags; closing the screen cancels its scan.
- **Verify Lossless Quality** checks the top of the frequency spectrum for the marks that upsampling and lossy encoding leave. "Upsampled from 44.1 kHz" (or 48 kHz) means a hi-res file stops sharply at the CD (or 48 kHz) limit; "Lossy source" means the sound is cut off lower, as MP3 and AAC encoders do. "No sign of upsampling" and "No lossy cutoff found" mean neither mark was found, which does not prove a file is genuine: high-bitrate AAC can leave no mark, and many real recordings have little above 20 kHz. "Can't tell" means there is too little high-frequency sound to judge. MusicMate Pro adds the spectrum picture and the measurements.
- **Show in File Manager**
- **Search Song on Web**
- **Delete**

**Organize** moves the file into your Music folder, named from its tags:

```text
Music/<Album Artist>/<Album> (<quality>)/<track number> - <title>.<ext>
```

The artist is used when there is no album artist. The quality, such as Hi-Res or MQA, is added to the album folder for anything better than CD.

Each song in a list also has a **⋮** menu for quick actions: Play Now, Play Next, Add to Queue, Add to Playlist…, Go to Artist, Go to Album, Convert Format and Open in External App.

---

## 8. Working with many songs

To change several songs at once, set **When I tap a track** to **Edit tags** in [Settings](#10-settings). Then press and hold a song to start selecting, and tap more songs to add them. The bar at the top shows how many are selected and offers:

- **Edit Tags.** Change a field for every selected song at once. Fields that differ between songs are left alone unless you change them.
- **Add to Playlist**
- **Move Files**
- **Convert Files**
- **Delete**
- **Select All**

---

## 9. Audio quality and dynamic range

Each song shows a quality badge and a DR value.

- **Quality badges.**
  - `LOSSLESS` is 16-bit lossless at 44.1 or 48 kHz (CD quality).
  - `24-BIT` is 24-bit lossless at 44.1 to 88.2 kHz.
  - `HI-RES` is 24-bit at 96 kHz or higher.
  - `LOSSY` marks files encoded with lossy compression, such as MP3 or AAC.
  - `DSD` is Direct Stream Digital.
  - `MQA` marks MQA-encoded files. Expanded badges tell `MQA MASTER` from `MQA STUDIO`, and show the original sample rate when the file records it.
- **DR (dynamic range)** measures how much the music breathes between quiet and loud. Higher is better: green is 13 and above, gold is 8 to 12, and orange is below 8. Heavily compressed modern masters often score DR5 to DR7.

The [Music Quality Guide](MUSIC_QUALITY_GUIDE.md) explains bit depth, sample rate and dynamic range in more detail.

---

## 10. Settings

<p align="center">
  <img src="screenshots/settings.png" width="32%" alt="Settings">
</p>

- **When I tap a track.**
  - **Play tracks** (default): tap plays, and press and hold opens the details.
  - **Edit tags**: tap opens the details, and press and hold starts selecting several songs.
- **Loudness Leveling Mode** evens out volume between songs using ReplayGain or EBU R128 tags. **Track** levels every song. **Album** keeps the loudness differences within an album.
  - **Target loudness** sets how loud leveled songs play. **−14 LUFS, streaming** (the default) matches streaming services and turns loud songs down less. **−18 LUFS, ReplayGain** is the ReplayGain standard and leaves more headroom. For songs without valid ReplayGain tags, **Tracks without ReplayGain** defaults to **Leave unchanged**. **Estimate attenuation** instead assumes a −9 LUFS master and only turns it down; measuring loudness gives an accurate gain. Invalid or nonfinite gain tags are ignored.
  - **Use quality preset** selects Album mode, −18 LUFS, 0 dB preamp, clipping protection on, and untagged tracks unchanged. It changes settings only when tapped.
  - **Pre-Amp Gain** raises or lowers the result.
  - **Prevent Clipping** uses saved peak tags to limit gain so a track's peak stays about 2.2 dB below full scale, where the live true-peak limiter starts, and that limiter catches the rest, even with tuning off. It may reduce loud passages. This protects MusicMate’s output; later device processing can still distort.
  - MusicMate applies leveling to the audio itself, before any headphone or car tuning, and keeps Android's volume at full. 16-bit songs are sent to Android as 24-bit to reduce rounding error when gain changes.
  - **Measure loudness while charging** writes ReplayGain tags into songs that have none, in hourly runs while the phone charges. To tag songs now, select them (with **Edit tags** as the tap action) and choose **Measure loudness** from the selection menu. Selecting a whole album also writes album gain.
- **MateTune** lists the cars and speakers you have tuned, with the date and how the check went. Choose the active one, rename one with the pencil button (its Bluetooth name stays visible underneath), delete one, or tune another. See [MateTune](#matetune).
- **Display options.**
  - Show storage use in the menu.
  - Show track numbers before titles.
  - Scroll the list to the playing song automatically.
  - Match similar songs by title and artist, or by title only.
  - Keep the screen awake in the Studio Console.
- **App update** (GitHub version only) checks the MusicMate releases on GitHub once a day when you open the app. When a newer version exists, the menu shows **Settings · Update available**. Tap **Download**, then **Install**, and confirm in Android. The first time, Android asks you to allow MusicMate to install apps. Your library and settings stay. Turn off **Check for updates once a day** to check only when you tap **Check for updates**.

---

## 11. Troubleshooting

**A network player does not appear.**

1. Check that the player is on the same Wi-Fi as the phone, or connected to the phone's hotspot.
2. Make sure the server is running in Music Center's Server tab.
3. On Android 17, check that MusicMate has **Local network access** in Android Settings > Apps > MusicMate > Permissions.
4. Leave the picker open for a few seconds. New players appear by themselves.

**The header says Analyzing for a long time.** After a first scan MusicMate measures every track, which takes a while on a large library. You can keep using the app. Progress is kept if it stops, and it continues later.

**A song shows `--` instead of a DR value.** It has not been analyzed yet. DSD files currently never get a DR value, because Android has no DSD decoder.

**Tags changed in another app do not show.** Run **Full Rescan** from **Music Folders & Scan**.

**The app will not install from GitHub.** Releases before 3.24.0 were unsigned and cannot be installed. If you have MusicMate from another source, uninstall it once and install the latest release. Uninstalling removes the library and settings, so plan to rescan.

**Something crashed.** Open **Diagnostics** from the menu and include what it shows when you report the problem.

### Comparing DSP presets

- **Gentle V** offers a lighter headphone contour: +2.5 dB bass and treble, −1 dB mids. The existing V-shape remains available.
- The headphone **Vocal** preset adds vocal body around 1 kHz. The playback **Vocal** mode adds presence around 2.5 kHz. These adjustments combine when both are selected.
- **Compare levels** switches between your selected mode and correction alone. Both use the quieter estimated level, so comparison never adds gain. This is a 48 kHz pink-spectrum EQ estimate, not a measurement of the song’s loudness. Night listening and crossfeed stay selected. Ending comparison, changing settings or outputs, dismissing tuning, or backgrounding the app restores normal playback settings.
- **Response curve** shows the combined correction and sound mode for each ear (gold left, grey right), plus headroom attenuation. The curve previews EQ at 48 kHz before headroom and balance; crossfeed and Night listening are not plotted. Actual playback calculates headroom at the output sample rate.

### Opening MateTune

Tap the MateTune equalizer shortcut in Now Playing for **MateTune · Quick**. Use **Manage MateTune** to open the full module, or choose **MateTune** from the navigation drawer. **Sound modes** choose a playback character; **Personal tuning** creates your own listening adjustments. Rebranding does not change saved profiles, presets, or audio processing.

### Quiet listening

In MateTune, enable **Quiet listening** when music sounds thin at a low listening volume. Adjust **Strength** for gentle bass and treble compensation; switching it on starts at 50%. It is off by default and saved for the output. At full strength it adds a 4 dB bass shelf around 100 Hz and a 1 dB treble shelf around 6 kHz, with automatic EQ headroom protection.

This is a manual tone adjustment: MusicMate cannot infer acoustic listening volume from the phone or an external amplifier. Reduce strength or turn it off at higher volumes. ReplayGain still levels tracks, while **Night listening** reduces loud passages; both work independently of Quiet listening. MateTune bypass and USB consent still apply.
