package org.vcell.api.mapping.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.AccessVisibility;
import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.documents.DocumentGeometry;
import org.vcell.api.dto.documents.DocumentKind;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.api.dto.documents.SharedUser;
import org.vcell.api.mapping.events.WireJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The document records as JSON: wire values, absent fields, and values added later (style §2.2). */
@Tag("Fast")
public class DocumentsJsonTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;

    private static final ReferencingDocumentPage PAGE = new ReferencingDocumentPage(List.of(
            new ReferencingDocument(DocumentKind.BIOMODEL, "210", "Calcium wave", "jdoe",
                    OffsetDateTime.parse("2026-03-01T12:00:00Z"), "3D spatial"),
            new ReferencingDocument(DocumentKind.MATHMODEL, "300", "Diffusion", "asmith",
                    OffsetDateTime.parse("2026-02-01T08:30:00.123Z"), null)),
            "opaque-cursor", true, 2);

    @Test
    public void enumWireValuesAreLowercase() throws Exception {
        for (AccessVisibility v : AccessVisibility.values()) {
            assertEquals(v.name().toLowerCase(), v.value());
            assertEquals('"' + v.value() + '"', JSON.writeValueAsString(v));
        }
        for (CurationState s : CurationState.values()) {
            assertEquals(s.name().toLowerCase(), s.value());
        }
        for (DocumentKind k : DocumentKind.values()) {
            assertEquals(k.name().toLowerCase(), k.value());
        }
        assertEquals("{\"state\":\"archived\"}", JSON.writeValueAsString(new CurationStatus(CurationState.ARCHIVED)));
    }

    @Test
    public void valuesAddedLaterReadAsUnknown() throws Exception {
        assertEquals(AccessVisibility.UNKNOWN, JSON.readValue("\"organization\"", AccessVisibility.class));
        assertEquals(CurationState.UNKNOWN, JSON.readValue("\"retracted\"", CurationState.class));
        assertEquals(DocumentKind.UNKNOWN, JSON.readValue("\"notebook\"", DocumentKind.class));
        // never matched by constant name or case, and "unknown" itself is not a wire value
        assertEquals(CurationState.UNKNOWN, JSON.readValue("\"ARCHIVED\"", CurationState.class));
        assertEquals(AccessVisibility.UNKNOWN, JSON.readValue("\"unknown\"", AccessVisibility.class));
    }

    @Test
    public void anOldClientReadsNewerRecords() throws Exception {
        DocumentAccess access = JSON.readValue("{\"visibility\":\"organization\",\"organization\":\"UConn\","
                + "\"sharedWith\":[{\"userId\":\"1\",\"userName\":\"bob\",\"role\":\"editor\"}]}", DocumentAccess.class);
        assertEquals(AccessVisibility.UNKNOWN, access.visibility());
        assertEquals(List.of(new SharedUser("1", "bob")), access.sharedWith());

        CurationStatus status = JSON.readValue("{\"state\":\"retracted\",\"since\":\"2027-01-01\"}", CurationStatus.class);
        assertEquals(CurationState.UNKNOWN, status.state());

        ReferencingDocumentPage page = JSON.readValue("{\"items\":[{\"kind\":\"notebook\",\"documentId\":\"9\","
                + "\"name\":\"n\",\"ownerName\":\"o\",\"savedAt\":\"2026-01-01T00:00:00Z\",\"tags\":[]}],"
                + "\"hasUnlinkedReferences\":false,\"total\":1}", ReferencingDocumentPage.class);
        assertEquals(DocumentKind.UNKNOWN, page.items().get(0).kind());
        assertNull(page.nextCursor());
        assertNull(page.unreadableCount());
    }

    @Test
    public void recordsRoundTrip() throws Exception {
        for (Object o : List.of(PAGE,
                new DocumentAccess(AccessVisibility.SHARED, List.of(new SharedUser("101", "alice"))),
                new DocumentAccess(AccessVisibility.PUBLIC, null),
                new CurationStatus(CurationState.PUBLISHED),
                new DocumentGeometries(List.of(new DocumentGeometry("3D spatial", "502", "cell3d", 3),
                        new DocumentGeometry(null, "700", "cube", 2))))) {
            assertEquals(o, JSON.readValue(JSON.writeValueAsString(o), o.getClass()));
        }
    }

    @Test
    public void absentFieldsAreOmittedAndValuesAreOnTheWire() throws Exception {
        // members hidden from a reader: no sharedWith at all; an owner's private document: an empty list
        JsonNode reader = JSON.readTree(JSON.writeValueAsString(new DocumentAccess(AccessVisibility.SHARED, null)));
        assertEquals("shared", reader.get("visibility").asText());
        assertFalse(reader.has("sharedWith"), "null is absent (style §2.2 rule 2)");
        JsonNode owner = JSON.readTree(JSON.writeValueAsString(new DocumentAccess(AccessVisibility.PRIVATE, List.of())));
        assertTrue(owner.get("sharedWith").isArray());
        assertEquals(0, owner.get("sharedWith").size());

        // a request may name a member without an id
        JsonNode member = JSON.readTree(JSON.writeValueAsString(new SharedUser(null, "bob")));
        assertFalse(member.has("userId"));

        JsonNode page = JSON.readTree(JSON.writeValueAsString(PAGE));
        assertEquals("biomodel", page.get("items").get(0).get("kind").asText());
        assertEquals("2026-03-01T12:00:00Z", page.get("items").get(0).get("savedAt").asText());
        assertFalse(page.get("items").get(1).has("applicationName"));
        assertTrue(page.get("hasUnlinkedReferences").asBoolean());
        assertEquals(2, page.get("unreadableCount").asInt());
        JsonNode nonOwner = JSON.readTree(JSON.writeValueAsString(new ReferencingDocumentPage(List.of(), null, null, null)));
        assertFalse(nonOwner.has("unreadableCount"));
        assertFalse(nonOwner.has("nextCursor"));
        assertFalse(nonOwner.has("hasUnlinkedReferences"), "not given to a reader who is not the owner");

        JsonNode mathModelGeometry = JSON.readTree(JSON.writeValueAsString(new DocumentGeometry(null, "700", "cube", 3)));
        assertFalse(mathModelGeometry.has("applicationName"));
        assertEquals(3, mathModelGeometry.get("dimension").asInt());
    }
}
