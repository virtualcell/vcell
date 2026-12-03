package org.vcell.api.mapping.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.meta.Capabilities;

/** DB-free tests for {@link CapabilitiesMapper} (docs/api-style-guide.md §2.1 rule 4, §3.1.5). */
@Tag("Fast")
public class CapabilitiesMapperTest {

    @Test
    public void listsComeOutSortedWithoutDuplicates() {
        Capabilities c = CapabilitiesMapper.toDto("Rel_Version_8.3.5_build_02",
                List.of("data", "core", "core"), List.of("users.preferences", "simulations.runs", "users.preferences"));
        assertEquals(new Capabilities("Rel_Version_8.3.5_build_02", List.of("core", "data"),
                List.of("simulations.runs", "users.preferences")), c);
    }

    @Test
    public void aBlankVersionIsReportedAsNull() {
        assertNull(CapabilitiesMapper.toDto(null, List.of("core"), List.of()).serverVersion());
        assertNull(CapabilitiesMapper.toDto("  ", List.of("core"), List.of()).serverVersion());
        assertEquals("8.0.0", CapabilitiesMapper.toDto(" 8.0.0 ", List.of("core"), List.of()).serverVersion());
    }

    @Test
    public void theRecordsConstantsAreValidIdentifiers() {
        for (String id : List.of(Capabilities.AREA_CORE, Capabilities.AREA_DATA, Capabilities.FEATURE_USERS_PREFERENCES)) {
            assertTrue(CapabilitiesMapper.IDENTIFIER.matcher(id).matches(), id);
        }
    }

    @Test
    public void anInvalidIdentifierIsRefused() {
        for (String bad : Arrays.asList("Core", "users_preferences", "users.", ".users", "users..preferences", "a b", "", null)) {
            assertThrows(IllegalArgumentException.class,
                    () -> CapabilitiesMapper.toDto("8.0.0", Arrays.asList("core", bad), List.of()), String.valueOf(bad));
        }
    }

    @Test
    public void kebabCaseAndNamespacedIdentifiersAreAccepted() {
        Capabilities c = CapabilitiesMapper.toDto("8.0.0", List.of("core"), List.of("field-data.info", "users.preferences"));
        assertEquals(List.of("field-data.info", "users.preferences"), c.featureGroups());
    }

    @Test
    public void theRecordAnswersAreaAndFeatureGroupQuestions() {
        Capabilities c = CapabilitiesMapper.toDto("8.0.0", List.of("core"), List.of(Capabilities.FEATURE_USERS_PREFERENCES));
        assertTrue(c.servesArea(Capabilities.AREA_CORE));
        assertFalse(c.servesArea(Capabilities.AREA_DATA));
        assertTrue(c.offersFeatureGroup("users.preferences"));
        assertFalse(c.offersFeatureGroup("simulations.runs"));
        // a client reading an answer with absent lists (null, style guide §2.2 rule 2) gets "no", not an exception
        assertFalse(new Capabilities(null, null, null).servesArea(Capabilities.AREA_CORE));
        assertFalse(new Capabilities(null, null, null).offersFeatureGroup(Capabilities.FEATURE_USERS_PREFERENCES));
    }
}
