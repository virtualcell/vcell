package org.vcell.api.messaging;

import java.time.Duration;
import java.util.Set;
import java.util.TreeMap;

import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.users.MyAccount;
import org.vcell.api.mapping.users.MyAccountMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
import org.vcell.util.document.User;

/**
 * The desktop's identity facade over {@code GET /api/v2/users/me} (docs/api-v2-identity-events-design.md §6, build
 * step 3; plan §5.1.1 rows G8 and G9), behind the switch {@value #PROPERTY} (default off: RPC B1 and the legacy token,
 * as before).
 * <ul>
 *   <li><b>The connection's user</b> (name and key) comes from {@code users/me} (ID-6), not from the legacy token. The
 *   legacy token is then requested only when an RPC or a v0 {@code /events} read needs it, so a session whose groups
 *   are all on {@code /api/v2} never asks for it.</li>
 *   <li><b>{@code getSpecialUsers}</b> (RPC B1) answers from {@code users/me}'s roles: a map holding <em>only the
 *   caller</em>, under each claim the caller holds, with a {@code null} detail. Both callers only test the caller's
 *   membership, so they behave as before. Read on each call (as the RPC was), with a {@value #READ_TIMEOUT_SECONDS} s
 *   read timeout; a failure throws, which both callers treat as "not a power user". Not signed in: an empty map with
 *   no request.</li>
 * </ul>
 * No RPC fallback (D-25).
 */
public final class IdentityV2 {

    /** The identity switch: true, the user key and the roles come from {@code users/me}; false (default), from RPC. */
    public static final String PROPERTY = "vcell.desktop.identityV2";

    static final long READ_TIMEOUT_SECONDS = 15;

    private IdentityV2() {
    }

    /** The identity switch, read on every call (the installer's vmoptions set it). */
    public static boolean fromProperty() {
        return Boolean.parseBoolean(System.getProperty(PROPERTY, "false"));
    }

    /** {@code GET /api/v2/users/me}. */
    @FunctionalInterface
    public interface MyAccountSource {
        MyAccount read() throws ApiException;

        static MyAccountSource of(VCellApiClient client) {
            return () -> client.getUsersAccountsApi(Duration.ofSeconds(READ_TIMEOUT_SECONDS)).getMyAccount();
        }
    }

    /**
     * The signed-in VCell user (name and key) of this login.
     *
     * @throws IllegalStateException when the login is not linked to a VCell account (sign-in links it first)
     */
    public static User connectionUser(MyAccount account) {
        if (account == null || !account.linked() || account.userName() == null || account.userId() == null) {
            throw new IllegalStateException("this login is not linked to a VCell account");
        }
        return new User(account.userName(), new KeyValue(account.userId()));
    }

    /**
     * RPC B1's answer, narrowed to the caller (as the server narrows it since #2508): each claim the caller holds maps
     * the caller to a null detail. A login that is not linked holds none.
     */
    public static TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> specialUsers(MyAccount account) {
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> answer = new TreeMap<>();
        if (account == null || !account.linked()) {
            return answer;
        }
        User caller = connectionUser(account);
        Set<SPECIAL_CLAIM> claims = MyAccountMapper.toDomain(account.roles());
        for (SPECIAL_CLAIM claim : claims) {
            TreeMap<User, String> users = new TreeMap<>(new User.UserNameComparator());
            users.put(caller, null);
            answer.put(claim, users);
        }
        return answer;
    }
}
