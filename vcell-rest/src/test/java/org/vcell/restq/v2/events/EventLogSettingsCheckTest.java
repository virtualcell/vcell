package org.vcell.restq.v2.events;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

/**
 * The event log's read retention must stay at least a minute under the cleanup's (review of #2340, finding 1): the
 * shipped defaults satisfy it, and the startup observer refuses an inverted configuration. Negative control (recorded in
 * the PR): with the check removed from the startup observer, the inverted configuration "starts" and this test fails.
 */
@QuarkusTest
public class EventLogSettingsCheckTest {

    @Inject
    EventLogSettingsCheck settingsCheck;

    @ConfigProperty(name = "vcell.eventlog.retention")
    Duration readRetention;

    @ConfigProperty(name = "vcell.eventlog.cleanup.retention")
    Duration cleanupRetention;

    @Test
    public void theDefaultsKeepTheMargin() {
        assertEquals(Duration.ofHours(24), cleanupRetention);
        assertEquals(Duration.ofHours(23).plusMinutes(59), readRetention);
        assertDoesNotThrow(() -> EventLogSettingsCheck.check(readRetention, cleanupRetention));
    }

    @Test
    public void anInvertedConfigurationDoesNotStart() {
        // the startup observer itself, with the settings it would read
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> settingsCheck.checkForTesting(Duration.ofHours(24), Duration.ofHours(24)));
        assertTrue(e.getMessage().contains("vcell.eventlog.retention"), e.getMessage());
        assertThrows(IllegalStateException.class,
                () -> settingsCheck.checkForTesting(Duration.ofHours(48), Duration.ofHours(24)));
        assertThrows(IllegalStateException.class,
                () -> settingsCheck.checkForTesting(Duration.ofHours(24).minusSeconds(59), Duration.ofHours(24)));
        assertDoesNotThrow(() -> settingsCheck.checkForTesting(Duration.ofHours(23).plusMinutes(59), Duration.ofHours(24)));
        settingsCheck.checkForTesting(readRetention, cleanupRetention);   // restore
    }
}
