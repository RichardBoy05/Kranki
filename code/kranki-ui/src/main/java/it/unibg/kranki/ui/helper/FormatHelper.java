package it.unibg.kranki.ui.helper;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.Objects;
import java.util.ResourceBundle;

/**
 * Stateless utility centralizing localized formatting for review intervals,
 * active study durations, average card times, and medium calendar dates.
 */
public final class FormatHelper {

    private static final double DAYS_PER_MONTH = 365.25 / 12.0;
    private static final double DAYS_PER_YEAR = 365.25;
    private static final int DAYS_BEFORE_MONTHS = 30;
    private static final int DAYS_BEFORE_YEARS = 365;
    private static final long MAX_MONTH_TENTHS = 119L;

    private FormatHelper() {
        // utility class
    }

    /**
     * Formats an SM-2 review interval in days into a localized compact string
     * reusing the {@code study.interval.*} resource keys.
     *
     * <p>
     * Requirements: REQ-13.
     * </p>
     *
     * @param totalDays scheduled review interval in days
     * @param resources active resource bundle
     * @return localized interval text (e.g., {@code "In sessione"}, {@code "4 g"},
     *         {@code "1,5 mesi"})
     */
    public static String formatInterval(long totalDays, ResourceBundle resources) {
        Objects.requireNonNull(resources, "Resource bundle must not be null");
        if (totalDays <= 0) {
            return resources.getString("study.interval.same_session");
        }
        if (totalDays < DAYS_BEFORE_MONTHS) {
            return MessageFormat.format(resources.getString("study.interval.days"), totalDays);
        }
        if (totalDays < DAYS_BEFORE_YEARS) {
            long monthTenths = Math.clamp(Math.round((totalDays / DAYS_PER_MONTH) * 10.0), 10L, MAX_MONTH_TENTHS);
            return formatScaledInterval(monthTenths, "study.interval.month_one", "study.interval.months", resources);
        }
        long yearTenths = Math.max(10L, Math.round((totalDays / DAYS_PER_YEAR) * 10.0));
        return formatScaledInterval(yearTenths, "study.interval.year_one", "study.interval.years", resources);
    }

    /**
     * Formats an active daily study duration using at most two units ({@code h m}
     * from one hour onward, {@code m s} below one hour), omitting zero trailing
     * sub-units.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @param millis total study duration in milliseconds
     * @return formatted duration string (e.g., {@code "45s"}, {@code "9m"},
     *         {@code "9m 45s"}, {@code "1h 25m"})
     */
    public static String formatStudyDuration(long millis) {
        if (millis <= 0) {
            return "0s";
        }
        long totalSeconds = Math.max(1L, millis / 1_000L);
        long hours = totalSeconds / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        long seconds = totalSeconds % 60L;

        if (hours > 0) {
            return minutes > 0 ? hours + "h " + minutes + "m" : hours + "h";
        }
        if (minutes > 0) {
            return seconds > 0 ? minutes + "m " + seconds + "s" : minutes + "m";
        }
        return seconds + "s";
    }

    /**
     * Formats the average study duration per card, showing one localized decimal
     * below one minute and delegating to {@link #formatStudyDuration(long)} from
     * one minute upward.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @param totalMillis   total active study time in milliseconds
     * @param reviewedCount positive count of reviewed flashcards
     * @param locale        active locale controlling decimal separator formatting
     * @return compact average duration per card
     * @throws IllegalArgumentException if {@code reviewedCount} is not positive
     */
    public static String formatAverageCardDuration(long totalMillis, int reviewedCount, Locale locale) {
        Objects.requireNonNull(locale, "Locale must not be null");
        if (reviewedCount <= 0) {
            throw new IllegalArgumentException("Reviewed count must be positive, got: " + reviewedCount);
        }
        if (totalMillis <= 0) {
            return "0s";
        }
        double avgMillis = (double) totalMillis / reviewedCount;
        long tenthsOfSeconds = Math.max(1L, Math.round((avgMillis / 1_000.0) * 10.0));
        if (tenthsOfSeconds >= 600L) {
            return formatStudyDuration(Math.round(avgMillis));
        }
        if (tenthsOfSeconds % 10L == 0L) {
            return (tenthsOfSeconds / 10L) + "s";
        }
        DecimalFormat formatter = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(locale));
        return formatter.format(tenthsOfSeconds / 10.0) + "s";
    }

    /**
     * Formats a calendar date using {@link FormatStyle#MEDIUM} for the active
     * locale.
     *
     * @param date   date to format
     * @param locale active locale
     * @return localized medium-style date string
     */
    public static String formatDate(LocalDate date, Locale locale) {
        Objects.requireNonNull(date, "Date must not be null");
        Objects.requireNonNull(locale, "Locale must not be null");
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date);
    }

    /**
     * Formats a month or year interval scaled by 10, omitting trailing {@code .0}
     * decimals and using the active locale's decimal separator.
     *
     * @param tenths    interval scaled by 10 (at least {@code 10})
     * @param oneKey    i18n key for an exact value of {@code 1}
     * @param manyKey   i18n pattern key for values other than {@code 1}
     * @param resources active resource bundle
     * @return formatted localized interval string
     */
    private static String formatScaledInterval(long tenths, String oneKey, String manyKey, ResourceBundle resources) {
        if (tenths == 10L) {
            return resources.getString(oneKey);
        }
        String formattedValue;
        if (tenths % 10L == 0L) {
            formattedValue = Long.toString(tenths / 10L);
        } else {
            DecimalFormat formatter = new DecimalFormat("0.0", DecimalFormatSymbols.getInstance(resources.getLocale()));
            formattedValue = formatter.format(tenths / 10.0);
        }
        return MessageFormat.format(resources.getString(manyKey), formattedValue);
    }
}
