package it.unibg.kranki.ui.controller;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.StudyCardView;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.observer.WorkspaceEvent;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceObserver;
import it.unibg.kranki.core.service.StudyService;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.ReviewRating;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.MarkdownLatexRenderer;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import it.unibg.kranki.ui.navigation.Screen;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;
import javafx.scene.web.WebView;
import javafx.stage.Window;

/**
 * Controller for executing an active spaced-repetition study session.
 */
public class StudySessionController implements WorkspaceObserver {

    private static final Logger LOG = LogManager.getLogger(StudySessionController.class);
    private static final String FLAG_ICON_PATH = "M3 2.5a.75.75 0 0 1 1.5 0V3h7.75a.75.75 0 0 1 .6 1.2L10.94 6.75l1.91 2.55a.75.75 0 0 1-.6 1.2H4.5v3.25a.75.75 0 0 1-1.5 0v-11.25z";
    private static final long EXAM_URGENT_THRESHOLD_DAYS = 7L;
    private static final double DAYS_PER_MONTH = 365.25 / 12.0;
    private static final double DAYS_PER_YEAR = 365.25;
    private static final int DAYS_BEFORE_MONTHS = 30;
    private static final int DAYS_BEFORE_YEARS = 365;
    private static final long MAX_MONTH_TENTHS = 119L;

    private final StudyService studyService;
    private final WorkspaceService workspaceService;
    private final Navigator navigator;

    @FXML
    private Parent root;

    @FXML
    private ResourceBundle resources;

    @FXML
    private Button backButton;

    @FXML
    private Label deckNameLabel;

    @FXML
    private Label examBadgeLabel;

    @FXML
    private MenuButton flagMenuButton;

    @FXML
    private Button editButton;

    @FXML
    private Button skipButton;

    @FXML
    private MenuButton moreActionsMenuButton;

    @FXML
    private MenuItem buryMenuItem;

    @FXML
    private MenuItem suspendMenuItem;

    @FXML
    private MenuItem setDueDateMenuItem;

    @FXML
    private MenuItem resetMenuItem;

    @FXML
    private Button pauseButton;

    @FXML
    private StackPane studyStage;

    @FXML
    private VBox cardSurface;

    @FXML
    private WebView cardWebView;

    @FXML
    private HBox flagBadge;

    @FXML
    private SVGPath flagBadgeIcon;

    @FXML
    private Label flagBadgeLabel;

    @FXML
    private VBox pauseOverlay;

    @FXML
    private Button resumeButton;

    @FXML
    private HBox countersBox;

    @FXML
    private Label newCountLabel;

    @FXML
    private Label dueCountLabel;

    @FXML
    private HBox showAnswerBox;

    @FXML
    private Button showAnswerButton;

    @FXML
    private HBox ratingBox;

    @FXML
    private Button againButton;

    @FXML
    private Label againIntervalLabel;

    @FXML
    private Button hardButton;

    @FXML
    private Label hardIntervalLabel;

    @FXML
    private Button goodButton;

    @FXML
    private Label goodIntervalLabel;

    @FXML
    private Button easyButton;

    @FXML
    private Label easyIntervalLabel;

    private StudyCardView currentCard;
    private CardFlag displayedFlag = CardFlag.NONE;
    private boolean answerRevealed;
    private boolean webViewShowingAnswer;
    private boolean manuallyPaused;
    private boolean sessionFinished;

    StudySessionController(StudyService studyService, WorkspaceService workspaceService, Navigator navigator) {
        this.studyService = Objects.requireNonNull(studyService, "Study service must not be null");
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @Override
    public void onWorkspaceChanged(WorkspaceEvent event) {
        if (event == null || !isRelevantEvent(event)) {
            return;
        }
        Platform.runLater(this::refreshCurrentCardFromWorkspace);
    }

    @FXML
    private void initialize() {
        bindManagedVisibility(examBadgeLabel, flagBadge, pauseOverlay);
        populateFlagMenu();
        configureTooltipsAndMenuTexts();
        configureMoreActionsPopupAlignment();
        registerShortcuts();
        attachLifecycleListeners();
        setManuallyPaused(false);
        AnimationHelper.playEntrance(root, cardSurface);

        Optional<StudyCardView> initialCard = studyService.getCurrentCard();
        if (initialCard.isPresent()) {
            displayCard(initialCard.get(), false, false);
        } else {
            LOG.warn("Study session screen opened without an active card in queue; returning to Main");
            sessionFinished = true;
            Platform.runLater(() -> navigator.goTo(Screen.MAIN));
        }
    }

    @FXML
    private void handleBack() {
        if (!sessionFinished) {
            sessionFinished = true;
            studyService.endSession();
            navigator.goTo(Screen.MAIN);
        }
    }

    @FXML
    private void handleEdit() {
        if (manuallyPaused || sessionFinished || currentCard == null) {
            return;
        }
        String deckId = currentCard.deckId();
        String cardId = currentCard.cardId();
        navigator.openModal(Screen.CARD_EDITOR,
                (CardEditorController controller) -> controller.loadForEdit(deckId, cardId));
    }

    @FXML
    private void handleSkip() {
        if (manuallyPaused || sessionFinished || currentCard == null) {
            return;
        }
        try {
            studyService.skipCurrentCard();
            loadNextCardOrFinish(false);
        } catch (ValidationException e) {
            LOG.warn("Failed to skip current flashcard", e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleBury() {
        if (manuallyPaused || sessionFinished || currentCard == null) {
            return;
        }
        try {
            studyService.buryCurrentCard();
            setAnswerRevealed(false);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to bury current flashcard", e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleSuspend() {
        if (manuallyPaused || sessionFinished || currentCard == null) {
            return;
        }
        try {
            studyService.suspendCurrentCard();
            setAnswerRevealed(false);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to suspend current flashcard", e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleSetDueDate() {
        if (manuallyPaused || sessionFinished || currentCard == null) {
            return;
        }
        Optional<Integer> daysFromToday = DialogHelper.promptDueDays(root, resources,
                StudyService.MAX_DUE_DATE_OFFSET_DAYS);
        if (daysFromToday.isEmpty()) {
            return;
        }
        try {
            studyService.setCurrentCardDueDate(daysFromToday.get());
            setAnswerRevealed(false);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to override card due date by {} day(s)", daysFromToday.get(), e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleReset() {
        if (manuallyPaused || sessionFinished || currentCard == null) {
            return;
        }
        boolean confirmed = DialogHelper.confirm(root, resources, "study.dialog.reset.title",
                "study.dialog.reset.message");
        if (!confirmed) {
            return;
        }
        try {
            studyService.resetCurrentCard();
            setAnswerRevealed(false);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to reset card progress", e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleTogglePause() {
        if (!sessionFinished) {
            setManuallyPaused(!manuallyPaused);
        }
    }

    @FXML
    private void handleResume() {
        if (!sessionFinished) {
            setManuallyPaused(false);
        }
    }

    @FXML
    private void handleShowAnswer() {
        if (!manuallyPaused && !sessionFinished && currentCard != null && !answerRevealed) {
            studyService.revealAnswer();
            setAnswerRevealed(true);
            renderCardWebView(currentCard, true, true);
        }
    }

    @FXML
    private void handleRateAgain() {
        submitRating(ReviewRating.AGAIN);
    }

    @FXML
    private void handleRateHard() {
        submitRating(ReviewRating.HARD);
    }

    @FXML
    private void handleRateGood() {
        submitRating(ReviewRating.GOOD);
    }

    @FXML
    private void handleRateEasy() {
        submitRating(ReviewRating.EASY);
    }

    /**
     * Submits the selected {@link ReviewRating} for the active flashcard and
     * advances to the next card or completes the session.
     *
     * @param rating chosen evaluation level
     */
    private void submitRating(ReviewRating rating) {
        if (manuallyPaused || sessionFinished || currentCard == null || !answerRevealed) {
            return;
        }
        try {
            studyService.rateCurrentCard(rating);
            loadNextCardOrFinish(false);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to rate card {} with {}", currentCard.cardId(), rating, e);
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Queries {@link StudyService} for the next queued card and either displays it
     * or completes the study session when the queue is exhausted.
     *
     * @param preserveRevealOnSameCard {@code true} to keep current reveal state if
     *                                 the same card remains at the front of the
     *                                 queue
     */
    private void loadNextCardOrFinish(boolean preserveRevealOnSameCard) {
        if (sessionFinished) {
            return;
        }
        Optional<StudyCardView> nextOpt = studyService.getCurrentCard();
        if (nextOpt.isEmpty()) {
            finishSession();
            return;
        }
        StudyCardView next = nextOpt.get();
        boolean sameCard = currentCard != null && currentCard.cardId().equals(next.cardId());
        boolean targetRevealed = preserveRevealOnSameCard && sameCard && answerRevealed;
        displayCard(next, targetRevealed, true);
    }

    /**
     * Updates all UI components to display the supplied {@link StudyCardView}.
     *
     * @param card     card snapshot to display
     * @param revealed {@code true} to show both question and answer sides,
     *                 {@code false} for question only
     * @param animate  {@code true} to animate card content and flag transitions
     */
    private void displayCard(StudyCardView card, boolean revealed, boolean animate) {
        this.currentCard = card;
        applyDeckHeader(card);
        applyFlagBadge(card.flag(), animate);
        updateQueueCounters(card);
        updateRatingIntervals(card);
        setAnswerRevealed(revealed);
        renderCardWebView(card, revealed, animate);
    }

    /**
     * Refreshes the active card after a workspace mutation event without
     * unnecessarily reloading the WebView when card text and reveal state are
     * unchanged.
     */
    private void refreshCurrentCardFromWorkspace() {
        if (sessionFinished || root.getScene() == null) {
            return;
        }
        Optional<StudyCardView> updatedOpt = studyService.getCurrentCard();
        if (updatedOpt.isEmpty()) {
            finishSession();
            return;
        }

        StudyCardView updated = updatedOpt.get();
        boolean sameCard = currentCard != null && currentCard.cardId().equals(updated.cardId());
        if (!sameCard) {
            displayCard(updated, false, true);
            return;
        }

        boolean contentChanged = !currentCard.question().equals(updated.question())
                || !currentCard.answer().equals(updated.answer());
        this.currentCard = updated;
        applyDeckHeader(updated);
        applyFlagBadge(updated.flag(), true);
        updateQueueCounters(updated);
        updateRatingIntervals(updated);
        if (contentChanged || webViewShowingAnswer != answerRevealed) {
            boolean animateFlipBack = !contentChanged && webViewShowingAnswer && !answerRevealed;
            renderCardWebView(updated, answerRevealed, animateFlipBack);
        }
    }

    /**
     * Ends the completed study session, triggers a transient completion toast over
     * the primary window, and navigates back to the main workspace.
     */
    private void finishSession() {
        if (sessionFinished) {
            return;
        }
        sessionFinished = true;
        int reviewedCount = studyService.getSessionReviewedCount();
        studyService.endSession();

        if (reviewedCount <= 0) {
            DialogHelper.showToast(root, resources, "study.toast.completed_empty");
        } else if (reviewedCount == 1) {
            DialogHelper.showToast(root, resources, "study.toast.completed_one");
        } else {
            DialogHelper.showToast(root, resources, "study.toast.completed_many", reviewedCount);
        }
        navigator.goTo(Screen.MAIN);
    }

    /**
     * Checks whether a workspace event affects the deck currently under study.
     *
     * @param event received workspace change event
     * @return {@code true} if the view should pull updated card state
     */
    private boolean isRelevantEvent(WorkspaceEvent event) {
        WorkspaceEventType type = event.type();
        if (type != WorkspaceEventType.CARDS_CHANGED && type != WorkspaceEventType.DECKS_CHANGED
                && type != WorkspaceEventType.WORKSPACE_SYNCED) {
            return false;
        }
        return currentCard == null || event.affectsDeck(currentCard.deckId());
    }

    /**
     * Subscribes to scene attachment for observer lifecycle cleanup and tracks host
     * window focus changes to pause/resume the study timer automatically.
     */
    private void attachLifecycleListeners() {
        root.sceneProperty().addListener((_, _, newScene) -> {
            if (newScene != null) {
                workspaceService.addObserver(this);
            } else {
                workspaceService.removeObserver(this);
                studyService.endSession();
            }
        });

        root.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::focusedProperty)
                .addListener((_, _, focused) -> handleWindowFocusChanged(focused));
    }

    /**
     * Pauses or resumes the core study timer silently when the application window
     * loses or regains OS focus, unless the session is manually paused.
     *
     * @param focused current window focus state (may be {@code null} when detached)
     */
    private void handleWindowFocusChanged(Boolean focused) {
        if (sessionFinished) {
            return;
        }
        if (Boolean.FALSE.equals(focused)) {
            studyService.pauseTimer();
        } else if (Boolean.TRUE.equals(focused) && !manuallyPaused && root.getScene() != null) {
            studyService.resumeTimer();
        }
    }

    /**
     * Binds {@code managedProperty} to {@code visibleProperty} on nodes whose
     * layout space must collapse cleanly when hidden.
     *
     * @param nodes nodes to configure
     */
    private static void bindManagedVisibility(Node... nodes) {
        for (Node node : nodes) {
            node.managedProperty().bind(node.visibleProperty());
        }
    }

    /**
     * Populates the flag dropdown menu with all {@link CardFlag} options and color
     * swatches.
     */
    private void populateFlagMenu() {
        flagMenuButton.getItems().clear();
        for (CardFlag flag : CardFlag.values()) {
            SVGPath swatch = new SVGPath();
            swatch.setContent(FLAG_ICON_PATH);
            swatch.setFillRule(FillRule.EVEN_ODD);
            swatch.getStyleClass().addAll("flag-swatch", flagStyleClass(flag));

            MenuItem item = new MenuItem(resolveFlagLabel(flag), swatch);
            item.setMnemonicParsing(false);
            item.setOnAction(_ -> handleSelectFlag(flag));
            flagMenuButton.getItems().add(item);
        }
    }

    /**
     * Persists a flag selection for the active card via {@link StudyService}.
     *
     * @param flag chosen {@link CardFlag}
     */
    private void handleSelectFlag(CardFlag flag) {
        if (manuallyPaused || sessionFinished || currentCard == null || currentCard.flag() == flag) {
            return;
        }
        try {
            studyService.setCurrentCardFlag(flag);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to update card flag to {}", flag, e);
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Installs localized tooltips and shortcut hints across toolbar, rating,
     * overflow menu, and pause controls.
     */
    private void configureTooltipsAndMenuTexts() {
        Tooltip.install(backButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("study.nav.back.tooltip"), ShortcutRegistry.STUDY_EXIT)));
        Tooltip.install(flagMenuButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("study.action.flag.tooltip"), ShortcutRegistry.STUDY_FLAG)));
        Tooltip.install(editButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("study.action.edit.tooltip"), ShortcutRegistry.STUDY_EDIT)));
        Tooltip.install(skipButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("study.action.skip.tooltip"), ShortcutRegistry.STUDY_SKIP)));
        Tooltip.install(moreActionsMenuButton, new Tooltip(resources.getString("study.action.more.tooltip")));
        Tooltip.install(pauseButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("study.action.pause.tooltip"), ShortcutRegistry.STUDY_PAUSE)));
        Tooltip.install(countersBox, new Tooltip(resources.getString("study.counters.tooltip")));
        Tooltip.install(showAnswerButton, new Tooltip(ShortcutRegistry.STUDY_SHOW_ANSWER.getDisplayText() + " / "
                + ShortcutRegistry.STUDY_SHOW_ANSWER_ALT.getDisplayText()));

        Tooltip.install(againButton, new Tooltip(ShortcutRegistry.STUDY_RATE_AGAIN.getDisplayText()));
        Tooltip.install(hardButton, new Tooltip(ShortcutRegistry.STUDY_RATE_HARD.getDisplayText()));
        Tooltip.install(goodButton, new Tooltip(ShortcutRegistry.STUDY_RATE_GOOD.getDisplayText()));
        Tooltip.install(easyButton, new Tooltip(ShortcutRegistry.STUDY_RATE_EASY.getDisplayText()));

        buryMenuItem.setText(
                ShortcutRegistry.withShortcut(resources.getString("study.action.bury"), ShortcutRegistry.STUDY_BURY));
        suspendMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("study.action.suspend"),
                ShortcutRegistry.STUDY_SUSPEND));
        setDueDateMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("study.action.set_due_date"),
                ShortcutRegistry.STUDY_SET_DUE_DATE));
        resetMenuItem.setText(
                ShortcutRegistry.withShortcut(resources.getString("study.action.reset"), ShortcutRegistry.STUDY_RESET));
        resumeButton.setText(
                ShortcutRegistry.withShortcut(resources.getString("study.pause.resume"), ShortcutRegistry.STUDY_PAUSE));
    }

    /**
     * Aligns the overflow actions popup flush with the right edge of its trigger
     * button so it stays well clear of the window's right border.
     */
    private void configureMoreActionsPopupAlignment() {
        moreActionsMenuButton.showingProperty().addListener((_, _, showing) -> {
            if (!Boolean.TRUE.equals(showing) || moreActionsMenuButton.getItems().isEmpty()) {
                return;
            }
            ContextMenu popup = moreActionsMenuButton.getItems().getFirst().getParentPopup();
            if (popup == null) {
                return;
            }
            Platform.runLater(() -> {
                Bounds bounds = moreActionsMenuButton.localToScreen(moreActionsMenuButton.getBoundsInLocal());
                if (popup.isShowing() && bounds != null) {
                    popup.setX(bounds.getMaxX() - popup.getWidth());
                }
            });
        });
    }

    /**
     * Registers scoped keyboard shortcuts for the study view.
     */
    private void registerShortcuts() {
        Map<KeyCombination, Runnable> shortcuts = Map.ofEntries(
                Map.entry(ShortcutRegistry.STUDY_EXIT, this::handleBack),
                Map.entry(ShortcutRegistry.STUDY_PAUSE, this::handleTogglePause),
                Map.entry(ShortcutRegistry.STUDY_SHOW_ANSWER, this::handleShowAnswer),
                Map.entry(ShortcutRegistry.STUDY_SHOW_ANSWER_ALT, this::handleShowAnswer),
                Map.entry(ShortcutRegistry.STUDY_RATE_AGAIN, () -> runIfAnswerActive(this::handleRateAgain)),
                Map.entry(ShortcutRegistry.STUDY_RATE_HARD, () -> runIfAnswerActive(this::handleRateHard)),
                Map.entry(ShortcutRegistry.STUDY_RATE_GOOD, () -> runIfAnswerActive(this::handleRateGood)),
                Map.entry(ShortcutRegistry.STUDY_RATE_EASY, () -> runIfAnswerActive(this::handleRateEasy)),
                Map.entry(ShortcutRegistry.STUDY_EDIT, () -> runIfStudyActive(this::handleEdit)),
                Map.entry(ShortcutRegistry.STUDY_SKIP, () -> runIfStudyActive(this::handleSkip)),
                Map.entry(ShortcutRegistry.STUDY_FLAG, () -> runIfStudyActive(flagMenuButton::show)),
                Map.entry(ShortcutRegistry.STUDY_BURY, () -> runIfStudyActive(this::handleBury)),
                Map.entry(ShortcutRegistry.STUDY_SUSPEND, () -> runIfStudyActive(this::handleSuspend)),
                Map.entry(ShortcutRegistry.STUDY_SET_DUE_DATE, () -> runIfStudyActive(this::handleSetDueDate)),
                Map.entry(ShortcutRegistry.STUDY_RESET, () -> runIfStudyActive(this::handleReset)));
        ShortcutRegistry.register(root, shortcuts);
    }

    /**
     * Updates the header deck title and optional Exam Mode deadline badge.
     *
     * @param card active study card snapshot
     */
    private void applyDeckHeader(StudyCardView card) {
        deckNameLabel.setText(card.deckName());
        LocalDate deadline = card.examDeadline();
        examBadgeLabel.getStyleClass().removeAll("exam-badge-normal", "exam-badge-soon", "exam-badge-urgent");
        if (deadline == null) {
            examBadgeLabel.setVisible(false);
            examBadgeLabel.setTooltip(null);
            return;
        }

        long daysRemaining = ChronoUnit.DAYS.between(LocalDate.now(), deadline);
        if (daysRemaining < 0) {
            examBadgeLabel.setText(resources.getString("main.deck.badge.exam_overdue"));
            examBadgeLabel.getStyleClass().add("exam-badge-urgent");
        } else if (daysRemaining == 0) {
            examBadgeLabel.setText(resources.getString("main.deck.badge.exam_today"));
            examBadgeLabel.getStyleClass().add("exam-badge-urgent");
        } else {
            examBadgeLabel.setText(MessageFormat.format(resources.getString("main.deck.badge.exam"), daysRemaining));
            examBadgeLabel.getStyleClass()
                    .add(daysRemaining <= EXAM_URGENT_THRESHOLD_DAYS ? "exam-badge-soon" : "exam-badge-normal");
        }

        String formattedDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(resources.getLocale())
                .format(deadline);
        examBadgeLabel.setTooltip(
                new Tooltip(MessageFormat.format(resources.getString("main.deck.badge.exam_tooltip"), formattedDate)));
        examBadgeLabel.setVisible(true);
    }

    /**
     * Updates the floating top-right flag pill on the card surface, fading in newly
     * displayed or replaced flags and fading out when cleared.
     *
     * @param flag    active flag for the current flashcard
     * @param animate {@code true} to animate state transitions
     */
    private void applyFlagBadge(CardFlag flag, boolean animate) {
        CardFlag targetFlag = flag == null ? CardFlag.NONE : flag;
        if (displayedFlag == targetFlag) {
            return;
        }
        CardFlag previousFlag = displayedFlag;
        displayedFlag = targetFlag;

        if (!animate) {
            updateFlagBadgeVisuals(targetFlag);
            flagBadge.setVisible(targetFlag != CardFlag.NONE);
            return;
        }
        if (targetFlag == CardFlag.NONE) {
            AnimationHelper.hideWithFade(flagBadge);
        } else if (previousFlag == CardFlag.NONE) {
            updateFlagBadgeVisuals(targetFlag);
            AnimationHelper.showWithFade(flagBadge);
        } else {
            AnimationHelper.restartWithFade(flagBadge, () -> updateFlagBadgeVisuals(targetFlag));
        }
    }

    /**
     * Applies the CSS color class and localized text for a non-empty
     * {@link CardFlag} onto the floating badge.
     *
     * @param flag active non-none flag
     */
    private void updateFlagBadgeVisuals(CardFlag flag) {
        flagBadge.getStyleClass().removeIf(style -> style.startsWith("flag-"));
        if (flag != CardFlag.NONE) {
            flagBadge.getStyleClass().add(flagStyleClass(flag));
            flagBadgeLabel.setText(resolveFlagLabel(flag));
        }
    }

    /**
     * Updates remaining New and Due counters and underlines the queue category of
     * the current card.
     *
     * @param card active study card snapshot
     */
    private void updateQueueCounters(StudyCardView card) {
        updateCounterLabel(newCountLabel, card.remainingNewCount(), "count-new", card.newCard());
        updateCounterLabel(dueCountLabel, card.remainingDueCount(), "count-due", !card.newCard());
    }

    /**
     * Applies count text, color styling, and active-card underline to one counter
     * label.
     *
     * @param label            target counter label
     * @param count            remaining count value
     * @param activeColorClass semantic color class used when {@code count > 0}
     * @param activeCardQueue  {@code true} if the current card belongs to this
     *                         queue
     */
    private static void updateCounterLabel(Label label, int count, String activeColorClass, boolean activeCardQueue) {
        label.setText(Integer.toString(count));
        label.getStyleClass().removeAll("count-new", "count-due", "count-zero", "study-count-active");
        label.getStyleClass().add(count == 0 ? "count-zero" : activeColorClass);
        if (activeCardQueue) {
            label.getStyleClass().add("study-count-active");
        }
    }

    /**
     * Populates the next-review interval preview labels beneath the four rating
     * buttons.
     *
     * @param card active study card snapshot
     */
    private void updateRatingIntervals(StudyCardView card) {
        Map<ReviewRating, Duration> previews = card.intervalPreviews();
        againIntervalLabel.setText(formatInterval(previews.get(ReviewRating.AGAIN)));
        hardIntervalLabel.setText(formatInterval(previews.get(ReviewRating.HARD)));
        goodIntervalLabel.setText(formatInterval(previews.get(ReviewRating.GOOD)));
        easyIntervalLabel.setText(formatInterval(previews.get(ReviewRating.EASY)));
    }

    /**
     * Formats a review interval {@link Duration} into a localized compact string.
     *
     * @param duration projected review interval
     * @return localized interval text (e.g., {@code "In sessione"}, {@code "4 g"},
     *         {@code "1,5 mesi"})
     */
    private String formatInterval(Duration duration) {
        long totalDays = duration.toDays();
        if (totalDays <= 0) {
            return resources.getString("study.interval.same_session");
        }
        if (totalDays < DAYS_BEFORE_MONTHS) {
            return MessageFormat.format(resources.getString("study.interval.days"), totalDays);
        }
        if (totalDays < DAYS_BEFORE_YEARS) {
            long monthTenths = Math.clamp(Math.round((totalDays / DAYS_PER_MONTH) * 10.0), 10L, MAX_MONTH_TENTHS);
            return formatScaledInterval(monthTenths, "study.interval.month_one", "study.interval.months");
        }
        long yearTenths = Math.max(10L, Math.round((totalDays / DAYS_PER_YEAR) * 10.0));
        return formatScaledInterval(yearTenths, "study.interval.year_one", "study.interval.years");
    }

    /**
     * Formats a month or year interval given in tenths, omitting trailing
     * {@code .0} decimals and using the active locale's decimal separator.
     *
     * @param tenths  interval scaled by 10 (at least {@code 10})
     * @param oneKey  i18n key for an exact value of {@code 1}
     * @param manyKey i18n pattern key for values other than {@code 1}
     * @return formatted localized interval string
     */
    private String formatScaledInterval(long tenths, String oneKey, String manyKey) {
        if (tenths == 10L) {
            return resources.getString(oneKey);
        }
        String formattedValue;
        if (tenths % 10L == 0L) {
            formattedValue = Long.toString(tenths / 10L);
        } else {
            DecimalFormat formatter = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(resources.getLocale()));
            formattedValue = formatter.format(tenths / 10.0);
        }
        return MessageFormat.format(resources.getString(manyKey), formattedValue);
    }

    /**
     * Renders either the question side only or both question and answer sides into
     * the card WebView using {@link MarkdownLatexRenderer}.
     *
     * @param card     active study card snapshot
     * @param revealed {@code true} to render both sides and scroll to the answer
     * @param animate  {@code true} to play a synchronized 200ms reveal fade-in
     */
    private void renderCardWebView(StudyCardView card, boolean revealed, boolean animate) {
        String emptyText = resources.getString("study.section.empty");
        String questionHeading = resources.getString("study.section.question");
        if (!revealed) {
            MarkdownLatexRenderer.renderSingleSide(cardWebView, questionHeading, card.question(), emptyText, animate);
        } else {
            String answerHeading = resources.getString("study.section.answer");
            MarkdownLatexRenderer.renderTwoSides(cardWebView, questionHeading, card.question(), answerHeading,
                    card.answer(), null, emptyText, true, animate);
        }
        this.webViewShowingAnswer = revealed;
    }

    /**
     * Switches bottom action controls between question and revealed-answer states
     * without altering the enclosing container height.
     *
     * @param revealed {@code true} when both card sides and ratings are visible
     */
    private void setAnswerRevealed(boolean revealed) {
        this.answerRevealed = revealed;
        showAnswerBox.setVisible(!revealed);
        if (revealed) {
            AnimationHelper.showWithFade(ratingBox);
        } else {
            ratingBox.setVisible(false);
        }
    }

    /**
     * Toggles the manual pause overlay with a smooth fade transition, disables
     * card-specific actions while paused, and synchronizes the study timer.
     *
     * @param paused {@code true} to pause the session and hide the card
     */
    private void setManuallyPaused(boolean paused) {
        this.manuallyPaused = paused;
        pauseOverlay.setMouseTransparent(!paused);
        if (paused) {
            studyService.pauseTimer();
            AnimationHelper.showWithFade(pauseOverlay);
        } else {
            AnimationHelper.hideWithFade(pauseOverlay);
            if (isWindowFocused()) {
                studyService.resumeTimer();
            }
        }
        flagMenuButton.setDisable(paused);
        editButton.setDisable(paused);
        skipButton.setDisable(paused);
        moreActionsMenuButton.setDisable(paused);
        countersBox.setDisable(paused);
        showAnswerButton.setDisable(paused);
        ratingBox.setDisable(paused);
    }

    /**
     * Checks whether the window hosting this view currently has OS focus.
     *
     * @return {@code true} if the enclosing window is focused
     */
    private boolean isWindowFocused() {
        Scene scene = root.getScene();
        Window window = scene == null ? null : scene.getWindow();
        return window != null && window.isFocused();
    }

    /**
     * Runs a card action only when the session is active and not manually paused.
     *
     * @param action action callback to invoke
     */
    private void runIfStudyActive(Runnable action) {
        if (!manuallyPaused && !sessionFinished && currentCard != null) {
            action.run();
        }
    }

    /**
     * Runs a rating action only when the session is active and the answer is
     * revealed.
     *
     * @param action rating callback to invoke
     */
    private void runIfAnswerActive(Runnable action) {
        if (!manuallyPaused && !sessionFinished && currentCard != null && answerRevealed) {
            action.run();
        }
    }

    /**
     * Resolves the localized display name for a {@link CardFlag}.
     *
     * @param flag card flag enum value
     * @return localized flag name
     */
    private String resolveFlagLabel(CardFlag flag) {
        return resources.getString("flag." + flag.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Maps a {@link CardFlag} value to its corresponding CSS color class.
     *
     * @param flag card flag enum value
     * @return CSS style class name
     */
    private static String flagStyleClass(CardFlag flag) {
        return "flag-" + flag.name().toLowerCase(Locale.ROOT);
    }
}
