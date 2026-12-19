package apincer.android.mmate.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import apincer.music.core.utils.TagVocabulary
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import apincer.android.mmate.R
import apincer.android.mmate.ui.compose.TagsEditorPage
import apincer.android.mmate.ui.compose.TagsEditorState
import apincer.music.core.model.Track
import apincer.music.core.repository.FileRepository
import apincer.music.core.repository.TagRepository
import apincer.music.core.utils.MusicMateExecutors
import apincer.music.core.utils.StringUtils
import apincer.music.core.utils.ThaiEncodingUtils
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import apincer.android.mmate.ui.compose.MusicMateTheme

@AndroidEntryPoint
class TagsEditorFragment : Fragment() {

    @Inject
    lateinit var fileRepos: FileRepository

    @Inject
    lateinit var tagRepos: TagRepository

    private val tagsActivity: TagsActivity
        get() = activity as TagsActivity

    private val editorState get() = tagsActivity.viewModel.editorState

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MusicMateTheme {
                    val editItems by tagsActivity.viewModel.editItemsFlow.collectAsState()
                    val displayTag by tagsActivity.viewModel.displayTagFlow.collectAsState()
                    val track = displayTag ?: editItems.firstOrNull()

                    LaunchedEffect(editItems) {
                        if (editItems.isNotEmpty() && !editorState.isAnyModified()) {
                            populateEditorInputs(editItems)
                        }
                    }

                    // Light up Save as soon as a field is edited (typing does not call setDirty)
                    LaunchedEffect(Unit) {
                        snapshotFlow { editorState.isAnyModified() }
                            .collect { tagsActivity.onEditorModifiedChanged() }
                    }

                    val albumArtistOptions = remember(track) { buildAlbumArtistOptions(track) }
                    val genreOptions = remember { buildGenreOptions() }
                    // Library lists come from the database: load them off the main thread (a query
                    // during composition can freeze the editor on large libraries)
                    val artistOptions by produceState(initialValue = emptyList<String>(), track) {
                        value = withContext(Dispatchers.IO) { buildArtistOptions(track) }
                    }
                    val genreLibraryOptions by produceState(initialValue = emptyList<String>(), track) {
                        value = withContext(Dispatchers.IO) { buildGenreLibraryOptions(genreOptions) }
                    }
                    val styleOptions = remember { buildStyleOptions() }
                    val originOptions = remember { buildOriginOptions() }
                    val moodOptions = remember { buildMoodOptions() }
                    val publisherOptions = remember(track) { buildPublisherOptions(track) }

                    TagsEditorPage(
                        track = track,
                        tracks = editItems,
                        state = editorState,
                        onApplyFilenamePattern = { pattern -> applyFilenamePattern(pattern) },
                        albumArtistOptions = albumArtistOptions,
                        artistOptions = artistOptions,
                        genreOptions = genreOptions,
                        genreLibraryOptions = genreLibraryOptions,
                        styleOptions = styleOptions,
                        originOptions = originOptions,
                        moodOptions = moodOptions,
                        publisherOptions = publisherOptions
                    )
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initEditorInputs()
    }

    private fun buildAlbumArtistOptions(tag: Track?): List<String> {
        val list = mutableListOf<String>()
        val defaults = context?.resources?.getStringArray(R.array.default_album_artist) ?: emptyArray()
        defaults.forEach { d ->
            val trimmed = StringUtils.trimToEmpty(d)
            if (trimmed.isNotEmpty() && !list.contains(trimmed)) list.add(trimmed)
        }
        if (tag != null) {
            val artist = StringUtils.trimToEmpty(tag.artist)
            if (artist.isNotEmpty() && !list.contains(artist)) list.add(artist)
            val albumArtist = StringUtils.trimToEmpty(tag.albumArtist)
            if (albumArtist.isNotEmpty() && !list.contains(albumArtist)) list.add(albumArtist)
        }
        return list
    }

    private fun buildArtistOptions(tag: Track?): List<String> {
        val list = mutableListOf<String>()
        if (tag != null) {
            val artist = StringUtils.trimToEmpty(tag.artist)
            if (artist.isNotEmpty() && !list.contains(artist)) list.add(artist)
        }
        try {
            tagRepos.artistList?.forEach { a ->
                val trimmed = StringUtils.trimToEmpty(a)
                if (trimmed.isNotEmpty() && !list.contains(trimmed)) list.add(trimmed)
            }
        } catch (e: Exception) {
            Log.e("TagsEditorFragment", "Error loading artist list", e)
        }
        return list
    }

    /** Genre presets (core + Thai), alphabetical. */
    private fun buildGenreOptions(): List<String> =
        context?.let { ctx -> TagRepository.getDefaultGenreList(ctx) }
            ?.map { StringUtils.trimToEmpty(it) }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    /**
     * Genres already in the library that are not presets: each value of a multi-genre entry,
     * mapped to current preset names, without case or spacing duplicates, alphabetical.
     */
    private fun buildGenreLibraryOptions(presets: List<String>): List<String> {
        val seen = presets.map { it.lowercase() }.toMutableSet()
        val result = mutableListOf<String>()
        try {
            tagRepos.actualGenreList?.forEach { raw ->
                if (StringUtils.isEmpty(raw) || raw == apincer.music.core.Constants.NONE) return@forEach
                val normalized = TagVocabulary.normalize(TagVocabulary.Field.GENRE, raw)
                StringUtils.splitMultiValue(normalized).forEach { value ->
                    val v = value.trim()
                    if (v.isNotEmpty() && seen.add(v.lowercase())) result.add(v)
                }
            }
        } catch (e: Exception) {
            Log.e("TagsEditorFragment", "Error loading actual genre list", e)
        }
        return result.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    private fun buildStyleOptions(): List<String> =
        context?.let { ctx -> TagRepository.getDefaultStyleList(ctx) }
            ?.map { StringUtils.trimToEmpty(it) }?.filter { it.isNotEmpty() && it != "-" }?.distinct().orEmpty()

    private fun buildOriginOptions(): List<String> =
        context?.let { ctx -> TagRepository.getDefaultOriginList(ctx) }
            ?.map { StringUtils.trimToEmpty(it) }?.filter { it.isNotEmpty() && it != "-" }?.distinct().orEmpty()

    private fun buildMoodOptions(): List<String> =
        context?.let { ctx -> TagRepository.getDefaultMoodList(ctx) }
            ?.map { StringUtils.trimToEmpty(it) }?.filter { it.isNotEmpty() && it != "-" }?.distinct().orEmpty()

    private fun buildPublisherOptions(tag: Track?): List<String> {
        val list = mutableListOf<String>()
        context?.let { ctx ->
            tagRepos.getDefaultPublisherList(ctx)?.forEach { p ->
                val trimmed = StringUtils.trimToEmpty(p)
                if (trimmed.isNotEmpty() && !list.contains(trimmed)) list.add(trimmed)
            }
        }
        if (tag != null) {
            val publisher = StringUtils.trimToEmpty(tag.publisher)
            if (publisher.isNotEmpty() && !list.contains(publisher)) list.add(publisher)
        }
        return list
    }

    fun initEditorInputs() {
        if (editorState.isAnyModified() || tagsActivity.viewModel.draftsDirty) return
        val editItems = tagsActivity.getEditItems()
        populateEditorInputs(editItems)
    }

    fun populateEditorInputs(items: List<Track>) {
        if (items.isEmpty()) return
        val tag = items[0]

        editorState.title = checkMultiValues(items, tag.title) { it.title }
        editorState.artist = checkMultiValues(items, tag.artist) { it.artist }
        editorState.album = checkMultiValues(items, tag.album) { it.album }
        editorState.albumArtist = checkMultiValues(items, tag.albumArtist) { it.albumArtist }
        editorState.track = checkMultiValues(items, tag.track) { it.track }
        editorState.year = checkMultiValues(items, tag.year) { it.year }
        editorState.genre = checkMultiValues(items, tag.genre) { it.genre }
        editorState.mood = checkMultiValues(items, tag.mood) { it.mood }
        editorState.style = checkMultiValues(items, tag.style) { it.style }
        editorState.origin = checkMultiValues(items, tag.origin) { it.origin }
        editorState.publisher = checkMultiValues(items, tag.publisher) { it.publisher }
        
        editorState.resetModified()
        tagsActivity.setDirty(false)
    }

    fun isModified(): Boolean {
        return editorState.isAnyModified() || tagsActivity.viewModel.draftsDirty
    }

    private fun checkMultiValues(items: List<Track>, baseValue: String?, getter: (Track) -> String?): String {
        if (items.size <= 1) return baseValue ?: ""
        
        for (item in items) {
            if (baseValue != getter(item)) {
                return TagsEditorState.MULTI_VALUES_MARKER
            }
        }
        return baseValue ?: ""
    }
    
    private fun isMultiValuesMarker(text: String): Boolean {
        return TagsEditorState.isMultiValues(text)
    }

    fun doSaveMediaItem() {
        doSaveMediaItem(null)
    }

    fun doSaveMediaItem(onComplete: Runnable?) {
        val host = tagsActivity
        // Tag writes to more than one file are Pro
        if ((host.editItems?.size ?: 0) > 1 &&
            !apincer.android.mmate.pro.ProGate.check(requireActivity(), apincer.android.mmate.pro.ProFeature.BATCH_TAGS)) return
        val model = host.viewModel
        host.startProgressBar()
        requireActivity().currentFocus?.clearFocus()
        val drafts = ArrayList(host.editItems ?: emptyList())
        // Read Compose state on Main, and give background writers independent copies.
        drafts.forEach { buildPendingTags(it) }
        val itemsToSave = drafts.map { it.copy() }
        host.setSaveInProgress(true)
        CompletableFuture.supplyAsync({
            model.commitArtwork()
            var success = 0
            val failed = mutableListOf<String>()
            itemsToSave.forEachIndexed { index, tag ->
                model.applyArtworkToTrack(tag)
                val saved = try { fileRepos.setMusicTag(tag) } catch (e: Exception) {
                    Log.e("TagsEditorFragment", "Save failed for ${tag.path}", e)
                    false
                }
                if (saved) success++ else failed.add(java.io.File(tag.path).name)
                host.runOnUiThread { host.updateProgressBar("${index + 1}/${itemsToSave.size}") }
            }
            Pair(success, failed)
        }, MusicMateExecutors.getExecutorService()).whenComplete { result, exception ->
            host.runOnUiThread {
                val success = result?.first ?: 0
                val failures = result?.second ?: itemsToSave.map { java.io.File(it.path).name }
                val allSaved = model.recordSaveResult(success, if (exception != null) itemsToSave.size else failures.size)
                if (success > 0) host.setSaved(true)
                host.setDirty(!allSaved)
                host.completeSaveFeedback(allSaved && success > 0)
                if (!host.isDestroyed) {
                    host.stopProgressBar()
                    if (allSaved) {
                        host.refreshDisplayTag()
                        Toast.makeText(host, host.resources.getQuantityString(R.plurals.toast_saved_songs, success, success), Toast.LENGTH_SHORT).show()
                        onComplete?.run()
                    } else {
                        com.google.android.material.dialog.MaterialAlertDialogBuilder(host)
                            .setTitle("Some tags weren’t saved")
                            .setMessage("Saved $success of ${itemsToSave.size}. Your edits are retained.\n\n" + failures.joinToString("\n"))
                            .setPositiveButton("Retry") { _, _ -> doSaveMediaItem(onComplete) }
                            .setNegativeButton("Keep editing", null)
                            .show()
                    }
                }
            }
        }
    }

    private fun buildPendingTags(tagUpdate: Track) {
        val multi = (tagsActivity.editItems?.size ?: 0) > 1

        if (!multi || editorState.titleModified) tagUpdate.title = buildTag(editorState.title, tagUpdate.title, editorState.titleModified, multi)
        if (!multi || editorState.trackModified) tagUpdate.track = buildTag(editorState.track, tagUpdate.track, editorState.trackModified, multi)
        if (!multi || editorState.albumModified) tagUpdate.album = buildTag(editorState.album, tagUpdate.album, editorState.albumModified, multi)
        if (!multi || editorState.artistModified) tagUpdate.artist = buildTag(editorState.artist, tagUpdate.artist, editorState.artistModified, multi)
        if (!multi || editorState.albumArtistModified) tagUpdate.albumArtist = buildTag(editorState.albumArtist, tagUpdate.albumArtist, editorState.albumArtistModified, multi)
        if (!multi || editorState.genreModified) tagUpdate.genre = buildTag(editorState.genre, tagUpdate.genre, editorState.genreModified, multi)
        if (!multi || editorState.moodModified) tagUpdate.mood = buildTag(editorState.mood, tagUpdate.mood, editorState.moodModified, multi)
        if (!multi || editorState.styleModified) tagUpdate.style = buildTag(editorState.style, tagUpdate.style, editorState.styleModified, multi)
        if (!multi || editorState.originModified) tagUpdate.origin = buildTag(editorState.origin, tagUpdate.origin, editorState.originModified, multi)
        // Store the same names a rescan would read back (e.g. "R&B / Soul" -> "R&B")
        tagUpdate.genre = TagVocabulary.normalize(TagVocabulary.Field.GENRE, tagUpdate.genre)
        tagUpdate.mood = TagVocabulary.normalize(TagVocabulary.Field.MOOD, tagUpdate.mood)
        tagUpdate.style = TagVocabulary.normalize(TagVocabulary.Field.STYLE, tagUpdate.style)
        tagUpdate.origin = TagVocabulary.normalize(TagVocabulary.Field.ORIGIN, tagUpdate.origin)
        if (!multi || editorState.publisherModified) tagUpdate.publisher = buildTag(editorState.publisher, tagUpdate.publisher, editorState.publisherModified, multi)
        if (!multi || editorState.yearModified) tagUpdate.year = buildTag(editorState.year, tagUpdate.year, editorState.yearModified, multi)
    }

    private fun buildTag(newVal: String, oldVal: String?, isModified: Boolean = true, multi: Boolean = false): String {
        return TagsEditorState.valueForSave(newVal, oldVal, isModified, multi)
    }

    fun doShowReadTagsPreview() {
        editorState.showFilenameParserSheet = true
    }

    fun applyFilenamePattern(pattern: String) {
        val items = ArrayList(tagsActivity.editItems ?: emptyList())
        if (items.isEmpty()) return

        items.forEach { buildPendingTags(it) }
        var matchedCount = 0
        var titleExtracted = false
        var artistExtracted = false
        var albumExtracted = false
        var albumArtistExtracted = false
        var trackExtracted = false
        var yearExtracted = false
        for (track in items) {
            val parsed = apincer.android.mmate.utils.FilenameTagParser.parse(track.path, pattern)
            if (parsed != null && !parsed.isEmpty) {
                matchedCount++
                if (!parsed.title.isNullOrBlank()) { track.title = parsed.title; titleExtracted = true }
                if (!parsed.artist.isNullOrBlank()) { track.artist = parsed.artist; artistExtracted = true }
                if (!parsed.album.isNullOrBlank()) { track.album = parsed.album; albumExtracted = true }
                if (!parsed.albumArtist.isNullOrBlank()) { track.albumArtist = parsed.albumArtist; albumArtistExtracted = true }
                if (!parsed.track.isNullOrBlank()) { track.track = parsed.track; trackExtracted = true }
                if (!parsed.year.isNullOrBlank()) { track.year = parsed.year; yearExtracted = true }
            }
        }

        if (matchedCount > 0) {
            populateEditorInputs(items)
            editorState.titleModified = titleExtracted
            editorState.artistModified = artistExtracted
            editorState.albumModified = albumExtracted
            editorState.albumArtistModified = albumArtistExtracted
            editorState.trackModified = trackExtracted
            editorState.yearModified = yearExtracted
            tagsActivity.setDirty(true)
            tagsActivity.refreshDisplayTag()
            Toast.makeText(context, tagsActivity.resources.getQuantityString(R.plurals.toast_extracted_tags_songs, matchedCount, matchedCount), Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, R.string.toast_no_tags_from_file_names, Toast.LENGTH_SHORT).show()
        }
    }

        fun doFormatTags() {
        tagsActivity.startProgressBar()
        val itemsToProcess = ArrayList(tagsActivity.editItems ?: emptyList())
        itemsToProcess.forEach { buildPendingTags(it) }
        CompletableFuture.supplyAsync {
            var totalFormatted = 0
            var thaiFixedCount = 0
            for (tag in itemsToProcess) {
                var thaiFixed = false
                if (ThaiEncodingUtils.isGarbledThai(tag.title)) {
                    tag.title = ThaiEncodingUtils.fixThaiEncoding(tag.title)
                    thaiFixed = true
                }
                if (ThaiEncodingUtils.isGarbledThai(tag.artist)) {
                    tag.artist = ThaiEncodingUtils.fixThaiEncoding(tag.artist)
                    thaiFixed = true
                }
                if (ThaiEncodingUtils.isGarbledThai(tag.album)) {
                    tag.album = ThaiEncodingUtils.fixThaiEncoding(tag.album)
                    thaiFixed = true
                }
                if (ThaiEncodingUtils.isGarbledThai(tag.albumArtist)) {
                    tag.albumArtist = ThaiEncodingUtils.fixThaiEncoding(tag.albumArtist)
                    thaiFixed = true
                }
                if (ThaiEncodingUtils.isGarbledThai(tag.genre)) {
                    tag.genre = ThaiEncodingUtils.fixThaiEncoding(tag.genre)
                    thaiFixed = true
                }
                if (ThaiEncodingUtils.isGarbledThai(tag.composer)) {
                    tag.composer = ThaiEncodingUtils.fixThaiEncoding(tag.composer)
                    thaiFixed = true
                }
                if (thaiFixed) thaiFixedCount++
                
                tag.title = StringUtils.formatTitle(tag.title)
                tag.artist = StringUtils.formatArtists(tag.artist)
                tag.albumArtist = StringUtils.formatTitle(tag.albumArtist)
                tag.genre = StringUtils.formatTitle(tag.genre)
                if (!StringUtils.isEmpty(tag.track)) {
                    tag.track = StringUtils.formatTrack(tag.track)
                }
                if (StringUtils.isEmpty(tag.album)) {
                    // We don't have getDefaultAlbum in Kotlin easily unless imported, let's just do:
                    tag.album = StringUtils.formatTitle("Unknown Album")
                }
                totalFormatted++
            }
            Pair(totalFormatted, thaiFixedCount)
        }.thenAccept { (total, thaiFixed) ->
            // thenAccept runs on ForkJoinPool — must switch to UI thread for Toast and UI updates
            tagsActivity.runOnUiThread {
                populateEditorInputs(itemsToProcess)
                tagsActivity.setDirty(true)
                tagsActivity.refreshDisplayTag()
                tagsActivity.stopProgressBar()
                val msg = if (thaiFixed > 0) tagsActivity.resources.getQuantityString(R.plurals.toast_reformatted_songs_thai_fixed, total, total, thaiFixed)
                    else tagsActivity.resources.getQuantityString(R.plurals.toast_reformatted_songs, total, total)
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }.exceptionally {
            tagsActivity.runOnUiThread {
                tagsActivity.refreshDisplayTag()
                tagsActivity.stopProgressBar()
            }
            null
        }
    }
}
