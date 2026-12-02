package it.unibg.kranki.ui.navigation;

/**
 * Enumerates all application views and maps each one to its FXML resource,
 * internationalization title key, and preferred window maximization behavior.
 */
public enum Screen {

    LOGIN("/fxml/login.fxml", "screen.login.title", false), 
    MAIN("/fxml/main.fxml", "screen.main.title", true),
    DECK_SETTINGS("/fxml/deck_settings.fxml", "screen.deck_settings.title", false),
    BROWSER("/fxml/browser.fxml", "screen.browser.title", true),
    CARD_EDITOR("/fxml/card_editor.fxml", "screen.card_editor.title", false),
    STUDY_SESSION("/fxml/study_session.fxml", "screen.study_session.title", true),
    STATS("/fxml/stats.fxml", "screen.stats.title", true),
    SETTINGS("/fxml/settings.fxml", "screen.settings.title", false),
    CONFLICT_DIALOG("/fxml/conflict_dialog.fxml", "screen.conflict_dialog.title", false),
    PUBLIC_CATALOG("/fxml/public_catalog.fxml", "screen.public_catalog.title", false);

    private final String fxmlPath;
    private final String titleKey;
    private final boolean maximized;

    Screen(String fxmlPath, String titleKey, boolean maximized) {
        this.fxmlPath = fxmlPath;
        this.titleKey = titleKey;
        this.maximized = maximized;
    }

    /**
     * Returns the classpath location of the FXML file for this screen.
     *
     * @return classpath-relative FXML path
     */
    public String getFxmlPath() {
        return fxmlPath;
    }

    /**
     * Returns the resource bundle key used for the window title.
     *
     * @return i18n title key
     */
    public String getTitleKey() {
        return titleKey;
    }

    /**
     * Indicates whether this screen represents a workspace view intended to open
     * maximized when displayed in the primary stage.
     *
     * @return {@code true} if the view opens maximized, {@code false} for compact
     *         or modal views
     */
    public boolean isMaximized() {
        return maximized;
    }
}
