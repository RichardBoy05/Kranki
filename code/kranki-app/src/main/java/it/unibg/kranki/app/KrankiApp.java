package it.unibg.kranki.app;

import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.port.AuthGateway;
import it.unibg.kranki.core.service.AuthService;
import it.unibg.kranki.core.service.DeckService;
import it.unibg.kranki.core.service.StudyService;
import it.unibg.kranki.core.service.SyncService;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.db.config.FirebaseConfig;
import it.unibg.kranki.db.config.LocalConfig;
import it.unibg.kranki.db.firebase.FirebaseAuthGateway;
import it.unibg.kranki.db.firebase.FirebaseRestClient;
import it.unibg.kranki.ui.controller.ControllerFactory;
import it.unibg.kranki.ui.helper.I18nManager;
import it.unibg.kranki.ui.navigation.JavaFxNavigator;
import it.unibg.kranki.ui.navigation.Screen;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * Composition Root responsible for wiring DB, CORE, and UI modules and
 * displaying the initial screen.
 */
public class KrankiApp extends Application {

    private static final Logger LOG = LogManager.getLogger(KrankiApp.class);

    @Override
    public void start(Stage primaryStage) {
        Thread.UncaughtExceptionHandler crashHandler = (thread, throwable) -> LOG
                .fatal("Uncaught exception on thread {}", thread.getName(), throwable);
        Thread.setDefaultUncaughtExceptionHandler(crashHandler);
        Thread.currentThread().setUncaughtExceptionHandler(crashHandler);

        LOG.info("Starting Kranki application...");

        LocalConfig localConfig = new LocalConfig();
        FirebaseConfig firebaseConfig = new FirebaseConfig();
        FirebaseRestClient firebaseRestClient = new FirebaseRestClient(firebaseConfig);
        AuthGateway authGateway = new FirebaseAuthGateway(firebaseRestClient, localConfig);

        WorkspaceNotifier workspaceNotifier = new WorkspaceNotifier();
        AuthService authService = new AuthService(authGateway);
        WorkspaceService workspaceService = new WorkspaceService(workspaceNotifier);
        DeckService deckService = new DeckService(workspaceNotifier);
        StudyService studyService = new StudyService(workspaceNotifier);
        SyncService syncService = new SyncService(workspaceNotifier);

        I18nManager i18nManager = new I18nManager();
        JavaFxNavigator navigator = new JavaFxNavigator(primaryStage, i18nManager);
        ControllerFactory controllerFactory = new ControllerFactory(authService, workspaceService, deckService,
                studyService, syncService, navigator, i18nManager);

        Optional<String> restoredUser = authService.restoreSession();
        Screen initialScreen = restoredUser.isPresent() ? Screen.MAIN : Screen.LOGIN;
        LOG.info("Session restore completed (authenticated={}), opening {}", restoredUser.isPresent(), initialScreen);

        navigator.start(controllerFactory, initialScreen);
    }

    @Override
    public void stop() {
        LOG.info("Shutting down Kranki application...");
    }
}
