package it.unibg.kranki.ui.controller;

import java.text.MessageFormat;
import java.time.LocalTime;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.PreferencesView;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.I18nManager;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.VBox;
import javafx.stage.WindowEvent;
import javafx.util.StringConverter;

/**
 * Controller for the global preferences modal handling UI language, logical-day
 * rollover time, and automatic burying of newly created flashcards.
 *
 * <p>
 * Requirements: REQ-20, REQ-23.
 * </p>
 */
public class SettingsController {

    private static final Logger LOG = LogManager.getLogger(SettingsController.class);
    private static final int MAX_HOUR = 23;
    private static final int MAX_MINUTE = 59;

    private final WorkspaceService workspaceService;
    private final Navigator navigator;
    private final I18nManager i18nManager;

    @FXML
    private ResourceBundle resources;

    @FXML
    private Parent root;

    @FXML
    private VBox settingsSheet;

    @FXML
    private ToggleGroup languageToggleGroup;

    @FXML
    private ToggleButton italianToggle;

    @FXML
    private ToggleButton englishToggle;

    @FXML
    private Spinner<Integer> rolloverHourSpinner;

    @FXML
    private Spinner<Integer> rolloverMinuteSpinner;

    @FXML
    private CheckBox autoBuryCheckBox;

    @FXML
    private Label shortcutHintLabel;

    @FXML
    private Button cancelButton;

    @FXML
    private Button saveButton;

    private AppLanguage initialLanguage;
    private LocalTime initialRolloverTime;
    private boolean initialAutoBury;
    private boolean loading;

    SettingsController(WorkspaceService workspaceService, Navigator navigator, I18nManager i18nManager) {
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
        this.i18nManager = Objects.requireNonNull(i18nManager, "I18n manager must not be null");
    }

    @FXML
    private void initialize() {
        setupLanguageSwitch();
        setupTimeSpinners();
        autoBuryCheckBox.selectedProperty().addListener((_, oldVal, newVal) -> notifyIfChanged(oldVal, newVal));
        shortcutHintLabel.setText(MessageFormat.format(resources.getString("settings.hint.shortcuts"),
                ShortcutRegistry.EDITOR_SAVE.getDisplayText(), ShortcutRegistry.MODAL_CLOSE.getDisplayText()));

        setupShortcuts();
        setupWindowCloseGuard();
        loadCurrentPreferences();

        AnimationHelper.playEntrance(root, settingsSheet);
        Platform.runLater(root::requestFocus);
    }

    @FXML
    private void handleSave() {
        commitSpinnerText(rolloverHourSpinner);
        commitSpinnerText(rolloverMinuteSpinner);
        if (!hasUnsavedChanges()) {
            navigator.closeModal();
            return;
        }

        AppLanguage selectedLanguage = selectedLanguage();
        LocalTime selectedRollover = selectedRolloverTime();
        boolean selectedAutoBury = autoBuryCheckBox.isSelected();

        try {
            workspaceService.updatePreferences(selectedLanguage, selectedRollover, selectedAutoBury);
        } catch (StorageException e) {
            LOG.error("Storage error while saving user preferences", e);
            DialogHelper.showError(root, resources, e);
            return;
        }

        if (selectedLanguage != i18nManager.getCurrentLanguage()) {
            i18nManager.setLanguage(selectedLanguage);
            navigator.closeModal();
            navigator.reloadCurrentView();
        } else {
            navigator.closeModal();
        }
    }

    @FXML
    private void handleCancel() {
        if (confirmDiscardChanges()) {
            navigator.closeModal();
        }
    }

    /**
     * Prevents both language toggles from being deselected simultaneously and
     * updates save button enablement on selection changes.
     */
    private void setupLanguageSwitch() {
        languageToggleGroup.selectedToggleProperty().addListener((_, oldToggle, newToggle) -> {
            if (newToggle == null) {
                languageToggleGroup.selectToggle(oldToggle == null ? italianToggle : oldToggle);
                return;
            }
            notifyIfChanged(oldToggle, newToggle);
        });
    }

    /**
     * Initializes both editable time spinners with bounded wrap-around factories.
     */
    private void setupTimeSpinners() {
        configureTimeSpinner(rolloverHourSpinner, MAX_HOUR);
        configureTimeSpinner(rolloverMinuteSpinner, MAX_MINUTE);
    }

    /**
     * Configures an editable integer spinner covering {@code [0, maxValue]} with
     * zero-padded formatting, constrained numeric input, select-all on focus,
     * commit on focus loss or arrow step, wheel scrolling, and live dirty tracking.
     *
     * @param spinner  target spinner control
     * @param maxValue inclusive maximum allowed value ({@code 23} or {@code 59})
     */
    private void configureTimeSpinner(Spinner<Integer> spinner, int maxValue) {
        SpinnerValueFactory.IntegerSpinnerValueFactory factory = new SpinnerValueFactory.IntegerSpinnerValueFactory(0,
                maxValue, 0);
        factory.setWrapAround(true);
        factory.setConverter(boundedTwoDigitConverter(factory, maxValue));
        spinner.setValueFactory(factory);
        spinner.setEditable(true);
        spinner.setOnScroll(event -> handleSpinnerScroll(event, spinner));

        TextField editor = spinner.getEditor();
        spinner.valueProperty().addListener((_, oldVal, newVal) -> handleSpinnerValueChanged(editor, oldVal, newVal));
        editor.setTextFormatter(
                new TextFormatter<>(change -> isValidTimeDraft(change.getControlNewText(), maxValue) ? change : null));
        editor.textProperty().addListener((_, oldVal, newVal) -> notifyIfChanged(oldVal, newVal));
        editor.addEventFilter(KeyEvent.KEY_PRESSED, event -> handleSpinnerKeyPressed(event, spinner));
        editor.focusedProperty().addListener((_, _, focused) -> handleSpinnerFocusChanged(spinner, editor, focused));
    }

    /**
     * Updates dirty state after a spinner value change and moves the caret to the
     * end when the editor is focused so stepping never leaves the caret before the
     * digits.
     *
     * @param editor inner text editor node
     * @param oldVal previous spinner value
     * @param newVal updated spinner value
     */
    private void handleSpinnerValueChanged(TextField editor, Integer oldVal, Integer newVal) {
        notifyIfChanged(oldVal, newVal);
        if (editor.isFocused()) {
            Platform.runLater(() -> {
                if (editor.isFocused()) {
                    editor.end();
                }
            });
        }
    }

    /**
     * Commits pending typed input before JavaFX processes Up/Down arrow stepping.
     *
     * @param event   key-pressed event on the spinner editor
     * @param spinner owning spinner control
     */
    private static void handleSpinnerKeyPressed(KeyEvent event, Spinner<Integer> spinner) {
        if (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN) {
            commitSpinnerText(spinner);
        }
    }

    /**
     * Refreshes save button enablement when a control value genuinely changes
     * outside initial loading.
     *
     * @param oldVal previous control value
     * @param newVal new control value
     */
    private void notifyIfChanged(Object oldVal, Object newVal) {
        if (!loading && !Objects.equals(oldVal, newVal)) {
            updateSaveButtonState();
        }
    }

    /**
     * Selects all digits when entering a spinner editor and commits/normalizes the
     * typed value when focus leaves.
     *
     * @param spinner owning spinner control
     * @param editor  inner text editor node
     * @param focused current focus state
     */
    private void handleSpinnerFocusChanged(Spinner<Integer> spinner, TextField editor, Boolean focused) {
        if (Boolean.TRUE.equals(focused)) {
            Platform.runLater(() -> {
                if (editor.isFocused()) {
                    editor.selectAll();
                }
            });
            return;
        }
        commitSpinnerText(spinner);
        if (!loading) {
            updateSaveButtonState();
        }
    }

    /**
     * Registers scoped keyboard shortcuts for closing and saving the modal.
     *
     * <p>
     * Requirements: REQ-23.
     * </p>
     */
    private void setupShortcuts() {
        ShortcutRegistry.register(root, Map.of(ShortcutRegistry.MODAL_CLOSE, this::handleCancel,
                ShortcutRegistry.EDITOR_SAVE, this::handleShortcutSave));
    }

    /**
     * Installs a close-request guard on the hosting modal window so clicking the
     * system close button confirms discarding unsaved edits.
     */
    private void setupWindowCloseGuard() {
        root.sceneProperty().flatMap(Scene::windowProperty).addListener((_, oldWindow, newWindow) -> {
            if (oldWindow != null) {
                oldWindow.setOnCloseRequest(null);
            }
            if (newWindow != null) {
                newWindow.setOnCloseRequest(this::handleCloseRequest);
            }
        });
    }

    /**
     * Loads persisted global preferences into the modal controls and captures the
     * baseline snapshot used for dirty tracking.
     */
    private void loadCurrentPreferences() {
        loading = true;
        try {
            PreferencesView prefs = workspaceService.getPreferences();
            initialLanguage = prefs.language();
            initialRolloverTime = prefs.rolloverTime();
            initialAutoBury = prefs.autoBuryNewCards();

            ToggleButton targetToggle = switch (initialLanguage) {
            case IT -> italianToggle;
            case EN -> englishToggle;
            };
            languageToggleGroup.selectToggle(targetToggle);
            setSpinnerValue(rolloverHourSpinner, initialRolloverTime.getHour());
            setSpinnerValue(rolloverMinuteSpinner, initialRolloverTime.getMinute());
            autoBuryCheckBox.setSelected(initialAutoBury);
            saveButton.setDisable(true);
        } finally {
            loading = false;
        }
    }

    /**
     * Triggers saving via keyboard shortcut only when unsaved edits exist.
     */
    private void handleShortcutSave() {
        if (!saveButton.isDisabled()) {
            handleSave();
        }
    }

    /**
     * Prevents closing the modal via the system window button when the user chooses
     * to keep editing unsaved changes.
     *
     * @param event window close request event
     */
    private void handleCloseRequest(WindowEvent event) {
        if (!confirmDiscardChanges()) {
            event.consume();
        }
    }

    /**
     * Checks whether any preference control differs from the initially loaded
     * snapshot, reading valid uncommitted spinner drafts live.
     *
     * @return {@code true} if unsaved changes are present
     */
    private boolean hasUnsavedChanges() {
        return selectedLanguage() != initialLanguage || !selectedRolloverTime().equals(initialRolloverTime)
                || autoBuryCheckBox.isSelected() != initialAutoBury;
    }

    /**
     * Synchronizes save button enablement with {@link #hasUnsavedChanges()}.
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
        return DialogHelper.confirm(root, resources, "settings.dialog.unsaved.title",
                "settings.dialog.unsaved.message");
    }

    /**
     * Returns the {@link AppLanguage} corresponding to the selected language
     * toggle.
     *
     * @return selected application language
     */
    private AppLanguage selectedLanguage() {
        return englishToggle.isSelected() ? AppLanguage.EN : AppLanguage.IT;
    }

    /**
     * Builds the selected minute-precision rollover {@link LocalTime} from the hour
     * and minute spinners, honoring valid live editor text.
     *
     * @return selected rollover time
     */
    private LocalTime selectedRolloverTime() {
        return LocalTime.of(parseSpinnerInt(rolloverHourSpinner), parseSpinnerInt(rolloverMinuteSpinner));
    }

    /**
     * Steps the focused spinner up or down in response to vertical mouse-wheel
     * scrolling, keeps the caret at the end synchronously to prevent flicker, and
     * consumes the event so enclosing scroll panes stay stationary.
     *
     * @param event   scroll event received on the spinner
     * @param spinner target spinner control
     */
    private static void handleSpinnerScroll(ScrollEvent event, Spinner<Integer> spinner) {
        TextField editor = spinner.getEditor();
        boolean focused = spinner.isFocused() || editor.isFocused();
        if (spinner.isDisabled() || !focused || event.getDeltaY() == 0.0) {
            return;
        }
        commitSpinnerText(spinner);
        if (event.getDeltaY() > 0.0) {
            spinner.increment();
        } else {
            spinner.decrement();
        }
        if (editor.isFocused()) {
            editor.end();
        }
        event.consume();
    }

    /**
     * Commits and zero-pads the current editor text into the spinner value factory,
     * skipping redundant editor rewrites when already formatted.
     *
     * @param spinner target spinner control
     */
    private static void commitSpinnerText(Spinner<Integer> spinner) {
        SpinnerValueFactory<Integer> factory = spinner.getValueFactory();
        Integer value = factory.getConverter().fromString(spinner.getEditor().getText());
        factory.setValue(value);
        String formatted = factory.getConverter().toString(value);
        if (!formatted.equals(spinner.getEditor().getText())) {
            spinner.getEditor().setText(formatted);
        }
    }

    /**
     * Sets both the spinner factory value and its formatted editor display text.
     *
     * @param spinner target spinner control
     * @param value   value to apply
     */
    private static void setSpinnerValue(Spinner<Integer> spinner, int value) {
        SpinnerValueFactory<Integer> factory = spinner.getValueFactory();
        factory.setValue(value);
        spinner.getEditor().setText(factory.getConverter().toString(value));
    }

    /**
     * Reads the integer represented by the spinner's current editor draft, falling
     * back to the committed factory value when empty or unparseable.
     *
     * @param spinner target spinner control
     * @return effective integer value
     */
    private static int parseSpinnerInt(Spinner<Integer> spinner) {
        SpinnerValueFactory<Integer> factory = spinner.getValueFactory();
        Integer fallback = Objects.requireNonNull(factory.getValue(), "Spinner value must not be null");
        Integer parsed = factory.getConverter().fromString(spinner.getEditor().getText());
        return parsed == null ? fallback : parsed;
    }

    /**
     * Validates an in-progress numeric spinner edit, allowing an empty string while
     * rejecting non-digits, lengths above two characters, and values exceeding
     * {@code maxValue}.
     *
     * @param candidate proposed editor text
     * @param maxValue  inclusive maximum allowed value
     * @return {@code true} if the edit should be accepted
     */
    private static boolean isValidTimeDraft(String candidate, int maxValue) {
        if (candidate.isEmpty()) {
            return true;
        }
        if (candidate.length() > 2) {
            return false;
        }
        for (int i = 0; i < candidate.length(); i++) {
            char ch = candidate.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return Integer.parseInt(candidate) <= maxValue;
    }

    /**
     * Builds a two-digit zero-padded converter that safely clamps parsed numbers
     * into {@code [0, maxValue]} and falls back to the current factory value on
     * empty or invalid input.
     *
     * @param factory  owning spinner value factory supplying fallback values
     * @param maxValue inclusive maximum allowed value
     * @return safe integer {@link StringConverter}
     */
    private static StringConverter<Integer> boundedTwoDigitConverter(SpinnerValueFactory<Integer> factory,
            int maxValue) {
        return new StringConverter<>() {
            @Override
            public String toString(Integer value) {
                return value == null ? "" : "%02d".formatted(value);
            }

            @Override
            public Integer fromString(String text) {
                int fallback = factory.getValue() == null ? 0 : factory.getValue();
                if (text == null) {
                    return fallback;
                }
                String trimmed = text.strip();
                if (trimmed.isEmpty()) {
                    return fallback;
                }
                try {
                    return Math.clamp(Integer.parseInt(trimmed), 0, maxValue);
                } catch (NumberFormatException _) {
                    return fallback;
                }
            }
        };
    }
}
