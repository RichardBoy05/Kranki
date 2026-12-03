package it.unibg.kranki.ui.navigation;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.SequencedMap;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import atlantafx.base.theme.PrimerDark;
import it.unibg.kranki.ui.helper.I18nManager;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Callback;

/**
 * JavaFX-based implementation of {@link Navigator} managing the primary stage,
 * modal window stack, FXML loading, resource bundles, and global styling.
 */
public class JavaFxNavigator implements Navigator {

    private static final Logger LOG = LogManager.getLogger(JavaFxNavigator.class);
    private static final String STYLESHEET_PATH = "/css/kranki.css";
    private static final String ICON_PATH_FORMAT = "/icons/kranki-icon-%d.png";
    private static final List<Integer> ICON_SIZES = List.of(16, 24, 32, 48, 64, 128, 256, 512);
    private static final double SCREEN_MARGIN = 16.0;

    private final Stage primaryStage;
    private final I18nManager i18nManager;
    private final SequencedMap<Stage, Runnable> modalWindows = new LinkedHashMap<>();
    private final List<Image> appIcons;

    private Callback<Class<?>, Object> controllerFactory;
    private Screen currentPrimaryScreen;
    private Consumer<FXMLLoader> currentPrimarySetup;

    /**
     * Creates a navigator bound to the given primary stage and i18n manager.
     *
     * @param primaryStage main application window
     * @param i18nManager  internationalization manager supplying active bundles
     */
    public JavaFxNavigator(Stage primaryStage, I18nManager i18nManager) {
        this.primaryStage = Objects.requireNonNull(primaryStage, "Primary stage must not be null");
        this.i18nManager = Objects.requireNonNull(i18nManager, "I18n manager must not be null");
        this.appIcons = loadAppIcons();

        this.primaryStage.maximizedProperty().addListener((_, _, isMaximized) -> {
            if (!isMaximized && currentPrimaryScreen != null && currentPrimaryScreen.isMaximized()
                    && primaryStage.getScene() != null && primaryStage.getScene().getRoot() != null) {
                Parent currentRoot = primaryStage.getScene().getRoot();
                Platform.runLater(() -> resizeAndCenterStage(primaryStage, currentRoot, true));
            }
        });
    }

    /**
     * Initializes the navigator with the controller factory and displays the
     * initial screen. Intended to be invoked exclusively during application
     * bootstrap.
     *
     * @param controllerFactory factory used by {@link FXMLLoader} to instantiate
     *                          controllers
     * @param initialScreen     first screen to display in the primary window
     */
    public void start(Callback<Class<?>, Object> controllerFactory, Screen initialScreen) {
        this.controllerFactory = Objects.requireNonNull(controllerFactory, "Controller factory must not be null");
        Objects.requireNonNull(initialScreen, "Initial screen must not be null");

        Application.setUserAgentStylesheet(new PrimerDark().getUserAgentStylesheet());
        applyIcons(primaryStage);
        goTo(initialScreen);
        primaryStage.show();
        fitStageToScreen(primaryStage, true);
        LOG.info("Navigator started with initial screen {}", initialScreen);
    }

    @Override
    public void goTo(Screen screen) {
        goTo(screen, null);
    }

    @Override
    public <C> void goTo(Screen screen, Consumer<C> controllerSetup) {
        Objects.requireNonNull(screen, "Screen must not be null");
        Consumer<FXMLLoader> setup = controllerSetup == null ? null
                : fxmlLoader -> controllerSetup.accept(fxmlLoader.getController());

        Parent root = loadRoot(screen, setup);

        while (!modalWindows.isEmpty()) {
            modalWindows.pollLastEntry().getKey().close();
        }

        Screen previousScreen = currentPrimaryScreen;
        currentPrimaryScreen = screen;
        currentPrimarySetup = setup;

        if (primaryStage.getScene() == null) {
            Scene scene = new Scene(root);
            applyStylesheet(scene);
            primaryStage.setScene(scene);
            if (screen.isMaximized()) {
                primaryStage.setMaximized(true);
            }
        } else {
            primaryStage.getScene().setRoot(root);
            applyPrimaryWindowMode(screen, previousScreen, root);
        }

        primaryStage.setTitle(resolveTitle(screen));
        LOG.debug("Navigated to primary screen {}", screen);
    }

    @Override
    public void openModal(Screen screen) {
        openModal(screen, null);
    }

    @Override
    public <C> void openModal(Screen screen, Consumer<C> controllerSetup) {
        Objects.requireNonNull(screen, "Screen must not be null");
        Consumer<FXMLLoader> setup = controllerSetup == null ? null
                : fxmlLoader -> controllerSetup.accept(fxmlLoader.getController());

        Parent root = loadRoot(screen, setup);
        Stage owner = modalWindows.isEmpty() ? primaryStage : modalWindows.lastEntry().getKey();

        Stage modalStage = new Stage();
        modalStage.initOwner(owner);
        modalStage.initModality(Modality.WINDOW_MODAL);
        modalStage.setTitle(resolveTitle(screen));
        applyIcons(modalStage);

        Scene modalScene = new Scene(root);
        applyStylesheet(modalScene);
        modalStage.setScene(modalScene);

        modalWindows.put(modalStage, () -> reloadModal(modalStage, screen, setup));
        modalStage.setOnHidden(_ -> {
            modalWindows.remove(modalStage);
            modalStage.setScene(null);
            LOG.debug("Closed modal screen {}", screen);
        });
        modalStage.show();
        fitStageToScreen(modalStage, true);
        LOG.debug("Opened modal screen {}", screen);
    }

    @Override
    public void closeModal() {
        var topEntry = modalWindows.pollLastEntry();
        if (topEntry != null) {
            topEntry.getKey().close();
        }
    }

    @Override
    public void reloadCurrentView() {
        if (currentPrimaryScreen == null) {
            LOG.warn("Ignoring view reload because no primary screen is active");
            return;
        }

        Parent primaryRoot = loadRoot(currentPrimaryScreen, currentPrimarySetup);
        primaryStage.getScene().setRoot(primaryRoot);
        primaryStage.setTitle(resolveTitle(currentPrimaryScreen));
        if (!currentPrimaryScreen.isMaximized() && !primaryStage.isMaximized()) {
            resizeAndCenterStage(primaryStage, primaryRoot, false);
        }

        for (Runnable reloadAction : List.copyOf(modalWindows.values())) {
            reloadAction.run();
        }
        LOG.debug("Reloaded active views for language {}", i18nManager.getCurrentLanguage());
    }

    /**
     * Loads the FXML root for the given screen and runs the optional controller
     * setup.
     *
     * @param screen target screen to load
     * @param setup  optional loader-level callback invoking target controller
     *               configuration
     * @return loaded root node
     */
    private Parent loadRoot(Screen screen, Consumer<FXMLLoader> setup) {
        if (controllerFactory == null) {
            throw new IllegalStateException("Navigator has not been started yet");
        }

        URL fxmlUrl = getClass().getResource(screen.getFxmlPath());
        if (fxmlUrl == null) {
            throw new IllegalStateException("FXML resource not found: " + screen.getFxmlPath());
        }

        FXMLLoader loader = new FXMLLoader(fxmlUrl, i18nManager.getBundle());
        loader.setControllerFactory(controllerFactory);

        Parent root;
        try {
            root = loader.load();
        } catch (IOException e) {
            LOG.error("Failed to load FXML view '{}' for screen {}", screen.getFxmlPath(), screen, e);
            throw new IllegalStateException("Unable to load FXML view: " + screen.getFxmlPath(), e);
        }

        if (setup != null) {
            if (loader.getController() == null) {
                throw new IllegalStateException("FXML view has no controller assigned: " + screen.getFxmlPath());
            }
            setup.accept(loader);
        }
        return root;
    }

    /**
     * Reloads an open modal stage with the active resource bundle while preserving
     * its setup.
     *
     * @param modalStage modal window to refresh
     * @param screen     screen displayed inside the modal
     * @param setup      optional controller setup callback to re-apply
     */
    private void reloadModal(Stage modalStage, Screen screen, Consumer<FXMLLoader> setup) {
        Parent modalRoot = loadRoot(screen, setup);
        modalStage.getScene().setRoot(modalRoot);
        modalStage.setTitle(resolveTitle(screen));
        if (!modalStage.isMaximized()) {
            resizeAndCenterStage(modalStage, modalRoot, false);
        }
    }

    /**
     * Applies workspace maximization or compact window sizing on the primary stage
     * according to the transition between the previous and target screens.
     *
     * @param screen         target primary screen
     * @param previousScreen previously displayed primary screen (may be
     *                       {@code null})
     * @param root           newly attached root node
     */
    private void applyPrimaryWindowMode(Screen screen, Screen previousScreen, Parent root) {
        boolean wasDifferentMode = previousScreen == null || previousScreen.isMaximized() != screen.isMaximized();
        if (screen.isMaximized()) {
            if (wasDifferentMode && !primaryStage.isMaximized()) {
                primaryStage.setMaximized(true);
            }
            return;
        }

        if (primaryStage.isMaximized()) {
            primaryStage.setMaximized(false);
            Platform.runLater(() -> resizeAndCenterStage(primaryStage, root, true));
            return;
        }

        resizeAndCenterStage(primaryStage, root, wasDifferentMode);
    }

    /**
     * Synchronously computes the target window size for a newly attached root,
     * clamps it to the current screen visual bounds, and positions the stage either
     * centered on screen or around its previous midpoint.
     *
     * @param stage          target window already showing a scene
     * @param root           newly attached root node
     * @param centerOnScreen {@code true} to center inside screen visual bounds,
     *                       {@code false} to preserve current midpoint while
     *                       clamping
     */
    private void resizeAndCenterStage(Stage stage, Parent root, boolean centerOnScreen) {
        if (!stage.isShowing() || Double.isNaN(stage.getWidth()) || Double.isNaN(stage.getHeight())
                || stage.getScene() == null || stage.getScene().getWidth() <= 0) {
            stage.sizeToScene();
            fitStageToScreen(stage, true);
            return;
        }

        double oldCenterX = stage.getX() + stage.getWidth() / 2.0;
        double oldCenterY = stage.getY() + stage.getHeight() / 2.0;
        double frameWidth = Math.max(0.0, stage.getWidth() - stage.getScene().getWidth());
        double frameHeight = Math.max(0.0, stage.getHeight() - stage.getScene().getHeight());

        root.applyCss();
        double contentWidth = Math.max(root.minWidth(-1), root.prefWidth(-1));
        double contentHeight = Math.max(root.minHeight(contentWidth), root.prefHeight(contentWidth));

        applyClampedBounds(stage, contentWidth + frameWidth, contentHeight + frameHeight, oldCenterX, oldCenterY,
                centerOnScreen);
    }

    /**
     * Clamps a newly shown stage size and position to the usable visual bounds of
     * its screen when it exceeds the available display area.
     *
     * @param stage  target window
     * @param center {@code true} to center within screen visual bounds,
     *               {@code false} to preserve current midpoint while clamping
     */
    private void fitStageToScreen(Stage stage, boolean center) {
        if (stage.isMaximized()) {
            return;
        }
        if (Double.isNaN(stage.getWidth()) || Double.isNaN(stage.getHeight())) {
            Platform.runLater(() -> fitStageToScreen(stage, center));
            return;
        }

        double centerX = stage.getX() + stage.getWidth() / 2.0;
        double centerY = stage.getY() + stage.getHeight() / 2.0;
        applyClampedBounds(stage, stage.getWidth(), stage.getHeight(), centerX, centerY, center);
    }

    /**
     * Applies desired window dimensions clamped to usable screen bounds and
     * positions the stage either centered on screen or around the supplied
     * midpoint.
     *
     * @param stage          target window
     * @param desiredWidth   unclamped outer window width
     * @param desiredHeight  unclamped outer window height
     * @param centerX        horizontal midpoint to preserve when not centering on
     *                       screen
     * @param centerY        vertical midpoint to preserve when not centering on
     *                       screen
     * @param centerOnScreen {@code true} to center inside screen visual bounds
     */
    private void applyClampedBounds(Stage stage, double desiredWidth, double desiredHeight, double centerX,
            double centerY, boolean centerOnScreen) {
        Rectangle2D bounds = resolveScreenBounds(stage);
        double maxWidth = Math.max(1.0, bounds.getWidth() - SCREEN_MARGIN);
        double maxHeight = Math.max(1.0, bounds.getHeight() - SCREEN_MARGIN);

        double clampedWidth = Math.min(desiredWidth, maxWidth);
        double clampedHeight = Math.min(desiredHeight, maxHeight);
        if (Math.abs(stage.getWidth() - clampedWidth) > 0.5) {
            stage.setWidth(clampedWidth);
        }
        if (Math.abs(stage.getHeight() - clampedHeight) > 0.5) {
            stage.setHeight(clampedHeight);
        }

        if (centerOnScreen) {
            stage.setX(bounds.getMinX() + (bounds.getWidth() - clampedWidth) / 2.0);
            stage.setY(bounds.getMinY() + (bounds.getHeight() - clampedHeight) / 2.0);
            return;
        }

        double targetX = Math.clamp(centerX - clampedWidth / 2.0, bounds.getMinX(),
                Math.max(bounds.getMinX(), bounds.getMaxX() - clampedWidth));
        double targetY = Math.clamp(centerY - clampedHeight / 2.0, bounds.getMinY(),
                Math.max(bounds.getMinY(), bounds.getMaxY() - clampedHeight));
        stage.setX(targetX);
        stage.setY(targetY);
    }

    /**
     * Resolves the usable visual bounds of the screen currently intersecting the
     * given stage, falling back to the primary screen.
     *
     * @param stage target window
     * @return usable visual bounds excluding OS taskbars and docks
     */
    private Rectangle2D resolveScreenBounds(Stage stage) {
        if (!Double.isNaN(stage.getX()) && !Double.isNaN(stage.getY()) && stage.getWidth() > 0
                && stage.getHeight() > 0) {
            var matching = javafx.stage.Screen.getScreensForRectangle(stage.getX(), stage.getY(), stage.getWidth(),
                    stage.getHeight());
            if (!matching.isEmpty()) {
                return matching.getFirst().getVisualBounds();
            }
        }
        return javafx.stage.Screen.getPrimary().getVisualBounds();
    }

    /**
     * Attaches the global CSS stylesheet to the given scene if present on the
     * classpath.
     *
     * @param scene scene to style
     */
    private void applyStylesheet(Scene scene) {
        URL cssUrl = getClass().getResource(STYLESHEET_PATH);
        if (cssUrl == null) {
            LOG.warn("Stylesheet '{}' not found on classpath", STYLESHEET_PATH);
            return;
        }
        scene.getStylesheets().add(cssUrl.toExternalForm());
    }

    /**
     * Resolves the localized window title for the given screen from the active
     * bundle.
     *
     * @param screen target screen
     * @return localized title string, or {@code screen.name()} as fallback
     */
    private String resolveTitle(Screen screen) {
        ResourceBundle bundle = i18nManager.getBundle();
        String titleKey = screen.getTitleKey();
        if (bundle.containsKey(titleKey)) {
            return bundle.getString(titleKey);
        }
        LOG.warn("Missing i18n title key '{}' for screen {}", titleKey, screen);
        return screen.name();
    }

    /**
     * Loads the application icon set across supported resolutions.
     *
     * @return immutable list of successfully loaded icon images
     */
    private List<Image> loadAppIcons() {
        List<Image> loaded = new ArrayList<>(ICON_SIZES.size());
        for (int size : ICON_SIZES) {
            String path = ICON_PATH_FORMAT.formatted(size);
            try (InputStream stream = getClass().getResourceAsStream(path)) {
                if (stream == null) {
                    LOG.warn("Application icon resource not found: {}", path);
                    continue;
                }
                Image image = new Image(stream);
                if (image.isError()) {
                    LOG.warn("Failed to decode application icon '{}'", path, image.getException());
                    continue;
                }
                loaded.add(image);
            } catch (IOException e) {
                LOG.warn("Failed to read application icon '{}'", path, e);
            }
        }
        return List.copyOf(loaded);
    }

    /**
     * Attaches the loaded application icons to the given window.
     *
     * @param stage target window
     */
    private void applyIcons(Stage stage) {
        if (!appIcons.isEmpty()) {
            stage.getIcons().setAll(appIcons);
        }
    }
}
