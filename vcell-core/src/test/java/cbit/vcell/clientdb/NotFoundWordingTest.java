package cbit.vcell.clientdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.client.server.AsyncMessageManagerInterface;
import cbit.vcell.server.SessionManager;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.simdata.VCDataManager;

/**
 * A document the server answers "not found" for (it does not exist, or the caller may not read it) is reported as the
 * anonymous-access design §4.3 says: not signed in, that signing in may open it; signed in, not shared.
 */
@Tag("Fast")
public class NotFoundWordingTest {

    private static ClientDocumentManager documentManager(User user) {
        UserMetaDbServer db = (UserMetaDbServer) Proxy.newProxyInstance(UserMetaDbServer.class.getClassLoader(),
                new Class<?>[]{UserMetaDbServer.class}, (proxy, method, args) -> {
                    throw new ObjectNotFoundException("not found");
                });
        return new ClientDocumentManager(new SessionManager() {
            @Override public VCDataManager getVCDataManager() { return null; }
            @Override public User getUser() { return user; }
            @Override public UserMetaDbServer getUserMetaDbServer() { return db; }
            @Override public SimulationController getSimulationController() { return null; }
            @Override public AsyncMessageManagerInterface getAsynchMessageManager() { return null; }
        }, 0L);
    }

    @Test
    public void notSignedInIsToldThatSigningInMayOpenIt() {
        DataAccessException e = assertThrows(DataAccessException.class, () -> documentManager(null).getBioModel(new KeyValue("42")));
        assertEquals("BioModel (id=42): not found, or not public. If it was shared with you, sign in to open it.", e.getMessage());
    }

    @Test
    public void signedInIsToldItIsNotShared() {
        // the control: the same answer, signed in
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> documentManager(new User("me", new KeyValue("1"))).getMathModel(new KeyValue("42")));
        assertEquals("MathModel (id=42): not found, or not shared with you. If it was deleted or its reference is outdated, "
                + "use Server > Reconnect to update document references.", e.getMessage());
    }
}
