package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** {@link FieldReadSettingsCheck}: vcell-rest refuses to start with contradictory field read timeouts. */
@Tag("Fast")
public class FieldReadSettingsCheckTest {

    @Test
    public void theDefaultsPass() {
        // application.properties: timeout 30s, unwritten-timeout 60s, write-timeout 5m
        assertDoesNotThrow(() -> FieldReadSettingsCheck.check(Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofMinutes(5)));
        assertDoesNotThrow(() -> FieldReadSettingsCheck.check(Duration.ofSeconds(30), Duration.ofSeconds(40), Duration.ofMinutes(5)),
                "exactly the worker timeout plus the margin");
    }

    @Test
    public void anUnwrittenTimeoutWithinTheWorkerTimeoutAndMarginIsRefused() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FieldReadSettingsCheck.check(Duration.ofSeconds(30), Duration.ofSeconds(39), Duration.ofMinutes(5)));
        assertTrue(e.getMessage().contains("vcell.api.data.unwritten-timeout"));
        assertThrows(IllegalStateException.class,
                () -> FieldReadSettingsCheck.check(Duration.ofSeconds(60), Duration.ofSeconds(60), Duration.ofMinutes(5)));
    }

    @Test
    public void anUnwrittenTimeoutOverTheWriteTimeoutIsRefused() {
        assertThrows(IllegalStateException.class,
                () -> FieldReadSettingsCheck.check(Duration.ofSeconds(30), Duration.ofMinutes(6), Duration.ofMinutes(5)));
    }
}
