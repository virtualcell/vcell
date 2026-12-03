package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.util.document.VersionFlag;

/** DB-free round trips of {@link CurationStatusMapper} (docs/api-v2-database-families-design.md §5.1). */
@Tag("Fast")
public class CurationStatusMapperTest {

    private static final Object[][] PAIRS = {
            {VersionFlag.Current, CurationState.CURRENT},
            {VersionFlag.Archived, CurationState.ARCHIVED},
            {VersionFlag.Published, CurationState.PUBLISHED},
    };

    @Test
    public void everyVersionFlagRoundTrips() {
        for (Object[] p : PAIRS) {
            VersionFlag flag = (VersionFlag) p[0];
            CurationState state = (CurationState) p[1];
            assertEquals(new CurationStatus(state), CurationStatusMapper.toDto(flag), flag.toString());
            assertSame(flag, CurationStatusMapper.toVersionFlag(CurationStatusMapper.toDto(flag)), flag.toString());
        }
    }

    @Test
    public void everyStateTheServerSendsRoundTrips() {
        for (CurationState state : CurationState.values()) {
            if (state != CurationState.UNKNOWN) {
                assertEquals(state, CurationStatusMapper.stateOf(CurationStatusMapper.toVersionFlag(state)), state.value());
            }
        }
    }

    @Test
    public void theRetiredUnreachableFlagReadsAsCurrent() {
        // VersionFlag.fromInt(2), "UNREACHABLE", is stored by very old versions and read as Current
        assertEquals(CurationState.CURRENT, CurationStatusMapper.stateOf(VersionFlag.fromInt(2)));
    }

    @Test
    public void anUnknownOrMissingStateIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CurationStatusMapper.toVersionFlag(CurationState.UNKNOWN));
        assertThrows(IllegalArgumentException.class, () -> CurationStatusMapper.toVersionFlag((CurationState) null));
        assertThrows(IllegalArgumentException.class, () -> CurationStatusMapper.toVersionFlag(new CurationStatus(null)));
        assertThrows(IllegalArgumentException.class, () -> CurationStatusMapper.stateOf(null));
    }

    @Test
    public void aRequestNamesAKnownState() {
        assertEquals(FieldError.REQUIRED, CurationStatusMapper.validateRequest(null).get(0).code());
        assertEquals(FieldError.REQUIRED, CurationStatusMapper.validateRequest(new CurationStatus(null)).get(0).code());
        assertEquals("state", CurationStatusMapper.validateRequest(new CurationStatus(null)).get(0).field());
        assertEquals(FieldError.INVALID_VALUE, CurationStatusMapper.validateRequest(new CurationStatus(CurationState.UNKNOWN)).get(0).code());
        for (CurationState state : new CurationState[]{CurationState.CURRENT, CurationState.ARCHIVED, CurationState.PUBLISHED}) {
            assertEquals(0, CurationStatusMapper.validateRequest(new CurationStatus(state)).size(), state.value());
        }
    }
}
