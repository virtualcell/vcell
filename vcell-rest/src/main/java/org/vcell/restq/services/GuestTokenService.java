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
import java.util.function.LongSupplier;

/**
 * The legacy API token for the guest account ({@link User#VCELL_GUEST}), which every "Login as Guest" desktop shares.
 * Guest token issuance is limited: callers get one shared, unexpired token instead of a new database row each.
 *
 * <ul>
 * <li>The current token is reused while it has more than {@link #RENEW_WITHIN} (a day) left; a token is issued with a
 * lifetime of {@link #LIFETIME} (7 days), so a desktop always gets at least a day.</li>
 * <li>On a miss (first call, or the token is near its end) the newest stored guest token that fits that rule is
 * reused if there is one ({@code vc_apiaccesstoken}, so pods and restarts share it); only if there is none is a new row
 * written, and at most one a minute ({@code vcell.guest-token.min-seconds-between-new}, 60). So the table gets about
 * one guest row a week per site, not one per call.</li>
 * <li>A token the legacy API would not accept (signed with another key, or past its own expiry claim) is never
 * handed out.</li>
 * <li>Every {@link #RECHECK_EVERY} the token in hand is read back, so one that was invalidated or deleted is
 * replaced.</li>
 * <li>A per-process limit on calls ({@code vcell.guest-token.max-requests-per-minute}) is a backstop: over it, 429.</li>
 * </ul>
 * The legacy API accepts a token only if its row exists (it looks the token up), so a token without a row is not an
 * option. Old desktops are unaffected: they get a valid token as before, only one that others hold too.
 */
@ApplicationScoped
public class GuestTokenService {
    private static final Logger lg = LogManager.getLogger(GuestTokenService.class);

    static final Duration LIFETIME = Duration.ofDays(7);
    static final Duration RENEW_WITHIN = Duration.ofDays(1);
    static final Duration RECHECK_EVERY = Duration.ofMinutes(1);
    /** Allowance on a stored token's expiry beyond {@link #LIFETIME}, for clocks of different pods. */
    static final Duration EXPIRY_SLACK = Duration.ofHours(1);
    private static final long WINDOW_MS = Duration.ofMinutes(1).toMillis();

    /** Where guest tokens are kept. */
    interface Store {
        /** The newest usable stored guest token expiring in (expiresAfter, expiresNoLaterThan], or null. */
        ApiAccessToken findReusable(Date expiresAfter, Date expiresNoLaterThan) throws DataAccessWebException;

        /** A new stored guest token. */
        ApiAccessToken insert(Date expires) throws DataAccessWebException;

        /** The stored token with this value as it is now, or null. */
        ApiAccessToken reread(String token) throws DataAccessWebException;

        /** Whether the legacy API would accept the token's signature and claims (signing key, expiry). */
        boolean isSigned(ApiAccessToken token);
    }

    /** 429: the per-process limit on guest token calls was reached. Unchecked, so the API description is unchanged. */
    public static final class TooManyGuestTokenRequestsException extends WebApplicationException {
        TooManyGuestTokenRequestsException(String message, long retryAfterSeconds) {
            super(message, Response.status(429).header("Retry-After", Long.toString(retryAfterSeconds))
                    .entity("{\"exceptionType\":\"TooManyRequests\",\"message\":\"" + message + "\"}")
                    .type(MediaType.APPLICATION_JSON).build());
        }
    }

    private final Store store;
    private final LongSupplier clock;
    private final int maxRequestsPerMinute;
    private final long minInsertIntervalMs;

    private ApiAccessToken current;
    private long currentCheckedAt;
    private long lastInsertAt = Long.MIN_VALUE / 2;
    private long windowStart = Long.MIN_VALUE / 2;
    private int windowCount;

    @Inject
    public GuestTokenService(UserRestService userRestService,
                             @ConfigProperty(name = "vcell.guest-token.max-requests-per-minute", defaultValue = "600") int maxRequestsPerMinute,
                             @ConfigProperty(name = "vcell.guest-token.min-seconds-between-new", defaultValue = "60") int minSecondsBetweenNew) {
        this(new DatabaseStore(userRestService), System::currentTimeMillis, maxRequestsPerMinute, Duration.ofSeconds(minSecondsBetweenNew));
    }

    GuestTokenService(Store store, LongSupplier clock, int maxRequestsPerMinute, Duration minInsertInterval) {
        this.store = store;
        this.clock = clock;
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.minInsertIntervalMs = minInsertInterval.toMillis();
    }

    /** The shared guest token: the current one, a stored one, or (rarely) a new one. */
    public synchronized ApiAccessToken guestToken() throws DataAccessWebException {
        long now = clock.getAsLong();
        if (now - windowStart >= WINDOW_MS) {
            windowStart = now;
            windowCount = 0;
        }
        if (++windowCount > maxRequestsPerMinute) {
            throw new TooManyGuestTokenRequestsException("too many guest token requests, try again shortly",
                    Math.max(1, (windowStart + WINDOW_MS - now) / 1000));
        }

        if (current != null && usable(current, now) && store.isSigned(current)) {
            if (now - currentCheckedAt < RECHECK_EVERY.toMillis()) {
                return current;
            }
            ApiAccessToken stored = store.reread(current.getToken());
            if (stored != null && stored.getStatus() == ApiAccessToken.AccessTokenStatus.created && usable(stored, now)) {
                currentCheckedAt = now;
                return current;
            }
        }
        current = null;

        ApiAccessToken found = store.findReusable(new Date(now + RENEW_WITHIN.toMillis()),
                new Date(now + LIFETIME.toMillis() + EXPIRY_SLACK.toMillis()));
        if (found != null && store.isSigned(found)) {
            current = found;
            currentCheckedAt = now;
            return found;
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
        public ApiAccessToken findReusable(Date expiresAfter, Date expiresNoLaterThan) throws DataAccessWebException {
            return users.getReusableApiAccessToken(apiClientKey(), User.VCELL_GUEST, expiresAfter, expiresNoLaterThan);
        }

        @Override
        public boolean isSigned(ApiAccessToken token) {
            try {
                // signed with this site's key and not expired by its own claims; otherwise the legacy API refuses it
                return JWTUtils.verifyJWS(token.getToken());
            } catch (Exception e) {
                lg.warn("guest token is not usable, another will be used: {}", e.getMessage());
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
