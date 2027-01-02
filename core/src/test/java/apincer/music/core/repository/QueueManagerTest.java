package apincer.music.core.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Proxy;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import apincer.music.core.model.Track;
import apincer.music.core.model.AudioTag;
import apincer.music.core.model.PlaylistEntry;
import apincer.music.core.model.SearchCriteria;
import apincer.music.core.repository.spi.DbHelper;

public class QueueManagerTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private QueueManager queueManager;
    private List<Track> savedQueue;
    private final List<Track> smartCandidates = new ArrayList<>();
    private String smartState = "";
    private TagRepository repository;
    private Runnable queryHook;
    private final List<Track> unplayedCandidates = new ArrayList<>();
    private final List<Track> rediscoverCandidates = new ArrayList<>();
    private long rediscoverCutoff;

    private Track createDummyTrack(long id, String title) {
        return (Track) Proxy.newProxyInstance(
                Track.class.getClassLoader(),
                new Class<?>[]{Track.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getId".equals(name)) return id;
                    if ("getTitle".equals(name)) return title;
                    if ("getUniqueKey".equals(name)) return "key_" + id;
                    if (method.getReturnType().equals(boolean.class)) return false;
                    if (method.getReturnType().equals(int.class)) return 0;
                    if (method.getReturnType().equals(long.class)) return 0L;
                    if (method.getReturnType().equals(double.class)) return 0.0;
                    return null;
                }
        );
    }

    @Before
    public void setUp() {
        savedQueue = new ArrayList<>();
        DbHelper dummyDbHelper = (DbHelper) Proxy.newProxyInstance(
                DbHelper.class.getClassLoader(),
                new Class<?>[]{DbHelper.class},
                (proxy, method, args) -> {
                    String methodName = method.getName();
                    if ("findUnplayed".equals(methodName)) return new ArrayList<>(unplayedCandidates);
                    if ("findRediscover".equals(methodName)) {
                        rediscoverCutoff = (long) args[0];
                        return new ArrayList<>(rediscoverCandidates);
                    }
                    if ("getSmartQueueState".equals(methodName)) return smartState;
                    if ("saveSmartQueueState".equals(methodName)) { smartState = (String) args[0]; return null; }
                    if ("findMySongs".equals(methodName) || "findRecentlyAdded".equals(methodName)) {
                        if (queryHook != null) queryHook.run();
                        return new ArrayList<>(smartCandidates);
                    }
                    if ("getPlayingQueue".equals(methodName)) {
                        return savedQueue;
                    } else if ("savePlayingQueue".equals(methodName)) {
                        if (args != null && args.length > 0 && args[0] instanceof List) {
                            savedQueue = new ArrayList<>((List<Track>) args[0]);
                        }
                        return null;
                    } else if ("getShuffleMode".equals(methodName)) {
                        return false;
                    } else if ("getRepeatMode".equals(methodName)) {
                        return "OFF";
                    } else if ("saveShuffleMode".equals(methodName) || "saveRepeatMode".equals(methodName)) {
                        return null;
                    } else if ("addToPlayingQueue".equals(methodName)) {
                        return null;
                    } else if ("emptyPlayingQueue".equals(methodName)) {
                        savedQueue.clear();
                        return null;
                    }
                    if (method.getReturnType().equals(boolean.class)) return false;
                    if (method.getReturnType().equals(int.class)) return 0;
                    if (method.getReturnType().equals(long.class)) return 0L;
                    return null;
                }
        );

        TagRepository dummyTagRepos = new TagRepository(null, dummyDbHelper);
        queueManager = new QueueManager(dummyTagRepos);
        repository = dummyTagRepos;
    }

    private Track playable(long id) throws Exception {
        AudioTag track = new AudioTag();
        track.setId(id);
        track.setPath(temporaryFolder.newFile("song-" + id + ".flac").getPath());
        track.setUniqueKey("song-" + id);
        return track;
    }

    @Test
    public void replaceTrack_movedSongKeepsItsPlaceAndThePlayingPosition() throws Exception {
        queueManager.savePlayingQueue(java.util.Arrays.asList(playable(1), playable(2), playable(3)));
        queueManager.setCurrentTrack(queueManager.getSongs().get(1));
        AudioTag moved = new AudioTag();
        moved.setId(2);
        moved.setUniqueKey("song-2");
        moved.setPath(temporaryFolder.newFile("organized-2.flac").getPath());

        assertTrue(queueManager.replaceTrack(moved));

        assertEquals(3, queueManager.getQueueSize());
        assertEquals(1, queueManager.getCurrentIndex());
        assertEquals(moved.getPath(), queueManager.getCurrentTrack().getPath());
        assertEquals(java.util.Arrays.asList(1L, 2L, 3L),
                queueManager.getSongs().stream().map(Track::getId).collect(java.util.stream.Collectors.toList()));
        assertFalse(queueManager.replaceTrack(playable(9)));
        assertEquals(3, queueManager.getQueueSize());
    }

    @Test
    public void peekFirstPlayableTrack_skipsMissingFileOnSmartSource() throws Exception {
        AudioTag missing = new AudioTag();
        missing.setId(1);
        missing.setPath(new java.io.File(temporaryFolder.getRoot(), "gone.flac").getPath());
        missing.setUniqueKey("song-1");
        queueManager.setSource(QueueManager.Source.NEW);
        queueManager.savePlayingQueue(java.util.Arrays.asList(missing, playable(2), playable(3)));

        assertEquals(2L, queueManager.peekFirstPlayableTrack().getId());
        assertEquals(3, queueManager.getQueueSize());
    }

    @Test
    public void unplayedUsesHistoryQueryAndPersistsSource() throws Exception {
        smartCandidates.add(playable(1));
        unplayedCandidates.add(playable(2));
        queueManager.setSource(QueueManager.Source.UNPLAYED);
        queueManager.refreshSmartQueue();
        assertEquals(2, queueManager.getCurrentTrack().getId());
        assertEquals(QueueManager.Source.UNPLAYED, new QueueManager(repository).getSource());
    }

    @Test
    public void playlistSourceStateAndPersistence() throws Exception {
        queueManager.setActivePlaylist("Studio Masters");
        assertEquals(QueueManager.Source.PLAYLIST, queueManager.getSource());
        assertEquals("Studio Masters", queueManager.getActivePlaylistName());

        QueueManager restored = new QueueManager(repository);
        assertEquals(QueueManager.Source.PLAYLIST, restored.getSource());
        assertEquals("Studio Masters", restored.getActivePlaylistName());
    }

    @Test
    public void rediscoverUsesThirtyDayCutoffAndRetainsOldestFirstOrder() throws Exception {
        rediscoverCandidates.add(playable(5));
        rediscoverCandidates.add(playable(3));
        long before = System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(30);
        queueManager.setSource(QueueManager.Source.REDISCOVER);
        queueManager.refreshSmartQueue();
        long after = System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(30);
        assertTrue(rediscoverCutoff >= before && rediscoverCutoff <= after);
        assertEquals(5, queueManager.getCurrentTrack().getId());
        assertEquals(3, queueManager.getNextTrack().getId());
        queueManager.emptyPlayingQueue();
        // Queue clearing must not clear listening-history eligibility.
        queueManager.setSource(QueueManager.Source.REDISCOVER);
        queueManager.refreshSmartQueue();
        assertEquals(2, queueManager.getQueueSize());
    }

    @Test
    public void smartQueue_boundsRefillAndAppendsNewCandidates() throws Exception {
        for (int i = 1; i <= 30; i++) smartCandidates.add(playable(i));
        queueManager.setSource(QueueManager.Source.NEW);
        queueManager.refreshSmartQueue();
        assertEquals(20, queueManager.getQueueSize());
        queueManager.setPlaybackTrack(smartCandidates.get(18));
        long stableNext = queueManager.getNextTrack().getId();
        queueManager.refreshSmartQueue();
        assertEquals(30, queueManager.getQueueSize());
        assertEquals(stableNext, queueManager.getNextTrack().getId());
        queueManager.setPlaybackTrack(smartCandidates.get(29));
        queueManager.refreshSmartQueue();
        assertTrue(queueManager.isSmartQueueCaughtUp());
        smartCandidates.add(playable(31));
        queueManager.refreshSmartQueue();
        assertEquals(31, queueManager.getNextTrack().getId());
    }

    private Track song(long id) { return createDummyTrack(id, "Song " + id); }

    private List<Track> range(int from, int to) {
        List<Track> tracks = new ArrayList<>();
        for (int i = from; i <= to; i++) tracks.add(song(i));
        return tracks;
    }

    private static List<Long> longs(long... ids) {
        List<Long> list = new ArrayList<>();
        for (long id : ids) list.add(id);
        return list;
    }

    @Test
    public void playFrom_keepsUnplayedAddedTracksRightAfterTheStartedOne() {
        queueManager.playFrom(range(1, 3), song(1));
        queueManager.setPlaybackTrack(song(1));
        queueManager.addPlayingQueue(song(10));
        queueManager.addPlayNext(song(11));

        assertEquals(2, queueManager.playFrom(range(20, 23), song(21)));

        assertEquals(longs(20, 21, 11, 10, 22, 23), ids(queueManager.getSongs()));
        assertEquals(21L, queueManager.getCurrentTrack().getId());
        assertEquals(11L, queueManager.getNextTrack().getId());
        assertTrue(queueManager.isPlayNext(11L));
        assertEquals(ids(queueManager.getSongs()), ids(savedQueue));
        // Still unheard, so another tap keeps them again
        assertEquals(2, queueManager.playFrom(range(30, 31), song(30)));
        assertEquals(longs(30, 11, 10, 31), ids(queueManager.getSongs()));
    }

    @Test
    public void playFrom_keepsTracksAddedToAnEmptyQueueThatNeverPlayed() {
        queueManager.addPlayingQueue(song(10));
        queueManager.addPlayingQueue(song(11));

        assertEquals(2, queueManager.playFrom(range(1, 2), song(2)));
        assertEquals(longs(1, 2, 10, 11), ids(queueManager.getSongs()));
    }

    @Test
    public void playFrom_dropsAddedTracksThatPlayedOrWereRemoved() {
        queueManager.playFrom(range(1, 2), song(1));
        queueManager.enqueuePlayingQueue(range(10, 12));
        queueManager.setPlaybackTrack(song(10));
        queueManager.removeTrackById(11);

        assertEquals(1, queueManager.playFrom(range(1, 2), song(1)));
        assertEquals(longs(1, 12, 2), ids(queueManager.getSongs()));
    }

    @Test
    public void playFrom_doesNotRepeatAddedTracksFoundInTheNewList() {
        queueManager.addPlayingQueue(song(3));
        queueManager.addPlayingQueue(song(2));

        // 2 is started, so only 3 is kept; it moves up from its place in the list
        assertEquals(1, queueManager.playFrom(range(1, 4), song(2)));
        assertEquals(longs(1, 2, 3, 4), ids(queueManager.getSongs()));
        assertEquals(2L, queueManager.getCurrentTrack().getId());
    }

    @Test
    public void playFrom_playsAddedTracksFirstInShuffle() {
        queueManager.setShuffle(true);
        queueManager.addPlayNext(song(200));

        queueManager.playFrom(range(1, 50), song(25));

        assertEquals(200L, queueManager.getNextTrack().getId());
        java.util.Set<Long> heard = new java.util.HashSet<>();
        for (Track next = queueManager.getCurrentTrack(); next != null; next = queueManager.getNextTrack()) {
            assertTrue(heard.add(next.getId()));
            queueManager.setPlaybackTrack(next);
        }
        assertEquals(51, heard.size());
    }

    @Test
    public void addedTracksAreStillKeptAfterARestart() {
        queueManager.playFrom(range(1, 2), song(1));
        queueManager.setPlaybackTrack(song(1));
        queueManager.addPlayingQueue(song(10));

        QueueManager reopened = new QueueManager(repository);
        assertEquals(1, reopened.playFrom(range(20, 21), song(20)));
        assertEquals(longs(20, 10, 21), ids(reopened.getSongs()));
    }

    @Test
    public void restoreAround_continuesTheOldQueueAfterTheSongPlayingNow() {
        queueManager.playFrom(range(1, 3), song(1));
        queueManager.setPlaybackTrack(song(1));
        queueManager.addPlayNext(song(10));
        QueueManager.Snapshot before = queueManager.snapshot();
        queueManager.playFrom(range(20, 21), song(20));
        queueManager.setPlaybackTrack(song(20));

        queueManager.restoreAround(before, song(20));

        assertEquals(longs(1, 20, 10, 2, 3), ids(queueManager.getSongs()));
        assertEquals(10L, queueManager.getNextTrack().getId());
        assertTrue(queueManager.isPlayNext(10L));
    }

    @Test
    public void restoreAround_putsANeverStartedQueueAfterTheSongPlayingNow() {
        queueManager.addPlayingQueue(song(10));
        queueManager.addPlayingQueue(song(11));
        QueueManager.Snapshot before = queueManager.snapshot();
        queueManager.playFrom(range(1, 2), song(1));

        queueManager.restoreAround(before, song(1));

        assertEquals(longs(1, 10, 11), ids(queueManager.getSongs()));
        assertEquals(10L, queueManager.getNextTrack().getId());
    }

    /** The whole library queued by hand, playing track 1, with track 50 put next. */
    private List<Track> fullLibraryQueue() throws Exception {
        List<Track> library = new ArrayList<>();
        for (int i = 1; i <= 100; i++) library.add(playable(i));
        queueManager.setPlayingQueue(library);
        queueManager.setPlaybackTrack(library.get(0));
        queueManager.addPlayNext(library.get(49));
        return library;
    }

    @Test
    public void replaceUpcoming_swapsAFullQueueForSourceTracks() throws Exception {
        List<Track> library = fullLibraryQueue();
        smartCandidates.addAll(library.subList(59, 90));
        queueManager.setSource(QueueManager.Source.NEW);

        assertTrue(queueManager.replaceUpcomingFromSource());

        List<Long> expected = new ArrayList<>(java.util.Arrays.asList(1L, 50L));
        for (long id = 60; id < 80; id++) expected.add(id);
        assertEquals(expected, ids(queueManager.getSongs()));
        assertEquals(1L, queueManager.getCurrentTrack().getId());
        assertEquals(50L, queueManager.getNextTrack().getId());
        assertTrue(queueManager.isPlayNext(50L));
        assertTrue(queueManager.isSmartSuggested(60L));
        assertEquals(ids(queueManager.getSongs()), ids(savedQueue));
    }

    @Test
    public void replaceUpcoming_undoRestoresTheWholeQueue() throws Exception {
        fullLibraryQueue();
        List<Long> before = ids(queueManager.getSongs());
        for (int i = 101; i <= 130; i++) smartCandidates.add(playable(i));
        QueueManager.Snapshot snapshot = queueManager.snapshot();
        queueManager.setSource(QueueManager.Source.NEW);
        queueManager.replaceUpcomingFromSource();

        queueManager.restore(snapshot);

        assertEquals(before, ids(queueManager.getSongs()));
        assertEquals(before, ids(savedQueue));
        assertEquals(QueueManager.Source.MANUAL, queueManager.getSource());
        assertEquals(1L, queueManager.getCurrentTrack().getId());
        assertTrue(queueManager.isPlayNext(50L));
    }

    @Test
    public void replaceUpcoming_keepsTheQueueWhenTheSourceFindsNothing() throws Exception {
        fullLibraryQueue();
        List<Long> before = ids(queueManager.getSongs());
        queueManager.setSource(QueueManager.Source.NEW);

        assertFalse(queueManager.replaceUpcomingFromSource());
        assertEquals(before, ids(queueManager.getSongs()));
    }

    @Test
    public void smartQueue_clearDuringLookupCannotRepopulateQueue() throws Exception {
        smartCandidates.add(playable(1));
        queueManager.setSource(QueueManager.Source.NEW);
        queryHook = () -> queueManager.emptyPlayingQueue();
        queueManager.refreshSmartQueue();
        assertEquals(0, queueManager.getQueueSize());
        assertEquals(QueueManager.Source.MANUAL, queueManager.getSource());
    }

    @Test
    public void smartQueue_downloadPredicateAndMissingFilesAreRespected() throws Exception {
        Track download = playable(1);
        AudioTag managedPath = new AudioTag();
        managedPath.setId(2);
        File music = temporaryFolder.newFolder("Music");
        File file = new File(music, "album.flac");
        assertTrue(file.createNewFile());
        managedPath.setPath(file.getPath());
        smartCandidates.add(managedPath); smartCandidates.add(download);
        queueManager.setSource(QueueManager.Source.DOWNLOADS);
        queueManager.refreshSmartQueue();
        assertEquals(1, queueManager.getQueueSize());
        assertEquals(1, queueManager.getCurrentTrack().getId());
        Track gone = playable(3), available = playable(4);
        queueManager.enqueuePlayingQueue(java.util.Arrays.asList(gone, available));
        assertTrue(new File(gone.getPath()).delete());
        assertEquals(4, queueManager.getNextTrack().getId());
    }

    @Test
    public void smartQueue_preservesNextAndPrioritizesManualChoice() throws Exception {
        Track current = playable(1), next = playable(2), suggestion = playable(3), chosen = playable(4);
        queueManager.setPlayingQueue(java.util.Arrays.asList(current, next));
        queueManager.setSource(QueueManager.Source.NEW);
        smartCandidates.add(suggestion);
        queueManager.refreshSmartQueue();
        assertEquals(2, queueManager.getNextTrack().getId());
        queueManager.addPlayingQueue(chosen);
        assertEquals(4, queueManager.getNextTrack().getId());
        assertEquals(1, queueManager.getCurrentTrack().getId());
    }

    @Test
    public void smartQueue_removedSuggestionsDoNotReturnAfterRestart() throws Exception {
        Track first = playable(1), second = playable(2);
        smartCandidates.add(first); smartCandidates.add(second);
        queueManager.setSource(QueueManager.Source.DOWNLOADS);
        queueManager.refreshSmartQueue();
        queueManager.setPlaybackTrack(first);
        queueManager.removeTrackById(2);
        QueueManager restored = new QueueManager(repository);
        restored.refreshSmartQueue();
        assertEquals(QueueManager.Source.DOWNLOADS, restored.getSource());
        assertEquals(1, restored.getQueueSize());
        assertNull(restored.getNextTrack());
    }

    @Test
    public void smartQueue_restoresAnchorAndManualFreezesRefill() throws Exception {
        Track first = playable(1), second = playable(2);
        smartCandidates.add(first); smartCandidates.add(second);
        queueManager.setSource(QueueManager.Source.NEW);
        queueManager.refreshSmartQueue();
        queueManager.setPlaybackTrack(second);
        QueueManager restored = new QueueManager(repository);
        assertEquals(2, restored.getCurrentTrack().getId());
        assertNull(restored.getNextTrack());
        restored.setSource(QueueManager.Source.MANUAL);
        smartCandidates.add(playable(3));
        restored.refreshSmartQueue();
        assertEquals(2, restored.getQueueSize());
        restored.emptyPlayingQueue();
        assertEquals(QueueManager.Source.MANUAL, new QueueManager(repository).getSource());
    }

    @Test
    public void getRandomTrack_emptyQueue_returnsNull() {
        assertNull(queueManager.getRandomTrack());
    }

    @Test
    public void loadPlayingQueue_temporarilyUnavailableStorage_preservesQueueAndPersistence() {
        AudioTag track = new AudioTag();
        track.setId(42L);
        track.setUniqueKey("removable-track");
        track.setPath(new File(temporaryFolder.getRoot(), "unmounted-volume/album/song.flac").getPath());
        savedQueue.add(track);

        queueManager.loadPlayingQueue(true);

        assertEquals(1, queueManager.getQueueSize());
        assertEquals(42L, queueManager.getSongs().get(0).getId());
        assertEquals(1, savedQueue.size());
        assertEquals(42L, savedQueue.get(0).getId());
    }

    @Test
    public void getRandomTrack_singleTrack_returnsThatTrack() {
        Track track = createDummyTrack(101L, "Track 1");

        queueManager.savePlayingQueue(Collections.singletonList(track));

        Track random = queueManager.getRandomTrack();
        assertNotNull(random);
        assertEquals(101L, random.getId());
        assertEquals("Track 1", random.getTitle());
    }

    @Test
    public void getRandomTrack_multipleTracks_returnsValidTrackFromQueue() {
        List<Track> tracks = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            tracks.add(createDummyTrack((long) i, "Track " + i));
        }

        queueManager.savePlayingQueue(tracks);

        for (int i = 0; i < 50; i++) {
            Track random = queueManager.getRandomTrack();
            assertNotNull(random);
            assertTrue(random.getId() >= 1L && random.getId() <= 10L);
        }
    }

    @Test
    public void containsTrack_checksIndexMapCorrectly() {
        Track t1 = createDummyTrack(1L, "Track 1");
        Track t2 = createDummyTrack(2L, "Track 2");
        queueManager.savePlayingQueue(Collections.singletonList(t1));

        assertTrue(queueManager.containsTrack(1L));
        assertTrue(queueManager.containsTrack(t1));
        org.junit.Assert.assertFalse(queueManager.containsTrack(2L));
        org.junit.Assert.assertFalse(queueManager.containsTrack(t2));
    }

    @Test
    public void moveTrack_preservesActiveCurrentTrackIndex() {
        Track t1 = createDummyTrack(1L, "Track 1");
        Track t2 = createDummyTrack(2L, "Track 2");
        Track t3 = createDummyTrack(3L, "Track 3");
        List<Track> list = new ArrayList<>();
        list.add(t1);
        list.add(t2);
        list.add(t3);
        queueManager.savePlayingQueue(list);
        queueManager.setCurrentTrack(t1); // currentIndex = 0

        // Move t3 (index 2) to index 0. Now order is t3, t1, t2. t1 should now be at index 1!
        queueManager.moveTrack(2, 0);
        assertEquals(1, queueManager.getCurrentIndex());
        assertEquals(1L, queueManager.getCurrentTrack().getId());
    }

    @Test
    public void shuffleOrder_preservesSequenceAcrossPlaybackTransitions() {
        List<Track> tracks = new ArrayList<>();
        for (long i = 1; i <= 5; i++) {
            tracks.add(createDummyTrack(i, "Track " + i));
        }
        queueManager.savePlayingQueue(tracks);
        queueManager.setShuffle(true);

        // First track is tracks.get(0) -> track 1
        Track current = tracks.get(0);
        queueManager.setPlaybackTrack(current);

        // Get next track according to shuffle
        Track next1 = queueManager.getNextTrack();
        assertNotNull(next1);

        // Transition to next1
        queueManager.setPlaybackTrack(next1);

        // The next track after next1 must NOT be current (track 1) again
        Track next2 = queueManager.getNextTrack();
        assertNotNull(next2);
        assertTrue(next2.getId() != current.getId());
    }

    @Test
    public void peekNextTrack_followsShuffleOrderWithoutChangingState() {
        List<Track> tracks = new ArrayList<>();
        for (long i = 1; i <= 8; i++) {
            tracks.add(createDummyTrack(i, "Track " + i));
        }
        queueManager.savePlayingQueue(tracks);

        queueManager.setShuffle(true);
        queueManager.setPlaybackTrack(tracks.get(0));

        // Walk the whole shuffled order: every peek names the track playback then moves to
        java.util.Set<Long> visited = new java.util.HashSet<>();
        visited.add(1L);
        for (int step = 1; step < tracks.size(); step++) {
            int indexBefore = queueManager.getCurrentIndex();
            Track peeked = queueManager.peekNextTrack();
            assertNotNull(peeked);
            assertEquals("peek changes no state", indexBefore, queueManager.getCurrentIndex());
            Track next = queueManager.getNextTrack(true);
            assertEquals(next.getId(), peeked.getId());
            assertTrue("no repeats within one pass", visited.add(peeked.getId()));
            queueManager.setPlaybackTrack(next);
        }
        assertNull("end of the shuffled pass", queueManager.peekNextTrack());
    }

    @Test
    public void emptyPlayingQueue_resetsAllState() {
        Track t1 = createDummyTrack(1L, "Track 1");
        queueManager.savePlayingQueue(Collections.singletonList(t1));
        queueManager.setShuffle(true);
        assertEquals(1, queueManager.getQueueSize());

        queueManager.emptyPlayingQueue();
        assertEquals(0, queueManager.getQueueSize());
        assertEquals(-1, queueManager.getCurrentIndex());
        assertNull(queueManager.getNextTrack());
    }

    @Test
    public void setPlaybackTrack_unknownTrack_autoEnqueuesAndSetsPlaybackIndex() {
        Track t1 = createDummyTrack(1L, "Track 1");
        queueManager.savePlayingQueue(Collections.singletonList(t1));
        assertEquals(1, queueManager.getQueueSize());

        Track tExternal = createDummyTrack(999L, "External Stream");
        queueManager.setPlaybackTrack(tExternal);

        assertEquals(2, queueManager.getQueueSize());
        assertEquals(1, queueManager.getCurrentIndex());
        assertNotNull(queueManager.getCurrentTrack());
        assertEquals(999L, queueManager.getCurrentTrack().getId());
        assertTrue(queueManager.containsTrack(999L));
    }

    @Test
    public void addPlayingQueue_existingTrack_movesToEndWithoutDuplicate() {
        Track t1 = createDummyTrack(1L, "Track 1");
        Track t2 = createDummyTrack(2L, "Track 2");
        Track t3 = createDummyTrack(3L, "Track 3");
        List<Track> list = new ArrayList<>();
        list.add(t1);
        list.add(t2);
        list.add(t3);
        queueManager.savePlayingQueue(list);
        queueManager.setCurrentTrack(t1);
        assertEquals(3, queueManager.getQueueSize());

        // Re-adding a non-playing track (t2) repositions it to the end without duplicating
        queueManager.addPlayingQueue(t2);
        assertEquals(3, queueManager.getQueueSize());
        assertEquals(1L, queueManager.getSongs().get(0).getId());
        assertEquals(3L, queueManager.getSongs().get(1).getId());
        assertEquals(2L, queueManager.getSongs().get(2).getId());
    }

    @Test
    public void addPlayingQueue_currentTrack_keepsCurrentIndexInPlace() {
        Track t1 = createDummyTrack(1L, "Track 1");
        Track t2 = createDummyTrack(2L, "Track 2");
        List<Track> list = new ArrayList<>();
        list.add(t1);
        list.add(t2);
        queueManager.savePlayingQueue(list);
        queueManager.setCurrentTrack(t1); // index 0
        assertEquals(0, queueManager.getCurrentIndex());

        // Re-adding the currently playing track t1 keeps it at index 0 so t2 still plays next
        queueManager.addPlayingQueue(t1);
        assertEquals(2, queueManager.getQueueSize());
        assertEquals(0, queueManager.getCurrentIndex());
        assertEquals(t1.getId(), queueManager.getCurrentTrack().getId());
    }

    @Test
    public void isPlayNext_survivesRestartAndForcedReload() {
        Track current = createDummyTrack(1L, "Current");
        Track queued = createDummyTrack(2L, "Queued");
        Track chosen = createDummyTrack(5L, "Chosen");
        queueManager.setPlayingQueue(java.util.Arrays.asList(current, queued));
        queueManager.addPlayNext(chosen);

        QueueManager restored = new QueueManager(repository);
        assertEquals("Play Next marker after restart", true, restored.isPlayNext(5L));
        assertFalse(restored.isPlayNext(2L));
        assertEquals(5L, restored.getNextTrack().getId());

        restored.loadPlayingQueue(true);
        assertTrue(restored.isPlayNext(5L));
        assertFalse(restored.isPlayNext(2L));
    }

    @Test
    public void isPlayNext_restoresWithPlaylistAndIgnoresTracksOutsideQueue() {
        Track current = createDummyTrack(1L, "Current");
        Track chosen = createDummyTrack(5L, "Chosen");
        queueManager.setPlayingQueue(Collections.singletonList(current));
        queueManager.setActivePlaylist("Studio | Masters");
        queueManager.addPlayNext(chosen);

        QueueManager restored = new QueueManager(repository);
        assertEquals(QueueManager.Source.PLAYLIST, restored.getSource());
        assertEquals("Studio | Masters", restored.getActivePlaylistName());
        assertEquals("Play Next marker in playlist after restart", true, restored.isPlayNext(5L));

        savedQueue.removeIf(track -> track.getId() == 5L);
        assertFalse(new QueueManager(repository).isPlayNext(5L));
    }

    @Test
    public void isPlayNext_legacyQueueStateRestoresWithoutMarkers() {
        savedQueue.add(createDummyTrack(1L, "Current"));
        smartState = "MANUAL|1|1,";
        QueueManager restored = new QueueManager(repository);
        assertEquals(1L, restored.getCurrentTrack().getId());
        assertFalse(restored.isPlayNext(1L));

        smartState = "PLAYLIST|1|1,|Studio Masters";
        restored = new QueueManager(repository);
        assertEquals(QueueManager.Source.PLAYLIST, restored.getSource());
        assertEquals("Studio Masters", restored.getActivePlaylistName());
        assertFalse(restored.isPlayNext(1L));
    }

    @Test
    public void isPlayNext_onlyTracksInsertedWithPlayNext() {
        List<Track> list = new ArrayList<>();
        for (long id = 1; id <= 4; id++) list.add(createDummyTrack(id, "Track " + id));
        queueManager.setPlayingQueue(list);
        Track t5 = createDummyTrack(5L, "Track 5");

        // Tracks queued as a list are not "play next"
        assertFalse(queueManager.isPlayNext(2L));
        assertFalse(queueManager.isPlayNext(4L));

        queueManager.addPlayNext(t5);
        assertTrue(queueManager.isPlayNext(5L));

        // Re-added at the end, it is an ordinary queued track again
        queueManager.addPlayingQueue(t5);
        assertFalse(queueManager.isPlayNext(5L));
        assertFalse(new QueueManager(repository).isPlayNext(5L));

        queueManager.addPlayNext(t5);
        queueManager.removeTrackById(5L);
        assertFalse(queueManager.isPlayNext(5L));
        assertFalse(new QueueManager(repository).isPlayNext(5L));

        queueManager.addPlayNext(t5);
        queueManager.setPlayingQueue(list);
        assertFalse(queueManager.isPlayNext(5L));
        assertFalse(new QueueManager(repository).isPlayNext(5L));

        queueManager.addPlayNext(t5);
        queueManager.emptyPlayingQueue();
        assertFalse(queueManager.isPlayNext(5L));
        assertFalse(new QueueManager(repository).isPlayNext(5L));

        // A new list played from the library replaces the queue through savePlayingQueue
        queueManager.setPlayingQueue(list);
        queueManager.addPlayNext(t5);
        List<Track> withT5 = new ArrayList<>(list);
        withT5.add(t5);
        queueManager.savePlayingQueue(withT5);
        assertFalse(queueManager.isPlayNext(5L));
        assertFalse(new QueueManager(repository).isPlayNext(5L));
    }

    @Test
    public void addPlayNext_currentTrack_preservesCurrentIndex() {
        Track t1 = createDummyTrack(1L, "Track 1");
        Track t2 = createDummyTrack(2L, "Track 2");
        List<Track> list = new ArrayList<>();
        list.add(t1);
        list.add(t2);
        queueManager.savePlayingQueue(list);
        queueManager.setCurrentTrack(t1); // index 0

        queueManager.addPlayNext(t1);
        assertEquals(2, queueManager.getQueueSize());
        assertEquals(t1.getId(), queueManager.getCurrentTrack().getId());
    }

    @Test
    public void getNextTrack_repeatModeOne_loopsOnNaturalEnd_advancesOnUserSkip() {
        Track t1 = createDummyTrack(1L, "Track 1");
        Track t2 = createDummyTrack(2L, "Track 2");
        List<Track> list = new ArrayList<>();
        list.add(t1);
        list.add(t2);
        queueManager.savePlayingQueue(list);
        queueManager.setCurrentTrack(t1);
        queueManager.setRepeatMode(QueueManager.RepeatMode.ONE);

        // Natural completion / gapless preloading loops current track
        Track naturalNext = queueManager.getNextTrack(false);
        assertNotNull(naturalNext);
        assertEquals(1L, naturalNext.getId());
        assertEquals(1L, queueManager.getNextTrack().getId());

        // Explicit user skip advances past Repeat One to the next track
        Track userSkipNext = queueManager.getNextTrack(true);
        assertNotNull(userSkipNext);
        assertEquals(2L, userSkipNext.getId());
    }

    private List<Track> queueOf(long... ids) {
        List<Track> list = new ArrayList<>();
        for (long id : ids) list.add(createDummyTrack(id, "Track " + id));
        queueManager.savePlayingQueue(list);
        return list;
    }

    @Test
    public void removeTrack_playingTrack_nextIsItsFollower() {
        List<Track> q = queueOf(1, 2, 3, 4);
        queueManager.setPlaybackTrack(q.get(1));

        queueManager.removeTrack(1);

        assertEquals(3L, queueManager.getNextTrack(true).getId());
        assertEquals(3L, queueManager.getNextTrack(false).getId());
        assertEquals(1L, queueManager.getPreviousTrack().getId());
    }

    @Test
    public void peekNextTrack_listOrderEndAndRepeatAll() {
        List<Track> q = queueOf(1, 2, 3);
        queueManager.setPlaybackTrack(q.get(0));
        assertEquals(2L, queueManager.peekNextTrack().getId());

        queueManager.setPlaybackTrack(q.get(2));
        assertNull("last track, repeat off", queueManager.peekNextTrack());

        queueManager.setRepeatMode(QueueManager.RepeatMode.ALL);
        assertEquals(1L, queueManager.peekNextTrack().getId());
    }

    @Test
    public void peekNextTrack_ignoresRepeatOneLikeTheNextButton() {
        List<Track> q = queueOf(1, 2, 3);
        queueManager.setPlaybackTrack(q.get(0));
        queueManager.setRepeatMode(QueueManager.RepeatMode.ONE);
        assertEquals(2L, queueManager.peekNextTrack().getId());
    }

    @Test
    public void peekNextTrack_afterRemovingPlayingTrack_isItsFollower() {
        List<Track> q = queueOf(1, 2, 3, 4);
        queueManager.setPlaybackTrack(q.get(1));
        queueManager.removeTrack(1);
        assertEquals(3L, queueManager.peekNextTrack().getId());
    }

    @Test
    public void removeTrack_playingFirstTrack_nextIsNewFirst() {
        List<Track> q = queueOf(1, 2, 3);
        queueManager.setPlaybackTrack(q.get(0));

        queueManager.removeTrack(0);

        assertEquals(2L, queueManager.getNextTrack(true).getId());
    }

    @Test
    public void removeTrack_playingLastTrack_queueEnds() {
        List<Track> q = queueOf(1, 2, 3);
        queueManager.setPlaybackTrack(q.get(2));

        queueManager.removeTrack(2);

        assertNull(queueManager.getNextTrack(true));
        assertEquals(2L, queueManager.getPreviousTrack().getId());
    }

    @Test
    public void removeTrack_playingLastTrack_repeatAllWraps() {
        List<Track> q = queueOf(1, 2, 3);
        queueManager.setRepeatMode(QueueManager.RepeatMode.ALL);
        queueManager.setPlaybackTrack(q.get(2));

        queueManager.removeTrack(2);

        assertEquals(1L, queueManager.getNextTrack(true).getId());
    }

    @Test
    public void removeTrack_followerAlsoRemoved_nextMovesOn() {
        List<Track> q = queueOf(1, 2, 3, 4);
        queueManager.setPlaybackTrack(q.get(1));

        queueManager.removeTrack(1); // playing track 2
        queueManager.removeTrack(1); // its follower, track 3

        assertEquals(4L, queueManager.getNextTrack(true).getId());
    }

    @Test
    public void removeTrack_otherTrack_doesNotDetachPlayback() {
        List<Track> q = queueOf(1, 2, 3, 4);
        queueManager.setPlaybackTrack(q.get(2));

        queueManager.removeTrack(0);

        assertEquals(4L, queueManager.getNextTrack(true).getId());
    }

    @Test
    public void removeTrack_playingTrackReportedAgain_isNotReEnqueued() {
        List<Track> q = queueOf(1, 2, 3);
        queueManager.setPlaybackTrack(q.get(1));
        queueManager.removeTrack(1);

        // Renderer status event for the removed, still-playing track
        queueManager.setPlaybackTrack(q.get(1));

        assertEquals(2, queueManager.getQueueSize());
        assertEquals(3L, queueManager.getNextTrack(true).getId());
    }

    @Test
    public void removeTrack_thenPlaybackMoves_normalNavigationResumes() {
        List<Track> q = queueOf(1, 2, 3, 4);
        queueManager.setPlaybackTrack(q.get(1));
        queueManager.removeTrack(1);

        queueManager.setPlaybackTrack(q.get(2)); // track 3 starts

        assertEquals(4L, queueManager.getNextTrack(true).getId());
        assertEquals(1L, queueManager.getPreviousTrack().getId());
    }

    /** Plays forward from the current track until the queue ends; returns the ids in play order. */
    private List<Long> playToEnd() {
        List<Long> played = new ArrayList<>();
        Track next;
        while ((next = queueManager.getNextTrack(true)) != null && played.size() < 100) {
            queueManager.setPlaybackTrack(next);
            played.add(next.getId());
        }
        return played;
    }

    private List<Long> shuffledAndPlayed(int playedCount, List<Long> played) {
        List<Track> q = queueOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
        queueManager.setPlaybackTrack(q.get(0));
        queueManager.setShuffle(true);
        played.add(1L);
        for (int i = 0; i < playedCount; i++) {
            Track next = queueManager.getNextTrack(true);
            queueManager.setPlaybackTrack(next);
            played.add(next.getId());
        }
        return played;
    }

    @Test
    public void shuffle_playNext_isNextAndPlayedTracksDoNotReturn() {
        List<Long> played = shuffledAndPlayed(3, new ArrayList<>());

        queueManager.addPlayNext(createDummyTrack(99L, "Next"));

        assertEquals(99L, queueManager.getNextTrack(true).getId());
        List<Long> rest = playToEnd();
        assertEquals(99L, (long) rest.get(0));
        for (Long id : played) assertTrue("replayed " + id, !rest.contains(id));
        assertEquals(10 - played.size() + 1, rest.size());
    }

    @Test
    public void shuffle_enqueue_keepsPlayedTracksOutAndPlaysNewOnes() {
        List<Long> played = shuffledAndPlayed(4, new ArrayList<>());

        List<Track> extra = new ArrayList<>();
        extra.add(createDummyTrack(11L, "11"));
        extra.add(createDummyTrack(12L, "12"));
        queueManager.enqueuePlayingQueue(extra);

        List<Long> rest = playToEnd();
        for (Long id : played) assertTrue("replayed " + id, !rest.contains(id));
        assertTrue(rest.contains(11L) && rest.contains(12L));
        assertEquals(12 - played.size(), rest.size());
    }

    @Test
    public void shuffle_removeOrMoveOtherTrack_keepsNextTrack() {
        shuffledAndPlayed(2, new ArrayList<>());
        long next = queueManager.getNextTrack(true).getId();

        int other = -1;
        long playing = queueManager.getSongs().get(queueManager.getCurrentIndex()).getId();
        for (int i = 0; i < queueManager.getQueueSize(); i++) {
            long id = queueManager.getSongs().get(i).getId();
            if (id != next && id != playing) { other = i; break; }
        }
        queueManager.removeTrack(other);
        assertEquals(next, queueManager.getNextTrack(true).getId());

        queueManager.moveTrack(0, queueManager.getQueueSize() - 1);
        assertEquals(next, queueManager.getNextTrack(true).getId());
    }

    @Test
    public void removeTrack_playingTrack_thenPlayNext_playsItThenFollower() {
        List<Track> q = queueOf(1, 2, 3, 4);
        queueManager.setPlaybackTrack(q.get(1));
        queueManager.removeTrack(1);

        queueManager.addPlayNext(createDummyTrack(99L, "Next"));

        List<Long> rest = playToEnd();
        assertEquals(java.util.Arrays.asList(99L, 3L, 4L), rest);
    }

    @Test
    public void removeTrack_lastPlayingTrack_thenEnqueue_playsNewTrack() {
        List<Track> q = queueOf(1, 2, 3);
        queueManager.setPlaybackTrack(q.get(2));
        queueManager.removeTrack(2);

        queueManager.addPlayingQueue(createDummyTrack(7L, "7"));

        assertEquals(7L, queueManager.getNextTrack(true).getId());
    }

    @Test
    public void queueChangeListener_firesOnEditsAndModes_notOnNavigation() {
        List<Track> q = queueOf(1, 2, 3, 4);
        int[] calls = {0};
        queueManager.setQueueChangeListener(() -> calls[0]++);

        queueManager.setPlaybackTrack(q.get(1));
        queueManager.getNextTrack(true);
        assertEquals(0, calls[0]);

        queueManager.addPlayNext(createDummyTrack(9L, "9"));
        queueManager.addPlayingQueue(createDummyTrack(8L, "8"));
        queueManager.moveTrack(0, 1);
        queueManager.removeTrack(0);
        queueManager.setRepeatMode(QueueManager.RepeatMode.ALL);
        queueManager.setShuffle(true);
        assertEquals(6, calls[0]);

        queueManager.setQueueChangeListener(null);
        queueManager.removeTrack(0);
        assertEquals(6, calls[0]);
    }

    private PlaylistEntry registeredPlaylist;

    @After
    public void unregisterPlaylist() {
        if (registeredPlaylist != null) PlaylistRepository.getPlaylists().remove(registeredPlaylist);
    }

    /** A queue whose playlist query returns {@code results}, for a playlist registered by name. */
    private QueueManager playlistQueue(String category, int sessionMinutes, List<Track> results) {
        registeredPlaylist = new PlaylistEntry();
        registeredPlaylist.setName("Test Mood");
        registeredPlaylist.setType(PlaylistEntry.TYPE_GENRE);
        registeredPlaylist.setCategory(category);
        registeredPlaylist.setSessionMinutes(sessionMinutes);
        PlaylistRepository.getPlaylists().add(registeredPlaylist);
        TagRepository playlistRepos = new TagRepository(null, repository.getDbHelper()) {
            @Override
            public List<Track> findPlaylist(SearchCriteria criteria) {
                return "Test Mood".equals(criteria.getKeyword()) ? new ArrayList<>(results) : new ArrayList<>();
            }
        };
        QueueManager manager = new QueueManager(playlistRepos);
        manager.setRandom(new java.util.Random(42));
        manager.setActivePlaylist("Test Mood");
        return manager;
    }

    private List<Track> playableRange(int count, double durationSeconds) throws Exception {
        List<Track> tracks = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            AudioTag track = (AudioTag) playable(i);
            track.setAudioDuration(durationSeconds);
            tracks.add(track);
        }
        return tracks;
    }

    private static List<Long> ids(List<Track> tracks) {
        List<Long> ids = new ArrayList<>();
        for (Track track : tracks) ids.add(track.getId());
        return ids;
    }

    @Test
    public void playlistSessionLimit_stopsRefillingAndMarksCaughtUp() throws Exception {
        List<Track> tracks = playableRange(30, 240);
        QueueManager manager = playlistQueue(null, 10, tracks);

        manager.refreshSmartQueue();
        // 4 + 4 + 4 minutes: the third suggestion crosses the 10 minute limit
        assertEquals(3, manager.getQueueSize());
        manager.setPlaybackTrack(manager.getSongs().get(2));
        assertTrue(manager.isSmartQueueCaughtUp());
        assertFalse(manager.refreshSmartQueue());
        assertEquals(3, manager.getQueueSize());
    }

    @Test
    public void playlistSessionLimit_ignoresSuggestionsFromEarlierSource() throws Exception {
        for (int i = 101; i <= 105; i++) {
            AudioTag earlier = (AudioTag) playable(i);
            earlier.setAudioDuration(240);
            smartCandidates.add(earlier);
        }
        QueueManager manager = playlistQueue(null, 10, playableRange(30, 240));
        manager.setSource(QueueManager.Source.NEW);
        manager.refreshSmartQueue();
        assertEquals(5, manager.getQueueSize());

        manager.setActivePlaylist("Test Mood");
        manager.refreshSmartQueue();
        assertEquals(8, manager.getQueueSize());
    }

    @Test
    public void playlistWithoutMood_keepsQueryOrder() throws Exception {
        List<Track> tracks = playableRange(10, 0);
        QueueManager manager = playlistQueue(null, 0, tracks);

        manager.refreshSmartQueue();
        assertEquals(ids(tracks), ids(manager.getSongs()));
    }

    @Test
    public void moodPlaylist_shufflesCandidates() throws Exception {
        List<Track> tracks = playableRange(10, 0);
        QueueManager manager = playlistQueue(PlaylistEntry.CATEGORY_MOOD, 0, tracks);
        List<Long> expected = ids(tracks);
        Collections.shuffle(expected, new java.util.Random(42));

        manager.refreshSmartQueue();
        assertEquals(expected, ids(manager.getSongs()));
        assertFalse(expected.equals(ids(tracks)));
    }
}
