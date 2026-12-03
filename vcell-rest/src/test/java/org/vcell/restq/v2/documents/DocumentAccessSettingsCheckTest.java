package org.vcell.restq.v2.documents;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

/**
 * {@code vcell.api.sharing.lock-timeout-seconds} is checked when vcell-rest starts: a value below 1 refuses to start,
 * with a message naming the setting, instead of every replace of a document's access failing (review of #2366). The
 * configured value passes.
 */
@QuarkusTest
public class DocumentAccessSettingsCheckTest {

    @Inject
    DocumentAccessService service;

    @ConfigProperty(name = "vcell.api.sharing.lock-timeout-seconds")
    int configured;

    @Test
    public void aLockTimeoutBelowOneSecondDoesNotStart() {
        try {
            for (int bad : new int[]{0, -5}) {
                IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.checkForTesting(bad));
                assertTrue(e.getMessage().contains("vcell.api.sharing.lock-timeout-seconds"), e.getMessage());
            }
            assertDoesNotThrow(() -> service.checkForTesting(1));
        } finally {
            service.checkForTesting(configured);   // the singleton keeps the configured value for the other tests
        }
        assertDoesNotThrow(() -> DocumentAccessService.checkLockTimeout(configured));
    }
}
