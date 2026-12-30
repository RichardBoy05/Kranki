package it.unibg.kranki.ui.controller;

import java.util.Objects;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import atlantafx.base.controls.PasswordTextField;
import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.KrankiException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.service.AuthService;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.DialogHelper;
import it.unibg.kranki.ui.helper.ErrorMessageResolver;
import it.unibg.kranki.ui.helper.I18nManager;
import it.unibg.kranki.ui.navigation.Navigator;
import it.unibg.kranki.ui.navigation.Screen;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;

/**
 * Controller for the user login and registration view.
 *
 * <p>
 * Requirements: REQ-01.
 * </p>
 */
public class LoginController {

    private static final Logger LOG = LogManager.getLogger(LoginController.class);

    private static final String FIELD_ERROR_CLASS = "field-error";
    private static final char PASSWORD_BULLET = '\u2022';

    private static final String EYE_OPEN_SVG = "M 8 3 C 4.67 3 1.82 5.07 0.67 8 C 1.82 10.93 4.67 13 8 13 "
            + "C 11.33 13 14.18 10.93 15.33 8 C 14.18 5.07 11.33 3 8 3 Z "
            + "M 8 11.33 A 3.33 3.33 0 1 1 8 4.67 A 3.33 3.33 0 1 1 8 11.33 Z "
            + "M 8 6 A 2 2 0 1 0 8 10 A 2 2 0 1 0 8 6 Z";

    private static final String EYE_SLASH_SVG = "M 8 4.67 C 9.84 4.67 11.33 6.16 11.33 8 "
            + "C 11.33 8.43 11.25 8.84 11.09 9.22 L 13.04 11.17 C 14.05 10.33 14.84 9.24 15.33 8 "
            + "C 14.17 5.07 11.33 3 8 3 C 7.07 3 6.17 3.17 5.35 3.47 L 6.79 4.91 "
            + "C 7.16 4.75 7.57 4.67 8 4.67 Z M 1.33 2.85 L 2.85 4.37 L 3.16 4.67 "
            + "C 2.05 5.53 1.19 6.68 0.67 8 C 1.82 10.93 4.67 13 8 13 "
            + "C 9.03 13 10.02 12.8 10.92 12.44 L 11.2 12.72 L 13.15 14.67 L 14 13.82 L 2.18 2 "
            + "L 1.33 2.85 Z M 5.02 6.53 L 6.05 7.57 C 6.02 7.71 6 7.85 6 8 "
            + "C 6 9.1 6.9 10 8 10 C 8.15 10 8.29 9.98 8.43 9.95 L 9.47 10.98 "
            + "C 9.02 11.2 8.53 11.33 8 11.33 C 6.16 11.33 4.67 9.84 4.67 8 "
            + "C 4.67 7.47 4.8 6.98 5.02 6.53 Z M 7.89 6.01 L 9.99 8.11 L 10.01 8 "
            + "C 10.01 6.9 9.11 6.01 8.01 6.01 L 7.89 6.01 Z";

    private final AuthService authService;
    private final WorkspaceService workspaceService;
    private final Navigator navigator;
    private final I18nManager i18nManager;

    private final PasswordTextField passwordField = new PasswordTextField("", PASSWORD_BULLET);
    private final PasswordTextField confirmPasswordField = new PasswordTextField("", PASSWORD_BULLET);
    private final ToggleButton togglePasswordButton = new ToggleButton();
    private final SVGPath togglePasswordIcon = new SVGPath();

    private boolean registerMode;

    @FXML
    private Parent root;

    @FXML
    private StackPane cardBox;

    @FXML
    private Label subtitleLabel;

    @FXML
    private ToggleGroup modeToggleGroup;

    @FXML
    private ToggleButton signInToggle;

    @FXML
    private ToggleButton registerToggle;

    @FXML
    private HBox errorBanner;

    @FXML
    private Label errorMessageLabel;

    @FXML
    private TextField emailField;

    @FXML
    private VBox passwordGroup;

    @FXML
    private VBox registerFieldsBox;

    @FXML
    private VBox confirmPasswordGroup;

    @FXML
    private Button submitButton;

    @FXML
    private HBox loadingBox;

    @FXML
    private Label loadingLabel;

    @FXML
    private ResourceBundle resources;

    LoginController(AuthService authService, WorkspaceService workspaceService, Navigator navigator,
            I18nManager i18nManager) {
        this.authService = Objects.requireNonNull(authService, "Auth service must not be null");
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
        this.i18nManager = Objects.requireNonNull(i18nManager, "I18n manager must not be null");
    }

    @FXML
    private void initialize() {
        root.setFocusTraversable(false);
        errorBanner.managedProperty().bind(errorBanner.visibleProperty());
        loadingBox.managedProperty().bind(loadingBox.visibleProperty());

        configurePasswordFields();

        modeToggleGroup.selectedToggleProperty().addListener((_, oldToggle, newToggle) -> {
            if (newToggle == null) {
                if (oldToggle != null) {
                    oldToggle.setSelected(true);
                }
                return;
            }
            boolean targetRegister = registerToggle.equals(newToggle);
            if (targetRegister != registerMode) {
                updateMode(targetRegister);
            }
        });

        emailField.textProperty().addListener((_, oldText, newText) -> {
            if (!Objects.equals(oldText, newText)) {
                setFieldError(emailField, false);
            }
        });

        AnimationHelper.playEntrance(root, cardBox);
        Platform.runLater(emailField::requestFocus);
    }

    @FXML
    private void handleSubmit() {
        if (submitButton.isDisable()) {
            return;
        }
        clearErrorState();
        String email = Objects.requireNonNullElse(emailField.getText(), "");
        String password = Objects.requireNonNullElse(passwordField.getPassword(), "");
        String confirmPassword = Objects.requireNonNullElse(confirmPasswordField.getPassword(), "");

        if (registerMode && !password.equals(confirmPassword)) {
            setFieldError(confirmPasswordField, true);
            showErrorBanner(resources.getString("login.error.password_mismatch"));
            focusFieldAtEnd(confirmPasswordField);
            return;
        }

        setLoading(true);
        Task<Boolean> authTask = createAuthTask(email, password, registerMode);
        Thread worker = new Thread(authTask, "kranki-auth-worker");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Configures the password fields with circular masking bullets, visibility
     * toggle icon, and error reset listeners.
     */
    private void configurePasswordFields() {
        togglePasswordIcon.setFillRule(FillRule.EVEN_ODD);
        togglePasswordIcon.getStyleClass().add("eye-icon");
        togglePasswordIcon.setContent(EYE_OPEN_SVG);

        togglePasswordButton.setFocusTraversable(false);
        togglePasswordButton.getStyleClass().add("icon-toggle");
        togglePasswordButton.setGraphic(togglePasswordIcon);
        togglePasswordButton.setTooltip(new Tooltip(resources.getString("login.tooltip.toggle_password")));

        passwordField.setPromptText(resources.getString("login.prompt.password"));
        passwordField.setRight(togglePasswordButton);
        passwordField.revealPasswordProperty().bind(togglePasswordButton.selectedProperty());
        passwordField.passwordProperty().addListener((_, oldPassword, newPassword) -> {
            if (!Objects.equals(oldPassword, newPassword)) {
                setFieldError(passwordField, false);
            }
        });
        passwordGroup.getChildren().add(1, passwordField);

        confirmPasswordField.setPromptText(resources.getString("login.prompt.confirm_password"));
        confirmPasswordField.revealPasswordProperty().bind(togglePasswordButton.selectedProperty());
        confirmPasswordField.passwordProperty().addListener((_, oldPassword, newPassword) -> {
            if (!Objects.equals(oldPassword, newPassword)) {
                setFieldError(confirmPasswordField, false);
            }
        });
        confirmPasswordGroup.getChildren().add(1, confirmPasswordField);

        togglePasswordButton.selectedProperty().addListener((_, _, revealed) -> togglePasswordIcon
                .setContent(Boolean.TRUE.equals(revealed) ? EYE_SLASH_SVG : EYE_OPEN_SVG));
    }

    /**
     * Switches the form between sign-in and registration modes while preserving any
     * already typed email address.
     *
     * @param register {@code true} for registration mode, {@code false} for sign-in
     */
    private void updateMode(boolean register) {
        this.registerMode = register;
        subtitleLabel.setText(resources.getString(register ? "login.subtitle.register" : "login.subtitle.signin"));
        submitButton.setText(resources.getString(register ? "login.action.register" : "login.action.signin"));
        loadingLabel.setText(resources.getString(register ? "login.status.register" : "login.status.signin"));

        passwordField.clear();
        confirmPasswordField.clear();
        togglePasswordButton.setSelected(false);
        clearErrorState();
        AnimationHelper.setExpanded(registerFieldsBox, register);

        if (!register && confirmPasswordField.isFocused()) {
            Platform.runLater(passwordField::requestFocus);
        }

    }

    /**
     * Builds the background task executing authentication against
     * {@link AuthService} and dispatching UI feedback back to the JavaFX thread.
     *
     * @param email      user email address
     * @param password   raw password
     * @param isRegister {@code true} to register a new account, {@code false} to
     *                   sign in
     * @return configured authentication task returning {@code true} on success
     */
    private Task<Boolean> createAuthTask(String email, String password, boolean isRegister) {
        Task<Boolean> task = new Task<>() {
            @Override
            protected Boolean call() {
                try {
                    if (isRegister) {
                        authService.register(email, password);
                    } else {
                        authService.login(email, password);
                    }
                    return Boolean.TRUE;
                } catch (ValidationException | AuthException e) {
                    LOG.debug("Authentication rejected with error code {}", e.getErrorCode());
                    Platform.runLater(() -> handleInlineAuthError(e));
                    return Boolean.FALSE;
                }
            }
        };

        task.setOnSucceeded(_ -> {
            setLoading(false);
            if (Boolean.TRUE.equals(task.getValue())) {
                // REQ-20: apply the authenticated user's persisted language preference
                i18nManager.setLanguage(workspaceService.getPreferences().language());
                navigator.goTo(Screen.MAIN);
            }
        });

        task.setOnFailed(_ -> {
            setLoading(false);
            LOG.error("Unexpected error during authentication task", task.getException());
            DialogHelper.showUnexpectedError(root, resources);
        });

        return task;
    }

    /**
     * Displays a recoverable validation or authentication error inline, marks the
     * related input fields, and focuses the target field at the end of its text.
     *
     * @param exception domain or authentication failure carrying an
     *                  {@link ErrorCode}
     */
    private void handleInlineAuthError(KrankiException exception) {
        setLoading(false);
        TextField fieldToFocus = highlightFieldsForError(exception.getErrorCode());
        showErrorBanner(ErrorMessageResolver.resolve(exception, resources));
        if (fieldToFocus != null) {
            focusFieldAtEnd(fieldToFocus);
        }
    }

    /**
     * Applies error highlighting to the input controls associated with the given
     * error code and returns the primary field that should receive focus.
     *
     * @param errorCode typed failure reason
     * @return target {@link TextField} to focus, or {@code null} for non-field
     *         errors
     */
    private TextField highlightFieldsForError(ErrorCode errorCode) {
        return switch (errorCode) {
        case AUTH_EMAIL_EMPTY, AUTH_INVALID_EMAIL, AUTH_EMAIL_ALREADY_EXISTS -> {
            setFieldError(emailField, true);
            yield emailField;
        }
        case AUTH_PASSWORD_EMPTY, AUTH_WEAK_PASSWORD -> {
            setFieldError(passwordField, true);
            yield passwordField;
        }
        case AUTH_INVALID_CREDENTIALS -> {
            setFieldError(emailField, true);
            setFieldError(passwordField, true);
            yield passwordField;
        }
        default -> null;
        };
    }

    /**
     * Moves keyboard focus to {@code field} and places the caret at the end of its
     * current text.
     *
     * @param field target text input control
     */
    private void focusFieldAtEnd(TextField field) {
        Platform.runLater(() -> {
            field.requestFocus();
            field.end();
        });
    }

    /**
     * Shows the inline error banner with the specified localized message.
     *
     * @param message localized error message to display
     */
    private void showErrorBanner(String message) {
        errorMessageLabel.setText(message);
        AnimationHelper.showWithFade(errorBanner);
    }

    /**
     * Hides the inline error banner and removes error styling from all inputs.
     */
    private void clearErrorState() {
        errorBanner.setVisible(false);
        errorMessageLabel.setText("");
        setFieldError(emailField, false);
        setFieldError(passwordField, false);
        setFieldError(confirmPasswordField, false);
    }

    /**
     * Adds or removes the validation error CSS class on a form control without
     * introducing duplicate style entries.
     *
     * @param field target form control
     * @param error {@code true} to apply error styling, {@code false} to clear it
     */
    private void setFieldError(Control field, boolean error) {
        if (error) {
            if (!field.getStyleClass().contains(FIELD_ERROR_CLASS)) {
                field.getStyleClass().add(FIELD_ERROR_CLASS);
            }
        } else {
            field.getStyleClass().remove(FIELD_ERROR_CLASS);
        }
    }

    /**
     * Toggles interactive controls and the loading indicator during asynchronous
     * authentication.
     *
     * @param loading {@code true} while an authentication request is running
     */
    private void setLoading(boolean loading) {
        signInToggle.setDisable(loading);
        registerToggle.setDisable(loading);
        emailField.setDisable(loading);
        passwordField.setDisable(loading);
        confirmPasswordField.setDisable(loading);
        submitButton.setDisable(loading);
        loadingBox.setVisible(loading);
    }
}
