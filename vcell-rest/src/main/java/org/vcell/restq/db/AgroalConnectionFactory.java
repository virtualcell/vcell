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
     */
    public Connection openUnpooledConnection() throws SQLException {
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
        Connection connection = driver.connect(cf.jdbcUrl(), properties);
        if (connection == null) {
            throw new SQLException("the JDBC driver does not accept the data source's URL");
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
