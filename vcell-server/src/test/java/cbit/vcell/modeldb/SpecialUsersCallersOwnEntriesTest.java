package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.TreeMap;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
import org.vcell.util.document.User;

/**
 * RPC B1 {@code getSpecialUsers} answers the caller's own entries only (docs/api-v2-identity-events-design.md ID-3,
 * {@link DbDriver#onlyEntriesOf}, used by the RPC handler {@code RestDatabaseService.getSpecialUsers}), and every desktop that reads it
 * decides the same as with the whole table. The desktop's two callers (master, 8.1.9.03 and 7.7.0.73 alike:
 * {@code SimulationWorkspace.runSimulations} and {@code SolverTaskDescriptionAdvancedPanel}) ask exactly
 * {@link #desktopIsPowerUser}.
 */
@Tag("Fast")
public class SpecialUsersCallersOwnEntriesTest {

    static final User ADMIN = new User("Administrator", new KeyValue("2"));
    static final User POWER = new User("powerUser", new KeyValue("20"));
    static final User EDITOR = new User("editor", new KeyValue("21"));
    static final User NOBODY = new User("nobody", new KeyValue("22"));

    /** The whole table, as {@link DbDriver#getSpecialUsers} builds it (inner maps ordered by user name). */
    static TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> wholeTable() {
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> all = new TreeMap<>();
        put(all, SPECIAL_CLAIM.admins, ADMIN, null);
        put(all, SPECIAL_CLAIM.powerUsers, ADMIN, null);
        put(all, SPECIAL_CLAIM.powerUsers, POWER, "long runs, 2026");
        put(all, SPECIAL_CLAIM.publicationEditors, ADMIN, null);
        put(all, SPECIAL_CLAIM.publicationEditors, EDITOR, "curator");
        put(all, SPECIAL_CLAIM.vcellSupport, ADMIN, null);
        return all;
    }

    static void put(TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> all, SPECIAL_CLAIM claim, User user, String detail) {
        all.computeIfAbsent(claim, c -> new TreeMap<>(new User.UserNameComparator())).put(user, detail);
    }

    /** The desktop's whole use of the answer (the login user as the desktop holds it: name and key). */
    static boolean desktopIsPowerUser(TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> specialUsers, User loginUser) {
        TreeMap<User, String> powerUsers = specialUsers.get(SPECIAL_CLAIM.powerUsers);
        return powerUsers != null && powerUsers.containsKey(loginUser);
    }

    @Test
    public void onlyTheCallersRowsAreAnswered() {
        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> power = DbDriver.onlyEntriesOf(wholeTable(), POWER);
        assertEquals(List.of(SPECIAL_CLAIM.powerUsers), List.copyOf(power.keySet()));
        assertEquals(1, power.get(SPECIAL_CLAIM.powerUsers).size());
        assertEquals("long runs, 2026", power.get(SPECIAL_CLAIM.powerUsers).get(POWER), "the caller's own detail is kept");

        TreeMap<SPECIAL_CLAIM, TreeMap<User, String>> admin = DbDriver.onlyEntriesOf(wholeTable(), ADMIN);
        assertEquals(List.of(SPECIAL_CLAIM.values()), List.copyOf(admin.keySet()), "every claim the caller holds");
        for (TreeMap<User, String> holders : admin.values()) {
            assertEquals(List.of(ADMIN), List.copyOf(holders.keySet()), "no other user under any claim");
        }

        assertTrue(DbDriver.onlyEntriesOf(wholeTable(), NOBODY).isEmpty(), "no claims, no entries");
        assertTrue(DbDriver.onlyEntriesOf(wholeTable(), null).isEmpty(), "no caller, no entries");
        assertTrue(DbDriver.onlyEntriesOf(wholeTable(), new User("powerUser", null)).isEmpty(), "matched by key, not by name");
        assertTrue(DbDriver.onlyEntriesOf(null, POWER).isEmpty());
    }

    /** The narrowed answer keeps the same type and ordering, so released desktops read it as before. */
    @Test
    public void theAnswerKeepsItsShape() {
        TreeMap<User, String> holders = DbDriver.onlyEntriesOf(wholeTable(), POWER).get(SPECIAL_CLAIM.powerUsers);
        assertTrue(holders.comparator() instanceof User.UserNameComparator);
    }

    /** For every user, the desktop's decision on the narrowed answer is its decision on the whole table. */
    @Test
    public void everyDesktopDecidesAsBefore() {
        for (User login : new User[]{ADMIN, POWER, EDITOR, NOBODY}) {
            // the desktop's User for the signed-in user: same name and key, another instance
            User desktopUser = new User(login.getName(), new KeyValue(login.getID().toString()));
            assertEquals(desktopIsPowerUser(wholeTable(), desktopUser),
                    desktopIsPowerUser(DbDriver.onlyEntriesOf(wholeTable(), login), desktopUser), login.getName());
            for (SPECIAL_CLAIM claim : SPECIAL_CLAIM.values()) {
                TreeMap<User, String> before = wholeTable().get(claim);
                TreeMap<User, String> after = DbDriver.onlyEntriesOf(wholeTable(), login).get(claim);
                assertEquals(before != null && before.containsKey(desktopUser), after != null && after.containsKey(desktopUser),
                        login.getName() + " " + claim);
            }
        }
        // the control: the decision is not constant, so the comparison above can fail
        assertTrue(desktopIsPowerUser(DbDriver.onlyEntriesOf(wholeTable(), POWER), POWER));
        assertTrue(!desktopIsPowerUser(DbDriver.onlyEntriesOf(wholeTable(), EDITOR), EDITOR));
    }
}
