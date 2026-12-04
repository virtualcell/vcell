package org.vcell.restq.db;

import io.agroal.api.AgroalDataSource;
import io.agroal.api.configuration.AgroalConnectionFactoryConfiguration;
import io.agroal.api.security.AgroalSecurityProvider;
import io.quarkus.agroal.DataSource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

@ApplicationScoped
public class AgroalConnectionFactory implements ConnectionFactory {


    @Inject
    @DataSource("oracle")
    AgroalDataSource oracle_ds;

    @Inject
    @DataSource("postgresql")
    AgroalDataSource postgresql_ds;

    @ConfigProperty(name = "quarkus.profile")
    String activeProfile;


    public AgroalConnectionFactory() {
    }

    @Override
    public void close() {
    }

    @Override
    public void failed(Connection con, Object lock) {
    }

    @Override
    public Connection getConnection(Object lock) throws SQLException {
        if (usePostgresql()) {
            Connection conn = postgresql_ds.getConnection();
            conn.setAutoCommit(false);
            return conn;
        } else {
            Connection conn = oracle_ds.getConnection();
            conn.setAutoCommit(false);
            return conn;
        }
    }

    /**
     * A new connection to the application's database, <b>outside the pool</b>: the same driver, URL, JDBC
     * properties and credentials the pool uses, but it neither waits for nor takes one of the pool's connections.
     * For the readiness check ({@link org.vcell.restq.health.DatabaseReadinessCheck}), which must answer while
     * requests hold every pooled connection. The caller closes it.
     *
     * <p>Unlike a pooled connection, nothing else bounds it (the pool's acquisition timeout does not apply), so it
     * carries its own driver timeouts ({@link #withProbeTimeouts}): connecting, logging on and every later read end
     * within {@code timeout}, also when the database accepts TCP and then never answers.
     */
    public Connection openUnpooledConnection(Duration timeout) throws SQLException {
        AgroalDataSource ds = usePostgresql() ? postgresql_ds : oracle_ds;
        AgroalConnectionFactoryConfiguration cf = ds.getConfiguration().connectionPoolConfiguration().connectionFactoryConfiguration();
        Driver driver;
        if (cf.connectionProviderClass() == null) {
            driver = DriverManager.getDriver(cf.jdbcUrl());
        } else {
            try {
                driver = cf.connectionProviderClass().asSubclass(Driver.class).getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | ClassCastException e) {
                throw new SQLException("cannot create the JDBC driver " + cf.connectionProviderClass().getName(), e);
            }
        }
        Properties properties = new Properties();
        properties.putAll(cf.jdbcProperties());
        List<Object> security = new ArrayList<>();
        security.add(cf.principal());
        security.addAll(cf.credentials());
        for (Object o : security) {
            properties.putAll(securityProperties(cf.securityProviders(), o));
        }
        return connect(driver, cf.jdbcUrl(), withProbeTimeouts(properties, getDatabaseSyntax(), timeout), timeout);
    }

    /**
     * {@code properties} with the driver's own timeouts all set to {@code timeout}: for PostgreSQL
     * {@code connectTimeout}, {@code loginTimeout} and {@code socketTimeout} (seconds); for Oracle
     * {@code oracle.net.CONNECT_TIMEOUT} (the TCP connect and the logon handshake) and {@code oracle.jdbc.ReadTimeout}
     * (every read), in milliseconds. A timeout of less than a second is rounded up to one.
     */
    public static Properties withProbeTimeouts(Properties properties, DatabaseSyntax syntax, Duration timeout) {
        long millis = Math.max(1000, timeout.toMillis());
        Properties p = new Properties();
        p.putAll(properties);
        switch (syntax) {
            case POSTGRES -> {
                String seconds = String.valueOf((millis + 999) / 1000);
                p.setProperty("connectTimeout", seconds);
                p.setProperty("loginTimeout", seconds);
                p.setProperty("socketTimeout", seconds);
            }
            case ORACLE -> {
                p.setProperty("oracle.net.CONNECT_TIMEOUT", String.valueOf(millis));
                p.setProperty("oracle.jdbc.ReadTimeout", String.valueOf(millis));
            }
        }
        return p;
    }

    /**
     * Connects with {@code driver} and sets the connection's network timeout to {@code timeout}, so no later call on
     * it (a validation, a close) waits longer on the network.
     */
    public static Connection connect(Driver driver, String url, Properties properties, Duration timeout) throws SQLException {
        Connection connection = driver.connect(url, properties);
        if (connection == null) {
            throw new SQLException("the JDBC driver does not accept the data source's URL");
        }
        try {
            connection.setNetworkTimeout(Runnable::run, (int) Math.min(Integer.MAX_VALUE, Math.max(1000, timeout.toMillis())));
        } catch (SQLException | RuntimeException e) {
            try {
                connection.abort(Runnable::run);
            } catch (SQLException | RuntimeException ignored) {
                // dropped either way
            }
            throw e;
        }
        return connection;
    }

    /** As Agroal's own connection factory does: the first security provider that understands the object. */
    private static Properties securityProperties(Iterable<AgroalSecurityProvider> providers, Object securityObject) {
        if (securityObject != null) {
            for (AgroalSecurityProvider provider : providers) {
                Properties p = provider.getSecurityProperties(securityObject);
                if (p != null) {
                    return p;
                }
            }
        }
        return new Properties();
    }

    @Override
    public void release(Connection con, Object lock) throws SQLException {
        con.close();
    }

    @Override
    public KeyFactory getKeyFactory() {
        if (usePostgresql()) {
            return new PostgresKeyFactory();
        }else{
            return new OracleKeyFactory();
        }
    }

    private boolean usePostgresql() {
        switch (activeProfile) {
            case "test", "dev": {
                return true;
            }
            case "prod": {
                return false;
            }
            default: {
                throw new IllegalStateException("Unexpected value: " + activeProfile);
            }
        }
    }

    @Override
    public DatabaseSyntax getDatabaseSyntax() {
        if (usePostgresql()) {
            return DatabaseSyntax.POSTGRES;
        } else {
            return DatabaseSyntax.ORACLE;
        }
    }
}
