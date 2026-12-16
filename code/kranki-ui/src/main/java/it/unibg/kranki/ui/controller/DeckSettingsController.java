package it.unibg.kranki.ui.controller;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;

/**
 * Temporary controller for testing deck renaming and Exam Mode deadline
 * updates.
 */
public class DeckSettingsController {

    private static final Logger LOG = LogManager.getLogger(DeckSettingsController.class);

    private final DeckService deckService;
    private final Navigator navigator;

    @FXML
    private Parent root;

    @FXML
    private ResourceBundle resources;

    @FXML
    private TextField nameField;

    @FXML
    private CheckBox examCheckBox;

    @FXML
    private DatePicker examDatePicker;

    @FXML
    private Button saveButton;

    private DeckSummary loadedDeck;

    DeckSettingsController(DeckService deckService, Navigator navigator) {
        this.deckService = Objects.requireNonNull(deckService, "Deck service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @FXML
    private void initialize() {
        configureExamDatePicker();
        saveButton.disableProperty().bind(examCheckBox.selectedProperty().and(examDatePicker.valueProperty().isNull()));
        ShortcutRegistry.register(root, Map.of(ShortcutRegistry.MODAL_CLOSE, this::handleClose));
    }

    /**
     * Loads the current deck metadata into the settings form.
     *
     * @param deckId identifier of the target deck
     */
    public void loadDeck(String deckId) {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        try {
            this.loadedDeck = deckService.getDeck(deckId);
        } catch (ValidationException e) {
            LOG.warn("Unable to open settings for missing deck {}", deckId, e);
            DialogHelper.showError(root, resources, e);
            Platform.runLater(navigator::closeModal);
            return;
        }
        nameField.setText(loadedDeck.name());
        LocalDate deadline = loadedDeck.examDeadline();
        examCheckBox.setSelected(deadline != null);
        examDatePicker.setValue(deadline);
    }

    @FXML
    private void handleSave() {
        if (loadedDeck == null) {
            return;
        }
        String candidateName = nameField.getText() == null ? "" : nameField.getText();
        LocalDate targetDeadline = examCheckBox.isSelected() ? examDatePicker.getValue() : null;
        try {
            if (!candidateName.trim().equals(loadedDeck.name())) {
                deckService.renameDeck(loadedDeck.id(), candidateName);
                loadedDeck = deckService.getDeck(loadedDeck.id());
            }
            if (!Objects.equals(targetDeadline, loadedDeck.examDeadline())) {
                deckService.setExamDeadline(loadedDeck.id(), targetDeadline);
            }
            navigator.closeModal();
        } catch (ValidationException | StorageException e) {
            LOG.warn("Failed to save temporary deck settings for deck {}", loadedDeck.id(), e);
            DialogHelper.showError(root, resources, e);
        }
    }

    @FXML
    private void handleClose() {
        navigator.closeModal();
    }

    /**
     * Configures the non-editable exam date picker to stay empty by default, allow
     * opening by clicking anywhere on the field, and restrict dates from tomorrow
     * up to 50 years ahead.
     */
    private void configureExamDatePicker() {
        DialogHelper.configureFutureDatePicker(examDatePicker, null);
        examDatePicker.disableProperty().bind(examCheckBox.selectedProperty().not());
    }
}
