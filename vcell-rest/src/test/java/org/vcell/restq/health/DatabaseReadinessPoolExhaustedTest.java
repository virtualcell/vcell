package org.vcell.restq.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import io.agroal.api.AgroalDataSource;
import io.agroal.api.configuration.AgroalConnectionPoolConfiguration;
import io.quarkus.agroal.DataSource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * Readiness does not wait on the request pool (design §3.4, DM-23): with every pooled connection held by
 * "requests", the readiness probe's group ({@code /q/health/group/database}) and {@code /q/health/ready} still answer
 * UP, within the 2 s bound, because the database answers. For the test the pool is made small and given production's
 * acquisition timeout (20 s), so a probe that borrowed from the pool would wait out the check's 2 s and report DOWN:
 * under load, every replica would go unready at once.
 */
@QuarkusTest
public class DatabaseReadinessPoolExhaustedTest {

    static final long BOUND_MILLIS = 2000;

    @Inject
    AgroalConnectionFactory connectionFactory;

    @Inject
    @DataSource("postgresql")
    AgroalDataSource pool;

    @Test
    public void anExhaustedPoolIsUpWithinTheBound() throws Exception {
        AgroalConnectionPoolConfiguration poolConfig = pool.getConfiguration().connectionPoolConfiguration();
        int maxSize = poolConfig.maxSize();
        Duration acquisitionTimeout = poolConfig.acquisitionTimeout();
        ExecutorService requests = Executors.newCachedThreadPool();
        List<Connection> held = new ArrayList<>();
        Future<Connection> waiting = null;
        try {
            // Agroal applies both at run time
            poolConfig.setMaxSize(3);
            poolConfig.setAcquisitionTimeout(Duration.ofSeconds(20));

            // take connections until the pool makes a request wait
            for (int i = 0; i < maxSize + 1 && waiting == null; i++) {
                Future<Connection> f = requests.submit(() -> connectionFactory.getConnection(null));
                try {
                    held.add(f.get(1, TimeUnit.SECONDS));
                } catch (TimeoutException e) {
                    waiting = f;
                }
            }
            assertNotNull(waiting, "the pool is exhausted: a further request waits for a connection");

            long start = System.nanoTime();
            given().get("/q/health/group/" + DatabaseReadinessCheck.GROUP).then()
                    .statusCode(200)
                    .body("status", equalTo("UP"))
                    .body("checks[0].name", equalTo("database"))
                    .body("checks[0].status", equalTo("UP"));
            long millis = (System.nanoTime() - start) / 1_000_000;
            assertTrue(millis < BOUND_MILLIS, "the readiness probe's group answered in " + millis + " ms");

            start = System.nanoTime();
            given().get("/q/health/ready").then()
                    .statusCode(200)
                    .body("checks.find { it.name == 'database' }.status", equalTo("UP"));
            millis = (System.nanoTime() - start) / 1_000_000;
            assertTrue(millis < BOUND_MILLIS, "readiness answered in " + millis + " ms");
            assertFalse(waiting.isDone(), "the pool was still exhausted when readiness answered");
        } finally {
            for (Connection c : held) {
                connectionFactory.release(c, null);
            }
            if (waiting != null) {
                try {
                    connectionFactory.release(waiting.get(30, TimeUnit.SECONDS), null);
                } catch (ExecutionException ignored) {
                    // it timed out before a connection was returned
                }
            }
            requests.shutdownNow();
            poolConfig.setMaxSize(maxSize);
            poolConfig.setAcquisitionTimeout(acquisitionTimeout);
        }
    }
}
