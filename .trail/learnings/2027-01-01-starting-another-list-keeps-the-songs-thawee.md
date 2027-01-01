---
title: Starting another list keeps the songs the user added to the queue
author: Thawee
date: 2027-01-01
branch: play-storage
cost: { minutes: 51, tokens: 298173 }
id: l-374b69b0
scope: repo
status: active
src: agent
touches:
  - CHANGELOG.md
  - RELEASE_NOTES.md
  - app/build.gradle
  - ".github/workflows/release.yml"
  - README.md
  - app/src/github/AndroidManifest.xml
  - app/src/github/java/apincer/android/mmate/update/AppUpdates.kt
  - app/src/github/java/apincer/android/mmate/update/Updates.kt
  - app/src/github/res/values/strings_update.xml
  - app/src/main/java/apincer/android/mmate/service/MusicMateServiceImpl.java
---

## Decided
- The user chose to keep songs they added (Play Next, Add to Queue) when another song, artist or playlist is started, because one tap silently erased a hand-built queue.
- In the code: `QueueManager.playFrom` keeps `addedIds`, the added tracks that have not started playing, directly after the started track. Use it for every user action that starts a list, in `MainViewModel`, `QueuePage` and `BaseServer`. `setPlayingQueue` replaces everything and is for probes only.
## Tried and ruled out
- Keeping only tracks after the current index: a song added to an empty queue sits at the current index without ever having played, so it would be lost.
