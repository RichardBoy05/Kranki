package it.unibg.kranki.ui.controller;

import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.DeckSettingsView;
import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.ErrorMessageResolver;
import it.unibg.kranki.ui.helper.FormatHelper;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/**
 * Controller for the deck settings modal, handling inline deck renaming, daily
 * new-card limits, Exam Mode deadlines, and deck archiving with dirty tracking
 * and atomic persistence via {@link DeckService}.
 *
 * <p>
 * Requirements: REQ-06, REQ-14, REQ-19, REQ-23.
 * </p>
 */
public class DeckSettingsController {

    private static final Logger LOG = LogManager.getLogger(DeckSettingsController.class);
    private static final String FIELD_ERROR_CLASS = "field-error";
    private static final long EXAM_SOON_DAYS = 7L;

    private final DeckService deckService;
    private final Navigator navigator;

    @FXML
    private ResourceBundle resources;

    @FXML
    private Parent root;

    @FXML
    private VBox settingsSheet;

    @FXML
    private HBox titleReadBox;

    @FXML
    private Label deckTitleLabel;

    @FXML
    private Button editTitleButton;

    @FXML
    private HBox titleEditBox;

    @FXML
    private TextField deckNameField;

    @FXML
    private Button confirmTitleButton;

    @FXML
    private Label archivedBadgeLabel;

    @FXML
    private Label deckSubtitleLabel;

    @FXML
    private CheckBox dailyLimitCheckBox;

    @FXML
    private Label studiedTodayPill;

    @FXML
    private Label dailyLimitHintLabel;

    @FXML
    private HBox dailyLimitInputBox;

    @FXML
    private TextField dailyLimitField;

    @FXML
    private CheckBox examModeCheckBox;

    @FXML
    private Label examBadgeLabel;

    @FXML
    private Label examHintLabel;

    @FXML
    private DatePicker examDatePicker;

    @FXML
    private CheckBox archivedCheckBox;

    @FXML
    private Label shortcutHintLabel;

    @FXML
    private Label footerErrorLabel;

    @FXML
    private Button cancelButton;

    @FXML
    private Button saveButton;

    private String currentDeckId;
    private String initialName = "";
    private String draftName = "";
    private Integer initialLimit;
    private LocalDate initialExamDeadline;
    private boolean initialArchived;
    private LocalDate logicalToday = LocalDate.now();
    private int studiedToday;
    private boolean loading;
    private boolean titleEditing;

    DeckSettingsController(DeckService deckService, Navigator navigator) {
        this.deckService = Objects.requireNonNull(deckService, "Deck service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @FXML
    private void initialize() {
        bindManagedVisibility(titleReadBox, titleEditBox, footerErrorLabel);
        editTitleButton.setTooltip(new Tooltip(resources.getString("deck_settings.name.edit.tooltip")));
        confirmTitleButton.setTooltip(new Tooltip(resources.getString("deck_settings.name.confirm.tooltip")));
        shortcutHintLabel.setText(MessageFormat.format(resources.getString("deck_settings.hint.shortcuts"),
                ShortcutRegistry.EDITOR_SAVE.getDisplayText(), ShortcutRegistry.MODAL_CLOSE.getDisplayText()));
        saveButton.setDisable(true);
        attachControlListeners();
        setupShortcuts();
        setupWindowCloseGuard();
        AnimationHelper.playEntrance(root, settingsSheet);
    }

    /**
     * Loads the current settings and daily new-card consumption for the specified
     * deck into the modal controls.
     *
     * @param deckId identifier of the deck to configure
     */
    public void loadDeck(String deckId) {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }

        DeckSettingsView view;
        try {
            view = deckService.getDeckSettings(deckId);
        } catch (ValidationException e) {
            LOG.warn("Unable to load settings for deck {}", deckId, e);
            DialogHelper.showError(root, resources, e);
            navigator.closeModal();
            return;
        }

        loading = true;
        try {
            DeckSummary deck = view.deck();
            this.currentDeckId = deck.id();
            this.initialName = deck.name();
            this.initialLimit = view.dailyNewCardsLimit();
            this.initialExamDeadline = deck.examDeadline();
            this.initialArchived = deck.archived();
            this.logicalToday = view.logicalToday();
            this.studiedToday = view.newCardsStudiedToday();

            clearAllErrors();
            closeTitleEditor();
            applyTitleText(deck.name());
            deckSubtitleLabel.setText(MessageFormat.format(resources.getString("deck_settings.subtitle"),
                    deck.totalCount(), deck.newCount(), deck.dueCount()));

            boolean hasLimit = initialLimit != null;
            dailyLimitCheckBox.setSelected(hasLimit);
            dailyLimitField
                    .setText(Integer.toString(hasLimit ? initialLimit : DeckService.DEFAULT_DAILY_NEW_CARDS_LIMIT));
            dailyLimitInputBox.setDisable(!hasLimit);
            updateLimitPreview();

            DialogHelper.configureFutureDatePicker(examDatePicker,
                    resources.getString("main.dialog.create_deck.exam_prompt"), logicalToday);
            boolean hasExam = initialExamDeadline != null;
            examModeCheckBox.setSelected(hasExam);
            examDatePicker.setValue(initialExamDeadline);
            examDatePicker.setDisable(!hasExam);
            updateExamPreview(false);

            archivedCheckBox.setSelected(initialArchived);
            saveButton.setDisable(true);
            Platform.runLater(root::requestFocus);
        } finally {
            loading = false;
        }
    }

    /**
     * <p>
     * Requirements: REQ-06.
     * </p>
     */
    @FXML
    private void handleBeginTitleEdit() {
        openTitleEditor(draftName);
        focusTextFieldEnd(deckNameField);
    }

    /**
     * <p>
     * Requirements: REQ-06.
     * </p>
     */
    @FXML
    private void handleConfirmTitleEdit() {
        if (!titleEditing) {
            return;
        }
        String candidate = deckNameField.getText() == null ? "" : deckNameField.getText().strip();
        if (candidate.isEmpty()) {
            showFieldError(deckNameField, ErrorMessageResolver.resolve(ErrorCode.DECK_NAME_EMPTY, resources));
            focusTextFieldEnd(deckNameField);
            return;
        }
        applyTitleText(candidate);
        clearFieldError(deckNameField);
        closeTitleEditor();
        updateSaveButtonState();
    }

    @FXML
    private void handleSave() {
        if (currentDeckId == null) {
            throw new IllegalStateException("Deck settings has not been initialized with a deck");
        }
        clearAllErrors();

        Integer parsedLimit = null;
        if (dailyLimitCheckBox.isSelected()) {
            OptionalInt parsed = parseNonNegativeInt(dailyLimitField.getText());
            if (parsed.isEmpty()) {
                showFieldError(dailyLimitField, resources.getString("deck_settings.limit.invalid"));
                focusTextFieldEnd(dailyLimitField);
                return;
            }
            parsedLimit = parsed.getAsInt();
        }

        LocalDate effectiveDeadline = null;
        if (examModeCheckBox.isSelected()) {
            effectiveDeadline = examDatePicker.getValue();
            if (effectiveDeadline == null) {
                showFieldError(examDatePicker, resources.getString("deck_settings.exam.missing"));
                Platform.runLater(examDatePicker::requestFocus);
                return;
            }
        }

        String effectiveName = currentRawName();
        try {
            deckService.updateDeckSettings(currentDeckId, effectiveName, parsedLimit, effectiveDeadline,
                    archivedCheckBox.isSelected());
            navigator.closeModal();
        } catch (ValidationException e) {
            handleValidationException(e);
        } catch (StorageException e) {
            LOG.error("Storage error while saving settings for deck {}", currentDeckId, e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleCancel() {
        if (confirmDiscardChanges()) {
            navigator.closeModal();
        }
    }

    /**
     * Cancels inline title editing, discarding unconfirmed text without closing the
     * modal window.
     */
    private void handleCancelTitleEdit() {
        clearFieldError(deckNameField);
        closeTitleEditor();
        updateSaveButtonState();
    }

    /**
     * Handles Escape by cancelling inline title editing when active, or prompting
     * to close the modal otherwise.
     */
    private void handleEscape() {
        if (titleEditing) {
            handleCancelTitleEdit();
            return;
        }
        handleCancel();
    }

    /**
     * Executes save shortcut only when unsaved modifications are present and the
     * save button is enabled.
     */
    private void handleShortcutSave() {
        if (!saveButton.isDisabled()) {
            handleSave();
        }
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
        ShortcutRegistry.register(root, Map.of(ShortcutRegistry.MODAL_CLOSE, this::handleEscape,
                ShortcutRegistry.EDITOR_SAVE, this::handleShortcutSave));
    }

    /**
     * Installs a close-request confirmation handler on the enclosing modal window
     * so clicking the system close button protects unsaved changes.
     */
    private void setupWindowCloseGuard() {
        root.sceneProperty().flatMap(Scene::windowProperty).addListener((_, oldWindow, newWindow) -> {
            if (oldWindow != null) {
                oldWindow.setOnCloseRequest(null);
            }
            if (newWindow != null) {
                newWindow.setOnCloseRequest(event -> {
                    if (!confirmDiscardChanges()) {
                        event.consume();
                    }
                });
            }
        });
    }

    /**
     * Attaches change listeners that maintain control enablement, live previews,
     * error clearing, and dirty-state tracking without shifting layout.
     */
    private void attachControlListeners() {
        bindFieldChange(deckNameField.textProperty(), deckNameField, this::onDeckNameChanged);
        bindToggleControl(dailyLimitCheckBox, dailyLimitInputBox, dailyLimitField, () -> {
            updateLimitPreview();
            updateSaveButtonState();
        });
        bindFieldChange(dailyLimitField.textProperty(), dailyLimitField, () -> {
            updateLimitPreview();
            updateSaveButtonState();
        });
        bindToggleControl(examModeCheckBox, examDatePicker, examDatePicker, () -> {
            updateExamPreview(true);
            updateSaveButtonState();
        });
        bindFieldChange(examDatePicker.valueProperty(), examDatePicker, () -> {
            updateExamPreview(true);
            updateSaveButtonState();
        });
        archivedCheckBox.selectedProperty().addListener((_, _, _) -> {
            if (!loading) {
                updateSaveButtonState();
            }
        });
    }

    /**
     * Runs {@code onChanged} and clears any validation error on {@code errorTarget}
     * when {@code property} changes outside initial loading.
     *
     * @param <T>         observed value type
     * @param property    observable input value property
     * @param errorTarget control whose error highlight should be cleared
     * @param onChanged   callback executed after clearing the field error
     */
    private <T> void bindFieldChange(ObservableValue<T> property, Control errorTarget, Runnable onChanged) {
        property.addListener((_, oldVal, newVal) -> {
            if (loading || Objects.equals(oldVal, newVal)) {
                return;
            }
            clearFieldError(errorTarget);
            onChanged.run();
        });
    }

    /**
     * Links a toggle switch to enable or disable its dependent node, clear errors
     * when turned off, and trigger {@code onToggled} outside initial loading.
     *
     * @param toggle      toggle switch control
     * @param dependent   node enabled only while the toggle is selected
     * @param errorTarget control whose error highlight is cleared when disabled
     * @param onToggled   callback executed after updating control state
     */
    private void bindToggleControl(CheckBox toggle, Node dependent, Control errorTarget, Runnable onToggled) {
        toggle.selectedProperty().addListener((_, _, selected) -> {
            if (loading) {
                return;
            }
            boolean enabled = Boolean.TRUE.equals(selected);
            dependent.setDisable(!enabled);
            if (!enabled) {
                clearFieldError(errorTarget);
            }
            onToggled.run();
        });
    }

    /**
     * Updates save button enablement when the deck name input changes during active
     * inline title editing.
     */
    private void onDeckNameChanged() {
        if (titleEditing) {
            updateSaveButtonState();
        }
    }

    /**
     * Routes a domain {@link ValidationException} to the corresponding inline field
     * highlight or displays a modal error dialog when unrecoverable here.
     *
     * @param exception domain validation failure
     */
    private void handleValidationException(ValidationException exception) {
        String localized = ErrorMessageResolver.resolve(exception, resources);
        switch (exception.getErrorCode()) {
        case DECK_NAME_EMPTY, DECK_NAME_DUPLICATE -> {
            if (!titleEditing) {
                openTitleEditor(currentRawName());
            }
            showFieldError(deckNameField, localized);
            focusTextFieldEnd(deckNameField);
        }
        case DECK_INVALID_EXAM_DEADLINE -> {
            showFieldError(examDatePicker, localized);
            Platform.runLater(examDatePicker::requestFocus);
        }
        default -> {
            LOG.warn("Validation failure updating deck {}: {}", currentDeckId, exception.getErrorCode());
            DialogHelper.showError(root, resources, exception);
            if (exception.getErrorCode() == ErrorCode.DECK_NOT_FOUND) {
                navigator.closeModal();
            }
        }
        }
    }

    /**
     * Checks whether any effective setting currently differs from the loaded
     * initial snapshot.
     *
     * @return {@code true} if saving or closing affects modified fields
     */
    private boolean hasUnsavedChanges() {
        String rawName = currentRawName();
        String normalizedName = rawName == null ? "" : rawName.strip();
        boolean nameChanged = !initialName.equals(normalizedName);
        LocalDate effectiveDeadline = examModeCheckBox.isSelected() ? examDatePicker.getValue() : null;
        boolean examChanged = !Objects.equals(initialExamDeadline, effectiveDeadline);
        boolean archivedChanged = archivedCheckBox.isSelected() != initialArchived;
        return nameChanged || isLimitChanged() || examChanged || archivedChanged;
    }

    /**
     * Evaluates whether the daily new-card limit differs from
     * {@link #initialLimit}, treating invalid input while enabled as a pending
     * change so the user can submit and receive inline validation feedback.
     *
     * @return {@code true} if the effective limit changed or contains invalid text
     */
    private boolean isLimitChanged() {
        if (!dailyLimitCheckBox.isSelected()) {
            return initialLimit != null;
        }
        OptionalInt parsed = parseNonNegativeInt(dailyLimitField.getText());
        if (parsed.isEmpty()) {
            return true;
        }
        return !Objects.equals(initialLimit, parsed.getAsInt());
    }

    /**
     * Synchronizes the save button enabled state with {@link #hasUnsavedChanges()}.
     */
    private void updateSaveButtonState() {
        saveButton.setDisable(!hasUnsavedChanges());
    }

    /**
     * Prompts for confirmation when unsaved edits exist before dismissing the
     * modal.
     *
     * @return {@code true} if the modal may close safely, {@code false} otherwise
     */
    private boolean confirmDiscardChanges() {
        if (!hasUnsavedChanges()) {
            return true;
        }
        return DialogHelper.confirm(root, resources, "deck_settings.dialog.unsaved.title",
                "deck_settings.dialog.unsaved.message");
    }

    /**
     * Switches the header title slot into inline editing mode seeded with
     * {@code initialText}.
     *
     * @param initialText text placed inside the name input field
     */
    private void openTitleEditor(String initialText) {
        deckNameField.setText(initialText == null ? "" : initialText);
        titleReadBox.setVisible(false);
        AnimationHelper.showWithFade(titleEditBox);
        titleEditing = true;
    }

    /**
     * Returns the header title slot to clean read-only label mode without letting
     * JavaFX auto-focus the first toggle switch.
     */
    private void closeTitleEditor() {
        if (deckNameField.isFocused()) {
            root.requestFocus();
        }
        titleEditing = false;
        titleEditBox.setVisible(false);
        titleReadBox.setVisible(true);
    }

    /**
     * Updates the draft deck name, read-only title label, and full-name tooltip.
     *
     * @param name non-blank deck name to display
     */
    private void applyTitleText(String name) {
        this.draftName = name;
        deckTitleLabel.setText(name);
        deckTitleLabel.setTooltip(new Tooltip(name));
    }

    /**
     * Returns the active un-persisted name string, reading live text while inline
     * title editing is active.
     *
     * @return current raw deck name
     */
    private String currentRawName() {
        return titleEditing ? deckNameField.getText() : draftName;
    }

    /**
     * Refreshes the daily limit pill readout without duplicating descriptive text.
     * 
     * <p>
     * Requirements: REQ-19.
     * </p>
     * 
     */
    private void updateLimitPreview() {
        if (!dailyLimitCheckBox.isSelected()) {
            studiedTodayPill.setText(
                    MessageFormat.format(resources.getString("deck_settings.limit.pill_unlimited"), studiedToday));
            return;
        }
        OptionalInt parsed = parseNonNegativeInt(dailyLimitField.getText());
        if (parsed.isEmpty()) {
            studiedTodayPill.setText(
                    MessageFormat.format(resources.getString("deck_settings.limit.pill_unlimited"), studiedToday));
            return;
        }
        studiedTodayPill.setText(MessageFormat.format(resources.getString("deck_settings.limit.pill_limited"),
                studiedToday, parsed.getAsInt()));
    }

    /**
     * Updates the Exam Mode countdown badge and hint text relative to
     * {@link #logicalToday}.
     * 
     * <p>
     * Requirements: REQ-14, REQ-19.
     * </p>
     *
     * @param animate {@code true} to fade badge transitions
     */
    private void updateExamPreview(boolean animate) {
        LocalDate deadline = examDatePicker.getValue();
        if (!examModeCheckBox.isSelected() || deadline == null) {
            examHintLabel.setText(resources.getString("deck_settings.exam.hint"));
            if (animate) {
                AnimationHelper.hideWithFade(examBadgeLabel);
            } else {
                examBadgeLabel.setVisible(false);
            }
            return;
        }

        examBadgeLabel.getStyleClass().removeAll("exam-badge-normal", "exam-badge-soon", "exam-badge-urgent");
        long daysRemaining = ChronoUnit.DAYS.between(logicalToday, deadline);
        if (daysRemaining < 0) {
            examBadgeLabel.setText(resources.getString("main.deck.badge.exam_overdue"));
            examBadgeLabel.getStyleClass().add("exam-badge-urgent");
            examHintLabel.setText(resources.getString("deck_settings.exam.hint_past"));
        } else if (daysRemaining == 0) {
            examBadgeLabel.setText(resources.getString("main.deck.badge.exam_today"));
            examBadgeLabel.getStyleClass().add("exam-badge-urgent");
            examHintLabel.setText(resources.getString("deck_settings.exam.hint_past"));
        } else {
            examBadgeLabel.setText(MessageFormat.format(resources.getString("main.deck.badge.exam"), daysRemaining));
            examBadgeLabel.getStyleClass()
                    .add(daysRemaining <= EXAM_SOON_DAYS ? "exam-badge-soon" : "exam-badge-normal");
            examHintLabel.setText(resources.getString("deck_settings.exam.hint"));
        }

        String formattedDate = FormatHelper.formatDate(deadline, resources.getLocale());
        examBadgeLabel.setTooltip(
                new Tooltip(MessageFormat.format(resources.getString("main.deck.badge.exam_tooltip"), formattedDate)));
        if (animate) {
            AnimationHelper.showWithFade(examBadgeLabel);
        } else {
            examBadgeLabel.setVisible(true);
        }
    }

    /**
     * Highlights the invalid control and swaps the footer hint for a localized
     * error message without altering modal height.
     *
     * @param target  control to highlight
     * @param message localized error text
     */
    private void showFieldError(Control target, String message) {
        if (!target.getStyleClass().contains(FIELD_ERROR_CLASS)) {
            target.getStyleClass().add(FIELD_ERROR_CLASS);
        }
        shortcutHintLabel.setVisible(false);
        footerErrorLabel.setText(message);
        AnimationHelper.showWithFade(footerErrorLabel);
    }

    /**
     * Clears the error highlight from {@code target} and restores the footer
     * shortcut hint when no fields remain invalid.
     *
     * @param target control to clear
     */
    private void clearFieldError(Control target) {
        if (target.getStyleClass().remove(FIELD_ERROR_CLASS) && !hasAnyFieldError()) {
            footerErrorLabel.setVisible(false);
            shortcutHintLabel.setVisible(true);
        }
    }

    /**
     * Removes error highlights from all inputs and restores the footer shortcut
     * hint.
     */
    private void clearAllErrors() {
        deckNameField.getStyleClass().remove(FIELD_ERROR_CLASS);
        dailyLimitField.getStyleClass().remove(FIELD_ERROR_CLASS);
        examDatePicker.getStyleClass().remove(FIELD_ERROR_CLASS);
        footerErrorLabel.setVisible(false);
        shortcutHintLabel.setVisible(true);
    }

    /**
     * Checks whether any editable control currently displays a validation error.
     *
     * @return {@code true} if at least one control is highlighted as invalid
     */
    private boolean hasAnyFieldError() {
        return deckNameField.getStyleClass().contains(FIELD_ERROR_CLASS)
                || dailyLimitField.getStyleClass().contains(FIELD_ERROR_CLASS)
                || examDatePicker.getStyleClass().contains(FIELD_ERROR_CLASS);
    }

    /**
     * Focuses a text field and moves the visual caret to the end, waiting for the
     * first real layout width when the control was previously hidden and unmanaged.
     *
     * @param field text field to focus
     */
    private static void focusTextFieldEnd(TextField field) {
        Platform.runLater(() -> {
            field.requestFocus();
            if (field.getWidth() > 0.0 && field.getSkin() != null) {
                moveCaretToEnd(field);
                return;
            }
            field.widthProperty().addListener(new ChangeListener<>() {
                @Override
                public void changed(ObservableValue<? extends Number> obs, Number oldWidth, Number newWidth) {
                    if (newWidth.doubleValue() > 0.0) {
                        field.widthProperty().removeListener(this);
                        Platform.runLater(() -> moveCaretToEnd(field));
                    }
                }
            });
        });
    }

    /**
     * Repositions the caret at the end of a focused text field without selecting
     * text, forcing skin caret geometry synchronization.
     *
     * @param field text field to update
     */
    private static void moveCaretToEnd(TextField field) {
        if (!field.isFocused()) {
            return;
        }
        int length = field.getLength();
        field.positionCaret(0);
        field.positionCaret(length);
        field.deselect();
    }

    /**
     * Parses a strict non-negative signed 32-bit decimal integer (digits only,
     * rejecting signs, internal whitespace, and overflow).
     *
     * @param raw input string to parse
     * @return parsed integer when valid, or {@link OptionalInt#empty()} otherwise
     */
    private static OptionalInt parseNonNegativeInt(String raw) {
        if (raw == null) {
            return OptionalInt.empty();
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return OptionalInt.empty();
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch < '0' || ch > '9') {
                return OptionalInt.empty();
            }
        }
        try {
            return OptionalInt.of(Integer.parseInt(trimmed));
        } catch (NumberFormatException _) {
            return OptionalInt.empty();
        }
    }

    /**
     * Binds {@code managedProperty} to {@code visibleProperty} on nodes whose
     * layout space must collapse when hidden.
     *
     * @param nodes nodes to bind
     */
    private static void bindManagedVisibility(Node... nodes) {
        for (Node node : nodes) {
            node.managedProperty().bind(node.visibleProperty());
        }
    }
}
