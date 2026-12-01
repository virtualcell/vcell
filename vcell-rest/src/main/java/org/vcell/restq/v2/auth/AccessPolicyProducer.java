package org.vcell.restq.v2.auth;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import org.vcell.access.AccessPolicy;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * Makes the shared {@link AccessPolicy} (vcell-server, {@code org.vcell.access}) injectable in vcell-rest. One
 * instance per process, so its decision cache is shared by every request the pod serves; it queries the
 * database through the pod's own connection pool, never another area (plan §3.5, condition 2).
 */
@ApplicationScoped
public class AccessPolicyProducer {

    @Produces
    @Singleton
    AccessPolicy accessPolicy(AgroalConnectionFactory connectionFactory) {
        return new AccessPolicy(connectionFactory);
    }
}
