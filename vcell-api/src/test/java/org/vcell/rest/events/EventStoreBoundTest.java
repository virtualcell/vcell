package org.vcell.rest.events;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.types.events.EventWrapper;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The v0 event store keeps at most {@code maxEvents} job/export/data events and none older than {@code maxAgeMillis},
 * dropping the oldest first, while the one broadcast is kept apart from both limits until it is replaced or cleared.
 */
@Tag("Fast")
public class EventStoreBoundTest {

	private static final long HOUR = 60L * 60 * 1000;

	@Test
	public void theCountCapDropsTheOldestEventsFirst() {
		AtomicLong clock = new AtomicLong(1_000_000);
		EventStore store = new EventStore(5, 24 * HOUR, clock::get);

		for (int i = 0; i < 50; i++) {
			clock.incrementAndGet();
			store.add("alice", EventWrapper.EventType.SimJob, "job-" + i);
		}

		assertEquals(5, store.size(), "the deque holds no more than the cap");
		assertEquals(List.of("job-45", "job-46", "job-47", "job-48", "job-49"), json(store.since(0)),
				"the newest events are kept, oldest first");
	}

	@Test
	public void theCapDoesNotCountOrDropTheBroadcast() {
		AtomicLong clock = new AtomicLong(1_000_000);
		EventStore store = new EventStore(3, 24 * HOUR, clock::get);

		store.add(null, EventWrapper.EventType.Broadcast, "notice");
		for (int i = 0; i < 10; i++) {
			clock.incrementAndGet();
			store.add("alice", EventWrapper.EventType.ExportEvent, "export-" + i);
		}

		assertEquals(3, store.size());
		assertEquals(List.of("notice", "export-7", "export-8", "export-9"), json(store.since(0)),
				"a flood of events does not push the broadcast out; it sorts by when it was sent");
	}

	@Test
	public void eventsAgeOutButTheBroadcastDoesNot() {
		AtomicLong clock = new AtomicLong(1_000_000);
		EventStore store = new EventStore(100, 24 * HOUR, clock::get);

		store.add(null, EventWrapper.EventType.Broadcast, "notice");
		store.add("alice", EventWrapper.EventType.DataJob, "old");
		clock.addAndGet(23 * HOUR);
		store.add("alice", EventWrapper.EventType.DataJob, "recent");
		assertEquals(List.of("notice", "old", "recent"), json(store.since(0)), "nothing is a day old yet");

		clock.addAndGet(2 * HOUR);
		assertEquals(List.of("notice", "recent"), json(store.since(0)), "the day-old event is gone, the broadcast stays");
		assertEquals(1, store.size());
	}

	@Test
	public void aBroadcastReplacesTheLastAndClearRemovesIt() {
		AtomicLong clock = new AtomicLong(1_000_000);
		EventStore store = new EventStore(10, 24 * HOUR, clock::get);

		store.add(null, EventWrapper.EventType.Broadcast, "first");
		clock.incrementAndGet();
		store.add(null, EventWrapper.EventType.Broadcast, "second");
		assertEquals(List.of("second"), json(store.since(0)), "one broadcast slot");
		assertEquals(0, store.size(), "the broadcast is not in the deque");

		store.clearBroadcast();
		assertTrue(store.since(0).isEmpty());
	}

	@Test
	public void aPollSeesOnlyWhatIsNewerThanItsTimestamp() {
		AtomicLong clock = new AtomicLong(1_000_000);
		EventStore store = new EventStore(10, 24 * HOUR, clock::get);

		store.add(null, EventWrapper.EventType.Broadcast, "notice");
		clock.incrementAndGet();
		store.add("alice", EventWrapper.EventType.SimJob, "seen");
		long lastPoll = clock.get();
		clock.incrementAndGet();
		store.add("alice", EventWrapper.EventType.SimJob, "new");

		assertEquals(List.of("new"), json(store.since(lastPoll)),
				"a desktop that already has the broadcast does not get it again");
	}

	private static List<String> json(List<EventWrapper> events) {
		return events.stream().map(e -> e.eventJSON).toList();
	}
}
