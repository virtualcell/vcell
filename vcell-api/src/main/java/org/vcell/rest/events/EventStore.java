package org.vcell.rest.events;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.types.events.EventWrapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * The events the v0 {@code /events} poll serves, held in memory: a bounded deque of job, export and data events,
 * plus one separate slot for the current broadcast.
 *
 * <p><b>The deque is bounded</b> by count and by age. When either limit is passed the oldest events go first. Before
 * this bound the deque grew for the life of the api pod.
 *
 * <p><b>The broadcast slot is not bounded.</b> It holds at most one broadcast, which stays until it is replaced, cleared
 * ("clear") or the pod restarts. A desktop sees it at every fresh login, because a fresh login polls from timestamp 0.
 * {@code tools/release/send-broadcast.sh} and the 8.1 retirement notice in {@code docs/RELEASING.md} rely on this, so
 * neither limit applies to it.
 */
final class EventStore {
	private final static Logger lg = LogManager.getLogger(EventStore.class);

	/** The fewest milliseconds between two warnings that the count cap dropped a recent event. */
	private final static long CAP_WARNING_INTERVAL_MS = 60_000;
	/** An event dropped by the count cap is "recent" if it is younger than this; a polling desktop may then miss it. */
	private final static long RECENT_MS = 60_000;

	private final int maxEvents;
	private final long maxAgeMillis;
	private final LongSupplier clock;

	private final AtomicLong sequence = new AtomicLong(0);
	/** Newest first. Never holds a broadcast. */
	private final ConcurrentLinkedDeque<EventWrapper> events = new ConcurrentLinkedDeque<>();
	/** The deque's size: {@link ConcurrentLinkedDeque#size()} walks the whole deque. */
	private final AtomicInteger size = new AtomicInteger(0);
	private final AtomicReference<EventWrapper> broadcast = new AtomicReference<>();
	private final AtomicLong lastCapWarning = new AtomicLong(Long.MIN_VALUE);

	EventStore(int maxEvents, long maxAgeMillis, LongSupplier clock) {
		if (maxEvents < 1) throw new IllegalArgumentException("maxEvents must be at least 1, was " + maxEvents);
		if (maxAgeMillis < 1) throw new IllegalArgumentException("maxAgeMillis must be at least 1, was " + maxAgeMillis);
		this.maxEvents = maxEvents;
		this.maxAgeMillis = maxAgeMillis;
		this.clock = clock;
	}

	/** Adds an event. A broadcast replaces the current broadcast; any other event goes into the bounded deque. */
	void add(String userid, EventWrapper.EventType eventType, String eventJSON) {
		long now = clock.getAsLong();
		EventWrapper wrapper = new EventWrapper(sequence.getAndIncrement(), now, userid, eventType, eventJSON);
		if (eventType == EventWrapper.EventType.Broadcast) {
			broadcast.set(wrapper);
			return;
		}
		events.addFirst(wrapper);
		size.incrementAndGet();
		trim(now);
	}

	/** Removes the current broadcast, if any. */
	void clearBroadcast() {
		broadcast.set(null);
	}

	/** Every event newer than {@code lasttimestamp} (the broadcast included), oldest first. */
	List<EventWrapper> since(long lasttimestamp) {
		long now = clock.getAsLong();
		trim(now);
		long oldestKept = now - maxAgeMillis;
		ArrayList<EventWrapper> result = new ArrayList<>();
		Iterator<EventWrapper> iter = events.iterator();
		while (iter.hasNext()) {
			EventWrapper eventWrapper = iter.next();
			if (eventWrapper.timestamp > lasttimestamp && eventWrapper.timestamp >= oldestKept) {
				result.add(eventWrapper);
			}
		}
		EventWrapper currentBroadcast = broadcast.get();
		if (currentBroadcast != null && currentBroadcast.timestamp > lasttimestamp) {
			result.add(currentBroadcast);
		}
		result.sort(Comparator.comparingLong(e -> e.id));
		return result;
	}

	/** The number of events in the deque, the broadcast not counted. */
	int size() {
		return size.get();
	}

	/** Drops the oldest events until the deque is within both limits. */
	private void trim(long now) {
		while (size.get() > maxEvents) {
			EventWrapper dropped = events.pollLast();
			if (dropped == null) {
				break;
			}
			size.decrementAndGet();
			if (now - dropped.timestamp < RECENT_MS) {
				warnCapDroppedRecentEvent(now, dropped);
			}
		}
		long oldestKept = now - maxAgeMillis;
		EventWrapper oldest;
		while ((oldest = events.peekLast()) != null && oldest.timestamp < oldestKept) {
			if (events.removeLastOccurrence(oldest)) {
				size.decrementAndGet();
			}
		}
	}

	private void warnCapDroppedRecentEvent(long now, EventWrapper dropped) {
		long last = lastCapWarning.get();
		if ((last == Long.MIN_VALUE || now - last >= CAP_WARNING_INTERVAL_MS) && lastCapWarning.compareAndSet(last, now)) {
			lg.warn("event cap of {} reached: dropped an event only {} ms old (id {}, type {}); a polling desktop may miss events",
					maxEvents, now - dropped.timestamp, dropped.id, dropped.eventType);
		}
	}
}
