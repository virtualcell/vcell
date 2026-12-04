package org.vcell.restq.health;

import java.time.Duration;

import io.smallrye.health.api.HealthGroup;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * Readiness: the database answers (docs/api-v2-dataset-metadata-design.md §3.4, DM-23), on every pod, whatever
 * areas it serves. It checks the data source the application actually uses ({@link AgroalConnectionFactory}:
 * Oracle in production, PostgreSQL in development and tests). Quarkus's built-in data-source check is turned off
 * ({@code quarkus.datasource.health.enabled=false}) because it checks every configured data source, and only one
 * of the two exists in any profile.
 *
 * <p>It is in {@code /q/health/ready} and is the only check of the {@value #GROUP} health group,
 * {@code /q/health/group/database}. The Kubernetes readiness probe of vcell-rest uses the group, so an NFS stall
 * (the storage check, also in {@code /ready}) does not take the core area out of service while one deployment
 * serves both areas (DM-23: core must not go unready with storage), while a dead database still does.
 *
 * <p>The answer comes within {@code vcell.health.database-timeout-seconds}, however long the database takes, and it
 * never waits on the request pool: the check validates one connection of its own, opened outside the pool
 * ({@link AgroalConnectionFactory#openUnpooledConnection(Duration)}, {@link DatabaseReadiness}), so an exhausted pool
 * is UP. That is intended (a load spike must not take every pod out of service); the cost is that this check stays
 * UP while the pod's pool is exhausted or leaking, or holds stale connections after a database failover. Those show
 * only in the data source's metrics ({@code quarkus.datasource.metrics.enabled}: acquisition timeouts, active
 * connections), which an alert should watch. There is no liveness check besides the process itself: restarting a
 * pod does not bring a database back.
 */
@Readiness
@HealthGroup(DatabaseReadinessCheck.GROUP)
@ApplicationScoped
public class DatabaseReadinessCheck implements HealthCheck {

    static final String NAME = "database";

    /** The health group of the readiness probe, {@code /q/health/group/database}. Only this check is in it. */
    public static final String GROUP = "database";

    /** Seconds a check waits for the database, to open or validate its connection. Below the probe's timeout. */
    @ConfigProperty(name = "vcell.health.database-timeout-seconds", defaultValue = "2")
    int timeoutSeconds;

    /**
     * Seconds the check's own connection may take to connect and log on, and to answer any read: its driver
     * timeouts. Longer than a check waits (a slow logon still completes, for the next check), but bounded, so a
     * database that accepts TCP and never answers releases the probe and a recovered one is seen again.
     */
    @ConfigProperty(name = "vcell.health.database-connect-timeout-seconds", defaultValue = "10")
    int connectTimeoutSeconds;

    @Inject
    AgroalConnectionFactory connectionFactory;

    private DatabaseReadiness readiness;

    @PostConstruct
    void init() {
        Duration connectTimeout = Duration.ofSeconds(connectTimeoutSeconds);
        readiness = new DatabaseReadiness(() -> connectionFactory.openUnpooledConnection(connectTimeout),
                Duration.ofSeconds(timeoutSeconds));
    }

    /** Closes the check's own connection, so the next check opens a new one (tests that mock the data source). */
    void dropConnection() {
        readiness.dropConnection();
    }

    @PreDestroy
    void close() {
        readiness.close();
    }

    @Override
    public HealthCheckResponse call() {
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("kind", connectionFactory.getDatabaseSyntax().name().toLowerCase());
        DatabaseReadiness.Result result = readiness.check();
        return result.up() ? response.up().build() : response.down().withData("error", result.reason()).build();
    }
}
