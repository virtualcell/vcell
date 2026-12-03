package cbit.vcell.client.server;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.Preference;

/**
 * Re-review of #2390, 7: a saved preference this version cannot read (a hand-edited local guest preferences file,
 * say) is left out, with its default kept, instead of failing the login.
 */
@Tag("Fast")
public class UserPreferencesResetTest {

    @Test
    public void unreadableEntriesAreLeftOutAndTheRestApplied() {
        UserPreferences preferences = new UserPreferences(null);
        assertDoesNotThrow(() -> preferences.resetFromSaved(new Preference[]{
                new Preference("WARNnot-a-number", "false"),
                new Preference("GEN_PREF?", "x"),
                new Preference("WARN0", "false")}));
        assertFalse(preferences.getShowWarning(0), "the readable entry is applied");
        assertTrue(preferences.getShowWarning(1), "the default stays where nothing readable was saved");
    }
}
