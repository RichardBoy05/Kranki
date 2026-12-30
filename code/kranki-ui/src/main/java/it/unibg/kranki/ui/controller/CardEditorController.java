package it.unibg.kranki.ui.controller;

import java.text.MessageFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.CardSummary;
import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.core.types.CardType;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.ErrorMessageResolver;
import it.unibg.kranki.ui.helper.MarkdownLatexRenderer;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.IndexRange;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebView;
import javafx.stage.Window;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * Controller for creating and editing flashcards with Markdown/LaTeX formatting
 * tools, live offline preview, inline tag management, and validation.
 *
 * <p>
 * Requirements: REQ-07, REQ-09, REQ-11, REQ-17, REQ-23.
 * </p>
 */
public class CardEditorController {

    private static final Logger LOG = LogManager.getLogger(CardEditorController.class);
    private static final String FIELD_ERROR_CLASS = "field-error";
    private static final String SHORTCUT_HINT_CLASS = "shortcut-hint-label";
    private static final String SAVE_FEEDBACK_CLASS = "save-feedback-label";
    private static final Duration SAVE_FEEDBACK_HOLD = Duration.seconds(2.5);

    private final DeckService deckService;
    private final Navigator navigator;
    private final Set<String> tags = new LinkedHashSet<>();

    @FXML
    private ResourceBundle resources;

    @FXML
    private Parent root;

    @FXML
    private Label titleLabel;

    @FXML
    private Label deckSubtitleLabel;

    @FXML
    private ComboBox<CardType> cardTypeCombo;

    @FXML
    private ToggleGroup viewModeGroup;

    @FXML
    private ToggleButton editModeButton;

    @FXML
    private ToggleButton previewModeButton;

    @FXML
    private VBox errorBannerContainer;

    @FXML
    private Label errorBannerLabel;

    @FXML
    private ScrollPane editScrollPane;

    @FXML
    private VBox previewPane;

    @FXML
    private WebView previewWebView;

    @FXML
    private Button boldButton;

    @FXML
    private Button italicButton;

    @FXML
    private Button strikeButton;

    @FXML
    private Button codeInlineButton;

    @FXML
    private Button codeBlockButton;

    @FXML
    private Button mathInlineButton;

    @FXML
    private Button mathBlockButton;

    @FXML
    private TextArea frontArea;

    @FXML
    private Label backFieldLabel;

    @FXML
    private Label backFieldHint;

    @FXML
    private TextArea backArea;

    @FXML
    private TextField tagInputField;

    @FXML
    private ScrollPane tagsScrollPane;

    @FXML
    private HBox tagsContainer;

    @FXML
    private Label emptyTagsLabel;

    @FXML
    private Label footerStatusLabel;

    @FXML
    private Button closeButton;

    @FXML
    private Button saveButton;

    private TextArea activeTextArea;
    private Tooltip lockedTypeTooltip;

    private String currentDeckId;
    private String editingCardId;
    private String initialFront = "";
    private String initialBack = "";
    private Set<String> initialTags = Set.of();
    private int createdInSessionCount;

    CardEditorController(DeckService deckService, Navigator navigator) {
        this.deckService = Objects.requireNonNull(deckService, "Deck service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @FXML
    private void initialize() {
        activeTextArea = frontArea;
        lockedTypeTooltip = new Tooltip(resources.getString("card_editor.type.locked_tooltip"));
        bindVisibilityLayout();
        setupCardTypeSelector();
        setupModeToggle();
        setupFocusTracking();
        setupValidationClearListeners();
        setupTagFocusCommit();
        setupTooltips();
        setupShortcuts();
        setupWindowCloseGuard();
        refreshTagsVisibility();
        showShortcutFooterHint();
    }

    /**
     * Initializes the editor in card creation mode bound to the specified deck.
     *
     * @param deckId identifier of the target deck
     */
    public void loadForNewCard(String deckId) {
        requireNonBlankId(deckId, "Deck id");

        currentDeckId = deckId;
        editingCardId = null;
        createdInSessionCount = 0;
        initialFront = "";
        initialBack = "";
        initialTags = Set.of();

        frontArea.clear();
        backArea.clear();
        tagInputField.clear();
        clearTagChips();
        clearValidationErrors();

        cardTypeCombo.setDisable(false);
        setLockedTypeTooltipInstalled(false);
        cardTypeCombo.setValue(CardType.BASIC);

        titleLabel.setText(resources.getString("card_editor.title.create"));
        deckSubtitleLabel.setText(
                MessageFormat.format(resources.getString("card_editor.subtitle.deck"), resolveDeckName(deckId)));
        applyActionButtons("card_editor.action.add", "card_editor.action.close");
        showShortcutFooterHint();

        viewModeGroup.selectToggle(editModeButton);
        Platform.runLater(frontArea::requestFocus);
    }

    /**
     * Initializes the editor in edit mode by loading an existing flashcard from the
     * specified deck. Card type modification is locked in this mode.
     *
     * @param deckId identifier of the owning deck
     * @param cardId identifier of the flashcard to edit
     */
    public void loadForEdit(String deckId, String cardId) {
        requireNonBlankId(deckId, "Deck id");
        requireNonBlankId(cardId, "Card id");

        CardSummary card;
        try {
            card = deckService.getCard(deckId, cardId);
        } catch (ValidationException | StorageException e) {
            LOG.warn("Unable to load card {} in deck {} for editing", cardId, deckId, e);
            DialogHelper.showError(root, resources, e);
            navigator.closeModal();
            return;
        }

        currentDeckId = card.deckId();
        editingCardId = card.id();
        createdInSessionCount = 0;
        initialFront = card.front();
        initialBack = card.back();
        initialTags = Set.copyOf(card.tags());

        frontArea.setText(card.front());
        backArea.setText(card.back());
        tagInputField.clear();
        populateTagChips(card.tags());
        clearValidationErrors();

        cardTypeCombo.setValue(card.type());
        cardTypeCombo.setDisable(true);
        setLockedTypeTooltipInstalled(true);

        titleLabel.setText(resources.getString("card_editor.title.edit"));
        deckSubtitleLabel.setText(
                MessageFormat.format(resources.getString("card_editor.subtitle.deck"), resolveDeckName(card.deckId())));
        applyActionButtons("card_editor.action.save", "card_editor.action.cancel");
        showShortcutFooterHint();

        viewModeGroup.selectToggle(editModeButton);
        Platform.runLater(frontArea::requestFocus);
    }

    @FXML
    private void handleBold() {
        wrapSelection("**", "**", "text", true);
    }

    @FXML
    private void handleItalic() {
        wrapSelection("*", "*", "text", true);
    }

    @FXML
    private void handleStrikethrough() {
        wrapSelection("~~", "~~", "text", true);
    }

    @FXML
    private void handleBulletList() {
        prefixCurrentLines("- ", false);
    }

    @FXML
    private void handleNumberedList() {
        prefixCurrentLines(null, true);
    }

    @FXML
    private void handleCodeInline() {
        wrapSelection("`", "`", "code", true);
    }

    @FXML
    private void handleCodeBlock() {
        wrapSelection("```\n", "\n```", "code", false);
    }

    @FXML
    private void handleMathInline() {
        wrapSelection("$", "$", "x", true);
    }

    @FXML
    private void handleMathBlock() {
        wrapSelection("$$\n", "\n$$", "x", false);
    }

    /**
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @FXML
    private void handleAddTag() {
        String rawInput = tagInputField.getText();
        if (rawInput == null || rawInput.isBlank()) {
            tagInputField.clear();
            return;
        }
        String[] tokens = rawInput.trim().split("\\s+");
        for (String token : tokens) {
            if (!token.isEmpty() && tags.add(token)) {
                tagsContainer.getChildren().add(createTagChip(token));
            }
        }
        tagInputField.clear();
        refreshTagsVisibility();
    }

    @FXML
    private void handleSave() {
        if (currentDeckId == null) {
            throw new IllegalStateException("Card editor has not been initialized with a deck");
        }
        handleAddTag();
        clearValidationErrors();

        String front = frontArea.getText();
        String back = backArea.getText();
        List<String> cardTags = List.copyOf(tags);

        try {
            if (editingCardId == null) {
                CardType selectedType = cardTypeCombo.getValue() != null ? cardTypeCombo.getValue() : CardType.BASIC;
                deckService.createCard(currentDeckId, selectedType, front, back, cardTags);
                int addedCards = selectedType == CardType.REVERSED ? 2 : 1;
                resetForNextCreation(addedCards);
            } else {
                deckService.updateCard(currentDeckId, editingCardId, front, back, cardTags);
                navigator.closeModal();
            }
        } catch (ValidationException e) {
            handleValidationException(e);
        } catch (StorageException e) {
            LOG.error("Storage error while saving flashcard in deck {}", currentDeckId, e);
            DialogHelper.showError(root, resources, e);
        }
    }

    private void resetForNextCreation(int addedCards) {
        createdInSessionCount += addedCards;
        frontArea.clear();
        backArea.clear();
        tagInputField.clear();
        clearTagChips();
        clearValidationErrors();
        if (previewPane.isVisible()) {
            viewModeGroup.selectToggle(editModeButton);
        }
        showSavedFeedback();
        Platform.runLater(frontArea::requestFocus);
    }

    @FXML
    private void handleClose() {
        if (confirmDiscardChanges()) {
            navigator.closeModal();
        }
    }

    /**
     * Binds managed layout properties to visibility so hidden panels occupy zero
     * layout space.
     */
    private void bindVisibilityLayout() {
        errorBannerContainer.managedProperty().bind(errorBannerContainer.visibleProperty());
        editScrollPane.managedProperty().bind(editScrollPane.visibleProperty());
        previewPane.managedProperty().bind(previewPane.visibleProperty());
        backFieldHint.managedProperty().bind(backFieldHint.visibleProperty());
        tagsScrollPane.managedProperty().bind(tagsScrollPane.visibleProperty());
        emptyTagsLabel.managedProperty().bind(emptyTagsLabel.visibleProperty());
    }

    /**
     * Configures the typed card-type combo box with localized labels and back-field
     * requirement updates.
     * 
     * <p>
     * Requirements: REQ-11.
     * </p>
     * 
     */
    private void setupCardTypeSelector() {
        cardTypeCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(CardType type) {
                if (type == null) {
                    return "";
                }
                return switch (type) {
                case BASIC -> resources.getString("card_editor.type.basic");
                case REVERSED -> resources.getString("card_editor.type.reversed");
                default -> type.name();
                };
            }

            @Override
            public CardType fromString(String value) {
                return null;
            }
        });
        cardTypeCombo.getItems().setAll(CardType.BASIC, CardType.REVERSED);
        cardTypeCombo.setValue(CardType.BASIC);
        cardTypeCombo.valueProperty().addListener((_, _, _) -> updateBackRequirementVisuals());
        updateBackRequirementVisuals();
    }

    /**
     * Updates the back-field label, hint, and error state when the selected card
     * type changes.
     */
    private void updateBackRequirementVisuals() {
        boolean reversed = isReversedSelected();
        backFieldLabel.setText(
                resources.getString(reversed ? "card_editor.field.back.required" : "card_editor.field.back.optional"));
        backFieldHint.setVisible(reversed);
        if (!reversed) {
            clearFieldError(backArea);
        }
    }

    /**
     * Configures switching between edit mode and live offline preview mode.
     */
    private void setupModeToggle() {
        viewModeGroup.selectedToggleProperty().addListener((_, oldToggle, newToggle) -> {
            if (newToggle == null) {
                viewModeGroup.selectToggle(oldToggle == null ? editModeButton : oldToggle);
                return;
            }
            boolean previewActive = newToggle == previewModeButton;
            editScrollPane.setVisible(!previewActive);
            previewPane.setVisible(previewActive);
            if (previewActive) {
                renderPreview();
            } else {
                Platform.runLater(() -> activeTextArea.requestFocus());
            }
        });
    }

    /**
     * Tracks which text area last received focus so toolbar actions and preview
     * scrolling target the active side.
     */
    private void setupFocusTracking() {
        frontArea.focusedProperty().addListener((_, _, focused) -> {
            if (Boolean.TRUE.equals(focused)) {
                activeTextArea = frontArea;
            }
        });
        backArea.focusedProperty().addListener((_, _, focused) -> {
            if (Boolean.TRUE.equals(focused)) {
                activeTextArea = backArea;
            }
        });
    }

    /**
     * Clears field-level validation highlights as soon as the user edits the
     * highlighted input.
     */
    private void setupValidationClearListeners() {
        frontArea.textProperty().addListener((_, _, _) -> clearFieldError(frontArea));
        backArea.textProperty().addListener((_, _, _) -> clearFieldError(backArea));
    }

    /**
     * Commits pending tag tokens automatically when the tag input field loses
     * focus.
     */
    private void setupTagFocusCommit() {
        tagInputField.focusedProperty().addListener((_, _, focused) -> {
            if (Boolean.FALSE.equals(focused) && tagInputField.getText() != null
                    && !tagInputField.getText().isBlank()) {
                handleAddTag();
            }
        });
    }

    /**
     * Attaches localized tooltips including platform-native shortcut hints.
     */
    private void setupTooltips() {
        boldButton.setTooltip(new Tooltip(ShortcutRegistry
                .withShortcut(resources.getString("card_editor.toolbar.bold.tooltip"), ShortcutRegistry.FORMAT_BOLD)));
        italicButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(
                resources.getString("card_editor.toolbar.italic.tooltip"), ShortcutRegistry.FORMAT_ITALIC)));
        strikeButton.setTooltip(new Tooltip(
                ShortcutRegistry.withShortcut(resources.getString("card_editor.toolbar.strikethrough.tooltip"),
                        ShortcutRegistry.FORMAT_STRIKETHROUGH)));
        codeInlineButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(
                resources.getString("card_editor.toolbar.code_inline.tooltip"), ShortcutRegistry.FORMAT_CODE)));
        codeBlockButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(
                resources.getString("card_editor.toolbar.code_block.tooltip"), ShortcutRegistry.FORMAT_CODE_BLOCK)));
        mathInlineButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(
                resources.getString("card_editor.toolbar.math_inline.tooltip"), ShortcutRegistry.FORMAT_MATH_INLINE)));
        mathBlockButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(
                resources.getString("card_editor.toolbar.math_block.tooltip"), ShortcutRegistry.FORMAT_MATH_BLOCK)));
        previewModeButton
                .setTooltip(new Tooltip(ShortcutRegistry.withShortcut(resources.getString("card_editor.mode.preview"),
                        ShortcutRegistry.EDITOR_TOGGLE_PREVIEW)));
        applyActionButtons("card_editor.action.add", "card_editor.action.close");
    }

    /**
     * Registers scoped keyboard shortcuts on the modal root.
     * 
     * <p>
     * Requirements: REQ-23.
     * </p>
     * 
     */
    private void setupShortcuts() {
        ShortcutRegistry.register(root,
                Map.of(ShortcutRegistry.MODAL_CLOSE, this::handleClose, ShortcutRegistry.EDITOR_SAVE, this::handleSave,
                        ShortcutRegistry.EDITOR_TOGGLE_PREVIEW, this::togglePreviewMode, ShortcutRegistry.FORMAT_BOLD,
                        () -> runWhenEditing(this::handleBold), ShortcutRegistry.FORMAT_ITALIC,
                        () -> runWhenEditing(this::handleItalic), ShortcutRegistry.FORMAT_STRIKETHROUGH,
                        () -> runWhenEditing(this::handleStrikethrough), ShortcutRegistry.FORMAT_CODE,
                        () -> runWhenEditing(this::handleCodeInline), ShortcutRegistry.FORMAT_CODE_BLOCK,
                        () -> runWhenEditing(this::handleCodeBlock), ShortcutRegistry.FORMAT_MATH_INLINE,
                        () -> runWhenEditing(this::handleMathInline), ShortcutRegistry.FORMAT_MATH_BLOCK,
                        () -> runWhenEditing(this::handleMathBlock)));
    }

    /**
     * Attaches a window close-request guard so clicking the system close button
     * prompts before discarding unsaved edits.
     */
    private void setupWindowCloseGuard() {
        root.sceneProperty().flatMap(Scene::windowProperty).addListener((_, oldWindow, newWindow) -> {
            if (oldWindow != null) {
                oldWindow.setOnCloseRequest(null);
            }
            if (newWindow != null) {
                installCloseRequestHandler(newWindow);
            }
        });
    }

    /**
     * Installs the close-request confirmation handler on the enclosing modal
     * window.
     *
     * @param window enclosing modal window
     */
    private void installCloseRequestHandler(Window window) {
        window.setOnCloseRequest(event -> {
            if (!confirmDiscardChanges()) {
                event.consume();
            }
        });
    }

    /**
     * Routes a {@link ValidationException} to inline field highlighting or a modal
     * error dialog when non-field validation fails.
     *
     * @param exception domain validation failure
     */
    private void handleValidationException(ValidationException exception) {
        switch (exception.getErrorCode()) {
        case CARD_FRONT_EMPTY -> showInlineFieldError(frontArea, exception);
        case REVERSED_CARD_BACK_EMPTY -> showInlineFieldError(backArea, exception);
        default -> {
            LOG.warn("Validation failure saving card in deck {}: {}", currentDeckId, exception.getErrorCode());
            DialogHelper.showError(root, resources, exception);
        }
        }
    }

    /**
     * Highlights the given text area, displays the localized error banner, switches
     * back to edit mode if needed, and focuses the offending field.
     *
     * @param targetField editor field with invalid input
     * @param exception   validation exception to localize
     */
    private void showInlineFieldError(TextArea targetField, ValidationException exception) {
        if (!targetField.getStyleClass().contains(FIELD_ERROR_CLASS)) {
            targetField.getStyleClass().add(FIELD_ERROR_CLASS);
        }
        errorBannerLabel.setText(ErrorMessageResolver.resolve(exception, resources));
        AnimationHelper.showWithFade(errorBannerContainer);
        if (previewPane.isVisible()) {
            viewModeGroup.selectToggle(editModeButton);
        }
        Platform.runLater(targetField::requestFocus);
    }

    /**
     * Removes the error highlight from {@code field} and hides the error banner
     * when no fields remain flagged.
     *
     * @param field text area to clear
     */
    private void clearFieldError(TextArea field) {
        if (field.getStyleClass().remove(FIELD_ERROR_CLASS) && !frontArea.getStyleClass().contains(FIELD_ERROR_CLASS)
                && !backArea.getStyleClass().contains(FIELD_ERROR_CLASS)) {
            errorBannerContainer.setVisible(false);
        }
    }

    /**
     * Clears all field-level error highlights and hides the inline error banner.
     */
    private void clearValidationErrors() {
        frontArea.getStyleClass().remove(FIELD_ERROR_CLASS);
        backArea.getStyleClass().remove(FIELD_ERROR_CLASS);
        errorBannerContainer.setVisible(false);
    }

    /**
     * Checks whether the editor currently holds unsaved content compared to its
     * initial state.
     *
     * @return {@code true} if closing would discard user input or modifications
     */
    private boolean hasUnsavedChanges() {
        boolean pendingTag = tagInputField.getText() != null && !tagInputField.getText().isBlank();
        if (editingCardId == null) {
            return !frontArea.getText().isBlank() || !backArea.getText().isBlank() || !tags.isEmpty() || pendingTag;
        }
        return !frontArea.getText().equals(initialFront) || !backArea.getText().equals(initialBack)
                || !tags.equals(initialTags) || pendingTag;
    }

    /**
     * Prompts the user for confirmation when unsaved edits exist.
     *
     * @return {@code true} if the modal may close safely, {@code false} to keep
     *         editing
     */
    private boolean confirmDiscardChanges() {
        if (!hasUnsavedChanges()) {
            return true;
        }
        return DialogHelper.confirm(root, resources, "card_editor.dialog.unsaved.title",
                "card_editor.dialog.unsaved.message");
    }

    /**
     * Toggles between edit and preview modes.
     */
    private void togglePreviewMode() {
        Toggle next = viewModeGroup.getSelectedToggle() == previewModeButton ? editModeButton : previewModeButton;
        viewModeGroup.selectToggle(next);
    }

    /**
     * Executes a formatting action only when the edit pane is currently active.
     *
     * @param action formatting action to execute
     */
    private void runWhenEditing(Runnable action) {
        if (editScrollPane.isVisible()) {
            action.run();
        }
    }

    /**
     * Renders both card sides in the offline WebView preview, scrolling to the back
     * section when the back field was most recently active.
     * 
     * <p>
     * Requirements: REQ-09.
     * </p>
     * 
     */
    private void renderPreview() {
        String badge = isReversedSelected() ? resources.getString("card_editor.preview.reversed_badge") : null;
        boolean scrollToBack = activeTextArea == backArea;
        MarkdownLatexRenderer.renderTwoSides(previewWebView, resources.getString("card_editor.preview.front"),
                frontArea.getText(), resources.getString("card_editor.preview.back"), backArea.getText(), badge,
                resources.getString("card_editor.preview.empty"), scrollToBack);
    }

    /**
     * Wraps the current selection of the active text area with the given prefix and
     * suffix, optionally keeping leading/trailing whitespace outside the delimiters
     * so CommonMark and inline LaTeX markers remain valid.
     * 
     * <p>
     * Requirements: REQ-09.
     * </p>
     *
     * @param prefix              opening delimiter
     * @param suffix              closing delimiter
     * @param placeholder         default text selected when no text is highlighted
     * @param trimSelectionSpaces {@code true} to keep outer whitespace outside
     *                            delimiters, {@code false} to wrap selection
     *                            verbatim
     */
    private void wrapSelection(String prefix, String suffix, String placeholder, boolean trimSelectionSpaces) {
        TextArea target = activeTextArea;
        IndexRange range = target.getSelection();
        String selected = target.getSelectedText();
        if (selected == null || selected.isEmpty()) {
            insertWrappedPlaceholder(target, range.getStart(), "", "", prefix, suffix, placeholder);
            return;
        }
        if (!trimSelectionSpaces) {
            target.replaceSelection(prefix + selected + suffix);
            int innerStart = range.getStart() + prefix.length();
            target.selectRange(innerStart, innerStart + selected.length());
            target.requestFocus();
            return;
        }
        wrapTrimmingOuterWhitespace(target, range.getStart(), selected, prefix, suffix, placeholder);
    }

    /**
     * Splits outer whitespace from a selected text slice and wraps only the inner
     * non-whitespace core with delimiters.
     *
     * @param target      active text area
     * @param start       selection start offset
     * @param selected    selected text
     * @param prefix      opening delimiter
     * @param suffix      closing delimiter
     * @param placeholder fallback text when selection contains only whitespace
     */
    private void wrapTrimmingOuterWhitespace(TextArea target, int start, String selected, String prefix, String suffix,
            String placeholder) {
        int length = selected.length();
        int leadingEnd = 0;
        while (leadingEnd < length && Character.isWhitespace(selected.charAt(leadingEnd))) {
            leadingEnd++;
        }
        int trailingStart = length;
        while (trailingStart > leadingEnd && Character.isWhitespace(selected.charAt(trailingStart - 1))) {
            trailingStart--;
        }

        String leading = selected.substring(0, leadingEnd);
        String trailing = selected.substring(trailingStart);
        String core = selected.substring(leadingEnd, trailingStart);
        if (core.isEmpty()) {
            insertWrappedPlaceholder(target, start, leading, trailing, prefix, suffix, placeholder);
            return;
        }

        target.replaceSelection(leading + prefix + core + suffix + trailing);
        int innerStart = start + leading.length() + prefix.length();
        target.selectRange(innerStart, innerStart + core.length());
        target.requestFocus();
    }

    /**
     * Inserts delimiters wrapping a placeholder text and selects the placeholder
     * for immediate overtyping.
     *
     * @param target      active text area
     * @param start       insertion start offset
     * @param leading     leading whitespace preserved before the opening delimiter
     * @param trailing    trailing whitespace preserved after the closing delimiter
     * @param prefix      opening delimiter
     * @param suffix      closing delimiter
     * @param placeholder placeholder text inserted between delimiters
     */
    private void insertWrappedPlaceholder(TextArea target, int start, String leading, String trailing, String prefix,
            String suffix, String placeholder) {
        target.replaceSelection(leading + prefix + placeholder + suffix + trailing);
        int innerStart = start + leading.length() + prefix.length();
        target.selectRange(innerStart, innerStart + placeholder.length());
        target.requestFocus();
    }

    /**
     * Prepends either a fixed bullet prefix or incrementing item numbers to every
     * line intersecting the current selection or caret position.
     * 
     * <p>
     * Requirements: REQ-09.
     * </p>
     *
     * @param fixedPrefix fixed line prefix used when {@code numbered} is
     *                    {@code false}
     * @param numbered    {@code true} to emit sequential {@code 1. }, {@code 2. }
     *                    prefixes, continuing from the preceding line if numbered
     */
    private void prefixCurrentLines(String fixedPrefix, boolean numbered) {
        TextArea target = activeTextArea;
        String text = target.getText();
        IndexRange range = target.getSelection();
        int blockStart = findLineStart(text, range.getStart());
        int blockEnd = findLineEnd(text, range.getStart(), range.getEnd());

        int nextNumber = numbered ? detectNextListNumber(text, blockStart) : 0;
        String block = text.substring(blockStart, blockEnd);
        String[] lines = block.split("\n", -1);
        StringBuilder updated = new StringBuilder(block.length() + lines.length * 4);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                updated.append('\n');
            }
            String linePrefix = numbered ? (nextNumber + i) + ". " : fixedPrefix;
            updated.append(linePrefix).append(lines[i]);
        }

        target.replaceText(blockStart, blockEnd, updated.toString());
        target.positionCaret(blockStart + updated.length());
        target.requestFocus();
    }

    /**
     * Inspects the line immediately preceding {@code blockStart} to continue an
     * existing numbered list sequentially, defaulting to {@code 1}.
     *
     * @param text       full editor text
     * @param blockStart start offset of the first line being prefixed
     * @return next sequential item number ({@code >= 1})
     */
    private static int detectNextListNumber(String text, int blockStart) {
        if (blockStart <= 0) {
            return 1;
        }
        int prevLineStart = findLineStart(text, blockStart - 1);
        String prevLine = text.substring(prevLineStart, blockStart - 1).stripLeading();
        int dotIndex = prevLine.indexOf('.');
        if (dotIndex <= 0 || dotIndex + 1 >= prevLine.length() || prevLine.charAt(dotIndex + 1) != ' ') {
            return 1;
        }
        try {
            int previous = Integer.parseInt(prevLine.substring(0, dotIndex));
            return previous > 0 ? previous + 1 : 1;
        } catch (NumberFormatException _) {
            return 1;
        }
    }

    /**
     * Finds the start offset of the line containing {@code pos}.
     *
     * @param text full editor text
     * @param pos  character offset
     * @return index of the first character on the line
     */
    private static int findLineStart(String text, int pos) {
        int prevNewline = text.lastIndexOf('\n', Math.max(0, pos - 1));
        return prevNewline < 0 ? 0 : prevNewline + 1;
    }

    /**
     * Finds the end offset of the last line touched by the selection.
     *
     * @param text  full editor text
     * @param start selection start offset
     * @param end   selection end offset
     * @return index at the end of the last selected line
     */
    private static int findLineEnd(String text, int start, int end) {
        int probe = end > start && end > 0 && text.charAt(end - 1) == '\n' ? end - 1 : end;
        int nextNewline = text.indexOf('\n', probe);
        return nextNewline < 0 ? text.length() : nextNewline;
    }

    /**
     * Replaces displayed tag chips with the supplied ordered list of tags.
     *
     * @param initialTagList tags loaded from the flashcard being edited
     */
    private void populateTagChips(List<String> initialTagList) {
        clearTagChips();
        for (String tag : initialTagList) {
            if (tags.add(tag)) {
                tagsContainer.getChildren().add(createTagChip(tag));
            }
        }
        refreshTagsVisibility();
    }

    /**
     * Removes all tag tokens and chip buttons from the UI.
     */
    private void clearTagChips() {
        tags.clear();
        tagsContainer.getChildren().clear();
        refreshTagsVisibility();
    }

    /**
     * Creates a single clickable pill button representing a tag that removes itself
     * when clicked.
     *
     * @param tag tag text value
     * @return styled {@link Button} tag chip
     */
    private Button createTagChip(String tag) {
        Button chip = new Button(tag);
        chip.setMnemonicParsing(false);
        chip.setFocusTraversable(false);
        chip.setMinWidth(Region.USE_PREF_SIZE);
        chip.setTooltip(new Tooltip(resources.getString("card_editor.tags.remove.tooltip")));
        chip.getStyleClass().add("tag-chip");
        chip.setOnAction(_ -> {
            tags.remove(tag);
            tagsContainer.getChildren().remove(chip);
            refreshTagsVisibility();
        });
        return chip;
    }

    /**
     * Shows either the tag chip list or the empty-tags hint label.
     */
    private void refreshTagsVisibility() {
        boolean hasTags = !tags.isEmpty();
        tagsScrollPane.setVisible(hasTags);
        emptyTagsLabel.setVisible(!hasTags);
    }

    /**
     * Updates primary and secondary footer button texts and shortcut tooltips.
     *
     * @param saveKey  i18n key for the primary action button
     * @param closeKey i18n key for the secondary action button
     */
    private void applyActionButtons(String saveKey, String closeKey) {
        String saveText = resources.getString(saveKey);
        String closeText = resources.getString(closeKey);
        saveButton.setText(saveText);
        saveButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(saveText, ShortcutRegistry.EDITOR_SAVE)));
        closeButton.setText(closeText);
        closeButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(closeText, ShortcutRegistry.MODAL_CLOSE)));
    }

    /**
     * Cancels any active temporary feedback animation and displays the subtle
     * shortcut hint in the footer status label.
     */
    private void showShortcutFooterHint() {
        AnimationHelper.cancelTemporaryFeedback(footerStatusLabel);
        applyShortcutHintAppearance();
        footerStatusLabel.setVisible(true);
    }

    /**
     * Applies the resting shortcut hint style and localized text to the footer
     * status label.
     */
    private void applyShortcutHintAppearance() {
        footerStatusLabel.getStyleClass().remove(SAVE_FEEDBACK_CLASS);
        if (!footerStatusLabel.getStyleClass().contains(SHORTCUT_HINT_CLASS)) {
            footerStatusLabel.getStyleClass().add(SHORTCUT_HINT_CLASS);
        }
        footerStatusLabel.setText(MessageFormat.format(resources.getString("card_editor.hint.shortcuts"),
                ShortcutRegistry.EDITOR_SAVE.getDisplayText(),
                ShortcutRegistry.EDITOR_TOGGLE_PREVIEW.getDisplayText()));
    }

    /**
     * Displays a temporary animated green confirmation after creating a card in
     * serial creation mode, then fades back to the shortcut hint.
     */
    private void showSavedFeedback() {
        String text = createdInSessionCount == 1 ? resources.getString("card_editor.status.added_one")
                : MessageFormat.format(resources.getString("card_editor.status.added_many"), createdInSessionCount);
        AnimationHelper.showTemporaryFeedback(footerStatusLabel, SAVE_FEEDBACK_HOLD, () -> {
            footerStatusLabel.getStyleClass().remove(SHORTCUT_HINT_CLASS);
            if (!footerStatusLabel.getStyleClass().contains(SAVE_FEEDBACK_CLASS)) {
                footerStatusLabel.getStyleClass().add(SAVE_FEEDBACK_CLASS);
            }
            footerStatusLabel.setText(text);
        }, this::applyShortcutHintAppearance);
    }

    /**
     * Installs or removes the locked-type tooltip on the enclosing type selector
     * container so hover works even while {@link #cardTypeCombo} is disabled.
     *
     * @param installed {@code true} to attach the tooltip, {@code false} to detach
     */
    private void setLockedTypeTooltipInstalled(boolean installed) {
        Node typeContainer = cardTypeCombo.getParent();
        if (typeContainer == null) {
            return;
        }
        if (installed) {
            Tooltip.install(typeContainer, lockedTypeTooltip);
        } else {
            Tooltip.uninstall(typeContainer, lockedTypeTooltip);
        }
    }

    /**
     * Returns whether the reversed card option is currently selected.
     *
     * @return {@code true} if the reversed option is selected
     */
    private boolean isReversedSelected() {
        return cardTypeCombo.getValue() == CardType.REVERSED;
    }

    /**
     * Resolves the display name of the deck from {@link DeckService}, falling back
     * to the deck id if not found in the temporary workspace snapshot.
     *
     * @param deckId deck identifier
     * @return deck display name or {@code deckId}
     */
    private String resolveDeckName(String deckId) {
        for (DeckSummary deck : deckService.getDecks(true)) {
            if (deck.id().equals(deckId)) {
                return deck.name();
            }
        }
        return deckId;
    }

    /**
     * Ensures that a required identifier argument is neither {@code null} nor
     * blank.
     *
     * @param value     identifier string to check
     * @param fieldName descriptive argument name for exception messages
     */
    private static void requireNonBlankId(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}
