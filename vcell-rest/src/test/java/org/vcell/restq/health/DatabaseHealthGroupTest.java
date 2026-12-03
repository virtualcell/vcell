package org.vcell.restq.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import io.quarkus.test.junit.QuarkusMock;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;
import org.vcell.db.DatabaseSyntax;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * The readiness probe's health group, {@code /q/health/group/database} (DM-23): the database check and nothing else
 * (not simulation storage, not the broker), UP with the test database and DOWN when the data source fails, while
 * {@code /q/health/ready} and {@code /q/health/live} are unchanged.
 */
@QuarkusTest
public class DatabaseHealthGroupTest {

    private static final String GROUP_PATH = "/q/health/group/" + DatabaseReadinessCheck.GROUP;

    @Test
    public void theGroupIsTheDatabaseCheckAloneAndUp() {
        given().get(GROUP_PATH).then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.name", equalTo(List.of("database")))
                .body("checks[0].status", equalTo("UP"))
                .body("checks[0].data.kind", equalTo("postgres"));
    }

    @Test
    public void readinessAndLivenessAreUnchanged() {
        given().get("/q/health/ready").then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks.name", containsInAnyOrder("database", "simulation-storage"));
        given().get("/q/health/live").then().statusCode(200)
                .body("status", equalTo("UP"))
                .body("checks", equalTo(List.of()));
    }

    @Test
    public void theGroupIsDownWhenTheDataSourceFails() {
        QuarkusMock.installMockForType(new FailingConnectionFactory(), AgroalConnectionFactory.class);
        given().get(GROUP_PATH).then().statusCode(503)
                .body("status", equalTo("DOWN"))
                .body("checks.name", equalTo(List.of("database")))
                .body("checks[0].data.error", equalTo("SQLException"));
        given().get("/q/health/ready").then().statusCode(503)
                .body("status", equalTo("DOWN"))
                .body("checks.find { it.name == 'database' }.status", equalTo("DOWN"))
                .body("checks.find { it.name == 'simulation-storage' }.status", equalTo("UP"));
    }

    /** A data source that cannot hand out a connection, as when the database is unreachable. */
    static final class FailingConnectionFactory extends AgroalConnectionFactory {
        @Override
        public Connection getConnection(Object lock) throws SQLException {
            throw new SQLException("the database is unreachable (test)");
        }

        @Override
        public DatabaseSyntax getDatabaseSyntax() {
            return DatabaseSyntax.POSTGRES;
        }
    }
}
