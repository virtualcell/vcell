package cbit.vcell.clientdb;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

@Tag("Fast")
public class ServerVersionTimeTest {

	// what reading the VCML date "08-Dec-2026 16:09:33" (the server's New York wall time) gives in another zone
	private static Date readIn(ZoneId localZone){
		return Date.from(LocalDateTime.of(2026, 12, 8, 16, 9, 33).atZone(localZone).toInstant());
	}

	@Test
	public void aSavedVersionMeansTheSameInstantWhereverItIsRead(){
		Instant meant = Instant.parse("2026-12-08T21:09:33Z"); // 16:09:33 in New York, in winter
		for (String zoneName : new String[] {"America/New_York", "UTC", "Europe/Berlin", "Asia/Tokyo", "America/Los_Angeles"}) {
			ZoneId localZone = ZoneId.of(zoneName);
			Date converted = ClientDocumentManager.serverWallTimeToInstant(ServerVersionTimeTest.readIn(localZone), localZone);
			Assertions.assertEquals(meant, converted.toInstant(), zoneName);
		}
	}

	@Test
	public void summerTimeFollowsTheServer(){
		ZoneId localZone = ZoneId.of("Europe/London");
		Date readAsLocal = Date.from(LocalDateTime.of(2026, 7, 1, 9, 0).atZone(localZone).toInstant());
		Assertions.assertEquals(Instant.parse("2026-07-01T13:00:00Z"),
				ClientDocumentManager.serverWallTimeToInstant(readAsLocal, localZone).toInstant());
	}

	@Test
	public void noDateStaysNone(){
		Assertions.assertNull(ClientDocumentManager.serverWallTimeToInstant(null, ZoneId.systemDefault()));
	}
}
