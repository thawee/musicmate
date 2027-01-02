package apincer.android.mmate.ui.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import apincer.music.core.model.SearchCriteria
import apincer.music.core.model.SearchResultStats
import apincer.music.core.model.Track
import apincer.music.core.playback.spi.PlaybackService
import apincer.music.core.repository.FileRepository
import apincer.music.core.repository.QueueManager
import apincer.music.core.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import apincer.android.mmate.ui.compose.MainScaffoldState
import apincer.music.core.utils.StringUtils
import apincer.android.mmate.R
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import javax.inject.Inject

/** A failed play request: the message to show, and how to repeat it with a connected service. */
class PlaybackProblem(@StringRes val message: Int, val retry: ((PlaybackService) -> Unit)?)

class PlaybackNotice(@PluralsRes val message: Int, val count: Int, val undo: ((PlaybackService) -> Unit)? = null)

@HiltViewModel
class MainViewModel(
    private val fileRepos: FileRepository,
    private val repos: TagRepository,
    private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    @Inject
    constructor(
        fileRepos: FileRepository,
        repos: TagRepository
    ) : this(fileRepos, repos, Dispatchers.IO)

    // --- LiveData for Java interop ---
    private val _musicItems = MutableLiveData<List<Track>>()
    @JvmField
    val musicItems: LiveData<List<Track>> = _musicItems

    private val _musicItemsLoading = MutableLiveData(false)
    @JvmField
    val musicItemsLoading: LiveData<Boolean> = _musicItemsLoading

    private val _searchStats = MutableLiveData<SearchResultStats>()
    @JvmField
    val searchStats: LiveData<SearchResultStats> = _searchStats

    // --- StateFlow for Modern Compose Screens ---
    private val _musicItemsFlow = MutableStateFlow<List<Track>>(emptyList())
    val musicItemsFlow: StateFlow<List<Track>> = _musicItemsFlow.asStateFlow()

    private val _musicItemsLoadingFlow = MutableStateFlow(false)
    val musicItemsLoadingFlow: StateFlow<Boolean> = _musicItemsLoadingFlow.asStateFlow()

    private val _searchStatsFlow = MutableStateFlow<SearchResultStats?>(null)
    val searchStatsFlow: StateFlow<SearchResultStats?> = _searchStatsFlow.asStateFlow()

    @JvmField
    val hasMoreItems = MutableLiveData(false)
    @JvmField
    val loadError = MutableLiveData<String?>(null)
    @JvmField
    val playbackError = MutableLiveData<PlaybackProblem?>(null)
    /** Outcome of a successful collection play/enqueue, shown once and then cleared. */
    @JvmField
    val playbackNotice = MutableLiveData<PlaybackNotice?>(null)
    @JvmField
    val libraryEmpty = MutableLiveData(false)
    private var currentCriteria: SearchCriteria? = null
    private var currentPage = 0
    private var isLastPage = false
    private var requestGeneration = 0L
    private var loadJob: kotlinx.coroutines.Job? = null

    companion object {
        private const val PAGE_SIZE = 500L
    }

    private fun snapshot(criteria: SearchCriteria?): SearchCriteria? = criteria?.let {
        SearchCriteria(it.type, it.keyword).apply {
            filterType = it.filterType
            filterText = it.filterText
            isSearchMode = it.isSearchMode
            searchText = it.searchText
        }
    }

    /**
     * Identifies the destination the shown items belong to (type, keyword, filter, search).
     * Published together with the replacement items, so the list can keep a scroll position per destination.
     */
    var musicListKey: String = ""
        private set

    private fun keyOf(criteria: SearchCriteria?): String = criteria?.let {
        "${it.type}|${it.keyword}|${it.filterType}|${it.filterText}|${it.isSearchMode}|${it.searchText}"
    } ?: ""

    private fun setLoading(loading: Boolean) {
        _musicItemsLoading.value = loading
        _musicItemsLoadingFlow.value = loading
    }

    fun loadMusicItems() = loadMusicItems(currentCriteria)

    fun loadMusicItems(criteria: SearchCriteria?) {
        currentCriteria = snapshot(criteria)
        currentPage = 0
        isLastPage = false
        hasMoreItems.value = false
        loadPage(replace = true, limit = PAGE_SIZE)
    }

    fun loadMoreMusicItems() {
        if (_musicItemsLoading.value == true || isLastPage) return
        loadPage(replace = currentPage == 0, limit = PAGE_SIZE)
    }

    fun reloadMusicItems() {
        if (currentCriteria == null) return
        loadPage(replace = true, limit = maxOf(1L, currentPage.toLong()) * PAGE_SIZE)
    }

    private fun loadPage(replace: Boolean, limit: Long) {
        val generation = ++requestGeneration
        loadJob?.cancel()
        val criteria = snapshot(currentCriteria)
        val offset = if (replace) 0L else currentPage * PAGE_SIZE
        val previousItems = if (replace) emptyList() else _musicItemsFlow.value
        setLoading(true)
        loadError.value = null
        loadJob = viewModelScope.launch(ioDispatcher) {
            try {
                val stats = if (replace) repos.getSearchStats(criteria) else null
                val emptyLibrary = if (replace) repos.totalSongs == 0L else null
                val items = repos.findMusic(criteria, offset, limit) ?: emptyList()
                withContext(Dispatchers.Main) {
                    if (generation != requestGeneration) return@withContext
                    if (emptyLibrary != null) libraryEmpty.value = emptyLibrary
                    if (replace && stats != null) {
                        _searchStats.value = stats
                        _searchStatsFlow.value = stats
                    }
                    if (replace) musicListKey = keyOf(criteria)
                    val result = if (replace) items else appendPage(previousItems, items)
                    _musicItems.value = result
                    _musicItemsFlow.value = result
                    currentPage = ((offset + items.size + PAGE_SIZE - 1) / PAGE_SIZE).toInt()
                    isLastPage = items.size < limit
                    hasMoreItems.value = !isLastPage
                    setLoading(false)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (generation != requestGeneration) return@withContext
                    loadError.value = "Couldn't load music. Try again."
                    setLoading(false)
                }
            }
        }
    }

    fun loadUntilFound(target: Track?, onLoaded: Runnable?) {
        if (target == null || _musicItemsFlow.value.contains(target) || isLastPage) {
            onLoaded?.run()
            return
        }
        val generation = ++requestGeneration
        loadJob?.cancel()
        val criteria = snapshot(currentCriteria)
        val current = ArrayList(_musicItemsFlow.value)
        var page = currentPage
        setLoading(true)
        loadError.value = null
        loadJob = viewModelScope.launch(ioDispatcher) {
            try {
                var lastPage = false
                while (!current.contains(target) && !lastPage) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val items = repos.findMusic(criteria, page * PAGE_SIZE, PAGE_SIZE) ?: emptyList()
                    val seen = current.mapTo(HashSet()) { it.id }
                    items.filterTo(current) { seen.add(it.id) }
                    page++
                    lastPage = items.size < PAGE_SIZE
                }
                withContext(Dispatchers.Main) {
                    if (generation != requestGeneration) return@withContext
                    currentPage = page
                    isLastPage = lastPage
                    hasMoreItems.value = !lastPage
                    _musicItems.value = current
                    _musicItemsFlow.value = current
                    setLoading(false)
                    onLoaded?.run()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (generation != requestGeneration) return@withContext
                    loadError.value = "Couldn't load music. Try again."
                    setLoading(false)
                    onLoaded?.run()
                }
            }
        }
    }

    fun search(criteria: SearchCriteria, query: String?) {
        if (query.isNullOrEmpty()) {
            criteria.resetSearch()
        } else {
            criteria.searchFor(query)
        }
        loadMusicItems(criteria)
    }

    fun deleteMediaTag(tag: Track) {
        viewModelScope.launch(ioDispatcher) {
            repos.deleteMediaTag(tag)
        }
    }

    fun playCollection(collectionTag: Track?, playbackService: PlaybackService?, enqueueOnly: Boolean) {
        if (collectionTag == null || playbackService == null) return

        viewModelScope.launch(ioDispatcher) {
            try {
                var items: List<Track> = emptyList()

                // If collectionTag has directory path (e.g. music folder)
                val path = collectionTag.uniqueKey?.takeIf { it.isNotBlank() && (it.startsWith("/") || it.contains("/")) }
                    ?: collectionTag.path?.takeIf { it.isNotBlank() && (it.startsWith("/") || it.contains("/")) }

                if (path != null && (collectionTag.containerType == SearchCriteria.TYPE.LIBRARY || collectionTag.containerType == null)) {
                    items = repos.findInPath(path) ?: emptyList()
                }

                if (items.isEmpty()) {
                    val criteria = SearchCriteria(collectionTag.containerType ?: SearchCriteria.TYPE.LIBRARY)
                    criteria.keyword = collectionTag.title
                    items = repos.findMusic(criteria, 0L, Long.MAX_VALUE) ?: emptyList()
                }

                // Filter out any container items to ensure pure playable songs
                val songsToPlay = items.filter { !it.isContainer }
                if (songsToPlay.isNotEmpty()) {
                    val queue = playbackService.queueManager
                    val before = queue.snapshot()
                    var kept = 0
                    if (!enqueueOnly) {
                        kept = queue.playFrom(songsToPlay, songsToPlay[0])
                    } else {
                        queue.enqueuePlayingQueue(songsToPlay)
                    }

                    if (!enqueueOnly) {
                        withContext(Dispatchers.Main) {
                            playbackService.playSong(songsToPlay[0])
                        }
                    }

                    // Sync queue state into Compose UI
                    val allQueueSongs = queue.songs ?: emptyList()
                    val nowPlaying = playbackService.nowPlayingSong ?: if (!enqueueOnly) songsToPlay[0] else null
                    val playingKey = nowPlaying?.uniqueKey
                    val totalSec = allQueueSongs.sumOf { (if (it.audioDuration > 0) it.audioDuration else 0.0).toLong() }
                    val totalDurationStr = if (totalSec > 0) StringUtils.formatDuration(totalSec.toDouble(), true) else ""
                    withContext(Dispatchers.Main) {
                        MainScaffoldState.updateQueue(ArrayList(allQueueSongs), playingKey, totalDurationStr)
                        playbackNotice.value = when {
                            kept > 0 -> keptNotice(kept, before)
                            !enqueueOnly && !before.isEmpty -> replacedNotice(before)
                            else -> PlaybackNotice(
                                if (enqueueOnly) R.plurals.notice_tracks_queued else R.plurals.notice_tracks_playing,
                                songsToPlay.size)
                        }
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        playbackError.value = PlaybackProblem(R.string.error_play_collection_empty, null)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                android.util.Log.w("MainViewModel", "playCollection failed", e)
                withContext(Dispatchers.Main) {
                    playbackError.value = PlaybackProblem(R.string.error_play_collection) {
                        playCollection(collectionTag, it, enqueueOnly)
                    }
                }
            }
        }
    }

    private fun replacedNotice(before: QueueManager.Snapshot) =
        PlaybackNotice(R.plurals.notice_queue_replaced, 1) { service ->
            viewModelScope.launch(ioDispatcher) {
                val queue = service.queueManager
                queue.restoreAround(before, service.nowPlayingSong)
                showQueue(queue.songs ?: emptyList(), service.nowPlayingSong?.uniqueKey)
            }
        }

    /** Says the user's added songs survived starting another list, and offers the old queue back. */
    private fun keptNotice(kept: Int, before: QueueManager.Snapshot) =
        PlaybackNotice(R.plurals.notice_added_songs_kept, kept) { service ->
            viewModelScope.launch(ioDispatcher) {
                val queue = service.queueManager
                queue.restoreAround(before, service.nowPlayingSong)
                showQueue(queue.songs ?: emptyList(), service.nowPlayingSong?.uniqueKey)
            }
        }

    private suspend fun showQueue(songs: List<Track>, playingKey: String?) {
        val totalSec = songs.sumOf { (if (it.audioDuration > 0) it.audioDuration else 0.0).toLong() }
        val totalDuration = if (totalSec > 0) StringUtils.formatDuration(totalSec.toDouble(), true) else ""
        withContext(Dispatchers.Main) {
            MainScaffoldState.updateQueue(ArrayList(songs), playingKey, totalDuration)
        }
    }

    @JvmOverloads
    fun playCurrentResults(startTrack: Track?, playbackService: PlaybackService?) {
        if (playbackService == null) return
        val criteria = snapshot(currentCriteria) ?: return
        playResults(criteria, startTrack, playbackService)
    }

    private fun playResults(criteria: SearchCriteria, startTrack: Track?, playbackService: PlaybackService) {
        playbackError.value = null

        viewModelScope.launch(ioDispatcher) {
            try {
                val songsToPlay = (repos.findMusic(criteria, 0L, Long.MAX_VALUE) ?: emptyList())
                    .filter { !it.isContainer }
                if (songsToPlay.isEmpty()) throw IllegalStateException("No playable results")
                val queue = playbackService.queueManager
                // Shuffle mode keeps the starting track first, so pick it at random
                val targetTrack = startTrack?.let { selected ->
                    songsToPlay.firstOrNull { it.id == selected.id }
                        ?: throw IllegalStateException("Selected track is no longer in the library")
                } ?: if (queue.isShuffle) songsToPlay.random() else songsToPlay[0]

                val before = queue.snapshot()
                val kept = queue.playFrom(songsToPlay, targetTrack)

                withContext(Dispatchers.Main) {
                    playbackService.playSong(targetTrack)
                }

                // Sync queue state into Compose UI
                val allQueueSongs = queue.songs ?: emptyList()
                val playingKey = targetTrack.uniqueKey
                val totalSec = allQueueSongs.sumOf { (if (it.audioDuration > 0) it.audioDuration else 0.0).toLong() }
                val totalDurationStr = if (totalSec > 0) StringUtils.formatDuration(totalSec.toDouble(), true) else ""
                withContext(Dispatchers.Main) {
                    MainScaffoldState.updateQueue(ArrayList(allQueueSongs), playingKey, totalDurationStr)
                    if (kept > 0) {
                        playbackNotice.value = keptNotice(kept, before)
                    } else if (!before.isEmpty) {
                        playbackNotice.value = replacedNotice(before)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    // Retry replays the list the user tapped, even if they have browsed elsewhere since
                    playbackError.value = PlaybackProblem(R.string.error_play_start) {
                        playResults(criteria, startTrack, it)
                    }
                }
            }
        }
    }

    fun getTagRepository(): TagRepository = repos

    fun getFileRepository(): FileRepository = fileRepos
}

/**
 * Appends a fetched page, skipping ids already shown. A scan can shift rows between page
 * requests, and a repeated id would crash the LazyColumn, which is keyed by track id.
 */
internal fun appendPage(previous: List<Track>, page: List<Track>): List<Track> {
    val seen = previous.mapTo(HashSet()) { it.id }
    return previous + page.filter { seen.add(it.id) }
}
