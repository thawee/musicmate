package apincer.android.mmate.service;

import static apincer.android.mmate.service.MediaNotificationBuilder.updateNotification;

import android.app.ForegroundServiceStartNotAllowedException;
import android.app.Notification;
import android.app.Service;
import androidx.media3.session.MediaLibraryService;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaSession;
import androidx.media3.session.DefaultMediaNotificationProvider;
import apincer.android.mmate.R;
import androidx.media3.session.MediaLibraryService.MediaLibrarySession;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import apincer.android.mmate.utils.AudioOutputHelper;
import apincer.music.core.Constants;
import apincer.music.core.playback.AudioStreamCacheManager;
import apincer.music.core.playback.DMRPlayer;
import apincer.music.core.playback.ExternalAndroidPlayer;
import apincer.music.core.playback.PlaybackState;
import apincer.music.core.playback.RendererVolume;
import apincer.music.core.repository.QueueManager;
import apincer.music.core.model.Track;
import apincer.music.core.playback.spi.PlaybackCallback;
import apincer.music.core.playback.spi.PlaybackService;
import apincer.music.core.playback.spi.PlaybackTarget;
import apincer.music.core.repository.TagRepository;
import apincer.music.core.server.spi.MediaServerHub;
import apincer.music.core.service.spi.MusicMateServiceBinder;
import apincer.music.core.utils.ApplicationUtils;
import apincer.music.core.utils.NetworkUtils;
import dagger.hilt.android.AndroidEntryPoint;
import java.util.function.Consumer;

import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlow;
import kotlinx.coroutines.flow.StateFlowKt;

/**
 * Media session monitoring service that:
 * 1. Discovers local audio output and network renderers
 * 2. Controls local playback and network players (RopieeeXL, WiiM)
 * 3. Coordinates playback state across local and network targets
 * 4. Manages playing queue for streaming player playback
 *
 * Control vs monitor is decided by the target: MusicMate drives local ExoPlayer playback and
 * DLNA renderers the user chose (isControllable), follows other Android apps through their
 * media session, and only follows passive HTTP streams (browsers, renderers driven by other
 * control points); see PLAYBACK_ARCHITECTURE.md.
 */
@AndroidEntryPoint
public class MusicMateServiceImpl extends MediaLibraryService implements PlaybackService {
    private static final String TAG = "MusicMateServiceImpl";

    public static final String CHANNEL_ID = "musicmate_service_channel";
    public static final int SERVICE_ID = 1;
    private static final long RESUME_END_MARGIN_MS = 5_000;
    private static final String LIBRARY_ROOT_ID = "root";



    public static final String SERVER_STATUS_NO_WIFI = "No Network"; // Red circle for Offline
    // Used as a prefix for the dynamic SSID
    public static final String SERVER_STATUS_ONLINE_PREFIX = "Online"; // Green circle for Online
    public static final String SERVER_STATUS_OFFLINE = "Offline"; // Red circle for Offline

    public static final String SERVER_STATUS_CAST_PREFIX = "Cast"; // Green circle for Online

    @Inject
    TagRepository tagRepos;

    @Inject
    MediaServerHub mediaHub;

    @Inject
    QueueManager queueManager;

    private AndroidPlayerController androidPlayer;
    private MediaLibrarySession mediaLibrarySession;
    /** The session's player for local playback; a renderer target swaps in {@link #rendererSessionPlayer}. */
    private QueueAwareSessionPlayer sessionPlayer;
    private RendererSessionPlayer rendererSessionPlayer;
    private final List<AutoCloseable> rendererSessionFeeds = new java.util.ArrayList<>();


    // Kotlin coroutines scope for this Android Service (used for cleanup)
    private final kotlinx.coroutines.Job serviceJob = kotlinx.coroutines.SupervisorKt.SupervisorJob(null);

    private final MutableStateFlow<apincer.music.core.playback.PlaybackState> playbackStateFlow =
            StateFlowKt.MutableStateFlow(new apincer.music.core.playback.PlaybackState());
    private final MutableStateFlow<Optional<Track>> currentTrackFlow =
            StateFlowKt.MutableStateFlow(Optional.empty());
    private final MutableStateFlow<Optional<PlaybackTarget>> currentPlayerFlow =
            StateFlowKt.MutableStateFlow(Optional.empty());
    private final MutableStateFlow<List<Track>> playingQueueFlow =
            StateFlowKt.MutableStateFlow(new ArrayList<>());

    // Expose as StateFlow for external read-only access
    public StateFlow<apincer.music.core.playback.PlaybackState> getPlaybackStateFlow() { return playbackStateFlow; }
    public StateFlow<Optional<Track>> getCurrentTrackFlow() { return currentTrackFlow; }
    public StateFlow<Optional<PlaybackTarget>> getCurrentPlayerFlow() { return currentPlayerFlow; }

    private volatile String controlledPlayerTargetId;
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "MM:QueueTimer"));
    private ScheduledFuture<?> nextTrackTask;
    private static final String DRIVE_MOOD_UUID = "mood-drive";
    private final ScheduledExecutorService smartQueueWorker =
            Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "MM:SmartQueue"));
    private ScheduledFuture<?> preloadTask;
    private ScheduledFuture<?> dmrStartupTimeoutTask;
    private ScheduledFuture<?> trackStartTask;

    private volatile boolean acceptingHistory = true;
    private final java.util.concurrent.ExecutorService historyWriter = Executors.newSingleThreadExecutor(
            r -> new Thread(r, "MM:ListeningHistory"));
    private final apincer.music.core.playback.ListeningHistoryTracker historyTracker =
            new apincer.music.core.playback.ListeningHistoryTracker(event -> {
                if (!acceptingHistory) return;
                try {
                    historyWriter.execute(() -> {
                        try { tagRepos.getDbHelper().recordListeningEvent(event); }
                        catch (Exception e) { Log.e(TAG, "Unable to persist listening history", e); }
                    });
                } catch (java.util.concurrent.RejectedExecutionException ignored) {
                    // Service teardown won the race with a final callback.
                }
            });

    private volatile long lastPreloadedTrackId = -1;

    /** Track left paused when the user switched to a target that has nothing loaded yet. */
    private static final class PendingResume {
        final String targetId;
        final Track track;
        final long positionMs;

        PendingResume(String targetId, Track track, long positionMs) {
            this.targetId = targetId;
            this.track = track;
            this.positionMs = positionMs;
        }
    }

    private volatile PendingResume pendingResume;
    private final java.util.concurrent.atomic.AtomicBoolean preloadRecheckPending = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile long lastPlaybackTrackId = -1;

    // The Service is now the single source of truth for its status.
    private final MutableLiveData<MediaServerHub.ServerStatus> statusLiveData = new MutableLiveData<>(MediaServerHub.ServerStatus.STOPPED);
    /** The hub's own status (STARTING, RUNNING, CAST, STOPPED, ERROR), mirrored into statusLiveData. */
    private androidx.lifecycle.LiveData<MediaServerHub.ServerStatus> hubStatus;
    private final androidx.lifecycle.Observer<MediaServerHub.ServerStatus> hubStatusMirror = statusLiveData::setValue;

    private androidx.lifecycle.Observer<MediaServerHub.ServerStatus> statusObserver;

    private final PlaybackCallback playbackCallback = new PlaybackCallback() {

        @Override
        public void onMediaTrackChanged(Track metadata) {
            MusicMateServiceImpl.this.onMediaTrackChanged(metadata);
        }

        @Override
        public void onMediaTrackChanged(String title, String artist, String album, long duration) {
            scheduler.execute(() -> {
                Track song = tagRepos.findMusic(title, artist, album);
                if (song != null) {
                    onMediaTrackChanged(song);
                }
            });
        }

        @Override
        public void onPlaybackStateChanged(apincer.music.core.playback.PlaybackState state) {
            apincer.music.core.playback.PlaybackState current = getPlaybackStateFlow().getValue();
            if (state != null && state.currentTrack == null && current != null) {
                state.currentTrack = current.currentTrack; // Preserve track if missing from callback state
            }
            MusicMateServiceImpl.this.onPlaybackStateChanged(state);
        }

        @Override
        public void onPlaybackCompleted() {
            advanceQueue(false);
        }

        @Override
        public void onNaturalTrackEnd() {
            if (acceptingHistory) historyTracker.naturalEnd(android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis());
        }

        @Override
        public void onPlaybackStateTimeElapsedSeconds(long elapsedSeconds) {
            onPlaybackStateElapsedTime(elapsedSeconds);
        }
    };

    private final BroadcastReceiver becomingNoisyReceiver = new AudioOutputReceiver();

    final class AudioOutputReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent != null ? intent.getAction() : null;
            if (android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(action)) {
                if (isPlaying() && isLocalTarget()) {
                    Log.d(TAG, "Audio output becoming noisy. Auto-pausing local playback.");
                    pausePlayer();
                }
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                // An ACL disconnect may be unrelated to the active output (for example Android Auto).
                AudioOutputHelper.clearCachedBluetoothCodec();
                AudioOutputHelper.refreshBluetoothCodecStatus(context);
                refreshLocalOutput();
            } else if ("android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED".equals(action)) {
                Log.d(TAG, "Bluetooth codec configuration changed.");
                try {
                    if (intent != null) {
                        try {
                            intent.setExtrasClassLoader(BluetoothProfile.class.getClassLoader());
                        } catch (Exception ignored) {}
                    }
                    Object codecStatus = null;
                    if (intent != null) {
                        if (Build.VERSION.SDK_INT >= 33) { // Build.VERSION_CODES.TIRAMISU
                            try {
                                Class<?> clazz = Class.forName("android.bluetooth.BluetoothCodecStatus");
                                java.lang.reflect.Method getParcelableExtraMethod = Intent.class.getMethod("getParcelableExtra", String.class, Class.class);
                                codecStatus = getParcelableExtraMethod.invoke(intent, "android.bluetooth.extra.CODEC_STATUS", clazz);
                            } catch (Exception ignored) {}
                        }
                        if (codecStatus == null) {
                            try {
                                codecStatus = intent.getParcelableExtra("android.bluetooth.extra.CODEC_STATUS");
                            } catch (Exception ignored) {}
                        }
                        if (codecStatus == null) {
                            try {
                                codecStatus = intent.getParcelableExtra("android.bluetooth.a2dp.extra.CODEC_STATUS");
                            } catch (Exception ignored) {}
                        }
                        if (codecStatus == null && intent.getExtras() != null) {
                            try {
                                android.os.Bundle bundle = intent.getExtras();
                                for (String key : bundle.keySet()) {
                                    Object val = bundle.get(key);
                                    if (val != null && (val.getClass().getName().contains("CodecStatus") || String.valueOf(val).contains("mCodecConfig") || String.valueOf(val).contains("codecConfig"))) {
                                        codecStatus = val;
                                        break;
                                    }
                                }
                            } catch (Exception ignored) {}
                        }
                    }

                    if (codecStatus != null) {
                        AudioOutputHelper.parseCodecStatus(codecStatus);
                    } else {
                        AudioOutputHelper.refreshBluetoothCodecStatus(context);
                    }
                } catch (Exception ignored) {
                    AudioOutputHelper.refreshBluetoothCodecStatus(context);
                }
                refreshLocalOutput();
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                Log.d(TAG, "Bluetooth device connected.");
                AudioOutputHelper.refreshBluetoothCodecStatus(context);
                refreshLocalOutput();
                android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
                mainHandler.postDelayed(() -> {
                    AudioOutputHelper.refreshBluetoothCodecStatus(context);
                    refreshLocalOutput();
                }, 1000);
            }
        }
    }

    private PlaybackTarget getActivePlayer() {
        return currentPlayerFlow.getValue().orElse(null);
    }

    private boolean isLocalTarget() {
        PlaybackTarget player = getActivePlayer();
        return player != null && ExternalAndroidPlayer.LOCAL_TARGET_ID.equals(player.getTargetId());
    }

    /**
     * Media3 owns the notification only while the session's player has something loaded: the local player, or a
     * driven DLNA renderer. An idle or empty player would make Media3 show a stale track or remove the
     * notification and leave the foreground, so MediaNotificationBuilder keeps it then, as it does for a
     * monitored stream or a player MusicMate does not drive.
     */
    @OptIn(markerClass = UnstableApi.class)
    @Override
    public void onUpdateNotification(@NonNull MediaSession session, boolean startInForegroundRequired) {
        androidx.media3.common.Player player = session.getPlayer();
        if (player.getPlaybackState() != androidx.media3.common.Player.STATE_IDLE && !player.getCurrentTimeline().isEmpty()) {
            MediaNotificationBuilder.cancelPending();
            super.onUpdateNotification(session, startInForegroundRequired);
        } else {
            updateNotification(getApplicationContext(), getNowPlayingSong(), getActivePlayer(), mediaHub.getStatus().getValue(), isPlaying(),
                    !isMonitoredStream(getActivePlayer()));
        }
    }

    /**
     * Runs on the main thread. Gives the session the active target's player, shows the renderer's state on it,
     * then lets {@link #onUpdateNotification} decide who posts the notification. Safe to repeat.
     */
    @OptIn(markerClass = UnstableApi.class)
    private void refreshSession() {
        if (mediaLibrarySession == null) {
            updateNotification(getApplicationContext(), getNowPlayingSong(), getActivePlayer(), mediaHub.getStatus().getValue(), isPlaying(),
                    !isMonitoredStream(getActivePlayer()));
            return;
        }
        // No target yet (a cold start from a headset key or the resume card) keeps ExoPlayer, which resumption loads into
        androidx.media3.common.Player wanted = getActivePlayer() == null || isLocalTarget() ? sessionPlayer : rendererSessionPlayer;
        if (mediaLibrarySession.getPlayer() != wanted) mediaLibrarySession.setPlayer(wanted);
        refreshRendererSession();
        triggerNotificationUpdate();
    }

    private void postSessionRefresh() {
        androidx.core.content.ContextCompat.getMainExecutor(this).execute(this::refreshSession);
    }

    /** Runs on the main thread. The renderer player shows the playback state only while MusicMate drives a renderer. */
    private void refreshRendererSession() {
        if (rendererSessionPlayer == null) return;
        PlaybackTarget target = getActivePlayer();
        boolean driven = target != null && isControllable(target);
        rendererSessionPlayer.show(driven ? playbackStateFlow.getValue() : null, rendererVolumeFlow.getValue());
    }

    private List<androidx.media3.session.CommandButton> queueModeButtons = List.of();

    /** Runs on the main thread. Republishes the Shuffle and Repeat buttons only when they change. */
    @OptIn(markerClass = UnstableApi.class)
    private void refreshQueueModeButtons() {
        if (mediaLibrarySession == null || queueManager == null) return;
        List<androidx.media3.session.CommandButton> buttons = QueueModeControls.buttons(
                this, queueManager.getSource(), queueManager.isShuffle(), queueManager.getRepeatMode());
        if (buttons.equals(queueModeButtons)) return;
        queueModeButtons = buttons;
        mediaLibrarySession.setMediaButtonPreferences(buttons);
    }

    private void refreshLocalOutput() {
        // Rebuild the local output without registering other Android apps.
        addLocalPlaybackTarget(null, true);

        // Always register default Local Audio Output target
        apincer.android.mmate.utils.AudioOutputHelper.Device outDev = 
                apincer.android.mmate.utils.AudioOutputHelper.getOutputDevice(getApplicationContext(), null);
        String localName = "Local Device";
        String localDesc = "System Audio Output";
        if (outDev != null) {
            if (outDev.getName() != null && !outDev.getName().isEmpty()) {
                localName = outDev.getName();
            }
            if (outDev.getDescription() != null && !outDev.getDescription().isEmpty()) {
                localDesc = outDev.getDescription();
            }
        }
        
        PlaybackTarget localTarget = ExternalAndroidPlayer.Factory.createLocalTarget(
                getApplicationContext(), localName, localDesc);
        if (localTarget != null) {
            addLocalPlaybackTarget(localTarget, false);
        }

        if (!currentPlayerFlow.getValue().isPresent()) {
            String lastPlayerId = apincer.music.core.Settings.getLastPlayerTargetId(getApplicationContext());
            if (lastPlayerId != null && !lastPlayerId.isEmpty()) {
                switchPlayer(lastPlayerId, true);
                if (!currentPlayerFlow.getValue().isPresent() && lastPlayerId.startsWith("uuid:")) {
                    // It's a DLNA target that hasn't been discovered yet.
                    // Create a placeholder target so we don't fallback to localTarget immediately.
                    PlaybackTarget dummy = apincer.music.core.playback.DMRPlayer.Factory.create(lastPlayerId, "Scanning for players…", "");
                    switchPlayer(dummy, true);

                    // Schedule safety fallback to local target if previous DLNA renderer does not appear
                    if (dmrStartupTimeoutTask != null) {
                        dmrStartupTimeoutTask.cancel(false);
                    }
                    dmrStartupTimeoutTask = scheduler.schedule(() -> {
                        android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
                        mainHandler.post(() -> {
                            if (currentPlayerFlow.getValue().isPresent()) {
                                PlaybackTarget cur = currentPlayerFlow.getValue().get();
                                if (cur.isStreaming() && "Scanning for players…".equals(cur.getDisplayName())) {
                                    Log.i(TAG, "DLNA target discovery timed out (8s) → falling back to local playback target");
                                    // A renderer that is off for one start stays the listener's choice for the next
                                    switchPlayerKeepingChoice(localTarget);
                                }
                            }
                        });
                    }, 8, TimeUnit.SECONDS);
                }
            }
            if (!currentPlayerFlow.getValue().isPresent()) {
                switchPlayer(localTarget, true);
            }
        }

        Log.d(TAG, "Updated available targets: " + getPlaybackTargets().size());
    }

    // ==================== Service Lifecycle ====================

    private static volatile MusicMateServiceImpl activeInstance;

    /** Pauses active local or driven DLNA playback when tests or calibration need quiet audio output. */
    public static void pauseIfPlaying() {
        MusicMateServiceImpl instance = activeInstance;
        if (instance == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            MusicMateServiceImpl current = activeInstance;
            if (current != null && current.isPlaying()) {
                current.pausePlayer();
            }
        });
    }

    /** Notifies a running service of deleted tracks without promoting it to a mediaPlayback foreground service. */
    public static void notifyTracksDeleted(long[] trackIds) {
        if (trackIds == null || trackIds.length == 0) return;
        MusicMateServiceImpl instance = activeInstance;
        if (instance == null) return;
        instance.onDeletionNotice(trackIds);
    }

    /** Notifies a running service that a track file moved without promoting it to a mediaPlayback foreground service. */
    public static void notifyTrackMoved(long trackId) {
        if (trackId == -1) return;
        MusicMateServiceImpl instance = activeInstance;
        if (instance == null) return;
        instance.onTrackMoved(trackId);
    }

    @OptIn(markerClass = UnstableApi.class)
    @Override
    public void onCreate() {
        super.onCreate();
        activeInstance = this;
        // Queue edits and Repeat/Shuffle changes can make the preloaded gapless follower stale
        queueManager.setQueueChangeListener(() -> {
            if (preloadRecheckPending.compareAndSet(false, true)) {
                scheduler.execute(this::revalidatePreloadedNext);
            }
            androidx.core.content.ContextCompat.getMainExecutor(this).execute(this::refreshQueueModeButtons);
        });

        try {
            // Only call it ONCE based on the Android version
            // Playback only; MediaServerForegroundService keeps the media server in the foreground
            startForeground(SERVICE_ID, createInitialNotification(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } catch (Exception e) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e instanceof ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "Service bound in background. Cannot elevate to Foreground. Running silently.");
            } else if (e instanceof SecurityException) {
                Log.w(TAG, "Lacking permissions for foreground start. Running silently.");
            } else {
                Log.e(TAG, "Unexpected error starting foreground service", e);
            }
        }

        statusObserver = status -> {
            refreshSession();
            syncServerForeground(status);
        };
        getStatusLiveData().observeForever(statusObserver);
        // Async start results, failures and network-loss stops come from the hub itself
        if (mediaHub != null) {
            hubStatus = androidx.lifecycle.FlowLiveDataConversions.asLiveData(mediaHub.getStatus());
            hubStatus.observeForever(hubStatusMirror);
        }

        // Local playback controller
        androidPlayer = new AndroidPlayerController(getApplicationContext());
        
        // Initialize MediaLibrarySession for Media3
        if (androidPlayer.getInternalExoPlayer() != null) {
            // Session Next/Previous (notification, lock screen, headset) follow the MusicMate queue
            sessionPlayer = new QueueAwareSessionPlayer(
                    androidPlayer.getInternalExoPlayer(),
                    this::skipToNextInQueue,
                    this::skipToPrevious,
                    () -> queueManager != null && queueManager.isShuffle(),
                    () -> {
                        if (queueManager == null) return androidx.media3.common.Player.REPEAT_MODE_OFF;
                        return switch (queueManager.getRepeatMode()) {
                            case ALL -> androidx.media3.common.Player.REPEAT_MODE_ALL;
                            case ONE -> androidx.media3.common.Player.REPEAT_MODE_ONE;
                            default -> androidx.media3.common.Player.REPEAT_MODE_OFF;
                        };
                    },
                    this::setShuffleMode,
                    mode -> setRepeatMode(mode == androidx.media3.common.Player.REPEAT_MODE_ALL ? "ALL"
                            : mode == androidx.media3.common.Player.REPEAT_MODE_ONE ? "ONE" : "OFF"),
                    this::consumePendingLocalResume);
            mediaLibrarySession = new MediaLibrarySession.Builder(this, sessionPlayer, new MediaLibrarySession.Callback() {
                @Override
                public MediaSession.ConnectionResult onConnect(MediaSession session, MediaSession.ControllerInfo controller) {
                    androidx.media3.session.SessionCommands sessionCommands = QueueModeControls.withQueueModes(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS);
                    if (getPackageName().equals(controller.getPackageName())) {
                        return new MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                                .setAvailableSessionCommands(sessionCommands).build();
                    }
                    if (!controller.isTrusted()) {
                        // Other apps keep transport controls but cannot load their own URIs into the player
                        return new MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                                .setAvailablePlayerCommands(withoutMediaItemLoading(
                                        MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS))
                                .build();
                    }
                    // Trusted controllers (SystemUI lockscreen, Android Auto, Bluetooth AVRCP) keep seek commands
                    return new MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                            .setAvailableSessionCommands(sessionCommands)
                            .setAvailablePlayerCommands(withoutMediaItemLoading(
                                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)).build();
                }

                @Override
                public ListenableFuture<androidx.media3.session.SessionResult> onCustomCommand(
                        MediaSession session, MediaSession.ControllerInfo controller,
                        androidx.media3.session.SessionCommand command, android.os.Bundle args) {
                    if (QueueModeControls.TOGGLE_SHUFFLE.customAction.equals(command.customAction)) {
                        setShuffleMode(!queueManager.isShuffle());
                    } else if (QueueModeControls.CYCLE_REPEAT.customAction.equals(command.customAction)) {
                        setRepeatMode(QueueModeControls.next(queueManager.getRepeatMode()).name());
                    } else {
                        return MediaLibrarySession.Callback.super.onCustomCommand(session, controller, command, args);
                    }
                    refreshQueueModeButtons();
                    return com.google.common.util.concurrent.Futures.immediateFuture(
                            new androidx.media3.session.SessionResult(androidx.media3.session.SessionResult.RESULT_SUCCESS));
                }

                @Override
                public boolean onMediaButtonEvent(MediaSession session, MediaSession.ControllerInfo controller, Intent intent) {
                    android.view.KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent.class);
                    if (key != null && key.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                        androidPlayer.note("media button " + android.view.KeyEvent.keyCodeToString(key.getKeyCode()) + " from " + sender(controller));
                    }
                    return MediaLibrarySession.Callback.super.onMediaButtonEvent(session, controller, intent);
                }

                @Override
                public int onPlayerCommandRequest(MediaSession session, MediaSession.ControllerInfo controller, int command) {
                    String name = switch (command) {
                        case androidx.media3.common.Player.COMMAND_PLAY_PAUSE -> "play/pause";
                        case androidx.media3.common.Player.COMMAND_STOP -> "stop";
                        case androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT, androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> "next";
                        case androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS, androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> "previous";
                        default -> null;
                    };
                    if (name != null) androidPlayer.note("session " + name + " from " + sender(controller));
                    return MediaLibrarySession.Callback.super.onPlayerCommandRequest(session, controller, command);
                }

                /** Notification taps, and a key that had to start the app, reach the session under MusicMate's own package. */
                private String sender(MediaSession.ControllerInfo controller) {
                    return getPackageName().equals(controller.getPackageName())
                            ? "MusicMate (its notification, or a key that started it)" : controller.getPackageName();
                }

                /** Older media clients, such as the system's resume card, refuse a library without a root. */
                @Override
                public ListenableFuture<androidx.media3.session.LibraryResult<androidx.media3.common.MediaItem>> onGetLibraryRoot(
                        MediaLibrarySession session, MediaSession.ControllerInfo browser, @Nullable MediaLibraryService.LibraryParams params) {
                    androidx.media3.common.MediaMetadata folder = new androidx.media3.common.MediaMetadata.Builder()
                            .setIsBrowsable(true).setIsPlayable(false).build();
                    return com.google.common.util.concurrent.Futures.immediateFuture(androidx.media3.session.LibraryResult.ofItem(
                            new androidx.media3.common.MediaItem.Builder().setMediaId(LIBRARY_ROOT_ID).setMediaMetadata(folder).build(), params));
                }

                /** The root holds only the song Play would resume, which the resume card shows; there is nothing to browse. */
                @Override
                public ListenableFuture<androidx.media3.session.LibraryResult<com.google.common.collect.ImmutableList<androidx.media3.common.MediaItem>>> onGetChildren(
                        MediaLibrarySession session, MediaSession.ControllerInfo browser, String parentId, int page, int pageSize,
                        @Nullable MediaLibraryService.LibraryParams params) {
                    SettableFuture<androidx.media3.session.LibraryResult<com.google.common.collect.ImmutableList<androidx.media3.common.MediaItem>>> result = SettableFuture.create();
                    queueManager.whenLoaded(() -> {
                        Track track = getNowPlayingSong();
                        if (track == null) track = queueManager.getCurrentTrack();
                        com.google.common.collect.ImmutableList<androidx.media3.common.MediaItem> items =
                                track == null || !LIBRARY_ROOT_ID.equals(parentId) || page > 0
                                        ? com.google.common.collect.ImmutableList.of()
                                        : com.google.common.collect.ImmutableList.of(resumeItem(track));
                        result.set(androidx.media3.session.LibraryResult.ofItemList(items, params));
                    });
                    return result;
                }

                @Override
                public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(
                        MediaSession session, MediaSession.ControllerInfo controller, boolean isForPlayback) {
                    return resumeFromQueue(isForPlayback);
                }
            })
                .setBitmapLoader(new androidx.media3.session.CacheBitmapLoader(
                        new TrackArtworkLoader(this, id -> tagRepos.findById(id))))
                .build();
            // Registered now, not when a controller first binds, so triggerNotificationUpdate reaches it
            addSession(mediaLibrarySession);
            refreshQueueModeButtons();
            rendererSessionPlayer = new RendererSessionPlayer(sessionPlayer.getApplicationLooper(), this);
            java.util.concurrent.Executor main = androidx.core.content.ContextCompat.getMainExecutor(this);
            rendererSessionFeeds.add(flowSubscribe(playbackStateFlow,
                    state -> main.execute(this::refreshRendererSession), e -> Log.w(TAG, "Renderer session feed", e)));
            rendererSessionFeeds.add(flowSubscribe(rendererVolumeFlow,
                    volume -> main.execute(this::refreshRendererSession), e -> Log.w(TAG, "Renderer session feed", e)));
            refreshSession();

            DefaultMediaNotificationProvider notificationProvider = new DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(SERVICE_ID)
                .setChannelId(CHANNEL_ID)
                .build();
            notificationProvider.setSmallIcon(R.drawable.ic_notification_default);
            setMediaNotificationProvider(notificationProvider);
        }
        refreshLocalOutput();

        // Load queue from database
        if(queueManager != null) {
            // The saved queue loads in the background; publish it once it is ready
            queueManager.whenLoaded(() -> {
                playingQueueFlow.setValue(new java.util.ArrayList<>(queueManager.getSongs()));
                androidx.core.content.ContextCompat.getMainExecutor(this).execute(this::refreshQueueModeButtons);
            });
            smartQueueWorker.scheduleWithFixedDelay(() -> {
                try {
                    if (queueManager.refreshSmartQueue()) {
                        playingQueueFlow.setValue(new java.util.ArrayList<>(queueManager.getSongs()));
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Smart queue refresh failed; keeping current queue", e);
                }
            }, 0, 15, TimeUnit.SECONDS);
        }

        // Init WebUI assets in background to avoid blocking UI thread during service creation
        Executors.newSingleThreadExecutor().execute(() -> initWebUIAssets(getApplicationContext()));

        // Hook up live DLNA renderer discovery listener to automatically reconcile placeholder targets
        if (mediaHub != null) {
            mediaHub.setOnRenderersChangedListener(this::handleDiscoveredRenderers);
            mediaHub.setOnRendererLostListener(this::handleRendererLost);
        }

        // Initialize Bluetooth A2DP proxy for real-time codec telemetry
        AudioOutputHelper.initializeBluetooth(getApplicationContext());

        // Register receiver for becoming-noisy auto-pause and Bluetooth device / codec changes
        IntentFilter audioNoisyFilter = new IntentFilter();
        audioNoisyFilter.addAction(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        audioNoisyFilter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        audioNoisyFilter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        audioNoisyFilter.addAction("android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(becomingNoisyReceiver, audioNoisyFilter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(becomingNoisyReceiver, audioNoisyFilter);
        }

        // refreshLocalOutput restored the listener's player (or a placeholder that waits for it); choosing again would replace it
        Optional<PlaybackTarget> bestChoice = currentPlayerFlow.getValue().isPresent() ? Optional.empty() : autoSelectBestPlayer();
        if (bestChoice.isPresent()) {
            // We found a player, now switch to it
            PlaybackTarget selectedPlayer = bestChoice.get();
            switchPlayerKeepingChoice(selectedPlayer);
        } else {
            // No players are available, maybe switch to local playback or show a message
            Log.w(TAG, "No players available to auto-select.");
        }
    }

    public static final String ACTION_SKIP_PREVIOUS = "apincer.android.mmate.action.SKIP_PREVIOUS";
    public static final String ACTION_TOGGLE_PLAYBACK = "apincer.android.mmate.action.TOGGLE_PLAYBACK";
    public static final String ACTION_SKIP_NEXT = "apincer.android.mmate.action.SKIP_NEXT";
    /** Sent when the car's hands-free link connects and "Play when the car connects" is on. */
    public static final String ACTION_PLAY_WHEN_CAR_READY = "apincer.android.mmate.action.PLAY_WHEN_CAR_READY";
    /** Debug builds only: treat the route as the car after this many ms, to test the wait on an emulator. */
    public static final String EXTRA_TEST_CAR_READY_AFTER_MS = "test_car_ready_after_ms";
    /** Debug builds only: with extra "car" true, louder-at-speed treats the route as the car, since an emulator has none. */
    public static final String ACTION_TEST_DRIVE_CAR = "apincer.android.mmate.action.TEST_DRIVE_CAR";
    /** Wireless Android Auto takes a while after the hands-free link to carry media. */
    private static final long CAR_READY_TIMEOUT_MS = 90_000;
    private static final long CAR_READY_POLL_MS = 1_000;
    private final android.os.Handler carReadyHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private long carReadyDeadline;
    private long testCarReadyAt;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                // --- Remote Control Actions ---
                case ACTION_SKIP_PREVIOUS:
                    skipToPrevious();
                    break;
                case ACTION_TOGGLE_PLAYBACK:
                    if (isPlaying()) {
                        pausePlayer();
                    } else {
                        Track current = getNowPlayingSong();
                        if (current != null) {
                            resumePlayer();
                        }
                    }
                    break;
                case ACTION_TRACK_MOVED:
                    long movedId = intent.getLongExtra(EXTRA_MUSIC_ID, -1);
                    if (movedId != -1) onTrackMoved(movedId);
                    break;
                case ACTION_SKIP_TO_NEXT:
                case ACTION_SKIP_NEXT:
                case ACTION_PLAY_NEXT:
                    long[] deletedIds = intent.getLongArrayExtra(EXTRA_MUSIC_IDS);
                    long deletedId = intent.getLongExtra(EXTRA_MUSIC_ID, -1);
                    if (deletedIds == null && deletedId != -1) deletedIds = new long[]{deletedId};
                    if (deletedIds != null) {
                        onDeletionNotice(deletedIds);
                    } else {
                        skipToNextInQueue();
                    }
                    break;

                case ACTION_PLAY_WHEN_CAR_READY:
                    playWhenCarReady(intent);
                    break;
                case ACTION_TEST_DRIVE_CAR:
                    if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 && androidPlayer != null) {
                        androidPlayer.setTestDriveCarRoute(intent.getBooleanExtra("car", false));
                    }
                    break;

                // --- Server Actions ---
                case MediaServerManager.ACTION_START_SERVER:
                    if (MediaServerManager.isOwnRequest(intent)) startServers();
                    break;
                case MediaServerManager.ACTION_STOP_SERVER:
                    if (MediaServerManager.isOwnRequest(intent)) stopServers();
                    break;
                default:
                    // Media buttons forwarded by MediaButtonReceiver reach the session here
                    return super.onStartCommand(intent, flags, startId);
            }
        }
        return START_STICKY;
    }

    /**
     * Waits for media to route to the car, then resumes the saved song there. Started with
     * startForegroundService inside Bluetooth's short start window, so it must go foreground at once
     * even when the service already runs, and stay there while it waits.
     */
    private void playWhenCarReady(Intent intent) {
        try {
            startForeground(SERVICE_ID, currentNotification(), getForegroundServiceType() == 0
                    ? android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK : getForegroundServiceType());
        } catch (Exception e) {
            Log.w(TAG, "Play when the car connects: cannot go foreground", e);
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        long readyAfter = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 ? intent.getLongExtra(EXTRA_TEST_CAR_READY_AFTER_MS, -1) : -1;
        testCarReadyAt = readyAfter >= 0 ? now + readyAfter : 0;
        carReadyDeadline = now + CAR_READY_TIMEOUT_MS;
        Log.i(TAG, "Play when the car connects: waiting for the car's audio");
        carReadyHandler.removeCallbacks(checkCarReady);
        carReadyHandler.post(checkCarReady);
    }

    private boolean isDmrStartupPlaceholder() {
        if (dmrStartupTimeoutTask != null) return true;
        PlaybackTarget current = getActivePlayer();
        return current != null && current.isStreaming() && "Scanning for players…".equals(current.getDisplayName());
    }

    private void switchToLocalKeepingChoice() {
        String chosen = apincer.music.core.Settings.getLastPlayerTargetId(getApplicationContext());
        switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true);
        apincer.music.core.Settings.setLastPlayerTargetId(getApplicationContext(), chosen);
    }

    private void switchToLocalForAutoStart() {
        if (dmrStartupTimeoutTask != null) {
            dmrStartupTimeoutTask.cancel(false);
            dmrStartupTimeoutTask = null;
        }
        switchToLocalKeepingChoice();
    }

    private final Runnable checkCarReady = new Runnable() {
        @Override
        public void run() {
            if (isPlaying()) return;
            long now = android.os.SystemClock.elapsedRealtime();
            apincer.android.mmate.audio.dsp.CarHandshake.Car car = apincer.android.mmate.audio.dsp.CarHandshake.INSTANCE.last(MusicMateServiceImpl.this);
            boolean ready = testCarReadyAt > 0 ? now >= testCarReadyAt
                    : apincer.android.mmate.audio.dsp.CarRoute.Companion.reachesCar(
                            apincer.android.mmate.audio.dsp.CarRoute.Companion.current(MusicMateServiceImpl.this), car == null ? null : car.getAddress());
            if (ready) {
                queueManager.whenLoaded(() -> androidx.core.content.ContextCompat.getMainExecutor(MusicMateServiceImpl.this).execute(() -> {
                    Track track = getNowPlayingSong();
                    if (track == null) track = queueManager.getCurrentTrack();
                    if (track == null && queueManager.getQueueSize() > 0) track = queueManager.getSongs().get(0);
                    if (isPlaying()) {
                        endCarWait();
                        return;
                    }
                    if (!isLocalTarget()) {
                        // In the car, prefer local playback without overwriting the saved home DLNA player
                        switchToLocalForAutoStart();
                    }
                    if (track == null) {
                        playDriveMood();
                        return;
                    }
                    Log.i(TAG, "Play when the car connects: the car's audio is ready, resuming " + track.getId());
                    continueSong(track);
                }));
            } else if (now >= carReadyDeadline) {
                Log.i(TAG, "Play when the car connects: the car's audio never arrived");
                endCarWait();
            } else {
                carReadyHandler.postDelayed(this, CAR_READY_POLL_MS);
            }
        }
    };

    /** With an empty queue, the car starts on a fresh queue from the Drive mood. */
    private void playDriveMood() {
        String name = null;
        java.util.List<apincer.music.core.model.PlaylistEntry> playlists = apincer.music.core.repository.PlaylistRepository.getPlaylists();
        if (playlists != null) {
            for (apincer.music.core.model.PlaylistEntry entry : playlists) {
                if (DRIVE_MOOD_UUID.equals(entry.getUuid())) name = entry.getName();
            }
        }
        if (name == null) {
            endCarWait();
            return;
        }
        String mood = name;
        smartQueueWorker.execute(() -> {
            QueueManager.Snapshot before = queueManager.snapshot();
            queueManager.setActivePlaylist(mood);
            boolean filled = queueManager.replaceUpcomingFromSource();
            if (!filled) queueManager.restore(before);
            java.util.List<Track> songs = queueManager.getSongs();
            Track first = filled && !songs.isEmpty() ? songs.get(0) : null;
            androidx.core.content.ContextCompat.getMainExecutor(this).execute(() -> {
                if (first == null || isPlaying()) {
                    Log.i(TAG, "Play when the car connects: nothing to resume and the " + mood + " mood found no tracks");
                    endCarWait();
                    return;
                }
                if (!isLocalTarget()) {
                    switchToLocalForAutoStart();
                }
                Log.i(TAG, "Play when the car connects: nothing to resume, playing the " + mood + " mood from " + first.getId());
                playSong(first);
            });
        });
    }

    /** Leaves the foreground the wait entered, unless music plays. */
    private void endCarWait() {
        carReadyHandler.removeCallbacks(checkCarReady);
        if (isPlaying()) return;
        stopForeground(getNowPlayingSong() == null ? STOP_FOREGROUND_REMOVE : STOP_FOREGROUND_DETACH);
    }

    public void startServers() {
        serverWanted = true;
        // Enter foreground immediately while the user action is on screen so a later hotspot/Wi-Fi
        // connect in the background keeps connectedDevice foreground protection on Android 14+.
        syncServerForeground(MediaServerHub.ServerStatus.STARTING);
        mediaHub.start(); // the hub reports STARTING, then RUNNING or ERROR
    }

    public void stopServers() {
        serverWanted = false;
        syncServerForeground(MediaServerHub.ServerStatus.STOPPED);
        mediaHub.stop();
        PlaybackTarget current = getActivePlayer();
        if (current != null && current.isStreaming()) {
            switchToLocalKeepingChoice();
        }
        statusLiveData.postValue(MediaServerHub.ServerStatus.STOPPED);
    }

    /** The user started the media server and has not stopped it; the hub keeps that wish through network loss. */
    private boolean serverWanted;
    /** {@link MediaServerForegroundService} is running, as last started or stopped from here. */
    private boolean serverForeground;

    private void syncServerForeground(@Nullable MediaServerHub.ServerStatus status) {
        boolean keep = keepServerForeground(serverWanted, status);
        if (keep == serverForeground) return;
        serverForeground = MediaServerForegroundService.sync(this, keep);
    }

    /**
     * The media server's foreground follows the user's start and stop, not each status. The hub stops
     * on network loss and starts again when the network returns, while the phone may sleep: Android
     * refuses a foreground start from the background then, so the foreground must already be held.
     */
    static boolean keepServerForeground(boolean wanted, @Nullable MediaServerHub.ServerStatus status) {
        return wanted && status != MediaServerHub.ServerStatus.ERROR;
    }

    private Notification currentNotification() {
        android.app.NotificationManager manager = getSystemService(android.app.NotificationManager.class);
        if (manager != null) {
            for (android.service.notification.StatusBarNotification shown : manager.getActiveNotifications()) {
                if (shown.getId() == SERVICE_ID) return shown.getNotification();
            }
        }
        return createInitialNotification();
    }

    // It just creates the *first* notification shown before anything is loaded.
    private Notification createInitialNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(Constants.getPresentationName())
                .setContentText("Monitoring media sessions")
                .setSmallIcon(apincer.android.mmate.R.drawable.ic_notification_default)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
    }


    private boolean isPlaying() {
        return playbackStateFlow.getValue().currentState == apincer.music.core.playback.PlaybackState.State.PLAYING;
    }

    @Override
        public void onDestroy() {
        queueManager.setQueueChangeListener(null);
        MediaNotificationBuilder.cancelPending();
        carReadyHandler.removeCallbacks(checkCarReady);
        historyTracker.end(false);
        acceptingHistory = false;
        historyWriter.shutdown(); // Drain accepted events; never discard a completed listen.
        for (AutoCloseable feed : rendererSessionFeeds) {
            try { feed.close(); } catch (Exception ignored) {}
        }
        if (mediaLibrarySession != null) {
            mediaLibrarySession.release();
            mediaLibrarySession = null;
        }
        // 1. Cancel the pending "Next Track", preload, and DLNA startup timeout timers
        if (nextTrackTask != null) {
            nextTrackTask.cancel(true);
        }
        if (preloadTask != null) {
            preloadTask.cancel(true);
        }
        if (dmrStartupTimeoutTask != null) {
            dmrStartupTimeoutTask.cancel(true);
            dmrStartupTimeoutTask = null;
        }

        // 2. Shut down the scheduler
        scheduler.shutdownNow();
        smartQueueWorker.shutdownNow();

        // 3. Remove LiveData observer
        if (statusObserver != null) {
            getStatusLiveData().removeObserver(statusObserver);
            if (hubStatus != null) hubStatus.removeObserver(hubStatusMirror);
        }

        // 4. Cancel coroutines job
        serviceJob.cancel(null);

        // Unregister renderer listener to prevent Singleton from holding reference to destroyed service
        if (mediaHub != null) {
            mediaHub.setOnRenderersChangedListener(null);
            mediaHub.setOnRendererLostListener(null);
        }

        // Ensure everything is cleaned up if the service is destroyed.
        stopServers();

        try {
            unregisterReceiver(becomingNoisyReceiver);
        } catch (Exception ignored) {}

        AudioOutputHelper.cleanupBluetooth(getApplicationContext());

        if (androidPlayer != null) {
            androidPlayer.release();
        }
        deactivatePlayer(getActivePlayer());
        if (activeInstance == this) activeInstance = null;
        super.onDestroy();
    }

    private void deactivatePlayer(PlaybackTarget player) {
        if(player != null) {
            // Cancel any pending gapless fallback timer to prevent it firing on the wrong player
            resetGaplessState();

            try {
                if (player.isStreaming()){
                    // Stop playback before deactivating to prevent audio continuing in background
                    mediaHub.playerStop(player.getTargetId());
                    mediaHub.playerDeactivate(player.getTargetId());
                }else {
                    androidPlayer.stopPlaying();
                    androidPlayer.unregisterCallback();
                }
            } catch (Exception e) {
                Log.w(TAG, "Error deactivating player: " + player.getDisplayName(), e);
            }
        }
    }

    // ==================== Playback Control (Unified) ====================

    @Override
    public void playSong(Track song) {
        playSong(song, true);
    }

    private void playSong(Track song, boolean newInstance) {
        // Another controller drives a monitored stream: starting a song here would play it on the phone
        PlaybackTarget active = getActivePlayer();
        if (isMonitoredStream(active)) {
            Log.d(TAG, "Ignoring play for monitored stream " + active.getDisplayName());
            return;
        }
        startSong(song, newInstance);
        currentPlayerFlow.getValue().ifPresent(playbackTarget -> {
            if (isControllable(playbackTarget)) {
                internalPlayOnDMRPlayer(playbackTarget, song);
            } else {
                if (ExternalAndroidPlayer.LOCAL_TARGET_ID.equals(playbackTarget.getTargetId())) {
                    queueManager.setPlaybackTrack(song);
                }
                androidPlayer.play(song);
                publishLocalSong(song);
            }
        });
    }

    private void startSong(Track song, boolean newInstance) {
        pendingResume = null;
        if (song != null && newInstance) historyTracker.end(true);
        if (song != null) {
            if (!queueManager.containsTrack(song.getId())) {
                queueManager.addPlayingQueue(song);
            }
            queueManager.setCurrentTrack(song);
            AudioStreamCacheManager.getInstance().preloadTrack(song);
        }
    }

    private void publishLocalSong(Track song) {
        currentTrackFlow.setValue(Optional.ofNullable(song));
        if (song != null) {
            apincer.music.core.playback.PlaybackState state = new apincer.music.core.playback.PlaybackState();
            state.currentState = apincer.music.core.playback.PlaybackState.State.PLAYING;
            state.currentTrack = song;
            playbackStateFlow.setValue(state);
        }
    }

    /**
     * Play from a car or headset when nothing is loaded, typically after Android stopped the idle
     * service. Local playback resumes the now-playing track, else the saved queue's current one;
     * the session then loads the returned item into ExoPlayer and plays it.
     */
    private ListenableFuture<MediaSession.MediaItemsWithStartPosition> resumeFromQueue(boolean isForPlayback) {
        SettableFuture<MediaSession.MediaItemsWithStartPosition> result = SettableFuture.create();
        queueManager.whenLoaded(() -> androidx.core.content.ContextCompat.getMainExecutor(this).execute(() -> {
            Track track = getNowPlayingSong();
            if (track == null) track = queueManager.getCurrentTrack();
            if (!isLocalTarget() && isDmrStartupPlaceholder()) {
                switchToLocalForAutoStart();
            }
            if (track == null || track.getPath() == null || !isLocalTarget()) {
                result.setException(new IllegalStateException("Nothing to resume on local playback"));
                return;
            }
            if (isForPlayback) {
                startSong(track, true);
                queueManager.setPlaybackTrack(track);
                publishLocalSong(track);
            }
            long startMs = resumePositionMs(track);
            result.set(new MediaSession.MediaItemsWithStartPosition(
                    List.of(androidPlayer.mediaItemFor(track, isForPlayback)), 0, startMs > 0 ? startMs : androidx.media3.common.C.TIME_UNSET));
        }));
        return result;
    }

    static androidx.media3.common.Player.Commands withoutMediaItemLoading(androidx.media3.common.Player.Commands commands) {
        return commands.buildUpon()
                .remove(androidx.media3.common.Player.COMMAND_SET_MEDIA_ITEM)
                .remove(androidx.media3.common.Player.COMMAND_CHANGE_MEDIA_ITEMS)
                .build();
    }

    private static androidx.media3.common.MediaItem resumeItem(Track track) {
        return new androidx.media3.common.MediaItem.Builder()
                .setMediaId(String.valueOf(track.getId()))
                .setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(track.getTitle()).setArtist(track.getArtist()).setAlbumTitle(track.getAlbum())
                        .setArtworkUri(TrackArtworkLoader.uriFor(track))
                        .setIsBrowsable(false).setIsPlayable(true).build())
                .build();
    }

    @Override
    public void continueSong(Track song) {
        long startMs = isLocalTarget() ? resumePositionMs(song) : 0;
        playSong(song);
        if (startMs > 0) seekTo(startMs);
    }

    /** The saved pause position of [track], or 0; a pause in the last seconds would only end the track again. */
    private long resumePositionMs(Track track) {
        long savedMs = apincer.music.core.Settings.getResumePositionMs(this, String.valueOf(track.getId()));
        long durationMs = Math.round(track.getAudioDuration() * 1000);
        return durationMs > 0 && savedMs > durationMs - RESUME_END_MARGIN_MS ? 0 : savedMs;
    }

    @Override
    public void skipToNextInQueue() {
        advanceQueue(true);
    }

    /**
     * Advances playback to the next queued track.
     * @param userSkip true for an explicit Next action, which overrides Repeat One;
     *                 false for natural completion, which honours Repeat One.
     */
    private void advanceQueue(boolean userSkip) {
        historyTracker.end(userSkip);
        // A manual Next keeps the timer armed for the end of the new track
        if (!userSkip && stopForEndOfTrackSleep()) return;
        currentPlayerFlow.getValue().ifPresent(playbackTarget -> {
            if (isMonitoredStream(playbackTarget)) {
                Log.d(TAG, "Ignoring transport command for monitored stream " + playbackTarget.getDisplayName());
                return;
            }
            if (isControllable(playbackTarget)) {
                internalSkipToNextOnDMRPlayer(playbackTarget, userSkip);
            } else if (ExternalAndroidPlayer.LOCAL_TARGET_ID.equals(playbackTarget.getTargetId())) {
                // Local ExoPlayer: advance MusicMate's queue
                playNextFromQueue(userSkip);
            }
        });
    }

    /** Plays the queue's next track on the current target, or stops at the end of the queue. */
    private void playNextFromQueue(boolean userSkip) {
        Track current = getNowPlayingSong();
        if (current != null) {
            queueManager.setCurrentTrack(current);
        }
        Track nextSong = queueManager.getNextTrack(userSkip);
        if (nextSong != null) {
            queueManager.setPlaybackTrack(nextSong);
            playSong(nextSong);
        } else {
            stopPlaying();
        }
    }

    private void internalSkipToNextOnDMRPlayer(PlaybackTarget playbackTarget, boolean userSkip) {
        Track current = getNowPlayingSong();
        if (current != null) {
            queueManager.setCurrentTrack(current);
        }
        Track song = queueManager.getNextTrack(userSkip);
        if (song != null) {
            queueManager.setPlaybackTrack(song);
            internalPlayOnDMRPlayer(playbackTarget, song);
        } else {
            Log.d(TAG, "internalSkipToNextOnDMRPlayer: Queue ended, stopping DMR");
            internalStopOnDMRPlayer(playbackTarget);
        }
    }

    @Override
    public void skipToPrevious() {
        historyTracker.end(true);
        currentPlayerFlow.getValue().ifPresent(playbackTarget -> {
            if (isMonitoredStream(playbackTarget)) {
                Log.d(TAG, "Ignoring transport command for monitored stream " + playbackTarget.getDisplayName());
                return;
            }
            if (isControllable(playbackTarget)) {
                internalPreviousOnDMRPlayer(playbackTarget);
            } else if (ExternalAndroidPlayer.LOCAL_TARGET_ID.equals(playbackTarget.getTargetId())) {
                // Local ExoPlayer: advance MusicMate's queue backwards
                Track current = getNowPlayingSong();
                if (current != null) {
                    queueManager.setCurrentTrack(current);
                }
                Track prevSong = queueManager.getPreviousTrack();
                if (prevSong != null) {
                    queueManager.setPlaybackTrack(prevSong);
                    playSong(prevSong);
                }
            }
        });
    }

    private void internalPreviousOnDMRPlayer(PlaybackTarget playbackTarget) {
        Track current = getNowPlayingSong();
        if (current != null) {
            queueManager.setCurrentTrack(current);
        }
        Track song = queueManager.getPreviousTrack();
        if (song != null) {
            queueManager.setPlaybackTrack(song);
            internalPlayOnDMRPlayer(playbackTarget, song);
        }
    }

    @Override
    public void pausePlayer() {
        historyTracker.suspend();
        currentPlayerFlow.getValue().ifPresent(playbackTarget -> {
            if (isMonitoredStream(playbackTarget)) {
                Log.d(TAG, "Ignoring transport command for monitored stream " + playbackTarget.getDisplayName());
                return;
            }
            if (isControllable(playbackTarget)) {
                InternalPauseDMRPlayer(playbackTarget);
            } else {
                // Local playback
                androidPlayer.pause();
            }
        });
    }

    private void InternalPauseDMRPlayer(PlaybackTarget playbackTarget) {
        try {
            mediaHub.playerPause(playbackTarget.getTargetId());
        } catch (Exception e) {
            Log.w(TAG, "Failed to pause DMR: " + playbackTarget.getDisplayName(), e);
        }
        if (nextTrackTask != null) {
            nextTrackTask.cancel(true);
            nextTrackTask = null;
        }
        if (preloadTask != null) {
            preloadTask.cancel(true);
            preloadTask = null;
        }
        if (trackStartTask != null) {
            trackStartTask.cancel(true);
            trackStartTask = null;
        }
        apincer.music.core.playback.PlaybackState state = new apincer.music.core.playback.PlaybackState();
        state.currentState = apincer.music.core.playback.PlaybackState.State.PAUSED;
        state.currentTrack = getNowPlayingSong();
        if (playbackStateFlow.getValue() != null) {
            state.currentPositionSecond = playbackStateFlow.getValue().currentPositionSecond;
        }
        onPlaybackStateChanged(state);
    }

    @Override
    public void resumePlayer() {
        PendingResume pending = pendingResume;
        PlaybackTarget target = currentPlayerFlow.getValue().orElse(null);
        if (isMonitoredStream(target)) {
            Log.d(TAG, "Ignoring resume for monitored stream " + target.getDisplayName());
            return;
        }
        if (pending != null && target != null && pending.targetId.equals(target.getTargetId())) {
            Log.i(TAG, "Resume after target switch: starting " + pending.track.getTitle()
                    + " at " + pending.positionMs + "ms on " + target.getDisplayName());
            if (isControllable(target)) {
                pendingResume = null;
                queueManager.setPlaybackTrack(pending.track);
                internalPlayOnDMRPlayer(target, pending.track, pending.positionMs);
            } else {
                playSong(pending.track, false);
                if (pending.positionMs > 1000) seekTo(pending.positionMs);
            }
            return;
        }
        currentPlayerFlow.getValue().ifPresent(playbackTarget -> {
            if (isControllable(playbackTarget)) {
                try {
                    mediaHub.playerResume(playbackTarget.getTargetId());
                } catch (Exception e) {
                    Log.w(TAG, "Failed to resume DMR: " + playbackTarget.getDisplayName(), e);
                }
                apincer.music.core.playback.PlaybackState state = new apincer.music.core.playback.PlaybackState();
                state.currentState = apincer.music.core.playback.PlaybackState.State.PLAYING;
                Track currentSong = getNowPlayingSong();
                state.currentTrack = currentSong;
                long curPos = 0;
                if (playbackStateFlow.getValue() != null) {
                    curPos = playbackStateFlow.getValue().currentPositionSecond;
                    state.currentPositionSecond = curPos;
                }
                onPlaybackStateChanged(state);

                // Reschedule fallback timer based on remaining duration
                if (currentSong != null && currentSong.getAudioDuration() > 0) {
                    long remainingSec = Math.max(1, Math.round(currentSong.getAudioDuration()) - curPos);
                    long delayMs = (remainingSec * 1000L) + 1500L;
                    if (nextTrackTask != null) {
                        nextTrackTask.cancel(true);
                    }
                    nextTrackTask = scheduler.schedule(() -> {
                        Log.w(TAG, "Track end fallback triggered after resumed duration!");
                        currentPlayerFlow.getValue().ifPresentOrElse(
                                this::fallbackToNextTrack,
                                () -> Log.w(TAG, "Fallback transition skipped: no active playback target")
                        );
                    }, delayMs, TimeUnit.MILLISECONDS);
                }
            } else {
                androidPlayer.resume();
            }
        });
    }

    @Override
    public void stopPlaying() {
        historyTracker.end(false);
        currentPlayerFlow.getValue().ifPresent(playbackTarget -> {
            if (isMonitoredStream(playbackTarget)) {
                Log.d(TAG, "Ignoring transport command for monitored stream " + playbackTarget.getDisplayName());
                return;
            }
            if (isControllable(playbackTarget)) {
                internalStopOnDMRPlayer(playbackTarget);
            } else {
                // Local playback
                androidPlayer.stopPlaying();
            }
        });
    }

    private void internalStopOnDMRPlayer(PlaybackTarget playbackTarget) {
        try {
            mediaHub.playerStop(playbackTarget.getTargetId());
        } catch (Exception e) {
            Log.w(TAG, "Failed to stop DMR: " + playbackTarget.getDisplayName(), e);
        }
        resetGaplessState();
        apincer.music.core.playback.PlaybackState state = new apincer.music.core.playback.PlaybackState();
        state.currentState = apincer.music.core.playback.PlaybackState.State.STOPPED;
        state.currentTrack = null;
        onPlaybackStateChanged(state);
    }

    @Override
    public QueueManager getQueueManager() {
        return queueManager;
    }

    @Override
    public void setShuffleMode(boolean enabled) {
        queueManager.setShuffle(enabled);
        triggerPlaybackStateUpdate();
    }

    private boolean consumePendingLocalResume() {
        PendingResume pending = pendingResume;
        PlaybackTarget target = currentPlayerFlow.getValue().orElse(null);
        if (pending == null || target == null || isControllable(target) || !pending.targetId.equals(target.getTargetId())) {
            return false;
        }
        pendingResume = null;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            playSong(pending.track, false);
            if (pending.positionMs > 1000) seekTo(pending.positionMs);
        });
        return true;
    }

    @Override
    public void setRepeatMode(String mode) {
        try {
            String normalized = mode == null ? "" : mode.trim().toUpperCase(java.util.Locale.ROOT);
            if ("0".equals(normalized) || "NONE".equals(normalized) || "OFF".equals(normalized)) {
                queueManager.setRepeatMode(apincer.music.core.repository.QueueManager.RepeatMode.OFF);
            } else if ("1".equals(normalized) || "ALL".equals(normalized)) {
                queueManager.setRepeatMode(apincer.music.core.repository.QueueManager.RepeatMode.ALL);
            } else if ("2".equals(normalized) || "ONE".equals(normalized)) {
                queueManager.setRepeatMode(apincer.music.core.repository.QueueManager.RepeatMode.ONE);
            } else {
                queueManager.setRepeatMode(apincer.music.core.repository.QueueManager.RepeatMode.valueOf(normalized));
            }
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "Unknown repeat mode: " + mode + ", defaulting to OFF");
            queueManager.setRepeatMode(apincer.music.core.repository.QueueManager.RepeatMode.OFF);
        }
        triggerPlaybackStateUpdate();
    }

    private void triggerPlaybackStateUpdate() {
        apincer.music.core.playback.PlaybackState state = playbackStateFlow.getValue();
        if (state != null) {
            apincer.music.core.playback.PlaybackState updated = state.copy();
            onPlaybackStateChanged(updated);
        }
    }

    // ==================== Streaming Player Management ====================

    private void internalPlayOnDMRPlayer(PlaybackTarget player, Track song) {
        internalPlayOnDMRPlayer(player, song, 0);
    }

    private void internalPlayOnDMRPlayer(PlaybackTarget player, Track song, long positionMs) {
        if (song == null) return;

        // Cancel any existing gapless task first
        resetGaplessState();

        // 1. Start playback
        try {
            mediaHub.playerPlaySong(player.getTargetId(), song, positionMs);
        } catch (Exception e) {
            Log.w(TAG, "Failed to play on DMR: " + player.getDisplayName(), e);
            return;
        }
        currentTrackFlow.setValue(Optional.of(song));

        apincer.music.core.playback.PlaybackState state = new apincer.music.core.playback.PlaybackState();
        state.currentState = apincer.music.core.playback.PlaybackState.State.PLAYING;
        state.currentTrack = song;
        state.currentPositionSecond = positionMs / 1000;

        onPlaybackStateChanged(state);

        // C-2: Delay handleTrackStartEvent by 1.5s to allow the async Stop→SetURI→Play
        // handshake to complete before the preload and fallback timers start.
        // Firing these timers immediately after playerPlaySong() (which only queues the command)
        // means the timers run from the wrong base time and the preload can fire before the
        // renderer is even playing. onMediaTrackChanged() from GENA/polling remains the
        // authoritative real-time trigger for subsequent track-start events.
        trackStartTask = scheduler.schedule(() -> handleTrackStartEvent(song), 1500, TimeUnit.MILLISECONDS);
    }

    @Override
    public void seekTo(long positionMs) {
        historyTracker.seek();
        PlaybackTarget currentTarget = getPlayer();
        if (isMonitoredStream(currentTarget)) {
            Log.d(TAG, "Ignoring seek for monitored stream " + currentTarget.getDisplayName());
            return;
        }
        if (currentTarget != null) {
            try {
                Track currentTrack = getNowPlayingSong();
                long targetPos = Math.max(0, positionMs);
                if (currentTrack != null && currentTrack.getAudioDuration() > 0) {
                    long durationMs = (long) (currentTrack.getAudioDuration() * 1000.0);
                    targetPos = Math.min(targetPos, durationMs);
                }
                if (currentTarget instanceof ExternalAndroidPlayer || !currentTarget.isStreaming()) {
                    androidPlayer.seekTo(targetPos);
                } else {
                    mediaHub.playerSeek(currentTarget.getTargetId(), targetPos);
                    // Reschedule fallback timer based on seek position
                    if (currentTrack != null && currentTrack.getAudioDuration() > 0) {
                        long durationMs = (long) (currentTrack.getAudioDuration() * 1000.0);
                        long remainingMs = Math.max(1000L, durationMs - targetPos);
                        if (nextTrackTask != null) {
                            nextTrackTask.cancel(true);
                        }
                        nextTrackTask = scheduler.schedule(() -> {
                            Log.w(TAG, "Track end fallback triggered after seek remaining duration!");
                            currentPlayerFlow.getValue().ifPresentOrElse(
                                    this::fallbackToNextTrack,
                                    () -> Log.w(TAG, "Fallback transition skipped: no active playback target")
                            );
                        }, remainingMs + 1500L, TimeUnit.MILLISECONDS);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to seek", e);
            }
        }
    }

    // The driven renderer's known level in percent, -1 until read or explicitly set.
    private volatile int dmrVolume = -1;
    private final java.util.concurrent.atomic.AtomicInteger rendererVolumeGeneration = new java.util.concurrent.atomic.AtomicInteger();
    // The driven renderer's volume for the UI, or a RendererVolume state.
    private final MutableStateFlow<Integer> rendererVolumeFlow = StateFlowKt.MutableStateFlow(RendererVolume.NONE);
    private final VolumeCoalescer volumeCoalescer = new VolumeCoalescer(
            (task, delayMs) -> scheduler.schedule(task, delayMs, TimeUnit.MILLISECONDS),
            android.os.SystemClock::elapsedRealtime,
            (targetId, volume) -> {
                try {
                    mediaHub.playerSetVolume(targetId, volume);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to set DMR volume", e);
                }
            });

    @Override
    public void setVolume(int volumePercent) {
        PlaybackTarget currentTarget = getPlayer();
        if (currentTarget == null || !currentTarget.isStreaming()) return;
        if (!isControllable(currentTarget)) return;
        if (dmrVolume < 0) {
            if (currentTarget instanceof DMRPlayer dmr && !dmr.hasReliableRemoteVolume()
                    && rendererVolumeFlow.getValue() == RendererVolume.UNAVAILABLE
                    && RendererVolume.isSafeInitialRequest(volumePercent)) {
                rendererVolumeFlow.setValue(RendererVolume.INITIALIZING);
                String targetId = currentTarget.getTargetId();
                int generation = rendererVolumeGeneration.get();
                int firstLevel = RendererVolume.clamp(volumePercent,
                        apincer.music.core.Settings.getRendererVolumeLimit(getApplicationContext()));
                mediaHub.playerSetVolume(targetId, firstLevel, acknowledged -> {
                    if (!targetId.equals(controlledPlayerTargetId)
                            || generation != rendererVolumeGeneration.get()) return;
                    if (acknowledged) {
                        dmrVolume = firstLevel;
                        rendererVolumeFlow.setValue(firstLevel);
                    } else {
                        rendererVolumeFlow.setValue(RendererVolume.UNAVAILABLE);
                    }
                });
            }
            return;
        }
        dmrVolume = RendererVolume.clamp(volumePercent, apincer.music.core.Settings.getRendererVolumeLimit(getApplicationContext()));
        rendererVolumeFlow.setValue(dmrVolume);
        boolean fragile = currentTarget instanceof DMRPlayer dmr && !dmr.getDeviceProfile().canFadeVolume();
        volumeCoalescer.submit(currentTarget.getTargetId(), dmrVolume, fragile);
    }

    @Override
    public AutoCloseable subscribeRendererVolume(Consumer<Integer> consumer, Consumer<Throwable> onErrorConsumer) {
        return flowSubscribe(rendererVolumeFlow, consumer, onErrorConsumer);
    }

    /**
     * Reads a newly driven renderer's reported volume, so the slider starts there. HiBy R3 is
     * excluded because its report can be 100 while its output is quiet. It starts with an explicit
     * low write instead. Until a reliable read or write, the slider shows nothing. It runs on its
     * own thread (the read blocks up to 2 s; the scheduler carries playback work), a portable player
     * is left to settle first so the read cannot collide with SetAVTransportURI or Play, and a failed
     * read is tried once more before the volume is given up as unavailable.
     */
    private void refreshRendererVolume(PlaybackTarget target) {
        rendererVolumeGeneration.incrementAndGet();
        dmrVolume = -1;
        if (!isControllable(target)) {
            rendererVolumeFlow.setValue(RendererVolume.NONE);
            return;
        }
        if (!((DMRPlayer) target).hasReliableRemoteVolume()) {
            rendererVolumeFlow.setValue(RendererVolume.UNAVAILABLE);
            return;
        }
        rendererVolumeFlow.setValue(RendererVolume.READING);
        String targetId = target.getTargetId();
        long settleMs = ((DMRPlayer) target).getDeviceProfile().canFadeVolume() ? 0 : 5000;
        new Thread(() -> {
            try {
                Thread.sleep(settleMs);
                for (int attempt = 0; attempt < 2; attempt++) {
                    if (!targetId.equals(controlledPlayerTargetId)) return;
                    int volume = mediaHub.playerGetVolume(targetId, 2000);
                    if (!targetId.equals(controlledPlayerTargetId)) return;
                    if (volume >= 0) {
                        dmrVolume = volume;
                        rendererVolumeFlow.setValue(volume);
                        return;
                    }
                    if (attempt == 0) Thread.sleep(3000);
                }
                rendererVolumeFlow.setValue(RendererVolume.UNAVAILABLE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "RendererVolumeRead").start();
    }

    @Override
    public void adjustVolume(int direction) {
        PlaybackTarget currentTarget = getPlayer();
        if (currentTarget != null && currentTarget.isStreaming() && dmrVolume >= 0) {
            // A player already at or above the limit stays put on "up" (the clamp would turn it down)
            if (direction > 0 && dmrVolume >= apincer.music.core.Settings.getRendererVolumeLimit(getApplicationContext())) return;
            int step = 5 * (direction > 0 ? 1 : -1);
            setVolume(dmrVolume + step);
        }
    }

    private java.util.Timer sleepTimer;
    private volatile long sleepTimerEndTimeMs = 0;
    private volatile long sleepTimerMinutes = 0;
    private volatile boolean sleepTimerEndOfTrack = false;
    // Bumped by every setSleepTimer call; a fade from an older timer stops and clears nothing
    private final java.util.concurrent.atomic.AtomicInteger sleepTimerGeneration = new java.util.concurrent.atomic.AtomicInteger();
    private final Object sleepTimerLock = new Object(); // not `this`: handleTrackStartEvent holds that

    /** Pauses at a natural track end when "end of track" sleep is armed; true if it did. */
    private boolean stopForEndOfTrackSleep() {
        if (!sleepTimerEndOfTrack) return false;
        sleepTimerEndOfTrack = false;
        sleepTimerEndTimeMs = 0;
        Log.i(TAG, "Sleep timer: stopping at end of track");
        pausePlayer();
        return true;
    }

    @Override
    public void setSleepTimer(long minutes, boolean endOfTrack) {
        synchronized (sleepTimerLock) {
            armSleepTimer(minutes, endOfTrack);
        }
    }

    private void armSleepTimer(long minutes, boolean endOfTrack) {
        int generation = sleepTimerGeneration.incrementAndGet();
        if (sleepTimer != null) {
            sleepTimer.cancel();
            sleepTimer = null;
        }
        boolean wasEndOfTrack = sleepTimerEndOfTrack;
        sleepTimerEndOfTrack = endOfTrack;
        if (endOfTrack && !wasEndOfTrack) {
            // A gapless follower would start without passing the track-end check: take it back
            lastPreloadedTrackId = -1;
            scheduler.execute(() -> handNextToPlayer(null));
        } else if (!endOfTrack && wasEndOfTrack && isPlaying()) {
            scheduler.execute(this::preloadNextTrackSafe);
        }
        sleepTimerMinutes = 0;
        if (minutes <= 0 && !endOfTrack) {
            sleepTimerEndTimeMs = 0;
            return;
        }
        if (endOfTrack) {
            sleepTimerEndTimeMs = -1;
            return;
        }
        long durationMs = minutes * 60 * 1000L;
        sleepTimerMinutes = minutes;
        sleepTimerEndTimeMs = System.currentTimeMillis() + durationMs;
        sleepTimer = new java.util.Timer("SleepTimer", true);
        sleepTimer.schedule(new java.util.TimerTask() {
            @Override
            public void run() {
                fadeOutAndPause(generation);
            }
        }, durationMs);
    }

    @Override
    public long getSleepTimerRemainingMs() {
        if (sleepTimerEndOfTrack) return -1;
        if (sleepTimerEndTimeMs <= 0) return 0;
        return Math.max(0, sleepTimerEndTimeMs - System.currentTimeMillis());
    }

    @Override
    public long getSleepTimerMinutes() {
        return sleepTimerEndTimeMs > 0 ? sleepTimerMinutes : 0;
    }

    /** Clears the countdown once its fade is done, unless a newer timer was set meanwhile. */
    private void finishSleepTimer(int generation) {
        synchronized (sleepTimerLock) {
            if (generation != sleepTimerGeneration.get()) return;
            sleepTimerEndTimeMs = 0;
            sleepTimerMinutes = 0;
            sleepTimerEndOfTrack = false;
        }
    }

    /**
     * Fades a renderer down from its real volume, pauses, then restores that volume so the next
     * Play is not silent. When the volume cannot be read it pauses without fading, so the
     * fade can never make playback louder. Only a renderer MusicMate drives is faded (a
     * monitored stream cannot be paused), and not a portable player that drops actions under
     * volume bursts. A newer timer (or Turn Off) set during the fade
     * stops it before the pause.
     */
    private void fadeOutAndPause(int generation) {
        new Thread(() -> {
            PlaybackTarget target = getPlayer();
            String rendererId = isControllable(target)
                    && ((DMRPlayer) target).getDeviceProfile().canFadeVolume() ? target.getTargetId() : null;
            int original = -1;
            try {
                try {
                    original = rendererId != null ? mediaHub.playerGetVolume(rendererId, 2000) : -1;
                    if (original > 0) {
                        for (int quarter = 3; quarter >= 1 && generation == sleepTimerGeneration.get(); quarter--) {
                            mediaHub.playerSetVolume(rendererId, original * quarter / 4);
                            Thread.sleep(500);
                        }
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, "Sleep fade failed; pausing without it", e); // the pause must still happen
                }
                if (generation == sleepTimerGeneration.get()) {
                    pausePlayer();
                    if (original > 0) Thread.sleep(500); // let the pause land before the level comes back
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                Log.w(TAG, "Sleep timer pause failed", e);
            } finally {
                if (original > 0) {
                    try {
                        mediaHub.playerSetVolume(rendererId, original);
                        dmrVolume = original;
                    } catch (Exception e) {
                        Log.w(TAG, "Sleep fade: could not restore volume", e);
                    }
                }
                finishSleepTimer(generation);
            }
        }, "SleepFade").start();
    }

    private void fallbackToNextTrack(PlaybackTarget player) {
        if (stopForEndOfTrackSleep()) return; // the fallback fires only after the full track length
        Track current = getNowPlayingSong();
        Track expectedNext = queueManager.getNextTrack();

        if (expectedNext == null) {
            Log.w(TAG, "Fallback: No next track (queue ended), stopping playback");
            if (player != null && player.isStreaming()) {
                internalStopOnDMRPlayer(player);
            } else {
                stopPlaying();
            }
            return;
        }

        // Check if renderer already moved
        if (current != null && current.getId() == expectedNext.getId()) {
            Log.d(TAG, "Fallback skipped: renderer already advanced");
            return;
        }

        Log.w(TAG, "Fallback: Forcing next → " + expectedNext.getTitle());
        queueManager.setPlaybackTrack(expectedNext);
        if (player != null && player.isStreaming() && isControllable(player)) {
            internalPlayOnDMRPlayer(player, expectedNext);
        } else {
            playSong(expectedNext);
        }
    }

    @Override
    public List<PlaybackTarget> getPlaybackTargets() {
        return mediaHub.getPlaybackTargets();
    }

    @Override
    public void addLocalPlaybackTarget(PlaybackTarget playbackTarget, boolean purgeExisting) {
        mediaHub.addLocalPlaybackTarget(playbackTarget, purgeExisting);
    }

    @Override
    public void refreshPlayerDiscovery() {
        refreshLocalOutput();
        if (mediaHub != null) {
            mediaHub.refreshDiscovery();
        }
    }

    @Override
    public PlaybackTarget getPlayer() {
        return getActivePlayer();
    }

    /** The format MusicMate asked this USB DAC to run at, or null when Android's default applies. */
    public android.media.AudioFormat getUsbOutputFormat(int deviceId) {
        PlaybackTarget target = getPlayer();
        if (androidPlayer == null || target == null
                || !ExternalAndroidPlayer.LOCAL_TARGET_ID.equals(target.getTargetId())) {
            return null;
        }
        return androidPlayer.getUsbOutputFormat(deviceId);
    }

    @Override
    public void switchPlayer(String targetId, boolean controlled) {
        //if (targetId.startsWith(STREAMING_PLAYER_PREFIX)) {
        // Find and activate streaming player
        PlaybackTarget newTarget = getPlaybackTargets().stream()
                .filter(target -> target.getTargetId().equals(targetId))
                .findFirst()
                .orElse(null);

        switchPlayer(newTarget, controlled);
    }

    @OptIn(markerClass = UnstableApi.class)
    @Override
    public void switchPlayer(PlaybackTarget newTarget, boolean controlled) {
        if (newTarget != null) {
            if (newTarget instanceof ExternalAndroidPlayer
                    && !ExternalAndroidPlayer.LOCAL_TARGET_ID.equals(newTarget.getTargetId())) return;
            // 1. Resolve the real target (e.g. proxy to actual DMR)
            final PlaybackTarget resolvedTarget = (newTarget.isStreaming()) ? resolveStreamingPlayerTarget(newTarget) : newTarget;

            boolean wasPlaying = isPlaying();
            Track activeTrack = getNowPlayingSong();
            long currentPositionMs = 0;
            apincer.music.core.playback.PlaybackState lastState = playbackStateFlow.getValue();
            if (lastState != null && lastState.currentPositionSecond > 0) {
                currentPositionMs = lastState.currentPositionSecond * 1000L;
            }

            final boolean isSameTarget = currentPlayerFlow.getValue().isPresent() 
                && currentPlayerFlow.getValue().get().getTargetId().equals(resolvedTarget.getTargetId());

            // Automatic switches from network streams follow the player priority:
            // never interrupt what is playing; an idle target never blocks one that starts; two at
            // once: the higher rank wins. The listener's own choice (controlled) always wins.
            if (!controlled) {
                PlaybackTarget current = currentPlayerFlow.getValue().orElse(null);
                if (isSameTarget) return; // nothing changes (e.g. a driven renderer pre-fetching)
                boolean currentJustTookOver = android.os.SystemClock.elapsedRealtime() - automaticSwitchAt < 5000;
                if (current != null && !PlayerPriority.mayTakeOver(
                        PlayerPriority.rank(current, isControllable(current)), isCurrentTargetPlaying(current),
                        currentJustTookOver, PlayerPriority.rank(resolvedTarget, false))) {
                    Log.d(TAG, "Not switching to " + resolvedTarget.getDisplayName() + ": "
                            + current.getDisplayName() + " keeps priority");
                    return;
                }
            }

            // 2. Deactivate current player IF DIFFERENT
            if (!isSameTarget) historyTracker.suspend();
            currentPlayerFlow.getValue().ifPresent(oldTarget -> {
                if (!oldTarget.getTargetId().equals(resolvedTarget.getTargetId())) {
                    deactivatePlayer(oldTarget);
                }
            });

            // "Last player" is the listener's choice: an automatic switch (a stream, an app) is not saved
            if (controlled) apincer.music.core.Settings.setLastPlayerTargetId(getApplicationContext(), resolvedTarget.getTargetId());
            automaticSwitchAt = controlled ? 0 : android.os.SystemClock.elapsedRealtime();

            // Publish the destination before activation: handoff playback and seek route
            // through currentPlayerFlow, as do callbacks from the newly active player.
            if (controlled) {
                // Only a user-chosen DLNA renderer is driven; choosing anything else ends that
                this.controlledPlayerTargetId = resolvedTarget instanceof DMRPlayer ? resolvedTarget.getTargetId() : null;
            }
            currentPlayerFlow.setValue(Optional.of(resolvedTarget));
            // Also read again when the listener picks the same player whose level is still unknown, or when
            // the discovered player replaces its startup placeholder (same id) before a read succeeded
            if (!isSameTarget || (controlled && dmrVolume < 0)) refreshRendererVolume(resolvedTarget);

            // 3. Activate the new player
            if (resolvedTarget instanceof ExternalAndroidPlayer externalPlayer) {
                // Attach local playback updates.
                androidPlayer.registerCallback(externalPlayer, playbackCallback);
                if (controlled && activeTrack != null && !isSameTarget && wasPlaying) {
                    playSong(activeTrack, false);
                    if (currentPositionMs > 1000) {
                        seekTo(currentPositionMs);
                    }
                }
            } else if (resolvedTarget.isStreaming()) {
                startServers();
                if (controlled && activeTrack != null && !isSameTarget && wasPlaying) {
                    mediaHub.playerActivateWithHandoff(resolvedTarget.getTargetId(), playbackCallback, activeTrack, currentPositionMs);
                } else {
                    mediaHub.playerActivate(resolvedTarget.getTargetId(), playbackCallback);
                }
            }

            if (!isSameTarget) {
                // Paused handoff: the new target has nothing loaded, so Play must start the track there
                pendingResume = (controlled && activeTrack != null && !wasPlaying)
                        ? new PendingResume(resolvedTarget.getTargetId(), activeTrack, currentPositionMs)
                        : null;
            }

            postSessionRefresh();
        }
    }

    @Override
    public void setNextSongInQueue() {
        queueManager.setPlaybackTrack(getNowPlayingSong());
        preloadNextTrackSafe();
    }

    /**
     * The current network player left (powered off, or gone from the network): fall back to this
     * phone, paused at the same song and position, and say so. Without this a player that lost power
     * stayed selected and Play went nowhere.
     */
    private void handleRendererLost(String targetId) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            PlaybackTarget current = currentPlayerFlow.getValue().orElse(null);
            if (current == null || targetId == null || !targetId.equals(current.getTargetId())) return;
            Log.w(TAG, "Current player left the network: " + current.getDisplayName());
            // Paused, not playing: the switch then resumes on the phone only when the listener presses Play
            apincer.music.core.playback.PlaybackState last = playbackStateFlow.getValue();
            apincer.music.core.playback.PlaybackState paused = new apincer.music.core.playback.PlaybackState();
            paused.currentState = apincer.music.core.playback.PlaybackState.State.PAUSED;
            paused.currentTrack = getNowPlayingSong();
            paused.currentPositionSecond = last != null ? last.currentPositionSecond : 0;
            paused.durationSecond = last != null ? last.durationSecond : 0;
            playbackStateFlow.setValue(paused);
            android.widget.Toast.makeText(getApplicationContext(),
                    getString(R.string.player_left_network, current.getDisplayName()), android.widget.Toast.LENGTH_LONG).show();
            // Keep the listener's choice: after an outage the next start looks for that player again
            String chosen = apincer.music.core.Settings.getLastPlayerTargetId(getApplicationContext());
            switchPlayer(ExternalAndroidPlayer.LOCAL_TARGET_ID, true);
            apincer.music.core.Settings.setLastPlayerTargetId(getApplicationContext(), chosen);
        });
    }

    private void handleDiscoveredRenderers(List<PlaybackTarget> renderers) {
        if (renderers == null || renderers.isEmpty()) return;

        Optional<PlaybackTarget> currentOpt = currentPlayerFlow.getValue();
        if (currentOpt.isPresent()) {
            PlaybackTarget current = currentOpt.get();
            if (current.isStreaming()) {
                String targetId = current.getTargetId();
                for (PlaybackTarget live : renderers) {
                    if (live != null && live.getTargetId().equals(targetId)) {
                        // Reconcile placeholder with live device data
                        if ("Scanning for players…".equals(current.getDisplayName())
                                || !live.getDisplayName().equals(current.getDisplayName())
                                || !live.getDescription().equals(current.getDescription())) {
                            Log.i(TAG, "Reconciling live DLNA renderer: " + live.getDisplayName() + " [" + targetId + "]");
                            if (dmrStartupTimeoutTask != null) {
                                dmrStartupTimeoutTask.cancel(false);
                                dmrStartupTimeoutTask = null;
                            }
                            currentPlayerFlow.setValue(Optional.of(live));
                            if (mediaHub != null && isControllable(live)) {
                                mediaHub.playerActivate(targetId, playbackCallback);
                            }
                            postSessionRefresh();
                            // A read made while only the placeholder existed found no device
                            if (dmrVolume < 0) refreshRendererVolume(live);
                        }
                        break;
                    }
                }
            }
        }
    }

    private PlaybackTarget resolveStreamingPlayerTarget(PlaybackTarget player) {
        if (!player.isStreaming()) return player;

        String incomingIp = NetworkUtils.extractIpAddress(player.getDescription());
        if (incomingIp.isEmpty()) return player;

        for (PlaybackTarget dev : getPlaybackTargets()) {
            if (dev != null && dev.isStreaming() && dev != player) {
                String devIp = NetworkUtils.extractIpAddress(dev.getDescription());
                if (!devIp.isEmpty() && incomingIp.equals(devIp)) {
                    return dev;
                }
            }
        }
        return player;
    }

    /**
     * True when MusicMate drives this target as a DLNA renderer: a DMRPlayer the user chose
     * (switchPlayer(..., controlled=true)). A passive HTTP stream (a browser, or a renderer driven
     * by another control point) is only followed. It used to count any streaming target, and
     * adopted the first one asked about, so passive streams were ignored as "controlled".
     */
    public boolean isControllable(PlaybackTarget player) {
        return player instanceof DMRPlayer && player.getTargetId().equals(controlledPlayerTargetId);
    }

    // A passive stream reports no state; it counts as playing for the track's length after its request
    private volatile long passiveStreamBusyUntil;
    // When the current target last took over automatically (elapsedRealtime); 0 after a listener choice
    private volatile long automaticSwitchAt;

    /** Is the current target playing? A followed stream is busy for its track's length. */
    private boolean isCurrentTargetPlaying(PlaybackTarget current) {
        if (isMonitoredStream(current)) return android.os.SystemClock.elapsedRealtime() < passiveStreamBusyUntil;
        return isPlaying();
    }

    @Override
    public void onStreamAccess(PlaybackTarget client, Track track) {
        switchPlayer(client, false);
        // Follow the stream only if it is now the current target (it may have lost to music playing,
        // or be a driven renderer pre-fetching its next track)
        PlaybackTarget active = getActivePlayer();
        PlaybackTarget resolved = resolveStreamingPlayerTarget(client);
        if (active == null || !isMonitoredStream(active) || !active.getTargetId().equals(resolved.getTargetId())) {
            Log.d(TAG, "Stream from " + client.getDisplayName() + " not followed; "
                    + (active != null ? active.getDisplayName() : "no player") + " keeps priority");
            return;
        }
        double seconds = track != null && track.getAudioDuration() > 0 ? track.getAudioDuration() : 0;
        passiveStreamBusyUntil = android.os.SystemClock.elapsedRealtime() + Math.max(60_000L, (long) (seconds * 1000) + 15_000L);
        onAccessMediaTrack(track);
    }

    /** An automatic switch drives the target now but keeps the listener's saved choice, so the next start looks for it again. */
    private void switchPlayerKeepingChoice(PlaybackTarget target) {
        String chosen = apincer.music.core.Settings.getLastPlayerTargetId(getApplicationContext());
        switchPlayer(target, true);
        apincer.music.core.Settings.setLastPlayerTargetId(getApplicationContext(), chosen);
    }

    @Override
    public PlaybackTarget getFollowedStream() {
        PlaybackTarget player = getActivePlayer();
        return isMonitoredStream(player) ? player : null;
    }

    /** A streaming target MusicMate only follows: transport commands cannot reach it. */
    public boolean isMonitoredStream(PlaybackTarget player) {
        return player != null && player.isStreaming() && !isControllable(player);
    }

    /**
     * Automatically selects the best available player based on a predefined priority.
     *
     * Priority Order:
     * 1. DMR Player (DLNA/UPnP, target.isStreaming() and target.canReadSate())
     * 2. WebStreaming Player (target.isStreaming())
     *
     * @return An Optional containing the highest-priority player found, or Optional.empty() if no suitable player is available.
     */
    public Optional<PlaybackTarget> autoSelectBestPlayer() {
        // Startup / fallback default: DLNA renderer > local playback. A passive
        // stream is driven by another device and cannot be chosen (PlayerPriority).
        List<PlaybackTarget> targets = getPlaybackTargets();
        if (targets == null || targets.isEmpty()) return Optional.empty();
        PlaybackTarget best = null;
        int bestRank = 0;
        for (PlaybackTarget target : targets) {
            if (target == null) continue;
            int rank;
            if (target instanceof DMRPlayer) rank = PlayerPriority.RENDERER;
            else if (target.isStreaming()) continue;
            else rank = PlayerPriority.rank(target, false);
            if (rank > bestRank) {
                best = target;
                bestRank = rank;
            }
        }
        if (best != null) Log.d(TAG, "Auto-select: " + best.getTargetId());
        return Optional.ofNullable(best);
    }

    private void initWebUIAssets(Context context) {
        try {
            String assetDir = "webui";
            // Per your code, this will delete and re-copy on every service creation.
            ApplicationUtils.deleteFilesFromAndroidFilesDir(context, assetDir);
            ApplicationUtils.copyDirToAndroidFilesDir(context, assetDir);
            ApplicationUtils.copyFileToAndroidFilesDir(context, "playlists.json",  assetDir+"/playlists.json");
            ApplicationUtils.copyFileToAndroidFilesDir(context, "noto_sans_thai_semi_bold.ttf",  assetDir+"/noto_sans_thai.ttf");
        } catch (IOException e) {
            Log.e(TAG, "Failed to copy web assets", e);
        }
    }

    //
    @Override
    public Track getNowPlayingSong() {
        return currentTrackFlow.getValue().orElse(null);
    }

    public String getLibraryNames() {
        return mediaHub.getLibraryNames();
    }

    /**
     * Allows clients (like MediaServerManager) to observe the service's status.
     */
    public LiveData<MediaServerHub.ServerStatus> getStatusLiveData() {
        return statusLiveData;
    }

    // ==================== State Notifications ====================

    private synchronized void handleTrackStartEvent(Track track) {
        if (track == null) return;

        long trackId = track.getId();

        // Avoid duplicate events unless the fallback task has already completed or repeat mode is active
        boolean fallbackActive = nextTrackTask != null && !nextTrackTask.isDone();
        boolean isRepeatOne = queueManager != null && queueManager.getRepeatMode() == apincer.music.core.repository.QueueManager.RepeatMode.ONE;
        if (trackId == lastPlaybackTrackId && fallbackActive && !isRepeatOne) {
            Log.d(TAG, "Event ignored (duplicate): " + track.getTitle());
            return;
        }

        lastPlaybackTrackId = trackId;
        lastPreloadedTrackId = -1; // the new track's follower has not been handed to the player yet

        Log.d(TAG, "Event-driven: Track started → " + track.getTitle());

        // 1. Sync queue with actual renderer state
        queueManager.setPlaybackTrack(track);

        // 2. Preload next track with 5-second stabilization delay (prevents initial playback stutter)
        schedulePreloadNextTrack(track);

        // 3. Setup fallback timer
        scheduleFallback(track);
    }

    private void schedulePreloadNextTrack(Track track) {
        if (preloadTask != null && !preloadTask.isDone()) {
            preloadTask.cancel(false);
        }

        PlaybackTarget activePlayer = getActivePlayer();
        boolean isHiBy = (activePlayer instanceof apincer.music.core.playback.DMRPlayer && ((apincer.music.core.playback.DMRPlayer) activePlayer).isHiBy())
                || mediaHub.isCurrentRendererHiBy();
        // SAFE-BY-DEFAULT: Only DMRPlayer instances that explicitly report supportsPreload() = true
        // may use UPnP SetNextAVTransportURI. Non-DMR players (WebStreamingPlayer) and unknown
        // targets must NEVER default to supportsPreload = true.
        boolean supportsPreload = (activePlayer instanceof apincer.music.core.playback.DMRPlayer)
                && ((apincer.music.core.playback.DMRPlayer) activePlayer).supportsPreload();

        if (isHiBy || !supportsPreload) {
            Log.d(TAG, "Renderer (" + (activePlayer != null ? activePlayer.getDisplayName() : "Unknown") + ") does not support UPnP SetNextAVTransportURI. Pre-caching stream in memory for discrete handover.");
            Track next = queueManager.getNextTrack();
            if (next != null) {
                AudioStreamCacheManager.getInstance().preloadTrack(next);
            }
            return;
        }

        // Compute a dynamic preload delay:
        // Fire SetNextAVTransportURI at 60% of the track's duration so the renderer
        // has time to confirm playback is fully established before the next URI is queued.
        // Use max(deviceGaplessDelayMs, 60% duration) but never more than the last 30s
        // of the track, to maintain gapless crossfade behaviour on long tracks.
        long deviceGaplessDelayMs = (activePlayer instanceof apincer.music.core.playback.DMRPlayer)
                ? ((apincer.music.core.playback.DMRPlayer) activePlayer).getDeviceProfile().getGaplessDelayMs()
                : 5000;

        long trackDurationMs = track != null && track.getAudioDuration() > 0
                ? (long) (track.getAudioDuration() * 1000)
                : 0;

        long preloadDelayMs;
        if (trackDurationMs > 0) {
            long sixtyPctMs = (long) (trackDurationMs * 0.60);
            long thirtySecFromEnd = Math.max(0, trackDurationMs - 30_000);
            // Clamp: at least deviceGaplessDelay, at most 30s before end of track
            preloadDelayMs = Math.min(Math.max(sixtyPctMs, deviceGaplessDelayMs), thirtySecFromEnd);
            Log.d(TAG, "Gapless preload scheduled in " + (preloadDelayMs / 1000) + "s"
                    + " (60% of " + (trackDurationMs / 1000) + "s track)");
        } else {
            preloadDelayMs = deviceGaplessDelayMs;
            Log.d(TAG, "Gapless preload scheduled in " + (preloadDelayMs / 1000) + "s (no duration metadata)");
        }

        preloadTask = scheduler.schedule(() -> {
            preloadNextTrackSafe();
        }, preloadDelayMs, TimeUnit.MILLISECONDS);
    }

    /**
     * Re-checks a follower already handed to the player after a queue edit: replaces it with the
     * queue's current next track, or clears it when the queue now ends here.
     */
    private void revalidatePreloadedNext() {
        preloadRecheckPending.set(false);
        long preloaded = lastPreloadedTrackId;
        if (preloaded == -1) return; // nothing handed over yet; the scheduled preload reads the queue then
        Track next = queueManager.getNextTrack();
        if (next != null && next.getId() == preloaded) return;

        Log.d(TAG, "Gapless: Queue changed, replacing preloaded next → " + (next != null ? next.getTitle() : "none"));
        lastPreloadedTrackId = -1;
        if (next != null) {
            preloadNextTrackSafe();
        } else {
            handNextToPlayer(null);
        }
    }

    private void preloadNextTrackSafe() {
        if (sleepTimerEndOfTrack) {
            Log.d(TAG, "Gapless: Skipped, sleep timer stops at end of this track");
            return;
        }
        Track next = queueManager.getNextTrack();

        if (next == null) {
            Log.d(TAG, "Gapless: No next track");
            return;
        }

        if (next.getId() == lastPreloadedTrackId) {
            Log.d(TAG, "Gapless: Already preloaded → " + next.getTitle());
            return;
        }

        lastPreloadedTrackId = next.getId();

        Log.d(TAG, "Gapless: Preloading → " + next.getTitle());
        AudioStreamCacheManager.getInstance().preloadTrack(next);
        handNextToPlayer(next);
    }

    /** Gives the gapless follower to the active player; {@code null} clears a queued one. */
    private void handNextToPlayer(Track next) {
        PlaybackTarget activePlayer = getActivePlayer();
        boolean isHiBy = (activePlayer instanceof apincer.music.core.playback.DMRPlayer && ((apincer.music.core.playback.DMRPlayer) activePlayer).isHiBy())
                || mediaHub.isCurrentRendererHiBy();
        boolean supportsPreload = (activePlayer instanceof apincer.music.core.playback.DMRPlayer)
                && ((apincer.music.core.playback.DMRPlayer) activePlayer).supportsPreload();

        if (isLocalTarget()) {
            androidPlayer.setNextTrack(next);
        } else if (activePlayer != null && isControllable(activePlayer) && !isHiBy && supportsPreload) {
            mediaHub.setNextTrack(next); // SetNextAVTransportURI
        }
    }

    private void scheduleFallback(Track song) {
        PlaybackTarget activePlayer = getActivePlayer();
        if (activePlayer == null || !activePlayer.isStreaming() || !isControllable(activePlayer)) {
            return; // Safety fallback timer is strictly for controllable DLNA/DMR streaming renderers
        }

        if (nextTrackTask != null && !nextTrackTask.isDone()) {
            nextTrackTask.cancel(false);
        }

        long durationMs = (long) (song.getAudioDuration() * 1000);
        if (durationMs <= 0) return;

        // Schedule safety fallback ONLY after 100% track duration + 1.5s grace period
        // so current track plays completely to the end without getting cut off
        long delay = durationMs + 1500;

        Log.d(TAG, "Fallback transition scheduled in " + (delay / 1000) + " sec (after full track completion)");

        nextTrackTask = scheduler.schedule(() -> {
            Log.w(TAG, "Track end fallback triggered after full duration!");

            currentPlayerFlow.getValue().ifPresentOrElse(
                    this::fallbackToNextTrack,
                    () -> Log.w(TAG, "Fallback transition skipped: no active playback target")
            );

        }, delay, TimeUnit.MILLISECONDS);
    }

    private void resetGaplessState() {
        lastPreloadedTrackId = -1;
        lastPlaybackTrackId = -1;

        if (preloadTask != null) {
            preloadTask.cancel(true);
            preloadTask = null;
        }

        if (nextTrackTask != null) {
            nextTrackTask.cancel(true);
            nextTrackTask = null;
        }

        if (trackStartTask != null) {
            trackStartTask.cancel(true);
            trackStartTask = null;
        }

        AudioStreamCacheManager.getInstance().cancelPendingPreloads();
    }

    @Override
    public void onMediaTrackChanged(Track song) {
        currentTrackFlow.setValue(Optional.ofNullable(song));
        apincer.music.core.playback.PlaybackState state = new apincer.music.core.playback.PlaybackState();
        state.currentState = apincer.music.core.playback.PlaybackState.State.PLAYING;
        state.currentTrack = song;
        state.currentPositionSecond = 0;
        onPlaybackStateChanged(state);

        // EVENT-DRIVEN PIPELINE ENTRY
        handleTrackStartEvent(song);
    }

    @Override
    public void onAccessMediaTrack(Track song) {
        // Guard: Do NOT let passive HTTP access requests hijack an active controlled playback session.
        // When a DLNA renderer pre-fetches the next track (triggered by SetNextAVTransportURI),
        // it issues an HTTP GET for the next song. That request must NOT reset currentTrack,
        // timers, or preload state — the DMR's GENA events and polling handle transitions.
        PlaybackTarget activePlayer = getActivePlayer();
        if (activePlayer != null && isControllable(activePlayer)) {
            Log.d(TAG, "onAccessMediaTrack: Ignoring passive HTTP request for '"
                    + (song != null ? song.getTitle() : "null")
                    + "' — active controlled DMR session in progress.");
            return;
        }

        Track current = getNowPlayingSong();
        if (current != null && song != null && current.getId() == song.getId()) {
            // Track is already active, do not interrupt playback state
            return;
        }
        currentTrackFlow.setValue(Optional.ofNullable(song));
        apincer.music.core.playback.PlaybackState state = new apincer.music.core.playback.PlaybackState();
        state.currentState = apincer.music.core.playback.PlaybackState.State.PLAYING;
        state.currentTrack = song;
        state.currentPositionSecond = 0;
        onPlaybackStateChanged(state);
        
        // EVENT-DRIVEN PIPELINE ENTRY
        handleTrackStartEvent(song);
    }

    /**
     * A deletion notice arrives as an intent that any app can send, so only tracks that are gone from the
     * library leave the queue. The lookup runs off the main thread; the queue changes on it.
     */
    private void onDeletionNotice(long[] trackIds) {
        scheduler.execute(() -> {
            long[] gone = java.util.Arrays.stream(trackIds)
                    .filter(id -> tagRepos == null || tagRepos.findById(id) == null).toArray();
            if (gone.length < trackIds.length) Log.w(TAG, "Ignored a deletion notice for tracks still in the library");
            if (gone.length > 0) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> onTracksDeleted(gone));
        });
    }

    @Override
    public void onTrackDeleted(long trackId) {
        onTracksDeleted(new long[]{trackId});
    }

    /** Removes every deleted track first, then advances once, so playback never starts one that is also going. */
    private void onTracksDeleted(long[] trackIds) {
        Track current = getNowPlayingSong();
        boolean wasPlaying = isPlaying();
        boolean isCurrent = false;
        for (long trackId : trackIds) {
            if (current != null && current.getId() == trackId) isCurrent = true;
            if (pendingResume != null && pendingResume.track != null && pendingResume.track.getId() == trackId) {
                pendingResume = null;
            }
            if (queueManager != null) queueManager.removeTrackById(trackId);
        }
        if (isCurrent) {
            Log.i(TAG, "Currently playing track deleted (ID " + current.getId() + ").");
            if (isMonitoredStream(getActivePlayer())) {
                currentTrackFlow.setValue(Optional.empty());
                return;
            }
            // The queue keeps the deleted track's follower; null means it was the last track
            Track next = (queueManager != null) ? queueManager.getNextTrack(true) : null;
            if (next != null && wasPlaying) {
                playSong(next);
            } else {
                stopPlaying();
                currentTrackFlow.setValue(Optional.ofNullable(next));
            }
        }
    }

    /**
     * A moved song stays in the queue and keeps playing. The new path comes from the library, never
     * from the caller, so another app cannot point the queue at a file of its choosing.
     */
    public void onTrackMoved(long trackId) {
        // The library lookup must not run on the main thread, where the intent arrives
        scheduler.execute(() -> {
            Track moved = tagRepos != null ? tagRepos.findById(trackId) : null;
            if (moved == null || moved.getPath() == null) return;
            if (queueManager != null) queueManager.replaceTrack(moved);
            Track current = getNowPlayingSong();
            boolean playing = current != null && current.getId() == trackId;
            if (playing && !moved.getPath().equals(current.getPath())) {
                // Tracks compare by their library key, which a move keeps, so the state flow would ignore a new instance
                current.copy(moved);
                if (isLocalTarget()) {
                    // Re-pointing drops a follower that was already handed over; one not handed yet follows the usual timing
                    boolean handedFollower = lastPreloadedTrackId != -1;
                    androidPlayer.repointPlaying(moved);
                    if (handedFollower) {
                        lastPreloadedTrackId = -1;
                        preloadNextTrackSafe();
                    }
                }
            } else if (lastPreloadedTrackId == trackId && isLocalTarget()) {
                // The phone's preloaded follower still names the old file (a renderer fetches by id, so it is unaffected)
                lastPreloadedTrackId = -1;
                preloadNextTrackSafe();
            }
        });
    }

    @Override
    public void onTrackDeleted(Track tag) {
        if (tag != null) {
            onTrackDeleted(tag.getId());
        }
    }

    @Override
    public void onPlaybackStateChanged(apincer.music.core.playback.PlaybackState state) {
        observeListeningState(state);
        playbackStateFlow.setValue(state);
        // Local playback reaches the session through ExoPlayer itself
        if (!isLocalTarget()) postSessionRefresh();
    }

    @Override
    public void onPlaybackStateElapsedTime(long elapsedTimeMS) {
        apincer.music.core.playback.PlaybackState state = playbackStateFlow.getValue();
        if (state != null) {
            // Create a copy — StateFlow uses reference equality and silently drops
            // setValue() calls with the same object instance, even if fields changed.
            apincer.music.core.playback.PlaybackState updated = state.copy();
            updated.currentPositionSecond = elapsedTimeMS;
            observeListeningState(updated);
            if (acceptingHistory && updated.currentTrack != null && elapsedTimeMS >= 0) {
                historyTracker.onPosition(updated.currentTrack.getId(), elapsedTimeMS * 1000L,
                        android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis());
            }
            playbackStateFlow.setValue(updated);
        }
    }

    private void observeListeningState(apincer.music.core.playback.PlaybackState state) {
        if (!acceptingHistory) return;
        if (state == null || state.currentTrack == null || state.currentState == null) {
            historyTracker.suspend();
            return;
        }
        double duration = state.durationSecond > 0 ? state.durationSecond : state.currentTrack.getAudioDuration();
        long durationMs = Double.isFinite(duration) && duration > 0 ? (long) (duration * 1000) : 0;
        historyTracker.onState(state.currentTrack.getId(), durationMs,
                state.currentState == apincer.music.core.playback.PlaybackState.State.PLAYING,
                android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis());
    }

    @Override
    public AutoCloseable subscribePlaybackState(Consumer<PlaybackState> consumer, Consumer<Throwable> onErrorConsumer) {
        return flowSubscribe(playbackStateFlow, consumer, onErrorConsumer);
    }

    @Override
    public AutoCloseable subscribeNowPlayingSong(
            Consumer<Optional<Track>> onNextConsumer,
            Consumer<Throwable> onErrorConsumer
    ) {
        return flowSubscribe(currentTrackFlow, onNextConsumer, onErrorConsumer);
    }

    @Override
    public AutoCloseable subscribePlaybackTarget(Consumer<Optional<PlaybackTarget>> consumer, Consumer<Throwable> onErrorConsumer) {
        return flowSubscribe(currentPlayerFlow, consumer, onErrorConsumer);
    }

    /** Lightweight Java-compatible StateFlow subscriber using the single-thread scheduler. */
    private <T> AutoCloseable flowSubscribe(
            StateFlow<T> flow,
            Consumer<T> onNext,
            Consumer<Throwable> onError) {
        // Emit current value immediately
        try { onNext.accept(flow.getValue()); } catch (Throwable t) {
            try { onError.accept(t); } catch (Exception ignored) {}
        }
        final java.util.concurrent.atomic.AtomicReference<T> lastRef =
                new java.util.concurrent.atomic.AtomicReference<>(flow.getValue());

        ScheduledFuture<?> task = scheduler.scheduleWithFixedDelay(() -> {
            try {
                T current = flow.getValue();
                if (current != lastRef.get()) {
                    lastRef.set(current);
                    onNext.accept(current);
                }
            } catch (Throwable t) {
                try { onError.accept(t); } catch (Exception ignored) {}
            }
        }, 500, 500, TimeUnit.MILLISECONDS);

        return () -> task.cancel(false);
    }

    // ==================== Binder ====================

    public class MusicMateServiceImplBinder extends Binder implements MusicMateServiceBinder {
        @Override
        public PlaybackService getPlaybackService() {
            return MusicMateServiceImpl.this;
        }
        @Override
        public MediaServerHub getMediaServerHub() {
            return mediaHub;
        }

        public MusicMateServiceImpl getService() {
            return MusicMateServiceImpl.this;
        }
    }

    @androidx.annotation.Nullable
    @Override
    public MediaLibrarySession onGetSession(androidx.media3.session.MediaSession.ControllerInfo controllerInfo) {
        return mediaLibrarySession;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        // The app's own screens bind without an action; every media client, old or new, binds with one
        if (intent != null && intent.getAction() != null) {
            return super.onBind(intent);
        }
        return new MusicMateServiceImplBinder();
    }
}
