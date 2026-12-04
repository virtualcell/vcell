package org.vcell.restq.v2.data;

import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.limits.AnonymousLimits;
import org.vcell.util.document.User;

/**
 * {@link DataShareCallers} on D-20 step 1's limiter (docs/api-v2-anonymous-limits-design.md §3.2, §3.3; D20-2, D20-5).
 *
 * <ul>
 *   <li><b>Anonymous</b> when the endpoint resolved no linked user ({@code Callers.optionalLinkedUser} null: no token,
 *       or a login with no linked VCell account), as §3.3 defines the shares ("every read whose resolved caller is
 *       null"). Not step 1's {@code CallerKinds}: it caches a login's link for 60 s, so a login linked within the last
 *       minute would read as an unlinked one and a linked user would be held to the anonymous shares (and refused
 *       {@code 503} by them while they are full). The endpoint's resolution is uncached and is the one access was decided
 *       on.</li>
 *   <li><b>The size debit</b> is step 1's {@link AnonymousLimits#sizeDebitOfCurrentRequest()}, captured here, on the
 *       request's thread: it holds the charged client address, not the request, so the reservation charges it later from
 *       a storage worker or an I/O thread without the request's context, and it never throws. A request the limiter did
 *       not charge (mode {@code off}) is not debited.</li>
 * </ul>
 */
@ApplicationScoped
public class LimiterDataShareCallers implements DataShareCallers {

    private static final Logger lg = LogManager.getLogger(LimiterDataShareCallers.class);

    @Inject
    AnonymousLimits limits;

    @Inject
    RoutingContext routingContext;

    @Override
    public DataShare forCaller(User linkedCaller) {
        if (linkedCaller != null) {
            return DataShare.SIGNED_IN;
        }
        return anonymous(limits.sizeDebitOfCurrentRequest(), currentResponse(), leaseOfCurrentRequest());
    }

    /** The routing-context key of the request's {@link AnonymousLease}, which {@link AnonymousLeaseFilter} ends. */
    static final String LEASE_KEY = "vcell.data.anonymous-lease";

    /**
     * The current request's lease, made on its first anonymous share and kept in its routing context: ended by the
     * response filter once the resource method is done, and by the response's end at the latest. Null outside a request.
     */
    private AnonymousLease leaseOfCurrentRequest() {
        try {
            Object existing = routingContext.get(LEASE_KEY);
            if (existing instanceof AnonymousLease lease) {
                return lease;
            }
            AnonymousLease lease = new AnonymousLease();
            routingContext.put(LEASE_KEY, lease);
            routingContext.addEndHandler(ended -> lease.end());
            if (routingContext.response().ended() || routingContext.response().closed()) {
                lease.end();
            }
            return lease;
        } catch (RuntimeException e) {
            return null;   // no active request
        }
    }

    /** The current request's response (the object itself, not the request-scoped proxy); null outside a request. */
    private HttpServerResponse currentResponse() {
        try {
            return routingContext.response();
        } catch (RuntimeException e) {
            return null;   // no active request
        }
    }

    /** An anonymous share whose size debit is {@code debit}, with no client to watch. */
    static DataShare anonymous(AnonymousLimits.SizeDebit debit) {
        return anonymous(debit, null, null);
    }

    /**
     * An anonymous share whose size debit is {@code debit}; its client is gone once {@code response} is closed (a read
     * waiting for the share then gives up its place).
     */
    static DataShare anonymous(AnonymousLimits.SizeDebit debit, HttpServerResponse response, AnonymousLease lease) {
        return new DataShare() {
            @Override
            public AnonymousLease lease() {
                return lease;
            }

            @Override
            public boolean clientGone() {
                try {
                    return response != null && response.closed();
                } catch (RuntimeException e) {
                    return false;
                }
            }

            @Override
            public boolean anonymous() {
                return true;
            }

            @Override
            public void debitReservedBytes(long bytes) {
                try {
                    debit.debitReservedBytes(bytes);
                } catch (RuntimeException e) {
                    lg.debug("size debit not charged: {}", e.getMessage());
                }
            }

            @Override
            public String toString() {
                return "anonymous";
            }
        };
    }
}
