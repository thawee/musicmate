---
title: HiBy R3 missing from DLNA output list
author: Thawee
date: 2026-12-09
branch: play-storage
cost: { minutes: 1, tokens: 1458 }
id: l-c6827a73
scope: repo
status: active
src: agent
---

The HiBy R3 vanished from the output list while mConnect on an iPad still showed it. Its description and SCPDs parse cleanly with the Android jUPnP 3.0.5 binders, and its HTTP answers in under 100 ms from the phone. The phone log showed 'Dropping renderer HiBy R3: no answer to two liveness checks' next to 'sendto failed: EPERM', and dumpsys netpolicy showed blocked=APP_BACKGROUND for MusicMate: Android 16 blocks a background app's sockets while Wi-Fi stays up, so isServerNetworkAvailable does not catch it. The root cause is Android 16 itself, not media3: system_server's MediaSessionService logs setFgsInactiveLocked 10 minutes after the session stops playing (media_session_temp_user_engaged_duration_ms, default 600000), and ActiveServices then demotes the playback service; about a minute later Android stops it as idle and its onDestroy stops the server. Three attempts inside the playback service failed on the API 36 emulator: passing startInForegroundRequired=true to super (media3's own notification callback checks shouldRunInForeground with a hard-coded false), routing the paused player to MusicMate's notification, and adding connectedDevice back 2 s after the pause (types were 0x12, yet setFgsInactiveLocked still demoted it at +10 min). The fix is a separate MediaServerForegroundService: connectedDevice type only, its own non-media notification (id 2), started by the user's server start and stopped by their stop or a start ERROR. It deliberately does not follow the hub's STOPPED: the hub stops itself on network loss and restarts when the network returns, possibly while the phone sleeps, and Android refuses a foreground start from the background then. The platform rule leaves it alone, so the uid stays at procState FGS with no network block; verified on the emulator at +11 min and after forced deep idle. The cost is a second notification whenever the server is on. Treating EPERM/EACCES as BLOCKED in the liveness probe is only a guard. The Mac cannot be used to watch SSDP here: its firewall stealth mode drops all incoming SSDP, so use the phone (adb logcat, dumpsys netpolicy) instead.
