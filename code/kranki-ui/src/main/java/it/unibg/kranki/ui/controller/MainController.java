package it.unibg.kranki.ui.controller;

import java.io.IOException;
import java.io.InputStream;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.service.AuthService;
import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.core.service.StudyService;
import it.unibg.kranki.core.service.SyncService;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.navigation.Navigator;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;

/**
 * Controller for the main workspace view hosting top actions, gamification
 * summary, and the deck list.
 */
public class MainController {

    private static final Logger LOG = LogManager.getLogger(MainController.class);

    private static final String ADD_ICON_PATH = "M7.2 2.5h1.6v4.7h4.7v1.6H8.8v4.7H7.2V8.8H2.5V7.2h4.7V2.5z";
    private static final String BROWSER_ICON_PATH = "M2 2.5h12v2.2H2zM2 7h2.2v2H2zm3.5 0h8.5v2H5.5zM2 11.5h2.2v2H2zm3.5 0h8.5v2H5.5z";
    private static final String SETTINGS_ICON_PATH = "M9.4 1.3a1.4 1.4 0 0 0-2.8 0l-.2 1.2a5.2 5.2 0 0 0-1.4.6L4 2.3a1.4 1.4 0 0 0-2 2l.8 1a5.2 5.2 0 0 0-.6 1.4l-1.2.2a1.4 1.4 0 0 0 0 2.8l1.2.2c.1.5.3 1 .6 1.4l-.8 1a1.4 1.4 0 0 0 2 2l1-.8c.4.3.9.5 1.4.6l.2 1.2a1.4 1.4 0 0 0 2.8 0l.2-1.2c.5-.1 1-.3 1.4-.6l1 .8a1.4 1.4 0 0 0 2-2l-.8-1c.3-.4.5-.9.6-1.4l1.2-.2a1.4 1.4 0 0 0 0-2.8l-1.2-.2a5.2 5.2 0 0 0-.6-1.4l.8-1a1.4 1.4 0 0 0-2-2l-1 .8a5.2 5.2 0 0 0-1.4-.6l-.2-1.2zM8 10.5a2.5 2.5 0 1 1 0-5 2.5 2.5 0 0 1 0 5z";
    private static final String MORE_ICON_PATH = "M8 2.2a1.3 1.3 0 1 1 0 2.6 1.3 1.3 0 0 1 0-2.6zM8 6.7a1.3 1.3 0 1 1 0 2.6 1.3 1.3 0 0 1 0-2.6zM8 11.2a1.3 1.3 0 1 1 0 2.6 1.3 1.3 0 0 1 0-2.6z";
    private static final String CHECKMARK_ICON_PATH = "M2.2 6.3L4.9 9 9.8 3.2l-1.1-1-3.8 4.4-1.6-1.6z";

    private static final String VOLUME_MILESTONE_IMAGE_FORMAT = "/images/milestone_volume_%d.png";
    private static final String STREAK_MILESTONE_IMAGE_FORMAT = "/images/milestone_streak_%d.png";
    private static final double DECK_COL_NEW_WIDTH = 68.0;
    private static final double DECK_COL_DUE_WIDTH = 76.0;
    private static final double DECK_COL_TOTAL_WIDTH = 68.0;
    private static final double DECK_COL_ACTIONS_WIDTH = 144.0;
    private static final int EXAM_SOON_DAYS = 7;

    private final AuthService authService;
    private final WorkspaceService workspaceService;
    private final DeckService deckService;
    private final StudyService studyService;
    private final SyncService syncService;
    private final Navigator navigator;

    @FXML
    private ResourceBundle resources;

    @FXML
    private Parent root;

    @FXML
    private VBox mainContent;

    @FXML
    private Button syncButton;

    @FXML
    private SVGPath syncIcon;

    @FXML
    private ProgressIndicator syncSpinner;

    @FXML
    private StackPane streakBadgeContainer;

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

    MainController(AuthService authService, WorkspaceService workspaceService, DeckService deckService,
            StudyService studyService, SyncService syncService, Navigator navigator) {
        this.authService = Objects.requireNonNull(authService, "Auth service must not be null");
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.deckService = Objects.requireNonNull(deckService, "Deck service must not be null");
        this.studyService = Objects.requireNonNull(studyService, "Study service must not be null");
        this.syncService = Objects.requireNonNull(syncService, "Sync service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @FXML
    private void initialize() {
        AnimationHelper.playEntrance(root, mainContent);
        showArchivedCheckBox.selectedProperty().addListener((_, _, showArchived) -> renderPreviewDecks(showArchived));
        renderPreviewWorkspace();
    }

    /**
     * Populates the UI with representative visual states while core domain services
     * are being finalized.
     */
    private void renderPreviewWorkspace() {
        userEmailLabel.setText("studente@unibg.it");
        applySyncState("sync-pending");
        setSyncBusy(false);

        applyStreakState(12, 21, false, 18);
        applyMilestoneState(volumeBadgeContainer, volumeMilestoneImage, volumeMilestoneFallback,
                volumeMilestoneNameLabel, volumeMilestoneProgress, volumeMilestoneNextLabel,
                VOLUME_MILESTONE_IMAGE_FORMAT, 3, "150 carte studiate", 340, 500, "main.gamification.progress.reviews");
        applyMilestoneState(streakMilestoneBadgeContainer, streakMilestoneImage, streakMilestoneFallback,
                streakMilestoneNameLabel, streakMilestoneProgress, streakMilestoneNextLabel,
                STREAK_MILESTONE_IMAGE_FORMAT, 4, "14 giorni consecutivi", 21, 30, "main.gamification.progress.streak");

        renderPreviewDecks(showArchivedCheckBox.isSelected());
    }

    /**
     * Renders the preview deck rows filtered by archive visibility and updates the
     * overview counter and empty state.
     *
     * @param showArchived {@code true} to include archived decks
     */
    private void renderPreviewDecks(boolean showArchived) {
        deckListBox.getChildren().clear();

        LocalDate today = LocalDate.now();
        deckListBox.getChildren().add(createDeckRow("Ingegneria del Software", 12, 18, 145, today.plusDays(5), false));
        deckListBox.getChildren().add(createDeckRow("Algoritmi e Strutture Dati", 0, 5, 92, null, false));
        deckListBox.getChildren().add(createDeckRow("Sistemi Operativi", 0, 0, 78, today.plusDays(100), false));
        if (showArchived) {
            deckListBox.getChildren().add(createDeckRow("Analisi Matematica I", 0, 0, 64, today.plusDays(12), true));
        }

        decksOverviewLabel.setText(formatPattern("main.decks.overview", 3, 35));
        updateEmptyState(deckListBox.getChildren().isEmpty(), showArchived);
    }

    /**
     * Updates the daily streak card text, visual flame state, and status pill.
     *
     * @param currentStreak     consecutive qualified days
     * @param bestStreak        all-time streak record
     * @param completedToday    {@code true} if today's goal is already met
     * @param remainingDueToday total remaining due cards across active decks
     */
    private void applyStreakState(int currentStreak, int bestStreak, boolean completedToday, int remainingDueToday) {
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
     * Updates a milestone card with custom tier artwork when present on the
     * classpath, falling back cleanly to the vector shield otherwise.
     *
     * @param badgeContainer badge wrapper receiving tier styling
     * @param imageView      target image view for custom PNG artwork
     * @param fallbackIcon   fallback vector shield displayed when PNG is absent
     * @param titleLabel     label showing current milestone name
     * @param progressBar    progress bar toward next milestone
     * @param nextLabel      label showing numeric progress toward next milestone
     * @param imageFormat    classpath format string expecting tier index
     * @param tierLevel      unlocked visual tier (clamped to 1..5 for styling)
     * @param milestoneTitle current unlocked milestone title
     * @param currentValue   current progress value
     * @param nextTarget     target value for next milestone
     * @param progressKey    i18n pattern key formatting progress text
     */
    private void applyMilestoneState(StackPane badgeContainer, ImageView imageView, SVGPath fallbackIcon,
            Label titleLabel, ProgressBar progressBar, Label nextLabel, String imageFormat, int tierLevel,
            String milestoneTitle, int currentValue, int nextTarget, String progressKey) {
        titleLabel.setText(milestoneTitle);
        double ratio = nextTarget > 0 ? Math.clamp((double) currentValue / nextTarget, 0.0, 1.0) : 1.0;
        progressBar.setProgress(ratio);
        nextLabel.setText(formatPattern(progressKey, currentValue, nextTarget));

        int clampedTier = Math.clamp(tierLevel, 1, 5);
        badgeContainer.getStyleClass().removeIf(style -> style.startsWith("milestone-tier-"));
        badgeContainer.getStyleClass().remove("milestone-badge-custom");

        Image customImage = loadMilestoneImage(imageFormat.formatted(tierLevel));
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
     * failing if custom artwork has not been added yet.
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
     * Applies one of the three semantic sync states to the header sync button.
     *
     * @param stateClass CSS state class ({@code sync-synced}, {@code sync-pending},
     *                   or {@code sync-conflict})
     */
    private void applySyncState(String stateClass) {
        syncButton.getStyleClass().removeAll("sync-synced", "sync-pending", "sync-conflict");
        syncButton.getStyleClass().add(stateClass);
    }

    /**
     * Toggles the non-blocking header spinner and workspace overlay during remote
     * synchronization.
     *
     * @param busy {@code true} while a sync task is running
     */
    private void setSyncBusy(boolean busy) {
        syncButton.setDisable(busy);
        syncIcon.setVisible(!busy);
        syncIcon.setManaged(!busy);
        syncSpinner.setVisible(busy);
        syncSpinner.setManaged(busy);

        syncBusyOverlay.setManaged(busy);
        if (busy) {
            AnimationHelper.showWithFade(syncBusyOverlay);
        } else {
            syncBusyOverlay.setVisible(false);
        }
    }

    /**
     * Updates visibility of the empty-state panel inside the deck list card.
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
        String titleKey = showArchived ? "main.decks.empty.title" : "main.decks.empty.archived_title";
        String subtitleKey = showArchived ? "main.decks.empty.subtitle" : "main.decks.empty.archived_subtitle";
        emptyStateTitleLabel.setText(resources.getString(titleKey));
        emptyStateSubtitleLabel.setText(resources.getString(subtitleKey));
        AnimationHelper.showWithFade(emptyStateBox);
    }

    /**
     * Creates a single responsive deck row matching the header column widths.
     *
     * @param name         deck display name
     * @param newCount     available new cards today
     * @param dueCount     due review cards today
     * @param totalCount   total cards in deck
     * @param examDeadline optional exam mode deadline date
     * @param archived     whether the deck is archived
     * @return configured row container
     */
    private HBox createDeckRow(String name, int newCount, int dueCount, int totalCount, LocalDate examDeadline,
            boolean archived) {
        HBox row = new HBox(12.0);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(10.0, 8.0, 10.0, 8.0));
        row.getStyleClass().add("deck-row");
        if (archived) {
            row.getStyleClass().add("deck-row-archived");
        }

        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("deck-name");
        nameLabel.setTextOverrun(OverrunStyle.ELLIPSIS);

        HBox studyTrigger = new HBox(10.0);
        studyTrigger.setAlignment(Pos.CENTER_LEFT);
        studyTrigger.setMinWidth(180.0);
        studyTrigger.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(studyTrigger, Priority.ALWAYS);
        studyTrigger.getChildren().add(nameLabel);

        Label statusBadge = buildDeckBadge(newCount, dueCount, totalCount, examDeadline, archived);
        if (statusBadge != null) {
            studyTrigger.getChildren().add(statusBadge);
        }

        boolean studyable = !archived && (newCount > 0 || dueCount > 0);
        if (studyable) {
            studyTrigger.getStyleClass().add("deck-study-trigger");
            Tooltip.install(studyTrigger, new Tooltip(resources.getString("main.deck.study.tooltip")));
        } else {
            String disabledKey = archived ? "main.deck.study.archived_tooltip"
                    : (totalCount == 0 ? "main.deck.badge.empty_tooltip" : "main.deck.badge.done_tooltip");
            Tooltip.install(studyTrigger, new Tooltip(resources.getString(disabledKey)));
        }

        row.getChildren().addAll(studyTrigger, createCountLabel(newCount, "count-new", DECK_COL_NEW_WIDTH),
                createCountLabel(dueCount, "count-due", DECK_COL_DUE_WIDTH), createTotalCountLabel(totalCount),
                buildDeckActions(archived));
        return row;
    }

    /**
     * Builds the single contextual status badge for a deck row according to domain
     * precedence (archived overrides exam mode).
     *
     * @param newCount     available new cards today
     * @param dueCount     due review cards today
     * @param totalCount   total cards in deck
     * @param examDeadline optional exam mode deadline
     * @param archived     whether the deck is archived
     * @return badge label, or {@code null} when no special badge applies
     */
    private Label buildDeckBadge(int newCount, int dueCount, int totalCount, LocalDate examDeadline, boolean archived) {
        if (archived) {
            Label archivedBadge = new Label(resources.getString("main.deck.badge.archived"));
            archivedBadge.setMinWidth(Label.USE_PREF_SIZE);
            archivedBadge.getStyleClass().add("archived-badge");
            return archivedBadge;
        }
        if (examDeadline != null) {
            return buildExamBadge(examDeadline);
        }
        if (totalCount == 0) {
            Label emptyBadge = new Label(resources.getString("main.deck.badge.empty"));
            emptyBadge.setMinWidth(Label.USE_PREF_SIZE);
            emptyBadge.getStyleClass().add("empty-deck-badge");
            emptyBadge.setTooltip(new Tooltip(resources.getString("main.deck.badge.empty_tooltip")));
            return emptyBadge;
        }
        if (newCount == 0 && dueCount == 0) {
            SVGPath checkIcon = new SVGPath();
            checkIcon.setContent(CHECKMARK_ICON_PATH);
            checkIcon.getStyleClass().add("done-badge-icon");
            Label doneBadge = new Label();
            doneBadge.setGraphic(checkIcon);
            doneBadge.setMinWidth(Label.USE_PREF_SIZE);
            doneBadge.getStyleClass().add("done-badge");
            doneBadge.setTooltip(new Tooltip(resources.getString("main.deck.badge.done_tooltip")));
            return doneBadge;
        }
        return null;
    }

    /**
     * Builds the exam-mode countdown pill with semantic urgency color and exact
     * deadline tooltip.
     *
     * @param examDeadline configured exam date
     * @return styled exam badge label
     */
    private Label buildExamBadge(LocalDate examDeadline) {
        long daysLeft = ChronoUnit.DAYS.between(LocalDate.now(), examDeadline);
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
        badge.setMinWidth(Label.USE_PREF_SIZE);
        badge.getStyleClass().addAll("exam-badge", urgencyClass);
        String formattedDate = examDeadline.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
        badge.setTooltip(new Tooltip(formatPattern("main.deck.badge.exam_tooltip", formattedDate)));
        return badge;
    }

    /**
     * Builds the fixed-width right action bar for a deck row.
     *
     * @param archived disables card creation when the deck is archived
     * @return configured action container
     */
    private HBox buildDeckActions(boolean archived) {
        Button addCardButton = createDeckIconButton(ADD_ICON_PATH, false, "main.deck.action.add_card");
        addCardButton.setDisable(archived);
        Button browserButton = createDeckIconButton(BROWSER_ICON_PATH, false, "main.deck.action.browser");
        Button settingsBtn = createDeckIconButton(SETTINGS_ICON_PATH, true, "main.deck.action.settings");
        MenuButton moreMenu = createDeckMoreMenu();

        HBox actions = new HBox(4.0, addCardButton, browserButton, settingsBtn, moreMenu);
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
     * @return configured {@link MenuButton}
     */
    private MenuButton createDeckMoreMenu() {
        SVGPath icon = new SVGPath();
        icon.setContent(MORE_ICON_PATH);
        icon.getStyleClass().add("btn-icon");

        MenuItem renameItem = new MenuItem(resources.getString("main.deck.action.rename"));
        MenuItem exportItem = new MenuItem(resources.getString("main.deck.action.export"));
        MenuItem publishItem = new MenuItem(resources.getString("main.deck.action.publish"));
        MenuItem deleteItem = new MenuItem(resources.getString("main.deck.action.delete"));
        deleteItem.getStyleClass().add("menu-item-danger");

        MenuButton menuButton = new MenuButton();
        menuButton.setMnemonicParsing(false);
        menuButton.setGraphic(icon);
        menuButton.getStyleClass().addAll("deck-icon-btn", "deck-more-btn");
        menuButton.setTooltip(new Tooltip(resources.getString("main.deck.action.more")));
        menuButton.getItems().addAll(renameItem, exportItem, publishItem, new SeparatorMenuItem(), deleteItem);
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
