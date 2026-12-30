package it.unibg.kranki.ui.helper;

import java.util.Map;
import java.util.Objects;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;

/**
 * Stateless registry centralizing fixed application keyboard shortcuts and
 * attaching scoped {@link KeyEvent#KEY_PRESSED} filters to view roots.
 *
 * <p>
 * Requirements: REQ-23.
 * </p>
 */
public final class ShortcutRegistry {

    /** Closes the active modal window or cancels the current operation. */
    public static final KeyCombination MODAL_CLOSE = new KeyCodeCombination(KeyCode.ESCAPE);

    /** Saves or submits the active editor form. */
    public static final KeyCombination EDITOR_SAVE = new KeyCodeCombination(KeyCode.ENTER,
            KeyCombination.SHORTCUT_DOWN);

    /** Toggles between edit and preview modes in the card editor. */
    public static final KeyCombination EDITOR_TOGGLE_PREVIEW = new KeyCodeCombination(KeyCode.P,
            KeyCombination.SHORTCUT_DOWN);

    /** Applies bold Markdown formatting to the active editor field. */
    public static final KeyCombination FORMAT_BOLD = new KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN);

    /** Applies italic Markdown formatting to the active editor field. */
    public static final KeyCombination FORMAT_ITALIC = new KeyCodeCombination(KeyCode.I, KeyCombination.SHORTCUT_DOWN);

    /** Applies inline code Markdown formatting to the active editor field. */
    public static final KeyCombination FORMAT_CODE = new KeyCodeCombination(KeyCode.E, KeyCombination.SHORTCUT_DOWN);

    /** Applies strikethrough Markdown formatting to the active editor field. */
    public static final KeyCombination FORMAT_STRIKETHROUGH = new KeyCodeCombination(KeyCode.X,
            KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);

    /** Applies fenced code block Markdown formatting to the active editor field. */
    public static final KeyCombination FORMAT_CODE_BLOCK = new KeyCodeCombination(KeyCode.E,
            KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);

    /** Applies inline LaTeX math formatting to the active editor field. */
    public static final KeyCombination FORMAT_MATH_INLINE = new KeyCodeCombination(KeyCode.L,
            KeyCombination.SHORTCUT_DOWN);

    /** Applies display LaTeX math formatting to the active editor field. */
    public static final KeyCombination FORMAT_MATH_BLOCK = new KeyCodeCombination(KeyCode.L,
            KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);

    /** Opens the dialog to create a new deck from the main workspace. */
    public static final KeyCombination MAIN_NEW_DECK = new KeyCodeCombination(KeyCode.N, KeyCombination.SHORTCUT_DOWN);

    /** Opens the file chooser to import a deck into the main workspace. */
    public static final KeyCombination MAIN_IMPORT_DECK = new KeyCodeCombination(KeyCode.I,
            KeyCombination.SHORTCUT_DOWN);

    /** Opens the global flashcard browser from the main workspace. */
    public static final KeyCombination MAIN_OPEN_BROWSER = new KeyCodeCombination(KeyCode.B,
            KeyCombination.SHORTCUT_DOWN);

    /** Opens the global statistics dashboard from the main workspace. */
    public static final KeyCombination MAIN_OPEN_STATS = new KeyCodeCombination(KeyCode.G,
            KeyCombination.SHORTCUT_DOWN);

    /** Triggers remote synchronization from the main workspace. */
    public static final KeyCombination MAIN_SYNC = new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN);

    /** Opens global preferences from the main workspace. */
    public static final KeyCombination MAIN_SETTINGS = new KeyCodeCombination(KeyCode.COMMA,
            KeyCombination.SHORTCUT_DOWN);

    /** Exits the active study session back to the main workspace. */
    public static final KeyCombination STUDY_EXIT = new KeyCodeCombination(KeyCode.ESCAPE);

    /** Reveals the flashcard answer during a study session. */
    public static final KeyCombination STUDY_SHOW_ANSWER = new KeyCodeCombination(KeyCode.SPACE);

    /** Alternative key combination to reveal the flashcard answer. */
    public static final KeyCombination STUDY_SHOW_ANSWER_ALT = new KeyCodeCombination(KeyCode.ENTER);

    /** Rates the current flashcard as Again (1). */
    public static final KeyCombination STUDY_RATE_AGAIN = new KeyCodeCombination(KeyCode.DIGIT1);

    /** Rates the current flashcard as Hard (2). */
    public static final KeyCombination STUDY_RATE_HARD = new KeyCodeCombination(KeyCode.DIGIT2);

    /** Rates the current flashcard as Good (3). */
    public static final KeyCombination STUDY_RATE_GOOD = new KeyCodeCombination(KeyCode.DIGIT3);

    /** Rates the current flashcard as Easy (4). */
    public static final KeyCombination STUDY_RATE_EASY = new KeyCodeCombination(KeyCode.DIGIT4);

    /** Opens the card editor for the current flashcard during study. */
    public static final KeyCombination STUDY_EDIT = new KeyCodeCombination(KeyCode.E);

    /** Skips the current flashcard to the end of the active session queue. */
    public static final KeyCombination STUDY_SKIP = new KeyCodeCombination(KeyCode.S);

    /** Opens the quick flag selector during a study session. */
    public static final KeyCombination STUDY_FLAG = new KeyCodeCombination(KeyCode.F);

    /** Pauses or resumes the active study session. */
    public static final KeyCombination STUDY_PAUSE = new KeyCodeCombination(KeyCode.P);

    /** Buries the current flashcard for the rest of the logical day. */
    public static final KeyCombination STUDY_BURY = new KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN);

    /** Suspends the current flashcard until manually reactivated. */
    public static final KeyCombination STUDY_SUSPEND = new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN);

    /** Opens the dialog to manually override the current flashcard's due date. */
    public static final KeyCombination STUDY_SET_DUE_DATE = new KeyCodeCombination(KeyCode.D,
            KeyCombination.SHORTCUT_DOWN);

    /** Resets learning progress for the current flashcard. */
    public static final KeyCombination STUDY_RESET = new KeyCodeCombination(KeyCode.R, KeyCombination.SHORTCUT_DOWN);

    /**
     * Exits the card browser back to the main workspace (or clears search first).
     */
    public static final KeyCombination BROWSER_EXIT = new KeyCodeCombination(KeyCode.ESCAPE);

    /** Focuses and selects text in the browser search field. */
    public static final KeyCombination BROWSER_SEARCH = new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN);

    /** Opens the card editor for the single selected flashcard in the browser. */
    public static final KeyCombination BROWSER_EDIT = new KeyCodeCombination(KeyCode.E);

    /** Deletes the selected flashcards in the browser. */
    public static final KeyCombination BROWSER_DELETE = new KeyCodeCombination(KeyCode.DELETE);

    /** Alternative delete shortcut (Backspace, useful on macOS keyboards). */
    public static final KeyCombination BROWSER_DELETE_ALT = new KeyCodeCombination(KeyCode.BACK_SPACE);

    /** Opens the flag selector menu for the selected flashcards in the browser. */
    public static final KeyCombination BROWSER_FLAG = new KeyCodeCombination(KeyCode.F);

    /**
     * Buries the selected flashcards in the browser for the current logical day.
     */
    public static final KeyCombination BROWSER_BURY = new KeyCodeCombination(KeyCode.B, KeyCombination.SHORTCUT_DOWN);

    /**
     * Suspends the selected flashcards in the browser until manually reactivated.
     */
    public static final KeyCombination BROWSER_SUSPEND = new KeyCodeCombination(KeyCode.S,
            KeyCombination.SHORTCUT_DOWN);

    /** Reactivates selected suspended or buried flashcards in the browser. */
    public static final KeyCombination BROWSER_ACTIVATE = new KeyCodeCombination(KeyCode.A,
            KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);

    /**
     * Opens the due-date override dialog for the selected flashcards in the
     * browser.
     */
    public static final KeyCombination BROWSER_SET_DUE_DATE = new KeyCodeCombination(KeyCode.D,
            KeyCombination.SHORTCUT_DOWN);

    /** Resets learning progress for the selected flashcards in the browser. */
    public static final KeyCombination BROWSER_RESET = new KeyCodeCombination(KeyCode.R, KeyCombination.SHORTCUT_DOWN);

    /** Exits the statistics dashboard back to the main workspace. */
    public static final KeyCombination STATS_EXIT = new KeyCodeCombination(KeyCode.ESCAPE);

    private ShortcutRegistry() {
        // utility class
    }

    /**
     * Registers shortcuts on {@code root} that remain active regardless of which
     * child control currently holds focus.
     *
     * @param root         root node of the view or modal
     * @param alwaysActive map of key combinations to actions
     */
    public static void register(Parent root, Map<KeyCombination, Runnable> alwaysActive) {
        register(root, alwaysActive, Map.of());
    }

    /**
     * Registers both globally active shortcuts and shortcuts suppressed while focus
     * is inside a {@link TextInputControl}.
     *
     * @param root             root node of the view or modal
     * @param alwaysActive     shortcuts evaluated regardless of focus owner
     * @param outsideTextInput shortcuts evaluated only when no text input has focus
     */
    public static void register(Parent root, Map<KeyCombination, Runnable> alwaysActive,
            Map<KeyCombination, Runnable> outsideTextInput) {
        Objects.requireNonNull(root, "Root node must not be null");
        Objects.requireNonNull(alwaysActive, "Always-active shortcuts map must not be null");
        Objects.requireNonNull(outsideTextInput, "Outside-text-input shortcuts map must not be null");

        Map<KeyCombination, Runnable> alwaysMap = Map.copyOf(alwaysActive);
        Map<KeyCombination, Runnable> outsideMap = Map.copyOf(outsideTextInput);
        root.addEventFilter(KeyEvent.KEY_PRESSED, event -> handleKeyPressed(event, root, alwaysMap, outsideMap));
    }

    /**
     * Formats a localized tooltip or label appending the platform-native shortcut
     * representation.
     *
     * @param baseText base descriptive text
     * @param shortcut shortcut combination to display
     * @return formatted label such as {@code "Bold (Ctrl+B)"}
     */
    public static String withShortcut(String baseText, KeyCombination shortcut) {
        Objects.requireNonNull(baseText, "Base text must not be null");
        Objects.requireNonNull(shortcut, "Shortcut must not be null");
        if (baseText.isBlank()) {
            throw new IllegalArgumentException("Base text must not be blank");
        }
        return baseText + " (" + shortcut.getDisplayText() + ")";
    }

    /**
     * Dispatches a key-pressed event to the matching shortcut map and consumes it
     * when handled.
     *
     * @param event      key event intercepted on the root filter
     * @param root       root node owning the filter
     * @param alwaysMap  always-active shortcut mappings
     * @param outsideMap shortcut mappings suppressed inside text input controls
     */
    private static void handleKeyPressed(KeyEvent event, Parent root, Map<KeyCombination, Runnable> alwaysMap,
            Map<KeyCombination, Runnable> outsideMap) {
        if (triggerMatchingShortcut(event, alwaysMap)) {
            return;
        }
        if (outsideMap.isEmpty() || isTextInputFocused(root, event)) {
            return;
        }
        triggerMatchingShortcut(event, outsideMap);
    }

    /**
     * Finds and executes the first shortcut matching {@code event} inside the given
     * map.
     *
     * @param event     key event to match
     * @param shortcuts shortcut mappings to inspect
     * @return {@code true} if a shortcut matched and ran, {@code false} otherwise
     */
    private static boolean triggerMatchingShortcut(KeyEvent event, Map<KeyCombination, Runnable> shortcuts) {
        for (var entry : shortcuts.entrySet()) {
            if (entry.getKey().match(event)) {
                entry.getValue().run();
                event.consume();
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether the event target or current scene focus owner is a text input
     * control.
     *
     * @param root  root node used to resolve the enclosing scene
     * @param event key event being evaluated
     * @return {@code true} if keyboard input is currently directed to a text field
     *         or text area
     */
    private static boolean isTextInputFocused(Parent root, KeyEvent event) {
        if (event.getTarget() instanceof TextInputControl) {
            return true;
        }
        Scene scene = root.getScene();
        return scene != null && scene.getFocusOwner() instanceof TextInputControl;
    }
}
