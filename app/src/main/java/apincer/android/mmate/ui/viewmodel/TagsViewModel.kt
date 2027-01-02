package apincer.android.mmate.ui.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import apincer.music.core.model.Track
import apincer.music.core.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.function.Function
import javax.inject.Inject

@HiltViewModel
class TagsViewModel(
    private val repos: TagRepository,
    private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    @Inject
    constructor(repos: TagRepository) : this(repos, Dispatchers.IO)

    companion object {
        const val MULTIPLE_ALBUMS = "[Multiple Albums]"
        const val MULTIPLE_ARTISTS = "[Multiple Artists]"
        const val MULTIPLE_ALBUM_ARTISTS = "[Multiple Album Artists]"
        const val MULTIPLE_EMPTY = ""

        /**
         * Generic method to find a common string value from a list of Tracks for a given field.
         */
        @JvmStatic
        fun getCommonStringValue(
            tags: List<Track>?,
            valueExtractor: Function<Track, String?>,
            multipleValueString: String,
            defaultValueForNullCommon: String
        ): String {
            if (tags.isNullOrEmpty()) {
                return multipleValueString
            }

            val values = tags.filterNotNull().map { valueExtractor.apply(it) }
            if (values.isEmpty()) {
                return multipleValueString
            }

            val distinctCount = values.distinct().take(2).size
            return if (distinctCount > 1) {
                multipleValueString
            } else {
                values[0] ?: defaultValueForNullCommon
            }
        }
    }

    val editorState = apincer.android.mmate.ui.compose.TagsEditorState()
    var draftsDirty = false

    /**
     * Applies any typed fields in [editorState] onto [items] (or current editItems by default).
     * Safe to invoke from any tab or after rotation even when TagsEditorFragment is not attached.
     */
    @JvmOverloads
    fun applyEditorStateToDrafts(items: List<Track> = _editItemsFlow.value) {
        if (items.isEmpty() || !editorState.isAnyModified()) return
        val multi = items.size > 1
        items.forEach { buildPendingTags(it, multi) }
    }

    fun buildPendingTags(tagUpdate: Track, multi: Boolean) {
        if (!multi || editorState.titleModified) {
            tagUpdate.title = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.title, tagUpdate.title, editorState.titleModified, multi
            )
        }
        if (!multi || editorState.trackModified) {
            tagUpdate.track = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.track, tagUpdate.track, editorState.trackModified, multi
            )
        }
        if (!multi || editorState.albumModified) {
            tagUpdate.album = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.album, tagUpdate.album, editorState.albumModified, multi
            )
        }
        if (!multi || editorState.artistModified) {
            tagUpdate.artist = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.artist, tagUpdate.artist, editorState.artistModified, multi
            )
        }
        if (!multi || editorState.albumArtistModified) {
            tagUpdate.albumArtist = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.albumArtist, tagUpdate.albumArtist, editorState.albumArtistModified, multi
            )
        }
        if (!multi || editorState.genreModified) {
            tagUpdate.genre = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.genre, tagUpdate.genre, editorState.genreModified, multi
            )
        }
        if (!multi || editorState.moodModified) {
            tagUpdate.mood = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.mood, tagUpdate.mood, editorState.moodModified, multi
            )
        }
        if (!multi || editorState.styleModified) {
            tagUpdate.style = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.style, tagUpdate.style, editorState.styleModified, multi
            )
        }
        if (!multi || editorState.originModified) {
            tagUpdate.origin = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.origin, tagUpdate.origin, editorState.originModified, multi
            )
        }
        // Store the same names a rescan would read back (e.g. "R&B / Soul" -> "R&B")
        tagUpdate.genre = apincer.music.core.utils.TagVocabulary.normalize(
            apincer.music.core.utils.TagVocabulary.Field.GENRE, tagUpdate.genre
        )
        tagUpdate.mood = apincer.music.core.utils.TagVocabulary.normalize(
            apincer.music.core.utils.TagVocabulary.Field.MOOD, tagUpdate.mood
        )
        tagUpdate.style = apincer.music.core.utils.TagVocabulary.normalize(
            apincer.music.core.utils.TagVocabulary.Field.STYLE, tagUpdate.style
        )
        tagUpdate.origin = apincer.music.core.utils.TagVocabulary.normalize(
            apincer.music.core.utils.TagVocabulary.Field.ORIGIN, tagUpdate.origin
        )
        if (!multi || editorState.publisherModified) {
            tagUpdate.publisher = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.publisher, tagUpdate.publisher, editorState.publisherModified, multi
            )
        }
        if (!multi || editorState.yearModified) {
            tagUpdate.year = apincer.android.mmate.ui.compose.TagsEditorState.valueForSave(
                editorState.year, tagUpdate.year, editorState.yearModified, multi
            )
        }
    }

    private var restoredDrafts: android.os.Bundle? = null
    private var artworkDraft: ArtworkDraft? = null

    val pendingArtworkFile: java.io.File? get() = artworkDraft?.file

    @Throws(java.io.IOException::class)
    fun stageArtwork(cacheDirectory: java.io.File, target: java.io.File, input: java.io.InputStream) =
        stageArtwork(cacheDirectory, listOf(target), input)

    /** Stages one image for several folders: each target is that folder's cover file. */
    @Throws(java.io.IOException::class)
    fun stageArtwork(cacheDirectory: java.io.File, targets: List<java.io.File>, input: java.io.InputStream) {
        val replacement = ArtworkDraft.stage(cacheDirectory, targets, input)
        artworkDraft?.discard()
        artworkDraft = replacement
    }

    @Throws(java.io.IOException::class)
    fun commitArtwork() {
        artworkDraft?.commit()
    }

    fun applyArtworkToTrack(track: Track) {
        artworkDraft?.let { draft ->
            val folder = track.path?.let { java.io.File(it).parentFile } ?: return
            draft.targets.firstOrNull { it.parentFile == folder }?.let {
                track.albumArtFilename = it.absolutePath
            }
        }
    }

    override fun onCleared() {
        artworkDraft?.discard()
        super.onCleared()
    }

    private val _technicalRefreshVersion = kotlinx.coroutines.flow.MutableStateFlow(0)
    val technicalRefreshVersion: StateFlow<Int> = _technicalRefreshVersion.asStateFlow()

    private val _editorRefreshVersion = kotlinx.coroutines.flow.MutableStateFlow(0)
    val editorRefreshVersion: StateFlow<Int> = _editorRefreshVersion.asStateFlow()

    fun bumpTechnicalRefresh() {
        _technicalRefreshVersion.value = _technicalRefreshVersion.value + 1
    }

    fun bumpEditorRefresh() {
        _editorRefreshVersion.value = _editorRefreshVersion.value + 1
    }

    fun recordSaveResult(successCount: Int, failureCount: Int): Boolean {
        val allSaved = successCount > 0 && failureCount == 0
        if (allSaved) {
            _editItemsFlow.value.forEach(::applyArtworkToTrack)
            artworkDraft?.discard()
            artworkDraft = null
            editorState.resetModified()
            draftsDirty = false
            bumpTechnicalRefresh()
        }
        return allSaved
    }

    fun saveDraftState(): android.os.Bundle = android.os.Bundle().apply {
        artworkDraft?.let {
            putString("artworkDraft", it.file.absolutePath)
            putStringArrayList("artworkTargets", ArrayList(it.targets.map(java.io.File::getAbsolutePath)))
        }
        putBoolean("dirty", draftsDirty)
        putBundle("editor", android.os.Bundle().apply {
            editorState.snapshot().forEach { (key, value) -> putString(key, value) }
        })
        putBundle("tracks", android.os.Bundle().apply {
            _editItemsFlow.value.forEach { track ->
                putBundle(track.id.toString(), android.os.Bundle().apply {
                    putString("title", track.title)
                    putString("artist", track.artist)
                    putString("album", track.album)
                    putString("albumArtist", track.albumArtist)
                    putString("track", track.track)
                    putString("year", track.year)
                    putString("genre", track.genre)
                    putString("style", track.style)
                    putString("mood", track.mood)
                    putString("origin", track.origin)
                    putString("publisher", track.publisher)
                })
            }
        })
    }

    fun restoreDraftState(state: android.os.Bundle?) {
        if (state == null) return
        val artworkPath = state.getString("artworkDraft")
        val artworkTargets = state.getStringArrayList("artworkTargets")
            ?: state.getString("artworkTarget")?.let { arrayListOf(it) }
        if (artworkPath != null && !artworkTargets.isNullOrEmpty()) {
            artworkDraft = ArtworkDraft(java.io.File(artworkPath), artworkTargets.map { java.io.File(it) })
        }
        draftsDirty = state.getBoolean("dirty")
        state.getBundle("editor")?.let { bundle ->
            editorState.restore(bundle.keySet().associateWith { bundle.getString(it).orEmpty() })
        }
        restoredDrafts = state.getBundle("tracks")
    }

    // --- Core Data ---
    private val _editItems = MutableLiveData<List<Track>>(emptyList())
    @JvmField
    val editItems: LiveData<List<Track>> = _editItems

    private val _displayTag = MutableLiveData<Track?>()
    @JvmField
    val displayTag: LiveData<Track?> = _displayTag

    // StateFlow equivalents for modern Compose screens
    private val _editItemsFlow = MutableStateFlow<List<Track>>(emptyList())
    val editItemsFlow: StateFlow<List<Track>> = _editItemsFlow.asStateFlow()

    private val _displayTagFlow = MutableStateFlow<Track?>(null)
    val displayTagFlow: StateFlow<Track?> = _displayTagFlow.asStateFlow()

    private val _studioProvenanceFlow = MutableStateFlow(StudioProvenanceInfo())
    val studioProvenanceFlow: StateFlow<StudioProvenanceInfo> = _studioProvenanceFlow.asStateFlow()

    private val _relatedTracksSheetState = MutableStateFlow(RelatedTracksSheetState())
    val relatedTracksSheetState: StateFlow<RelatedTracksSheetState> = _relatedTracksSheetState.asStateFlow()

    private fun setEditItems(items: List<Track>) {
        _editItemsFlow.value = items
        _editItems.postValue(items)
    }

    private fun setDisplayTag(tag: Track?) {
        _displayTagFlow.value = tag
        _displayTag.postValue(tag)
        loadStudioProvenance(tag)
    }

    fun processAudioTagEditEvent(items: List<Track>?) {
        val safeItems = items ?: emptyList()
        safeItems.forEach { track ->
            restoredDrafts?.getBundle(track.id.toString())?.let { draft ->
                track.title = draft.getString("title")
                track.artist = draft.getString("artist")
                track.album = draft.getString("album")
                track.albumArtist = draft.getString("albumArtist")
                track.track = draft.getString("track")
                track.year = draft.getString("year")
                track.genre = draft.getString("genre")
                track.style = draft.getString("style")
                track.mood = draft.getString("mood")
                track.origin = draft.getString("origin")
                track.publisher = draft.getString("publisher")
            }
        }
        restoredDrafts = null
        setEditItems(safeItems)
        redisplayTag(safeItems)
    }

    fun updateWithPlayingSong(playingSong: Track?) {
        if (playingSong == null) return
        viewModelScope.launch(ioDispatcher) {
            repos.load(playingSong)
            val singleItemList = listOf(playingSong.copy())
            withContext(Dispatchers.Main) {
                setEditItems(singleItemList)
                redisplayTag(singleItemList)
            }
        }
    }

    fun redisplayTag(currentItems: List<Track>?) {
        if (currentItems.isNullOrEmpty()) {
            setDisplayTag(null)
            return
        }

        val newDisplayTag = currentItems[0].copy()
        if (currentItems.size > 1) {
            newDisplayTag.title = "[${currentItems.size} songs selected]"
            newDisplayTag.album = getCommonStringValue(currentItems, { it.album }, MULTIPLE_ALBUMS, MULTIPLE_EMPTY)
            newDisplayTag.artist = getCommonStringValue(currentItems, { it.artist }, MULTIPLE_ARTISTS, MULTIPLE_EMPTY)
            newDisplayTag.albumArtist = getCommonStringValue(currentItems, { it.albumArtist }, MULTIPLE_ALBUM_ARTISTS, MULTIPLE_EMPTY)
            newDisplayTag.genre = getCommonStringValue(currentItems, { it.genre }, MULTIPLE_EMPTY, MULTIPLE_EMPTY)
            newDisplayTag.track = getCommonStringValue(currentItems, { it.track }, MULTIPLE_EMPTY, MULTIPLE_EMPTY)
            newDisplayTag.year = getCommonStringValue(currentItems, { it.year }, MULTIPLE_EMPTY, MULTIPLE_EMPTY)
            newDisplayTag.publisher = getCommonStringValue(currentItems, { it.publisher }, MULTIPLE_EMPTY, MULTIPLE_EMPTY)
        }
        setDisplayTag(newDisplayTag)
    }

    /** Refresh presentation without replacing editable values with database values. */
    fun refreshDisplayTag() {
        redisplayTag(_editItemsFlow.value)
    }

    fun reloadPersistedTags() {
        val items = _editItems.value
        if (items.isNullOrEmpty()) return

        viewModelScope.launch(ioDispatcher) {
            val updatedItems = ArrayList<Track>(items.size)
            for (musicTag in items) {
                repos.load(musicTag)
                updatedItems.add(musicTag)
            }
            withContext(Dispatchers.Main) {
                artworkDraft?.discard()
                artworkDraft = null
                editorState.resetModified()
                draftsDirty = false
                setEditItems(updatedItems)
                redisplayTag(updatedItems)
                bumpEditorRefresh()
                bumpTechnicalRefresh()
            }
        }
    }

    fun loadStudioProvenance(track: Track?) {
        if (track == null) {
            _studioProvenanceFlow.value = StudioProvenanceInfo()
            return
        }

        viewModelScope.launch(ioDispatcher) {
            val artist = track.artist?.trim().orEmpty()
            val album = track.album?.trim().orEmpty()
            val path = track.path?.let { java.io.File(it).parent }.orEmpty()
            val folderName = if (path.isNotEmpty()) java.io.File(path).name else ""

            var artistCount = 0
            var albumCount = 0
            var folderCount = 0

            if (artist.isNotEmpty() && !artist.startsWith("[")) {
                val criteria = apincer.music.core.model.SearchCriteria(apincer.music.core.model.SearchCriteria.TYPE.LIBRARY).apply {
                    filterType = apincer.music.core.Constants.FILTER_TYPE_ARTIST
                    filterText = artist
                }
                artistCount = repos.getSearchStats(criteria)?.totalCount ?: 0
            }

            if (album.isNotEmpty() && !album.startsWith("[")) {
                val criteria = apincer.music.core.model.SearchCriteria(apincer.music.core.model.SearchCriteria.TYPE.LIBRARY).apply {
                    filterType = apincer.music.core.Constants.FILTER_TYPE_ALBUM
                    filterText = album
                }
                albumCount = repos.getSearchStats(criteria)?.totalCount ?: 0
            }

            if (path.isNotEmpty()) {
                val criteria = apincer.music.core.model.SearchCriteria(apincer.music.core.model.SearchCriteria.TYPE.LIBRARY).apply {
                    filterType = apincer.music.core.Constants.FILTER_TYPE_PATH
                    filterText = path
                }
                folderCount = repos.getSearchStats(criteria)?.totalCount ?: 0
            }

            _studioProvenanceFlow.value = StudioProvenanceInfo(
                artist = artist,
                artistCount = artistCount,
                album = album,
                albumCount = albumCount,
                folderName = folderName,
                folderPath = path,
                folderCount = folderCount
            )
        }
    }

    fun openRelatedTracks(filterType: String, filterKeyword: String, title: String) {
        if (filterKeyword.isBlank()) return
        _relatedTracksSheetState.value = RelatedTracksSheetState(
            isVisible = true,
            title = title,
            subtitle = "Loading studio tracks...",
            filterType = filterType,
            filterKeyword = filterKeyword,
            tracks = emptyList(),
            isLoading = true
        )

        viewModelScope.launch(ioDispatcher) {
            val criteria = apincer.music.core.model.SearchCriteria(apincer.music.core.model.SearchCriteria.TYPE.LIBRARY).apply {
                this.filterType = filterType
                this.filterText = filterKeyword
            }
            val results = try {
                repos.findMusic(criteria) ?: emptyList()
            } catch (e: Exception) {
                android.util.Log.w("TagsViewModel", "Related tracks query failed", e)
                _relatedTracksSheetState.value = _relatedTracksSheetState.value.copy(
                    subtitle = "Couldn't load tracks. Try again.",
                    isLoading = false
                )
                return@launch
            }
            val stats = repos.getSearchStats(criteria)
            val count = (stats?.totalCount ?: results.size.toLong()).toInt()
            val durationMin = if (stats != null && stats.totalDuration > 0) {
                val totalSec = stats.totalDuration.toLong()
                val hrs = totalSec / 3600
                val mins = (totalSec % 3600) / 60
                if (hrs > 0) "$hrs hr $mins min" else "$mins min"
            } else ""
            val subtitle = if (durationMin.isNotEmpty()) "$count Studio Tracks • $durationMin" else "$count Studio Tracks"

            _relatedTracksSheetState.value = RelatedTracksSheetState(
                isVisible = true,
                title = title,
                subtitle = subtitle,
                filterType = filterType,
                filterKeyword = filterKeyword,
                tracks = results,
                isLoading = false
            )
        }
    }

    fun closeRelatedTracks() {
        _relatedTracksSheetState.value = _relatedTracksSheetState.value.copy(isVisible = false)
    }
}

data class StudioProvenanceInfo(
    val artist: String = "",
    val artistCount: Int = 0,
    val album: String = "",
    val albumCount: Int = 0,
    val folderName: String = "",
    val folderPath: String = "",
    val folderCount: Int = 0
)

data class RelatedTracksSheetState(
    val isVisible: Boolean = false,
    val title: String = "",
    val subtitle: String = "",
    val filterType: String = "",
    val filterKeyword: String = "",
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = false
)
