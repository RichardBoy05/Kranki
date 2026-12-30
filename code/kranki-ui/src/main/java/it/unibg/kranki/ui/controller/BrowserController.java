package it.unibg.kranki.ui.controller;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.BrowserCardView;
import it.unibg.kranki.core.dto.CardQuery;
import it.unibg.kranki.core.dto.CardRef;
import it.unibg.kranki.core.dto.CardSummary;
import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.observer.WorkspaceEvent;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceObserver;
import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.core.service.StudyService;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardScheduleState;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.FormatHelper;
import it.unibg.kranki.ui.helper.MarkdownLatexRenderer;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import it.unibg.kranki.ui.navigation.Screen;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;
import javafx.scene.web.WebView;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * Controller for the card browser view supporting multi-criteria search and
 * filtering, native column sorting, single and batch card management, offline
 * Markdown/LaTeX preview, keyboard shortcuts, and pull-based workspace observer
 * updates.
 *
 * <p>
 * Requirements: REQ-08, REQ-09, REQ-11, REQ-17, REQ-23.
 * </p>
 */
public class BrowserController implements WorkspaceObserver {

    private static final Logger LOG = LogManager.getLogger(BrowserController.class);

    private static final PseudoClass SUSPENDED_PSEUDO = PseudoClass.getPseudoClass("suspended");
    private static final PseudoClass BURIED_PSEUDO = PseudoClass.getPseudoClass("buried");
    private static final PseudoClass SELECTED_TOP_PSEUDO = PseudoClass.getPseudoClass("selected-top");
    private static final PseudoClass SELECTED_BOTTOM_PSEUDO = PseudoClass.getPseudoClass("selected-bottom");
    private static final PseudoClass COMPACT_TAGS_PSEUDO = PseudoClass.getPseudoClass("compact");
    private static final PseudoClass RESIZING_SPLIT_PSEUDO = PseudoClass.getPseudoClass("resizing-split");
    private static final String LAST_COL_CLASS = "browser-col-last";
    private static final String SORTED_COL_CLASS = "browser-col-sorted";
    private static final String EMPTY_CELL_PLACEHOLDER = "\u2014";

    private static final String FILTER_ACTIVE_CLASS = "filter-btn-active";
    private static final String DIVIDER_GUARD_KEY = "kranki.dividerGuardAttached";
    private static final String DANGER_MENU_ITEM_CLASS = "menu-item-danger";

    private static final String FLAG_ICON_PATH = "M3 2.5a.75.75 0 0 1 1.5 0V3h7.75a.75.75 0 0 1 .6 1.2L10.94 6.75l1.91 2.55a.75.75 0 0 1-.6 1.2H4.5v3.25a.75.75 0 0 1-1.5 0v-11.25z";
    private static final String LOCK_ICON_PATH = "M4 6V4.5a4 4 0 1 1 8 0V6h.5A1.5 1.5 0 0 1 14 7.5v5a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 2 12.5v-5A1.5 1.5 0 0 1 3.5 6H4zm1.5 0h5V4.5a2.5 2.5 0 0 0-5 0V6z";

    private static final Duration PREVIEW_DEBOUNCE = Duration.millis(100);
    private static final int TOOLTIP_MIN_LENGTH = 40;
    private static final int TOOLTIP_MAX_LENGTH = 400;

    private static final Comparator<DeckSummary> DECK_ORDER = Comparator.comparing(DeckSummary::archived)
            .thenComparing(DeckSummary::name, String.CASE_INSENSITIVE_ORDER);

    private final DeckService deckService;
    private final WorkspaceService workspaceService;
    private final Navigator navigator;

    private final ObservableList<BrowserCardView> baseRows = FXCollections.observableArrayList();
    private final SortedList<BrowserCardView> sortedRows = new SortedList<>(baseRows);

    private final Set<CardStatus> selectedStatuses = EnumSet.noneOf(CardStatus.class);
    private final Set<CardScheduleState> selectedSchedules = EnumSet.noneOf(CardScheduleState.class);
    private final Set<CardFlag> selectedFlags = EnumSet.noneOf(CardFlag.class);
    private final Set<String> selectedTags = new LinkedHashSet<>();
    private final IntegerProperty selectionVersion = new SimpleIntegerProperty(0);

    @FXML
    private ResourceBundle resources;

    @FXML
    private Parent root;

    @FXML
    private Button backButton;

    @FXML
    private Label cardCountLabel;

    @FXML
    private Label selectionCountLabel;

    @FXML
    private MenuButton flagMenuButton;

    @FXML
    private Button editButton;

    @FXML
    private MenuButton moreActionsMenuButton;

    @FXML
    private MenuItem buryMenuItem;

    @FXML
    private MenuItem suspendMenuItem;

    @FXML
    private MenuItem activateMenuItem;

    @FXML
    private MenuItem setDueDateMenuItem;

    @FXML
    private MenuItem resetMenuItem;

    @FXML
    private MenuItem deleteMenuItem;

    @FXML
    private TextField searchField;

    @FXML
    private Button clearSearchButton;

    @FXML
    private ComboBox<DeckSummary> deckFilterCombo;

    @FXML
    private MenuButton statusFilterMenu;

    @FXML
    private MenuButton scheduleFilterMenu;

    @FXML
    private MenuButton flagFilterMenu;

    @FXML
    private MenuButton tagFilterMenu;

    @FXML
    private Button resetFiltersButton;

    @FXML
    private SplitPane contentSplitPane;

    @FXML
    private TableView<BrowserCardView> cardsTable;

    @FXML
    private TableColumn<BrowserCardView, BrowserCardView> frontColumn;

    @FXML
    private TableColumn<BrowserCardView, BrowserCardView> deckColumn;

    @FXML
    private TableColumn<BrowserCardView, LocalDate> dueColumn;

    @FXML
    private TableColumn<BrowserCardView, CardFlag> flagColumn;

    @FXML
    private TableColumn<BrowserCardView, CardType> typeColumn;

    @FXML
    private TableColumn<BrowserCardView, BrowserCardView> intervalColumn;

    @FXML
    private TableColumn<BrowserCardView, Integer> repetitionsColumn;

    @FXML
    private TableColumn<BrowserCardView, Integer> lapsesColumn;

    @FXML
    private TableColumn<BrowserCardView, Double> easeColumn;

    @FXML
    private Label tableEmptyTitleLabel;

    @FXML
    private Label tableEmptySubtitleLabel;

    @FXML
    private VBox previewContentBox;

    @FXML
    private WebView previewWebView;

    @FXML
    private ScrollPane previewTagsScrollPane;

    @FXML
    private StackPane previewTagsBox;

    @FXML
    private HBox previewTagsContainer;

    @FXML
    private Label previewEmptyTagsLabel;

    @FXML
    private VBox previewEmptyBox;

    @FXML
    private Label previewEmptyTitleLabel;

    @FXML
    private Label previewEmptySubtitleLabel;

    private ContextMenu rowContextMenu;
    private String selectedDeckId;
    private boolean includeUntagged;
    private boolean updatingControls;
    private boolean restoringSelection;
    private LocalDate cachedLogicalToday = LocalDate.now();
    private CardSummary previewedCard;

    BrowserController(DeckService deckService, WorkspaceService workspaceService, Navigator navigator) {
        this.deckService = Objects.requireNonNull(deckService, "Deck service must not be null");
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @Override
    public void onWorkspaceChanged(WorkspaceEvent event) {
        if (event == null) {
            return;
        }
        Platform.runLater(() -> handleWorkspaceEvent(event));
    }

    @FXML
    private void initialize() {
        bindManagedVisibility();

        previewTagsBox.prefHeightProperty().bind(
                previewContentBox.heightProperty().multiply(0.08).map(h -> Math.clamp(h.doubleValue(), 32.0, 44.0)));
        previewTagsBox.maxHeightProperty().bind(previewTagsBox.prefHeightProperty());
        previewContentBox.heightProperty().addListener((_, _, height) -> {
            double h = height.doubleValue();
            previewTagsBox.pseudoClassStateChanged(COMPACT_TAGS_PSEUDO, h > 0.0 && h < 715.0);
        });

        populateFlagItems(flagMenuButton.getItems());
        buildRowContextMenu();
        configureDeckCombo();
        configureStaticFilterMenus();
        configureTable();
        configureHeaderColumnsContextMenu();
        configureDeselectOutsideTable();
        configureSplitPaneDividerBehavior();
        configureSearchField();
        configureTooltipsAndMenuTexts();
        configureMoreActionsPopupAlignment();
        registerShortcuts();
        registerObserverLifecycle();
        refreshAll(true);
        AnimationHelper.playEntrance(root, contentSplitPane);
    }

    /**
     * Restricts the browser view to the specified deck and selects it in the deck
     * filter selector. Falls back to all decks if the identifier no longer exists.
     *
     * @param deckId target deck identifier (must not be {@code null} or blank)
     */
    public void loadDeck(String deckId) {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        String normalizedId = deckId.strip();
        Optional<DeckSummary> match = findDeckInCombo(normalizedId);
        if (match.isEmpty()) {
            LOG.warn("Requested deck {} not found when opening browser; falling back to all decks", normalizedId);
            setSelectedDeckProgrammatically(null);
            refreshTagsAndRows();
            Platform.runLater(() -> {
                if (root.getScene() != null) {
                    DialogHelper.showError(root, resources, "error.deck_not_found");
                }
            });
            return;
        }
        setSelectedDeckProgrammatically(match.get());
        refreshTagsAndRows();
    }

    @FXML
    private void handleBack() {
        navigator.goTo(Screen.MAIN);
    }

    /**
     * <p>
     * Requirements: REQ-07, REQ-08.
     * </p>
     */
    @FXML
    private void handleEdit() {
        List<BrowserCardView> selected = getSelectedCardsSnapshot();
        if (selected.size() != 1) {
            return;
        }
        CardSummary card = selected.getFirst().card();
        navigator.openModal(Screen.CARD_EDITOR,
                (CardEditorController controller) -> controller.loadForEdit(card.deckId(), card.id()));
    }

    /**
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @FXML
    private void handleBury() {
        executeBatchAction("bury", deckService::buryCards);
    }

    /**
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @FXML
    private void handleSuspend() {
        executeBatchAction("suspend", deckService::suspendCards);
    }

    /**
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @FXML
    private void handleActivate() {
        executeBatchAction("activate", deckService::activateCards);
    }

    /**
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @FXML
    private void handleSetDueDate() {
        List<BrowserCardView> selected = getSelectedCardsSnapshot();
        if (selected.isEmpty()) {
            return;
        }
        Optional<Integer> daysFromToday = DialogHelper.promptDueDays(root, resources,
                StudyService.MAX_DUE_DATE_OFFSET_DAYS);
        if (daysFromToday.isEmpty()) {
            return;
        }
        int offset = daysFromToday.get();
        List<CardRef> refs = toCardRefs(selected);
        try {
            deckService.setCardsDueDate(refs, offset);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to override due date by {} day(s) for {} card(s)", offset, refs.size(), e);
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @FXML
    private void handleReset() {
        List<BrowserCardView> selected = getSelectedCardsSnapshot();
        if (selected.isEmpty()) {
            return;
        }
        int count = selected.size();
        boolean confirmed = count == 1
                ? DialogHelper.confirm(root, resources, "browser.dialog.reset.title",
                        "browser.dialog.reset.message_one")
                : DialogHelper.confirm(root, resources, "browser.dialog.reset.title",
                        "browser.dialog.reset.message_many", count);
        if (!confirmed) {
            return;
        }
        List<CardRef> refs = toCardRefs(selected);
        try {
            deckService.resetCards(refs);
            showCountToast(count, "browser.toast.reset_one", "browser.toast.reset_many");
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to reset progress for {} card(s)", count, e);
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * <p>
     * Requirements: REQ-08.
     * </p>
     */
    @FXML
    private void handleDelete() {
        List<BrowserCardView> selected = getSelectedCardsSnapshot();
        if (selected.isEmpty()) {
            return;
        }
        int count = selected.size();
        boolean confirmed = count == 1
                ? DialogHelper.confirm(root, resources, "browser.dialog.delete.title",
                        "browser.dialog.delete.message_one")
                : DialogHelper.confirm(root, resources, "browser.dialog.delete.title",
                        "browser.dialog.delete.message_many", count);
        if (!confirmed) {
            return;
        }
        List<CardRef> refs = toCardRefs(selected);
        try {
            deckService.deleteCards(refs);
            showCountToast(count, "browser.toast.deleted_one", "browser.toast.deleted_many");
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to delete {} card(s)", count, e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleClearSearch() {
        if (searchField.getText() != null && !searchField.getText().isEmpty()) {
            searchField.clear();
        }
    }

    @FXML
    private void handleResetFilters() {
        updatingControls = true;
        try {
            selectedDeckId = null;
            selectedStatuses.clear();
            selectedSchedules.clear();
            selectedFlags.clear();
            selectedTags.clear();
            includeUntagged = false;

            searchField.clear();
            clearSearchButton.setVisible(false);
            deckFilterCombo.setValue(null);
            uncheckAll(statusFilterMenu);
            uncheckAll(scheduleFilterMenu);
            uncheckAll(flagFilterMenu);
        } finally {
            updatingControls = false;
        }
        refreshAll(false);
    }

    /**
     * Subscribes to workspace updates while the root node is attached to a scene
     * and cancels pending debounced tasks upon detachment.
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
                AnimationHelper.cancelDelayed(previewWebView);
                setResizeTargetsMouseTransparent(false);
            }
        });
    }

    /**
     * Dispatches pull-based refreshes on the JavaFX Application Thread according to
     * the incoming workspace event category and active deck filter.
     *
     * @param event received workspace event
     */
    private void handleWorkspaceEvent(WorkspaceEvent event) {
        if (root.getScene() == null) {
            return;
        }
        WorkspaceEventType type = event.type();
        if (type == WorkspaceEventType.CARDS_CHANGED) {
            if (event.affectsDeck(selectedDeckId)) {
                refreshTagsAndRows();
            }
            return;
        }
        refreshAll(true);
    }

    /**
     * Reloads deck choices (when requested), available tags, logical study date,
     * table rows, filter badges, and selection state.
     *
     * @param reloadDecks {@code true} to re-query deck summaries into the deck
     *                    selector
     */
    private void refreshAll(boolean reloadDecks) {
        if (reloadDecks) {
            refreshDeckFilterCombo();
        }
        refreshTagsAndRows();
    }

    /**
     * Reloads available tags for the current deck scope, refreshes filter badges,
     * and updates table rows and counters.
     */
    private void refreshTagsAndRows() {
        refreshTagFilterMenu();
        updateAllFilterBadges();
        refreshCardRows();
    }

    /**
     * Binds {@code managedProperty} to {@code visibleProperty} on nodes whose
     * layout space must collapse cleanly when hidden.
     */
    private void bindManagedVisibility() {
        Node[] nodes = { selectionCountLabel, previewContentBox, previewEmptyBox, previewTagsScrollPane,
                previewEmptyTagsLabel };
        for (Node node : nodes) {
            node.managedProperty().bind(node.visibleProperty());
        }
    }

    /**
     * Configures the deck scope combo box with localized rendering and archived
     * deck padlock icons.
     */
    private void configureDeckCombo() {
        deckFilterCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(DeckSummary deck) {
                return deck == null ? resources.getString("browser.filter.all_decks") : deck.name();
            }

            @Override
            public DeckSummary fromString(String value) {
                return null;
            }
        });
        deckFilterCombo.setCellFactory(_ -> createDeckListCell());
        deckFilterCombo.setButtonCell(createDeckListCell());
        deckFilterCombo.valueProperty().addListener((_, oldVal, newVal) -> {
            if (updatingControls || Objects.equals(oldVal, newVal)) {
                return;
            }
            selectedDeckId = newVal == null ? null : newVal.id();
            refreshTagsAndRows();
        });
    }

    /**
     * Refreshes the deck selector items while preserving {@link #selectedDeckId} by
     * identifier, falling back to all decks if the selected deck disappeared.
     */
    private void refreshDeckFilterCombo() {
        List<DeckSummary> decks = deckService.getDecks(true).stream().sorted(DECK_ORDER).toList();
        DeckSummary restoredSelection = null;
        if (selectedDeckId != null) {
            for (DeckSummary deck : decks) {
                if (deck.id().equals(selectedDeckId)) {
                    restoredSelection = deck;
                    break;
                }
            }
            if (restoredSelection == null) {
                selectedDeckId = null;
            }
        }

        updatingControls = true;
        try {
            deckFilterCombo.getItems().clear();
            deckFilterCombo.getItems().add(null);
            deckFilterCombo.getItems().addAll(decks);
            deckFilterCombo.setValue(restoredSelection);
        } finally {
            updatingControls = false;
        }
    }

    /**
     * Updates {@link #selectedDeckId} and the combo box selection without firing a
     * redundant listener reload.
     *
     * @param deck target deck summary, or {@code null} for all decks
     */
    private void setSelectedDeckProgrammatically(DeckSummary deck) {
        updatingControls = true;
        try {
            selectedDeckId = deck == null ? null : deck.id();
            deckFilterCombo.setValue(deck);
        } finally {
            updatingControls = false;
        }
    }

    /**
     * Populates the fixed multi-select filter menus for card lifecycle status,
     * schedule phase, and visual flags.
     * 
     * <p>
     * Requirements: REQ-08, REQ-17.
     * </p>
     * 
     */
    private void configureStaticFilterMenus() {
        statusFilterMenu.getItems().setAll(
                createEnumFilterItem(CardStatus.ACTIVE, "browser.filter.status.active", null, selectedStatuses),
                createEnumFilterItem(CardStatus.SUSPENDED, "browser.filter.status.suspended", null, selectedStatuses),
                createEnumFilterItem(CardStatus.BURIED, "browser.filter.status.buried", null, selectedStatuses));
        scheduleFilterMenu.getItems().setAll(
                createEnumFilterItem(CardScheduleState.NEW, "browser.filter.schedule.new", null, selectedSchedules),
                createEnumFilterItem(CardScheduleState.OVERDUE, "browser.filter.schedule.overdue", null,
                        selectedSchedules),
                createEnumFilterItem(CardScheduleState.DUE_TODAY, "browser.filter.schedule.due_today", null,
                        selectedSchedules),
                createEnumFilterItem(CardScheduleState.SCHEDULED, "browser.filter.schedule.scheduled", null,
                        selectedSchedules));

        flagFilterMenu.getItems().clear();
        for (CardFlag flag : CardFlag.values()) {
            flagFilterMenu.getItems()
                    .add(createEnumFilterItem(flag, flagLabelKey(flag), createFlagIcon(flag), selectedFlags));
        }
    }

    /**
     * Builds a single multi-select {@link CheckMenuItem} bound to an enum filter
     * set.
     *
     * @param <E>       enum filter type
     * @param value     enum constant toggled by the menu item
     * @param labelKey  i18n key for the menu label
     * @param graphic   optional menu icon node
     * @param targetSet backing filter set updated on toggle
     * @return configured {@link CheckMenuItem}
     */
    private <E extends Enum<E>> CheckMenuItem createEnumFilterItem(E value, String labelKey, Node graphic,
            Set<E> targetSet) {
        CheckMenuItem item = new CheckMenuItem(resources.getString(labelKey), graphic);
        item.setMnemonicParsing(false);
        item.selectedProperty().addListener((_, oldVal, newVal) -> {
            if (updatingControls || Objects.equals(oldVal, newVal)) {
                return;
            }
            if (Boolean.TRUE.equals(newVal)) {
                targetSet.add(value);
            } else {
                targetSet.remove(value);
            }
            updateAllFilterBadges();
            refreshCardRows();
        });
        return item;
    }

    /**
     * Rebuilds the dynamic tag filter menu for the current deck scope while pruning
     * previously selected tags that no longer exist in scope.
     * 
     * <p>
     * Requirements: REQ-08, REQ-17.
     * </p>
     * 
     */
    private void refreshTagFilterMenu() {
        List<String> availableTags;
        try {
            availableTags = deckService.getAvailableTags(selectedDeckId);
        } catch (ValidationException e) {
            LOG.warn("Unable to load tags for deck {}; falling back to all decks", selectedDeckId, e);
            setSelectedDeckProgrammatically(null);
            refreshDeckFilterCombo();
            availableTags = loadAllTagsSafely();
        }
        selectedTags.retainAll(new HashSet<>(availableTags));

        updatingControls = true;
        try {
            tagFilterMenu.getItems().clear();
            CheckMenuItem untaggedItem = new CheckMenuItem(resources.getString("browser.filter.tag.untagged"));
            untaggedItem.setMnemonicParsing(false);
            untaggedItem.setSelected(includeUntagged);
            untaggedItem.selectedProperty().addListener((_, oldVal, newVal) -> {
                if (updatingControls || Objects.equals(oldVal, newVal)) {
                    return;
                }
                includeUntagged = Boolean.TRUE.equals(newVal);
                updateAllFilterBadges();
                refreshCardRows();
            });
            tagFilterMenu.getItems().addAll(untaggedItem, new SeparatorMenuItem());

            if (availableTags.isEmpty()) {
                MenuItem emptyItem = new MenuItem(resources.getString("browser.filter.tag.empty"));
                emptyItem.setDisable(true);
                tagFilterMenu.getItems().add(emptyItem);
            } else {
                for (String tag : availableTags) {
                    tagFilterMenu.getItems().add(createTagFilterItem(tag));
                }
            }
        } finally {
            updatingControls = false;
        }
    }

    /**
     * Creates a single case-sensitive tag filter menu item preserving underscores
     * verbatim.
     *
     * @param tag tag string value
     * @return configured {@link CheckMenuItem}
     */
    private CheckMenuItem createTagFilterItem(String tag) {
        CheckMenuItem item = new CheckMenuItem(tag);
        item.setMnemonicParsing(false);
        item.setSelected(selectedTags.contains(tag));
        item.selectedProperty().addListener((_, oldVal, newVal) -> {
            if (updatingControls || Objects.equals(oldVal, newVal)) {
                return;
            }
            if (Boolean.TRUE.equals(newVal)) {
                selectedTags.add(tag);
            } else {
                selectedTags.remove(tag);
            }
            updateAllFilterBadges();
            refreshCardRows();
        });
        return item;
    }

    /**
     * Queries tags across the entire workspace after a deck-scope fallback.
     *
     * @return sorted distinct workspace tags, or empty list if unreachable
     */
    private List<String> loadAllTagsSafely() {
        try {
            return deckService.getAvailableTags(null);
        } catch (ValidationException ex) {
            LOG.error("Unexpected failure loading workspace tags", ex);
            return List.of();
        }
    }

    /**
     * Updates active filter counts, teal highlight styling on filter buttons, and
     * the enabled state of the reset filters button.
     */
    private void updateAllFilterBadges() {
        updateFilterButton(statusFilterMenu, "browser.filter.status", selectedStatuses.size());
        updateFilterButton(scheduleFilterMenu, "browser.filter.schedule", selectedSchedules.size());
        updateFilterButton(flagFilterMenu, "browser.filter.flag", selectedFlags.size());
        int tagCount = selectedTags.size() + (includeUntagged ? 1 : 0);
        updateFilterButton(tagFilterMenu, "browser.filter.tag", tagCount);
        resetFiltersButton.setDisable(!hasAnyFilter());
    }

    /**
     * Updates a single filter {@link MenuButton} label and active teal highlight
     * without changing its width.
     *
     * @param button  target filter button
     * @param baseKey i18n key for the base label
     * @param count   number of active selections in this filter group
     */
    private void updateFilterButton(MenuButton button, String baseKey, int count) {
        button.setText(resources.getString(baseKey));
        button.getStyleClass().remove(FILTER_ACTIVE_CLASS);
        if (count > 0) {
            button.getStyleClass().add(FILTER_ACTIVE_CLASS);
        }
    }

    /**
     * Unchecks all {@link CheckMenuItem} entries inside a filter menu without
     * altering separators or informational items.
     *
     * @param menu filter menu to clear
     */
    private static void uncheckAll(MenuButton menu) {
        for (MenuItem item : menu.getItems()) {
            if (item instanceof CheckMenuItem checkItem) {
                checkItem.setSelected(false);
            }
        }
    }

    /**
     * Configures the search input with immediate clear-button toggling and instant
     * filtering on every text change or Enter key press.
     */
    private void configureSearchField() {
        searchField.textProperty().addListener((_, oldVal, newVal) -> {
            if (updatingControls || Objects.equals(oldVal, newVal)) {
                return;
            }
            boolean hasText = newVal != null && !newVal.isEmpty();
            if (hasText) {
                AnimationHelper.showWithFade(clearSearchButton);
            } else {
                clearSearchButton.setVisible(false);
            }
            updateAllFilterBadges();
            refreshCardRows();
        });
        searchField.setOnAction(_ -> refreshCardRows());
    }

    /**
     * Configures the {@link TableView} with {@link SortedList} backing, multiple
     * selection, hybrid resize policy (filling available width while allowing
     * horizontal scrolling when narrow), state-styled rows, contextual row menu,
     * double-click editing, and typed column cell factories.
     */
    private void configureTable() {
        sortedRows.comparatorProperty().bind(cardsTable.comparatorProperty());
        cardsTable.setItems(sortedRows);
        cardsTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        cardsTable.setRowFactory(_ -> createCardRow());
        cardsTable.setColumnResizePolicy(features -> {
            if (features.getColumn() != null) {
                return TableView.UNCONSTRAINED_RESIZE_POLICY.call(features);
            }
            fitFlexibleColumn();
            return true;
        });

        frontColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        frontColumn.setComparator(
                Comparator.comparing(item -> normalizeSingleLine(item.card().front()), String.CASE_INSENSITIVE_ORDER));
        frontColumn.setCellFactory(_ -> createFrontCell());

        deckColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        deckColumn.setComparator(Comparator.comparing(BrowserCardView::deckName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(item -> normalizeSingleLine(item.card().front()), String.CASE_INSENSITIVE_ORDER));
        deckColumn.setCellFactory(_ -> createDeckCell());

        dueColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().dueDate()));
        dueColumn.setComparator(this::compareDueDates);
        dueColumn.setCellFactory(_ -> createDueCell());

        flagColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().flag()));
        flagColumn.setComparator(Comparator
                .comparingInt(flag -> flag == null || flag == CardFlag.NONE ? Integer.MAX_VALUE : flag.ordinal()));
        flagColumn.setCellFactory(_ -> createFlagCell());

        typeColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().card().type()));
        typeColumn.setCellFactory(_ -> createTypeCell());

        intervalColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue()));
        intervalColumn.setComparator(Comparator.comparingInt(item -> item.isNew() ? -1 : item.intervalDays()));
        intervalColumn.setCellFactory(_ -> createIntervalCell());

        repetitionsColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().repetitions()));
        lapsesColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().lapses()));
        easeColumn.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(data.getValue().easeFactor()));
        easeColumn.setCellFactory(_ -> createEaseCell());

        cardsTable.getSortOrder()
                .addListener((ListChangeListener<TableColumn<BrowserCardView, ?>>) _ -> updateSortedColumnClasses());
        installColumnHeaderTooltip(repetitionsColumn, "browser.col.repetitions.tooltip");
        installColumnHeaderTooltip(lapsesColumn, "browser.col.lapses.tooltip");
        installColumnHeaderTooltip(easeColumn, "browser.col.ease.tooltip");
        configureEdgeColumnListeners();

        cardsTable.getSelectionModel().getSelectedItems().addListener((ListChangeListener<BrowserCardView>) _ -> {
            if (!restoringSelection) {
                updateSelectionAndActions();
            }
        });
    }

    /**
     * Attaches a right-click column-visibility menu across the entire table header
     * bar once the table skin is installed.
     */
    private void configureHeaderColumnsContextMenu() {
        List<TableColumn<BrowserCardView, ?>> fixedColumns = List.copyOf(cardsTable.getColumns());
        ContextMenu columnsMenu = buildColumnsVisibilityMenu(fixedColumns);
        Runnable attach = () -> Platform.runLater(() -> {
            Node headerBackground = cardsTable.lookup(".column-header-background");
            if (headerBackground != null) {
                headerBackground.setOnContextMenuRequested(event -> {
                    updateLastVisibleColumnGuard(columnsMenu, fixedColumns);
                    columnsMenu.show(headerBackground, event.getScreenX(), event.getScreenY());
                    event.consume();
                });
            }
        });
        if (cardsTable.getSkin() != null) {
            attach.run();
        }
        cardsTable.skinProperty().addListener((_, _, skin) -> {
            if (skin != null) {
                attach.run();
            }
        });
    }

    /**
     * Tracks column reordering and visibility changes so the rightmost visible
     * column suppresses its vertical divider and the flexible column fills spare
     * space without blocking horizontal scrolling.
     */
    private void configureEdgeColumnListeners() {
        cardsTable.getColumns().addListener((ListChangeListener<TableColumn<BrowserCardView, ?>>) _ -> {
            updateLastVisibleColumnClass();
            Platform.runLater(this::fitFlexibleColumn);
        });
        for (TableColumn<BrowserCardView, ?> column : cardsTable.getColumns()) {
            column.visibleProperty().addListener((_, _, _) -> {
                updateLastVisibleColumnClass();
                Platform.runLater(this::fitFlexibleColumn);
            });
        }
        updateLastVisibleColumnClass();
    }

    /**
     * Marks only the rightmost currently visible column so its right divider never
     * doubles against the table border or scrollbar edge.
     */
    private void updateLastVisibleColumnClass() {
        TableColumn<BrowserCardView, ?> lastVisible = null;
        for (TableColumn<BrowserCardView, ?> column : cardsTable.getColumns()) {
            column.getStyleClass().remove(LAST_COL_CLASS);
            if (column.isVisible()) {
                lastVisible = column;
            }
        }
        if (lastVisible != null) {
            lastVisible.getStyleClass().add(LAST_COL_CLASS);
        }
    }

    /**
     * Expands the primary flexible column ({@code Fronte} when visible, otherwise
     * the first visible non-flag column) to consume unused horizontal space while
     * clamping at its {@code minWidth} so horizontal scrolling activates whenever
     * columns exceed the viewport.
     */
    private void fitFlexibleColumn() {
        Node clippedContainer = cardsTable.lookup(".virtual-flow > .clipped-container");
        double available = clippedContainer != null && clippedContainer.getLayoutBounds().getWidth() > 0.0
                ? clippedContainer.getLayoutBounds().getWidth()
                : cardsTable.getWidth() - 2.0;
        if (available <= 0.0) {
            return;
        }

        TableColumn<BrowserCardView, ?> flexColumn = resolveFlexibleColumn();
        if (flexColumn == null) {
            return;
        }

        double otherWidth = 0.0;
        for (TableColumn<BrowserCardView, ?> column : cardsTable.getColumns()) {
            if (column.isVisible() && column != flexColumn) {
                otherWidth += column.getWidth();
            }
        }
        double target = Math.max(flexColumn.getMinWidth(), available - otherWidth - 2.0);
        double delta = target - flexColumn.getWidth();
        if (Math.abs(delta) >= 0.25) {
            cardsTable.resizeColumn(flexColumn, delta);
        }
    }

    /**
     * Chooses the visible column that should absorb extra horizontal width.
     *
     * @return flexible {@link TableColumn}, or {@code null} if no column is visible
     */
    private TableColumn<BrowserCardView, ?> resolveFlexibleColumn() {
        if (frontColumn.isVisible()) {
            return frontColumn;
        }
        TableColumn<BrowserCardView, ?> fallback = null;
        for (TableColumn<BrowserCardView, ?> column : cardsTable.getColumns()) {
            if (!column.isVisible()) {
                continue;
            }
            if (column != flagColumn) {
                return column;
            }
            fallback = column;
        }
        return fallback;
    }

    /**
     * Clears table selection when primary-clicking anywhere outside the table,
     * header action controls, and the active preview pane.
     */
    private void configureDeselectOutsideTable() {
        root.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || cardsTable.getSelectionModel().isEmpty()) {
                return;
            }
            if (!(event.getTarget() instanceof Node target)) {
                return;
            }
            if (isInsideKeepSelectionZone(target)) {
                return;
            }
            cardsTable.getSelectionModel().clearSelection();
        });
    }

    /**
     * Suppresses mouse hit-testing on the table and preview WebView while the
     * split-pane divider is being dragged so adjacent scrollbars and embedded web
     * content cannot interfere with resizing.
     */
    private void configureSplitPaneDividerBehavior() {
        Runnable attach = () -> Platform.runLater(this::attachSplitDividerDragGuard);
        if (contentSplitPane.getSkin() != null) {
            attach.run();
        }
        contentSplitPane.skinProperty().addListener((_, _, skin) -> {
            if (skin != null) {
                attach.run();
            }
        });
    }

    /**
     * Attaches the pressed-state listener to the split-pane divider at most once
     * per skin instance.
     */
    private void attachSplitDividerDragGuard() {
        Node divider = contentSplitPane.lookup(".split-pane-divider");
        if (divider == null || divider.getProperties().putIfAbsent(DIVIDER_GUARD_KEY, Boolean.TRUE) != null) {
            return;
        }
        divider.pressedProperty()
                .addListener((_, _, pressed) -> onSplitDividerPressedChanged(Boolean.TRUE.equals(pressed)));
    }

    /**
     * Suppresses mouse hit-testing and transient horizontal-scrollbar flicker while
     * the split-pane divider is dragged, then settles column widths and scrollbar
     * visibility once released.
     *
     * @param dragging {@code true} when the divider press begins, {@code false} on
     *                 release
     */
    private void onSplitDividerPressedChanged(boolean dragging) {
        setResizeTargetsMouseTransparent(dragging);
        if (dragging) {
            if (!isHorizontalScrollBarVisible()) {
                cardsTable.pseudoClassStateChanged(RESIZING_SPLIT_PSEUDO, true);
            }
            return;
        }
        cardsTable.pseudoClassStateChanged(RESIZING_SPLIT_PSEUDO, false);
        Platform.runLater(() -> {
            fitFlexibleColumn();
            cardsTable.requestLayout();
        });
    }

    /**
     * Checks whether the table's horizontal scrollbar is currently visible.
     *
     * @return {@code true} if the horizontal scrollbar is shown
     */
    private boolean isHorizontalScrollBarVisible() {
        Node hbar = cardsTable.lookup(".virtual-flow > .scroll-bar:horizontal");
        return hbar != null && hbar.isVisible();
    }

    /**
     * Toggles mouse transparency on {@link #cardsTable} and {@link #previewWebView}
     * during split-pane resizing and ensures the resizing pseudo-class is cleared
     * when leaving drag mode.
     *
     * @param transparent {@code true} to bypass hit-testing while dragging,
     *                    {@code false} to restore normal interaction
     */
    private void setResizeTargetsMouseTransparent(boolean transparent) {
        cardsTable.setMouseTransparent(transparent);
        previewWebView.setMouseTransparent(transparent);
        if (!transparent) {
            cardsTable.pseudoClassStateChanged(RESIZING_SPLIT_PSEUDO, false);
        }
    }

    /**
     * Checks whether {@code target} belongs to the {@link #contentSplitPane}
     * divider or its grabber handle.
     *
     * @param target hit scene node
     * @return {@code true} if the node lies inside the split-pane divider
     */
    private boolean isInsideSplitDivider(Node target) {
        Node current = target;
        while (current != null && current != contentSplitPane) {
            if (current.getStyleClass().contains("split-pane-divider")) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    /**
     * Returns whether {@code target} lies inside a region where clicking must keep
     * the current selection intact (table rows, split-pane divider, header actions,
     * filter bar controls, or active preview).
     *
     * @param target hit scene node
     * @return {@code true} to preserve selection, {@code false} to clear it
     */
    private boolean isInsideKeepSelectionZone(Node target) {
        if (isDescendantOfAny(target, cardsTable, flagMenuButton, editButton, moreActionsMenuButton, searchField,
                clearSearchButton, deckFilterCombo, statusFilterMenu, scheduleFilterMenu, flagFilterMenu, tagFilterMenu,
                resetFiltersButton)) {
            return true;
        }
        if (isInsideSplitDivider(target)) {
            return true;
        }
        return previewContentBox.isVisible() && isDescendantOf(target, previewContentBox);
    }

    /**
     * Checks whether {@code node} belongs to the subtree of any candidate ancestor.
     *
     * @param node      hit node
     * @param ancestors candidate ancestor nodes
     * @return {@code true} if any ancestor contains {@code node}
     */
    private static boolean isDescendantOfAny(Node node, Node... ancestors) {
        for (Node ancestor : ancestors) {
            if (isDescendantOf(node, ancestor)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether {@code node} is {@code ancestor} itself or nested inside it.
     *
     * @param node     hit node
     * @param ancestor candidate ancestor node
     * @return {@code true} if {@code node} belongs to {@code ancestor}'s subtree
     */
    private static boolean isDescendantOf(Node node, Node ancestor) {
        Node current = node;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    /**
     * Builds the header context menu with check items bidirectionally bound to each
     * column's visibility property.
     *
     * @param columns columns in fixed declaration order
     * @return configured {@link ContextMenu}
     */
    private static ContextMenu buildColumnsVisibilityMenu(List<TableColumn<BrowserCardView, ?>> columns) {
        ContextMenu menu = new ContextMenu();
        for (TableColumn<BrowserCardView, ?> column : columns) {
            CheckMenuItem item = new CheckMenuItem(resolveColumnTitle(column));
            item.setMnemonicParsing(false);
            item.selectedProperty().bindBidirectional(column.visibleProperty());
            menu.getItems().add(item);
        }
        return menu;
    }

    private static String resolveColumnTitle(TableColumn<?, ?> column) {
        if (column.getText() != null && !column.getText().isEmpty()) {
            return column.getText();
        }
        return column.getGraphic() instanceof Label label ? label.getText() : "";
    }

    /**
     * Prevents hiding the final remaining visible column by disabling its menu
     * entry when only one column is currently shown.
     *
     * @param menu    column visibility menu
     * @param columns columns matching menu items by index
     */
    private static void updateLastVisibleColumnGuard(ContextMenu menu, List<TableColumn<BrowserCardView, ?>> columns) {
        long visibleCount = columns.stream().filter(TableColumn::isVisible).count();
        List<MenuItem> items = menu.getItems();
        for (int i = 0; i < columns.size() && i < items.size(); i++) {
            boolean lockItem = visibleCount <= 1 && columns.get(i).isVisible();
            items.get(i).setDisable(lockItem);
        }
    }

    /**
     * Creates a single {@link TableRow} applying status and contiguous-selection
     * pseudo-classes, empty-row deselection, double-click editing, and the shared
     * right-click context menu on non-empty rows.
     *
     * @return configured table row
     */
    private TableRow<BrowserCardView> createCardRow() {
        TableRow<BrowserCardView> row = new TableRow<>() {
            @Override
            protected void updateItem(BrowserCardView item, boolean empty) {
                super.updateItem(item, empty);
                boolean suspended = !empty && item != null && item.status() == CardStatus.SUSPENDED;
                boolean buried = !empty && item != null && item.status() == CardStatus.BURIED;
                pseudoClassStateChanged(SUSPENDED_PSEUDO, suspended);
                pseudoClassStateChanged(BURIED_PSEUDO, buried);
                setContextMenu(empty || item == null ? null : rowContextMenu);
                applySelectionEdgePseudoClasses(this);
            }
        };
        row.selectedProperty().addListener((_, _, _) -> applySelectionEdgePseudoClasses(row));
        row.indexProperty().addListener((_, _, _) -> applySelectionEdgePseudoClasses(row));
        selectionVersion.addListener((_, _, _) -> applySelectionEdgePseudoClasses(row));
        row.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY) {
                return;
            }
            if (row.isEmpty()) {
                if (!event.isControlDown() && !event.isShiftDown()) {
                    cardsTable.getSelectionModel().clearSelection();
                }
                return;
            }
            if (event.getClickCount() == 2) {
                handleEdit();
            }
        });
        return row;
    }

    /**
     * Highlights only the outer top and bottom borders of contiguous selected row
     * runs so adjacent selected rows never produce doubled border thickness.
     *
     * @param row target table row
     */
    private void applySelectionEdgePseudoClasses(TableRow<BrowserCardView> row) {
        boolean selected = !row.isEmpty() && row.isSelected();
        int idx = row.getIndex();
        TableView.TableViewSelectionModel<BrowserCardView> selectionModel = cardsTable.getSelectionModel();
        boolean topEdge = selected && (idx <= 0 || !selectionModel.isSelected(idx - 1));
        boolean bottomEdge = selected && (idx >= sortedRows.size() - 1 || !selectionModel.isSelected(idx + 1));
        row.pseudoClassStateChanged(SELECTED_TOP_PSEUDO, topEdge);
        row.pseudoClassStateChanged(SELECTED_BOTTOM_PSEUDO, bottomEdge);
    }

    /**
     * Builds the shared right-click context menu mirroring header actions, binding
     * each item's disabled state directly to its header counterpart.
     */
    private void buildRowContextMenu() {
        MenuItem ctxEdit = new MenuItem(ShortcutRegistry.withShortcut(resources.getString("browser.action.edit"),
                ShortcutRegistry.BROWSER_EDIT));
        ctxEdit.disableProperty().bind(editButton.disableProperty());
        ctxEdit.setOnAction(_ -> handleEdit());

        Menu ctxFlag = new Menu(ShortcutRegistry.withShortcut(resources.getString("browser.filter.flag"),
                ShortcutRegistry.BROWSER_FLAG));
        populateFlagItems(ctxFlag.getItems());
        ctxFlag.disableProperty().bind(flagMenuButton.disableProperty());

        MenuItem ctxBury = createBoundActionItem("browser.action.bury", ShortcutRegistry.BROWSER_BURY, buryMenuItem,
                this::handleBury, false);
        MenuItem ctxSuspend = createBoundActionItem("browser.action.suspend", ShortcutRegistry.BROWSER_SUSPEND,
                suspendMenuItem, this::handleSuspend, false);
        MenuItem ctxActivate = createBoundActionItem("browser.action.activate", ShortcutRegistry.BROWSER_ACTIVATE,
                activateMenuItem, this::handleActivate, false);
        MenuItem ctxSetDue = createBoundActionItem("browser.action.set_due_date", ShortcutRegistry.BROWSER_SET_DUE_DATE,
                setDueDateMenuItem, this::handleSetDueDate, false);
        MenuItem ctxReset = createBoundActionItem("browser.action.reset", ShortcutRegistry.BROWSER_RESET, resetMenuItem,
                this::handleReset, true);
        MenuItem ctxDelete = createBoundActionItem("browser.action.delete", ShortcutRegistry.BROWSER_DELETE,
                deleteMenuItem, this::handleDelete, true);

        rowContextMenu = new ContextMenu(ctxEdit, ctxFlag, new SeparatorMenuItem(), ctxBury, ctxSuspend, ctxActivate,
                ctxSetDue, new SeparatorMenuItem(), ctxReset, ctxDelete);
    }

    /**
     * Creates a context menu item synchronized with its matching header menu item's
     * disabled state.
     *
     * @param textKey    i18n label key
     * @param shortcut   shortcut hint appended to the label
     * @param headerItem corresponding header menu item
     * @param action     handler executed on activation
     * @param danger     {@code true} to apply destructive styling
     * @return configured {@link MenuItem}
     */
    private MenuItem createBoundActionItem(String textKey, KeyCombination shortcut, MenuItem headerItem,
            Runnable action, boolean danger) {
        MenuItem item = new MenuItem(ShortcutRegistry.withShortcut(resources.getString(textKey), shortcut));
        item.setMnemonicParsing(false);
        item.disableProperty().bind(headerItem.disableProperty());
        if (danger) {
            item.getStyleClass().add(DANGER_MENU_ITEM_CLASS);
        }
        item.setOnAction(_ -> action.run());
        return item;
    }

    /**
     * Populates a menu item list with all {@link CardFlag} options and color
     * swatches.
     *
     * @param target menu item list to populate
     */
    private void populateFlagItems(List<MenuItem> target) {
        target.clear();
        for (CardFlag flag : CardFlag.values()) {
            MenuItem item = new MenuItem(resources.getString(flagLabelKey(flag)), createFlagIcon(flag));
            item.setMnemonicParsing(false);
            item.setOnAction(_ -> applyFlagToSelection(flag));
            target.add(item);
        }
    }

    /**
     * Replaces the column's plain title text with an equivalent graphic
     * {@link Label} carrying a localized tooltip, avoiding fragile skin lookups
     * when hidden columns are shown or reordered.
     *
     * @param column     target table column
     * @param tooltipKey i18n key for the tooltip text
     */
    private void installColumnHeaderTooltip(TableColumn<?, ?> column, String tooltipKey) {
        Tooltip tooltip = new Tooltip(resources.getString(tooltipKey));
        tooltip.setShowDelay(Duration.millis(400));

        Label headerLabel = new Label(column.getText());
        headerLabel.setMnemonicParsing(false);
        headerLabel.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        headerLabel.setAlignment(Pos.CENTER);
        headerLabel.setTooltip(tooltip);

        column.setText(null);
        column.setGraphic(headerLabel);
    }

    /**
     * Installs localized tooltips and platform-native shortcut hints across header
     * controls and action menu items.
     */
    private void configureTooltipsAndMenuTexts() {
        Tooltip.install(backButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("browser.nav.back.tooltip"), ShortcutRegistry.BROWSER_EXIT)));
        Tooltip.install(flagMenuButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("browser.action.flag.tooltip"), ShortcutRegistry.BROWSER_FLAG)));
        Tooltip.install(editButton, new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("browser.action.edit.tooltip"), ShortcutRegistry.BROWSER_EDIT)));
        Tooltip.install(moreActionsMenuButton, new Tooltip(resources.getString("browser.action.more.tooltip")));
        Tooltip.install(searchField, new Tooltip(ShortcutRegistry.BROWSER_SEARCH.getDisplayText()));

        buryMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("browser.action.bury"),
                ShortcutRegistry.BROWSER_BURY));
        suspendMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("browser.action.suspend"),
                ShortcutRegistry.BROWSER_SUSPEND));
        activateMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("browser.action.activate"),
                ShortcutRegistry.BROWSER_ACTIVATE));
        setDueDateMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("browser.action.set_due_date"),
                ShortcutRegistry.BROWSER_SET_DUE_DATE));
        resetMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("browser.action.reset"),
                ShortcutRegistry.BROWSER_RESET));
        deleteMenuItem.setText(ShortcutRegistry.withShortcut(resources.getString("browser.action.delete"),
                ShortcutRegistry.BROWSER_DELETE));
    }

    /**
     * Aligns the header overflow actions popup flush with the right edge of its
     * trigger button.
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
     * Registers scoped keyboard shortcuts separating globally active keys from keys
     * suppressed while typing in text inputs.
     * 
     * <p>
     * Requirements: REQ-23.
     * </p>
     * 
     */
    private void registerShortcuts() {
        Map<KeyCombination, Runnable> alwaysActive = Map.of(ShortcutRegistry.BROWSER_EXIT, this::handleEscape,
                ShortcutRegistry.BROWSER_SEARCH, this::focusSearchField);
        Map<KeyCombination, Runnable> outsideTextInput = Map.ofEntries(
                Map.entry(ShortcutRegistry.BROWSER_EDIT, () -> runIfEnabled(editButton, this::handleEdit)),
                Map.entry(ShortcutRegistry.BROWSER_DELETE,
                        () -> runIfEnabled(moreActionsMenuButton, this::handleDelete)),
                Map.entry(ShortcutRegistry.BROWSER_DELETE_ALT,
                        () -> runIfEnabled(moreActionsMenuButton, this::handleDelete)),
                Map.entry(ShortcutRegistry.BROWSER_FLAG, () -> runIfEnabled(flagMenuButton, flagMenuButton::show)),
                Map.entry(ShortcutRegistry.BROWSER_BURY, () -> runIfEnabled(buryMenuItem, this::handleBury)),
                Map.entry(ShortcutRegistry.BROWSER_SUSPEND, () -> runIfEnabled(suspendMenuItem, this::handleSuspend)),
                Map.entry(ShortcutRegistry.BROWSER_ACTIVATE,
                        () -> runIfEnabled(activateMenuItem, this::handleActivate)),
                Map.entry(ShortcutRegistry.BROWSER_SET_DUE_DATE,
                        () -> runIfEnabled(setDueDateMenuItem, this::handleSetDueDate)),
                Map.entry(ShortcutRegistry.BROWSER_RESET, () -> runIfEnabled(resetMenuItem, this::handleReset)));
        ShortcutRegistry.register(root, alwaysActive, outsideTextInput);
    }

    /**
     * Clears or unfocuses the search field before navigating back to the main
     * workspace on Escape.
     */
    private void handleEscape() {
        if (searchField.isFocused()) {
            if (searchField.getText() != null && !searchField.getText().isEmpty()) {
                handleClearSearch();
            } else {
                cardsTable.requestFocus();
            }
            return;
        }
        handleBack();
    }

    /**
     * Focuses and selects the entire text inside the search field.
     */
    private void focusSearchField() {
        searchField.requestFocus();
        searchField.selectAll();
    }

    /**
     * Refreshes the table rows, logical date cache, card count pill, and contextual
     * empty state while preserving active selection and sort order.
     */
    private void refreshCardRows() {
        Set<String> selectedIds = collectSelectedCardIds();
        CardQuery query = new CardQuery(selectedDeckId, getTrimmedSearch(), selectedStatuses, selectedSchedules,
                selectedFlags, selectedTags, includeUntagged);
        try {
            cachedLogicalToday = deckService.getCurrentLogicalDate();
            List<BrowserCardView> loaded = deckService.searchCards(query);
            int totalInScope = deckService.countCards(selectedDeckId);

            restoringSelection = true;
            try {
                baseRows.setAll(loaded);
                restoreSelection(selectedIds);
            } finally {
                restoringSelection = false;
            }
            updateCardCountLabel(loaded.size(), totalInScope);
            updateEmptyTableMessage(totalInScope == 0);
            updateSelectionAndActions();
        } catch (ValidationException e) {
            handleScopeValidationError(e);
        }
    }

    /**
     * Recovers gracefully when the selected deck disappears between refreshes by
     * switching back to all decks.
     *
     * @param exception validation failure raised during scoped query
     */
    private void handleScopeValidationError(ValidationException exception) {
        LOG.warn("Failed to refresh browser rows for deck {}", selectedDeckId, exception);
        if (selectedDeckId != null) {
            setSelectedDeckProgrammatically(null);
            refreshDeckFilterCombo();
            refreshTagsAndRows();
        }
        if (root.getScene() != null) {
            DialogHelper.showError(root, resources, exception);
        }
    }

    /**
     * Restores row selection in one atomic call matching previously selected card
     * identifiers against the current sorted order.
     *
     * @param selectedIds card identifiers selected before the refresh
     */
    private void restoreSelection(Set<String> selectedIds) {
        TableView.TableViewSelectionModel<BrowserCardView> selectionModel = cardsTable.getSelectionModel();
        if (selectedIds.isEmpty() || sortedRows.isEmpty()) {
            selectionModel.clearSelection();
            return;
        }
        int[] matched = new int[sortedRows.size()];
        int matchCount = 0;
        for (int i = 0; i < sortedRows.size(); i++) {
            if (selectedIds.contains(sortedRows.get(i).card().id())) {
                matched[matchCount++] = i;
            }
        }
        if (matchCount == 0) {
            selectionModel.clearSelection();
        } else if (matchCount == 1) {
            selectionModel.clearAndSelect(matched[0]);
        } else {
            selectionModel.clearSelection();
            selectionModel.selectIndices(matched[0], Arrays.copyOfRange(matched, 1, matchCount));
        }
    }

    /**
     * Updates selection count badge, action enable states, and preview pane content
     * based on the current table selection.
     */
    private void updateSelectionAndActions() {
        selectionVersion.set(selectionVersion.get() + 1);
        List<BrowserCardView> selected = getSelectedCardsSnapshot();
        int count = selected.size();
        if (count > 0) {
            selectionCountLabel.setText(MessageFormat.format(resources.getString("browser.count.selected"), count));
            AnimationHelper.showWithFade(selectionCountLabel);
        } else {
            selectionCountLabel.setVisible(false);
        }
        updateActionStates(selected);
        updatePreviewPane(selected);
    }

    /**
     * Enables or disables single- and multi-card actions strictly according to
     * selection size and card lifecycle statuses.
     *
     * @param selected immutable snapshot of currently selected cards
     */
    private void updateActionStates(List<BrowserCardView> selected) {
        int count = selected.size();
        boolean anySelected = count > 0;
        editButton.setDisable(count != 1);
        flagMenuButton.setDisable(!anySelected);
        moreActionsMenuButton.setDisable(!anySelected);
        setDueDateMenuItem.setDisable(!anySelected);
        resetMenuItem.setDisable(!anySelected);
        deleteMenuItem.setDisable(!anySelected);

        boolean canBury = false;
        boolean canSuspend = false;
        boolean canActivate = false;
        for (BrowserCardView item : selected) {
            CardStatus status = item.status();
            if (status == CardStatus.ACTIVE) {
                canBury = true;
            }
            if (status != CardStatus.SUSPENDED) {
                canSuspend = true;
            }
            if (status != CardStatus.ACTIVE) {
                canActivate = true;
            }
        }
        buryMenuItem.setDisable(!canBury);
        suspendMenuItem.setDisable(!canSuspend);
        activateMenuItem.setDisable(!canActivate);
    }

    /**
     * Switches the right-hand preview pane between empty state, multi-selection
     * notice, and single-card offline preview without needless WebView reloads.
     *
     * @param selected immutable snapshot of currently selected cards
     */
    private void updatePreviewPane(List<BrowserCardView> selected) {
        int count = selected.size();
        if (count == 1) {
            showSinglePreview(selected.getFirst());
            return;
        }
        AnimationHelper.cancelDelayed(previewWebView);
        if (count == 0) {
            previewEmptyTitleLabel.setText(resources.getString("browser.preview.empty.title"));
            previewEmptySubtitleLabel.setText(resources.getString("browser.preview.empty.subtitle"));
        } else {
            previewEmptyTitleLabel
                    .setText(MessageFormat.format(resources.getString("browser.preview.multi.title"), count));
            previewEmptySubtitleLabel.setText(resources.getString("browser.preview.multi.subtitle"));
        }
        if (previewContentBox.isVisible() || !previewEmptyBox.isVisible()) {
            previewContentBox.setVisible(false);
            AnimationHelper.showWithFade(previewEmptyBox);
        }
    }

    /**
     * Displays the preview for a single selected card, debouncing WebView reloads
     * during rapid keyboard navigation and playing a quick fade-in reveal on card
     * switches.
     *
     * @param item selected card projection
     */
    private void showSinglePreview(BrowserCardView item) {
        CardSummary card = item.card();
        boolean enteringPreview = !previewContentBox.isVisible();
        boolean contentChanged = isPreviewContentChanged(card);

        updateReadOnlyTags(card.tags());

        if (enteringPreview) {
            AnimationHelper.cancelDelayed(previewWebView);
            if (contentChanged) {
                renderPreviewWebView(card);
            }
            AnimationHelper.showWithFade(previewWebView);
            previewEmptyBox.setVisible(false);
            AnimationHelper.showWithFade(previewContentBox);
        } else if (contentChanged) {
            AnimationHelper.restartDelayed(previewWebView, PREVIEW_DEBOUNCE, () -> {
                if (root.getScene() != null && previewContentBox.isVisible()) {
                    previewWebView.setVisible(false);
                    renderPreviewWebView(card);
                    AnimationHelper.showWithFade(previewWebView);
                }
            });
        } else {
            AnimationHelper.cancelDelayed(previewWebView);
        }
    }

    /**
     * Renders both front and back sides inside the offline preview WebView scrolled
     * to the top and records {@code card} as the currently rendered snapshot.
     * 
     * <p>
     * Requirements: REQ-09.
     * </p>
     *
     * @param card card summary providing front and back Markdown/LaTeX content
     */
    private void renderPreviewWebView(CardSummary card) {
        MarkdownLatexRenderer.renderTwoSides(previewWebView, resources.getString("card_editor.preview.front"),
                card.front(), resources.getString("card_editor.preview.back"), card.back(), null,
                resources.getString("card_editor.preview.empty"), false);
        previewedCard = card;
    }

    /**
     * Determines whether the WebView HTML must be re-rendered relative to the last
     * displayed card snapshot.
     *
     * @param card candidate card summary
     * @return {@code true} if card identity, type, front, or back changed
     */
    private boolean isPreviewContentChanged(CardSummary card) {
        return previewedCard == null || !previewedCard.id().equals(card.id()) || previewedCard.type() != card.type()
                || !previewedCard.front().equals(card.front()) || !previewedCard.back().equals(card.back());
    }

    /**
     * Populates the read-only tag chip container below the preview WebView.
     *
     * @param tags immutable ordered tag list
     */
    private void updateReadOnlyTags(List<String> tags) {
        previewTagsContainer.getChildren().clear();
        for (String tag : tags) {
            Label chip = new Label(tag);
            chip.getStyleClass().add("tag-chip-readonly");
            previewTagsContainer.getChildren().add(chip);
        }
        boolean hasTags = !tags.isEmpty();
        previewTagsScrollPane.setVisible(hasTags);
        previewEmptyTagsLabel.setVisible(!hasTags);
    }

    /**
     * Executes a flag assignment batch operation across the current selection.
     * 
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param flag chosen {@link CardFlag}
     */
    private void applyFlagToSelection(CardFlag flag) {
        List<BrowserCardView> selected = getSelectedCardsSnapshot();
        if (selected.isEmpty()) {
            return;
        }
        List<CardRef> refs = toCardRefs(selected);
        try {
            deckService.setCardsFlag(refs, flag);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to set flag {} on {} card(s)", flag, refs.size(), e);
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Executes a zero-argument batch card mutation on the current selection with
     * unified logging and localized error presentation.
     *
     * @param operationName diagnostic label for logs
     * @param action        service batch mutation to invoke
     */
    private void executeBatchAction(String operationName, BatchCardAction action) {
        List<BrowserCardView> selected = getSelectedCardsSnapshot();
        if (selected.isEmpty()) {
            return;
        }
        List<CardRef> refs = toCardRefs(selected);
        try {
            action.execute(refs);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to {} {} card(s)", operationName, refs.size(), e);
            DialogHelper.showError(root, resources, e);
        }
    }

    /**
     * Displays a singular or plural toast notification after a completed action.
     *
     * @param count   number of affected flashcards
     * @param oneKey  i18n key for singular wording
     * @param manyKey i18n pattern key expecting {@code count}
     */
    private void showCountToast(int count, String oneKey, String manyKey) {
        if (count == 1) {
            DialogHelper.showToast(root, resources, oneKey);
        } else {
            DialogHelper.showToast(root, resources, manyKey, count);
        }
    }

    /**
     * Updates the header count pill distinguishing full scope totals from filtered
     * subsets.
     *
     * @param shownCount   rows matching active search and filters
     * @param totalInScope total cards in the selected deck or entire collection
     */
    private void updateCardCountLabel(int shownCount, int totalInScope) {
        if (shownCount == totalInScope && !hasNonDeckFilters()) {
            cardCountLabel.setText(MessageFormat.format(resources.getString("browser.count.total"), totalInScope));
        } else {
            cardCountLabel.setText(
                    MessageFormat.format(resources.getString("browser.count.filtered"), shownCount, totalInScope));
        }
    }

    /**
     * Updates the table placeholder copy depending on whether the scope has zero
     * cards or active filters excluded all matches.
     *
     * @param emptyScope {@code true} when zero cards exist in the selected deck or
     *                   workspace
     */
    private void updateEmptyTableMessage(boolean emptyScope) {
        String titleKey = emptyScope ? "browser.table.empty.deck_title" : "browser.table.empty.title";
        String subtitleKey = emptyScope ? "browser.table.empty.deck_subtitle" : "browser.table.empty.subtitle";
        tableEmptyTitleLabel.setText(resources.getString(titleKey));
        tableEmptySubtitleLabel.setText(resources.getString(subtitleKey));
    }

    private ListCell<DeckSummary> createDeckListCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(DeckSummary item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                if (item == null) {
                    setText(resources.getString("browser.filter.all_decks"));
                    setGraphic(null);
                    return;
                }
                setText(item.name());
                setGraphic(item.archived() ? createLockIcon() : null);
            }
        };
    }

    private TableCell<BrowserCardView, BrowserCardView> createFrontCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(BrowserCardView item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                String singleLine = normalizeSingleLine(item.card().front());
                setText(singleLine);
                setTooltip(buildTruncatedTooltip(singleLine));
            }
        };
    }

    private TableCell<BrowserCardView, CardFlag> createFlagCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(CardFlag flag, boolean empty) {
                super.updateItem(flag, empty);
                getStyleClass().remove("browser-flag-empty");
                if (empty || flag == null) {
                    setText(null);
                    setGraphic(null);
                    setTooltip(null);
                    return;
                }
                if (flag == CardFlag.NONE) {
                    setGraphic(null);
                    setText(EMPTY_CELL_PLACEHOLDER);
                    getStyleClass().add("browser-flag-empty");
                    setTooltip(null);
                    return;
                }
                SVGPath icon = createFlagIcon(flag);
                icon.getStyleClass().add("browser-flag-cell-icon");
                setText(null);
                setGraphic(icon);
                setTooltip(new Tooltip(resources.getString(flagLabelKey(flag))));
            }
        };
    }

    private TableCell<BrowserCardView, BrowserCardView> createDeckCell() {
        return new TableCell<>() {
            private final Label nameLabel = new Label();
            private final SVGPath lockIcon = createLockIcon();
            private final HBox cellBox = new HBox(6.0, nameLabel, lockIcon);

            {
                nameLabel.setMinWidth(0.0);
                nameLabel.setMaxWidth(Double.MAX_VALUE);
                nameLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
                HBox.setHgrow(nameLabel, Priority.ALWAYS);
                cellBox.setMinWidth(0.0);
                cellBox.setAlignment(Pos.CENTER_LEFT);
                cellBox.prefWidthProperty()
                        .bind(Bindings.createDoubleBinding(
                                () -> Math.max(0.0, getWidth() - snappedLeftInset() - snappedRightInset()),
                                widthProperty(), insetsProperty()));
                lockIcon.managedProperty().bind(lockIcon.visibleProperty());
            }

            @Override
            protected void updateItem(BrowserCardView item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setTooltip(null);
                    return;
                }
                nameLabel.setText(item.deckName());
                lockIcon.setVisible(item.deckArchived());
                setGraphic(cellBox);
                setTooltip(
                        item.deckArchived() ? new Tooltip(resources.getString("browser.deck.archived_tooltip")) : null);
            }
        };
    }

    private TableCell<BrowserCardView, LocalDate> createDueCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(LocalDate dueDate, boolean empty) {
                super.updateItem(dueDate, empty);
                getStyleClass().removeAll("count-new", "count-due", "browser-due-overdue", "browser-due-tomorrow",
                        "browser-due-future");
                if (empty) {
                    setText(null);
                    setTooltip(null);
                    return;
                }
                applyDueCellContent(this, dueDate);
            }
        };
    }

    /**
     * Applies localized text, semantic style class, and exact-date tooltip to a
     * due-date cell using the cached logical study date.
     *
     * @param cell    target table cell
     * @param dueDate card due date ({@code null} for new cards)
     */
    private void applyDueCellContent(TableCell<BrowserCardView, LocalDate> cell, LocalDate dueDate) {
        LocalDate today = cachedLogicalToday;
        if (dueDate == null) {
            cell.setText(resources.getString("browser.due.new"));
            cell.getStyleClass().add("count-new");
            cell.setTooltip(null);
        } else if (dueDate.isBefore(today)) {
            cell.setText(resources.getString("browser.due.overdue"));
            cell.getStyleClass().add("browser-due-overdue");
            cell.setTooltip(new Tooltip(FormatHelper.formatDate(dueDate, resources.getLocale())));
        } else if (dueDate.equals(today)) {
            cell.setText(resources.getString("browser.due.today"));
            cell.getStyleClass().add("count-due");
            cell.setTooltip(null);
        } else if (dueDate.equals(today.plusDays(1))) {
            cell.setText(resources.getString("browser.due.tomorrow"));
            cell.getStyleClass().add("browser-due-tomorrow");
            cell.setTooltip(null);
        } else {
            cell.setText(FormatHelper.formatDate(dueDate, resources.getLocale()));
            cell.getStyleClass().add("browser-due-future");
            cell.setTooltip(null);
        }
    }

    private TableCell<BrowserCardView, CardType> createTypeCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(CardType type, boolean empty) {
                super.updateItem(type, empty);
                setText(empty || type == null ? null
                        : resources
                                .getString(type == CardType.REVERSED ? "browser.type.reversed" : "browser.type.basic"));
            }
        };
    }

    private TableCell<BrowserCardView, BrowserCardView> createIntervalCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(BrowserCardView item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("browser-flag-empty");
                if (empty || item == null) {
                    setText(null);
                    return;
                }
                if (item.isNew()) {
                    setText(EMPTY_CELL_PLACEHOLDER);
                    getStyleClass().add("browser-flag-empty");
                } else {
                    setText(FormatHelper.formatInterval(item.intervalDays(), resources));
                }
            }
        };
    }

    private TableCell<BrowserCardView, Double> createEaseCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(Double ease, boolean empty) {
                super.updateItem(ease, empty);
                setText(empty || ease == null ? null : Math.round(ease * 100.0) + "%");
            }
        };
    }

    private Optional<DeckSummary> findDeckInCombo(String deckId) {
        for (DeckSummary deck : deckFilterCombo.getItems()) {
            if (deck != null && deck.id().equals(deckId)) {
                return Optional.of(deck);
            }
        }
        return Optional.empty();
    }

    private boolean hasAnyFilter() {
        return selectedDeckId != null || hasNonDeckFilters();
    }

    private boolean hasNonDeckFilters() {
        return !getTrimmedSearch().isEmpty() || !selectedStatuses.isEmpty() || !selectedSchedules.isEmpty()
                || !selectedFlags.isEmpty() || !selectedTags.isEmpty() || includeUntagged;
    }

    private String getTrimmedSearch() {
        String text = searchField.getText();
        return text == null ? "" : text.strip();
    }

    private List<BrowserCardView> getSelectedCardsSnapshot() {
        return List.copyOf(cardsTable.getSelectionModel().getSelectedItems());
    }

    private Set<String> collectSelectedCardIds() {
        Set<String> ids = new HashSet<>();
        for (BrowserCardView item : cardsTable.getSelectionModel().getSelectedItems()) {
            if (item != null) {
                ids.add(item.card().id());
            }
        }
        return ids;
    }

    private static List<CardRef> toCardRefs(List<BrowserCardView> items) {
        return items.stream().map(item -> new CardRef(item.card().deckId(), item.card().id())).toList();
    }

    private static Tooltip buildTruncatedTooltip(String singleLine) {
        if (singleLine.length() <= TOOLTIP_MIN_LENGTH) {
            return null;
        }
        String content = singleLine.length() > TOOLTIP_MAX_LENGTH ? singleLine.substring(0, TOOLTIP_MAX_LENGTH) + "..."
                : singleLine;
        return new Tooltip(content);
    }

    private static void runIfEnabled(Node control, Runnable action) {
        if (!control.isDisabled()) {
            action.run();
        }
    }

    private static void runIfEnabled(MenuItem item, Runnable action) {
        if (!item.isDisable()) {
            action.run();
        }
    }

    private static String flagLabelKey(CardFlag flag) {
        return "flag." + flag.name().toLowerCase(Locale.ROOT);
    }

    private static SVGPath createFlagIcon(CardFlag flag) {
        SVGPath icon = new SVGPath();
        icon.setContent(FLAG_ICON_PATH);
        icon.setFillRule(FillRule.EVEN_ODD);
        icon.getStyleClass().addAll("flag-swatch", "flag-" + flag.name().toLowerCase(Locale.ROOT));
        return icon;
    }

    private static SVGPath createLockIcon() {
        SVGPath icon = new SVGPath();
        icon.setContent(LOCK_ICON_PATH);
        icon.setFillRule(FillRule.EVEN_ODD);
        icon.getStyleClass().add("browser-deck-lock-icon");
        return icon;
    }

    /**
     * Compares due-date values in study-urgency order: overdue (oldest first), due
     * today, new cards, and future scheduled dates.
     *
     * @param first  first card due date (nullable for new cards)
     * @param second second card due date (nullable for new cards)
     * @return negative, zero, or positive ordering result
     */
    private int compareDueDates(LocalDate first, LocalDate second) {
        int rankCompare = Integer.compare(dueSortRank(first), dueSortRank(second));
        if (rankCompare != 0) {
            return rankCompare;
        }
        return first == null ? 0 : first.compareTo(second);
    }

    /**
     * Maps a due date to its relative sorting bucket against
     * {@link #cachedLogicalToday}.
     *
     * @param date card due date (nullable for new cards)
     * @return bucket index ({@code 0}=overdue, {@code 1}=today, {@code 2}=new,
     *         {@code 3}=scheduled)
     */
    private int dueSortRank(LocalDate date) {
        if (date == null) {
            return 2;
        }
        if (date.isBefore(cachedLogicalToday)) {
            return 0;
        }
        return date.equals(cachedLogicalToday) ? 1 : 3;
    }

    /**
     * Marks columns currently participating in sorting so CSS keeps centered header
     * titles visually stationary when the sort arrow is displayed.
     */
    private void updateSortedColumnClasses() {
        Set<TableColumn<BrowserCardView, ?>> activeSorted = new HashSet<>(cardsTable.getSortOrder());
        for (TableColumn<BrowserCardView, ?> column : cardsTable.getColumns()) {
            column.getStyleClass().remove(SORTED_COL_CLASS);
            if (activeSorted.contains(column)) {
                column.getStyleClass().add(SORTED_COL_CLASS);
            }
        }
    }

    private static String normalizeSingleLine(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    @FunctionalInterface
    private interface BatchCardAction {
        void execute(List<CardRef> refs) throws ValidationException, StorageException;
    }
}
