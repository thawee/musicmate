package apincer.android.mmate.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import apincer.android.mmate.ui.compose.TagsTechnicalPage
import apincer.music.core.codec.FFMpegHelper
import apincer.music.core.repository.FileRepository
import apincer.music.core.repository.TagRepository
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import java.util.concurrent.CompletableFuture
import javax.inject.Inject
import apincer.android.mmate.ui.compose.MusicMateTheme

@AndroidEntryPoint
class TagsTechnicalFragment : Fragment() {

    @Inject
    lateinit var fileRepos: FileRepository

    @Inject
    lateinit var tagRepos: TagRepository

    private val tagsActivity: TagsActivity
        get() = activity as TagsActivity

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
                    val refreshVersion by tagsActivity.viewModel.technicalRefreshVersion.collectAsState()
                    val track = displayTag ?: editItems.firstOrNull()

                    if (track != null) {
                        TagsTechnicalPage(
                            track = track,
                            fileRepos = fileRepos,
                            refreshVersion = refreshVersion
                        )
                    }
                }
            }
        }
    }

    fun doResetTagFromFile() {
        val runReload = {
            tagsActivity.startProgressBar()
            CompletableFuture.runAsync {
                tagsActivity.editItems.forEach { tag ->
                    fileRepos.scanMusicFile(File(tag.path), true)
                }
            }.whenComplete { _, _ ->
                tagsActivity.runOnUiThread {
                    tagsActivity.viewModel.reloadPersistedTags()
                    tagsActivity.setDirty(false)
                    tagsActivity.stopProgressBar()
                }
            }
        }
        if (tagsActivity.viewModel.draftsDirty || tagsActivity.viewModel.editorState.isAnyModified()) {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(tagsActivity, apincer.android.mmate.R.style.AlertDialogTheme)
                .setTitle("Discard unsaved edits?")
                .setMessage("Reloading tags from file will discard your unsaved edits and cover changes.")
                .setPositiveButton("Reload") { _, _ -> runReload() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } else {
            runReload()
        }
    }
}
