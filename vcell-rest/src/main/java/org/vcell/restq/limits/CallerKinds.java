package org.vcell.restq.limits;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import cbit.vcell.modeldb.UserIdentity;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.vcell.restq.services.UserRestService;

/**
 * Tells anonymous callers from linked VCell users (docs/api-v2-anonymous-limits-design.md §3.2, D20-2): the
 * {@link CallerKind} of a request. No token is {@link CallerKind#ANONYMOUS}. For a valid token, the identity mapping is
 * asked whether its (issuer, subject) is linked to a VCell user; the answer is cached for {@value #CACHE_SECONDS} s, at
 * most {@value #CACHE_ENTRIES} logins, as {@code AccessPolicy} caches its decisions. So a token costs one cached lookup,
 * an indexed query on a miss. A lookup that fails is not cached, and the caller counts as {@link CallerKind#LINKED_USER}.
 *
 * <p><b>For the data area's anonymous shares (D-20 step 2):</b> inject this bean and call {@link #current()} in the
 * request; {@link CallerKind#isAnonymous()} is true for no token and for a login with no linked VCell account. The
 * answer is resolved once per request (the limiter usually has already) and kept in the request's
 * {@link RoutingContext}, so further calls cost nothing.
 *
 * <p>A login that links an account after a request was classified stays anonymous to the limits for at most
 * {@value #CACHE_SECONDS} s. This affects only the limits: the endpoints resolve the caller themselves ({@code Callers}),
 * uncached.
 */
@ApplicationScoped
public class CallerKinds {

    private static final Logger lg = LogManager.getLogger(CallerKinds.class);

    static final long CACHE_SECONDS = 60;
    static final int CACHE_ENTRIES = 10_000;
    /** The request's resolved kind, in its {@link RoutingContext}. */
    static final String CONTEXT_KEY = "vcell.caller.kind";

    private record Login(String issuer, String subject) { }

    @Inject
    UserRestService userRestService;

    @Inject
    SecurityIdentity identity;

    @Inject
    RoutingContext routingContext;

    private final Cache<Login, Boolean> linked = CacheBuilder.newBuilder()
            .maximumSize(CACHE_ENTRIES)
            .expireAfterWrite(CACHE_SECONDS, TimeUnit.SECONDS)
            .build();
    private final AtomicLong lookups = new AtomicLong();
    /** The identity mapping's answer for a login: linked to at least one VCell user. Replaced only by tests. */
    private volatile Function<SecurityIdentity, Boolean> lookup = this::isLinkedInDatabase;

    /** The kind of the current request's caller, resolved once per request. */
    public CallerKind current() {
        Object known = routingContext.get(CONTEXT_KEY);
        if (known instanceof CallerKind kind) {
            return kind;
        }
        CallerKind kind = of(identity);
        routingContext.put(CONTEXT_KEY, kind);
        return kind;
    }

    /** The kind of the caller with this identity. */
    public CallerKind of(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            return CallerKind.ANONYMOUS;
        }
        JsonWebToken jwt = identity.getPrincipal() instanceof JsonWebToken t ? t : null;
        if (jwt == null || jwt.getIssuer() == null || jwt.getSubject() == null) {
            // a token with no issuer or subject can have no linked account (Callers reads it as anonymous too)
            return CallerKind.UNLINKED_LOGIN;
        }
        Login login = new Login(jwt.getIssuer(), jwt.getSubject());
        Boolean isLinked = linked.getIfPresent(login);
        if (isLinked == null) {
            try {
                lookups.incrementAndGet();
                isLinked = lookup.apply(identity);
            } catch (RuntimeException e) {
                // not cached: the next request asks again
                if (lg.isDebugEnabled()) {
                    lg.debug("identity mapping not read, caller treated as signed in: " + e.getMessage());
                }
                return CallerKind.LINKED_USER;
            }
            linked.put(login, isLinked);
        }
        return isLinked ? CallerKind.LINKED_USER : CallerKind.UNLINKED_LOGIN;
    }

    /** True if {@link #of} would ask the identity mapping (a database query): a token whose login is not cached. */
    boolean needsLookup(SecurityIdentity identity) {
        if (identity == null || identity.isAnonymous()) {
            return false;
        }
        JsonWebToken jwt = identity.getPrincipal() instanceof JsonWebToken t ? t : null;
        if (jwt == null || jwt.getIssuer() == null || jwt.getSubject() == null) {
            return false;
        }
        return linked.getIfPresent(new Login(jwt.getIssuer(), jwt.getSubject())) == null;
    }

    /** Keeps {@code kind} as the resolved kind of the request whose {@link RoutingContext} data map this is. */
    static void remember(java.util.Map<String, Object> routingContextData, CallerKind kind) {
        routingContextData.put(CONTEXT_KEY, kind);
    }

    private boolean isLinkedInDatabase(SecurityIdentity identity) {
        List<UserIdentity> identities;
        try {
            identities = userRestService.getUserIdentities(identity);
        } catch (org.vcell.restq.errors.exceptions.NotAuthenticatedWebException e) {
            return false;   // no subject or issuer
        } catch (org.vcell.restq.errors.exceptions.DataAccessWebException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        return identities != null && !identities.isEmpty();
    }

    /** Identity-mapping lookups made (cache misses), for tests. */
    long lookups() {
        return lookups.get();
    }

    /**
     * Forgets every cached link, so the next request of each login asks the identity mapping again; for tests that
     * link or unlink a login (another test class may have cached it within the last minute).
     */
    public void forgetCachedLinksForTesting() {
        linked.invalidateAll();
    }

    /** Replaces the identity-mapping lookup (null: the database again) and empties the cache; for tests only. */
    void replaceLookupForTests(Function<SecurityIdentity, Boolean> replacement) {
        lookup = replacement == null ? this::isLinkedInDatabase : replacement;
        linked.invalidateAll();
    }
}
