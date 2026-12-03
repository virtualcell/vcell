package org.vcell.rest.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.restlet.Context;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.Restlet;
import org.restlet.data.MediaType;
import org.restlet.data.Method;
import org.restlet.data.Status;
import org.restlet.routing.Router;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;

/** {@code /api/v0/events} polls are written at most once per caller and client version per window. */
@Tag("Fast")
public class PollLogAggregatorTest {

	private static final long WINDOW_MS = TimeUnit.MINUTES.toMillis(5);
	private static final long T0 = 1_764_460_800_000L; // 2025-11-30T00:00:00Z

	private final AtomicLong now = new AtomicLong(T0);
	private PollLogAggregator aggregator;
	private Restlet service;
	private CapturingAppender appender;

	@BeforeEach
	public void setUp() {
		appender = CapturingAppender.attachTo(V0RequestLogLine.class);
		aggregator = new PollLogAggregator(WINDOW_MS, now::get);
		Context context = new Context();
		Router router = new RouteRecordingRouter(context);
		router.attach("/api/v0/events", new Restlet(context) {
			@Override
			public void handle(Request request, Response response) {
				response.setStatus(Status.SUCCESS_OK);
				response.setEntity("[]", MediaType.APPLICATION_JSON);
			}
		});
		router.attach("/api/v0/biomodel/{biomodelid}", new Restlet(context) {
			@Override
			public void handle(Request request, Response response) {
				response.setStatus(Status.SUCCESS_OK);
			}
		});
		service = new V0RequestLogFilter(context, router, Set.of("/api/v0/rpc"), Set.of("/api/v0/events"), aggregator);
	}

	@AfterEach
	public void tearDown() {
		appender.detach();
	}

	private void call(String path, String user, String clientVersion) {
		Request request = new Request(Method.GET, "http://localhost:8080" + path);
		request.getResourceRef().setBaseRef("http://localhost:8080");
		request.getHeaders().add("VCell-Client", "vcell-desktop");
		request.getHeaders().add("VCell-Client-Version", clientVersion);
		if (user != null) {
			V0RequestLogFilter.recordUser(request, new ApiAccessToken(new KeyValue("1"), "t", new KeyValue("2"),
					new User(user, new KeyValue("17")), new java.util.Date(), new java.util.Date(System.currentTimeMillis() + 60_000),
					ApiAccessToken.AccessTokenStatus.created));
		}
		service.handle(request, new Response(request));
	}

	private void poll(String user, String clientVersion) {
		call("/api/v0/events?beginTimestamp=" + now.get(), user, clientVersion);
	}

	private List<Map<String, String>> lines() {
		List<Map<String, String>> out = new ArrayList<>();
		appender.events.forEach(e -> out.add(e.getContextData().toMap()));
		return out;
	}

	@Test
	public void aHundredPollsInAWindowAreOneLineWithTheirCount() {
		for (int i = 0; i < 100; i++) {
			poll("alice", "8.3.6.02");
			now.addAndGet(2_000);
		}
		assertTrue(appender.events.isEmpty(), "nothing is written while the window is open");
		now.set(T0 + WINDOW_MS);
		assertEquals(1, aggregator.flushClosed());

		assertEquals(1, appender.events.size());
		assertEquals(V0RequestLogLine.MESSAGE, appender.events.get(0).getMessage().getFormattedMessage());
		Map<String, String> f = lines().get(0);
		assertEquals("100", f.get("event.count"));
		assertEquals("2025-11-30T00:00:00Z", f.get("event.start"));
		assertEquals("2025-11-30T00:05:00Z", f.get("event.end"));
		assertEquals("/api/v0/events", f.get("http.route"));
		assertEquals("200", f.get("http.response.status_code"));
		assertEquals("200", f.get("http.response.body.bytes"), "the total of 100 two-byte replies");
		assertEquals("alice", f.get("user.name"));
		assertEquals("vcell-desktop", f.get("user_agent.name"));
		assertEquals("8.3.6.02", f.get("user_agent.version"));
		assertEquals("success", f.get("event.outcome"));
	}

	@Test
	public void aPollAfterTheWindowWritesThePreviousWindowAndOpensANewOne() {
		for (int i = 0; i < 3; i++) {
			poll("alice", "8.3.6.02");
		}
		now.addAndGet(WINDOW_MS + 1);
		poll("alice", "8.3.6.02");
		assertEquals(1, appender.events.size(), "the closed window is written by the next poll");
		assertEquals("3", lines().get(0).get("event.count"));

		now.addAndGet(WINDOW_MS);
		aggregator.flushClosed();
		assertEquals(2, appender.events.size(), "a new window is a new line");
		assertEquals("1", lines().get(1).get("event.count"));
	}

	@Test
	public void aDifferentClientVersionOrUserIsItsOwnLine() {
		poll("alice", "8.3.6.02");
		poll("alice", "8.3.6.02");
		poll("alice", "8.1.9.03");
		poll("bob", "8.3.6.02");
		poll(null, "8.3.6.02");
		now.addAndGet(WINDOW_MS);
		assertEquals(4, aggregator.flushClosed());
		long aliceNew = lines().stream().filter(f -> "alice".equals(f.get("user.name")) && "8.3.6.02".equals(f.get("user_agent.version"))).count();
		assertEquals(1, aliceNew);
		assertTrue(lines().stream().anyMatch(f -> "8.1.9.03".equals(f.get("user_agent.version")) && "1".equals(f.get("event.count"))));
		assertTrue(lines().stream().anyMatch(f -> !f.containsKey("user.name") && "1".equals(f.get("event.count"))), "anonymous polls too");
	}

	@Test
	public void otherRoutesStayOneLinePerRequest() {
		for (int i = 0; i < 5; i++) {
			call("/api/v0/biomodel/" + i, "alice", "8.3.6.02");
		}
		assertEquals(5, appender.events.size());
		lines().forEach(f -> assertFalse(f.containsKey("event.count"), "a single request carries no count"));
		assertEquals(0, aggregator.flushClosed());
	}

	@Test
	public void aZeroWindowTurnsAggregationOff() {
		PollLogAggregator off = new PollLogAggregator(0, now::get);
		Router router = new RouteRecordingRouter(new Context());
		router.attach("/api/v0/events", new Restlet() {
			@Override
			public void handle(Request request, Response response) {
				response.setStatus(Status.SUCCESS_OK);
			}
		});
		service = new V0RequestLogFilter(new Context(), router, Set.of(), Set.of("/api/v0/events"), off);
		poll("alice", "8.3.6.02");
		poll("alice", "8.3.6.02");
		assertEquals(2, appender.events.size());
	}

	@Test
	public void theWindowDefaultsToFiveMinutesAndIsConfigurable() {
		String previous = System.getProperty(PollLogAggregator.WINDOW_SECONDS_PROPERTY);
		try {
			System.clearProperty(PollLogAggregator.WINDOW_SECONDS_PROPERTY);
			assertEquals(300_000, PollLogAggregator.fromProperties().windowMillis());
			System.setProperty(PollLogAggregator.WINDOW_SECONDS_PROPERTY, "60");
			assertEquals(60_000, PollLogAggregator.fromProperties().windowMillis());
		} finally {
			if (previous == null) {
				System.clearProperty(PollLogAggregator.WINDOW_SECONDS_PROPERTY);
			} else {
				System.setProperty(PollLogAggregator.WINDOW_SECONDS_PROPERTY, previous);
			}
		}
	}

	private static final class CapturingAppender extends AbstractAppender {
		final List<LogEvent> events = new ArrayList<>();
		private final Logger logger;
		private final Level previous;

		private CapturingAppender(Logger logger) {
			super("v0-poll-telemetry-capture", null, null, true, Property.EMPTY_ARRAY);
			this.logger = logger;
			this.previous = logger.getLevel();
		}

		static CapturingAppender attachTo(Class<?> cls) {
			Logger logger = ((LoggerContext) LogManager.getContext(false)).getLogger(cls.getName());
			CapturingAppender a = new CapturingAppender(logger);
			a.start();
			logger.addAppender(a);
			Configurator.setLevel(cls.getName(), Level.INFO);
			return a;
		}

		void detach() {
			logger.removeAppender(this);
			Configurator.setLevel(logger.getName(), previous);
			stop();
		}

		@Override
		public void append(LogEvent event) {
			events.add(event.toImmutable());
		}
	}
}
