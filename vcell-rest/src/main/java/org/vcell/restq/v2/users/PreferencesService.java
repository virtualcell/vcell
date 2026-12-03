package org.vcell.restq.v2.users;

import cbit.vcell.modeldb.DatabaseServerImpl;
import jakarta.enterprise.context.ApplicationScoped;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.Preference;
import org.vcell.util.document.User;

/**
 * A user's stored preferences, through the same server code the legacy RPC methods B11
 * ({@code getPreferences}) and B23 ({@code replacePreferences}) use, so both paths read and write the
 * same rows ({@code vc_userpref}).
 */
@ApplicationScoped
public class PreferencesService {

    private final DatabaseServerImpl databaseServerImpl;

    public PreferencesService(AgroalConnectionFactory agroalConnectionFactory) throws DataAccessException {
        this.databaseServerImpl = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    public Preference[] getPreferences(User user) throws DataAccessException {
        return databaseServerImpl.getPreferences(user);
    }

    /** Replaces all of the user's preferences in one transaction. */
    public void replacePreferences(User user, Preference[] preferences) throws DataAccessException {
        databaseServerImpl.replacePreferences(user, preferences);
    }
}
