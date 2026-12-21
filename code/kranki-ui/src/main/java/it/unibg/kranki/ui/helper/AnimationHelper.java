package it.unibg.kranki.ui.helper;

import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Stateless utility providing reusable JavaFX transitions for view entrances,
 * fade-in reveals, and smooth accordion expand/collapse animations.
 */
public final class AnimationHelper {

    private static final String ENTRANCE_PLAYED_KEY = "kranki.animation.entrancePlayed";
    private static final String HIDING_KEY = "kranki.animation.hiding";

    private static final double ENTRANCE_OFFSET_Y = 14.0;
    private static final Duration ENTRANCE_SETTLE_DELAY = Duration.millis(60);
    private static final Duration ENTRANCE_DURATION = Duration.millis(320);
    private static final Duration FADE_REVEAL_DURATION = Duration.millis(200);
    private static final Duration EXPAND_DURATION = Duration.millis(220);

    private static final Map<Region, Timeline> ACTIVE_TIMELINES = new WeakHashMap<>();
    private static final Map<Node, Animation> ACTIVE_FEEDBACK = new WeakHashMap<>();
    private static final Map<Node, Animation> ACTIVE_FADES = new WeakHashMap<>();
    private static final Map<Node, PauseTransition> ACTIVE_DELAYS = new WeakHashMap<>();

    private AnimationHelper() {
        // utility class
    }

    /**
     * Plays a subtle entrance fade-and-slide animation on {@code target} as soon as
     * the window hosting {@code triggerRoot} becomes visible.
     *
     * @param triggerRoot root node whose scene/window visibility triggers the
     *                    animation
     * @param target      node to animate into view
     */
    public static void playEntrance(Node triggerRoot, Node target) {
        Objects.requireNonNull(triggerRoot, "Trigger root must not be null");
        Objects.requireNonNull(target, "Target node must not be null");

        target.setOpacity(0.0);
        target.setTranslateY(ENTRANCE_OFFSET_Y);

        if (isWindowShowing(triggerRoot)) {
            triggerEntranceOnce(triggerRoot, target);
            return;
        }

        triggerRoot.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty)
                .addListener((_, _, showing) -> {
                    if (Boolean.TRUE.equals(showing)) {
                        triggerEntranceOnce(triggerRoot, target);
                    }
                });
    }

    /**
     * Reveals a node with a short fade-in transition when it is hidden or mid-hide.
     * Leaves {@code managedProperty} untouched so callers may bind it.
     *
     * @param node target node to reveal
     */
    public static void showWithFade(Node node) {
        Objects.requireNonNull(node, "Node must not be null");

        boolean wasVisible = node.isVisible();
        boolean wasHiding = Boolean.TRUE.equals(node.getProperties().remove(HIDING_KEY));
        if (wasVisible && !wasHiding) {
            return;
        }
        cancelActiveFade(node);
        double startOpacity = (wasVisible && wasHiding) ? node.getOpacity() : 0.0;
        node.setOpacity(startOpacity);
        node.setVisible(true);

        FadeTransition fade = new FadeTransition(FADE_REVEAL_DURATION, node);
        fade.setFromValue(startOpacity);
        fade.setToValue(1.0);
        fade.setInterpolator(Interpolator.EASE_BOTH);
        playTrackedFade(node, fade);
    }

    /**
     * Hides a visible node with a fade-out transition, setting
     * {@code visible=false} once complete. Leaves {@code managedProperty}
     * untouched.
     *
     * @param node target node to hide
     */
    public static void hideWithFade(Node node) {
        Objects.requireNonNull(node, "Node must not be null");

        if (!node.isVisible()) {
            node.getProperties().remove(HIDING_KEY);
            cancelActiveFade(node);
            return;
        }
        if (Boolean.TRUE.equals(node.getProperties().get(HIDING_KEY))) {
            return;
        }
        cancelActiveFade(node);
        node.getProperties().put(HIDING_KEY, Boolean.TRUE);

        FadeTransition fade = new FadeTransition(FADE_REVEAL_DURATION, node);
        fade.setFromValue(node.getOpacity());
        fade.setToValue(0.0);
        fade.setInterpolator(Interpolator.EASE_BOTH);
        fade.setOnFinished(_ -> {
            node.getProperties().remove(HIDING_KEY);
            node.setVisible(false);
            node.setOpacity(1.0);
            ACTIVE_FADES.remove(node, fade);
        });
        ACTIVE_FADES.put(node, fade);
        fade.play();
    }

    /**
     * Immediately hides {@code node}, waits a brief settle frame window so the
     * previous visual clears cleanly, applies {@code applyChange}, and fades the
     * updated node back in.
     *
     * @param node        target node to replace
     * @param applyChange callback applying the updated styles or content
     */
    public static void restartWithFade(Node node, Runnable applyChange) {
        Objects.requireNonNull(node, "Node must not be null");
        Objects.requireNonNull(applyChange, "Apply change callback must not be null");

        node.getProperties().remove(HIDING_KEY);
        cancelActiveFade(node);
        node.setVisible(false);
        node.setOpacity(0.0);

        PauseTransition settleDelay = new PauseTransition(ENTRANCE_SETTLE_DELAY);
        settleDelay.setOnFinished(_ -> {
            applyChange.run();
            node.setOpacity(0.0);
            node.setVisible(true);

            FadeTransition fadeIn = new FadeTransition(FADE_REVEAL_DURATION, node);
            fadeIn.setFromValue(0.0);
            fadeIn.setToValue(1.0);
            fadeIn.setInterpolator(Interpolator.EASE_BOTH);
            playTrackedFade(node, fadeIn);
        });
        ACTIVE_FADES.put(node, settleDelay);
        settleDelay.play();
    }

    /**
     * Smoothly expands or collapses a collapsible region by animating its height
     * and opacity while clipping overflow during the transition.
     *
     * @param container collapsible region (must not have a bound
     *                  {@code managedProperty})
     * @param expand    {@code true} to expand, {@code false} to collapse
     */
    public static void setExpanded(Region container, boolean expand) {
        Objects.requireNonNull(container, "Container region must not be null");

        Timeline active = ACTIVE_TIMELINES.remove(container);
        if (active != null) {
            active.stop();
        }
        if (!expand && !container.isVisible()) {
            container.setManaged(false);
            container.setClip(null);
            return;
        }

        boolean wasVisible = container.isVisible();
        double startHeight = wasVisible ? container.getHeight() : 0.0;
        double startOpacity = wasVisible ? container.getOpacity() : 0.0;
        double targetHeight = expand ? measureNaturalHeight(container) : 0.0;
        double targetOpacity = expand ? 1.0 : 0.0;

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(container.widthProperty());
        clip.heightProperty().bind(container.heightProperty());

        container.setVisible(true);
        container.setManaged(true);
        container.setMinHeight(0.0);
        container.setPrefHeight(startHeight);
        container.setMaxHeight(startHeight);
        container.setOpacity(startOpacity);
        container.setClip(clip);

        Timeline timeline = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(container.prefHeightProperty(), startHeight),
                        new KeyValue(container.maxHeightProperty(), startHeight),
                        new KeyValue(container.opacityProperty(), startOpacity)),
                new KeyFrame(EXPAND_DURATION,
                        new KeyValue(container.prefHeightProperty(), targetHeight, Interpolator.EASE_BOTH),
                        new KeyValue(container.maxHeightProperty(), targetHeight, Interpolator.EASE_BOTH),
                        new KeyValue(container.opacityProperty(), targetOpacity, Interpolator.EASE_BOTH)));
        timeline.setOnFinished(_ -> finishExpansion(container, expand));
        ACTIVE_TIMELINES.put(container, timeline);
        timeline.play();
    }

    /**
     * Attaches a subtle idle-safe flame flicker animation triggered only while
     * {@code hoverTarget} is hovered, resetting transforms cleanly on exit.
     *
     * @param hoverTarget node receiving mouse hover events
     * @param outerFlame  outer flame vector node
     * @param innerFlame  inner core flame vector node
     */
    public static void attachFlameHover(Node hoverTarget, Node outerFlame, Node innerFlame) {
        Objects.requireNonNull(hoverTarget, "Hover target must not be null");
        Objects.requireNonNull(outerFlame, "Outer flame node must not be null");
        Objects.requireNonNull(innerFlame, "Inner flame node must not be null");

        Timeline flicker = new Timeline(new KeyFrame(Duration.ZERO, new KeyValue(outerFlame.scaleXProperty(), 1.0),
                new KeyValue(outerFlame.scaleYProperty(), 1.0), new KeyValue(outerFlame.translateYProperty(), 0.0),
                new KeyValue(innerFlame.scaleXProperty(), 1.0), new KeyValue(innerFlame.scaleYProperty(), 1.0),
                new KeyValue(innerFlame.translateYProperty(), 0.0)),
                new KeyFrame(Duration.millis(150),
                        new KeyValue(outerFlame.scaleXProperty(), 0.96, Interpolator.EASE_BOTH),
                        new KeyValue(outerFlame.scaleYProperty(), 1.08, Interpolator.EASE_BOTH),
                        new KeyValue(outerFlame.translateYProperty(), -1.2, Interpolator.EASE_BOTH),
                        new KeyValue(innerFlame.scaleXProperty(), 1.05, Interpolator.EASE_BOTH),
                        new KeyValue(innerFlame.scaleYProperty(), 1.12, Interpolator.EASE_BOTH),
                        new KeyValue(innerFlame.translateYProperty(), -0.6, Interpolator.EASE_BOTH)),
                new KeyFrame(Duration.millis(300),
                        new KeyValue(outerFlame.scaleXProperty(), 1.03, Interpolator.EASE_BOTH),
                        new KeyValue(outerFlame.scaleYProperty(), 0.97, Interpolator.EASE_BOTH),
                        new KeyValue(outerFlame.translateYProperty(), 0.3, Interpolator.EASE_BOTH),
                        new KeyValue(innerFlame.scaleXProperty(), 0.94, Interpolator.EASE_BOTH),
                        new KeyValue(innerFlame.scaleYProperty(), 1.04, Interpolator.EASE_BOTH),
                        new KeyValue(innerFlame.translateYProperty(), -1.0, Interpolator.EASE_BOTH)));
        flicker.setAutoReverse(true);
        flicker.setCycleCount(Animation.INDEFINITE);

        hoverTarget.hoverProperty().addListener((_, _, hovering) -> {
            if (Boolean.TRUE.equals(hovering)) {
                flicker.playFromStart();
            } else {
                flicker.stop();
                resetFlameNode(outerFlame);
                resetFlameNode(innerFlame);
            }
        });
    }

    /**
     * Reveals a temporary feedback state on {@code target} with a fade-in, holds it
     * for {@code holdDuration}, and then cross-fades smoothly back to the resting
     * state. Any previous temporary feedback animation on {@code target} is
     * cancelled automatically.
     *
     * @param target              node displaying the temporary feedback
     * @param holdDuration        time to keep the temporary state visible before
     *                            restoring
     * @param applyTemporaryState callback applying the temporary text and styles
     * @param applyRestState      callback restoring the resting text and styles
     */
    public static void showTemporaryFeedback(Node target, Duration holdDuration, Runnable applyTemporaryState,
            Runnable applyRestState) {
        Objects.requireNonNull(target, "Target node must not be null");
        Objects.requireNonNull(holdDuration, "Hold duration must not be null");
        Objects.requireNonNull(applyTemporaryState, "Temporary state action must not be null");
        Objects.requireNonNull(applyRestState, "Rest state action must not be null");

        cancelTemporaryFeedback(target);
        applyTemporaryState.run();
        target.setVisible(true);

        FadeTransition fadeIn = new FadeTransition(FADE_REVEAL_DURATION, target);
        fadeIn.setFromValue(0.0);
        fadeIn.setToValue(1.0);

        PauseTransition hold = new PauseTransition(holdDuration);

        FadeTransition fadeOut = new FadeTransition(FADE_REVEAL_DURATION, target);
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);
        fadeOut.setOnFinished(_ -> applyRestState.run());

        FadeTransition fadeBackIn = new FadeTransition(FADE_REVEAL_DURATION, target);
        fadeBackIn.setFromValue(0.0);
        fadeBackIn.setToValue(1.0);

        SequentialTransition sequence = new SequentialTransition(fadeIn, hold, fadeOut, fadeBackIn);
        sequence.setOnFinished(_ -> ACTIVE_FEEDBACK.remove(target, sequence));
        ACTIVE_FEEDBACK.put(target, sequence);
        sequence.play();
    }

    /**
     * Cancels any active temporary feedback transition on {@code target} and
     * restores full opacity.
     *
     * @param target target node
     */
    public static void cancelTemporaryFeedback(Node target) {
        Objects.requireNonNull(target, "Target node must not be null");
        Animation active = ACTIVE_FEEDBACK.remove(target);
        if (active != null) {
            active.stop();
        }
        target.setOpacity(1.0);
    }

    /**
     * Schedules {@code action} to run on the JavaFX Application Thread after
     * {@code delay}, restarting the timer if a previous delayed action is already
     * pending for {@code owner}. Useful for debouncing rapid input or selection
     * events without exposing transition objects to controllers.
     *
     * @param owner  node identifying the debounce slot (weakly referenced)
     * @param delay  wait duration before invoking {@code action}
     * @param action callback executed once the delay elapses without restarts
     */
    public static void restartDelayed(Node owner, Duration delay, Runnable action) {
        Objects.requireNonNull(owner, "Owner node must not be null");
        Objects.requireNonNull(delay, "Delay duration must not be null");
        Objects.requireNonNull(action, "Action callback must not be null");

        cancelDelayed(owner);
        PauseTransition pause = new PauseTransition(delay);
        pause.setOnFinished(_ -> {
            ACTIVE_DELAYS.remove(owner, pause);
            action.run();
        });
        ACTIVE_DELAYS.put(owner, pause);
        pause.play();
    }

    /**
     * Cancels any pending delayed callback registered for {@code owner}.
     *
     * @param owner node identifying the debounce slot
     */
    public static void cancelDelayed(Node owner) {
        Objects.requireNonNull(owner, "Owner node must not be null");
        PauseTransition pending = ACTIVE_DELAYS.remove(owner);
        if (pending != null) {
            pending.stop();
        }
    }

    /**
     * Checks whether the node is currently attached to a showing window.
     *
     * @param node node to inspect
     * @return {@code true} if the enclosing window is currently showing
     */
    private static boolean isWindowShowing(Node node) {
        Scene scene = node.getScene();
        Window window = scene == null ? null : scene.getWindow();
        return window != null && window.isShowing();
    }

    /**
     * Ensures the entrance animation is started at most once per trigger root.
     *
     * @param triggerRoot node tracking entrance execution state
     * @param target      node to animate
     */
    private static void triggerEntranceOnce(Node triggerRoot, Node target) {
        if (Boolean.TRUE.equals(triggerRoot.getProperties().get(ENTRANCE_PLAYED_KEY))) {
            return;
        }
        triggerRoot.getProperties().put(ENTRANCE_PLAYED_KEY, Boolean.TRUE);

        PauseTransition settleDelay = new PauseTransition(ENTRANCE_SETTLE_DELAY);
        FadeTransition fade = new FadeTransition(ENTRANCE_DURATION, target);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);

        TranslateTransition slide = new TranslateTransition(ENTRANCE_DURATION, target);
        slide.setFromY(ENTRANCE_OFFSET_Y);
        slide.setToY(0.0);
        slide.setInterpolator(Interpolator.EASE_OUT);

        new SequentialTransition(settleDelay, new ParallelTransition(fade, slide)).play();
    }

    /**
     * Measures the natural preferred height of a region after applying active CSS.
     *
     * @param region region to measure
     * @return computed preferred height in pixels
     */
    private static double measureNaturalHeight(Region region) {
        region.setVisible(true);
        region.setManaged(true);
        region.setMinHeight(Region.USE_COMPUTED_SIZE);
        region.setPrefHeight(Region.USE_COMPUTED_SIZE);
        region.setMaxHeight(Region.USE_PREF_SIZE);
        region.applyCss();

        double parentWidth = region.getParent() != null ? region.getParent().getLayoutBounds().getWidth() : 0.0;
        double widthHint = region.getWidth() > 0.0 ? region.getWidth() : parentWidth;
        return region.prefHeight(widthHint > 0.0 ? widthHint : -1.0);
    }

    /**
     * Restores standard layout constraints on {@code container} once the expand or
     * collapse animation completes.
     *
     * @param container animated region
     * @param expanded  {@code true} if expanded, {@code false} if collapsed
     */
    private static void finishExpansion(Region container, boolean expanded) {
        ACTIVE_TIMELINES.remove(container);
        if (!expanded) {
            container.setVisible(false);
            container.setManaged(false);
        }
        container.setMinHeight(Region.USE_COMPUTED_SIZE);
        container.setPrefHeight(Region.USE_COMPUTED_SIZE);
        container.setMaxHeight(Region.USE_PREF_SIZE);
        container.setOpacity(1.0);
        container.setClip(null);
    }

    /**
     * Resets scale and vertical translation on a flame vector node to its resting
     * state.
     *
     * @param flameNode node to reset
     */
    private static void resetFlameNode(Node flameNode) {
        flameNode.setScaleX(1.0);
        flameNode.setScaleY(1.0);
        flameNode.setTranslateY(0.0);
    }

    /**
     * Starts a fade animation and registers it in {@link #ACTIVE_FADES} for safe
     * cancellation on rapid updates.
     *
     * @param node      animated target node
     * @param animation transition to execute
     */
    private static void playTrackedFade(Node node, Animation animation) {
        animation.setOnFinished(_ -> ACTIVE_FADES.remove(node, animation));
        ACTIVE_FADES.put(node, animation);
        animation.play();
    }

    /**
     * Stops any active tracked fade animation on {@code node}.
     *
     * @param node target node
     */
    private static void cancelActiveFade(Node node) {
        Animation active = ACTIVE_FADES.remove(node);
        if (active != null) {
            active.stop();
        }
    }
}
