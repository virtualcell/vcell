package org.vcell.rest.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.restlet.data.ChallengeResponse;
import org.restlet.data.ChallengeScheme;
import org.restlet.data.MediaType;
import org.restlet.data.Method;
import org.restlet.data.Status;
import org.restlet.resource.ResourceException;
import org.restlet.routing.Router;
import org.vcell.rest.VCellApiApplication;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.resource.PropertyLoader;

@Tag("Fast")
public class V0RequestLogFilterTest {

	private static final String SECRET = "s3cr3t-token-value";
	private static final String PASSWORD = "hunter2-password";

	private CapturingAppender appender;

	@BeforeEach
	public void capture() {
		appender = CapturingAppender.attachTo(V0RequestLogLine.class);
	}

	@AfterEach
	public void release() {
		appender.detach();
	}

	/** A router like the v0 service's, with an RPC route that logs its own line and a route that throws. */
	private static Restlet service(Context context) {
		Router router = new RouteRecordingRouter(context);
		router.attach("/api/v0/biomodel/{biomodelid}", new Restlet(context) {
			@Override
			public void handle(Request request, Response response) {
				response.setStatus(Status.SUCCESS_OK);
				response.setEntity("{\"bmKey\":\"123\"}", MediaType.APPLICATION_JSON);
			}
		});
		router.attach("/api/v0/rpc", new Restlet(context) {
			@Override
			public void handle(Request request, Response response) {
				response.setStatus(Status.SUCCESS_OK);
			}
		});
		router.attach("/api/v0/simdata/{simdataid}", new Restlet(context) {
			@Override
			public void handle(Request request, Response response) {
				throw new ResourceException(Status.CLIENT_ERROR_NOT_FOUND, "no such simulation");
			}
		});
		router.attach("/api/v0/health", new Restlet(context) {
			@Override
			public void handle(Request request, Response response) {
				throw new IllegalStateException("health service down");
			}
		});
		return new V0RequestLogFilter(context, router, Set.of("/api/v0/rpc"));
	}

	private static Request request(Method method, String pathAndQuery) {
		Request request = new Request(method, "http://localhost:8080" + pathAndQuery);
		request.getResourceRef().setBaseRef("http://localhost:8080");
		request.setOriginalRef(request.getResourceRef().getTargetRef());
		return request;
	}

	private static ApiAccessToken token(String userName, Date expiration, ApiAccessToken.AccessTokenStatus status) {
		User user = new User(userName, new KeyValue("17"));
		return new ApiAccessToken(new KeyValue("1"), SECRET, new KeyValue("2"), user, new Date(), expiration, status);
	}

	private static ChallengeResponse bearer() {
		ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
		cr.setRawValue(SECRET);
		return cr;
	}

	private Map<String, String> onlyLine() {
		assertEquals(1, appender.events.size(), "one line per request");
		LogEvent event = appender.events.get(0);
		assertEquals(V0RequestLogLine.MESSAGE, event.getMessage().getFormattedMessage());
		assertEquals(Level.INFO, event.getLevel());
		return event.getContextData().toMap();
	}

	@Test
	public void aRouteRequestLogsItsTemplateStatusUserAndClient() {
		Request request = request(Method.GET, "/api/v0/biomodel/987654?token=" + SECRET + "&user_password=" + PASSWORD);
		request.setChallengeResponse(bearer());
		request.getHeaders().add("VCell-Client", "python-restclient");
		request.getHeaders().add("VCell-Client-Version", "0.0.1");
		request.getClientInfo().setAgent("OpenAPI-Generator/1.0.0/python");
		V0RequestLogFilter.recordUser(request, token("alice", new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created));

		service(new Context()).handle(request, new Response(request));

		Map<String, String> f = onlyLine();
		assertEquals("http-request", f.get("event.action"));
		assertEquals("success", f.get("event.outcome"));
		assertEquals("GET", f.get("http.request.method"));
		assertEquals("/api/v0/biomodel/{biomodelid}", f.get("http.route"), "the template, never the raw path");
		assertEquals("200", f.get("http.response.status_code"));
		assertEquals("15", f.get("http.response.body.bytes"));
		assertEquals("alice", f.get("user.name"));
		assertEquals("user", f.get("user.roles"));
		assertEquals("python-restclient", f.get("user_agent.name"));
		assertEquals("0.0.1", f.get("user_agent.version"));
		assertEquals("OpenAPI-Generator/1.0.0/python", f.get("user_agent.original"));
		assertTrue(f.containsKey("event.duration"));
	}

	@Test
	public void secretsAndRawPathsAreNeverLogged() {
		Request request = request(Method.GET, "/api/v0/biomodel/987654?token=" + SECRET + "&user_password=" + PASSWORD);
		request.setChallengeResponse(bearer());
		request.getHeaders().add("Authorization", "Bearer " + SECRET);
		request.getHeaders().add("Cookie", "org.vcell.auth=" + SECRET);
		V0RequestLogFilter.recordUser(request, token("alice", new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created));

		service(new Context()).handle(request, new Response(request));

		for (Map.Entry<String, String> e : onlyLine().entrySet()) {
			assertFalse(e.getValue().contains(SECRET), e.getKey() + " carries the token");
			assertFalse(e.getValue().contains(PASSWORD), e.getKey() + " carries the password");
			assertFalse(e.getValue().contains("987654"), e.getKey() + " carries the raw path");
			assertFalse(e.getValue().contains("?"), e.getKey() + " carries a query string");
		}
	}

	@Test
	public void clientHeadersAreCleaned() {
		Request request = request(Method.GET, "/api/v0/biomodel/1");
		request.getHeaders().add("VCell-Client", "evil\r\nForged: line");
		request.getHeaders().add("VCell-Client-Version", "x".repeat(5000));
		request.getClientInfo().setAgent("ua\u0000ua");

		service(new Context()).handle(request, new Response(request));

		Map<String, String> f = onlyLine();
		assertEquals("evil??Forged: line", f.get("user_agent.name"));
		assertEquals(64, f.get("user_agent.version").length());
		assertEquals("ua?ua", f.get("user_agent.original"));
		assertFalse(f.containsKey("user.name"), "an anonymous request has no user fields");
	}

	@Test
	public void anExpiredOrInvalidatedTokenIsNotAUser() {
		Request request = request(Method.GET, "/api/v0/biomodel/1");
		V0RequestLogFilter.recordUser(request, token("alice", new Date(System.currentTimeMillis() - 60_000), ApiAccessToken.AccessTokenStatus.created));
		V0RequestLogFilter.recordUser(request, token("bob", new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.invalidated));
		service(new Context()).handle(request, new Response(request));
		assertFalse(onlyLine().containsKey("user.name"));
	}

	@Test
	public void theRpcRouteLogsNoSecondLine() {
		Request request = request(Method.POST, "/api/v0/rpc");
		service(new Context()).handle(request, new Response(request));
		assertTrue(appender.events.isEmpty(), "the RPC endpoint keeps its own 'rpc call' line only");
	}

	@Test
	public void anUnmatchedPathIsLoggedWithoutARoute() {
		Request request = request(Method.GET, "/api/v0/no/such/path?token=" + SECRET);
		service(new Context()).handle(request, new Response(request));
		Map<String, String> f = onlyLine();
		assertNull(f.get("http.route"));
		assertEquals("404", f.get("http.response.status_code"));
		assertEquals("failure", f.get("event.outcome"));
	}

	@Test
	public void aHandlerThatThrowsIsLoggedAsAFailureAndStillThrows() {
		Request request = request(Method.GET, "/api/v0/health?check=sim");
		assertThrows(IllegalStateException.class, () -> service(new Context()).handle(request, new Response(request)));
		Map<String, String> f = onlyLine();
		assertEquals("/api/v0/health", f.get("http.route"));
		assertEquals("failure", f.get("event.outcome"));
		assertEquals("500", f.get("http.response.status_code"));
		assertEquals("IllegalStateException", f.get("error.type"));
	}

	@Test
	public void aResourceExceptionIsLoggedWithItsOwnStatus() {
		Request request = request(Method.GET, "/api/v0/simdata/42");
		assertThrows(ResourceException.class, () -> service(new Context()).handle(request, new Response(request)));
		Map<String, String> f = onlyLine();
		assertEquals("/api/v0/simdata/{simdataid}", f.get("http.route"));
		assertEquals("404", f.get("http.response.status_code"), "the status Restlet answers, not 500");
		assertEquals("failure", f.get("event.outcome"));
		assertEquals("ResourceException", f.get("error.type"));
	}

	/** Inside an application the status service maps the exception, as Restlet's own status filter does. */
	@Test
	public void theApplicationStatusServiceMapsTheException() {
		org.restlet.Application app = new org.restlet.Application(new Context());
		app.setStatusService(new org.restlet.service.StatusService() {
			@Override
			public Status toStatus(Throwable throwable, Request request, Response response) {
				return Status.SERVER_ERROR_SERVICE_UNAVAILABLE;
			}
		});
		org.restlet.Application previous = org.restlet.Application.getCurrent();
		org.restlet.Application.setCurrent(app);
		try {
			Request request = request(Method.GET, "/api/v0/health");
			assertThrows(IllegalStateException.class, () -> service(app.getContext()).handle(request, new Response(request)));
		} finally {
			org.restlet.Application.setCurrent(previous);
		}
		assertEquals("503", onlyLine().get("http.response.status_code"));
	}

	/**
	 * The real v0 application is wired: a route logs a line. The RPC, events and contact-us routes are gone (plan §5.1.2
	 * item 3, D-26), so a request to one of them is answered 404 and logged like any other request.
	 */
	@Test
	public void theV0ApplicationLogsEveryRoute() throws Exception {
		String previous = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory("v0-scripts").toFile();
		try {
			VCellApiApplication app = new VCellApiApplication(null, null, null, null, null, scripts);
			app.setContext(new Context());
			Restlet root = app.createInboundRoot();

			Request health = request(Method.GET, "/api/v0/health?check=sim");
			try {
				root.handle(health, new Response(health));
			} catch (RuntimeException expected) {
				// no health service in this test; the line is still written
			}
			assertEquals("/api/v0/health", onlyLine().get("http.route"));

			for (String[] gone : new String[][]{{"POST", "/api/v0/rpc"}, {"GET", "/api/v0/events?beginTimestamp=0"},
					{"POST", "/api/v0/contactus"}}) {
				appender.events.clear();
				Request request = request(Method.valueOf(gone[0]), gone[1]);
				Response response = new Response(request);
				root.handle(request, response);
				assertEquals(404, response.getStatus().getCode(), gone[1]);
				assertEquals("404", onlyLine().get("http.response.status_code"), gone[1]);
			}
		} finally {
			if (previous == null) {
				System.clearProperty(PropertyLoader.vcellServerPrefixV0);
			} else {
				System.setProperty(PropertyLoader.vcellServerPrefixV0, previous);
			}
		}
	}

	private static final class CapturingAppender extends AbstractAppender {
		final List<LogEvent> events = new ArrayList<>();
		private final Logger logger;
		private final Level previous;

		private CapturingAppender(Logger logger) {
			super("v0-request-telemetry-capture", null, null, true, Property.EMPTY_ARRAY);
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
