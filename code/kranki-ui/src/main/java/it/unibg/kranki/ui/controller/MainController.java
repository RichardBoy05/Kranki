package it.unibg.kranki.ui.controller;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.DailyStudySummary;
import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.dto.GamificationSummary;
import it.unibg.kranki.core.dto.MilestoneProgress;
import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.exception.KrankiException;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.observer.WorkspaceEvent;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceObserver;
import it.unibg.kranki.core.service.AuthService;
import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.core.service.StudyService;
import it.unibg.kranki.core.service.SyncService;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.core.types.SyncStatus;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.FormatHelper;
import it.unibg.kranki.ui.helper.I18nManager;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import it.unibg.kranki.ui.navigation.Screen;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;
import javafx.util.Pair;

/**
 * Controller for the main workspace view hosting top actions, gamification
 * summary, and the deck list.
 *
 * <p>
 * Requirements: REQ-01, REQ-02, REQ-04, REQ-06, REQ-14, REQ-16, REQ-19, REQ-20,
 * REQ-21, REQ-22, REQ-23.
 * </p>
 */
public class MainController implements WorkspaceObserver {

    private static final Logger LOG = LogManager.getLogger(MainController.class);

    private static final String ADD_ICON_PATH = "M7.2 2.5h1.6v4.7h4.7v1.6H8.8v4.7H7.2V8.8H2.5V7.2h4.7V2.5z";
    private static final String BROWSER_ICON_PATH = "M2 2.5h12v2.2H2zM2 7h2.2v2H2zm3.5 0h8.5v2H5.5zM2 11.5h2.2v2H2zm3.5 0h8.5v2H5.5z";
    private static final String SETTINGS_ICON_PATH = "M9.4 1.3a1.4 1.4 0 0 0-2.8 0l-.2 1.2a5.2 5.2 0 0 0-1.4.6L4 2.3a1.4 1.4 0 0 0-2 2l.8 1a5.2 5.2 0 0 0-.6 1.4l-1.2.2a1.4 1.4 0 0 0 0 2.8l1.2.2c.1.5.3 1 .6 1.4l-.8 1a1.4 1.4 0 0 0 2 2l1-.8c.4.3.9.5 1.4.6l.2 1.2a1.4 1.4 0 0 0 2.8 0l.2-1.2c.5-.1 1-.3 1.4-.6l1 .8a1.4 1.4 0 0 0 2-2l-.8-1c.3-.4.5-.9.6-1.4l1.2-.2a1.4 1.4 0 0 0 0-2.8l-1.2-.2a5.2 5.2 0 0 0-.6-1.4l.8-1a1.4 1.4 0 0 0-2-2l-1 .8a5.2 5.2 0 0 0-1.4-.6l-.2-1.2zM8 10.5a2.5 2.5 0 1 1 0-5 2.5 2.5 0 0 1 0 5z";
    private static final String MORE_ICON_PATH = "M8 2.2a1.3 1.3 0 1 1 0 2.6 1.3 1.3 0 0 1 0-2.6zM8 6.7a1.3 1.3 0 1 1 0 2.6 1.3 1.3 0 0 1 0-2.6zM8 11.2a1.3 1.3 0 1 1 0 2.6 1.3 1.3 0 0 1 0-2.6z";
    private static final String CHECKMARK_ICON_PATH = "M2.2 6.3L4.9 9 9.8 3.2l-1.1-1-3.8 4.4-1.6-1.6z";

    private static final String VOLUME_MILESTONE_IMAGE_FORMAT = "/images/milestone_volume_%d.png";
    private static final String STREAK_MILESTONE_IMAGE_FORMAT = "/images/milestone_streak_%d.png";
    private static final String DECK_KRANKI_PATTERN = "*.kranki";
    private static final String DECK_JSON_PATTERN = "*.json";
    private static final double DECK_COL_NEW_WIDTH = 68.0;
    private static final double DECK_COL_DUE_WIDTH = 76.0;
    private static final double DECK_COL_TOTAL_WIDTH = 68.0;
    private static final double DECK_COL_ACTIONS_WIDTH = 144.0;
    private static final int EXAM_SOON_DAYS = 7;

    private static final Comparator<DeckSummary> DECK_DISPLAY_ORDER = Comparator.comparing(DeckSummary::archived)
            .thenComparing(DeckSummary::name, String.CASE_INSENSITIVE_ORDER);

    private final AuthService authService;
    private final WorkspaceService workspaceService;
    private final DeckService deckService;
    private final StudyService studyService;
    private final SyncService syncService;
    private final Navigator navigator;
    private final I18nManager i18nManager;
    private boolean workspaceBusy;

    @FXML
    private ResourceBundle resources;

    @FXML
    private Parent root;

    @FXML
    private VBox mainContent;

    @FXML
    private Button browserNavButton;

    @FXML
    private Button statsNavButton;

    @FXML
    private Button syncButton;

    @FXML
    private SVGPath syncIcon;

    @FXML
    private ProgressIndicator syncSpinner;

    @FXML
    private Button settingsButton;

    @FXML
    private Button logoutButton;

    @FXML
    private StackPane streakBadgeContainer;

    @FXML
    private VBox streakCard;

    @FXML
    private SVGPath streakFlameOuter;

    @FXML
    private SVGPath streakFlameInner;

    @FXML
    private Label streakCountLabel;

    @FXML
    private Label streakStatusPill;

    @FXML
    private Label bestStreakLabel;

    @FXML
    private StackPane volumeBadgeContainer;

    @FXML
    private ImageView volumeMilestoneImage;

    @FXML
    private SVGPath volumeMilestoneFallback;

    @FXML
    private Label volumeMilestoneNameLabel;

    @FXML
    private ProgressBar volumeMilestoneProgress;

    @FXML
    private Label volumeMilestoneNextLabel;

    @FXML
    private StackPane streakMilestoneBadgeContainer;

    @FXML
    private ImageView streakMilestoneImage;

    @FXML
    private SVGPath streakMilestoneFallback;

    @FXML
    private Label streakMilestoneNameLabel;

    @FXML
    private ProgressBar streakMilestoneProgress;

    @FXML
    private Label streakMilestoneNextLabel;

    @FXML
    private Label decksOverviewLabel;

    @FXML
    private CheckBox showArchivedCheckBox;

    @FXML
    private Button importDeckButton;

    @FXML
    private Button createDeckButton;

    @FXML
    private VBox deckListBox;

    @FXML
    private VBox emptyStateBox;

    @FXML
    private Label emptyStateTitleLabel;

    @FXML
    private Label emptyStateSubtitleLabel;

    @FXML
    private VBox syncBusyOverlay;

    @FXML
    private Label userEmailLabel;

    @FXML
    private Button aboutButton;

    MainController(AuthService authService, WorkspaceService workspaceService, DeckService deckService,
            StudyService studyService, SyncService syncService, Navigator navigator, I18nManager i18nManager) {
        this.authService = Objects.requireNonNull(authService, "Auth service must not be null");
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.deckService = Objects.requireNonNull(deckService, "Deck service must not be null");
        this.studyService = Objects.requireNonNull(studyService, "Study service must not be null");
        this.syncService = Objects.requireNonNull(syncService, "Sync service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
        this.i18nManager = Objects.requireNonNull(i18nManager, "I18n manager must not be null");
    }

    @FXML
    private void initialize() {
        AnimationHelper.playEntrance(root, mainContent);
        AnimationHelper.attachFlameHover(streakCard, streakFlameOuter, streakFlameInner);
        registerObserverLifecycle();
        bindStaticActions();
        setupTooltips();
        setupShortcuts();
        userEmailLabel.setText(authService.getCurrentUserEmail().orElse(""));
        setWorkspaceBusy(false);
        refreshWorkspaceData();
    }

    @Override
    public void onWorkspaceChanged(WorkspaceEvent event) {
        Objects.requireNonNull(event, "Workspace event must not be null");
        Platform.runLater(() -> handleWorkspaceEvent(event));
    }

    /**
     * Handles a workspace mutation event on the JavaFX Application Thread,
     * reloading active views when global preferences changed the active language.
     *
     * @param event received workspace change event
     */
    private void handleWorkspaceEvent(WorkspaceEvent event) {
        if (root.getScene() == null || !authService.isAuthenticated()) {
            return;
        }
        if (event.type() == WorkspaceEventType.PREFERENCES_CHANGED && syncLanguageWithPreferences()) {
            return;
        }
        refreshWorkspaceData();
    }

    /**
     * Aligns {@link I18nManager} with the persisted workspace language and reloads
     * active views when the language changed.
     * 
     * <p>
     * Requirements: REQ-20.
     * </p>
     *
     * @return {@code true} if the language changed and active views were reloaded,
     *         {@code false} otherwise
     */
    private boolean syncLanguageWithPreferences() {
        AppLanguage savedLanguage = workspaceService.getPreferences().language();
        if (savedLanguage == i18nManager.getCurrentLanguage()) {
            return false;
        }
        LOG.info("Language changed from {} to {}; reloading active view", i18nManager.getCurrentLanguage(),
                savedLanguage);
        i18nManager.setLanguage(savedLanguage);
        navigator.reloadCurrentView();
        return true;
    }

    /**
     * Subscribes this controller to workspace updates while its root node is
     * attached to a JavaFX {@link javafx.scene.Scene}, automatically unsubscribing
     * when detached.
     */
    private void registerObserverLifecycle() {
        if (root.getScene() != null) {
            workspaceService.addObserver(this);
        }
        root.sceneProperty().addListener((_, _, newScene) -> {
            if (newScene != null) {
                workspaceService.addObserver(this);
            } else {
                workspaceService.removeObserver(this);
            }
        });
    }

    /**
     * Connects header, toolbar, filter toggle, and footer controls to their
     * presentation handlers.
     */
    private void bindStaticActions() {
        browserNavButton.setOnAction(_ -> navigator.goTo(Screen.BROWSER));
        statsNavButton.setOnAction(_ -> navigator.goTo(Screen.STATS));
        syncButton.setOnAction(_ -> handleSync());
        settingsButton.setOnAction(_ -> navigator.openModal(Screen.SETTINGS));
        logoutButton.setOnAction(_ -> handleLogout());
        importDeckButton.setOnAction(_ -> handleImportDeck());
        createDeckButton.setOnAction(_ -> handleCreateDeck());
        aboutButton.setOnAction(_ -> DialogHelper.showAbout(root, resources));
        showArchivedCheckBox.selectedProperty().addListener((_, _, _) -> refreshDeckList());
    }

    /**
     * Attaches localized tooltips with platform-native shortcut hints to
     * shortcut-enabled workspace buttons.
     */
    private void setupTooltips() {
        browserNavButton.setTooltip(new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("main.nav.browser.tooltip"), ShortcutRegistry.MAIN_OPEN_BROWSER)));
        statsNavButton.setTooltip(new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("main.nav.stats.tooltip"), ShortcutRegistry.MAIN_OPEN_STATS)));
        syncButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(resources.getString("main.action.sync.tooltip"),
                ShortcutRegistry.MAIN_SYNC)));
        settingsButton.setTooltip(new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("main.action.settings.tooltip"), ShortcutRegistry.MAIN_SETTINGS)));
        importDeckButton.setTooltip(new Tooltip(ShortcutRegistry.MAIN_IMPORT_DECK.getDisplayText()));
        createDeckButton.setTooltip(new Tooltip(ShortcutRegistry.MAIN_NEW_DECK.getDisplayText()));
    }

    /**
     * Registers workspace-scoped keyboard shortcuts guarded against concurrent
     * background network tasks.
     * 
     * <p>
     * Requirements: REQ-23.
     * </p>
     * 
     */
    private void setupShortcuts() {
        ShortcutRegistry.register(root,
                Map.of(ShortcutRegistry.MAIN_NEW_DECK, () -> runWhenIdle(this::handleCreateDeck),
                        ShortcutRegistry.MAIN_IMPORT_DECK, () -> runWhenIdle(this::handleImportDeck),
                        ShortcutRegistry.MAIN_OPEN_BROWSER, () -> runWhenIdle(() -> navigator.goTo(Screen.BROWSER)),
                        ShortcutRegistry.MAIN_OPEN_STATS, () -> runWhenIdle(() -> navigator.goTo(Screen.STATS)),
                        ShortcutRegistry.MAIN_SYNC, () -> runWhenIdle(this::handleSync), ShortcutRegistry.MAIN_SETTINGS,
                        () -> runWhenIdle(() -> navigator.openModal(Screen.SETTINGS))));
    }

    /**
     * Executes a shortcut action only when no blocking background synchronization
     * or publication task is active.
     *
     * @param action action to execute
     */
    private void runWhenIdle(Runnable action) {
        if (!workspaceBusy) {
            action.run();
        }
    }

    /**
     * Pulls fresh decks, gamification metrics, and sync status from core services
     * to update all workspace widgets.
     */
    private void refreshWorkspaceData() {
        int remainingDueToday = refreshDeckList();
        refreshGamification(remainingDueToday);
        refreshSyncStatus();
    }

    /**
     * Reloads deck summaries from {@link DeckService}, sorts them for display,
     * rebuilds deck rows, updates the workspace overview subtitle including today's
     * study progress, and returns remaining due review cards across active decks.
     *
     * @return total due cards remaining today across non-archived decks
     */
    private int refreshDeckList() {
        boolean showArchived = showArchivedCheckBox.isSelected();
        List<DeckSummary> sortedDecks = deckService.getDecks(showArchived).stream().sorted(DECK_DISPLAY_ORDER).toList();

        deckListBox.getChildren().clear();
        int activeDecks = 0;
        int readyToday = 0;
        int remainingDueToday = 0;

        for (DeckSummary deck : sortedDecks) {
            deckListBox.getChildren().add(createDeckRow(deck));
            if (!deck.archived()) {
                activeDecks++;
                readyToday += deck.newCount() + deck.dueCount();
                remainingDueToday += deck.dueCount();
            }
        }

        String todaySegment = formatTodayStudySegment(studyService.getDailyStudySummary());
        decksOverviewLabel.setText(formatPattern("main.decks.overview", activeDecks, readyToday, todaySegment));
        updateEmptyState(sortedDecks.isEmpty(), showArchived);
        return remainingDueToday;
    }

    /**
     * Updates the daily streak card and both milestone progression cards from
     * {@link StudyService}.
     * 
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @param remainingDueToday total due review cards left across active decks
     */
    private void refreshGamification(int remainingDueToday) {
        GamificationSummary summary = studyService.getGamificationSummary();
        updateStreakCard(summary.currentStreak(), summary.bestStreak(), summary.completedToday(), remainingDueToday);
        updateMilestoneTrack(volumeBadgeContainer, volumeMilestoneImage, volumeMilestoneFallback,
                volumeMilestoneNameLabel, volumeMilestoneProgress, volumeMilestoneNextLabel,
                VOLUME_MILESTONE_IMAGE_FORMAT, summary.volumeMilestone(), "main.gamification.milestone.volume_title",
                "main.gamification.progress.reviews");
        updateMilestoneTrack(streakMilestoneBadgeContainer, streakMilestoneImage, streakMilestoneFallback,
                streakMilestoneNameLabel, streakMilestoneProgress, streakMilestoneNextLabel,
                STREAK_MILESTONE_IMAGE_FORMAT, summary.streakMilestone(), "main.gamification.milestone.streak_title",
                "main.gamification.progress.streak");
    }

    /**
     * Formats today's studied flashcard count, active study duration, and average
     * active time per card for the main decks overview subtitle.
     * 
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @param dailyStudy today's study activity snapshot
     * @return formatted localized summary segment
     */
    private String formatTodayStudySegment(DailyStudySummary dailyStudy) {
        String durationText = FormatHelper.formatStudyDuration(dailyStudy.studyTimeTodayMillis());
        String baseSummary = dailyStudy.reviewedToday() == 1 ? formatPattern("main.today_summary.one", durationText)
                : formatPattern("main.today_summary.many", dailyStudy.reviewedToday(), durationText);
        if (dailyStudy.reviewedToday() <= 0) {
            return baseSummary;
        }
        String avgDuration = FormatHelper.formatAverageCardDuration(dailyStudy.studyTimeTodayMillis(),
                dailyStudy.reviewedToday(), resources.getLocale());
        return baseSummary + " " + formatPattern("main.today_summary.per_card", avgDuration);
    }

    /**
     * Updates the daily streak card text, visual flame state, and status pill.
     *
     * @param currentStreak     consecutive qualified days
     * @param bestStreak        all-time streak record
     * @param completedToday    {@code true} if today's goal is already met
     * @param remainingDueToday total remaining due cards across active decks
     */
    private void updateStreakCard(int currentStreak, int bestStreak, boolean completedToday, int remainingDueToday) {
        streakCountLabel.setText(formatPattern("main.gamification.streak.days", currentStreak));
        bestStreakLabel.setText(formatPattern("main.gamification.streak.best", bestStreak));

        streakBadgeContainer.getStyleClass().removeAll("streak-badge-active", "streak-badge-waiting");
        streakBadgeContainer.getStyleClass().add(completedToday ? "streak-badge-active" : "streak-badge-waiting");

        streakStatusPill.getStyleClass().removeAll("status-pill-done", "status-pill-pending", "status-pill-idle");
        if (completedToday) {
            streakStatusPill.setText(resources.getString("main.gamification.streak.done"));
            streakStatusPill.getStyleClass().add("status-pill-done");
        } else if (remainingDueToday > 0) {
            streakStatusPill.setText(formatPattern("main.gamification.streak.due_remaining", remainingDueToday));
            streakStatusPill.getStyleClass().add("status-pill-pending");
        } else {
            streakStatusPill.setText(resources.getString("main.gamification.streak.study_one"));
            streakStatusPill.getStyleClass().add("status-pill-idle");
        }
    }

    /**
     * Updates a milestone card with localized titles, progress bar, and custom tier
     * artwork when present on the classpath, falling back to the vector shield
     * otherwise.
     *
     * @param badgeContainer  badge wrapper receiving tier styling
     * @param imageView       target image view for custom PNG artwork
     * @param fallbackIcon    fallback vector shield displayed when PNG is absent
     * @param titleLabel      label showing current milestone name
     * @param progressBar     progress bar toward next milestone
     * @param nextLabel       label showing numeric progress toward next milestone
     * @param imageFormat     classpath format string expecting tier index
     * @param milestone       milestone progression snapshot
     * @param titlePatternKey i18n pattern key formatting unlocked target title
     * @param progressKey     i18n pattern key formatting progress text
     */
    private void updateMilestoneTrack(StackPane badgeContainer, ImageView imageView, SVGPath fallbackIcon,
            Label titleLabel, ProgressBar progressBar, Label nextLabel, String imageFormat, MilestoneProgress milestone,
            String titlePatternKey, String progressKey) {
        String title = milestone.tier() == 0 ? resources.getString("main.gamification.milestone.none")
                : formatPattern(titlePatternKey, milestone.unlockedTarget());
        titleLabel.setText(title);

        boolean maxReached = milestone.tier() > 0 && milestone.nextTarget() <= milestone.unlockedTarget();
        if (maxReached) {
            progressBar.setProgress(1.0);
            nextLabel.setText(formatPattern("main.gamification.progress.max", milestone.currentValue()));
        } else {
            double ratio = milestone.nextTarget() > 0
                    ? Math.clamp((double) milestone.currentValue() / milestone.nextTarget(), 0.0, 1.0)
                    : 0.0;
            progressBar.setProgress(ratio);
            nextLabel.setText(formatPattern(progressKey, milestone.currentValue(), milestone.nextTarget()));
        }

        int clampedTier = Math.clamp(milestone.tier(), 1, 5);
        badgeContainer.getStyleClass().removeIf(style -> style.startsWith("milestone-tier-"));
        badgeContainer.getStyleClass().remove("milestone-badge-custom");

        Image customImage = loadMilestoneImage(imageFormat.formatted(milestone.tier()));
        if (customImage != null) {
            imageView.setImage(customImage);
            imageView.setVisible(true);
            imageView.setManaged(true);
            fallbackIcon.setVisible(false);
            fallbackIcon.setManaged(false);
            badgeContainer.getStyleClass().add("milestone-badge-custom");
        } else {
            imageView.setImage(null);
            imageView.setVisible(false);
            imageView.setManaged(false);
            fallbackIcon.setVisible(true);
            fallbackIcon.setManaged(true);
            badgeContainer.getStyleClass().add("milestone-tier-" + clampedTier);
        }
    }

    /**
     * Attempts to load a custom milestone PNG icon from the classpath without
     * failing if custom artwork is absent.
     *
     * @param resourcePath classpath-relative image resource path
     * @return loaded {@link Image}, or {@code null} if missing or invalid
     */
    private Image loadMilestoneImage(String resourcePath) {
        try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                LOG.debug("Custom milestone image '{}' not found, using vector fallback", resourcePath);
                return null;
            }
            Image image = new Image(stream);
            if (image.isError()) {
                LOG.warn("Failed to decode milestone image '{}'", resourcePath, image.getException());
                return null;
            }
            return image;
        } catch (IOException e) {
            LOG.warn("Unable to read milestone image '{}'", resourcePath, e);
            return null;
        }
    }

    /**
     * Applies the semantic CSS class matching the current {@link SyncStatus} to the
     * header sync button.
     */
    private void refreshSyncStatus() {
        String stateClass = switch (syncService.getSyncStatus()) {
        case SYNCED -> "sync-synced";
        case PENDING_CHANGES -> "sync-pending";
        case CONFLICT -> "sync-conflict";
        };
        syncButton.getStyleClass().removeAll("sync-synced", "sync-pending", "sync-conflict");
        syncButton.getStyleClass().add(stateClass);
    }

    /**
     * Updates visibility and contextual copy of the empty-state panel inside the
     * deck list card.
     *
     * @param empty        {@code true} when no deck rows are displayed
     * @param showArchived current state of the show-archived toggle
     */
    private void updateEmptyState(boolean empty, boolean showArchived) {
        emptyStateBox.setManaged(empty);
        if (!empty) {
            emptyStateBox.setVisible(false);
            return;
        }
        boolean hiddenArchivedExist = !showArchived && !deckService.getDecks(true).isEmpty();
        String titleKey = hiddenArchivedExist ? "main.decks.empty.archived_title" : "main.decks.empty.title";
        String subtitleKey = hiddenArchivedExist ? "main.decks.empty.archived_subtitle" : "main.decks.empty.subtitle";
        emptyStateTitleLabel.setText(resources.getString(titleKey));
        emptyStateSubtitleLabel.setText(resources.getString(subtitleKey));
        AnimationHelper.showWithFade(emptyStateBox);
    }

    /**
     * Toggles the busy indicator and disables mutating or navigational controls
     * while an asynchronous remote task is running.
     *
     * @param busy {@code true} while a background network task is active
     */
    private void setWorkspaceBusy(boolean busy) {
        this.workspaceBusy = busy;
        syncButton.setDisable(busy);
        syncIcon.setVisible(!busy);
        syncIcon.setManaged(!busy);
        syncSpinner.setVisible(busy);
        syncSpinner.setManaged(busy);

        browserNavButton.setDisable(busy);
        statsNavButton.setDisable(busy);
        settingsButton.setDisable(busy);
        logoutButton.setDisable(busy);
        showArchivedCheckBox.setDisable(busy);
        importDeckButton.setDisable(busy);
        createDeckButton.setDisable(busy);
        deckListBox.setDisable(busy);

        syncBusyOverlay.setManaged(busy);
        if (busy) {
            AnimationHelper.showWithFade(syncBusyOverlay);
        } else {
            syncBusyOverlay.setVisible(false);
        }
    }

    /**
     * Prompts for confirmation (warning when local changes are pending) and signs
     * out to the login view.
     * 
     * <p>
     * Requirements: REQ-01.
     * </p>
     * 
     */
    private void handleLogout() {
        String messageKey = syncService.getSyncStatus() != SyncStatus.SYNCED ? "main.dialog.logout.pending_message"
                : "main.dialog.logout.message";
        if (!DialogHelper.confirm(root, resources, "main.dialog.logout.title", messageKey)) {
            return;
        }
        authService.logout();
        navigator.goTo(Screen.LOGIN);
    }

    /**
     * Prompts for a new deck name and optional Exam Mode deadline, then delegates
     * deck creation to {@link DeckService}.
     * 
     * <p>
     * Requirements: REQ-06, REQ-14.
     * </p>
     * 
     */
    private void handleCreateDeck() {
        Optional<Pair<String, LocalDate>> input = DialogHelper.promptNewDeck(root, resources,
                deckService.getCurrentLogicalDate());
        if (input.isEmpty()) {
            return;
        }
        Pair<String, LocalDate> data = input.get();
        try {
            deckService.createDeck(data.getKey(), data.getValue());
        } catch (ValidationException | StorageException e) {
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Opens a file chooser and imports the selected deck archive via
     * {@link DeckService}.
     * 
     * <p>
     * Requirements: REQ-04.
     * </p>
     * 
     */
    private void handleImportDeck() {
        Optional<Path> sourceFile = DialogHelper.chooseOpenFile(root, resources, "main.dialog.import.title",
                "main.dialog.import.filter", DECK_KRANKI_PATTERN, DECK_JSON_PATTERN);
        if (sourceFile.isEmpty()) {
            return;
        }
        try {
            deckService.importDeck(sourceFile.get());
        } catch (ImportExportException | ValidationException | StorageException e) {
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Starts a study session for the selected deck and navigates to the study view.
     *
     * <p>
     * Requirements: REQ-16.
     * </p>
     *
     * @param deckId target deck identifier
     */
    private void handleStartStudy(String deckId) {
        try {
            studyService.startSession(deckId);
            navigator.goTo(Screen.STUDY_SESSION);
        } catch (ValidationException e) {
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Prompts for a new deck name and renames the given deck via
     * {@link DeckService}.
     * 
     * <p>
     * Requirements: REQ-06.
     * </p>
     *
     * @param deck deck to rename
     */
    private void handleRenameDeck(DeckSummary deck) {
        Optional<String> updatedName = DialogHelper.promptText(root, resources, "main.dialog.rename_deck.title",
                "main.dialog.rename_deck.prompt", deck.name());
        if (updatedName.isEmpty() || updatedName.get().trim().equals(deck.name())) {
            return;
        }
        try {
            deckService.renameDeck(deck.id(), updatedName.get());
        } catch (ValidationException | StorageException e) {
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Prompts for a save location and exports the given deck via
     * {@link DeckService}.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
     *
     * @param deck deck to export
     */
    private void handleExportDeck(DeckSummary deck) {
        String suggestedName = sanitizeFileName(deck.name()) + ".kranki";
        Optional<Path> targetFile = DialogHelper.chooseSaveFile(root, resources, "main.dialog.export.title",
                suggestedName, "main.dialog.export.filter", DECK_KRANKI_PATTERN, DECK_JSON_PATTERN);
        if (targetFile.isEmpty()) {
            return;
        }
        try {
            deckService.exportDeck(deck.id(), targetFile.get());
            DialogHelper.showInfo(root, resources, "main.dialog.export.success_title",
                    "main.dialog.export.success_message", deck.name());
        } catch (ImportExportException | ValidationException | StorageException e) {
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Archives an active deck or restores an archived deck via {@link DeckService}.
     *
     * <p>
     * Requirements: REQ-19.
     * </p>
     *
     * @param deck target deck
     */
    private void handleToggleArchive(DeckSummary deck) {
        try {
            deckService.setDeckArchived(deck.id(), !deck.archived());
        } catch (ValidationException | StorageException e) {
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Confirms irreversible deletion and removes the deck via {@link DeckService}.
     *
     * <p>
     * Requirements: REQ-06.
     * </p>
     *
     * @param deck deck to delete
     */
    private void handleDeleteDeck(DeckSummary deck) {
        if (!DialogHelper.confirm(root, resources, "main.dialog.delete_deck.title", "main.dialog.delete_deck.message",
                deck.name())) {
            return;
        }
        try {
            deckService.deleteDeck(deck.id());
        } catch (ValidationException | StorageException e) {
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Initiates remote synchronization in a background task, or immediately opens
     * conflict resolution when unresolved conflicts already exist.
     * 
     * <p>
     * Requirements: REQ-02.
     * </p>
     * 
     */
    private void handleSync() {
        if (syncService.getSyncStatus() == SyncStatus.CONFLICT) {
            LOG.error("Unexpected request for conflict dialog which is not implemented yet!");
            return;
        }

        setWorkspaceBusy(true);
        Task<SyncStatus> syncTask = new Task<>() {
            @Override
            protected SyncStatus call() {
                try {
                    return syncService.synchronize();
                } catch (SyncException | AuthException | StorageException e) {
                    Platform.runLater(() -> handleRemoteTaskError(e));
                    return null;
                }
            }
        };
        syncTask.setOnSucceeded(_ -> {
            setWorkspaceBusy(false);
            if (syncTask.getValue() == SyncStatus.CONFLICT) {
                LOG.error("Unexpected request for conflict dialog which is not implemented yet!");
            }
        });
        syncTask.setOnFailed(_ -> handleUnexpectedTaskFailure("workspace synchronization", syncTask.getException()));
        startDaemonTask(syncTask, "kranki-sync-worker");
    }

    /**
     * Presents a recoverable remote/domain error and logs out when the session has
     * expired.
     *
     * @param exception typed error raised during a background task
     */
    private void handleRemoteTaskError(KrankiException exception) {
        setWorkspaceBusy(false);

        LOG.warn("Remote task failed [{}]: {}", exception.getErrorCode(), exception.getMessage(), exception);
        DialogHelper.showError(root, resources, exception);

        if (exception.getErrorCode() == ErrorCode.AUTH_SESSION_EXPIRED) {
            authService.logout();
            navigator.goTo(Screen.LOGIN);
        }
    }

    /**
     * Logs an unexpected background task failure, unlocks the UI, and displays a
     * generic error alert.
     *
     * @param operation descriptive operation label for logs
     * @param cause     unexpected failure cause
     */
    private void handleUnexpectedTaskFailure(String operation, Throwable cause) {
        LOG.error("Unexpected failure during {}", operation, cause);
        setWorkspaceBusy(false);
        DialogHelper.showUnexpectedError(root, resources);
    }

    /**
     * Executes a JavaFX {@link Task} on a dedicated daemon thread.
     *
     * @param task       task to run
     * @param threadName diagnostic thread name
     */
    private void startDaemonTask(Task<?> task, String threadName) {
        Thread worker = new Thread(task, threadName);
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Creates a single responsive deck row matching the header column widths.
     *
     * @param deck deck projection to render
     * @return configured row container
     */
    private HBox createDeckRow(DeckSummary deck) {
        HBox row = new HBox(12.0);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(10.0, 8.0, 10.0, 8.0));
        row.getStyleClass().add("deck-row");
        if (deck.archived()) {
            row.getStyleClass().add("deck-row-archived");
        }

        Label nameLabel = new Label(deck.name());
        nameLabel.getStyleClass().add("deck-name");
        nameLabel.setTextOverrun(OverrunStyle.ELLIPSIS);

        HBox studyTrigger = new HBox(10.0);
        studyTrigger.setAlignment(Pos.CENTER_LEFT);
        studyTrigger.setMinWidth(180.0);
        studyTrigger.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(studyTrigger, Priority.ALWAYS);
        studyTrigger.getChildren().add(nameLabel);
        appendDeckBadges(studyTrigger, deck);

        boolean studyable = !deck.archived() && (deck.newCount() > 0 || deck.dueCount() > 0);
        if (studyable) {
            studyTrigger.getStyleClass().add("deck-study-trigger");
            Tooltip.install(studyTrigger, new Tooltip(resources.getString("main.deck.study.tooltip")));
            studyTrigger.setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY) {
                    handleStartStudy(deck.id());
                }
            });
        } else {
            String disabledKey = deck.archived() ? "main.deck.study.archived_tooltip"
                    : (deck.totalCount() == 0 ? "main.deck.badge.empty_tooltip" : "main.deck.badge.done_tooltip");
            Tooltip.install(studyTrigger, new Tooltip(resources.getString(disabledKey)));
        }

        row.getChildren().addAll(studyTrigger, createCountLabel(deck.newCount(), "count-new", DECK_COL_NEW_WIDTH),
                createCountLabel(deck.dueCount(), "count-due", DECK_COL_DUE_WIDTH),
                createTotalCountLabel(deck.totalCount()), buildDeckActions(deck));
        return row;
    }

    /**
     * Appends contextual status badges to a deck row's title container. Archived
     * decks display only the archived badge; active decks place completion or empty
     * markers before any exam countdown badge.
     *
     * @param container title container receiving badges
     * @param deck      deck summary being rendered
     */
    private void appendDeckBadges(HBox container, DeckSummary deck) {
        if (deck.archived()) {
            Label archivedBadge = new Label(resources.getString("main.deck.badge.archived"));
            archivedBadge.setMinWidth(Region.USE_PREF_SIZE);
            archivedBadge.getStyleClass().add("archived-badge");
            container.getChildren().add(archivedBadge);
            return;
        }
        if (deck.totalCount() == 0) {
            Label emptyBadge = new Label(resources.getString("main.deck.badge.empty"));
            emptyBadge.setMinWidth(Region.USE_PREF_SIZE);
            emptyBadge.getStyleClass().add("empty-deck-badge");
            emptyBadge.setTooltip(new Tooltip(resources.getString("main.deck.badge.empty_tooltip")));
            container.getChildren().add(emptyBadge);
        } else if (deck.newCount() == 0 && deck.dueCount() == 0) {
            SVGPath checkIcon = new SVGPath();
            checkIcon.setContent(CHECKMARK_ICON_PATH);
            checkIcon.getStyleClass().add("done-badge-icon");
            Label doneBadge = new Label();
            doneBadge.setGraphic(checkIcon);
            doneBadge.setMinWidth(Region.USE_PREF_SIZE);
            doneBadge.getStyleClass().add("done-badge");
            doneBadge.setTooltip(new Tooltip(resources.getString("main.deck.badge.done_tooltip")));
            container.getChildren().add(doneBadge);
        }
        if (deck.examDeadline() != null) {
            container.getChildren().add(buildExamBadge(deck.examDeadline()));
        }
    }

    /**
     * Builds the exam-mode countdown pill with semantic urgency color and exact
     * deadline tooltip.
     * 
     * <p>
     * Requirements: REQ-14.
     * </p>
     *
     * @param examDeadline configured exam date
     * @return styled exam badge label
     */
    private Label buildExamBadge(LocalDate examDeadline) {
        long daysLeft = ChronoUnit.DAYS.between(deckService.getCurrentLogicalDate(), examDeadline);
        String text;
        String urgencyClass;
        if (daysLeft < 0) {
            text = resources.getString("main.deck.badge.exam_overdue");
            urgencyClass = "exam-badge-urgent";
        } else if (daysLeft == 0) {
            text = resources.getString("main.deck.badge.exam_today");
            urgencyClass = "exam-badge-urgent";
        } else if (daysLeft <= EXAM_SOON_DAYS) {
            text = formatPattern("main.deck.badge.exam", daysLeft);
            urgencyClass = "exam-badge-soon";
        } else {
            text = formatPattern("main.deck.badge.exam", daysLeft);
            urgencyClass = "exam-badge-normal";
        }

        Label badge = new Label(text);
        badge.setMinWidth(Region.USE_PREF_SIZE);
        badge.getStyleClass().addAll("exam-badge", urgencyClass);
        String formattedDate = FormatHelper.formatDate(examDeadline, resources.getLocale());
        badge.setTooltip(new Tooltip(formatPattern("main.deck.badge.exam_tooltip", formattedDate)));
        return badge;
    }

    /**
     * Builds the fixed-width right action bar for a deck row.
     *
     * @param deck deck summary supplying identifier and state
     * @return configured action container
     */
    private HBox buildDeckActions(DeckSummary deck) {
        Button addCardButton = createDeckIconButton(ADD_ICON_PATH, false, "main.deck.action.add_card");
        addCardButton.setDisable(deck.archived());
        addCardButton.setOnAction(_ -> navigator.openModal(Screen.CARD_EDITOR,
                (CardEditorController controller) -> controller.loadForNewCard(deck.id())));

        Button browserButton = createDeckIconButton(BROWSER_ICON_PATH, false, "main.deck.action.browser");
        browserButton.setOnAction(
                _ -> navigator.goTo(Screen.BROWSER, (BrowserController controller) -> controller.loadDeck(deck.id())));

        Button deckSettingsButton = createDeckIconButton(SETTINGS_ICON_PATH, true, "main.deck.action.settings");
        deckSettingsButton.setOnAction(_ -> navigator.openModal(Screen.DECK_SETTINGS,
                (DeckSettingsController controller) -> controller.loadDeck(deck.id())));

        MenuButton moreMenu = createDeckMoreMenu(deck);

        HBox actions = new HBox(4.0, addCardButton, browserButton, deckSettingsButton, moreMenu);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.setMinWidth(DECK_COL_ACTIONS_WIDTH);
        actions.setPrefWidth(DECK_COL_ACTIONS_WIDTH);
        actions.setMaxWidth(DECK_COL_ACTIONS_WIDTH);
        return actions;
    }

    /**
     * Creates a single icon button styled for deck row actions.
     *
     * @param svgContent vector path data
     * @param evenOdd    whether to use {@link FillRule#EVEN_ODD}
     * @param tooltipKey i18n key for the button tooltip
     * @return configured icon button
     */
    private Button createDeckIconButton(String svgContent, boolean evenOdd, String tooltipKey) {
        SVGPath icon = new SVGPath();
        icon.setContent(svgContent);
        if (evenOdd) {
            icon.setFillRule(FillRule.EVEN_ODD);
        }
        icon.getStyleClass().add("btn-icon");

        Button button = new Button();
        button.setMnemonicParsing(false);
        button.setGraphic(icon);
        button.getStyleClass().add("deck-icon-btn");
        button.setTooltip(new Tooltip(resources.getString(tooltipKey)));
        return button;
    }

    /**
     * Creates the overflow menu button hosting secondary and destructive deck
     * operations.
     *
     * @param deck deck summary supplying state and action target
     * @return configured {@link MenuButton}
     */
    private MenuButton createDeckMoreMenu(DeckSummary deck) {
        SVGPath icon = new SVGPath();
        icon.setContent(MORE_ICON_PATH);
        icon.getStyleClass().add("btn-icon");

        MenuItem renameItem = new MenuItem(resources.getString("main.deck.action.rename"));
        renameItem.setOnAction(_ -> handleRenameDeck(deck));

        MenuItem exportItem = new MenuItem(resources.getString("main.deck.action.export"));
        exportItem.setOnAction(_ -> handleExportDeck(deck));

        MenuItem archiveToggleItem = new MenuItem(
                resources.getString(deck.archived() ? "main.deck.action.restore" : "main.deck.action.archive"));
        archiveToggleItem.setOnAction(_ -> handleToggleArchive(deck));

        MenuItem deleteItem = new MenuItem(resources.getString("main.deck.action.delete"));
        deleteItem.getStyleClass().add("menu-item-danger");
        deleteItem.setOnAction(_ -> handleDeleteDeck(deck));

        MenuButton menuButton = new MenuButton();
        menuButton.setMnemonicParsing(false);
        menuButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        menuButton.setGraphic(icon);
        menuButton.getStyleClass().addAll("deck-icon-btn", "deck-more-btn");
        menuButton.setTooltip(new Tooltip(resources.getString("main.deck.action.more")));
        menuButton.getItems().addAll(renameItem, exportItem, archiveToggleItem, new SeparatorMenuItem(), deleteItem);
        return menuButton;
    }

    /**
     * Creates a fixed-width numeric counter cell for New or Due counts.
     *
     * @param count       numeric value
     * @param activeClass CSS class applied when {@code count > 0}
     * @param width       column width in pixels
     * @return configured centered label
     */
    private Label createCountLabel(int count, String activeClass, double width) {
        Label label = new Label(Integer.toString(count));
        label.setAlignment(Pos.CENTER);
        label.setMinWidth(width);
        label.setPrefWidth(width);
        label.setMaxWidth(width);
        label.getStyleClass().addAll("deck-count", count > 0 ? activeClass : "count-zero");
        return label;
    }

    /**
     * Creates a fixed-width numeric counter cell for total card count.
     *
     * @param total total cards in the deck
     * @return configured centered label
     */
    private Label createTotalCountLabel(int total) {
        Label label = new Label(Integer.toString(total));
        label.setAlignment(Pos.CENTER);
        label.setMinWidth(DECK_COL_TOTAL_WIDTH);
        label.setPrefWidth(DECK_COL_TOTAL_WIDTH);
        label.setMaxWidth(DECK_COL_TOTAL_WIDTH);
        label.getStyleClass().addAll("deck-count", "count-total");
        return label;
    }

    /**
     * Replaces filesystem-reserved characters to produce a safe default export file
     * name across operating systems.
     *
     * @param deckName raw deck display name
     * @return sanitized base file name without extension
     */
    private String sanitizeFileName(String deckName) {
        String cleaned = deckName.trim().replaceAll("[\\\\/:*?\"<>|]+", "_");
        return cleaned.isBlank() ? "deck" : cleaned;
    }

    /**
     * Formats an internationalized message pattern from the active resource bundle.
     *
     * @param key  resource bundle key
     * @param args pattern arguments
     * @return formatted localized string
     */
    private String formatPattern(String key, Object... args) {
        return MessageFormat.format(resources.getString(key), args);
    }
}
