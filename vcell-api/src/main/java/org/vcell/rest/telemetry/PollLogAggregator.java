package org.vcell.rest.telemetry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import cbit.vcell.resource.ClientIdentification;
import cbit.vcell.resource.PropertyLoader;

/**
 * Bounds the log volume of a polled route ({@code /api/v0/events}: every connected desktop polls it every
 * 3 seconds, about 28,800 lines a day each). Instead of one line per poll it writes at most one line per
 * (user, client name, client version, status) per window, standing for all the polls in that window
 * ({@code event.count}, {@code event.start}, {@code event.end}), so v0 use can still be counted per client
 * version.
 * <p>
 * A window opens with the first poll of its key and is written when a poll arrives after it has closed, or
 * by the periodic sweep ({@link #start}) once it has closed, so a client that stops polling is still
 * counted. Windows still open when the process stops are lost (at most one window of polls per key).
 * <p>
 * The window length is the property {@value #WINDOW_SECONDS_PROPERTY} (environment
 * {@code VCELL_API_V0_EVENTS_LOGWINDOWSECONDS}), default {@value #DEFAULT_WINDOW_SECONDS} seconds;
 * A poll whose handler threw is not aggregated: it keeps its own line with {@code error.type}.
 * 0 or less turns aggregation off (one line per poll). At most {@value #MAX_KEYS} keys are held; past that,
 * polls are logged one line each rather than dropped or allowed to grow memory without bound.
 */
public final class PollLogAggregator {

	public static final String WINDOW_SECONDS_PROPERTY = "vcell.api.v0.events.logWindowSeconds";
	public static final long DEFAULT_WINDOW_SECONDS = 300;
	static final int MAX_KEYS = 10_000;

	private record Key(String userName, boolean guest, String clientName, String clientVersion, int status) { }

	private static final class Window {
		final long startMillis;
		V0RequestLogLine last;
		int count;
		long totalBytes;
		long maxDurationNanos = -1;

		Window(long startMillis) {
			this.startMillis = startMillis;
		}

		void add(V0RequestLogLine line) {
			last = line;
			count++;
			if (line.bytes() > 0) totalBytes += line.bytes();
			maxDurationNanos = Math.max(maxDurationNanos, line.durationNanos());
		}

		V0RequestLogLine toLine(long endMillis) {
			V0RequestLogLine l = new V0RequestLogLine(0).method(last.method()).route(last.route())
					.client(last.clientName(), last.clientVersion(), last.userAgent());
			if (last.userName() != null) {
				l.user(last.userName(), last.guest());
			}
			l.finish(last.status(), -1);
			return l.aggregate(count, startMillis, endMillis, maxDurationNanos, totalBytes);
		}
	}

	private final long windowMillis;
	private final LongSupplier clockMillis;
	private final Map<Key, Window> windows = new HashMap<>();
	private ScheduledExecutorService sweeper;

	public PollLogAggregator(long windowMillis, LongSupplier clockMillis) {
		this.windowMillis = windowMillis;
		this.clockMillis = Objects.requireNonNull(clockMillis);
	}

	/** The aggregator configured by {@value #WINDOW_SECONDS_PROPERTY}, on the wall clock. */
	public static PollLogAggregator fromProperties() {
		long seconds = PropertyLoader.getLongProperty(WINDOW_SECONDS_PROPERTY, DEFAULT_WINDOW_SECONDS);
		return new PollLogAggregator(TimeUnit.SECONDS.toMillis(seconds), System::currentTimeMillis);
	}

	long windowMillis() { return windowMillis; }

	/** Starts the sweep that writes closed windows (a daemon thread). Does nothing when aggregation is off. */
	public synchronized PollLogAggregator start() {
		if (windowMillis > 0 && sweeper == null) {
			sweeper = Executors.newSingleThreadScheduledExecutor(r -> {
				Thread t = new Thread(r, "v0-poll-log-sweep");
				t.setDaemon(true);
				return t;
			});
			long period = Math.max(1000, Math.min(windowMillis, 60_000));
			sweeper.scheduleAtFixedRate(this::flushClosed, period, period, TimeUnit.MILLISECONDS);
		}
		return this;
	}

	/** Counts one finished poll, writing the previous window of its key if that has closed. */
	void record(V0RequestLogLine line) {
		if (windowMillis <= 0 || line.errorType() != null) {
			// a request whose handler threw keeps its own line, with its error.type
			line.log();
			return;
		}
		long now = clockMillis.getAsLong();
		Key key = new Key(ClientIdentification.clean(line.userName(), ClientIdentification.MAX_NAME_LENGTH), line.guest(),
				ClientIdentification.clean(line.clientName(), ClientIdentification.MAX_NAME_LENGTH),
				ClientIdentification.clean(line.clientVersion(), ClientIdentification.MAX_NAME_LENGTH), line.status());
		V0RequestLogLine closed = null;
		boolean unaggregated = false;
		synchronized (this) {
			Window w = windows.get(key);
			if (w != null && now - w.startMillis >= windowMillis) {
				closed = w.toLine(w.startMillis + windowMillis);
				windows.remove(key);
				w = null;
			}
			if (w == null) {
				if (windows.size() >= MAX_KEYS) {
					unaggregated = true;
				} else {
					w = new Window(now);
					windows.put(key, w);
				}
			}
			if (w != null) {
				w.add(line);
			}
		}
		if (closed != null) {
			closed.log();
		}
		if (unaggregated) {
			line.log();
		}
	}

	/** Writes every window that has closed; returns how many. Never throws. */
	int flushClosed() {
		try {
			long now = clockMillis.getAsLong();
			List<V0RequestLogLine> closed = new ArrayList<>();
			synchronized (this) {
				for (Iterator<Window> it = windows.values().iterator(); it.hasNext(); ) {
					Window w = it.next();
					if (now - w.startMillis >= windowMillis) {
						closed.add(w.toLine(w.startMillis + windowMillis));
						it.remove();
					}
				}
			}
			closed.forEach(V0RequestLogLine::log);
			return closed.size();
		} catch (RuntimeException e) {
			V0RequestLogLine.lg.debug("v0 poll log sweep failed: " + e.getMessage());
			return 0;
		}
	}
}
