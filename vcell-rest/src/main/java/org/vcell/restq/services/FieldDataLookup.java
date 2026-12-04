package org.vcell.restq.services;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Vector;

import java.sql.Connection;
import java.sql.SQLException;

import cbit.vcell.field.FieldDataAllDBEntries;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.FieldDataDbDriver;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.ExternalDataIdentifierService;
import com.google.inject.Guice;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * Installs, at startup, the field data lookup {@code DataSetControllerImpl} resolves a {@code vcField(...)} call's
 * name with (its static {@code extDataIDService}, a Guice static injection): the results' owner's field data
 * identifiers, read through vcell-rest's database ({@link AgroalConnectionFactory}, {@link DatabaseServerImpl}, as
 * {@link FieldDataService} reads them). Without it every read of a function stored with the results that uses field
 * data failed: {@code GET …/field-values} and {@code POST …/field-values/query} answered {@code 500}
 * (docs/api-v2-field-values-mesh-design.md §9 row 7, "Found on the way" (a)), and so did the exporter's and
 * {@code /api/v1}'s reads of such a function in this process.
 *
 * <p>Process-wide: every {@code DataSetControllerImpl} in the process uses it, in every pod whatever its API areas
 * ({@code rest-data} serves the data area and reads the same database for access).
 *
 * <p><b>Access.</b> The lookup is by the <i>results' owner</i> ({@code DataSetControllerImpl} passes the data set's
 * owner), never by the caller, exactly as RPC's data service: the caller's access was decided on the simulation before
 * anything is read, and a function stored with the results reads only its owner's field data. A query's own functions
 * cannot call {@code vcField} ({@code ClientFunctions}), so a caller cannot name field data.
 */
@ApplicationScoped
public class FieldDataLookup {
    private static final Logger lg = LogManager.getLogger(FieldDataLookup.class);

    @Inject
    AgroalConnectionFactory connectionFactory;

    void install(@Observes StartupEvent event) throws DataAccessException {
        install(new OwnersFieldData(new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory())));
        lg.info("installed the field data lookup of DataSetControllerImpl");
    }

    /**
     * The field data set with this key (its owner and name, from {@code vc_externaldata}), or null when there is none.
     * Decides nothing about access: {@code /api/v2}'s field data endpoints call it only after
     * {@code AccessPolicy.canReadFieldData} allowed the caller (field-values design §9 step 10).
     */
    public ExternalDataIdentifier fieldData(KeyValue key) throws DataAccessException {
        Object lock = new Object();
        Connection con;
        try {
            con = connectionFactory.getConnection(lock);
        } catch (SQLException e) {
            throw new DataAccessException("reading field data " + key + " failed: " + e.getMessage(), e);
        }
        return read(key, () -> FieldDataDbDriver.fieldData(con, key), () -> connectionFactory.release(con, lock));
    }

    /** A statement on a held connection. */
    @FunctionalInterface
    interface Sql<T> {
        T run() throws SQLException;
    }

    /** Releasing a held connection. */
    @FunctionalInterface
    interface Release {
        void run() throws SQLException;
    }

    /**
     * Runs {@code query}, then {@code release}. The query's own error is the one reported: an error releasing the
     * connection after it is added to it as suppressed (a {@code finally} that throws would replace it); an error
     * releasing after a successful query is reported itself.
     */
    static <T> T read(KeyValue key, Sql<T> query, Release release) throws DataAccessException {
        T result;
        try {
            result = query.run();
        } catch (SQLException | RuntimeException e) {
            try {
                release.run();
            } catch (SQLException | RuntimeException releaseError) {
                e.addSuppressed(releaseError);
            }
            if (e instanceof RuntimeException re) {
                throw re;
            }
            throw new DataAccessException("reading field data " + key + " failed: " + e.getMessage(), e);
        }
        try {
            release.run();
        } catch (SQLException e) {
            throw new DataAccessException("releasing the connection after reading field data " + key + " failed: "
                    + e.getMessage(), e);
        }
        return result;
    }

    /** Installs {@code service} as {@code DataSetControllerImpl}'s lookup, through the static injection it declares. */
    static void install(ExternalDataIdentifierService service) {
        Guice.createInjector(binder -> {
            binder.bind(ExternalDataIdentifierService.class).toInstance(service);
            binder.requestStaticInjection(DataSetControllerImpl.class);
        });
    }

    /**
     * One owner's field data identifiers, from the database on each call (as RPC: {@code DataSetControllerImpl} keeps
     * no copy between reads, so a field data set saved or deleted since is seen at once). A plain class: Guice injects
     * the members of an instance it is given, and must find nothing to inject here.
     */
    static final class OwnersFieldData implements ExternalDataIdentifierService {
        private final DatabaseServerImpl databaseServer;

        OwnersFieldData(DatabaseServerImpl databaseServer) {
            this.databaseServer = databaseServer;
        }

        @Override
        public Vector<ExternalDataIdentifier> getExternalDataIdentifiers(User owner) throws DataAccessException {
            FieldDataAllDBEntries entries = databaseServer.getFieldDataIDs(owner);
            return entries == null || entries.ids == null ? new Vector<>() : new Vector<>(Arrays.asList(entries.ids));
        }

        /** Not used: {@code DataSetControllerImpl} asks for one owner's ({@link #getExternalDataIdentifiers(User)}). */
        @Override
        public HashMap<User, Vector<ExternalDataIdentifier>> getAllExternalDataIdentifiers() {
            throw new UnsupportedOperationException("vcell-rest looks up one owner's field data at a time");
        }
    }
}
