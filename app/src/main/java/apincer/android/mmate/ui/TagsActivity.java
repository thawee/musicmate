package apincer.android.mmate.ui;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static apincer.music.core.utils.StringUtils.formatAudioBitsDepth;
import static apincer.music.core.utils.StringUtils.formatAudioSampleRate;
import static apincer.music.core.utils.StringUtils.formatStorageSize;
import static apincer.music.core.utils.StringUtils.trim;
import static apincer.music.core.utils.StringUtils.trimToEmpty;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.palette.graphics.Palette;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.CollapsingToolbarLayout;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import javax.inject.Inject;

import android.view.ViewGroup.MarginLayoutParams;
import android.widget.Toast;
import static apincer.android.mmate.utils.UIUtils.dpToPx;

import apincer.android.mmate.R;
import apincer.android.mmate.coil3.CoverartFetcher;
import apincer.android.mmate.service.MusicMateServiceImpl;
import apincer.android.mmate.ui.compose.DialogInterop;
import apincer.android.mmate.ui.view.VerdictFormatter;
import apincer.android.mmate.utils.BitmapHelper;
import apincer.android.mmate.utils.UIUtils;
import apincer.android.utils.FileUtils;
import apincer.music.core.Constants;
import apincer.music.core.authenticity.AudioAnalysisResult;
import apincer.music.core.authenticity.AudioAuthenticityAnalyzer;
import apincer.music.core.authenticity.SpectrogramGenerator;
import apincer.music.core.model.Track;
import apincer.music.core.playback.spi.PlaybackService;
import apincer.music.core.repository.TagRepository;
import apincer.music.core.utils.ApplicationUtils;
import apincer.music.core.utils.MusicMateExecutors;
import apincer.music.core.utils.ThaiEncodingUtils;
import apincer.music.core.utils.StringUtils;
import apincer.android.mmate.ui.viewmodel.TagsViewModel;
import apincer.android.mmate.worker.FileOperationTask;
import apincer.android.mmate.utils.TextBuilder;
import coil3.BitmapImage;
import coil3.Image;
import coil3.ImageLoader;
import coil3.SingletonImageLoader;
import coil3.request.CachePolicy;
import coil3.request.ImageRequest;
import coil3.size.Precision;
import coil3.size.Size;
import coil3.target.ImageViewTarget;
import coil3.target.Target;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.widget.TooltipCompat;
import com.google.android.material.button.MaterialButton;

import apincer.music.core.codec.FFMpegHelper;
import apincer.music.core.repository.FileRepository;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.regex.Pattern;

import dagger.hilt.android.AndroidEntryPoint;

@AndroidEntryPoint
public class TagsActivity extends AppCompatActivity {
    private static final String TAG = "TagsActivity";

    private final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
    private TagsViewModel viewModel;

    private ImageView coverArtView;
    private androidx.compose.ui.platform.ComposeView tabLayout;
    private AppBarLayout appBarLayout;
    private com.google.android.material.appbar.MaterialToolbar collapsedBar;

    private TextView titleView;
    private TextView encInfo;
    private androidx.compose.ui.platform.ComposeView tagsHeaderBadges;

    private Fragment activeFragment;

    private boolean previewState = true;

    private AlertDialog progressDialog;

    private final AtomicLong lastProgressUpdate = new AtomicLong(0);

    private boolean isSaved = false;
    private boolean resultAlreadySet = false;

    private boolean isDirty = false;
    private int currentEditMode = 0;

    public void setDirty(boolean dirty) {
        this.isDirty = dirty;
        if (viewModel != null) viewModel.setDraftsDirty(dirty);
        updateSaveButtonStates();
    }

    /** Typing in the editor marks only the editor state, so Save must check it too. */
    private boolean hasPendingEdits() {
        return isDirty || (viewModel != null && viewModel.getEditorState().isAnyModified());
    }

    /** Called by the editor page whenever its modified state changes. */
    public void onEditorModifiedChanged() {
        updateSaveButtonStates();
    }

    // Studio Command Dock save states.
    private static final int SAVE_IDLE = 0;
    private static final int SAVE_DIRTY = 1;
    private static final int SAVE_IN_PROGRESS = 2;
    private static final int SAVE_CONFIRMED = 3;

    private static final int DOCK_AMBER = 0xFFFFB300;
    private static final int DOCK_GRAPHITE = 0xFF2A2F35;
    private static final int DOCK_AMBER_ON = 0xFF1A1D21;
    private static final int DOCK_ON_GRAPHITE = 0xFFEEEEEE;
    private static final int DOCK_MUTED = 0xFFBCC5CF;
    private static final int DESTRUCTIVE_RED = 0xFFFF6E6E;

    private int saveVisualState = SAVE_IDLE;
    private final Handler saveIndicatorHandler = new Handler(Looper.getMainLooper());
    private final Runnable saveConfirmReset = () -> {
        if (saveVisualState == SAVE_CONFIRMED) {
            saveVisualState = hasPendingEdits() ? SAVE_DIRTY : SAVE_IDLE;
            applySaveVisualState();
        }
    };

    private void updateSaveButtonStates() {
        MaterialButton editorSave = findViewById(R.id.action_save);
        if (editorSave != null) {
            editorSave.setAlpha(hasPendingEdits() ? 1f : 0.45f);
        }
        if (saveVisualState == SAVE_IN_PROGRESS) return;
        if (saveVisualState == SAVE_CONFIRMED && !hasPendingEdits()) {
            applySaveVisualState();
            return;
        }
        saveVisualState = hasPendingEdits() ? SAVE_DIRTY : SAVE_IDLE;
        applySaveVisualState();
    }

    private void applySaveVisualState() {
        MaterialButton previewSave = findViewById(R.id.action_preview_save);
        View indicator = findViewById(R.id.save_state_indicator);
        View progress = findViewById(R.id.save_progress_indicator);
        if (previewSave == null || indicator == null || progress == null) return;

        // Amber styling and the lit indicator always mean "not idle".
        boolean amber = saveVisualState != SAVE_IDLE;
        previewSave.setBackgroundTintList(ColorStateList.valueOf(amber ? DOCK_AMBER : DOCK_GRAPHITE));
        previewSave.setTextColor(amber ? DOCK_AMBER_ON : DOCK_MUTED);
        previewSave.setIconTint(ColorStateList.valueOf(amber ? DOCK_AMBER_ON : DOCK_MUTED));
        int stateLabel = switch (saveVisualState) {
            case SAVE_IN_PROGRESS -> R.string.dock_save_state_saving;
            case SAVE_CONFIRMED -> R.string.dock_save_state_saved;
            case SAVE_DIRTY -> R.string.dock_save_state_dirty;
            default -> R.string.dock_save_state_clean;
        };
        previewSave.setContentDescription(getString(R.string.btn_save));

        boolean saving = saveVisualState == SAVE_IN_PROGRESS;
        previewSave.setEnabled(!saving);
        // Dimmed like the editor's Save when there is nothing to save
        previewSave.setAlpha(saveVisualState == SAVE_IDLE ? 0.45f : 1f);
        progress.setVisibility(saving ? View.VISIBLE : View.GONE);
        indicator.setVisibility(saving || saveVisualState == SAVE_CONFIRMED ? View.INVISIBLE : View.VISIBLE);
        if (saveVisualState == SAVE_CONFIRMED) {
            previewSave.setIconResource(R.drawable.ic_check_24);
        } else {
            previewSave.setIconResource(R.drawable.ic_round_save_24);
        }
        indicator.setBackgroundResource(
                amber && !saving ? R.drawable.shape_dock_indicator_lit : R.drawable.shape_dock_indicator);
        ViewCompat.setStateDescription(previewSave,
                getString(stateLabel));
    }

    public void setSaveInProgress(boolean inProgress) {
        saveIndicatorHandler.removeCallbacks(saveConfirmReset);
        saveVisualState = inProgress ? SAVE_IN_PROGRESS : (hasPendingEdits() ? SAVE_DIRTY : SAVE_IDLE);
        applySaveVisualState();
    }

    public void completeSaveFeedback(boolean success) {
        if (isDestroyed()) return;
        setSaveInProgress(false);
        if (success) flashSaveConfirmation();
    }

    private void flashSaveConfirmation() {
        saveIndicatorHandler.removeCallbacks(saveConfirmReset);
        saveVisualState = SAVE_CONFIRMED;
        applySaveVisualState();
        saveIndicatorHandler.postDelayed(saveConfirmReset, 1600L);
    }

    /** Brief console-style press compression; pairs with existing haptics. */
    private void applyDockPressFeedback(View target) {
        if (target == null) return;
        target.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(100).start();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    private PlaybackService playbackService;
    private boolean isPlaybackServiceBound = false;
    private AutoCloseable playbackStateSubscription;
    private apincer.music.core.playback.PlaybackState lastPlaybackState;

    @Inject
    TagRepository tagRepos;

    @Inject
    FileRepository fileRepos;

    @Inject
    FileOperationTask operationTask;

    // The photo picker itself: GetContent goes through a DocumentsUI trampoline whose forwarded
    // launch Android cancels for this singleInstance activity, so no image ever came back
    private final ActivityResultLauncher<androidx.activity.result.PickVisualMediaRequest> coverArtPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.PickVisualMedia(),
            uri -> {
                if (uri != null) {
                    applySelectedCoverArt(uri);
                }
            }
    );

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @SuppressLint("CheckResult")
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            // Get the binder from the service and set the mediaServerService instance
            MusicMateServiceImpl.MusicMateServiceImplBinder binder = (MusicMateServiceImpl.MusicMateServiceImplBinder) service;
            playbackService = binder.getPlaybackService();
            isPlaybackServiceBound = true;
            closePlaybackStateSubscription();
            playbackStateSubscription = playbackService.subscribePlaybackState(
                    state -> runOnUiThread(() -> {
                        lastPlaybackState = state;
                        updatePlayButton();
                    }),
                    throwable -> Log.e(TAG, "Error in PlaybackState subscription", throwable));
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            closePlaybackStateSubscription();
            playbackService = null;
            isPlaybackServiceBound = false;
        }
    };

    @Override
    public void onStart() {
        super.onStart();
    }

    @Override
    public void onStop() {
        super.onStop();
        dismissProgressDialog(); // Ensure progress dialog is dismissed
    }

    @Override
    protected void onPause() {
        super.onPause();
        dismissProgressDialog();
        stopProgressBar();
    }
    @Override
    protected void onResume() {
        super.onResume();
    }

    private TextView tagInfo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(savedInstanceState);

        // Enable Edge-to-Edge
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        //Enable Dynamic Colors
        DynamicColors.applyToActivitiesIfAvailable(getApplication());

        // set status bar color to black
        Window window = getWindow();
        WindowInsetsControllerCompat insetsController = WindowCompat.getInsetsController(window, window.getDecorView());
        insetsController.setAppearanceLightStatusBars(false);

        setContentView(R.layout.activity_tags);
        
        // Handle Status Bar Insets for Header
        appBarLayout = findViewById(R.id.appbar);
        ViewCompat.setOnApplyWindowInsetsListener(appBarLayout, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), systemBars.top, v.getPaddingRight(), v.getPaddingBottom());
            return insets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.preview_scroll), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            return insets;
        });
        findViewById(R.id.preview_scroll).addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> updatePreviewCoverSize());

        viewModel = new ViewModelProvider(this).get(TagsViewModel.class);

        if (savedInstanceState != null) {
            if (viewModel.getEditItemsFlow().getValue().isEmpty()) {
                viewModel.restoreDraftState(savedInstanceState.getBundle("tagDrafts"));
            }
            previewState = savedInstanceState.getBoolean("previewState", true);
            isDirty = viewModel.getDraftsDirty() || viewModel.getEditorState().isAnyModified();
            isSaved = savedInstanceState.getBoolean("tagsSaved", false);
        }
        long[] tagIds = getIntent().getLongArrayExtra("MUSIC_TAG_IDS");
        if (tagIds != null && tagIds.length > 0 && viewModel.getEditItemsFlow().getValue().isEmpty()) {
            loadMusicTagsFromDb(tagIds);
        }
        if (savedInstanceState == null && tagIds != null && tagIds.length > 1
                && !apincer.android.mmate.pro.Pro.isPro(this)) {
            // Say so before any editing, not on Save
            Toast.makeText(this, R.string.pro_batch_notice, Toast.LENGTH_LONG).show();
        }

        OnBackPressedCallback onBackPressedCallback = new TagsActivity.BackPressedCallback(true);
        getOnBackPressedDispatcher().addCallback(this, onBackPressedCallback);

        coverArtView = findViewById(R.id.panel_cover_art);
        if (coverArtView != null) {
            coverArtView.setOnClickListener(v -> doShowCoverArtActions());
        }
        // Status-bar insets are already applied to the AppBar; only a small visual gap
        // is needed here (replaces the old hardcoded 52dp that double-counted insets).
        View btnChangeCover = findViewById(R.id.btn_change_cover_art);
        if (btnChangeCover != null) {
            btnChangeCover.setOnClickListener(v -> {
                performHapticClick(v);
                doShowCoverArtActions();
            });
        }
        View btnPlaySong = findViewById(R.id.btn_play_song);
        if (btnPlaySong != null) {
            btnPlaySong.setOnClickListener(v -> {
                performHapticClick(v);
                // Once this song plays, the same button leads to the player
                if (isShownSongPlaying()) {
                    openPlayer();
                } else {
                    doPlaySong();
                }
            });
            btnPlaySong.setOnLongClickListener(v -> {
                performHapticClick(v);
                doPlaySongNext();
                return true;
            });
        }
        collapsedBar = findViewById(R.id.collapsed_bar);
        collapsedBar.setNavigationOnClickListener(v -> {
            performHapticClick(v);
            getOnBackPressedDispatcher().onBackPressed();
        });
        View btnBack = findViewById(R.id.btn_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> {
                performHapticClick(v);
                getOnBackPressedDispatcher().onBackPressed();
            });
        }
        setupTitlePanelViews();

        // Resolve tab pill before the first setupActionButtons so preview mode can hide it.
        tabLayout = findViewById(R.id.tags_tab_pill_container);
        setupActionButtons(previewState ? 0 : 1);

        // Handle Navigation Bar Insets for Bottom Capsule
        View bottomNav = findViewById(R.id.bottom_navigation_container);
        View bottomPanel = findViewById(R.id.bottom_navigation_panel);
        if (bottomNav != null) {
            ViewCompat.setOnApplyWindowInsetsListener(bottomNav, (v, insets) -> {
                Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                if (v.getLayoutParams() instanceof MarginLayoutParams) {
                    MarginLayoutParams mlp = (MarginLayoutParams) v.getLayoutParams();
                    mlp.bottomMargin = 0;
                    v.setLayoutParams(mlp);
                }
                if (bottomPanel != null) {
                    bottomPanel.setPadding(
                        bottomPanel.getPaddingLeft(),
                        bottomPanel.getPaddingTop(),
                        bottomPanel.getPaddingRight(),
                        systemBars.bottom + (int) dpToPx(this, 4)
                    );
                }
                return insets;
            });
        }

        observeViewModel();
        setupPageViewer();

        Intent intent = new Intent(this, MusicMateServiceImpl.class);
        bindService(intent, serviceConnection, BIND_AUTO_CREATE);
    }

    @Override
    protected void onDestroy() {
        saveIndicatorHandler.removeCallbacks(saveConfirmReset);
        super.onDestroy();
        databaseExecutor.shutdown();
        closePlaybackStateSubscription();
        if(isPlaybackServiceBound) {
            unbindService(serviceConnection);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBundle("tagDrafts", viewModel.saveDraftState());
        outState.putBoolean("tagsSaved", isSaved);
        outState.putBoolean("previewState", previewState);
        super.onSaveInstanceState(outState);
    }

    private void loadMusicTagsFromDb(long[] ids) {
        if (ids == null || ids.length == 0) {
                         return;
                     }
                 databaseExecutor.execute(() -> {
                     if(viewModel != null) {
                         List<Track> musicTags = tagRepos.findByIds(ids);
                         viewModel.processAudioTagEditEvent(musicTags);
                     }
                 });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        super.onCreateOptionsMenu(menu);
        //setupMenuToolbar();
        return true;
    }

    private void setupPageViewer() {
        appBarLayout = findViewById(R.id.appbar);
       // bottomAppBar = findViewById(R.id.bottom_app_bar);
        ViewPager2 viewPager = findViewById(R.id.viewpager);
        // The weighted content container is measured above the dock, including its insets.

        tabLayout = findViewById(R.id.tags_tab_pill_container);
        TagsTabLayoutAdapter adapter = new TagsTabLayoutAdapter(getSupportFragmentManager(), getLifecycle());

        adapter.addNewTab(new TagsEditorFragment(), "Song Info");
        adapter.addNewTab(new TagsTechnicalFragment(), "Tech Info");
        viewPager.setAdapter(adapter);
        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                super.onPageSelected(position);
                Fragment restored = getSupportFragmentManager().findFragmentByTag("f" + position);
                activeFragment = restored != null ? restored : adapter.fragments.get(position);
                if (previewState) {
                    setupActionButtons(0);
                } else {
                    setupActionButtons(1);
                }
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                super.onPageScrollStateChanged(state);
            }
        });

        if (tabLayout != null) {
            apincer.android.mmate.ui.compose.TagsTabPillBridge.setup(tabLayout, viewPager);
        }

        appBarLayout.addOnOffsetChangedListener(new OffSetChangeListener());
        if (!previewState) {
            appBarLayout.setExpanded(false, false);
        }
    }

    private ImageView mBlurBackground;

    private void setupTitlePanelViews() {
        mBlurBackground = findViewById(R.id.main_background_blur);
        titleView = findViewById(R.id.panel_title);
        tagsHeaderBadges = findViewById(R.id.tags_header_badges);
    }
    private void performHapticClick(View v) {
        if (v != null) {
            apincer.android.mmate.utils.Haptics.INSTANCE.selection(v);
        }
    }

    private void performHapticLongClick(View v) {
        if (v != null) {
            apincer.android.mmate.utils.Haptics.INSTANCE.longPress(v);
        }
    }

    private void setupActionButtons(int mode) {
        currentEditMode = mode;
        boolean preview = mode == 0;
        ViewPager2 viewPager = findViewById(R.id.viewpager);
        viewPager.setVisibility(preview ? GONE : VISIBLE);
        CollapsingToolbarLayout header = findViewById(R.id.toolbar_layout);
        androidx.core.widget.NestedScrollView previewScroll = findViewById(R.id.preview_scroll);
        View coverPanel = findViewById(R.id.panel_cover_art_layout);
        ViewGroup targetParent = preview ? previewScroll : header;
        if (coverPanel.getParent() != targetParent) {
            ((ViewGroup) coverPanel.getParent()).removeView(coverPanel);
            if (preview) {
                previewScroll.addView(coverPanel, new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                CollapsingToolbarLayout.LayoutParams params = new CollapsingToolbarLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                params.setCollapseMode(CollapsingToolbarLayout.LayoutParams.COLLAPSE_MODE_PARALLAX);
                // Index 1: behind the pinned collapsed bar, so the scrim and bar draw over it
                header.addView(coverPanel, 1, params);
            }
        }
        previewScroll.setVisibility(preview ? VISIBLE : GONE);
        appBarLayout.setVisibility(preview ? GONE : VISIBLE);
        updatePreviewCoverSize();
        if (preview) {
            coverArtView.setScaleX(1f);
            coverArtView.setScaleY(1f);
        } else {
            animateHeaderHeight(header, (int) (UIUtils.getScreenHeight(this) * 0.72));
        }
        android.widget.LinearLayout previewToggleGroup = findViewById(R.id.preview_action_group);
        android.widget.LinearLayout editorToggleGroup = findViewById(R.id.editor_action_group);
        android.widget.LinearLayout techToggleGroup = findViewById(R.id.tech_action_group);

        MaterialButton btnOrganize = findViewById(R.id.button_organize);
        MaterialButton btnMore = findViewById(R.id.button_more);
        MaterialButton actionEditor = findViewById(R.id.action_editor);

        // Tooltips for accessibility
        TooltipCompat.setTooltipText(btnOrganize, "Organize / Move media file(s)");
        TooltipCompat.setTooltipText(btnMore, "More actions");
        TooltipCompat.setTooltipText(actionEditor, "Open metadata editor");

        // Batch count dynamic updates
        int itemCount = getEditItems().size();
        if (itemCount > 1) {
            btnOrganize.setText(getString(R.string.button_organize) + " (" + itemCount + ")");
        } else {
            btnOrganize.setText(R.string.button_organize);
        }

        for (View dockButton : new View[]{btnOrganize, btnMore, actionEditor}) {
            applyDockPressFeedback(dockButton);
        }
        applyDockPressFeedback(findViewById(R.id.action_preview_save));

        btnOrganize.setOnClickListener(v -> {
            performHapticClick(v);
            doMoveMediaItemsAfterSave();
        });
        btnMore.setOnClickListener(v -> {
            performHapticClick(v);
            doShowMoreActions(v);
        });

        if (tabLayout != null) {
            tabLayout.setVisibility(mode == 0 ? GONE : VISIBLE);
        }

        updateSaveButtonStates();

        if(mode == 0) {
            previewToggleGroup.setVisibility(VISIBLE);
            editorToggleGroup.setVisibility(GONE);
            techToggleGroup.setVisibility(GONE);
            actionEditor.setOnClickListener(v -> {
                performHapticClick(v);
                previewState = false;
                viewPager.setCurrentItem(0, false);
                setupActionButtons(1);
                appBarLayout.setExpanded(false, true);
            });

            MaterialButton btnPreviewSave = findViewById(R.id.action_preview_save);
            if (btnPreviewSave != null) {
                TooltipCompat.setTooltipText(btnPreviewSave, "Save changes (Long-press to Save & Exit)");
                if (itemCount > 1) {
                    btnPreviewSave.setText(getString(R.string.btn_save) + " (" + itemCount + ")");
                } else {
                    btnPreviewSave.setText(R.string.btn_save);
                }
                btnPreviewSave.setOnClickListener(v -> {
                    performHapticClick(v);
                    doSaveMediaItemsDirectly();
                });
                btnPreviewSave.setOnLongClickListener(v -> {
                    performHapticLongClick(v);
                    doSaveAndFinishDirectly();
                    return true;
                });
            }
        } else if (mode == 1) {
            if (activeFragment instanceof TagsEditorFragment fragment) {
                // editor
                previewToggleGroup.setVisibility(GONE);
                editorToggleGroup.setVisibility(VISIBLE);
                techToggleGroup.setVisibility(GONE);

                MaterialButton btnReformat = findViewById(R.id.action_reformat);
                MaterialButton btnReadTag = findViewById(R.id.action_read_tag);
                MaterialButton btnSave = findViewById(R.id.action_save);

                TooltipCompat.setTooltipText(btnReformat, "Format tags (Long-press for Full Clean Pipeline)");
                TooltipCompat.setTooltipText(btnReadTag, "Read tags from file name");
                TooltipCompat.setTooltipText(btnSave, "Save changes (Long-press to Save & Exit)");

                if (itemCount > 1) {
                    btnSave.setText(getString(R.string.btn_save) + " (" + itemCount + ")");
                } else {
                    btnSave.setText(R.string.btn_save);
                }

                btnReformat.setOnClickListener(v -> {
                    performHapticClick(v);
                    fragment.doFormatTags();
                });
                btnReformat.setOnLongClickListener(v -> {
                    performHapticLongClick(v);
                    doFullCleanPipeline();
                    return true;
                });

                btnReadTag.setOnClickListener(v -> {
                    performHapticClick(v);
                    fragment.doShowReadTagsPreview();
                });

                btnSave.setOnClickListener(v -> {
                    performHapticClick(v);
                    fragment.doSaveMediaItem();
                });
                btnSave.setOnLongClickListener(v -> {
                    performHapticLongClick(v);
                    doSaveAndFinish(fragment);
                    return true;
                });

            } else if (activeFragment instanceof TagsTechnicalFragment fragment) {
                previewToggleGroup.setVisibility(GONE);
                editorToggleGroup.setVisibility(GONE);
                techToggleGroup.setVisibility(VISIBLE);

                MaterialButton btnReload = findViewById(R.id.btn_reload_tag);
                MaterialButton btnExtractArt = findViewById(R.id.btn_extract_coverart);
                MaterialButton btnRemoveArt = findViewById(R.id.btn_remove_coverart);

                TooltipCompat.setTooltipText(btnReload, "Reload tags from file");
                TooltipCompat.setTooltipText(btnExtractArt, "Extract embedded cover art to folder");
                TooltipCompat.setTooltipText(btnRemoveArt, "Remove embedded cover art");

                btnReload.setOnClickListener(v -> {
                    performHapticClick(v);
                    fragment.doResetTagFromFile();
                });
                btnExtractArt.setOnClickListener(v -> {
                    performHapticClick(v);
                    doExtractEmbedCoverart();
                });
                btnRemoveArt.setOnClickListener(v -> {
                    performHapticClick(v);
                    doRemoveEmbedCoverart();
                });
            }
        }
    }

    private void doShowMoreActions(View anchorView) {
        PopupMenu popup = new PopupMenu(this, anchorView);
        popup.getMenuInflater().inflate(R.menu.tag_more_actions_menu, popup.getMenu());

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            popup.getMenu().setGroupDividerEnabled(true);
        }
        apincer.android.mmate.utils.UIUtils.makePopForceShowIcon(popup);

        // Delete: red, with the batch count ("Delete (3)") the dock button used to show
        android.view.MenuItem deleteItem = popup.getMenu().findItem(R.id.action_delete_file);
        if (deleteItem != null) {
            int itemCount = getEditItems().size();
            String label = itemCount > 1 ? getString(R.string.button_delete) + " (" + itemCount + ")" : getString(R.string.button_delete);
            int red = 0xFFEF5350; // MusicMateDesignTokens.Status.Destructive, as in the library row menu
            android.text.SpannableString title = new android.text.SpannableString(label);
            title.setSpan(new android.text.style.ForegroundColorSpan(red), 0, label.length(), 0);
            deleteItem.setTitle(title);
            if (deleteItem.getIcon() != null) {
                android.graphics.drawable.Drawable icon = deleteItem.getIcon().mutate();
                icon.setTint(red);
                deleteItem.setIcon(icon);
            }
        }

        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.action_search_match_tags) {
                doSearchAndMatchTags();
                return true;
            } else if (itemId == R.id.action_smart_clean_format) {
                doFullCleanPipeline();
                return true;
            } else if (itemId == R.id.action_analyze_audio) {
                if (!getEditItems().isEmpty()) {
                    apincer.android.mmate.ui.compose.AudioAnalysisDialog.show(
                            this, getEditItems().get(0), this::doShowSpectrum);
                }
                return true;
            } else if (itemId == R.id.action_spectrum) {
                doShowSpectrum();
                return true;
            } else if (itemId == R.id.action_open_folder) {
                ApplicationUtils.startFileExplorer(this, viewModel.displayTag.getValue());
                return true;
            } else if (itemId == R.id.action_web_search) {
                ApplicationUtils.webSearch(this, viewModel.displayTag.getValue());
                return true;
            } else if (itemId == R.id.action_add_to_playlist) {
                List<Track> items = getEditItems();
                if (items.isEmpty() && viewModel.displayTag.getValue() != null) {
                    items = java.util.Collections.singletonList(viewModel.displayTag.getValue());
                }
                AddToPlaylistDialog.show(this, items, null);
                return true;
            } else if (itemId == R.id.action_delete_file) {
                doDeleteMediaItems();
                return true;
            }
            return false;
        });

        // Optional: Set a dismiss listener
        popup.setOnDismissListener(menu -> {
            // Actions to perform when the popup is dismissed (optional)
        });

        // 4. Show the PopupMenu
        popup.show();
    }
    
    /**
     * Attempts to automatically fetch tags using MusicBrainz (by text) or AcoustID (by audio fingerprint)
     */
    private void doAutoTag() {
        if (!apincer.android.mmate.pro.ProGate.check(this, apincer.android.mmate.pro.ProFeature.MUSICBRAINZ)) return;
        List<Track> items = getEditItems();
        if (items.isEmpty()) return;
        
        startProgressBar();
        
        CompletableFuture.supplyAsync(() -> {
            apincer.music.core.repository.MusicBrainzClient mbClient = new apincer.music.core.repository.MusicBrainzClient();
            apincer.music.core.repository.AcoustIdClient acoustIdClient = new apincer.music.core.repository.AcoustIdClient();
            int fixed = 0;
            
            for (Track item : items) {
                String mbid = null;
                // If title and artist are completely missing, try AcoustID fingerprinting
                if (apincer.music.core.utils.StringUtils.isEmpty(item.getTitle()) && 
                    apincer.music.core.utils.StringUtils.isEmpty(item.getArtist())) {
                    mbid = acoustIdClient.lookupByFile(item.getPath(), (long) item.getAudioDuration());
                } else {
                    // Otherwise rely on text search using MusicBrainz
                    mbid = mbClient.searchRecording(item.getTitle(), item.getArtist());
                }
                
                if (mbid != null) {
                    apincer.music.core.repository.MusicBrainzClient.MusicBrainzMetadata meta = mbClient.getRecordingMetadata(mbid);
                    if (meta != null) {
                        boolean changed = false;
                        if (meta.title != null && !meta.title.isEmpty() && apincer.music.core.utils.StringUtils.isEmpty(item.getTitle())) {
                            item.setTitle(meta.title); changed = true;
                        }
                        if (meta.artist != null && !meta.artist.isEmpty() && apincer.music.core.utils.StringUtils.isEmpty(item.getArtist())) {
                            item.setArtist(meta.artist); changed = true;
                        }
                        if (meta.album != null && !meta.album.isEmpty() && apincer.music.core.utils.StringUtils.isEmpty(item.getAlbum())) {
                            item.setAlbum(meta.album); changed = true;
                        }
                        if (meta.year != null && !meta.year.isEmpty() && apincer.music.core.utils.StringUtils.isEmpty(item.getYear())) {
                            item.setYear(meta.year); changed = true;
                        }
                        if (meta.genre != null && !meta.genre.isEmpty() && apincer.music.core.utils.StringUtils.isEmpty(item.getGenre())) {
                            item.setGenre(meta.genre); changed = true;
                        }
                        
                        // Download cover art to cache and stage it so Save writes it through SAF without touching disk early
                        if (meta.releaseId != null && !meta.releaseId.isEmpty() &&
                            (item.getAlbumArtFilename() == null || item.getAlbumArtFilename().isEmpty() || !new java.io.File(item.getAlbumArtFilename()).exists())) {
                            java.io.File parentDir = new java.io.File(item.getPath()).getParentFile();
                            if (parentDir != null && parentDir.exists()) {
                                java.io.File coverFile = new java.io.File(parentDir, "Cover.jpg");
                                if (coverFile.exists()) {
                                    if (item.getAlbumArtFilename() == null || !item.getAlbumArtFilename().equals(coverFile.getAbsolutePath())) {
                                        item.setAlbumArtFilename(coverFile.getAbsolutePath());
                                        changed = true;
                                    }
                                } else {
                                    java.io.File tempCover = null;
                                    try {
                                        tempCover = java.io.File.createTempFile("mb-autotag-", ".img", getCacheDir());
                                        if (mbClient.downloadCoverArt(meta.releaseId, tempCover)) {
                                            try (java.io.FileInputStream in = new java.io.FileInputStream(tempCover)) {
                                                viewModel.stageArtwork(getCacheDir(), coverFile, in);
                                            }
                                            item.setAlbumArtFilename(coverFile.getAbsolutePath());
                                            changed = true;
                                        }
                                    } catch (Exception e) {
                                        Log.w(TAG, "Auto-tag cover download failed for " + item.getPath(), e);
                                    } finally {
                                        if (tempCover != null) tempCover.delete();
                                    }
                                }
                            }
                        }
                        
                        if (changed) fixed++;
                    }
                }
            }
            return fixed;
        }).thenAccept(fixed -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (fixed > 0) setDirty(true);
                redisplayTag();
                viewModel.bumpEditorRefresh();
                stopProgressBar();
                if (fixed > 0) {
                    Toast.makeText(this, getResources().getQuantityString(R.plurals.toast_auto_tagged_songs, fixed, fixed), Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, R.string.toast_no_new_tags, Toast.LENGTH_SHORT).show();
                }
            });
        }).exceptionally(throwable -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                redisplayTag();
                stopProgressBar();
                Toast.makeText(this, R.string.toast_auto_tag_failed, Toast.LENGTH_SHORT).show();
            });
            return null;
        });
    }
    
    /**
     * Interactive search and match for a single track's tags.
     */
    private void doSearchAndMatchTags() {
        if (!apincer.android.mmate.pro.ProGate.check(this, apincer.android.mmate.pro.ProFeature.MUSICBRAINZ)) return;
        List<Track> items = getEditItems();
        if (items.isEmpty()) return;
        if (items.size() > 1) {
            Toast.makeText(this, R.string.toast_search_match_one_song, Toast.LENGTH_SHORT).show();
            return;
        }
        
        Track item = items.get(0);
        String initialTitle = item.getTitle() != null ? item.getTitle() : "";
        String initialArtist = item.getArtist() != null ? item.getArtist() : "";
        apincer.android.mmate.ui.compose.DialogInterop.showSearchQueryDialog(
                this,
                initialTitle,
                initialArtist,
                (qTitle, qArtist) -> performSearchAndMatch(item, qTitle, qArtist)
        );
    }
    
    private void performSearchAndMatch(Track item, String title, String artist) {
        startProgressBar();
        CompletableFuture.supplyAsync(() -> {
            apincer.music.core.repository.MusicBrainzClient mbClient = new apincer.music.core.repository.MusicBrainzClient();
            return mbClient.searchRecordingsList(title, artist, 15);
        }).thenAccept(results -> {
            runOnUiThread(() -> {
                stopProgressBar();
                if (results.isEmpty()) {
                    Toast.makeText(this, R.string.toast_musicbrainz_no_matches, Toast.LENGTH_SHORT).show();
                    return;
                }
                showSearchResultsDialog(item, results);
            });
        }).exceptionally(throwable -> {
            runOnUiThread(() -> {
                stopProgressBar();
                Toast.makeText(this, R.string.toast_musicbrainz_search_failed, Toast.LENGTH_SHORT).show();
            });
            return null;
        });
    }

    private void showSearchResultsDialog(Track item, List<apincer.music.core.repository.MusicBrainzClient.MusicBrainzSearchResult> results) {
        apincer.android.mmate.ui.compose.DialogInterop.showSearchResultsDialog(
                this,
                results,
                selected -> applySelectedSearchResult(item, selected)
        );
    }
    
    private void applySelectedSearchResult(Track item, apincer.music.core.repository.MusicBrainzClient.MusicBrainzSearchResult selected) {
        startProgressBar();
        final boolean[] coverStaged = {false};
        CompletableFuture.supplyAsync(() -> {
            apincer.music.core.repository.MusicBrainzClient mbClient = new apincer.music.core.repository.MusicBrainzClient();
            apincer.music.core.repository.MusicBrainzClient.MusicBrainzMetadata meta = mbClient.getRecordingMetadata(selected.recordingId);
            boolean changed = false;
            
            if (meta != null) {
                if (meta.title != null && !meta.title.isEmpty()) {
                    item.setTitle(meta.title); changed = true;
                }
                if (meta.artist != null && !meta.artist.isEmpty()) {
                    item.setArtist(meta.artist); changed = true;
                }
                if (meta.album != null && !meta.album.isEmpty()) {
                    item.setAlbum(meta.album); changed = true;
                }
                if (meta.year != null && !meta.year.isEmpty()) {
                    item.setYear(meta.year); changed = true;
                }
                if (meta.genre != null && !meta.genre.isEmpty()) {
                    item.setGenre(meta.genre); changed = true;
                }
                
                // Stage the matched cover like a picked image; the album's Cover.jpg is replaced only on Save
                if (meta.releaseId != null && !meta.releaseId.isEmpty()) {
                    java.io.File parentDir = new java.io.File(item.getPath()).getParentFile();
                    if (parentDir != null && parentDir.exists()) {
                        java.io.File coverFile = new java.io.File(parentDir, "Cover.jpg");
                        java.io.File download = null;
                        boolean staged = false;
                        try {
                            download = java.io.File.createTempFile("mb-cover-", ".img", getCacheDir());
                            if (mbClient.downloadCoverArt(meta.releaseId, download) && download.length() > 0) {
                                try (InputStream in = new java.io.FileInputStream(download)) {
                                    viewModel.stageArtwork(getCacheDir(), coverFile, in);
                                }
                                staged = true;
                            }
                        } catch (java.io.IOException e) {
                            Log.w(TAG, "Search & Match: cover download failed", e);
                        } finally {
                            if (download != null) download.delete();
                        }
                        if (staged) {
                            coverStaged[0] = true;
                            changed = true;
                        } else if (coverFile.exists()) {
                            if (item.getAlbumArtFilename() == null || !item.getAlbumArtFilename().equals(coverFile.getAbsolutePath())) {
                                item.setAlbumArtFilename(coverFile.getAbsolutePath());
                                changed = true;
                            }
                        }
                    }
                }
            }
            return changed;
        }).thenAccept(changed -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (changed) setDirty(true);
                redisplayTag();
                viewModel.bumpEditorRefresh();
                if (coverStaged[0]) {
                    Track current = viewModel.displayTag.getValue();
                    if (current != null) loadImages(current);
                }
                stopProgressBar();
                if (changed) {
                    Toast.makeText(this, R.string.toast_match_applied, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, R.string.toast_match_no_changes, Toast.LENGTH_SHORT).show();
                }
            });
        }).exceptionally(throwable -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                redisplayTag();
                stopProgressBar();
                Toast.makeText(this, R.string.toast_match_apply_failed, Toast.LENGTH_SHORT).show();
            });
            return null;
        });
    }

    /**
     * Fix Thai encoding for all selected tracks.
     */
    private void doFixThaiEncoding() {
        List<Track> items = getEditItems();
        if (items.isEmpty()) return;
        viewModel.applyEditorStateToDrafts(items);
        startProgressBar();
        
        CompletableFuture.supplyAsync(() -> {
            int fixed = 0;
            for (Track item : items) {
                if (ThaiEncodingUtils.isGarbledThai(item.getTitle())) {
                    item.setTitle(ThaiEncodingUtils.fixThaiEncoding(item.getTitle()));
                    fixed++;
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getArtist())) {
                    item.setArtist(ThaiEncodingUtils.fixThaiEncoding(item.getArtist()));
                    fixed++;
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getAlbum())) {
                    item.setAlbum(ThaiEncodingUtils.fixThaiEncoding(item.getAlbum()));
                    fixed++;
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getAlbumArtist())) {
                    item.setAlbumArtist(ThaiEncodingUtils.fixThaiEncoding(item.getAlbumArtist()));
                    fixed++;
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getGenre())) {
                    item.setGenre(ThaiEncodingUtils.fixThaiEncoding(item.getGenre()));
                    fixed++;
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getComposer())) {
                    item.setComposer(ThaiEncodingUtils.fixThaiEncoding(item.getComposer()));
                    fixed++;
                }
            }
            return fixed;
        }).thenAccept(fixed -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (fixed > 0) setDirty(true);
                redisplayTag();
                viewModel.bumpEditorRefresh();
                stopProgressBar();
                Toast.makeText(this, getResources().getQuantityString(R.plurals.toast_encoding_fixed_fields, fixed, fixed), Toast.LENGTH_SHORT).show();
            });
        }).exceptionally(throwable -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                redisplayTag();
                stopProgressBar();
            });
            return null;
        });
    }

    private void handleQuickFix(String actionId) {
        if ("thai_fix".equals(actionId)) {
            doFullCleanPipeline();
        } else if ("auto_tag".equals(actionId)) {
            doAutoTag();
        } else if ("spectrum".equals(actionId)) {
            doShowSpectrum();
        }
    }

    private void doPlaySong() {
        Track track = viewModel.displayTag.getValue();
        if (track == null && !getEditItems().isEmpty()) {
            track = getEditItems().get(0);
        }
        if (track == null || explainFollowedStream()) return;

        if (playbackService != null) {
            playbackService.playSong(track);
            showPlayingSnackbar(getString(R.string.snackbar_playing, track.getTitle()));
        } else {
            Toast.makeText(this, R.string.toast_playback_not_connected, Toast.LENGTH_SHORT).show();
        }
    }

    /** "Playing: title" with an action that opens Now Playing; the toast it replaces left no way there. */
    /** True, after saying so, while another controller is in charge and Play would be ignored. */
    private boolean explainFollowedStream() {
        apincer.music.core.playback.spi.PlaybackTarget followed = playbackService != null ? playbackService.getFollowedStream() : null;
        if (followed == null) return false;
        showPlayingSnackbar(getString(R.string.followed_stream_in_control, followed.getDisplayName()));
        return true;
    }

    private void showPlayingSnackbar(String message) {
        View anchor = findViewById(R.id.main_content);
        if (anchor == null) anchor = findViewById(android.R.id.content);
        com.google.android.material.snackbar.Snackbar
                .make(anchor, message, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction(R.string.action_open_player, v -> openPlayer())
                .show();
    }

    /**
     * Now Playing lives in MainActivity's Music Center, so song details closes on the way there.
     * This activity is singleInstance: starting MainActivity from it would open a second task,
     * so it opens Music Center on the existing MainActivity and finishes back to it.
     */
    private void openPlayer() {
        if (hasUnsavedEdits()) {
            confirmDiscard(this::goToPlayer);
        } else {
            goToPlayer();
        }
    }

    private void goToPlayer() {
        if (apincer.android.mmate.ui.navigation.MainNavigationInterop.isAttached()) {
            apincer.android.mmate.ui.compose.MainScaffoldState.openAudioHub(
                    apincer.android.mmate.ui.navigation.MusicCenterTab.NOW_PLAYING.ordinal());
        } else {
            startActivity(new Intent(this, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_OPEN_NOW_PLAYING, true));
        }
        finish();
    }

    private boolean isShownSongPlaying() {
        Track shown = viewModel.displayTag.getValue();
        Track playing = playbackService != null ? playbackService.getNowPlayingSong() : null;
        return shown != null && playing != null && shown.getId() == playing.getId()
                && lastPlaybackState != null
                && lastPlaybackState.currentState == apincer.music.core.playback.PlaybackState.State.PLAYING;
    }

    /** The play button shows an equalizer while the shown song plays, and then opens the player. */
    private void updatePlayButton() {
        View view = findViewById(R.id.btn_play_song);
        if (!(view instanceof MaterialButton)) return;
        MaterialButton button = (MaterialButton) view;
        boolean playing = isShownSongPlaying();
        button.setIconResource(playing ? R.drawable.rounded_equalizer_24 : R.drawable.ic_round_play_arrow_24);
        button.setContentDescription(getString(playing ? R.string.btn_open_player_cd : R.string.btn_play_song_cd));
    }

    private void closePlaybackStateSubscription() {
        if (playbackStateSubscription == null) return;
        try {
            playbackStateSubscription.close();
        } catch (Exception ignored) {
            // already closed
        }
        playbackStateSubscription = null;
    }

    private void doPlaySongNext() {
        Track track = viewModel.displayTag.getValue();
        if (track == null && !getEditItems().isEmpty()) {
            track = getEditItems().get(0);
        }
        if (track == null) return;

        if (playbackService != null && playbackService.getQueueManager() != null) {
            playbackService.getQueueManager().addPlayNext(track);
            Toast.makeText(this, getString(R.string.toast_playing_next_title, track.getTitle()), Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.toast_playback_not_connected, Toast.LENGTH_SHORT).show();
        }
    }

    private void doPlayTrack(Track track) {
        if (track == null || explainFollowedStream()) return;
        if (playbackService != null) {
            playbackService.playSong(track);
            showPlayingSnackbar(getString(R.string.snackbar_playing, track.getTitle()));
        } else {
            Toast.makeText(this, R.string.toast_playback_not_connected, Toast.LENGTH_SHORT).show();
        }
    }

    private void doPlayAllTracks(List<Track> tracks) {
        if (tracks == null || tracks.isEmpty() || explainFollowedStream()) return;
        if (playbackService != null) {
            if (playbackService.getQueueManager() != null) {
                playbackService.getQueueManager().playFrom(tracks, tracks.get(0));
            }
            playbackService.playSong(tracks.get(0));
            showPlayingSnackbar(getString(R.string.snackbar_playing_tracks, tracks.size()));
        } else {
            Toast.makeText(this, R.string.toast_playback_not_connected, Toast.LENGTH_SHORT).show();
        }
    }

    private void doQueueAllTracks(List<Track> tracks) {
        if (tracks == null || tracks.isEmpty()) return;
        if (playbackService != null && playbackService.getQueueManager() != null) {
            playbackService.getQueueManager().enqueuePlayingQueue(tracks);
            Toast.makeText(this, getResources().getQuantityString(R.plurals.toast_added_songs_to_queue, tracks.size(), tracks.size()), Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.toast_playback_not_connected, Toast.LENGTH_SHORT).show();
        }
    }

    private void doAddToQueue() {
        List<Track> items = getEditItems();
        if (items.isEmpty()) return;

        if (playbackService != null && playbackService.getQueueManager() != null) {
            playbackService.getQueueManager().enqueuePlayingQueue(items);
            for (Track t : items) {
                playbackService.getQueueManager().addPlayingQueue(t);
            }
            Toast.makeText(this, getResources().getQuantityString(R.plurals.toast_added_songs_to_queue, items.size(), items.size()), Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.toast_playback_not_connected, Toast.LENGTH_SHORT).show();
        }
    }

    private void doCleanTagNoise() {
        List<Track> items = getEditItems();
        if (items.isEmpty()) return;

        int cleaned = 0;
        Pattern junkPattern = Pattern.compile(
                "(?i)(\\[(flac|320k|320kbps|lossless|hq|hd|m4a|mp3|official|lyrics|video|explicit|remastered[^\\]]*)\\]|\\((official[^\\]\\)]*|lyrics?|video|audio|explicit|remastered[^\\)]*)\\)|https?://\\S+|www\\.\\S+)"
        );

        for (Track item : items) {
            boolean changed = false;
            if (!StringUtils.isEmpty(item.getTitle())) {
                String original = item.getTitle();
                String clean = junkPattern.matcher(original).replaceAll("").trim();
                clean = clean.replaceAll("\\s{2,}", " ").replaceAll("^[-–—\\s]+|[-–—\\s]+$", "");
                if (!clean.isEmpty() && !clean.equals(original)) {
                    item.setTitle(clean);
                    changed = true;
                }
            }
            if (!StringUtils.isEmpty(item.getArtist())) {
                String original = item.getArtist();
                String clean = junkPattern.matcher(original).replaceAll("").trim();
                clean = clean.replaceAll("\\s{2,}", " ").replaceAll("^[-–—\\s]+|[-–—\\s]+$", "");
                if (!clean.isEmpty() && !clean.equals(original)) {
                    item.setArtist(clean);
                    changed = true;
                }
            }
            if (changed) cleaned++;
        }

        redisplayTag();
        setDirty(true);
        Toast.makeText(this, getResources().getQuantityString(R.plurals.toast_cleaned_tag_noise, cleaned, cleaned), Toast.LENGTH_SHORT).show();
    }

    private void doFormatTitleCase() {
        List<Track> items = getEditItems();
        if (items.isEmpty()) return;

        int formatted = 0;
        for (Track item : items) {
            boolean changed = false;
            if (!StringUtils.isEmpty(item.getTitle())) {
                String titleCase = toTitleCase(item.getTitle());
                if (!titleCase.equals(item.getTitle())) {
                    item.setTitle(titleCase);
                    changed = true;
                }
            }
            if (!StringUtils.isEmpty(item.getArtist())) {
                String titleCase = toTitleCase(item.getArtist());
                if (!titleCase.equals(item.getArtist())) {
                    item.setArtist(titleCase);
                    changed = true;
                }
            }
            if (!StringUtils.isEmpty(item.getAlbum())) {
                String titleCase = toTitleCase(item.getAlbum());
                if (!titleCase.equals(item.getAlbum())) {
                    item.setAlbum(titleCase);
                    changed = true;
                }
            }
            if (changed) formatted++;
        }

        redisplayTag();
        setDirty(true);
        Toast.makeText(this, getResources().getQuantityString(R.plurals.toast_formatted_title_case, formatted, formatted), Toast.LENGTH_SHORT).show();
    }

    private String toTitleCase(String input) {
        if (input == null || input.isEmpty()) return input;
        StringBuilder sb = new StringBuilder();
        boolean capitalizeNext = true;
        for (char c : input.toCharArray()) {
            if (Character.isWhitespace(c) || c == '(' || c == '[' || c == '-' || c == '/' || c == '.') {
                capitalizeNext = true;
                sb.append(c);
            } else if (capitalizeNext) {
                sb.append(Character.toTitleCase(c));
                capitalizeNext = false;
            } else {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private void doSaveAndFinish(TagsEditorFragment fragment) {
        if (fragment != null) {
            Toast.makeText(this, R.string.toast_saving_and_closing, Toast.LENGTH_SHORT).show();
            fragment.doSaveMediaItem(() -> {
                // Called on completion — safe to finish now
                runOnUiThread(this::finish);
            });
        }
    }

    public void doSaveMediaItemsDirectly() {
        doSaveMediaItemsDirectly(null);
    }

    public void doSaveMediaItemsDirectly(@Nullable Runnable onComplete) {
        if (saveVisualState == SAVE_IN_PROGRESS) return;
        List<Track> items = new ArrayList<>(getEditItems());
        // Tag writes to more than one file are Pro (Save, Smart Clean, Tidy Tags and From File all save here)
        if (items.size() > 1
                && !apincer.android.mmate.pro.ProGate.check(this, apincer.android.mmate.pro.ProFeature.BATCH_TAGS)) return;
        if (items.isEmpty()) {
            if (onComplete != null) onComplete.run();
            return;
        }
        if (!ensureWriteAccess(items, () -> doSaveMediaItemsDirectly(onComplete))) return;

        // Always apply typed editorState edits on the main thread, regardless of active tab or rotation
        viewModel.applyEditorStateToDrafts(items);
        List<Track> itemsToSave = new ArrayList<>(items.size());
        for (Track item : items) itemsToSave.add(item.copy());

        setSaveInProgress(true);
        startProgressBar();
        int totalItems = itemsToSave.size();
        CompletableFuture.supplyAsync(() -> {
            int success = 0;
            List<String> failed = new ArrayList<>();
            try {
                viewModel.commitArtwork();
            } catch (Exception e) {
                Log.e(TAG, "doSaveMediaItemsDirectly commitArtwork error", e);
                for (Track t : itemsToSave) failed.add(new File(t.getPath()).getName());
                return new android.util.Pair<>(0, failed);
            }
            for (int i = 0; i < itemsToSave.size(); i++) {
                Track tag = itemsToSave.get(i);
                boolean status;
                try {
                    viewModel.applyArtworkToTrack(tag);
                    status = fileRepos != null && fileRepos.setMusicTag(tag);
                } catch (Exception e) {
                    status = false;
                    Log.e(TAG, "doSaveMediaItemsDirectly error for " + tag.getPath(), e);
                }
                if (status) success++; else failed.add(new File(tag.getPath()).getName());
                final int current = i + 1;
                runOnUiThread(() -> updateProgressBar(current + "/" + totalItems));
            }
            return new android.util.Pair<>(success, failed);
        }, MusicMateExecutors.getExecutorService()).whenComplete((result, exception) -> runOnUiThread(() -> {
            int successCount = result != null ? result.first : 0;
            List<String> failures = result != null ? result.second : new ArrayList<>();
            if (exception != null && failures.isEmpty()) {
                for (Track t : itemsToSave) failures.add(new File(t.getPath()).getName());
            }
            int failedCount = exception != null ? itemsToSave.size() : failures.size();
            boolean allSaved = viewModel.recordSaveResult(successCount, failedCount);
            if (successCount > 0) setSaved(true);
            setDirty(!allSaved);
            completeSaveFeedback(allSaved && successCount > 0);
            if (!isDestroyed()) {
                stopProgressBar();
                if (allSaved) {
                    redisplayTag();
                    Toast.makeText(this, getResources().getQuantityString(R.plurals.toast_saved_songs, successCount, successCount), Toast.LENGTH_SHORT).show();
                    if (onComplete != null) onComplete.run();
                } else {
                    new MaterialAlertDialogBuilder(this)
                            .setTitle("Some tags weren’t saved")
                            .setMessage("Saved " + successCount + " of " + totalItems + ". Your edits are retained.\n\n" + String.join("\n", failures))
                            .setPositiveButton("Retry", (d, w) -> doSaveMediaItemsDirectly(onComplete))
                            .setNegativeButton("Keep editing", null)
                            .show();
                }
            }
        }));
    }

    private void doSaveAndFinishDirectly() {
        Toast.makeText(this, R.string.toast_saving_and_closing, Toast.LENGTH_SHORT).show();
        doSaveMediaItemsDirectly(this::finish);
    }

    private void doFullCleanPipeline() {
        List<Track> items = getEditItems();
        if (items.isEmpty()) return;

        startProgressBar();
        CompletableFuture.supplyAsync(() -> {
            int noiseCleaned = 0;
            int titleCased = 0;
            int thaiFixed = 0;

            Pattern junkPattern = Pattern.compile(
                    "(?i)(\\[(flac|320k|320kbps|lossless|hq|hd|m4a|mp3|official|lyrics|video|explicit|remastered[^\\]]*)\\]|\\((official[^\\]\\)]*|lyrics?|video|audio|explicit|remastered[^\\)]*)\\)|https?://\\S+|www\\.\\S+)"
            );

            for (Track item : items) {
                // 1. Thai encoding repair
                if (ThaiEncodingUtils.isGarbledThai(item.getTitle())) {
                    item.setTitle(ThaiEncodingUtils.fixThaiEncoding(item.getTitle()));
                    thaiFixed++;
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getArtist())) {
                    item.setArtist(ThaiEncodingUtils.fixThaiEncoding(item.getArtist()));
                    thaiFixed++;
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getAlbum())) {
                    item.setAlbum(ThaiEncodingUtils.fixThaiEncoding(item.getAlbum()));
                }
                if (ThaiEncodingUtils.isGarbledThai(item.getGenre())) {
                    item.setGenre(ThaiEncodingUtils.fixThaiEncoding(item.getGenre()));
                }

                // 2. Junk tag noise cleaning
                if (!StringUtils.isEmpty(item.getTitle())) {
                    String original = item.getTitle();
                    String clean = junkPattern.matcher(original).replaceAll("").trim();
                    clean = clean.replaceAll("\\s{2,}", " ").replaceAll("^[-–—\\s]+|[-–—\\s]+$", "");
                    if (!clean.isEmpty() && !clean.equals(original)) {
                        item.setTitle(clean);
                        noiseCleaned++;
                    }
                }
                if (!StringUtils.isEmpty(item.getArtist())) {
                    String original = item.getArtist();
                    String clean = junkPattern.matcher(original).replaceAll("").trim();
                    clean = clean.replaceAll("\\s{2,}", " ").replaceAll("^[-–—\\s]+|[-–—\\s]+$", "");
                    if (!clean.isEmpty() && !clean.equals(original)) {
                        item.setArtist(clean);
                    }
                }

                // 3. Title case standardisation
                if (!StringUtils.isEmpty(item.getTitle())) {
                    item.setTitle(toTitleCase(item.getTitle()));
                    titleCased++;
                }
                if (!StringUtils.isEmpty(item.getArtist())) {
                    item.setArtist(toTitleCase(item.getArtist()));
                }
                if (!StringUtils.isEmpty(item.getAlbum())) {
                    item.setAlbum(toTitleCase(item.getAlbum()));
                }
            }
            return getResources().getQuantityString(R.plurals.toast_full_clean_applied, items.size(), items.size());
        }).thenAccept(msg -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                setDirty(true);
                redisplayTag();
                viewModel.bumpEditorRefresh();
                stopProgressBar();
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            });
        }).exceptionally(ex -> {
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                stopProgressBar();
                Toast.makeText(this, getString(R.string.toast_clean_failed, ex.getMessage()), Toast.LENGTH_SHORT).show();
            });
            return null;
        });
    }

    public void doExtractEmbedCoverart() {
        List<Track> items = new ArrayList<>(getEditItems());
        if (items.isEmpty()) return;
        if (items.size() > 1
                && !apincer.android.mmate.pro.ProGate.check(this, apincer.android.mmate.pro.ProFeature.BATCH_TAGS)) return;
        if (!ensureWriteAccess(items, this::doExtractEmbedCoverart)) return;
        boolean replacesCover = false;
        for (Track tag : items) {
            File parent = new File(tag.getPath()).getParentFile();
            if (parent != null && new File(parent, "Cover.jpg").exists()) { replacesCover = true; break; }
        }
        if (!replacesCover) {
            runExtractEmbedCoverart(items);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Replace folder cover?")
                .setMessage("Cover.jpg already exists. It will be replaced only where the file has embedded art.")
                .setPositiveButton("Replace", (dialog, which) -> runExtractEmbedCoverart(items))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void runExtractEmbedCoverart(List<Track> items) {
        startProgressBar();
        CompletableFuture.supplyAsync(() -> {
            int extracted = 0;
            for (Track tag : items) {
                File pathFile = new File(tag.getPath()).getParentFile();
                if (pathFile != null && FFMpegHelper.extractCoverArt(tag.getPath(), new File(pathFile, "Cover.jpg"), null)) {
                    extracted++;
                }
            }
            return extracted;
        }).thenAccept(extracted -> runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            stopProgressBar();
            viewModel.bumpTechnicalRefresh();
            Track current = viewModel.displayTag.getValue();
            if (current != null) loadImages(current);
            String message = extracted == 0 ? getString(R.string.toast_no_embedded_cover_art)
                    : extracted == items.size() ? getString(R.string.toast_cover_art_extracted)
                    : getResources().getQuantityString(R.plurals.toast_cover_art_extracted_some, items.size(), extracted, items.size());
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        })).exceptionally(ex -> {
            runOnUiThread(this::stopProgressBar);
            return null;
        });
    }

    public void doRemoveEmbedCoverart() {
        List<Track> items = new ArrayList<>(getEditItems());
        if (items.isEmpty()) return;
        if (items.size() > 1
                && !apincer.android.mmate.pro.ProGate.check(this, apincer.android.mmate.pro.ProFeature.BATCH_TAGS)) return;
        if (!ensureWriteAccess(items, this::doRemoveEmbedCoverart)) return;
        showDestructiveDialog(new MaterialAlertDialogBuilder(this, com.google.android.material.R.style.ThemeOverlay_Material3_MaterialAlertDialog)
                .setTitle("Remove embedded cover art?")
                .setMessage(items.size() == 1
                        ? "The picture stored inside this file will be permanently removed."
                        : "The pictures stored inside " + items.size() + " files will be permanently removed.")
                .setPositiveButton("Remove", (d, which) -> runRemoveEmbedCoverart(items))
                .setNegativeButton("Cancel", null));
    }

    private void runRemoveEmbedCoverart(List<Track> items) {
        startProgressBar();
        CompletableFuture.supplyAsync(() -> {
            int removed = 0;
            for (Track tag : items) {
                if (FFMpegHelper.removeCoverArt(getApplicationContext(), tag)) {
                    removed++;
                    if (fileRepos != null) {
                        fileRepos.scanMusicFile(new File(tag.getPath()), false);
                    }
                }
            }
            return removed;
        }).thenAccept(removed -> runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            redisplayTag();
            viewModel.bumpTechnicalRefresh();
            stopProgressBar();
            String message = removed == items.size() ? getString(R.string.toast_cover_art_removed)
                    : getResources().getQuantityString(R.plurals.toast_cover_art_removed_some, items.size(), removed, items.size());
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        })).exceptionally(ex -> {
            runOnUiThread(this::stopProgressBar);
            return null;
        });
    }

    private void doShowCoverArtActions() {
        String[] options = new String[]{
                getString(R.string.menu_search_cover_art),
                getString(R.string.menu_pick_cover_art),
                getString(R.string.menu_extract_coverart),
                getString(R.string.menu_remove_coverart)
        };

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cd_album_art)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        doSearchAndMatchTags();
                    } else if (which == 1) {
                        try {
                            coverArtPickerLauncher.launch(new androidx.activity.result.PickVisualMediaRequest.Builder()
                                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                    .build());
                        } catch (Exception e) {
                            Toast.makeText(this, R.string.toast_photo_picker_failed, Toast.LENGTH_SHORT).show();
                        }
                    } else if (which == 2) {
                        doExtractEmbedCoverart();
                    } else if (which == 3) {
                        doRemoveEmbedCoverart();
                    }
                })
                .show();
    }

    private void applySelectedCoverArt(android.net.Uri uri) {
        // One Cover.jpg per folder of the tracks being edited, so every saved track gets the cover
        java.util.LinkedHashSet<File> folders = new java.util.LinkedHashSet<>();
        for (Track tag : getEditItems()) {
            File parent = tag.getPath() != null ? new File(tag.getPath()).getParentFile() : null;
            if (parent != null) folders.add(parent);
        }
        if (folders.isEmpty()) return;
        List<File> targets = new ArrayList<>();
        for (File folder : folders) targets.add(new File(folder, "Cover.jpg"));
        if (targets.size() == 1) {
            stageSelectedCoverArt(uri, targets);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Use this cover for " + targets.size() + " folders?")
                .setMessage("The selected tracks are in " + targets.size()
                        + " folders. On Save, Cover.jpg is replaced in each of them.")
                .setPositiveButton("Use for all", (dialog, which) -> stageSelectedCoverArt(uri, targets))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void stageSelectedCoverArt(android.net.Uri uri, List<File> targets) {
        startProgressBar();
        CompletableFuture.runAsync(() -> {
            try {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("Cannot open selected image");
                    viewModel.stageArtwork(getCacheDir(), targets, in);
                }
            } catch (Exception e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }).thenAccept(v -> {
            runOnUiThread(() -> {
                setDirty(true);
                redisplayTag();
                Track current = viewModel.displayTag.getValue();
                if (current != null) {
                    loadImages(current);
                }
                stopProgressBar();
                Toast.makeText(this, R.string.toast_cover_art_selected, Toast.LENGTH_SHORT).show();
            });
        }).exceptionally(ex -> {
            runOnUiThread(() -> {
                stopProgressBar();
                Toast.makeText(this, R.string.toast_cover_art_load_failed, Toast.LENGTH_LONG).show();
            });
            return null;
        });
    }

    static void adaptVerificationLayout(View content) {
        if (content.getResources().getConfiguration().fontScale < 1.3f) return;
        android.widget.LinearLayout details = content.findViewById(R.id.verification_details);
        details.setOrientation(android.widget.LinearLayout.VERTICAL);
        details.setWeightSum(0);
        content.findViewById(R.id.verification_separator).setVisibility(GONE);
        for (int id : new int[]{R.id.verification_format, R.id.verification_analytics}) {
            View section = content.findViewById(id);
            section.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        View analytics = content.findViewById(R.id.verification_analytics);
        analytics.setPadding(0, (int) (12 * content.getResources().getDisplayMetrics().density), 0, 0);
    }

    private static String formatVerificationLevel(double value) {
        if (value == Double.NEGATIVE_INFINITY) return "−∞"; // Digital silence.
        if (!Double.isFinite(value)) return "—";
        return String.format(Locale.ENGLISH, "%.1f", value).replace('-', '−');
    }

    @SuppressLint("SetTextI18n")
    private void doShowSpectrum() {
        if (getEditItems().isEmpty()) return;

        Track track = getEditItems().get(0);
        View cview = getLayoutInflater().inflate(R.layout.view_action_spectrum, null);
        adaptVerificationLayout(cview);

        TextView formatLabel = cview.findViewById(R.id.format_labels);
        TextView formatText = cview.findViewById(R.id.format_values);
        TextView analyticsLabel = cview.findViewById(R.id.analytics_labels);
        TextView analyticsText = cview.findViewById(R.id.analytics_values);
        TextView peakValue = cview.findViewById(R.id.sampled_peak_value);
        TextView rmsValue = cview.findViewById(R.id.sampled_rms_value);
        TextView filenameText = cview.findViewById(R.id.filename);
        TextView qualityScore = cview.findViewById(R.id.quality_score);
        ImageView spectrumView = cview.findViewById(R.id.spectrum_view);
        ProgressBar spinner = cview.findViewById(R.id.analysis_progress_spinner); // From the new XML

        filenameText.setText(FileUtils.getFileName(track.getPath())+"."+FileUtils.getExtension(track.getPath()));
        TextBuilder formatSpan = new TextBuilder(getApplicationContext());
        TextBuilder analyticsSpan = new TextBuilder(getApplicationContext());

        // format
        final int textSize = 11;
        int labelColor = Color.GRAY;
        int valueColor = Color.WHITE;

        formatSpan.append("FORMAT\n", labelColor, textSize, true);
        formatSpan.append("  Type:\n", labelColor, textSize, true);
        formatSpan.append("  Sample Rate:\n", labelColor, textSize, true);
        formatSpan.append("  Bit Depth:\n", labelColor, textSize, true);
        formatSpan.append("  Size:\n", labelColor, textSize, true);
        formatLabel.setText(formatSpan.build());

        formatSpan = new TextBuilder(getApplicationContext());
        formatSpan.append("\n");

        String textValue = StringUtils.trimToEmpty(track.getFileType()).toUpperCase(Locale.US);
        formatSpan.append(textValue+"\n", valueColor, textSize, false);

        textValue = formatAudioSampleRate(track.getAudioSampleRate(), true);
        formatSpan.append(textValue+"\n", valueColor, textSize, false);

        textValue = formatAudioBitsDepth(track.getAudioBitsDepth());
        formatSpan.append(textValue+"\n", valueColor, textSize, false);

        textValue = formatStorageSize(track.getFileSize());
        formatSpan.append(textValue+"\n", valueColor, textSize, false);

        formatText.setText(formatSpan.build());

        // analytics
        //Signal Analytics, Nyquist, Dynamic Range, Peak Amplitude, RMS Level
        analyticsSpan.append("ANALYTICS\n", labelColor, textSize, true);
        analyticsSpan.append("  Nyquist:\n", labelColor, textSize, true);
        analyticsSpan.append("  Cutoff:\n", labelColor, textSize, true);
        analyticsSpan.append("  Range:", labelColor, textSize, true);
        analyticsLabel.setText(analyticsSpan.build());

        qualityScore.setText(R.string.analyzing);

        // Free: the verdict. Pro: the spectrogram and the analytics behind it.
        final boolean fullReport = apincer.android.mmate.pro.Pro.isPro(this);
        if (!fullReport) {
            spectrumView.setVisibility(GONE);
            cview.findViewById(R.id.sampled_levels).setVisibility(GONE);
            analyticsLabel.setText(getString(R.string.pro_report_locked));
        }

        if (spinner != null) spinner.setVisibility(VISIBLE);
        // Without the spectrogram, the verdict is the only result to wait for
        final boolean[] completedNext = {!fullReport};

        AudioAuthenticityAnalyzer.analyze(
                track.getPath(),
                (int) track.getAudioSampleRate(),
                track.getAudioBitsDepth(),
                new AudioAuthenticityAnalyzer.Callback() {

                    @Override
                    public void onResult(AudioAnalysisResult r) {

                        runOnUiThread(() -> {
                            // The spectrum cannot see high-bitrate lossy encoding; the format says it outright
                            String result = apincer.music.core.utils.TagUtils.isLossy(track)
                                    ? "Lossy format (" + track.getAudioEncoding().toUpperCase(Locale.ROOT) + ")"
                                    : r.verdict;

                            // Apply the formatted spannable text
                            qualityScore.setText(VerdictFormatter.format(getApplicationContext(), result));

                            if (!fullReport) {
                                if (spinner != null) spinner.setVisibility(GONE);
                                return;
                            }

                            TextBuilder analyticsSpan = new TextBuilder(getApplicationContext());
                            analyticsSpan.append("\n");

                            String textValue = formatAudioSampleRate(track.getAudioSampleRate() /2, true);
                            analyticsSpan.append(textValue+"\n", valueColor, textSize, false);

                            textValue = r.kind == null ? "-" : Double.isNaN(r.cutoffHz) ? "None found" : formatAudioSampleRate((long) r.cutoffHz, true);
                            analyticsSpan.append(textValue+"\n", valueColor, textSize, false);

                            // The track's DR measurement, the same number as its DR badge
                            String dr = apincer.music.core.utils.TagUtils.getDynamicRangeScore(track);
                            textValue = dr == null || dr.isEmpty() ? "-" : "DR" + dr;
                            analyticsSpan.append(textValue+"\n", valueColor, textSize, false);

                            peakValue.setText(formatVerificationLevel(r.peak));
                            rmsValue.setText(formatVerificationLevel(r.rms));

                            analyticsText.setText(analyticsSpan.build());

                            if(completedNext[0]) {
                                if (spinner != null) spinner.setVisibility(GONE);
                            }
                            completedNext[0] = true;
                        });
                    }

                    @Override
                    public void onError(String error) {
                        Log.e("AudioAnalysis", error);
                        runOnUiThread(() -> {
                            qualityScore.setText(VerdictFormatter.format(getApplicationContext(), "Could not analyze this file"));
                            if (spinner != null) spinner.setVisibility(GONE);
                        });
                    }
                });

        if (fullReport) SpectrogramGenerator.generate(getApplicationContext(), track.getPath(), track.getAudioEncoding (), track.getAudioBitsDepth(), (int) track.getAudioSampleRate(),
                new SpectrogramGenerator.Callback() {

                    @Override
                    public void onSuccess(String outputPath) {

                        Log.d("AudioAnalysis", "Spectrogram saved: " + outputPath);

                        runOnUiThread(() -> {
                            ImageRequest imageRequest = new ImageRequest.Builder(getApplicationContext())
                                    .data(new File(outputPath))
                                    .size(Size.ORIGINAL)
                                    // Disables the memory cache (prevents showing the previous track's image)
                                    .memoryCachePolicy(CachePolicy.DISABLED)
                                    // Disables the disk cache (forces a fresh read from your FFmpeg output)
                                    .diskCachePolicy(CachePolicy.DISABLED)
                                    // Highly recommended for spectrograms to ensure sharp detail
                                    .precision(Precision.EXACT)
                                    .target(new ImageViewTarget(spectrumView))
                                    .build();
                            SingletonImageLoader.get(getApplicationContext()).enqueue(imageRequest);
                            if(completedNext[0]) {
                                if (spinner != null) spinner.setVisibility(GONE);
                            }
                            completedNext[0] = true;
                        });
                    }

                    @Override
                    public void onError(String error) {

                        Log.e("AudioAnalysis", error);

                    }
                });

        // Dialog Setup
        AlertDialog alert = new MaterialAlertDialogBuilder(this, R.style.AlertDialogTheme)
                .setView(cview)
                .setCancelable(true)
                .create();

        // Use Window flags for a true edge-to-edge transparent blur look
        if (alert.getWindow() != null) {
            alert.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            alert.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        }

        View btnClose = cview.findViewById(R.id.btn_close);
        View btnOK = cview.findViewById(R.id.button_ok);
        if (btnClose != null) {
            btnClose.setOnClickListener(v -> alert.dismiss());
        }
        if (btnOK instanceof com.google.android.material.button.MaterialButton okButton && !fullReport) {
            okButton.setText(R.string.pro_buy);
            okButton.setOnClickListener(v -> {
                alert.dismiss();
                apincer.android.mmate.pro.ProGate.show(this, apincer.android.mmate.pro.ProFeature.QUALITY_REPORT);
            });
        } else if (btnOK != null) {
            btnOK.setOnClickListener(v -> alert.dismiss());
        }
        alert.show();
        // After alert.show(), add these lines:
        if (alert.getWindow() != null) {
            // This allows the window to dim the background
            alert.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

            // Set how dark the dim should be (0.0 to 1.0)
            WindowManager.LayoutParams lp = alert.getWindow().getAttributes();
            lp.dimAmount = 0.75f; // 75% dim for high contrast
            alert.getWindow().setAttributes(lp);
        }
    }

    @SuppressLint("CheckResult")
    private void observeViewModel() {

        viewModel.displayTag.observe(this, musicTag -> {
            // This is your new 'displayTag'
            updateTitlePanel(musicTag); // Pass the new displayTag to the update method
            updatePlayButton();
            // Update cover art using Coil based on this new displayTag
            loadImages(musicTag);
            updateViewPagers(musicTag);
            dismissProgressDialog();
        });

      //  viewModel.drMeasurementStatus.observe(this, this::handleOperationStatus);
    }

    private void updateViewPagers(Track musicTag) {
        if (activeFragment instanceof TagsEditorFragment) {
            ((TagsEditorFragment) activeFragment).initEditorInputs();
        } else if (activeFragment instanceof TagsTechnicalFragment) {
            // ((TagsTechnicalFragment) activeFragment).displayTechnicalInfo(musicTag); // Re-renders automatically in Compose
        }
    }

    @SuppressLint("CheckResult")
    protected void updateTitlePanel(Track currentDisplayTag) {
        if (currentDisplayTag == null) {
            if (titleView != null) titleView.setText("");
            if (collapsedBar != null) collapsedBar.setTitle("");
            return;
        }

        String title = trim(currentDisplayTag.getTitle(), " - ");
        String displayTitle = title.isEmpty() ? "Unknown Title" : title;
        if (titleView != null) {
            titleView.setText(displayTitle);
        }
        if (collapsedBar != null) collapsedBar.setTitle(displayTitle);

        // load coverArt & blur background
        loadImages(currentDisplayTag);

        if (tagsHeaderBadges != null) {
            DialogInterop.setTagsHeaderBadges(
                    tagsHeaderBadges,
                    currentDisplayTag,
                    getEditItems().size(),
                    viewModel,
                    this::doPlayTrack,
                    this::doPlayAllTracks,
                    this::doQueueAllTracks,
                    this::doBackToMainActivity,
                    this::handleQuickFix
            );
        }
    }

    private void dismissProgressDialog() {
        if (progressDialog != null && progressDialog.isShowing()) {
            progressDialog.dismiss();
        }
        progressDialog = null; // Allow it to be recreated
    }

    private void doBackToMainActivity(String filterType, String filterText) {

        Intent resultIntent = new Intent();
        resultIntent.putExtra(Constants.KEY_FILTER_TYPE, filterType);
        resultIntent.putExtra(Constants.KEY_FILTER_KEYWORD, trimToEmpty(filterText));

        // Set the result to RESULT_OK and pass the intent containing the data
        setResult(AppCompatActivity.RESULT_OK, resultIntent);
        resultAlreadySet = true;

        finish();
    }

    private void applyGlassyColor(int color) {
        int alphaColor = ColorUtils.setAlphaComponent(color, 64); // ~25% opacity
        if (appBarLayout != null && appBarLayout.getBackground() != null) {
            appBarLayout.getBackground().setTint(alphaColor);
            appBarLayout.getBackground().setTintMode(PorterDuff.Mode.SRC_ATOP);
        }
        View bottomNav = findViewById(R.id.bottom_navigation_container);
        if (bottomNav != null && bottomNav.getBackground() != null) {
            bottomNav.getBackground().setTint(alphaColor);
            bottomNav.getBackground().setTintMode(PorterDuff.Mode.SRC_ATOP);
        }
    }

    private void loadImages(Track displayTag) {
        if(displayTag ==null) return;

        // Load all images in parallel
        ImageLoader imageLoader = SingletonImageLoader.get(getApplicationContext());

        // Cover art with higher priority
        ImageRequest coverRequest = CoverartFetcher.builder(getApplicationContext(), displayTag)
                .size(Size.ORIGINAL)
                .data(viewModel.getPendingArtworkFile() != null ? viewModel.getPendingArtworkFile() : displayTag)
                .target(new Target() {
                    @Override
                    public void onStart(@Nullable Image placeholder) {}

                    @Override
                    public void onSuccess(@NonNull Image image) {
                        if (image instanceof BitmapImage) {
                            Bitmap bitmap = ((BitmapImage) image).getBitmap();
                            coverArtView.setImageBitmap(bitmap);

                            // Apply to full screen background with heavy blur
                            if (mBlurBackground != null) {
                                mBlurBackground.setImageBitmap(bitmap);
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    mBlurBackground.setRenderEffect(
                                            RenderEffect.createBlurEffect(100f, 100f, Shader.TileMode.CLAMP)
                                    );
                                }
                            }

                            Bitmap paletteBitmap = BitmapHelper.ensureSoftwareBitmap(bitmap);
                            if (paletteBitmap != null && !paletteBitmap.isRecycled()) {
                                Palette.from(paletteBitmap).generate(palette -> {
                                    if (palette != null) {
                                        int color = palette.getVibrantColor(palette.getMutedColor(Color.DKGRAY));
                                        applyGlassyColor(color);
                                    }
                                });
                            }
                        }
                    }

                    @Override
                    public void onError(@Nullable Image errorDrawable) {}
                })
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
               // .error(imageRequest -> CoverartFetcher.getDefaultCover(getApplicationContext()))
                .build();

        // Enqueue all requests
        imageLoader.enqueue(coverRequest);
    }

    public int getStatusBarHeight() {
        int result = 0;
        @SuppressLint({"DiscouragedApi", "InternalInsetResource"}) int resourceId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resourceId > 0) {
            result = getResources().getDimensionPixelSize(resourceId);
        }
        return result;
    }

    public void doDeleteMediaItems() {
        List<Track> editItems = getEditItems();
        if (editItems.isEmpty()) return;

        String text = editItems.size() > 1
                ? getString(R.string.remove_track_confirm_multiple)
                : getString(R.string.remove_track_confirm_single);

        final BottomSheetDialog bottomSheetDialog = new BottomSheetDialog(this); // Or pass 'context'
        View sheetView = LayoutInflater.from(this).inflate(R.layout.view_action_trash_bottom_sheet_dialog, null);
        bottomSheetDialog.setContentView(sheetView);

        View btnClose = sheetView.findViewById(R.id.btn_close_trash_sheet);
        Button moveToTrashButton = sheetView.findViewById(R.id.button_move_to_trash);
        Button btnCancel = sheetView.findViewById(R.id.button_cancel_trash);
        TextView title = sheetView.findViewById(R.id.bottom_sheet_title);

        title.setText(text);
        if (btnClose != null) {
            btnClose.setOnClickListener(v -> bottomSheetDialog.dismiss());
        }
        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> bottomSheetDialog.dismiss());
        }

        moveToTrashButton.setOnClickListener(v -> {
            startProgressBar();
            List<Track> targets = new ArrayList<>(getEditItems());
            List<String> failed = java.util.Collections.synchronizedList(new ArrayList<>());
            operationTask.deleteFiles(getApplicationContext(), targets, new FileOperationTask.ProgressCallback() {
                @Override
                public void onProgress(Track tag, int progress, String status) {
                    Log.d(TAG, "Removing: " + tag.getSimpleName() + " -> " + status);
                    if (FileOperationTask.isFailureStatus(status)) failed.add(new File(tag.getPath()).getName());
                    runOnUiThread(() -> updateProgressBar(status));
                }

                @Override
                public void onComplete() {
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        stopProgressBar();
                        boolean anyDeleted = failed.size() < targets.size();
                        if (anyDeleted) setSaved(true);
                        if (failed.isEmpty()) {
                            finish(); // back to prev activity
                            return;
                        }
                        new MaterialAlertDialogBuilder(TagsActivity.this)
                                .setTitle("Some tracks weren’t removed")
                                .setMessage(failed.size() + " of " + targets.size() + " files failed:\n" + String.join("\n", failed))
                                .setPositiveButton(android.R.string.ok, (d, w) -> { if (anyDeleted) finish(); })
                                .setCancelable(false)
                                .show();
                    });
                }
            });
            bottomSheetDialog.dismiss();
        });

        bottomSheetDialog.show();
    }

    private boolean hasUnsavedEdits() {
        if (isDirty || viewModel.getDraftsDirty() || viewModel.getEditorState().isAnyModified()) return true;
        // Check the editor fragment regardless of the active tab, so edits made before switching to Tech Info count.
        for (Fragment f : getSupportFragmentManager().getFragments()) {
            if (f instanceof TagsEditorFragment && f.isAdded()) {
                return ((TagsEditorFragment) f).isModified();
            }
        }
        return false;
    }

    /**
     * Organize builds the destination path from the tags and persists them, so unsaved edits
     * must be written to the files first; otherwise the DB and files can diverge.
     */
    private void doMoveMediaItemsAfterSave() {
        if (!apincer.android.mmate.pro.ProGate.check(this, apincer.android.mmate.pro.ProFeature.ORGANIZE)) return;
        if (!hasUnsavedEdits()) {
            doMoveMediaItems();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Save changes first?")
                .setMessage("Organize uses the current tags to choose folders. Save your edits before moving the files.")
                .setPositiveButton("Save & Organize", (dialog, which) -> doSaveMediaItemsDirectly(this::doMoveMediaItems))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Play build: the Music folder grant Organize needs; Organize continues once it covers Music. */
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> organizeGrantLauncher =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), result -> {
                if (MusicFolderAccess.grantedPath(result) == null) return;
                if (MusicFolderAccess.hasOrganizeAccess(this)) {
                    doMoveMediaItems();
                } else {
                    android.widget.Toast.makeText(this, getString(R.string.directories_grant_mismatch,
                            apincer.android.mmate.ui.compose.MusicFoldersDialogKt.readableFolderPath(
                                    MusicFolderAccess.organizeRoot(this))), android.widget.Toast.LENGTH_LONG).show();
                }
            });

    private @Nullable Runnable pendingFolderGrantAction;
    private @Nullable String pendingFolderGrantTarget;
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> folderGrantLauncher =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), result -> {
                String granted = MusicFolderAccess.grantedPath(result);
                Runnable retry = pendingFolderGrantAction;
                String target = pendingFolderGrantTarget;
                pendingFolderGrantAction = null;
                pendingFolderGrantTarget = null;
                if (granted == null) return;
                if (target != null && !MusicFolderAccess.covers(granted, target)) {
                    Toast.makeText(this, getString(R.string.directories_grant_mismatch,
                            apincer.android.mmate.ui.compose.MusicFoldersDialogKt.readableFolderPath(target)), Toast.LENGTH_LONG).show();
                    return;
                }
                if (retry != null) retry.run();
            });

    private boolean ensureWriteAccess(List<Track> items, Runnable retry) {
        List<String> paths = new ArrayList<>(items.size());
        for (Track t : items) if (t != null && t.getPath() != null) paths.add(t.getPath());
        String missing = MusicFolderAccess.firstUnwritableFolder(this, paths);
        if (missing == null) return true;
        pendingFolderGrantTarget = missing;
        pendingFolderGrantAction = retry;
        MusicFolderAccess.askForFolderAccess(this, missing, folderGrantLauncher);
        return false;
    }

    public void doMoveMediaItems() {
        if (!apincer.android.mmate.pro.ProGate.check(this, apincer.android.mmate.pro.ProFeature.ORGANIZE)) return;
        if (!MusicFolderAccess.hasOrganizeAccess(this)) {
            MusicFolderAccess.askForOrganizeAccess(this, organizeGrantLauncher);
            return;
        }
        if (!ensureWriteAccess(getEditItems(), this::doMoveMediaItems)) return;
        startProgressBar();

        List<Track> items = new ArrayList<>(getEditItems());
        List<Track> succeeded = java.util.Collections.synchronizedList(new ArrayList<>());
        List<String> failed = java.util.Collections.synchronizedList(new ArrayList<>());
        operationTask.moveFiles(getApplicationContext(), items, new FileOperationTask.ProgressCallback() {
            @Override
            public void onProgress(Track tag, int progress, String status) {
                if ("Done".equals(status)) {
                    succeeded.add(tag);
                } else if (FileOperationTask.isFailureStatus(status)) {
                    failed.add(new File(tag.getPath()).getName());
                }
                runOnUiThread(() -> updateProgressBar(status + ": " + tag.getSimpleName()));
            }

            @Override
            public void onComplete() {
                if (succeeded.isEmpty()) {
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        stopProgressBar();
                        new MaterialAlertDialogBuilder(TagsActivity.this, R.style.AlertDialogTheme)
                                .setTitle("Some files weren’t moved")
                                .setMessage(failed.size() + " of " + items.size() + " files failed:\n" + String.join("\n", failed))
                                .setPositiveButton(android.R.string.ok, null)
                                .show();
                    });
                    return;
                }
                operationTask.measureDR(getApplicationContext(), succeeded, new FileOperationTask.ProgressCallback() {
                    @Override
                    public void onProgress(Track tag, int progress, String status) {
                        Log.d(TAG, "Mastering analysis: " + tag.getSimpleName() + " -> " + status);
                        runOnUiThread(() -> updateProgressBar(status + ": " + tag.getSimpleName()));
                    }

                    @Override
                    public void onComplete() {
                        // Called on a worker thread; setSaved touches views
                        runOnUiThread(() -> {
                            if (isDestroyed()) return;
                            stopProgressBar();
                            setSaved(true);
                            viewModel.reloadPersistedTags();
                            if (!failed.isEmpty()) {
                                new MaterialAlertDialogBuilder(TagsActivity.this, R.style.AlertDialogTheme)
                                        .setTitle("Some files weren’t moved")
                                        .setMessage(failed.size() + " of " + items.size() + " files failed:\n" + String.join("\n", failed))
                                        .setPositiveButton(android.R.string.ok, null)
                                        .show();
                            }
                        });
                    }
                });
            }
        });
    }

    public TagsViewModel getViewModel() {
        return viewModel;
    }

    public List<Track> getEditItems() {
        List<Track> items = viewModel != null ? viewModel.editItems.getValue() : null;
        return items != null ? items : java.util.Collections.emptyList();
    }

    public Track getDisplayTag() {
        return viewModel.displayTag.getValue();
    }

    public void refreshDisplayTag() {
        runOnUiThread(() -> viewModel.refreshDisplayTag());
    }

    public void redisplayTag() {
        viewModel.redisplayTag(getEditItems());
    }

    public void rebuildDisplayTag(List<Track> items) {
        viewModel.redisplayTag(items);
    }

    private class BackPressedCallback extends OnBackPressedCallback {
        public BackPressedCallback(boolean enabled) {
            super(enabled);
        }

        @Override
        public void handleOnBackPressed() {
            // lose focus all dropdown
            View currentFocus = getCurrentFocus();
            if (currentFocus != null) {
                // Clear focus from the EditText
                currentFocus.clearFocus();
            }

            // From the editor, back returns to the preview. Only text edits can be reset in
            // place; other pending drafts (e.g. a cover change) keep the old close-and-discard.
            boolean editing = !previewState;
            if (hasUnsavedEdits()) {
                boolean resetInPlace = editing && !isDirty && !viewModel.getDraftsDirty();
                confirmDiscard(resetInPlace ? TagsActivity.this::discardEditorEditsAndShowPreview : TagsActivity.this::finish);
            } else if (editing) {
                showPreview();
            } else {
                finish();
            }
        }
    }

    private void confirmDiscard(Runnable onDiscard) {
        showDestructiveDialog(new MaterialAlertDialogBuilder(this, com.google.android.material.R.style.ThemeOverlay_Material3_MaterialAlertDialog)
                .setTitle("Discard changes?")
                .setMessage("You have unsaved edits. Discard them?")
                .setPositiveButton("Discard", (d, which) -> onDiscard.run())
                .setNegativeButton("Cancel", null));
    }

    /** Opaque dock-coloured panel, light Cancel and red destructive button. */
    private void showDestructiveDialog(MaterialAlertDialogBuilder builder) {
        android.graphics.drawable.GradientDrawable panel = new android.graphics.drawable.GradientDrawable();
        panel.setColor(DOCK_GRAPHITE);
        panel.setCornerRadius(dpToPx(this, 28));
        panel.setStroke((int) dpToPx(this, 1), 0x26FFFFFF);
        androidx.appcompat.app.AlertDialog dialog = builder.setBackground(panel).show();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTextColor(DESTRUCTIVE_RED);
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setTextColor(DOCK_ON_GRAPHITE);
    }

    private void discardEditorEditsAndShowPreview() {
        for (androidx.fragment.app.Fragment f : getSupportFragmentManager().getFragments()) {
            if (f instanceof TagsEditorFragment editor && f.isAdded()) {
                editor.populateEditorInputs(getEditItems());
            }
        }
        showPreview();
    }

    private void showPreview() {
        previewState = true;
        setupActionButtons(0);
        appBarLayout.setExpanded(true, true);
        viewModel.refreshDisplayTag();
    }

    private void updatePreviewCoverSize() {
        if (coverArtView == null) return;
        View viewport = findViewById(R.id.preview_scroll);
        android.widget.FrameLayout.LayoutParams params =
                (android.widget.FrameLayout.LayoutParams) coverArtView.getLayoutParams();
        int width = ViewGroup.LayoutParams.MATCH_PARENT;
        int topMargin = 0;
        if (currentEditMode == 0) {
            int availableWidth = viewport.getWidth() - viewport.getPaddingLeft() - viewport.getPaddingRight();
            int availableHeight = viewport.getHeight() - viewport.getPaddingTop() - viewport.getPaddingBottom();
            if (availableWidth <= 0 || availableHeight <= 0) return;
            int preferred = Math.max((int) dpToPx(this, 180),
                    Math.min((int) dpToPx(this, 280), Math.round(availableHeight * 0.38f)));
            width = Math.min(preferred, Math.max(1, availableWidth - (int) dpToPx(this, 32)));
            topMargin = (int) dpToPx(this, 16);
        }
        if (params.width != width || params.topMargin != topMargin) {
            params.width = width;
            params.topMargin = topMargin;
            coverArtView.setLayoutParams(params);
        }
    }

    private ValueAnimator headerHeightAnimator;

    private void animateHeaderHeight(CollapsingToolbarLayout header, int targetHeight) {
        ViewGroup.LayoutParams lp = header.getLayoutParams();
        if (lp.height == targetHeight) return;
        if (headerHeightAnimator != null) headerHeightAnimator.cancel();
        int startHeight = lp.height > 0 ? lp.height : targetHeight;
        headerHeightAnimator = ValueAnimator.ofInt(startHeight, targetHeight);
        headerHeightAnimator.setDuration(220);
        headerHeightAnimator.setInterpolator(new DecelerateInterpolator());
        headerHeightAnimator.addUpdateListener(animation -> {
            lp.height = (int) animation.getAnimatedValue();
            header.setLayoutParams(lp);
        });
        headerHeightAnimator.start();
    }

    class OffSetChangeListener implements AppBarLayout.OnOffsetChangedListener {
        double prevScrollOffset = -1;
        // Hysteresis thresholds: enter edit after most of the header has scrolled away,
        // return to preview once the header is less than half expanded again. This
        // prevents the tab pill from riding down into the fixed bottom dock mid-drag.
        private static final double ENTER_EDIT_RATIO = 0.72;
        private static final double EXIT_EDIT_RATIO = 0.40;

        @Override
        public void onOffsetChanged(AppBarLayout appBarLayout, int verticalOffset) {
            if (appBarLayout.getVisibility() != VISIBLE) return;
            double vScrollOffset = Math.abs(verticalOffset);
            // Only continue if there's an actual change
            if(vScrollOffset == prevScrollOffset) return;
            int totalRange = appBarLayout.getTotalScrollRange();
            if (totalRange <= 0) return;
            double scrollRatio = (double) vScrollOffset / totalRange;
            boolean expanding = prevScrollOffset >= 0 && vScrollOffset < prevScrollOffset;
            prevScrollOffset = vScrollOffset;

            // Scale cover art
            double scale = (1 - (scrollRatio * 0.2));
            coverArtView.setScaleX((float) scale);
            coverArtView.setScaleY((float) scale);

            // Collapsed bar fades in over the last 30% so the back control never goes missing
            float barAlpha = (float) Math.max(0, Math.min(1, (scrollRatio - 0.7) / 0.3));
            collapsedBar.setAlpha(barAlpha);
            collapsedBar.setVisibility(barAlpha > 0f ? VISIBLE : View.INVISIBLE);

            // Mode transitions with hysteresis (previously only at exact extremes, which
            // left an intermediate band where tabs could sit under the action dock).
            if (previewState && scrollRatio >= ENTER_EDIT_RATIO) {
                previewState = false;
                setupActionButtons(1);
                viewModel.refreshDisplayTag();
            } else if (!previewState && expanding && scrollRatio <= EXIT_EDIT_RATIO) {
                previewState = true;
                setupActionButtons(0);
                viewModel.refreshDisplayTag();
            }
        }
    }

    public void setSaved(boolean saved) {
        this.isSaved = saved;
        if (saved) {
            this.isDirty = false;
        }
        updateSaveButtonStates();
    }

    @Override
    public void finish() {
        if (isSaved && !resultAlreadySet) {
            setResult(AppCompatActivity.RESULT_OK);
        }
        super.finish();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            // Handle the back button click with proper confirmation if dirty
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * Starts the progress bar with animation
     */
    public void startProgressBar() {
        runOnUiThread(() -> {
            try {
                if (progressDialog != null) {
                    progressDialog.dismiss();
                }

                AlertDialog.Builder dialogBuilder = new AlertDialog.Builder(this, R.style.AlertDialogTheme);
                View v = getLayoutInflater().inflate(R.layout.animated_progress_dialog_layout, null);

                dialogBuilder.setView(v);
                dialogBuilder.setCancelable(true);
                progressDialog = dialogBuilder.create();
                progressDialog.setCanceledOnTouchOutside(true);

                Window window = progressDialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    window.setWindowAnimations(R.style.DialogAnimation);

                    // Add these lines to dim the background
                    WindowManager.LayoutParams layoutParams = window.getAttributes();
                    layoutParams.dimAmount = 0.8f; // Adjust this value between 0.0f (no dim) and 1.0f (fully black)
                    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                    window.setAttributes(layoutParams);
                }

                // Show the dialog with animation
                progressDialog.show();
            } catch (Exception ex) {
                Log.e(TAG, "startProgressBar", ex);
            }
        });
    }

    /**
     * Updates the progress bar label text with throttling to prevent UI overload.
     * @param label Text to display in the progress bar dialog
     */
    public void updateProgressBar(final String label) {
        long now = System.currentTimeMillis();
        long lastUpdate = lastProgressUpdate.get();
        long PROGRESS_UPDATE_THROTTLE_MS = 100;
        if (now - lastUpdate < PROGRESS_UPDATE_THROTTLE_MS) {
            return;
        }
        if (!lastProgressUpdate.compareAndSet(lastUpdate, now)) {
            return;
        }
        runOnUiThread(() -> {
            if (progressDialog != null && progressDialog.isShowing()) {
                View dialogView = progressDialog.getWindow() != null
                        ? progressDialog.getWindow().getDecorView() : null;
                if (dialogView != null) {
                    TextView labelView = dialogView.findViewById(R.id.progress_label);
                    if (labelView != null) {
                        labelView.setText(label);
                    }
                }
            }
        });
    }

    /**
     * Stops the progress bar with exit animation
     */
    public void stopProgressBar() {
        if(progressDialog != null) {
            runOnUiThread(() -> {
                try {
                        progressDialog.dismiss();
                        progressDialog = null;
                } catch (Exception ignored) {}
            });
        }
    }
}
