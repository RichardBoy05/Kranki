package it.unibg.kranki.db.firebase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.port.AuthGateway;
import it.unibg.kranki.db.config.LocalConfig;

/**
 * {@link AuthGateway} implementation backed by Firebase Authentication REST
 * APIs and local session persistence for startup restoration and offline usage.
 *
 * <p>
 * Requirements: REQ-01.
 * </p>
 */
public class FirebaseAuthGateway implements AuthGateway {
    private static final Logger LOGGER = LogManager.getLogger(FirebaseAuthGateway.class);
    private final FirebaseRestClient restClient;
    private final LocalConfig localConfig;
    private final Gson gson;

    /**
     * Creates an authentication gateway using the given REST client and local
     * configuration.
     *
     * @param restClient  the Firebase REST client managing remote auth calls and
     *                    in-memory tokens
     * @param localConfig the local configuration managing {@code session.json} and
     *                    the active user ID
     */
    public FirebaseAuthGateway(FirebaseRestClient restClient, LocalConfig localConfig) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
        this.localConfig = Objects.requireNonNull(localConfig, "localConfig must not be null");
        this.gson = new GsonBuilder().setPrettyPrinting().create();
    }

    /**
     * {@inheritDoc} Persists the resulting session to {@code session.json} and sets
     * the active user ID.
     */
    @Override
    public void register(String email, String password) throws AuthException {
        String trimmedEmail = Objects.requireNonNull(email, "email must not be null").trim();
        restClient.signUp(email, password);
        persistAndActivateSession(trimmedEmail);
    }

    /**
     * {@inheritDoc} Persists the resulting session to {@code session.json} and sets
     * the active user ID.
     */
    @Override
    public void login(String email, String password) throws AuthException {
        String trimmedEmail = Objects.requireNonNull(email, "email must not be null").trim();
        restClient.signIn(email, password);
        persistAndActivateSession(trimmedEmail);
    }

    /**
     * {@inheritDoc} Attempts an online token refresh and falls back to offline mode
     * on network errors.
     */
    @Override
    public Optional<String> restoreSession() {
        Path sessionFile = localConfig.getSessionFile();
        Optional<PersistedSession> maybeSession = readPersistedSession(sessionFile);
        if (maybeSession.isEmpty()) {
            return Optional.empty();
        }

        PersistedSession session = maybeSession.get();
        try {
            restClient.refresh(session.refreshToken());
            saveSessionQuietly(
                    new PersistedSession(restClient.getUid(), session.email(), restClient.getRefreshToken()));
            localConfig.setActiveUid(restClient.getUid());
            LOGGER.info("Restored online session for uid={}", restClient.getUid());
            return Optional.of(session.email());
        } catch (AuthException e) {
            return handleRestoreFailure(sessionFile, session, e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void logout() {
        restClient.clearSession();
        localConfig.clearActiveUid();
        deleteSessionFileQuietly(localConfig.getSessionFile());
        LOGGER.info("User logged out and local session cleared");
    }

    private void persistAndActivateSession(String email) {
        String uid = restClient.getUid();
        String refreshToken = restClient.getRefreshToken();
        saveSessionQuietly(new PersistedSession(uid, email, refreshToken));
        localConfig.setActiveUid(uid);
    }

    private Optional<String> handleRestoreFailure(Path sessionFile, PersistedSession session, AuthException error) {
        if (error.getErrorCode() == ErrorCode.NETWORK_UNAVAILABLE) {
            restClient.loadOfflineSession(session.uid(), session.refreshToken());
            localConfig.setActiveUid(session.uid());
            LOGGER.info("Network unavailable; restored offline session for uid={}", session.uid());
            return Optional.of(session.email());
        }

        restClient.clearSession();
        localConfig.clearActiveUid();
        deleteSessionFileQuietly(sessionFile);
        LOGGER.warn("Stored session rejected ({}); local session cleared", error.getErrorCode());
        return Optional.empty();
    }

    private Optional<PersistedSession> readPersistedSession(Path sessionFile) {
        if (!Files.exists(sessionFile)) {
            return Optional.empty();
        }
        try {
            String json = Files.readString(sessionFile, StandardCharsets.UTF_8);
            PersistedSession session = gson.fromJson(json, PersistedSession.class);
            if (session == null || isBlank(session.uid()) || isBlank(session.email())
                    || isBlank(session.refreshToken())) {
                LOGGER.warn("Corrupted or incomplete session file; removing it");
                deleteSessionFileQuietly(sessionFile);
                return Optional.empty();
            }
            return Optional.of(session);
        } catch (IOException | JsonSyntaxException e) {
            LOGGER.warn("Failed to read session file; removing it", e);
            deleteSessionFileQuietly(sessionFile);
            return Optional.empty();
        }
    }

    private void saveSessionQuietly(PersistedSession session) {
        Path sessionFile = localConfig.getSessionFile();
        try {
            Path parent = sessionFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tempFile = sessionFile.resolveSibling(sessionFile.getFileName() + ".tmp");
            Files.writeString(tempFile, gson.toJson(session), StandardCharsets.UTF_8);
            moveReplacing(tempFile, sessionFile);
        } catch (IOException e) {
            LOGGER.warn("Failed to persist session file", e);
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            LOGGER.debug("Atomic move not supported; falling back to standard replace", e);
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteSessionFileQuietly(Path sessionFile) {
        try {
            Files.deleteIfExists(sessionFile);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete session file", e);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record PersistedSession(String uid, String email, String refreshToken) {
    }

}
