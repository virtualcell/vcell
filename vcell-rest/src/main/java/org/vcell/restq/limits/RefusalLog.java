package org.vcell.restq.limits;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import cbit.vcell.resource.ClientIdentification;
import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

/**
 * The anonymous limiter's refusal log (docs/api-v2-anonymous-limits-design.md §5.2, D20-11): at most one line per
 * (address, reason) per window ({@value #WINDOW_MILLIS} ms), standing for every refusal in it ({@code event.count},
 * {@code event.start}, {@code event.end}), so a flood of requests never becomes a flood of log lines (§2.1). In
 * {@code observe} mode the lines are the would-be refusals.
 *
 * <p>A window opens with the first refusal of its key and is written when a refusal arrives after it has closed, or by
 * the periodic sweep ({@link #flushClosed}) once it has closed. At most {@value #MAX_WINDOWS} windows are open at once;
 * past that, refusals are only counted (the {@code vcell_api_anonymous_limited_total} metric). Windows still open when the
 * process stops are lost. The same pattern as v0's {@code PollLogAggregator}.
 */
final class RefusalLog {

    static final Logger lg = Logger.getLogger(RefusalLog.class);
    static final String MESSAGE = "anonymous limit";
    static final long WINDOW_MILLIS = 5 * 60 * 1000L;
    static final int MAX_WINDOWS = 1000;

    private record Key(String clientKey, AnonymousLimiter.Reason reason) { }

    private static final class Window {
        final long startMillis;
        final String ip;
        final String userAgent;
        final String path;
        int count;

        Window(long startMillis, String ip, String userAgent, String path) {
            this.startMillis = startMillis;
            this.ip = ip;
            this.userAgent = userAgent;
            this.path = path;
        }
    }

    /** A closed window, ready to be written. */
    record Line(String reason, String mode, int count, long startMillis, long endMillis, String ip, String userAgent,
                String path) {

        Map<String, String> fields() {
            Map<String, String> f = new LinkedHashMap<>();
            f.put("event.action", "anonymous-limit");
            f.put("event.reason", reason);
            f.put("event.count", Integer.toString(count));
            f.put("event.start", Instant.ofEpochMilli(startMillis).toString());
            f.put("event.end", Instant.ofEpochMilli(endMillis).toString());
            f.put("mode", mode);
            put(f, "client.ip", ip);
            put(f, "user_agent.original", ClientIdentification.clean(userAgent, ClientIdentification.MAX_USER_AGENT_LENGTH));
            put(f, "url.path", path);
            return f;
        }

        void write() {
            Map<String, String> f = fields();
            Map<String, Object> previous = new HashMap<>();
            try {
                for (Map.Entry<String, String> e : f.entrySet()) {
                    Object before = MDC.get(e.getKey());
                    if (before != null) {
                        previous.put(e.getKey(), before);
                    }
                    MDC.put(e.getKey(), e.getValue());
                }
                lg.info(MESSAGE + ": " + count + " " + ("observe".equals(mode) ? "would-be refusals" : "refusals")
                        + " (" + reason + ") of anonymous requests from " + ip);
            } catch (RuntimeException e) {
                lg.debug("refusal log line not written: " + e.getMessage());
            } finally {
                for (String key : f.keySet()) {
                    Object before = previous.get(key);
                    if (before != null) {
                        MDC.put(key, before);
                    } else {
                        MDC.remove(key);
                    }
                }
            }
        }

        private static void put(Map<String, String> f, String key, String value) {
            if (value != null && !value.isBlank()) {
                f.put(key, value);
            }
        }
    }

    private final String mode;
    private final LongSupplier clockMillis;
    private final long windowMillis;
    private final Map<Key, Window> windows = new HashMap<>();

    RefusalLog(LimitMode mode, LongSupplier clockMillis) {
        this(mode, clockMillis, WINDOW_MILLIS);
    }

    RefusalLog(LimitMode mode, LongSupplier clockMillis, long windowMillis) {
        this.mode = mode.value();
        this.clockMillis = clockMillis;
        this.windowMillis = windowMillis;
    }

    /** Counts one refusal, writing the previous window of its key if that has closed. Never throws. */
    void record(ClientAddress address, AnonymousLimiter.Reason reason, String userAgent, String path) {
        try {
            long now = clockMillis.getAsLong();
            Key key = new Key(address.key(), reason);
            Line closed = null;
            synchronized (this) {
                Window w = windows.get(key);
                if (w != null && now - w.startMillis >= windowMillis) {
                    closed = line(reason, w);
                    windows.remove(key);
                    w = null;
                }
                if (w == null && windows.size() < MAX_WINDOWS) {
                    w = new Window(now, address.ip(), userAgent, path);
                    windows.put(key, w);
                }
                if (w != null) {
                    w.count++;
                }
            }
            if (closed != null) {
                closed.write();
            }
        } catch (RuntimeException e) {
            lg.debug("refusal not recorded: " + e.getMessage());
        }
    }

    /** Writes every window that has closed; returns how many. Never throws. */
    int flushClosed() {
        return flush(false);
    }

    /** Writes every window, closed or not; returns how many. For shutdown and tests. */
    int flushAll() {
        return flush(true);
    }

    /** Open windows now. */
    synchronized int openWindows() {
        return windows.size();
    }

    private int flush(boolean all) {
        try {
            long now = clockMillis.getAsLong();
            List<Line> lines = new ArrayList<>();
            synchronized (this) {
                for (Iterator<Map.Entry<Key, Window>> it = windows.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<Key, Window> e = it.next();
                    if (all || now - e.getValue().startMillis >= windowMillis) {
                        lines.add(line(e.getKey().reason(), e.getValue()));
                        it.remove();
                    }
                }
            }
            lines.forEach(Line::write);
            return lines.size();
        } catch (RuntimeException e) {
            lg.debug("refusal log sweep failed: " + e.getMessage());
            return 0;
        }
    }

    private Line line(AnonymousLimiter.Reason reason, Window w) {
        long end = Math.min(clockMillis.getAsLong(), w.startMillis + windowMillis);
        return new Line(reason.value(), mode, w.count, w.startMillis, end, w.ip, w.userAgent, w.path);
    }
}
