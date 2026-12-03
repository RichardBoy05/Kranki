package it.unibg.kranki.ui.controller;

import java.util.Objects;

import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.ui.helper.I18nManager;
import it.unibg.kranki.ui.navigation.Navigator;
import javafx.fxml.FXML;
import javafx.scene.Parent;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;

/**
 * Controller for global application preferences and live language selection.
 */
public class SettingsController {

    private final WorkspaceService workspaceService;
    private final Navigator navigator;
    private final I18nManager i18nManager;

    @FXML
    private Parent root;

    @FXML
    private ToggleGroup languageToggleGroup;

    @FXML
    private ToggleButton itToggle;

    @FXML
    private ToggleButton enToggle;

    SettingsController(WorkspaceService workspaceService, Navigator navigator, I18nManager i18nManager) {
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
        this.i18nManager = Objects.requireNonNull(i18nManager, "I18n manager must not be null");
    }

    @FXML
    private void initialize() {
        AppLanguage currentLanguage = i18nManager.getCurrentLanguage();
        itToggle.setSelected(currentLanguage == AppLanguage.IT);
        enToggle.setSelected(currentLanguage == AppLanguage.EN);

        languageToggleGroup.selectedToggleProperty().addListener((_, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            AppLanguage selectedLanguage = enToggle.equals(newToggle) ? AppLanguage.EN : AppLanguage.IT;
            if (selectedLanguage != i18nManager.getCurrentLanguage()) {
                i18nManager.setLanguage(selectedLanguage);
                navigator.reloadCurrentView();
            }
        });
    }

    @FXML
    private void handleClose() {
        navigator.closeModal();
    }
}
