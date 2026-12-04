package org.vcell.restq.v2.data;

import io.vertx.ext.web.RoutingContext;
import jakarta.inject.Inject;
import org.jboss.resteasy.reactive.server.ServerResponseFilter;

/**
 * Ends a request's {@link AnonymousLease} once its resource method is done, before its body is written (review of
 * #2450, item 1): the request's storage reads are over, so its anonymous worker permit goes to the next waiter rather
 * than being held while a slow client downloads. The response's end handler ends it too, at the latest
 * ({@link LimiterDataShareCallers}). A request with no lease (signed in, or not a data read) is untouched.
 */
public class AnonymousLeaseFilter {

    @Inject
    RoutingContext routingContext;

    @ServerResponseFilter
    public void endLease() {
        Object lease;
        try {
            lease = routingContext.get(LimiterDataShareCallers.LEASE_KEY);
        } catch (RuntimeException e) {
            return;   // no active request
        }
        if (lease instanceof AnonymousLease l) {
            l.end();
        }
    }
}
