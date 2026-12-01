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
    public void aCursorRoundTripsAndIsOpaqueBase64url() {
        Instant issued = Instant.parse("2026-12-01T06:00:05.123Z");
        String cursor = EventCursor.encode(123456789L, issued);
        assertTrue(cursor.matches("[A-Za-z0-9_-]+"), cursor);
        assertEquals(new EventCursor.Position(123456789L, issued), EventCursor.decode(cursor));
        assertEquals(new EventCursor.Position(0L, Instant.EPOCH), EventCursor.decode(EventCursor.encode(0, Instant.EPOCH)));
    }

    @Test
    public void anythingElseIsNotACursor() {
        for (String bad : List.of("", "abc", "!!!", b64("v2.1.2"), b64("v1.1"), b64("v1.-1.2"), b64("v1.01.2"),
                b64("v1.1.2.3"), b64("v1.99999999999999999999.1"), b64("v1. 1.2"), "x".repeat(101))) {
            assertThrows(IllegalArgumentException.class, () -> EventCursor.decode(bad), bad);
        }
    }

    @Test
    public void pollParameters() {
        assertTrue(EventPollMapper.validate(null, null).isEmpty());
        assertTrue(EventPollMapper.validate(EventCursor.encode(5, Instant.now()), "1000").isEmpty());
        assertEquals(EventPollMapper.DEFAULT_LIMIT, EventPollMapper.limitOf(null));
        assertEquals(7, EventPollMapper.limitOf("7"));
        assertEquals(List.of(new FieldError("limit", FieldError.OUT_OF_RANGE, "The limit is from 1 to 1000.")),
                EventPollMapper.validate(null, "1001"));
        assertEquals(FieldError.OUT_OF_RANGE, EventPollMapper.validate(null, "0").get(0).code());
        assertEquals(FieldError.INVALID_VALUE, EventPollMapper.validate(null, "ten").get(0).code());
        FieldError cursor = EventPollMapper.validate("not-a-cursor", null).get(0);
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
