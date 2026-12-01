package org.vcell.restq.health;

import java.sql.Connection;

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
 * <p>There is no liveness check besides the process itself: restarting a pod does not bring a database back.
 */
@Readiness
@ApplicationScoped
public class DatabaseReadinessCheck implements HealthCheck {

    static final String NAME = "database";

    /** Seconds the database has to answer the validation, once a connection is in hand. */
    @ConfigProperty(name = "vcell.health.database-timeout-seconds", defaultValue = "2")
    int timeoutSeconds;

    @Inject
    AgroalConnectionFactory connectionFactory;

    @Override
    public HealthCheckResponse call() {
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("kind", connectionFactory.getDatabaseSyntax().name().toLowerCase());
        Connection connection = null;
        try {
            connection = connectionFactory.getConnection(null);
            return connection.isValid(timeoutSeconds) ? response.up().build()
                    : response.down().withData("error", "connection not valid").build();
        } catch (Exception e) {
            return response.down().withData("error", e.getClass().getSimpleName()).build();
        } finally {
            if (connection != null) {
                try {
                    connectionFactory.release(connection, null);
                } catch (Exception ignored) {
                    // the pool discards a broken connection
                }
            }
        }
    }
}
