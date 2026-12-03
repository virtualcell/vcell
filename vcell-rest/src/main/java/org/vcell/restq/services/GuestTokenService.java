package org.vcell.restq.services;

import cbit.vcell.modeldb.ApiAccessToken;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.auth.JWTUtils;
import org.vcell.restq.errors.exceptions.DataAccessWebException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * The legacy API token for the guest account ({@link User#VCELL_GUEST}), which every "Login as Guest" desktop shares.
 * Guest token issuance is limited: callers get one shared, unexpired token instead of a new database row each.
 *
 * <ul>
 * <li>The token in memory is handed out while it has more than {@link #RENEW_WITHIN} (3 days) left; a new token lives
 * {@link #LIFETIME} (7 days). So a desktop always starts with at least 3 days, far longer than a normal session.</li>
 * <li>A call served from memory touches no database and is never limited.</li>
 * <li>On a miss (first call, a restart, the token near its end) the newest stored guest tokens that fit that rule are
 * read (up to {@link #CANDIDATES}, so pods and restarts share one) and the first the legacy API would accept is reused.
 * Only if none is written a new row, and at most one per {@code vcell.guest-token.min-seconds-between-new} (60) per
 * process. So the table gets about one guest row every 4 days per site, not one per call.</li>
 * <li>Misses are limited per process ({@code vcell.guest-token.max-lookups-per-minute}, 60); over it, 429. This is not
 * redundant with the insert limit: while no usable token can be found or written (a fault), every call would otherwise
 * read the table.</li>
 * <li>Every {@link #RECHECK_EVERY} the token in hand is read back, so one that was invalidated or deleted is replaced.
 * If that read fails, the token (still signed and unexpired) keeps being served and the read is retried a minute
 * later.</li>
 * </ul>
 * The legacy API accepts a token only if its row exists (it looks the token up), so a token without a row is not an
 * option. Old desktops are unaffected: they get a valid token as before, only one that others hold too.
 *
 * <p>A desktop whose token expires mid-session (after 3 days or more) sees its event poll fail; after three failures
 * it reconnects on its own, which asks for a guest token again (desktops since 7.5.0.163, the first with this login).
 */
@ApplicationScoped
public class GuestTokenService {
    private static final Logger lg = LogManager.getLogger(GuestTokenService.class);

    static final Duration LIFETIME = Duration.ofDays(7);
    static final Duration RENEW_WITHIN = Duration.ofDays(3);
    static final Duration RECHECK_EVERY = Duration.ofMinutes(1);
    /** Allowance on a stored token's expiry beyond {@link #LIFETIME}, for clocks of different pods. */
    static final Duration EXPIRY_SLACK = Duration.ofHours(1);
    /** Stored tokens read per miss: rows signed by another site sharing the database are skipped, not replaced. */
    public static final int CANDIDATES = 10;
    private static final long WINDOW_MS = Duration.ofMinutes(1).toMillis();

    /** Where guest tokens are kept. */
    interface Store {
        /** The newest stored guest tokens (at most {@link #CANDIDATES}) that are not invalidated and expire in
         *  (expiresAfter, expiresNoLaterThan], newest first. */
        List<ApiAccessToken> findReusable(Date expiresAfter, Date expiresNoLaterThan) throws DataAccessWebException;

        /** A new stored guest token. */
        ApiAccessToken insert(Date expires) throws DataAccessWebException;

        /** The stored token with this value as it is now, or null. */
        ApiAccessToken reread(String token) throws DataAccessWebException;

        /** Whether the legacy API would accept the token's signature and claims (signing key, expiry). */
        boolean isSigned(ApiAccessToken token);
    }

    /** 429: guest tokens cannot be looked up or issued right now. Unchecked, so the API description is unchanged. */
    public static final class TooManyGuestTokenRequestsException extends WebApplicationException {
        TooManyGuestTokenRequestsException(String message, long retryAfterSeconds) {
            super(message, Response.status(429).header("Retry-After", Long.toString(retryAfterSeconds))
                    .entity("{\"exceptionType\":\"TooManyRequests\",\"message\":\"" + message + "\"}")
                    .type(MediaType.APPLICATION_JSON).build());
        }
    }

    private final Store store;
    private final LongSupplier clock;
    private final int maxLookupsPerMinute;
    private final long minInsertIntervalMs;

    private ApiAccessToken current;
    private long currentCheckedAt;
    private long lastInsertAt = Long.MIN_VALUE / 2;
    private long windowStart = Long.MIN_VALUE / 2;
    private int windowLookups;

    @Inject
    public GuestTokenService(UserRestService userRestService,
                             @ConfigProperty(name = "vcell.guest-token.max-lookups-per-minute", defaultValue = "60") int maxLookupsPerMinute,
                             @ConfigProperty(name = "vcell.guest-token.min-seconds-between-new", defaultValue = "60") int minSecondsBetweenNew) {
        this(new DatabaseStore(userRestService), System::currentTimeMillis, maxLookupsPerMinute, Duration.ofSeconds(minSecondsBetweenNew));
    }

    GuestTokenService(Store store, LongSupplier clock, int maxLookupsPerMinute, Duration minInsertInterval) {
        this.store = store;
        this.clock = clock;
        this.maxLookupsPerMinute = maxLookupsPerMinute;
        this.minInsertIntervalMs = minInsertInterval.toMillis();
    }

    /** The shared guest token: the one in memory, a stored one, or (rarely) a new one. */
    public synchronized ApiAccessToken guestToken() throws DataAccessWebException {
        long now = clock.getAsLong();

        if (current != null && usable(current, now) && store.isSigned(current)) {
            if (now - currentCheckedAt < RECHECK_EVERY.toMillis()) {
                return current;
            }
            ApiAccessToken stored;
            try {
                stored = store.reread(current.getToken());
            } catch (Exception e) {
                // the token was valid at the last check and is still signed and unexpired: keep serving it
                lg.warn("could not read back the guest token, serving it unchecked until the next try: {}", e.getMessage());
                currentCheckedAt = now;
                return current;
            }
            if (stored != null && stored.getStatus() == ApiAccessToken.AccessTokenStatus.created && usable(stored, now)) {
                currentCheckedAt = now;
                return current;
            }
        }
        current = null;

        // a miss: this call reads the database
        if (now - windowStart >= WINDOW_MS) {
            windowStart = now;
            windowLookups = 0;
        }
        if (++windowLookups > maxLookupsPerMinute) {
            throw new TooManyGuestTokenRequestsException("too many guest token lookups, try again shortly",
                    Math.max(1, (windowStart + WINDOW_MS - now) / 1000));
        }
        List<ApiAccessToken> candidates = store.findReusable(new Date(now + RENEW_WITHIN.toMillis()),
                new Date(now + LIFETIME.toMillis() + EXPIRY_SLACK.toMillis()));
        for (ApiAccessToken candidate : candidates) {
            if (store.isSigned(candidate)) {
                current = candidate;
                currentCheckedAt = now;
                return candidate;
            }
        }

        if (now - lastInsertAt < minInsertIntervalMs) {
            throw new TooManyGuestTokenRequestsException("a guest token was issued moments ago, try again shortly",
                    Math.max(1, (lastInsertAt + minInsertIntervalMs - now) / 1000));
        }
        ApiAccessToken inserted = store.insert(new Date(now + LIFETIME.toMillis()));
        lastInsertAt = now;
        lg.info("issued a new shared guest token, expiring {}", inserted.getExpiration());
        current = inserted;
        currentCheckedAt = now;
        return inserted;
    }

    private static boolean usable(ApiAccessToken token, long now) {
        return token.getExpiration() != null && token.getExpiration().getTime() > now + RENEW_WITHIN.toMillis();
    }

    /** Guest tokens in {@code vc_apiaccesstoken}, for the default API client. */
    static final class DatabaseStore implements Store {
        private final UserRestService users;
        private KeyValue apiClientKey;

        DatabaseStore(UserRestService users) {
            this.users = users;
        }

        private KeyValue apiClientKey() throws DataAccessWebException {
            if (apiClientKey == null) {
                apiClientKey = users.getAPIClient().getKey();
            }
            return apiClientKey;
        }

        @Override
        public List<ApiAccessToken> findReusable(Date expiresAfter, Date expiresNoLaterThan) throws DataAccessWebException {
            return users.getReusableApiAccessTokens(apiClientKey(), User.VCELL_GUEST, expiresAfter, expiresNoLaterThan, CANDIDATES);
        }

        @Override
        public boolean isSigned(ApiAccessToken token) {
            try {
                // signed with this site's key and not expired by its own claims; otherwise the legacy API refuses it
                return JWTUtils.verifyJWS(token.getToken());
            } catch (Exception e) {
                lg.debug("guest token not accepted here (another site's key, or expired claims): {}", e.getMessage());
                return false;
            }
        }

        @Override
        public ApiAccessToken insert(Date expires) throws DataAccessWebException {
            return users.generateApiAccessToken(apiClientKey(), User.VCELL_GUEST, expires);
        }

        @Override
        public ApiAccessToken reread(String token) throws DataAccessWebException {
            return users.getApiAccessToken(token);
        }
    }
}
