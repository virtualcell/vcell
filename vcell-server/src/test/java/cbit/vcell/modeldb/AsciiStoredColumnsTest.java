package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.mapping.events.AnnouncementMapper;
import org.vcell.api.mapping.events.EventLogPayloads;
import org.vcell.util.document.VCellServerID;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@code vc_announcement.message} and {@code vc_eventlog.payload} are written as ASCII, because the shared Oracle
 * database is Windows-1252 (docs/database-design-patterns.md, "Character set"): what the drivers bind, without a
 * database. The SQL round trip on Oracle and PostgreSQL is {@code EventLogSqlTest}. Each test has a control: the text
 * written is not ASCII, so binding it as it is would lose characters on prod.
 */
@Tag("Fast")
public class AsciiStoredColumnsTest {

	private static final String UNICODE = "maintenance → 5 ≥ 4 😀 C:\\path – ünïcode \"quoted\"";

	@Test
	public void theAnnouncementIsBoundAsAsciiAndReadBackAsWritten() throws Exception {
		assertFalse(AsciiStoredText.isAscii(UNICODE), "control: not ASCII");
		List<String> bound = new ArrayList<>();
		new AnnouncementDbDriver().replaceAnnouncement(recordingConnection(bound), null, VCellServerID.getServerID("SITEA"), UNICODE);
		assertEquals(2, bound.size(), "the UPDATE's message and site: " + bound);
		String stored = bound.get(0);
		assertTrue(AsciiStoredText.isAscii(stored), stored);
		assertEquals(UNICODE, AsciiStoredText.decodeText(stored), "what getAnnouncement decodes");
		assertEquals(AnnouncementMapper.storedLength(UNICODE), stored.length(), "the validator measures the same length");
	}

	@Test
	public void anAnnouncementOverFourThousandBytesAsStoredIsRefusedBeforeTheDatabase() throws Exception {
		// 700 arrows: 2,100 bytes of UTF-8 (the control: the old measure lets it through), 4,200 as stored
		String message = "→".repeat(700);
		assertTrue(message.getBytes(StandardCharsets.UTF_8).length <= 4000, "control");
		List<String> bound = new ArrayList<>();
		assertThrows(IllegalArgumentException.class, () -> new AnnouncementDbDriver()
				.replaceAnnouncement(recordingConnection(bound), null, VCellServerID.getServerID("SITEA"), message));
		assertTrue(bound.isEmpty(), "nothing sent");
		// exactly 4,000 as stored is written; one more stored character is not
		String atLimit = "→".repeat(666) + "xxxx";
		assertEquals(4000, AnnouncementMapper.storedLength(atLimit));
		new AnnouncementDbDriver().replaceAnnouncement(recordingConnection(bound), null, VCellServerID.getServerID("SITEA"), atLimit);
		assertEquals(4000, bound.get(0).length());
		assertThrows(IllegalArgumentException.class, () -> new AnnouncementDbDriver()
				.replaceAnnouncement(recordingConnection(new ArrayList<>()), null, VCellServerID.getServerID("SITEA"), atLimit + "x"));
	}

	@Test
	public void thePayloadIsStoredAsAsciiJsonAndMeasuredAsStored() throws Exception {
		String payload = EventLogPayloads.announcement(UNICODE);
		assertFalse(AsciiStoredText.isAscii(payload), "control: not ASCII");
		String stored = EventLogDbDriver.stored(payload);
		assertTrue(AsciiStoredText.isAscii(stored), stored);
		ObjectMapper json = new ObjectMapper();
		assertEquals(json.readTree(payload), json.readTree(stored), "a JSON parser reads the same body");
		assertEquals(EventLogPayloads.storedLength(payload), stored.length(), "EventLogPayloads.fits measures the same length");

		// under 4,000 bytes of UTF-8 (the control) but over 4,000 as stored: refused
		String over = "{\"m\":\"" + "é".repeat(700) + "\"}";
		assertTrue(over.getBytes(StandardCharsets.UTF_8).length < 4000, "control");
		assertThrows(EventPayloadTooLargeException.class, () -> EventLogDbDriver.checkPayload(EventLogDbDriver.stored(over)));
		assertFalse(EventLogPayloads.fits(over));
	}

	/** A connection whose statements record every bound string and update one row. */
	private static Connection recordingConnection(List<String> bound) {
		PreparedStatement ps = (PreparedStatement) Proxy.newProxyInstance(AsciiStoredColumnsTest.class.getClassLoader(),
				new Class<?>[]{PreparedStatement.class}, (proxy, method, args) -> switch (method.getName()) {
					case "setString" -> {
						bound.add((String) args[1]);
						yield null;
					}
					case "executeUpdate" -> 1;
					case "close" -> null;
					default -> throw new UnsupportedOperationException(method.getName());
				});
		return (Connection) Proxy.newProxyInstance(AsciiStoredColumnsTest.class.getClassLoader(),
				new Class<?>[]{Connection.class}, (proxy, method, args) -> {
					if (method.getName().equals("prepareStatement")) {
						return ps;
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}
}
