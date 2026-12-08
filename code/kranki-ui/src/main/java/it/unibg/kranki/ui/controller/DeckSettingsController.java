package it.unibg.kranki.ui.controller;

import java.util.Objects;

import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.ui.navigation.Navigator;
import javafx.fxml.FXML;
import javafx.scene.Parent;
import javafx.scene.control.Label;

public class DeckSettingsController {

    private final DeckService deckService;
    private final Navigator navigator;

    @FXML
    private Parent root;

    @FXML
    private Label deckInfoLabel;

    DeckSettingsController(DeckService deckService, Navigator navigator) {
        this.deckService = Objects.requireNonNull(deckService, "Deck service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @FXML
    private void initialize() {
        deckInfoLabel.setText("No deckId received");
    }

    public void loadDeck(String deckId) {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        deckInfoLabel.setText("Consumer deckId: " + deckId);
    }

    @FXML
    private void handleClose() {
        navigator.closeModal();
    }
}
