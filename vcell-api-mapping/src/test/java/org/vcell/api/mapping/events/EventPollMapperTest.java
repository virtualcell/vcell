package org.vcell.api.mapping.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.events.Announcement;
import org.vcell.api.dto.problem.FieldError;

/** The event cursor, the poll's parameters and the announcement's validation (design §3.3, #9-#11). DB-free. */
@Tag("Fast")
public class EventPollMapperTest {

    @Test
    public void aCursorsTextRoundTripsAndHasOneWidth() {
        Instant issued = Instant.parse("2026-12-01T06:00:05.123Z");
        String text = EventCursor.encode(123456789L, issued);
        assertEquals("v2|0000000000123456789|0000001796104805123", text);
        assertEquals(new EventCursor.Position(123456789L, issued), EventCursor.decode(text));
        assertEquals(new EventCursor.Position(0L, Instant.EPOCH), EventCursor.decode(EventCursor.encode(0, Instant.EPOCH)));
        // fixed width, so every sealed cursor has the same length
        assertEquals(text.length(), EventCursor.encode(0, Instant.EPOCH).length());
        assertEquals(text.length(), EventCursor.encode(Long.MAX_VALUE, Instant.ofEpochMilli(Long.MAX_VALUE)).length());
        assertThrows(IllegalArgumentException.class, () -> EventCursor.encode(-1, issued));
        assertThrows(IllegalArgumentException.class, () -> EventCursor.encode(1, Instant.EPOCH.minusMillis(1)));
    }

    @Test
    public void anythingElseIsNotACursorsText() {
        String id = "0000000000000000001";
        for (String bad : List.of("", "abc", "!!!", "v1.1.2", b64("v1.1.2"), "v2|" + id, "v1|" + id + "|" + id,
                "v2|" + id + "|" + id + "|" + id, "v2|1|2", "v2|-000000000000000001|" + id, "v2| " + id.substring(1) + "|" + id,
                "v2|9999999999999999999|" + id, "v2|" + id + "|" + id + "\n", "x".repeat(101))) {
            assertThrows(IllegalArgumentException.class, () -> EventCursor.decode(bad), bad);
        }
    }

    @Test
    public void theCursorIsBoundToTheCaller() {
        assertEquals("user-events|17", EventCursor.context("17"));
        assertTrue(!EventCursor.context("17").equals(EventCursor.context("18")));
    }

    @Test
    public void pollParameters() {
        assertTrue(EventPollMapper.validateLimit(null).isEmpty());
        assertTrue(EventPollMapper.validateLimit("1000").isEmpty());
        assertEquals(EventPollMapper.DEFAULT_LIMIT, EventPollMapper.limitOf(null));
        assertEquals(7, EventPollMapper.limitOf("7"));
        assertEquals(List.of(new FieldError("limit", FieldError.OUT_OF_RANGE, "The limit is from 1 to 1000.")),
                EventPollMapper.validateLimit("1001"));
        assertEquals(FieldError.OUT_OF_RANGE, EventPollMapper.validateLimit("0").get(0).code());
        assertEquals(FieldError.INVALID_VALUE, EventPollMapper.validateLimit("ten").get(0).code());
        FieldError cursor = EventPollMapper.invalidCursor();
        assertEquals("after", cursor.field());
        assertEquals(FieldError.INVALID_CURSOR, cursor.code());
    }

    @Test
    public void announcementValidation() {
        assertTrue(AnnouncementMapper.validate(new Announcement("Maintenance at 5 pm.\n\tBack by 6.", null)).isEmpty());
        assertTrue(AnnouncementMapper.validate(new Announcement("x".repeat(1000), null)).isEmpty());
        assertEquals(FieldError.REQUIRED, AnnouncementMapper.validate(null).get(0).code());
        assertEquals(FieldError.REQUIRED, AnnouncementMapper.validate(new Announcement(null, null)).get(0).code());
        assertEquals(FieldError.REQUIRED, AnnouncementMapper.validate(new Announcement("", null)).get(0).code());
        assertEquals(FieldError.REQUIRED, AnnouncementMapper.validate(new Announcement("  \n", null)).get(0).code());
        assertEquals(FieldError.TOO_LONG, AnnouncementMapper.validate(new Announcement("x".repeat(1001), null)).get(0).code());
        for (String bad : List.of("bell\u0007", "nul\u0000", "del\u007f", "c1\u0085", "lone\uD83D", "\uDE00lone")) {
            assertEquals(FieldError.INVALID_VALUE, AnnouncementMapper.validate(new Announcement(bad, null)).get(0).code(), bad);
        }
        assertTrue(AnnouncementMapper.validate(new Announcement("emoji 😀 ok", null)).isEmpty());
    }

    private static String b64(String s) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
}
