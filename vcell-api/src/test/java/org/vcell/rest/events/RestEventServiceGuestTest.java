package org.vcell.rest.events;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.types.events.EventWrapper;
import org.vcell.util.document.User;

/**
 * Every guest desktop shares one account, so the guest's event poll returns broadcasts only: no job, export or data
 * event, not even one addressed to the guest account. A normal user still gets their own events and the broadcasts.
 */
@Tag("Fast")
public class RestEventServiceGuestTest {

	@Test
	public void theGuestGetsBroadcastsOnly() {
		RestEventService service = new RestEventService(null);
		long before = System.currentTimeMillis() - 1;
		// RestEventService keeps its events in a static deque: mark this test's events so other tests' do not count
		String mark = "guest-test-" + System.nanoTime();
		service.insert(User.VCELL_GUEST_NAME, EventWrapper.EventType.SimJob, "{\"" + mark + "\":\"guest job\"}");
		service.insert(User.VCELL_GUEST_NAME, EventWrapper.EventType.ExportEvent, "{\"" + mark + "\":\"guest export\"}");
		service.insert(User.VCELL_GUEST_NAME, EventWrapper.EventType.DataJob, "{\"" + mark + "\":\"guest data\"}");
		service.insert("alice", EventWrapper.EventType.SimJob, "{\"" + mark + "\":\"alice job\"}");
		service.insert(null, EventWrapper.EventType.Broadcast, "{\"" + mark + "\":\"broadcast\"}");

		assertEquals(List.of("broadcast"), mine(service.query(User.VCELL_GUEST_NAME, before), mark));
		assertEquals(List.of("alice job", "broadcast"), mine(service.query("alice", before), mark));
	}

	private static List<String> mine(EventWrapper[] events, String mark) {
		return Arrays.stream(events)
				.filter(e -> e.eventJSON.contains(mark))
				.map(e -> e.eventJSON.replaceAll(".*\":\"(.*)\"}", "$1"))
				.sorted()
				.toList();
	}
}
