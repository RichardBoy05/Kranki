package it.unibg.kranki.ui.helper;

import java.util.Locale;
import java.util.Objects;
import java.util.ResourceBundle;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.KrankiException;

/**
 * Stateless utility that translates domain {@link ErrorCode}s and
 * {@link KrankiException}s into localized user-facing error messages.
 */
public final class ErrorMessageResolver {

    private static final Logger LOG = LogManager.getLogger(ErrorMessageResolver.class);
    private static final String ERROR_KEY_PREFIX = "error.";
    private static final String UNEXPECTED_ERROR_KEY = "error.unexpected";
    private static final String DEFAULT_FALLBACK_MESSAGE = "An unexpected error occurred.";

    private ErrorMessageResolver() {
        // utility class
    }

    /**
     * Resolves the localized message corresponding to the given error code.
     *
     * @param errorCode domain or operational error code
     * @param bundle    active resource bundle
     * @return localized user-facing error message
     */
    public static String resolve(ErrorCode errorCode, ResourceBundle bundle) {
        Objects.requireNonNull(errorCode, "Error code must not be null");
        Objects.requireNonNull(bundle, "Resource bundle must not be null");

        String key = ERROR_KEY_PREFIX + errorCode.name().toLowerCase(Locale.ROOT);
        return lookupOrFallback(key, bundle);
    }

    /**
     * Resolves the localized message for the given {@link KrankiException}.
     *
     * @param exception domain or operational exception
     * @param bundle    active resource bundle
     * @return localized user-facing error message
     */
    public static String resolve(KrankiException exception, ResourceBundle bundle) {
        Objects.requireNonNull(exception, "Exception must not be null");
        return resolve(exception.getErrorCode(), bundle);
    }

    /**
     * Resolves the localized fallback message for unexpected non-domain errors.
     *
     * @param bundle active resource bundle
     * @return localized generic unexpected-error message
     */
    public static String resolveUnexpected(ResourceBundle bundle) {
        Objects.requireNonNull(bundle, "Resource bundle must not be null");

        if (bundle.containsKey(UNEXPECTED_ERROR_KEY)) {
            return bundle.getString(UNEXPECTED_ERROR_KEY);
        }
        LOG.error("Missing fallback i18n key '{}' for locale {}", UNEXPECTED_ERROR_KEY, bundle.getLocale());
        return DEFAULT_FALLBACK_MESSAGE;
    }

    /**
     * Looks up the given error key in the resource bundle, falling back to the
     * generic unexpected-error message when absent.
     *
     * @param key    resource bundle lookup key
     * @param bundle active resource bundle
     * @return resolved localized message
     */
    private static String lookupOrFallback(String key, ResourceBundle bundle) {
        if (bundle.containsKey(key)) {
            return bundle.getString(key);
        }
        LOG.warn("Missing i18n error key '{}' for locale {}", key, bundle.getLocale());
        return resolveUnexpected(bundle);
    }
}
