package org.vcell.api.mapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.vcell.api.mapping.documents.ReferencingDocumentQueryMapper;
import org.vcell.api.mapping.events.EventCursor;
import org.vcell.api.mapping.simulations.SimulationJobQueryMapper;
import org.vcell.util.document.KeyValue;

import cbit.vcell.server.SimulationJobQuery;

/**
 * The cursors' position text is ASCII whatever the JVM's default locale: a server whose default locale formats numbers
 * with other digits (here Thai, {@code th-TH-u-nu-thai}) still writes, and reads back, the fixed-width form, so its
 * cursors open on every replica.
 */
@Tag("Fast")
// Sets the JVM-wide default locale, which every String.format/NumberFormat in the process reads. A ResourceLock
// protects only from tests that take the same lock, and the code that reads the default locale is everywhere:
// fixture readers running alongside wrote HDF5 dataset paths ("time" + six Thai zeros) and failed with "no simResults"
// (DatasetInfoMeshTest, MeshMapperTest, FieldValuesMapperTest). Isolated runs this class with nothing else.
@Isolated("sets the JVM's default locale")
public class CursorTextLocaleTest {

    private static final Locale THAI_DIGITS = Locale.forLanguageTag("th-TH-u-nu-thai");

    @Test
    public void cursorTextIsAsciiUnderALocaleWithOtherDigits() {
        Locale saved = Locale.getDefault();
        Locale savedFormat = Locale.getDefault(Locale.Category.FORMAT);
        Locale.setDefault(THAI_DIGITS);
        try {
            // the premise: this locale's default formatting does not write ASCII digits
            assertNotEquals("0000000000000000042", String.format("%019d", 42L), "the locale really changes digits");

            LocalDateTime t = LocalDateTime.of(2026, 3, 8, 2, 30, 0, 123_456_000);
            SimulationJobQuery.Position job = new SimulationJobQuery.Position(t, new KeyValue("987654321"));
            ReferencingDocumentQueryMapper.Position ref = new ReferencingDocumentQueryMapper.Position(t, 201234567L, 0L);
            Instant issued = Instant.parse("2026-12-01T06:00:05.123Z");
            List<String> texts = List.of(SimulationJobQueryMapper.encodeCursor(job), ReferencingDocumentQueryMapper.encodeCursor(ref),
                    EventCursor.encode(123456789L, issued));
            assertEquals("j2|2026-03-08T02:30:00.123456|0000000000987654321", texts.get(0));
            assertEquals("r1|2026-03-08T02:30:00.123456|0000000000201234567|0000000000000000000", texts.get(1));
            assertEquals("v2|0000000000123456789|0000001796104805123", texts.get(2));
            for (String text : texts) {
                assertTrue(text.chars().allMatch(c -> c < 128), "ASCII: " + text);
            }
            assertEquals(job, SimulationJobQueryMapper.decodeCursor(texts.get(0)));
            assertEquals(ref, ReferencingDocumentQueryMapper.decodeCursor(texts.get(1)));
            assertEquals(new EventCursor.Position(123456789L, issued), EventCursor.decode(texts.get(2)));
        } finally {
            Locale.setDefault(saved);
            Locale.setDefault(Locale.Category.FORMAT, savedFormat);
        }
    }
}
