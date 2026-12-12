package it.unibg.kranki.ui.helper;

import java.io.File;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.KrankiException;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;
import javafx.stage.FileChooser;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Stateless utility providing themed, localized JavaFX dialogs for standard
 * user interactions (errors, alerts, confirmations, text prompts, date picking,
 * file selection, and application information).
 */
public final class DialogHelper {

    private static final Logger LOG = LogManager.getLogger(DialogHelper.class);

    private static final String NULL_OWNER_MSG = "Owner root must not be null";
    private static final String NULL_BUNDLE_MSG = "Resource bundle must not be null";
    private static final String NULL_TITLE_KEY_MSG = "Title key must not be null";
    private static final String NULL_MESSAGE_KEY_MSG = "Message key must not be null";
    private static final String NULL_PROMPT_KEY_MSG = "Prompt key must not be null";
    private static final String NULL_EXCEPTION_MSG = "Exception must not be null";

    private static final String ERROR_TITLE_KEY = "dialog.error.title";
    private static final String OK_BUTTON_KEY = "dialog.button.ok";
    private static final String CONFIRM_BUTTON_KEY = "dialog.button.confirm";
    private static final String CANCEL_BUTTON_KEY = "dialog.button.cancel";

    private static final String GITHUB_URL = "https://github.com/RichardBoy05/Kranki";
    private static final String SUPPORT_EMAIL = "kranki.support@gmail.com";

    private static final String TOAST_SUCCESS_ICON_PATH = "M8 1.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zm3.03 5.03-3.5 3.5a.75.75 0 0 1-1.06 0l-1.5-1.5a.75.75 0 1 1 1.06-1.06l.97.97 2.97-2.97a.75.75 0 1 1 1.06 1.06z";
    private static final Duration TOAST_FADE_IN_DURATION = Duration.millis(180);
    private static final Duration TOAST_HOLD_DURATION = Duration.millis(3200);
    private static final Duration TOAST_FADE_OUT_DURATION = Duration.millis(240);
    private static final double TOAST_BOTTOM_MARGIN = 36.0;

    private DialogHelper() {
        // utility class
    }

    /**
     * Displays a modal error dialog for the given {@link KrankiException},
     * resolving its message via {@link ErrorMessageResolver}.
     *
     * @param ownerRoot root node of the calling view
     * @param bundle    active resource bundle
     * @param exception domain or operational exception to present
     */
    public static void showError(Parent ownerRoot, ResourceBundle bundle, KrankiException exception) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(exception, NULL_EXCEPTION_MSG);

        showOkAlert(AlertType.ERROR, ownerRoot, bundle, resolveText(bundle, ERROR_TITLE_KEY),
                ErrorMessageResolver.resolve(exception, bundle));
    }

    /**
     * Displays a modal error dialog for a localized message key.
     *
     * @param ownerRoot  root node of the calling view
     * @param bundle     active resource bundle
     * @param messageKey i18n key of the error message
     * @param args       optional {@link MessageFormat} arguments
     */
    public static void showError(Parent ownerRoot, ResourceBundle bundle, String messageKey, Object... args) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(messageKey, NULL_MESSAGE_KEY_MSG);

        showOkAlert(AlertType.ERROR, ownerRoot, bundle, resolveText(bundle, ERROR_TITLE_KEY),
                resolveText(bundle, messageKey, args));
    }

    /**
     * Displays a modal error dialog with the localized fallback message for an
     * unexpected failure.
     *
     * @param ownerRoot root node of the calling view
     * @param bundle    active resource bundle
     */
    public static void showUnexpectedError(Parent ownerRoot, ResourceBundle bundle) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);

        showOkAlert(AlertType.ERROR, ownerRoot, bundle, resolveText(bundle, ERROR_TITLE_KEY),
                ErrorMessageResolver.resolveUnexpected(bundle));
    }

    /**
     * Displays a modal informational dialog.
     *
     * @param ownerRoot  root node of the calling view
     * @param bundle     active resource bundle
     * @param titleKey   i18n key of the dialog title
     * @param messageKey i18n key of the body text
     * @param args       optional {@link MessageFormat} arguments
     */
    public static void showInfo(Parent ownerRoot, ResourceBundle bundle, String titleKey, String messageKey,
            Object... args) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(titleKey, NULL_TITLE_KEY_MSG);
        Objects.requireNonNull(messageKey, NULL_MESSAGE_KEY_MSG);

        showOkAlert(AlertType.INFORMATION, ownerRoot, bundle, resolveText(bundle, titleKey),
                resolveText(bundle, messageKey, args));
    }

    /**
     * Displays a modal warning dialog.
     *
     * @param ownerRoot  root node of the calling view
     * @param bundle     active resource bundle
     * @param titleKey   i18n key of the dialog title
     * @param messageKey i18n key of the warning text
     * @param args       optional {@link MessageFormat} arguments
     */
    public static void showWarning(Parent ownerRoot, ResourceBundle bundle, String titleKey, String messageKey,
            Object... args) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(titleKey, NULL_TITLE_KEY_MSG);
        Objects.requireNonNull(messageKey, NULL_MESSAGE_KEY_MSG);

        showOkAlert(AlertType.WARNING, ownerRoot, bundle, resolveText(bundle, titleKey),
                resolveText(bundle, messageKey, args));
    }

    /**
     * Displays a transient, non-blocking toast notification anchored near the
     * bottom center of the enclosing window. Safe to invoke immediately before a
     * primary-stage screen transition because stylesheets and owner window are
     * captured before scheduling display on the JavaFX Application Thread.
     *
     * @param ownerRoot  root node currently attached to the target window
     * @param bundle     active resource bundle
     * @param messageKey i18n key of the toast message
     * @param args       optional {@link MessageFormat} arguments
     */
    public static void showToast(Parent ownerRoot, ResourceBundle bundle, String messageKey, Object... args) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(messageKey, NULL_MESSAGE_KEY_MSG);

        Scene ownerScene = ownerRoot.getScene();
        Window ownerWindow = resolveOwnerWindow(ownerRoot);
        if (ownerScene == null || ownerWindow == null) {
            LOG.warn("Skipping toast '{}' because owner root is not attached to a window", messageKey);
            return;
        }

        List<String> stylesheets = List.copyOf(ownerScene.getStylesheets());
        String message = resolveText(bundle, messageKey, args);
        Platform.runLater(() -> displayToastPopup(ownerWindow, stylesheets, message));
    }

    /**
     * Displays a modal confirmation dialog and returns whether the user confirmed.
     *
     * @param ownerRoot  root node of the calling view
     * @param bundle     active resource bundle
     * @param titleKey   i18n key of the dialog title
     * @param messageKey i18n key of the confirmation question
     * @param args       optional {@link MessageFormat} arguments
     * @return {@code true} if the user selected the confirm button, {@code false}
     *         otherwise
     */
    public static boolean confirm(Parent ownerRoot, ResourceBundle bundle, String titleKey, String messageKey,
            Object... args) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(titleKey, NULL_TITLE_KEY_MSG);
        Objects.requireNonNull(messageKey, NULL_MESSAGE_KEY_MSG);

        ButtonType confirmButton = new ButtonType(resolveText(bundle, CONFIRM_BUTTON_KEY), ButtonData.OK_DONE);
        ButtonType cancelButton = new ButtonType(resolveText(bundle, CANCEL_BUTTON_KEY), ButtonData.CANCEL_CLOSE);

        Alert alert = createAlert(AlertType.CONFIRMATION, ownerRoot, resolveText(bundle, titleKey),
                resolveText(bundle, messageKey, args));
        alert.getButtonTypes().setAll(confirmButton, cancelButton);
        return alert.showAndWait().filter(confirmButton::equals).isPresent();
    }

    /**
     * Displays a modal single-line text input dialog.
     *
     * @param ownerRoot    root node of the calling view
     * @param bundle       active resource bundle
     * @param titleKey     i18n key of the dialog title
     * @param promptKey    i18n key of the input prompt label
     * @param initialValue optional initial text inside the input field
     * @param promptArgs   optional {@link MessageFormat} arguments for the prompt
     * @return an {@link Optional} containing the entered text if confirmed, or
     *         empty if cancelled
     */
    public static Optional<String> promptText(Parent ownerRoot, ResourceBundle bundle, String titleKey,
            String promptKey, String initialValue, Object... promptArgs) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(titleKey, NULL_TITLE_KEY_MSG);
        Objects.requireNonNull(promptKey, NULL_PROMPT_KEY_MSG);

        Dialog<String> dialog = new Dialog<>();
        TextField inputField = new TextField(initialValue == null ? "" : initialValue);
        ButtonType okButton = configurePromptDialog(dialog, ownerRoot, bundle, titleKey, promptKey, inputField,
                promptArgs);
        dialog.setResultConverter(button -> okButton.equals(button) ? inputField.getText() : null);
        return dialog.showAndWait();
    }

    /**
     * Displays a modal dialog showing project context, authors, and copyable
     * repository and support contact references.
     *
     * @param ownerRoot root node of the calling view
     * @param bundle    active resource bundle
     */
    public static void showAbout(Parent ownerRoot, ResourceBundle bundle) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(resolveText(bundle, "dialog.about.title"));
        dialog.setHeaderText(null);

        Label titleLabel = new Label(resolveText(bundle, "app.title"));
        titleLabel.getStyleClass().add("dialog-about-title");

        Label contextLabel = new Label(resolveText(bundle, "dialog.about.context"));
        contextLabel.setWrapText(true);
        contextLabel.getStyleClass().add("dialog-about-subtitle");

        Label authorsLabel = new Label(resolveText(bundle, "dialog.about.authors"));
        authorsLabel.setWrapText(true);
        authorsLabel.getStyleClass().add("dialog-about-meta");

        Label feedbackLabel = new Label(" ");
        feedbackLabel.setVisible(false);
        feedbackLabel.getStyleClass().add("dialog-copy-feedback");

        VBox content = new VBox(10.0, titleLabel, contextLabel, authorsLabel, new Separator(),
                createCopyRow(bundle, "dialog.about.github", GITHUB_URL, feedbackLabel),
                createCopyRow(bundle, "dialog.about.email", SUPPORT_EMAIL, feedbackLabel), feedbackLabel);
        content.getStyleClass().add("dialog-about-box");

        DialogPane pane = dialog.getDialogPane();
        pane.setContent(content);
        pane.getButtonTypes().setAll(createOkButton(bundle));

        prepareDialog(dialog, ownerRoot);
        dialog.showAndWait();
    }

    /**
     * Displays a modal date-selection dialog.
     *
     * @param ownerRoot   root node of the calling view
     * @param bundle      active resource bundle
     * @param titleKey    i18n key of the dialog title
     * @param promptKey   i18n key of the prompt label
     * @param initialDate optional preselected date
     * @return an {@link Optional} containing the chosen date, or empty if cancelled
     */
    public static Optional<LocalDate> promptDate(Parent ownerRoot, ResourceBundle bundle, String titleKey,
            String promptKey, LocalDate initialDate) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(titleKey, NULL_TITLE_KEY_MSG);
        Objects.requireNonNull(promptKey, NULL_PROMPT_KEY_MSG);

        Dialog<LocalDate> dialog = new Dialog<>();
        DatePicker datePicker = new DatePicker(initialDate);
        datePicker.setEditable(false);
        datePicker.setMaxWidth(Double.MAX_VALUE);

        ButtonType okButton = configurePromptDialog(dialog, ownerRoot, bundle, titleKey, promptKey, datePicker);
        Node okNode = dialog.getDialogPane().lookupButton(okButton);
        if (okNode != null) {
            okNode.disableProperty().bind(datePicker.valueProperty().isNull());
        }
        dialog.setResultConverter(button -> okButton.equals(button) ? datePicker.getValue() : null);
        return dialog.showAndWait();
    }

    /**
     * Opens a native system file chooser to select an existing file to import.
     *
     * @param ownerRoot            root node of the calling view
     * @param bundle               active resource bundle
     * @param titleKey             i18n key of the file chooser title
     * @param filterDescriptionKey i18n key of the extension filter description
     * @param extensions           allowed file extensions (e.g. {@code "*.json"})
     * @return an {@link Optional} containing the chosen file path, or empty if
     *         cancelled
     */
    public static Optional<Path> chooseOpenFile(Parent ownerRoot, ResourceBundle bundle, String titleKey,
            String filterDescriptionKey, String... extensions) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(titleKey, NULL_TITLE_KEY_MSG);

        FileChooser chooser = createFileChooser(bundle, titleKey, filterDescriptionKey, extensions);
        File chosen = chooser.showOpenDialog(resolveOwnerWindow(ownerRoot));
        return Optional.ofNullable(chosen).map(File::toPath);
    }

    /**
     * Opens a native system file chooser to select a destination file for export.
     *
     * @param ownerRoot            root node of the calling view
     * @param bundle               active resource bundle
     * @param titleKey             i18n key of the file chooser title
     * @param initialFileName      suggested default file name
     * @param filterDescriptionKey i18n key of the extension filter description
     * @param extensions           allowed file extensions (e.g. {@code "*.json"})
     * @return an {@link Optional} containing the chosen destination path, or empty
     *         if cancelled
     */
    public static Optional<Path> chooseSaveFile(Parent ownerRoot, ResourceBundle bundle, String titleKey,
            String initialFileName, String filterDescriptionKey, String... extensions) {
        Objects.requireNonNull(ownerRoot, NULL_OWNER_MSG);
        Objects.requireNonNull(bundle, NULL_BUNDLE_MSG);
        Objects.requireNonNull(titleKey, NULL_TITLE_KEY_MSG);

        FileChooser chooser = createFileChooser(bundle, titleKey, filterDescriptionKey, extensions);
        if (initialFileName != null && !initialFileName.isBlank()) {
            chooser.setInitialFileName(initialFileName);
        }
        File chosen = chooser.showSaveDialog(resolveOwnerWindow(ownerRoot));
        return Optional.ofNullable(chosen).map(File::toPath);
    }

    /**
     * Populates a single-input modal prompt dialog with localized title, prompt
     * label, OK/Cancel buttons, active stylesheets, and initial focus.
     *
     * @param dialog       target dialog instance
     * @param ownerRoot    root node of the calling view
     * @param bundle       active resource bundle
     * @param titleKey     i18n key of the dialog title
     * @param promptKey    i18n key of the prompt label
     * @param inputControl primary input control displayed below the prompt
     * @param promptArgs   optional {@link MessageFormat} arguments for the prompt
     * @return configured confirmation {@link ButtonType}
     */
    private static ButtonType configurePromptDialog(Dialog<?> dialog, Parent ownerRoot, ResourceBundle bundle,
            String titleKey, String promptKey, Control inputControl, Object... promptArgs) {
        dialog.setTitle(resolveText(bundle, titleKey));
        dialog.setHeaderText(null);

        Label promptLabel = new Label(resolveText(bundle, promptKey, promptArgs));
        promptLabel.setWrapText(true);
        promptLabel.getStyleClass().add("dialog-prompt-label");

        VBox content = new VBox(10, promptLabel, inputControl);
        content.getStyleClass().add("dialog-prompt-box");

        DialogPane pane = dialog.getDialogPane();
        pane.setContent(content);

        ButtonType okButton = createOkButton(bundle);
        ButtonType cancelButton = new ButtonType(resolveText(bundle, CANCEL_BUTTON_KEY), ButtonData.CANCEL_CLOSE);
        pane.getButtonTypes().setAll(okButton, cancelButton);

        prepareDialog(dialog, ownerRoot);
        Platform.runLater(inputControl::requestFocus);
        return okButton;
    }

    /**
     * Shows and auto-dismisses the toast popup over {@code ownerWindow}.
     *
     * @param ownerWindow active host window
     * @param stylesheets stylesheet URLs inherited from the calling scene
     * @param message     localized toast text
     */
    private static void displayToastPopup(Window ownerWindow, List<String> stylesheets, String message) {
        if (!ownerWindow.isShowing()) {
            return;
        }

        SVGPath checkIcon = new SVGPath();
        checkIcon.setContent(TOAST_SUCCESS_ICON_PATH);
        checkIcon.setFillRule(FillRule.EVEN_ODD);
        checkIcon.getStyleClass().add("toast-icon");

        Label messageLabel = new Label(message);
        messageLabel.getStyleClass().add("toast-message");

        HBox toastBox = new HBox(10.0, checkIcon, messageLabel);
        toastBox.setAlignment(Pos.CENTER_LEFT);
        toastBox.setCursor(Cursor.HAND);
        toastBox.getStyleClass().addAll("card-surface", "toast-banner");
        toastBox.setOpacity(0.0);

        Popup popup = new Popup();
        popup.setAutoFix(true);
        popup.setAutoHide(false);
        popup.getScene().getStylesheets().setAll(stylesheets);
        popup.getContent().add(toastBox);
        popup.show(ownerWindow);

        double x = ownerWindow.getX() + (ownerWindow.getWidth() - popup.getWidth()) / 2.0;
        double y = ownerWindow.getY() + ownerWindow.getHeight() - popup.getHeight() - TOAST_BOTTOM_MARGIN;
        popup.setX(x);
        popup.setY(y);

        FadeTransition fadeIn = new FadeTransition(TOAST_FADE_IN_DURATION, toastBox);
        fadeIn.setFromValue(0.0);
        fadeIn.setToValue(1.0);

        PauseTransition hold = new PauseTransition(TOAST_HOLD_DURATION);

        FadeTransition fadeOut = new FadeTransition(TOAST_FADE_OUT_DURATION, toastBox);
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);

        SequentialTransition sequence = new SequentialTransition(fadeIn, hold, fadeOut);
        sequence.setOnFinished(_ -> popup.hide());
        toastBox.setOnMouseClicked(_ -> {
            sequence.stop();
            popup.hide();
        });
        sequence.play();
    }

    /**
     * Creates a labeled copyable row with a button that copies {@code value} to the
     * system clipboard and shows confirmation on {@code feedbackLabel}.
     *
     * @param bundle        active resource bundle
     * @param labelKey      i18n key for the row heading
     * @param value         literal string value to display and copy
     * @param feedbackLabel label updated upon copy
     * @return configured container for the row
     */
    private static VBox createCopyRow(ResourceBundle bundle, String labelKey, String value, Label feedbackLabel) {
        Label fieldLabel = new Label(resolveText(bundle, labelKey));
        fieldLabel.getStyleClass().add("field-label");

        Label valueLabel = new Label(value);
        valueLabel.setMaxWidth(Double.MAX_VALUE);
        valueLabel.setTextOverrun(OverrunStyle.ELLIPSIS);
        valueLabel.getStyleClass().add("dialog-copy-value");
        HBox.setHgrow(valueLabel, Priority.ALWAYS);

        Button copyButton = new Button(resolveText(bundle, "dialog.about.copy"));
        copyButton.setMnemonicParsing(false);
        copyButton.setMinWidth(Region.USE_PREF_SIZE);
        copyButton.getStyleClass().add("button-outlined");
        copyButton.setOnAction(_ -> {
            ClipboardContent clipboardContent = new ClipboardContent();
            clipboardContent.putString(value);
            Clipboard.getSystemClipboard().setContent(clipboardContent);
            feedbackLabel.setVisible(false);
            feedbackLabel.setText(resolveText(bundle, "dialog.about.copied"));
            AnimationHelper.showWithFade(feedbackLabel);
        });

        HBox row = new HBox(10.0, valueLabel, copyButton);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("dialog-copy-row");
        return new VBox(4.0, fieldLabel, row);
    }

    /**
     * Configures a {@link FileChooser} with a localized title and optional
     * extension filter.
     *
     * @param bundle               active resource bundle
     * @param titleKey             i18n key of the dialog title
     * @param filterDescriptionKey optional i18n key of the extension filter label
     * @param extensions           optional extension patterns
     * @return configured file chooser
     */
    private static FileChooser createFileChooser(ResourceBundle bundle, String titleKey, String filterDescriptionKey,
            String... extensions) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(resolveText(bundle, titleKey));
        if (filterDescriptionKey != null && extensions != null && extensions.length > 0) {
            chooser.getExtensionFilters()
                    .add(new FileChooser.ExtensionFilter(resolveText(bundle, filterDescriptionKey), extensions));
        }
        return chooser;
    }

    /**
     * Creates and displays a modal alert with a single localized OK button.
     *
     * @param alertType alert severity/type
     * @param ownerRoot root node of the calling view
     * @param bundle    active resource bundle
     * @param title     localized window title
     * @param content   localized message body
     */
    private static void showOkAlert(AlertType alertType, Parent ownerRoot, ResourceBundle bundle, String title,
            String content) {
        Alert alert = createAlert(alertType, ownerRoot, title, content);
        alert.getButtonTypes().setAll(createOkButton(bundle));
        alert.showAndWait();
    }

    /**
     * Builds a configured {@link Alert} instance with theme styling and owner
     * attachment.
     *
     * @param alertType alert severity/type
     * @param ownerRoot root node of the calling view
     * @param title     localized window title
     * @param content   localized message body
     * @return configured alert ready for button setup and display
     */
    private static Alert createAlert(AlertType alertType, Parent ownerRoot, String title, String content) {
        Alert alert = new Alert(alertType);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        prepareDialog(alert, ownerRoot);
        return alert;
    }

    /**
     * Creates a localized confirmation {@link ButtonType} mapped to
     * {@link ButtonData#OK_DONE}.
     *
     * @param bundle active resource bundle
     * @return localized OK button type
     */
    private static ButtonType createOkButton(ResourceBundle bundle) {
        return new ButtonType(resolveText(bundle, OK_BUTTON_KEY), ButtonData.OK_DONE);
    }

    /**
     * Attaches the owner window, inherits active scene stylesheets, and prevents
     * multi-line text truncation inside the dialog pane.
     *
     * @param dialog    dialog to configure
     * @param ownerRoot root node of the calling view
     */
    private static void prepareDialog(Dialog<?> dialog, Parent ownerRoot) {
        dialog.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        Scene ownerScene = ownerRoot.getScene();
        if (ownerScene == null) {
            return;
        }
        Window ownerWindow = resolveOwnerWindow(ownerRoot);
        if (ownerWindow != null) {
            dialog.initOwner(ownerWindow);
        }
        dialog.getDialogPane().getStylesheets().setAll(ownerScene.getStylesheets());
    }

    /**
     * Resolves the enclosing window for the given root node, or {@code null} if
     * detached.
     *
     * @param ownerRoot root node of the calling view
     * @return enclosing {@link Window} or {@code null}
     */
    private static Window resolveOwnerWindow(Parent ownerRoot) {
        Scene ownerScene = ownerRoot.getScene();
        return ownerScene == null ? null : ownerScene.getWindow();
    }

    /**
     * Resolves and optionally formats a localized string from the resource bundle.
     *
     * @param bundle active resource bundle
     * @param key    lookup key
     * @param args   optional {@link MessageFormat} arguments
     * @return formatted localized string, or {@code key} when missing
     */
    private static String resolveText(ResourceBundle bundle, String key, Object... args) {
        if (!bundle.containsKey(key)) {
            LOG.warn("Missing i18n dialog key '{}' for locale {}", key, bundle.getLocale());
            return key;
        }
        String pattern = bundle.getString(key);
        if (args == null || args.length == 0) {
            return pattern;
        }
        return MessageFormat.format(pattern, args);
    }
}
