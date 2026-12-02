package org.vcell.api.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.SignInWatch;

import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.server.InteractiveClientServerContext;

/**
 * Review of #2390, 3: a session whose v2 calls get 401 (its sign-in lost while the v0 heartbeat may still succeed) is
 * not kept "connected": the desktop disconnects without automatic reconnects (which would reuse the lost sign-in)
 * and asks the user, once, to log in again, however many calls fail.
 */
@Tag("Fast")
public class SignInLostTest {

    @Test
    public void aLostSignInDisconnectsAndPromptsOnce() {
        List<String> warnings = new ArrayList<>();
        InteractiveClientServerContext requester = new InteractiveClientServerContext() {
            @Override
            public void showErrorDialog(String errorMessage) {
                warnings.add("error: " + errorMessage);
            }

            @Override
            public void showWarningDialog(String warningMessage) {
                warnings.add(warningMessage);
            }

            @Override
            public void clearConnectWarning() {
            }

            @Override
            public void showConnectWarning(String message) {
                warnings.add("connect: " + message);
            }
        };
        ClientServerManager csm = new ClientServerManager(null, ClientServerInfo.createRemoteServerInfo("localhost", 1, "/api/v0", "owner"), null, null);
        SignInWatch watch = new SignInWatch();
        csm.watchSignIn(watch, () -> csm.signInLost(requester));

        for (int i = 0; i < 4; i++) {
            watch.lost("401 from /api/v2 (call " + i + ")");   // the status poll, the event poll, a dialog ...
        }

        assertEquals(List.of(ClientServerManager.SIGN_IN_LOST_MESSAGE), warnings, "asked once to log in again");
        assertEquals(ConnectionStatus.NOT_CONNECTED, csm.getConnectionStatus().getStatus(),
                "not left connected with every v2 feature failing, and not reconnecting on its own");

        // re-review of #2390, 1: Server > Reconnect connects without signing in again; the watch is re-armed by the
        // connect, so a later lost sign-in is reported (once) again
        csm.connected();
        watch.lost("401 from /api/v2 after a reconnect");
        watch.lost("401 from /api/v2 after a reconnect, again");
        assertEquals(List.of(ClientServerManager.SIGN_IN_LOST_MESSAGE, ClientServerManager.SIGN_IN_LOST_MESSAGE), warnings);
    }
}
