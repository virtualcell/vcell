package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.Preference;

/**
 * A guest's local preferences file (#2387 AA-10): missing means the defaults; an entry no preference can hold, or a
 * file that cannot be read, is left out with a log line instead of failing the guest's login (re-review of #2390, 7).
 */
@Tag("Fast")
public class LocalPreferencesStoreTest {

    @TempDir
    Path home;

    @Test
    public void aMissingFileIsTheDefaults() {
        assertArrayEquals(new Preference[0], new LocalPreferencesStore(home.resolve("none.properties").toFile()).read());
    }

    @Test
    public void anEntryNoPreferenceCanHoldIsLeftOut() throws Exception {
        Path file = home.resolve(LocalPreferencesStore.FILE_NAME);
        Files.writeString(file, "WARN3=false\n" + "K".repeat(300) + "=too long a key\n");
        Preference[] read = new LocalPreferencesStore(file.toFile()).read();
        assertEquals(1, read.length);
        assertEquals("WARN3", read[0].getKey());
    }

    @Test
    public void aMalformedFileIsTheDefaults() throws Exception {
        Path file = home.resolve(LocalPreferencesStore.FILE_NAME);
        Files.writeString(file, "WARN3=\\uZZZZ\n");   // a malformed unicode escape: Properties.load refuses it
        assertArrayEquals(new Preference[0], new LocalPreferencesStore(file.toFile()).read());
    }
}
