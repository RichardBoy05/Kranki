package it.unibg.kranki.ui.controller;

import java.io.IOException;
import java.io.InputStream;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.CollectionStatsSnapshot;
import it.unibg.kranki.core.dto.DailyStatPoint;
import it.unibg.kranki.core.dto.GamificationSummary;
import it.unibg.kranki.core.dto.MilestoneProgress;
import it.unibg.kranki.core.dto.StatsOverview;
import it.unibg.kranki.core.service.StudyService;
import it.unibg.kranki.core.service.WorkspaceService;
import it.unibg.kranki.core.types.ReviewRating;
import it.unibg.kranki.ui.helper.AnimationHelper;
import it.unibg.kranki.ui.helper.FormatHelper;
import it.unibg.kranki.ui.helper.ShortcutRegistry;
import it.unibg.kranki.ui.navigation.Navigator;
import it.unibg.kranki.ui.navigation.Screen;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.chart.PieChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.effect.ColorAdjust;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;

/**
 * Controller for the global statistics dashboard and milestones rail.
 *
 * <p>
 * Requirements: REQ-21, REQ-22, REQ-23.
 * </p>
 */
public class StatsController {

    private static final Logger LOG = LogManager.getLogger(StatsController.class);

    private static final String VOLUME_MILESTONE_IMAGE_FORMAT = "/images/milestone_volume_%d.png";
    private static final String STREAK_MILESTONE_IMAGE_FORMAT = "/images/milestone_streak_%d.png";
    private static final String MILESTONE_FALLBACK_SVG = "M10 1.8L3.5 4.5v5.1c0 4.2 2.7 7.6 6.5 8.6 3.8-1 6.5-4.4 6.5-8.6V4.5L10 1.8zM10 5.8l1.2 2.5 2.8.4-2 2 .5 2.8-2.5-1.3-2.5 1.3.5-2.8-2-2 2.8-.4L10 5.8z";

    private static final int HEATMAP_DAYS_3M = 90;
    private static final int HEATMAP_DAYS_6M = 180;
    private static final int HEATMAP_DAYS_1Y = 365;
    private static final int DAILY_DAYS_7 = 7;
    private static final int DAILY_DAYS_14 = 14;
    private static final int DAILY_DAYS_30 = 30;
    private static final double DAILY_PLOT_HEIGHT = 152.0;
    private static final double DAILY_BAR_MAX_WIDTH = 40.0;

    private static final int HEATMAP_T1_MAX = 9;
    private static final int HEATMAP_T2_MAX = 29;
    private static final int HEATMAP_T3_MAX = 59;
    private static final int HEATMAP_T4_MAX = 99;

    private static final double RAIL_WIDTH_RATIO = 0.23;
    private static final double RAIL_MIN_WIDTH = 264.0;
    private static final double RAIL_MAX_WIDTH = 396.0;
    private static final double HEATMAP_WEEKDAY_WIDTH = 36.0;
    private static final double HEATMAP_SAFETY_MARGIN = 18.0;
    private static final int HEATMAP_MIN_CELL_SIZE = 10;
    private static final int HEATMAP_MAX_CELL_SIZE = 20;
    private static final double MILESTONE_ARTWORK_SIZE = 44.0;

    private final StudyService studyService;
    private final WorkspaceService workspaceService;
    private final Navigator navigator;

    @FXML
    private ResourceBundle resources;

    @FXML
    private Parent root;

    @FXML
    private Button backButton;

    @FXML
    private ToggleButton milestonesToggleButton;

    @FXML
    private HBox mainLayout;

    @FXML
    private VBox milestonesPanel;

    @FXML
    private Label kpiTotalReviewsValueLabel;

    @FXML
    private Label kpiTotalReviewsHintLabel;

    @FXML
    private Label kpiActiveDaysValueLabel;

    @FXML
    private Label kpiActiveDaysHintLabel;

    @FXML
    private Label kpiStudyTimeValueLabel;

    @FXML
    private Label kpiStudyTimeHintLabel;

    @FXML
    private Label kpiPositiveRateValueLabel;

    @FXML
    private Label kpiPositiveRateHintLabel;

    @FXML
    private ToggleGroup heatmapRangeGroup;

    @FXML
    private ToggleButton heatmap3mButton;

    @FXML
    private ToggleButton heatmap6mButton;

    @FXML
    private ToggleButton heatmap1yButton;

    @FXML
    private Label heatmapSubtitleLabel;

    @FXML
    private ScrollPane heatmapScrollPane;

    @FXML
    private GridPane heatmapGrid;

    @FXML
    private Region heatmapLegendLevel0;

    @FXML
    private Region heatmapLegendLevel1;

    @FXML
    private Region heatmapLegendLevel2;

    @FXML
    private Region heatmapLegendLevel3;

    @FXML
    private Region heatmapLegendLevel4;

    @FXML
    private Region heatmapLegendLevel5;

    @FXML
    private ToggleGroup dailyModeGroup;

    @FXML
    private ToggleButton dailyRatingsModeButton;

    @FXML
    private ToggleButton dailyTimeModeButton;

    @FXML
    private ToggleGroup dailyRangeGroup;

    @FXML
    private ToggleButton daily7dButton;

    @FXML
    private ToggleButton daily14dButton;

    @FXML
    private ToggleButton daily30dButton;

    @FXML
    private Label dailySubtitleLabel;

    @FXML
    private Label dailyYMaxLabel;

    @FXML
    private Label dailyYMidLabel;

    @FXML
    private Label dailyYZeroLabel;

    @FXML
    private HBox dailyBarsBox;

    @FXML
    private Label dailyEmptyLabel;

    @FXML
    private HBox dailyXAxisBox;

    @FXML
    private HBox dailyRatingsLegendBox;

    @FXML
    private Label dailyTimeSummaryLabel;

    @FXML
    private Label againValueLabel;

    @FXML
    private ProgressBar againProgressBar;

    @FXML
    private Label hardValueLabel;

    @FXML
    private ProgressBar hardProgressBar;

    @FXML
    private Label goodValueLabel;

    @FXML
    private ProgressBar goodProgressBar;

    @FXML
    private Label easyValueLabel;

    @FXML
    private ProgressBar easyProgressBar;

    @FXML
    private Label ratingsFooterLabel;

    @FXML
    private Circle collectionEmptyRing;

    @FXML
    private PieChart collectionPieChart;

    @FXML
    private Label collectionTotalValueLabel;

    @FXML
    private Label collectionTotalCaptionLabel;

    @FXML
    private HBox collectionNewRow;

    @FXML
    private Label collectionNewValueLabel;

    @FXML
    private HBox collectionStudiedRow;

    @FXML
    private Label collectionStudiedValueLabel;

    @FXML
    private HBox collectionSuspendedRow;

    @FXML
    private Label collectionSuspendedValueLabel;

    @FXML
    private HBox collectionBuriedRow;

    @FXML
    private Label collectionBuriedValueLabel;

    @FXML
    private Label collectionFooterLabel;

    @FXML
    private Label milestonesSummaryLabel;

    @FXML
    private Label volumeTrackMetaLabel;

    @FXML
    private VBox volumeMilestonesBox;

    @FXML
    private Label streakTrackMetaLabel;

    @FXML
    private VBox streakMilestonesBox;

    private StatsOverview currentOverview;
    private LocalDate logicalToday;
    private int lastHeatmapCellSize = -1;

    StatsController(StudyService studyService, WorkspaceService workspaceService, Navigator navigator) {
        this.studyService = Objects.requireNonNull(studyService, "Study service must not be null");
        this.workspaceService = Objects.requireNonNull(workspaceService, "Workspace service must not be null");
        this.navigator = Objects.requireNonNull(navigator, "Navigator must not be null");
    }

    @FXML
    private void initialize() {
        bindManagedVisibility(milestonesPanel, dailyEmptyLabel, dailyRatingsLegendBox, dailyTimeSummaryLabel,
                collectionEmptyRing, collectionPieChart);
        installStaticTooltips();
        setupMilestonesToggle();
        setupToggleGroups();
        setupResponsiveLayoutListeners();

        // REQ-23: register exit shortcut
        ShortcutRegistry.register(root, Map.of(ShortcutRegistry.STATS_EXIT, this::handleBack));

        this.logicalToday = resolveLogicalToday();
        this.currentOverview = studyService.getStatsOverview(HEATMAP_DAYS_1Y);
        LOG.debug("Loaded statistics overview for logical date {} (totalReviews={}, historyPoints={})", logicalToday,
                currentOverview.totalReviews(), currentOverview.dailyHistory().size());

        renderAll(currentOverview);
        AnimationHelper.playEntrance(root, mainLayout);
        Platform.runLater(root::requestFocus);
    }

    @FXML
    private void handleBack() {
        navigator.goTo(Screen.MAIN);
    }

    /**
     * Computes the current logical study date using the workspace rollover
     * preference and a single wall-clock capture.
     * 
     * <p>
     * Requirements: REQ-20.
     * </p>
     *
     * @return current logical {@link LocalDate}
     */
    private LocalDate resolveLogicalToday() {
        LocalTime rolloverTime = workspaceService.getPreferences().rolloverTime();
        ZonedDateTime now = ZonedDateTime.now();
        return now.toLocalTime().isBefore(rolloverTime) ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }

    /**
     * Installs localized static tooltips on navigation, milestones toggle, heatmap
     * legend, and collection legend rows.
     */
    private void installStaticTooltips() {
        backButton.setTooltip(new Tooltip(ShortcutRegistry.withShortcut(resources.getString("stats.nav.back.tooltip"),
                ShortcutRegistry.STATS_EXIT)));
        milestonesToggleButton.setTooltip(new Tooltip(resources.getString("stats.header.milestones_toggle.tooltip")));

        Tooltip.install(heatmapLegendLevel0, new Tooltip(resources.getString("stats.heatmap.legend.level_zero")));
        Tooltip.install(heatmapLegendLevel1,
                new Tooltip(formatPattern("stats.heatmap.legend.level_range", 1, HEATMAP_T1_MAX)));
        Tooltip.install(heatmapLegendLevel2,
                new Tooltip(formatPattern("stats.heatmap.legend.level_range", HEATMAP_T1_MAX + 1, HEATMAP_T2_MAX)));
        Tooltip.install(heatmapLegendLevel3,
                new Tooltip(formatPattern("stats.heatmap.legend.level_range", HEATMAP_T2_MAX + 1, HEATMAP_T3_MAX)));
        Tooltip.install(heatmapLegendLevel4,
                new Tooltip(formatPattern("stats.heatmap.legend.level_range", HEATMAP_T3_MAX + 1, HEATMAP_T4_MAX)));
        Tooltip.install(heatmapLegendLevel5,
                new Tooltip(formatPattern("stats.heatmap.legend.level_plus", HEATMAP_T4_MAX + 1)));

        Tooltip.install(collectionNewRow, new Tooltip(resources.getString("stats.collection.new_active.tooltip")));
        Tooltip.install(collectionStudiedRow,
                new Tooltip(resources.getString("stats.collection.studied_active.tooltip")));
        Tooltip.install(collectionSuspendedRow, new Tooltip(resources.getString("stats.collection.suspended.tooltip")));
        Tooltip.install(collectionBuriedRow, new Tooltip(resources.getString("stats.collection.buried.tooltip")));
    }

    /**
     * Shows or hides the right-hand milestones rail when the header toggle is
     * switched, freeing full horizontal width for analytics when collapsed.
     * 
     * <p>
     * Requirements: REQ-22.
     * </p>
     * 
     */
    private void setupMilestonesToggle() {
        milestonesToggleButton.selectedProperty().addListener((_, _, selected) -> {
            if (Boolean.TRUE.equals(selected)) {
                AnimationHelper.showWithFade(milestonesPanel);
            } else {
                milestonesPanel.setVisible(false);
            }
        });
    }

    /**
     * Prevents toggle deselection and re-renders the affected chart when a window
     * or mode button changes.
     */
    private void setupToggleGroups() {
        keepToggleSelected(heatmapRangeGroup, heatmap3mButton, () -> renderHeatmap(currentOverview.dailyHistory()));
        keepToggleSelected(dailyModeGroup, dailyRatingsModeButton,
                () -> renderDailyChart(currentOverview.dailyHistory()));
        keepToggleSelected(dailyRangeGroup, daily14dButton, () -> renderDailyChart(currentOverview.dailyHistory()));
    }

    /**
     * Dynamically scales the right milestones rail width and recomputes heatmap
     * cell dimensions only when the cell size changes.
     */
    private void setupResponsiveLayoutListeners() {
        mainLayout.widthProperty().addListener((_, _, newWidth) -> {
            double totalWidth = newWidth.doubleValue();
            if (totalWidth <= 0.0) {
                return;
            }
            double railWidth = Math.clamp(Math.round(totalWidth * RAIL_WIDTH_RATIO), RAIL_MIN_WIDTH, RAIL_MAX_WIDTH);
            milestonesPanel.setMinWidth(railWidth);
            milestonesPanel.setPrefWidth(railWidth);
            milestonesPanel.setMaxWidth(railWidth);
        });

        heatmapScrollPane.widthProperty().addListener((_, _, newWidth) -> {
            if (currentOverview == null || newWidth.doubleValue() <= 0.0) {
                return;
            }
            int totalWeeks = computeHeatmapWeeks(selectedHeatmapDays());
            int nextSize = resolveHeatmapCellSize(totalWeeks, newWidth.doubleValue());
            if (nextSize != lastHeatmapCellSize) {
                renderHeatmap(currentOverview.dailyHistory());
            }
        });
    }

    /**
     * Renders every section of the statistics dashboard from the loaded snapshot.
     *
     * @param overview aggregated statistics and milestone overview
     */
    private void renderAll(StatsOverview overview) {
        renderKpis(overview);
        renderHeatmap(overview.dailyHistory());
        renderDailyChart(overview.dailyHistory());
        renderRatingDistribution(overview);
        renderCollection(overview.collection());
        renderMilestones(overview);
    }

    /**
     * Populates the four lifetime KPI cards.
     *
     * @param overview aggregated statistics overview
     */
    private void renderKpis(StatsOverview overview) {
        Locale locale = resources.getLocale();
        NumberFormat intFmt = NumberFormat.getIntegerInstance(locale);

        kpiTotalReviewsValueLabel.setText(intFmt.format(overview.totalReviews()));
        kpiTotalReviewsHintLabel.setText(overview.totalReviews() == 0
                ? resources.getString("stats.kpi.total_reviews.empty")
                : formatPattern("stats.kpi.total_reviews.avg", formatDecimal(overview.averageReviewsPerActiveDay())));

        kpiActiveDaysValueLabel.setText(formatPattern("stats.kpi.active_days.value", overview.activeStudyDays()));
        GamificationSummary gam = overview.gamification();
        kpiActiveDaysHintLabel
                .setText(formatPattern("stats.kpi.active_days.streak", gam.currentStreak(), gam.bestStreak()));

        kpiStudyTimeValueLabel.setText(FormatHelper.formatStudyDuration(overview.totalStudyTimeMillis()));
        kpiStudyTimeHintLabel.setText(overview.totalReviews() == 0 ? resources.getString("stats.kpi.study_time.empty")
                : formatPattern("stats.kpi.study_time.avg", FormatHelper
                        .formatAverageCardDuration(overview.totalStudyTimeMillis(), overview.totalReviews(), locale)));

        kpiPositiveRateValueLabel.setText(formatPercent(overview.positiveRatingRate()));
        int positiveTotal = overview.ratingDistribution().get(ReviewRating.HARD)
                + overview.ratingDistribution().get(ReviewRating.GOOD)
                + overview.ratingDistribution().get(ReviewRating.EASY);
        kpiPositiveRateHintLabel
                .setText(overview.totalReviews() == 0 ? resources.getString("stats.kpi.positive_rate.empty")
                        : formatPattern("stats.kpi.positive_rate.ratio", intFmt.format(positiveTotal),
                                intFmt.format(overview.totalReviews())));
    }

    /**
     * Rebuilds the rolling activity calendar heatmap aligned to
     * {@link #logicalToday}, filling missing days in the sparse history with zero
     * activity cells.
     *
     * @param history sparse chronological daily history list
     */
    private void renderHeatmap(List<DailyStatPoint> history) {
        int rangeDays = selectedHeatmapDays();
        LocalDate windowStart = logicalToday.minusDays(rangeDays - 1L);
        LocalDate gridStart = windowStart.minusDays(windowStart.getDayOfWeek().getValue() - 1L);
        int totalWeeks = (int) ((logicalToday.toEpochDay() - gridStart.toEpochDay()) / 7L) + 1;

        double availableWidth = heatmapScrollPane.getWidth() > 0.0 ? heatmapScrollPane.getWidth() : 780.0;
        double usable = Math.max(0.0, availableWidth - HEATMAP_WEEKDAY_WIDTH - HEATMAP_SAFETY_MARGIN);
        int gap = computeHeatmapGap(usable);
        int cellSize = resolveHeatmapCellSize(totalWeeks, availableWidth);
        this.lastHeatmapCellSize = cellSize;

        Map<LocalDate, DailyStatPoint> byDate = indexByDate(history, windowStart, logicalToday);
        updateHeatmapSubtitle(rangeDays, findPeakDay(byDate));

        heatmapGrid.getChildren().clear();
        heatmapGrid.setHgap(gap);
        heatmapGrid.setVgap(gap);

        addHeatmapWeekdayLabels();
        addHeatmapMonthHeaders(gridStart, windowStart, totalWeeks);
        addHeatmapDayCells(gridStart, windowStart, totalWeeks, cellSize, byDate);
    }

    /**
     * Adds abbreviated localized weekday labels along column {@code 0}.
     */
    private void addHeatmapWeekdayLabels() {
        Locale locale = resources.getLocale();
        for (DayOfWeek day : DayOfWeek.values()) {
            Label label = new Label(capitalizeShort(day.getDisplayName(TextStyle.SHORT, locale)));
            label.getStyleClass().add("stats-heatmap-weekday");
            label.setMinWidth(32.0);
            label.setAlignment(Pos.CENTER_RIGHT);
            heatmapGrid.add(label, 0, day.getValue());
        }
    }

    /**
     * Adds abbreviated month labels spanning multiple week columns to keep cell
     * widths strictly uniform.
     *
     * @param gridStart   Monday anchoring column {@code 1}
     * @param windowStart first active day inside the selected window
     * @param totalWeeks  number of rendered week columns
     */
    private void addHeatmapMonthHeaders(LocalDate gridStart, LocalDate windowStart, int totalWeeks) {
        Locale locale = resources.getLocale();
        int lastPlacedMonth = -1;
        int lastPlacedCol = -4;

        for (int col = 0; col < totalWeeks; col++) {
            LocalDate weekStart = gridStart.plusWeeks(col);
            LocalDate reference = weekStart.isBefore(windowStart) ? windowStart : weekStart;
            int monthValue = reference.getMonthValue();
            if (monthValue != lastPlacedMonth && col - lastPlacedCol >= 2) {
                Label monthLabel = new Label(
                        capitalizeShort(reference.getMonth().getDisplayName(TextStyle.SHORT, locale)));
                monthLabel.getStyleClass().add("stats-heatmap-month");
                monthLabel.setMinWidth(0.0);
                int span = Math.min(4, totalWeeks - col);
                heatmapGrid.add(monthLabel, col + 1, 0, Math.max(1, span), 1);
                lastPlacedMonth = monthValue;
                lastPlacedCol = col;
            }
        }
    }

    /**
     * Populates real calendar day squares within
     * {@code [windowStart, logicalToday]}.
     *
     * @param gridStart   Monday anchoring week column {@code 0}
     * @param windowStart inclusive start date of the active window
     * @param totalWeeks  number of rendered week columns
     * @param cellSize    square width/height in pixels
     * @param byDate      sparse daily statistics indexed by date
     */
    private void addHeatmapDayCells(LocalDate gridStart, LocalDate windowStart, int totalWeeks, int cellSize,
            Map<LocalDate, DailyStatPoint> byDate) {
        for (int col = 0; col < totalWeeks; col++) {
            for (int row = 0; row < 7; row++) {
                LocalDate date = gridStart.plusDays((long) col * 7L + row);
                if (date.isBefore(windowStart) || date.isAfter(logicalToday)) {
                    continue;
                }
                heatmapGrid.add(createHeatmapCell(date, byDate.get(date), cellSize), col + 1, row + 1);
            }
        }
    }

    /**
     * Creates a single rounded heatmap square with intensity level, optional streak
     * border, and localized tooltip.
     *
     * @param date     calendar date represented by this cell
     * @param point    optional daily statistics record, or {@code null} for zero
     *                 activity
     * @param cellSize pixel width and height
     * @return styled {@link Region} cell
     */
    private Region createHeatmapCell(LocalDate date, DailyStatPoint point, int cellSize) {
        int reviews = point == null ? 0 : point.totalReviews();
        Region cell = new Region();
        cell.setMinSize(cellSize, cellSize);
        cell.setPrefSize(cellSize, cellSize);
        cell.setMaxSize(cellSize, cellSize);
        cell.getStyleClass().addAll("stats-heatmap-cell", "stats-heatmap-level-" + heatmapLevelFor(reviews));
        if (point != null && point.streakQualified()) {
            cell.getStyleClass().add("stats-heatmap-streak");
        }
        Tooltip.install(cell, new Tooltip(buildHeatmapTooltipText(date, point)));
        return cell;
    }

    /**
     * Formats the localized tooltip for one heatmap day.
     *
     * @param date  cell logical date
     * @param point daily data or {@code null} when empty
     * @return formatted tooltip body
     */
    private String buildHeatmapTooltipText(LocalDate date, DailyStatPoint point) {
        String dateText = FormatHelper.formatDate(date, resources.getLocale());
        if (point == null || point.totalReviews() == 0) {
            return formatPattern("stats.heatmap.tooltip.empty", dateText);
        }
        double positiveRatio = (double) point.positiveReviews() / point.totalReviews();
        String text = formatPattern("stats.heatmap.tooltip.active", dateText, point.totalReviews(),
                FormatHelper.formatStudyDuration(point.studyTimeMillis()), formatPercent(positiveRatio));
        if (point.streakQualified()) {
            return text + "\n" + resources.getString("stats.heatmap.tooltip.streak_qualified");
        }
        return text;
    }

    /**
     * Rebuilds the recent daily vertical bar chart in either stacked Ratings mode
     * or single-bar Active Time mode.
     *
     * @param history sparse chronological daily history list
     */
    private void renderDailyChart(List<DailyStatPoint> history) {
        int days = selectedDailyDays();
        boolean timeMode = dailyTimeModeButton.isSelected();
        LocalDate start = logicalToday.minusDays(days - 1L);
        Map<LocalDate, DailyStatPoint> byDate = indexByDate(history, start, logicalToday);

        String subtitleKey = timeMode ? "stats.daily.subtitle.time" : "stats.daily.subtitle.ratings";
        dailySubtitleLabel.setText(formatPattern(subtitleKey, days));
        dailyRatingsLegendBox.setVisible(!timeMode);
        dailyTimeSummaryLabel.setVisible(timeMode);

        List<LocalDate> dates = new ArrayList<>(days);
        double rawMax = 0.0;
        long totalMillis = 0L;
        int activeDays = 0;

        for (int i = 0; i < days; i++) {
            LocalDate date = start.plusDays(i);
            dates.add(date);
            DailyStatPoint point = byDate.get(date);
            if (point == null || point.totalReviews() == 0) {
                continue;
            }
            activeDays++;
            totalMillis += point.studyTimeMillis();
            double value = timeMode ? point.studyTimeMillis() / 60_000.0 : point.totalReviews();
            if (value > rawMax) {
                rawMax = value;
            }
        }

        double axisMax = computeNiceAxisMax(rawMax);
        dailyYMaxLabel.setText(formatAxisValue(axisMax, timeMode));
        dailyYMidLabel.setText(formatAxisValue(axisMax / 2.0, timeMode));
        dailyYZeroLabel.setText(timeMode ? "0m" : "0");

        if (timeMode) {
            updateTimeSummaryFooter(totalMillis, activeDays);
        }

        dailyBarsBox.getChildren().clear();
        dailyXAxisBox.getChildren().clear();
        dailyEmptyLabel.setVisible(activeDays == 0);
        dailyEmptyLabel.setText(formatPattern("stats.daily.empty", days));

        for (int i = 0; i < dates.size(); i++) {
            LocalDate date = dates.get(i);
            dailyBarsBox.getChildren().add(createDailyBarSlot(date, byDate.get(date), axisMax, timeMode));
            dailyXAxisBox.getChildren().add(createDailyAxisSlot(date, i, dates.size()));
        }
    }

    /**
     * Builds one full-height hoverable column holding either a stacked rating bar
     * or a single active-time bar (omitting zero-duration bars in time mode).
     *
     * @param date     day represented by this column
     * @param point    optional statistics point, or {@code null} for zero activity
     * @param axisMax  upper Y-axis bound
     * @param timeMode {@code true} for active time mode, {@code false} for stacked
     *                 ratings mode
     * @return configured column container
     */
    private StackPane createDailyBarSlot(LocalDate date, DailyStatPoint point, double axisMax, boolean timeMode) {
        StackPane slot = new StackPane();
        slot.setAlignment(Pos.BOTTOM_CENTER);
        slot.setMinWidth(0.0);
        slot.setPrefWidth(0.0);
        slot.setMaxWidth(Double.MAX_VALUE);
        slot.setMinHeight(DAILY_PLOT_HEIGHT);
        slot.setPrefHeight(DAILY_PLOT_HEIGHT);
        slot.getStyleClass().add("stats-bar-column");
        HBox.setHgrow(slot, Priority.ALWAYS);

        if (point != null && point.totalReviews() > 0 && axisMax > 0.0) {
            if (!timeMode) {
                slot.getChildren().add(buildStackedRatingBar(point, axisMax));
            } else if (point.studyTimeMillis() > 0L) {
                slot.getChildren().add(buildTimeBar(point, axisMax));
            }
        }
        Tooltip.install(slot, new Tooltip(buildDailyTooltipText(date, point, timeMode)));
        return slot;
    }

    /**
     * Builds a single active-time vertical bar scaled against {@code axisMax}.
     *
     * @param point   non-empty daily statistics record with positive duration
     * @param axisMax upper Y-axis bound in minutes
     * @return configured bar region
     */
    private Region buildTimeBar(DailyStatPoint point, double axisMax) {
        double minutes = point.studyTimeMillis() / 60_000.0;
        double height = Math.clamp((minutes / axisMax) * DAILY_PLOT_HEIGHT, 3.0, DAILY_PLOT_HEIGHT);
        Region bar = new Region();
        bar.setMaxWidth(DAILY_BAR_MAX_WIDTH);
        bar.setPrefHeight(height);
        bar.setMinHeight(height);
        bar.setMaxHeight(height);
        bar.getStyleClass().add("stats-bar-segment-time");
        return bar;
    }

    /**
     * Builds a stacked vertical bar showing {@code Again}, {@code Hard},
     * {@code Good}, and {@code Easy} counts from bottom to top.
     *
     * @param point   non-empty daily statistics record
     * @param axisMax upper Y-axis bound in review count
     * @return stacked bar container
     */
    private VBox buildStackedRatingBar(DailyStatPoint point, double axisMax) {
        VBox stack = new VBox();
        stack.setAlignment(Pos.BOTTOM_CENTER);
        stack.setMaxWidth(DAILY_BAR_MAX_WIDTH);

        int[] orderedCounts = { point.easyCount(), point.goodCount(), point.hardCount(), point.againCount() };
        String[] orderedClasses = { "stats-bar-segment-easy", "stats-bar-segment-good", "stats-bar-segment-hard",
                "stats-bar-segment-again" };
        double[] heights = computeStackedBarHeights(orderedCounts, axisMax);

        boolean topCapApplied = false;
        for (int i = 0; i < orderedCounts.length; i++) {
            if (orderedCounts[i] <= 0) {
                continue;
            }
            Region segment = new Region();
            segment.setMaxWidth(DAILY_BAR_MAX_WIDTH);
            segment.setPrefHeight(heights[i]);
            segment.setMinHeight(heights[i]);
            segment.setMaxHeight(heights[i]);
            segment.getStyleClass().add(orderedClasses[i]);
            if (!topCapApplied) {
                segment.getStyleClass().add("stats-bar-top-cap");
                topCapApplied = true;
            }
            stack.getChildren().add(segment);
        }
        return stack;
    }

    /**
     * Computes clamped segment pixel heights whose total never exceeds
     * {@link #DAILY_PLOT_HEIGHT} even when small counts coexist with outliers.
     *
     * @param counts  ordered rating counts for the bar
     * @param axisMax upper Y-axis bound
     * @return pixel heights aligned with {@code counts}
     */
    private static double[] computeStackedBarHeights(int[] counts, double axisMax) {
        double[] heights = new double[counts.length];
        double totalHeight = 0.0;
        int tallestIndex = -1;

        for (int i = 0; i < counts.length; i++) {
            if (counts[i] <= 0) {
                continue;
            }
            heights[i] = Math.max(2.0, (counts[i] / axisMax) * DAILY_PLOT_HEIGHT);
            totalHeight += heights[i];
            if (tallestIndex < 0 || heights[i] > heights[tallestIndex]) {
                tallestIndex = i;
            }
        }
        if (totalHeight > DAILY_PLOT_HEIGHT && tallestIndex >= 0) {
            heights[tallestIndex] = Math.max(2.0, heights[tallestIndex] - (totalHeight - DAILY_PLOT_HEIGHT));
        }
        return heights;
    }

    /**
     * Builds an X-axis slot keeping identical width alignment with the bar slot
     * directly above it, displaying date labels at readable intervals.
     *
     * @param date  date represented by this slot
     * @param index zero-based day index inside the window
     * @param total total number of bars in the window
     * @return aligned X-axis slot
     */
    private StackPane createDailyAxisSlot(LocalDate date, int index, int total) {
        StackPane slot = new StackPane();
        slot.setMinWidth(0.0);
        slot.setPrefWidth(0.0);
        slot.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(slot, Priority.ALWAYS);

        if (shouldShowAxisLabel(index, total)) {
            String pattern = total <= DAILY_DAYS_7 ? "EEE d" : "d/M";
            String formatted = DateTimeFormatter.ofPattern(pattern, resources.getLocale()).format(date);
            Label label = new Label(total <= DAILY_DAYS_7 ? capitalizeShort(formatted) : formatted);
            label.setMinWidth(Region.USE_PREF_SIZE);
            label.getStyleClass().add("stats-bar-axis-label");
            slot.getChildren().add(label);
        }
        return slot;
    }

    /**
     * Formats the tooltip for one column of the daily bar chart.
     *
     * @param date     day represented by the column
     * @param point    optional daily record
     * @param timeMode active chart mode
     * @return localized tooltip string
     */
    private String buildDailyTooltipText(LocalDate date, DailyStatPoint point, boolean timeMode) {
        String dateText = FormatHelper.formatDate(date, resources.getLocale());
        int total = point == null ? 0 : point.totalReviews();
        long millis = point == null ? 0L : point.studyTimeMillis();

        if (timeMode) {
            return formatPattern("stats.daily.tooltip.time", dateText, FormatHelper.formatStudyDuration(millis), total);
        }
        if (point == null || total == 0) {
            return formatPattern("stats.heatmap.tooltip.empty", dateText);
        }
        return formatPattern("stats.daily.tooltip.ratings_header", dateText, total) + "\n"
                + resources.getString("study.rating.again") + ": " + point.againCount() + "\n"
                + resources.getString("study.rating.hard") + ": " + point.hardCount() + "\n"
                + resources.getString("study.rating.good") + ": " + point.goodCount() + "\n"
                + resources.getString("study.rating.easy") + ": " + point.easyCount();
    }

    /**
     * Populates the lifetime horizontal rating distribution bars.
     *
     * @param overview aggregated statistics overview
     */
    private void renderRatingDistribution(StatsOverview overview) {
        Map<ReviewRating, Integer> dist = overview.ratingDistribution();
        int total = overview.totalReviews();
        updateRatingRow(againValueLabel, againProgressBar, dist.get(ReviewRating.AGAIN), total);
        updateRatingRow(hardValueLabel, hardProgressBar, dist.get(ReviewRating.HARD), total);
        updateRatingRow(goodValueLabel, goodProgressBar, dist.get(ReviewRating.GOOD), total);
        updateRatingRow(easyValueLabel, easyProgressBar, dist.get(ReviewRating.EASY), total);
        ratingsFooterLabel.setText(formatPattern("stats.ratings.footer", total));
    }

    /**
     * Updates one horizontal rating distribution row.
     *
     * @param valueLabel count and percentage label
     * @param bar        progress bar representing share of total reviews
     * @param count      review count for the rating
     * @param total      lifetime total review count
     */
    private void updateRatingRow(Label valueLabel, ProgressBar bar, int count, int total) {
        double ratio = total == 0 ? 0.0 : (double) count / total;
        bar.setProgress(ratio);
        String formattedCount = NumberFormat.getIntegerInstance(resources.getLocale()).format(count);
        valueLabel.setText(formatPattern("stats.ratings.row_value", formattedCount, formatPercent(ratio)));
    }

    /**
     * Populates the collection donut chart, legend rows, and deck summary footer.
     *
     * @param collection live workspace collection snapshot
     */
    private void renderCollection(CollectionStatsSnapshot collection) {
        int total = collection.totalCardsCount();
        NumberFormat intFmt = NumberFormat.getIntegerInstance(resources.getLocale());

        collectionTotalValueLabel.setText(intFmt.format(total));
        collectionTotalCaptionLabel.setText(total == 0 ? resources.getString("stats.collection.empty")
                : formatPattern("stats.collection.center_label", total));

        updateCollectionLegendLabel(collectionNewValueLabel, collection.newCardsCount(), total);
        updateCollectionLegendLabel(collectionStudiedValueLabel, collection.reviewCardsCount(), total);
        updateCollectionLegendLabel(collectionSuspendedValueLabel, collection.suspendedCardsCount(), total);
        updateCollectionLegendLabel(collectionBuriedValueLabel, collection.buriedCardsCount(), total);

        collectionFooterLabel.setText(collection.archivedDecksCount() > 0
                ? formatPattern("stats.collection.footer.active_and_archived", collection.activeDecksCount(),
                        collection.archivedDecksCount())
                : formatPattern("stats.collection.footer.active", collection.activeDecksCount()));

        boolean empty = total == 0;
        collectionEmptyRing.setVisible(empty);
        collectionPieChart.setVisible(!empty);
        if (empty) {
            collectionPieChart.getData().clear();
            return;
        }

        List<PieChart.Data> slices = new ArrayList<>(4);
        List<String> sliceClasses = new ArrayList<>(4);
        addSliceIfPositive(slices, sliceClasses, "stats.collection.new_active", collection.newCardsCount(),
                "stats-donut-slice-new");
        addSliceIfPositive(slices, sliceClasses, "stats.collection.studied_active", collection.reviewCardsCount(),
                "stats-donut-slice-studied");
        addSliceIfPositive(slices, sliceClasses, "stats.collection.suspended", collection.suspendedCardsCount(),
                "stats-donut-slice-suspended");
        addSliceIfPositive(slices, sliceClasses, "stats.collection.buried", collection.buriedCardsCount(),
                "stats-donut-slice-buried");

        boolean singleSlice = slices.size() == 1;
        collectionPieChart.getData().setAll(slices);
        for (int i = 0; i < slices.size(); i++) {
            PieChart.Data slice = slices.get(i);
            double ratio = slice.getPieValue() / total;
            String tip = slice.getName() + ": " + intFmt.format((long) slice.getPieValue()) + " ("
                    + formatPercent(ratio) + ")";
            attachSliceVisuals(slice, sliceClasses.get(i), tip, singleSlice);
        }
    }

    /**
     * Populates the right-hand milestones rail dynamically from core thresholds.
     * 
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @param overview aggregated statistics and milestone overview
     */
    private void renderMilestones(StatsOverview overview) {
        GamificationSummary gam = overview.gamification();
        List<Integer> volumeThresholds = overview.volumeMilestoneThresholds();
        List<Integer> streakThresholds = overview.streakMilestoneThresholds();

        int unlockedTotal = gam.volumeMilestone().tier() + gam.streakMilestone().tier();
        int maxTotal = volumeThresholds.size() + streakThresholds.size();
        milestonesSummaryLabel.setText(formatPattern("stats.milestones.summary", unlockedTotal, maxTotal));
        applyMilestonesSummaryStyle(unlockedTotal, maxTotal);

        NumberFormat intFmt = NumberFormat.getIntegerInstance(resources.getLocale());
        volumeTrackMetaLabel.setText(formatPattern("stats.milestones.track.volume_meta",
                intFmt.format(gam.volumeMilestone().currentValue())));
        streakTrackMetaLabel
                .setText(formatPattern("stats.milestones.track.streak_meta", gam.streakMilestone().currentValue()));

        populateMilestoneTrack(volumeMilestonesBox, volumeThresholds, gam.volumeMilestone(),
                VOLUME_MILESTONE_IMAGE_FORMAT, "main.gamification.milestone.volume_title",
                "stats.milestones.progress.remaining_reviews");
        populateMilestoneTrack(streakMilestonesBox, streakThresholds, gam.streakMilestone(),
                STREAK_MILESTONE_IMAGE_FORMAT, "main.gamification.milestone.streak_title",
                "stats.milestones.progress.remaining_days");
    }

    /**
     * Applies the semantic pill color matching the ratio of unlocked milestones.
     *
     * @param unlockedTotal count of unlocked tiers across all tracks
     * @param maxTotal      total available tiers across all tracks
     */
    private void applyMilestonesSummaryStyle(int unlockedTotal, int maxTotal) {
        milestonesSummaryLabel.getStyleClass().removeAll("status-pill-done", "status-pill-pending", "status-pill-idle");
        if (maxTotal > 0 && unlockedTotal >= maxTotal) {
            milestonesSummaryLabel.getStyleClass().add("status-pill-done");
        } else if (unlockedTotal > 0) {
            milestonesSummaryLabel.getStyleClass().add("status-pill-pending");
        } else {
            milestonesSummaryLabel.getStyleClass().add("status-pill-idle");
        }
    }

    /**
     * Builds all tier rows for one milestone track with unlocked, next, and locked
     * visual states.
     *
     * @param container       vertical track container
     * @param thresholds      ordered unlock thresholds supplied by core
     * @param progress        current track progression snapshot
     * @param imageFormat     classpath image format expecting tier index
     * @param titlePatternKey i18n pattern key formatting the milestone title
     * @param nextProgressKey i18n pattern key formatting progress toward the next
     *                        tier
     */
    private void populateMilestoneTrack(VBox container, List<Integer> thresholds, MilestoneProgress progress,
            String imageFormat, String titlePatternKey, String nextProgressKey) {
        container.getChildren().clear();
        int nextTier = progress.tier() < thresholds.size() ? progress.tier() + 1 : -1;
        for (int i = 0; i < thresholds.size(); i++) {
            int tier = i + 1;
            int target = thresholds.get(i);
            boolean unlocked = tier <= progress.tier();
            boolean isNext = tier == nextTier;
            container.getChildren().add(createMilestoneRow(tier, target, progress.currentValue(), unlocked, isNext,
                    imageFormat, titlePatternKey, nextProgressKey));
        }
    }

    /**
     * Creates one compact horizontal milestone row matching the right rail layout.
     *
     * @param tier            milestone tier index ({@code 1..5})
     * @param target          threshold required to unlock this tier
     * @param currentValue    current accumulated metric value
     * @param unlocked        whether this tier is already unlocked
     * @param isNext          whether this tier is the immediate next goal
     * @param imageFormat     classpath PNG pattern expecting tier index
     * @param titlePatternKey i18n title pattern key
     * @param nextProgressKey i18n progress pattern key for the next goal
     * @return styled milestone row container
     */
    private HBox createMilestoneRow(int tier, int target, int currentValue, boolean unlocked, boolean isNext,
            String imageFormat, String titlePatternKey, String nextProgressKey) {
        HBox row = new HBox(10.0);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("stats-milestone-row");
        if (unlocked) {
            row.getStyleClass().add("stats-milestone-unlocked");
        } else if (isNext) {
            row.getStyleClass().add("stats-milestone-next");
        } else {
            row.getStyleClass().add("stats-milestone-locked");
        }

        StackPane badge = createMilestoneBadge(tier, imageFormat, !unlocked);
        Label titleLabel = new Label(formatPattern(titlePatternKey, target));
        titleLabel.setMinWidth(0.0);
        titleLabel.getStyleClass().add("stats-milestone-title");

        VBox textBox = new VBox(3.0, titleLabel);
        textBox.setMinWidth(0.0);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        if (unlocked) {
            Label status = new Label(resources.getString("stats.milestones.status.unlocked"));
            status.getStyleClass().add("stats-milestone-status-unlocked");
            textBox.getChildren().add(status);
        } else if (isNext) {
            double ratio = target > 0 ? Math.clamp((double) currentValue / target, 0.0, 1.0) : 0.0;
            ProgressBar bar = new ProgressBar(ratio);
            bar.setMaxWidth(Double.MAX_VALUE);
            bar.getStyleClass().addAll("gamification-progress", "stats-milestone-progress");

            NumberFormat intFmt = NumberFormat.getIntegerInstance(resources.getLocale());
            Label meta = new Label(formatPattern(nextProgressKey, intFmt.format(currentValue), intFmt.format(target)));
            meta.getStyleClass().add("stats-milestone-meta");
            textBox.getChildren().addAll(bar, meta);
        } else {
            Label status = new Label(resources.getString("stats.milestones.status.locked"));
            status.getStyleClass().add("stats-milestone-status-locked");
            textBox.getChildren().add(status);
        }

        row.getChildren().addAll(badge, textBox);
        return row;
    }

    /**
     * Loads a milestone PNG icon at rail size, desaturating it in-place for locked
     * tiers and falling back to the vector shield when absent.
     *
     * @param tier        milestone tier index ({@code 1..5})
     * @param imageFormat classpath resource format
     * @param dimmed      {@code true} to render desaturated for locked goals
     * @return badge icon container
     */
    private StackPane createMilestoneBadge(int tier, String imageFormat, boolean dimmed) {
        StackPane container = new StackPane();
        container.getStyleClass().add("stats-milestone-badge");

        Image customImage = loadMilestoneImage(imageFormat.formatted(tier));
        Node artwork;
        if (customImage != null) {
            ImageView imageView = new ImageView(customImage);
            imageView.setFitWidth(MILESTONE_ARTWORK_SIZE);
            imageView.setFitHeight(MILESTONE_ARTWORK_SIZE);
            imageView.setPreserveRatio(true);
            imageView.setSmooth(true);
            artwork = imageView;
            container.getStyleClass().add("stats-milestone-badge-custom");
        } else {
            SVGPath shield = new SVGPath();
            shield.setContent(MILESTONE_FALLBACK_SVG);
            shield.setFillRule(FillRule.EVEN_ODD);
            shield.getStyleClass().add("milestone-svg");
            artwork = shield;
            container.getStyleClass().add("milestone-tier-" + Math.clamp(tier, 1, 5));
        }

        if (dimmed) {
            ColorAdjust desaturate = new ColorAdjust();
            desaturate.setSaturation(-1.0);
            desaturate.setBrightness(-0.30);
            artwork.setEffect(desaturate);
            artwork.setOpacity(0.55);
        }
        container.getChildren().add(artwork);
        return container;
    }

    /**
     * Attempts to load a milestone PNG asset from the classpath.
     *
     * @param resourcePath classpath-relative resource location
     * @return decoded {@link Image}, or {@code null} if unavailable
     */
    private Image loadMilestoneImage(String resourcePath) {
        try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return null;
            }
            Image image = new Image(stream);
            if (image.isError()) {
                LOG.warn("Failed to decode milestone image '{}'", resourcePath, image.getException());
                return null;
            }
            return image;
        } catch (IOException e) {
            LOG.warn("Unable to read milestone image '{}'", resourcePath, e);
            return null;
        }
    }

    /**
     * Updates the heatmap subtitle with the selected window size and peak day.
     *
     * @param rangeDays selected rolling window length
     * @param peak      highest-volume day in the window, or {@code null} if empty
     */
    private void updateHeatmapSubtitle(int rangeDays, DailyStatPoint peak) {
        if (peak == null) {
            heatmapSubtitleLabel.setText(formatPattern("stats.heatmap.subtitle_empty", rangeDays));
            return;
        }
        String formattedDate = FormatHelper.formatDate(peak.date(), resources.getLocale());
        heatmapSubtitleLabel
                .setText(formatPattern("stats.heatmap.subtitle_peak", rangeDays, peak.totalReviews(), formattedDate));
    }

    /**
     * Updates the active-time summary footer shown under the daily bar chart.
     *
     * @param totalMillis cumulative active study time inside the selected window
     * @param activeDays  count of days with recorded reviews inside the window
     */
    private void updateTimeSummaryFooter(long totalMillis, int activeDays) {
        if (activeDays == 0 || totalMillis == 0L) {
            dailyTimeSummaryLabel.setText(resources.getString("stats.daily.time_summary_empty"));
            return;
        }
        String totalText = FormatHelper.formatStudyDuration(totalMillis);
        String avgText = FormatHelper.formatStudyDuration(Math.round((double) totalMillis / activeDays));
        dailyTimeSummaryLabel.setText(formatPattern("stats.daily.time_summary", totalText, avgText));
    }

    /**
     * Formats one collection legend row value as count and share percentage.
     *
     * @param label target legend value label
     * @param count category card count
     * @param total total cards across the entire collection
     */
    private void updateCollectionLegendLabel(Label label, int count, int total) {
        double ratio = total == 0 ? 0.0 : (double) count / total;
        String formattedCount = NumberFormat.getIntegerInstance(resources.getLocale()).format(count);
        label.setText(formatPattern("stats.ratings.row_value", formattedCount, formatPercent(ratio)));
    }

    /**
     * Appends a donut slice and its semantic CSS class only when {@code count > 0}.
     *
     * @param slices       accumulated pie chart data items
     * @param sliceClasses semantic CSS classes aligned with {@code slices}
     * @param labelKey     i18n label key for the category
     * @param count        card count in the category
     * @param cssClass     CSS class styling the slice color
     */
    private void addSliceIfPositive(List<PieChart.Data> slices, List<String> sliceClasses, String labelKey, int count,
            String cssClass) {
        if (count > 0) {
            slices.add(new PieChart.Data(resources.getString(labelKey), count));
            sliceClasses.add(cssClass);
        }
    }

    /**
     * Applies the semantic color class, optional single-slice border override, and
     * hover tooltip to a donut slice node as soon as JavaFX instantiates it.
     *
     * @param slice       pie chart data entry
     * @param styleClass  CSS class coloring the slice
     * @param tooltipText localized tooltip content
     * @param singleSlice {@code true} when the donut contains a single 100% slice
     */
    private static void attachSliceVisuals(PieChart.Data slice, String styleClass, String tooltipText,
            boolean singleSlice) {
        Node existing = slice.getNode();
        if (existing != null) {
            applySliceNodeVisuals(existing, styleClass, tooltipText, singleSlice);
            return;
        }
        slice.nodeProperty().addListener((_, _, node) -> {
            if (node != null) {
                applySliceNodeVisuals(node, styleClass, tooltipText, singleSlice);
            }
        });
    }

    /**
     * Attaches CSS styling classes and tooltip to a realized donut slice node.
     *
     * @param node        rendered slice node
     * @param styleClass  CSS class coloring the slice
     * @param tooltipText localized tooltip content
     * @param singleSlice {@code true} when no inter-slice border should be drawn
     */
    private static void applySliceNodeVisuals(Node node, String styleClass, String tooltipText, boolean singleSlice) {
        node.getStyleClass().add(styleClass);
        if (singleSlice) {
            node.getStyleClass().add("stats-donut-slice-single");
        }
        Tooltip.install(node, new Tooltip(tooltipText));
    }

    private int selectedHeatmapDays() {
        Toggle selected = heatmapRangeGroup.getSelectedToggle();
        if (selected == heatmap6mButton) {
            return HEATMAP_DAYS_6M;
        }
        if (selected == heatmap1yButton) {
            return HEATMAP_DAYS_1Y;
        }
        return HEATMAP_DAYS_3M;
    }

    private int selectedDailyDays() {
        Toggle selected = dailyRangeGroup.getSelectedToggle();
        if (selected == daily7dButton) {
            return DAILY_DAYS_7;
        }
        if (selected == daily30dButton) {
            return DAILY_DAYS_30;
        }
        return DAILY_DAYS_14;
    }

    private int computeHeatmapWeeks(int rangeDays) {
        LocalDate windowStart = logicalToday.minusDays(rangeDays - 1L);
        LocalDate gridStart = windowStart.minusDays(windowStart.getDayOfWeek().getValue() - 1L);
        return (int) ((logicalToday.toEpochDay() - gridStart.toEpochDay()) / 7L) + 1;
    }

    private static int computeHeatmapGap(double usableWidth) {
        return usableWidth >= 760.0 ? 3 : 2;
    }

    private static int resolveHeatmapCellSize(int totalWeeks, double viewportWidth) {
        double usable = Math.max(0.0, viewportWidth - HEATMAP_WEEKDAY_WIDTH - HEATMAP_SAFETY_MARGIN);
        int gap = computeHeatmapGap(usable);
        int rawSize = (int) Math.floor((usable - (totalWeeks - 1L) * gap) / totalWeeks);
        return Math.clamp(rawSize, HEATMAP_MIN_CELL_SIZE, HEATMAP_MAX_CELL_SIZE);
    }

    private static int heatmapLevelFor(int reviews) {
        if (reviews <= 0) {
            return 0;
        }
        if (reviews <= HEATMAP_T1_MAX) {
            return 1;
        }
        if (reviews <= HEATMAP_T2_MAX) {
            return 2;
        }
        if (reviews <= HEATMAP_T3_MAX) {
            return 3;
        }
        if (reviews <= HEATMAP_T4_MAX) {
            return 4;
        }
        return 5;
    }

    /**
     * Indexes sparse daily history entries falling within {@code [start, end]}.
     *
     * @param history sparse chronological daily stats list
     * @param start   inclusive start date
     * @param end     inclusive end date
     * @return map keyed by logical date
     */
    private static Map<LocalDate, DailyStatPoint> indexByDate(List<DailyStatPoint> history, LocalDate start,
            LocalDate end) {
        Map<LocalDate, DailyStatPoint> map = new HashMap<>();
        for (DailyStatPoint point : history) {
            LocalDate date = point.date();
            if (!date.isBefore(start) && !date.isAfter(end)) {
                map.put(date, point);
            }
        }
        return map;
    }

    /**
     * Finds the highest-volume day in {@code byDate}, breaking ties in favor of the
     * most recent date.
     *
     * @param byDate indexed daily history map
     * @return peak day point, or {@code null} when no reviews occurred
     */
    private static DailyStatPoint findPeakDay(Map<LocalDate, DailyStatPoint> byDate) {
        DailyStatPoint peak = null;
        for (DailyStatPoint point : byDate.values()) {
            if (point.totalReviews() <= 0) {
                continue;
            }
            if (peak == null || point.totalReviews() > peak.totalReviews()
                    || (point.totalReviews() == peak.totalReviews() && point.date().isAfter(peak.date()))) {
                peak = point;
            }
        }
        return peak;
    }

    /**
     * Rounds the upper Y-axis bound upward to a clean visual tick step across small
     * and extreme outlier scales.
     *
     * @param rawMax maximum observed data value
     * @return rounded positive Y-axis ceiling
     */
    private static double computeNiceAxisMax(double rawMax) {
        if (rawMax <= 0.0) {
            return 10.0;
        }
        double step;
        if (rawMax <= 10.0) {
            step = 2.0;
        } else if (rawMax <= 40.0) {
            step = 10.0;
        } else if (rawMax <= 200.0) {
            step = 20.0;
        } else if (rawMax <= 1_000.0) {
            step = 100.0;
        } else {
            step = Math.pow(10.0, Math.floor(Math.log10(rawMax)) - 1.0) * 2.0;
        }
        return Math.ceil(rawMax / step) * step;
    }

    private static String formatAxisValue(double value, boolean timeMode) {
        long rounded = Math.round(value);
        String text = rounded >= 10_000L ? (rounded / 1_000L) + "k" : Long.toString(rounded);
        return timeMode ? text + "m" : text;
    }

    private static boolean shouldShowAxisLabel(int index, int total) {
        if (total <= DAILY_DAYS_7) {
            return true;
        }
        if (total <= DAILY_DAYS_14) {
            return index % 2 == 0 || index == total - 1;
        }
        return index == 0 || index == total - 1 || (index % 5 == 0 && total - 1 - index >= 3);
    }

    /**
     * Keeps one toggle button permanently selected inside {@code group} and runs
     * {@code onChange} when selection switches.
     *
     * @param group    target toggle group
     * @param fallback default toggle restored if selection becomes null
     * @param onChange callback executed on selection changes
     */
    private void keepToggleSelected(ToggleGroup group, Toggle fallback, Runnable onChange) {
        group.selectedToggleProperty().addListener((_, oldToggle, newToggle) -> {
            if (newToggle == null) {
                group.selectToggle(oldToggle == null ? fallback : oldToggle);
                return;
            }
            onChange.run();
        });
    }

    private String formatPercent(double ratio) {
        DecimalFormat fmt = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(resources.getLocale()));
        double pct = Math.clamp(ratio * 100.0, 0.0, 100.0);
        if (pct == 0.0 || pct == 100.0) {
            return Math.round(pct) + "%";
        }
        return fmt.format(pct) + "%";
    }

    private String formatDecimal(double value) {
        DecimalFormat fmt = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(resources.getLocale()));
        return fmt.format(value);
    }

    private static String capitalizeShort(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private String formatPattern(String key, Object... args) {
        return MessageFormat.format(resources.getString(key), args);
    }

    private static void bindManagedVisibility(Node... nodes) {
        for (Node node : nodes) {
            node.managedProperty().bind(node.visibleProperty());
        }
    }
}
