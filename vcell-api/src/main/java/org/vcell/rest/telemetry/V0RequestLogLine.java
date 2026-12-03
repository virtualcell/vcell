package org.vcell.rest.telemetry;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.logging.log4j.CloseableThreadContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cbit.vcell.resource.ClientIdentification;

/**
 * One structured log line per request to a non-RPC route of the legacy {@code /api/v0} service
 * (docs/api-v0-to-v1-migration-plan.md Phase 0 item 1): which route template, which method, for which
 * kind of caller and client version, the status and how long it took. RPC calls keep their own line
 * ({@code org.vcell.rest.rpc.RpcCallTelemetry}).
 * <p>
 * The message and field names are those of vcell-rest's request line (docs/api-style-guide.md §7.1), so
 * one LogQL query counts both services. Only the route <em>template</em> is logged, never the raw path or
 * the query string, which may carry tokens or passwords (for example {@code /access_token}). Absent values
 * are omitted, not written as placeholders, and every caller-supplied value is cleaned
 * ({@link ClientIdentification#clean}).
 */
public final class V0RequestLogLine {

	static final Logger lg = LogManager.getLogger(V0RequestLogLine.class);
	public static final String MESSAGE = "http request";
	/** Longest HTTP method name kept (the method is caller-supplied). */
	static final int MAX_METHOD_LENGTH = 16;
	/** Longest route template kept. Templates are ours, but a cap keeps a mistake from flooding the log. */
	static final int MAX_ROUTE_LENGTH = 256;

	private final long startNanos;
	private String method;
	private String route;
	private String userName;
	private boolean guest;
	private String clientName;
	private String clientVersion;
	private String userAgent;
	private int status = -1;
	private long bytes = -1;
	private String errorType;
	private long durationNanos = -1;
	private int count = -1;
	private long windowStartMillis = -1;
	private long windowEndMillis = -1;

	public V0RequestLogLine(long startNanos) { this.startNanos = startNanos; }

	public V0RequestLogLine method(String method) { this.method = method; return this; }
	public V0RequestLogLine route(String routeTemplate) { this.route = routeTemplate; return this; }
	public V0RequestLogLine user(String userName, boolean guest) { this.userName = userName; this.guest = guest; return this; }
	public V0RequestLogLine client(String name, String version, String userAgent) {
		this.clientName = name;
		this.clientVersion = version;
		this.userAgent = userAgent;
		return this;
	}
	/** A request whose handler threw; the status service then answers 500. */
	public V0RequestLogLine failed(Throwable cause) { this.errorType = cause == null ? null : cause.getClass().getSimpleName(); return this; }

	/** @param bytes the response entity size, or -1 when unknown (streamed) */
	public V0RequestLogLine finish(int status, long bytes) {
		this.status = status;
		this.bytes = bytes;
		this.durationNanos = System.nanoTime() - startNanos;
		return this;
	}

	/**
	 * Makes this line stand for {@code count} requests in a window ({@link PollLogAggregator}): it gets
	 * {@code event.count}, {@code event.start} and {@code event.end}; its {@code event.duration} is the
	 * longest single request and {@code http.response.body.bytes} the total.
	 */
	V0RequestLogLine aggregate(int count, long windowStartMillis, long windowEndMillis, long maxDurationNanos, long totalBytes) {
		this.count = count;
		this.windowStartMillis = windowStartMillis;
		this.windowEndMillis = windowEndMillis;
		this.durationNanos = maxDurationNanos;
		this.bytes = totalBytes;
		return this;
	}

	// read back by PollLogAggregator, which keys and sums the lines it stands for
	String method() { return method; }
	String route() { return route; }
	String userName() { return userName; }
	boolean guest() { return guest; }
	String clientName() { return clientName; }
	String clientVersion() { return clientVersion; }
	String userAgent() { return userAgent; }
	int status() { return status; }
	long bytes() { return bytes; }
	long durationNanos() { return durationNanos; }
	String errorType() { return errorType; }

	/** {@code success} below 400, {@code failure} from 400 on or after an exception, {@code unknown} without a status. */
	String outcome() {
		if (errorType != null) {
			return "failure";
		}
		if (status < 0) {
			return "unknown";
		}
		return status < 400 ? "success" : "failure";
	}

	/** The fields written with the line, in ECS/OpenTelemetry names; absent values are omitted. */
	Map<String, String> fields() {
		Map<String, String> f = new LinkedHashMap<>();
		f.put("event.action", "http-request");
		f.put("event.outcome", outcome());
		if (durationNanos >= 0) f.put("event.duration", Long.toString(durationNanos));
		if (count >= 0) {
			f.put("event.count", Integer.toString(count));
			f.put("event.start", Instant.ofEpochMilli(windowStartMillis).toString());
			f.put("event.end", Instant.ofEpochMilli(windowEndMillis).toString());
		}
		put(f, "error.type", errorType);
		put(f, "http.request.method", ClientIdentification.clean(method, MAX_METHOD_LENGTH));
		put(f, "http.route", ClientIdentification.clean(route, MAX_ROUTE_LENGTH));
		if (status >= 0) f.put("http.response.status_code", Integer.toString(status));
		if (bytes >= 0) f.put("http.response.body.bytes", Long.toString(bytes));
		if (userName != null && !userName.isBlank()) {
			put(f, "user.name", ClientIdentification.clean(userName, ClientIdentification.MAX_NAME_LENGTH));
			f.put("user.roles", guest ? "guest" : "user");
		}
		put(f, "user_agent.name", ClientIdentification.clean(clientName, ClientIdentification.MAX_NAME_LENGTH));
		put(f, "user_agent.version", ClientIdentification.clean(clientVersion, ClientIdentification.MAX_NAME_LENGTH));
		put(f, "user_agent.original", ClientIdentification.clean(userAgent, ClientIdentification.MAX_USER_AGENT_LENGTH));
		return f;
	}

	/** Writes the line. Never throws: telemetry must not break a request. */
	public void log() {
		try {
			// CloseableThreadContext restores any values these keys had before, on this thread
			try (CloseableThreadContext.Instance ctc = CloseableThreadContext.putAll(fields())) {
				lg.info(MESSAGE);
			}
		} catch (RuntimeException e) {
			lg.debug("v0 request telemetry failed: " + e.getMessage());
		}
	}

	private static void put(Map<String, String> f, String key, String value) {
		if (value != null && !value.isBlank()) {
			f.put(key, value);
		}
	}
}
