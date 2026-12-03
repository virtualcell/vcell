package org.vcell.rest.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.restlet.Application;
import org.restlet.Context;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.Restlet;
import org.restlet.data.ChallengeResponse;
import org.restlet.data.ChallengeScheme;
import org.restlet.data.Form;
import org.restlet.data.MediaType;
import org.restlet.data.Method;
import org.restlet.data.Status;
import org.restlet.representation.Representation;
import org.restlet.representation.StringRepresentation;
import org.vcell.rest.UserService;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.common.OverrideRepresentation;
import org.vcell.rest.server.BiomodelSimulationSaveServerResource;
import org.vcell.rest.server.BiomodelSimulationStartServerResource;
import org.vcell.rest.server.BiomodelSimulationStopServerResource;
import org.vcell.rest.server.BiomodelsServerResource;
import org.vcell.rest.server.RestDatabaseService;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;

/**
 * The guest account is read-only on the legacy API: through the real v0 application (authenticators, the central
 * {@link GuestReadOnlyFilter}, the router and the real resources), every endpoint that writes, starts, stops or
 * exports refuses the guest with 401 and never reaches the service, while the same request from a normal user reaches
 * it. Read-only browsing keeps working for the guest.
 */
@Tag("Fast")
public class GuestReadOnlyTest {

	private static final String GUEST_TOKEN = "guest-token";
	private static final String OWNER_TOKEN = "owner-token";
	private static final User OWNER = new User("modelOwner", new KeyValue("17"));
	private static final String SIM = "/api/v0/biomodel/100/simulation/200";

	/** What reached the database service, as "operation:user". */
	private final List<String> calls = new ArrayList<>();
	private String previousPrefix;
	private Application previousApplication;
	private VCellApiApplication app;
	private Restlet root;

	/** Every lookup of this token fails (the database is unavailable). */
	private static final String BROKEN_TOKEN = "broken-token";
	/** A guest token whose second lookup fails: the authenticator's (first) and the endpoint's (third) succeed. */
	private static final String FLAKY_GUEST_TOKEN = "flaky-guest-token";

	private static final class FakeUserService extends UserService {
		private final java.util.Map<String, Integer> lookups = new java.util.HashMap<>();

		FakeUserService() { super(null); }

		@Override
		public ApiAccessToken getApiAccessToken(String token, boolean validateJwt) throws org.vcell.util.DataAccessException {
			int lookup = lookups.merge(token, 1, Integer::sum);
			if (BROKEN_TOKEN.equals(token) || (FLAKY_GUEST_TOKEN.equals(token) && lookup == 2)) {
				throw new org.vcell.util.DataAccessException("database unavailable");
			}
			User user = GUEST_TOKEN.equals(token) || FLAKY_GUEST_TOKEN.equals(token) ? User.VCELL_GUEST : OWNER_TOKEN.equals(token) ? OWNER : null;
			if (user == null) {
				return null;
			}
			return new ApiAccessToken(new KeyValue("1"), token, new KeyValue("2"), user,
					new Date(), new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created);
		}
	}

	/** Records each write it is asked for; "not found" afterwards, so a resource answers without a real database. */
	private final class FakeRestDatabaseService extends RestDatabaseService {
		@Override
		public SimulationSaveResponse saveSimulation(BiomodelSimulationSaveServerResource resource, User user, List<OverrideRepresentation> overrides) throws ObjectNotFoundException {
			calls.add("saveSimulation:" + user.getName());
			throw new ObjectNotFoundException("test double");
		}

		@Override
		public SimulationRep startSimulation(BiomodelSimulationStartServerResource resource, User user) throws ObjectNotFoundException {
			calls.add("startSimulation:" + user.getName());
			throw new ObjectNotFoundException("test double");
		}

		@Override
		public SimulationRep stopSimulation(BiomodelSimulationStopServerResource resource, User user) throws ObjectNotFoundException {
			calls.add("stopSimulation:" + user.getName());
			throw new ObjectNotFoundException("test double");
		}

		@Override
		public void publishDirectly(KeyValue publicationKey, KeyValue[] bioModels, KeyValue[] mathModels, User user) {
			calls.add("publishDirectly:" + user.getName());
		}

		@Override
		public KeyValue savePublicationRep(cbit.vcell.modeldb.PublicationRep publicationRep, User user) {
			calls.add("savePublicationRep:" + user.getName());
			return new KeyValue("1");
		}

		@Override
		public BioModelRep[] query(BiomodelsServerResource resource, User user) {
			calls.add("queryBioModels:" + (user == null ? "anonymous" : user.getName()));
			return new BioModelRep[0];
		}
	}

	@BeforeEach
	public void startApplication() throws Exception {
		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory("v0-scripts").toFile();
		app = new VCellApiApplication(new FakeRestDatabaseService(), new FakeUserService(), null, null, null, null, null, scripts);
		app.setContext(new Context());
		root = app.createInboundRoot();
		previousApplication = Application.getCurrent();
		Application.setCurrent(app);
	}

	@AfterEach
	public void restore() {
		Application.setCurrent(previousApplication);
		if (previousPrefix == null) {
			System.clearProperty(PropertyLoader.vcellServerPrefixV0);
		} else {
			System.setProperty(PropertyLoader.vcellServerPrefixV0, previousPrefix);
		}
	}

	private Response send(Method method, String pathAndQuery, String token, Representation entity) {
		Request request = new Request(method, "http://localhost:8080" + pathAndQuery);
		request.getResourceRef().setBaseRef("http://localhost:8080");
		request.setOriginalRef(request.getResourceRef().getTargetRef());
		if (token != null) {
			ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
			cr.setRawValue(token);
			request.setChallengeResponse(cr);
		}
		request.getClientInfo().accept(MediaType.APPLICATION_JSON);
		if (entity != null) {
			request.setEntity(entity);
		}
		Response response = new Response(request);
		root.handle(request, response);
		return response;
	}

	private static Representation overrides() {
		return new StringRepresentation("{\"overrides\":[]}", MediaType.APPLICATION_JSON);
	}

	private static Representation publishForm() {
		return new Form("pubop=makepublic&bmpublic=5").getWebRepresentation();
	}

	private static Representation editPublicationForm() {
		return new Form("pubop=applyEdit&pubId=7&title=t&authors=a&pubdate=01/01/2020").getWebRepresentation();
	}

	private void assertGuestRefused(Method method, String path, Representation entity) {
		Response response = send(method, path, GUEST_TOKEN, entity);
		assertEquals(Status.CLIENT_ERROR_UNAUTHORIZED, response.getStatus(), method + " " + path);
		assertTrue(response.getEntityAsText().contains(User.VCELL_GUEST_NAME + " not allowed"), method + " " + path);
		assertEquals(List.of(), calls, "the guest's " + method + " " + path + " reached the service");
	}

	@Test
	public void theGuestCannotSaveASimulation() {
		assertGuestRefused(Method.POST, SIM + "/save", overrides());
	}

	@Test
	public void anOwnerCanStillSaveASimulation() {
		Response response = send(Method.POST, SIM + "/save", OWNER_TOKEN, overrides());
		assertEquals(List.of("saveSimulation:" + OWNER.getName()), calls);
		assertEquals(Status.CLIENT_ERROR_NOT_FOUND, response.getStatus(), "the test double's answer");
	}

	@Test
	public void theGuestCannotStartOrStopASimulation() {
		assertGuestRefused(Method.POST, SIM + "/startSimulation", null);
		assertGuestRefused(Method.POST, SIM + "/stopSimulation", null);
	}

	@Test
	public void anOwnerCanStillStartAndStopASimulation() {
		assertEquals(Status.CLIENT_ERROR_NOT_FOUND, send(Method.POST, SIM + "/startSimulation", OWNER_TOKEN, null).getStatus());
		assertEquals(Status.CLIENT_ERROR_NOT_FOUND, send(Method.POST, SIM + "/stopSimulation", OWNER_TOKEN, null).getStatus());
		assertEquals(List.of("startSimulation:" + OWNER.getName(), "stopSimulation:" + OWNER.getName()), calls);
	}

	@Test
	public void theGuestCannotEditOrPublishAPublication() {
		assertGuestRefused(Method.POST, "/api/v0/publication/7", publishForm());
		assertGuestRefused(Method.POST, "/api/v0/publication/7", editPublicationForm());
	}

	@Test
	public void aNormalUserStillReachesThePublicationEdits() {
		send(Method.POST, "/api/v0/publication/7", OWNER_TOKEN, publishForm());
		send(Method.POST, "/api/v0/publication/7", OWNER_TOKEN, editPublicationForm());
		// whether the user may publish is decided below the resource (curators only); what matters here is that the
		// request was not refused for its account
		assertEquals(List.of("publishDirectly:" + OWNER.getName(), "savePublicationRep:" + OWNER.getName()), calls);
	}

	@Test
	public void theGuestCannotExport() {
		assertGuestRefused(Method.GET, "/api/v0/n5data/200/export?species=A&compression_level=raw", null);
	}

	@Test
	public void aNormalUserIsNotRefusedAnExport() {
		// no data behind this test, so the export itself fails; it is not refused for the account
		Response response = send(Method.GET, "/api/v0/n5data/200/export?species=A&compression_level=raw", OWNER_TOKEN, null);
		assertNotEquals(Status.CLIENT_ERROR_UNAUTHORIZED, response.getStatus());
	}

	/** No route needs to declare itself: any method other than GET, HEAD or OPTIONS is refused to the guest, on every route. */
	@Test
	public void theGuestIsRefusedEveryWriteMethodOnEveryRoute() {
		for (Method method : new Method[]{Method.POST, Method.PUT, Method.DELETE, Method.PATCH}) {
			for (String path : new String[]{"/api/v0/biomodel", "/api/v0/biomodel/100", SIM, "/api/v0/simtask", "/api/v0/simtask/5",
					"/api/v0/simstatus", "/api/v0/simdata/5", "/api/v0/publication", "/api/v0/events", "/api/v0/health",
					"/api/v0/newuser", "/api/v0/contactus", "/api/v0/lostpassword", "/api/v0/no-such-route", "/api/v0/rpc/",
					"/api/v0/RPC", "/api/v0/%72pc"}) {
				assertGuestRefused(method, path, null);
			}
		}
	}

	@Test
	public void theGuestCanStillBrowseModels() {
		Response response = send(Method.GET, "/api/v0/biomodel?category=public", GUEST_TOKEN, null);
		assertEquals(Status.SUCCESS_OK, response.getStatus());
		assertEquals(List.of("queryBioModels:" + User.VCELL_GUEST_NAME), calls);
	}

	@Test
	public void anAnonymousCallerCanStillBrowseModels() {
		Response response = send(Method.GET, "/api/v0/biomodel?category=public", null, null);
		assertEquals(Status.SUCCESS_OK, response.getStatus());
		assertEquals(List.of("queryBioModels:anonymous"), calls);
	}

	/** A write whose caller cannot be looked up is refused (503), not passed on as anonymous: the check fails closed. */
	@Test
	public void aFailedLookupRefusesTheWrite() {
		for (String path : new String[]{SIM + "/save", SIM + "/startSimulation", "/api/v0/publication/7"}) {
			Response response = send(Method.POST, path, BROKEN_TOKEN, path.endsWith("save") ? overrides() : publishForm());
			assertEquals(Status.SERVER_ERROR_SERVICE_UNAVAILABLE, response.getStatus(), path);
		}
		Response export = send(Method.GET, "/api/v0/n5data/200/export?species=A&compression_level=raw", BROKEN_TOKEN, null);
		assertEquals(Status.SERVER_ERROR_SERVICE_UNAVAILABLE, export.getStatus());
		assertEquals(List.of(), calls);
	}

	/**
	 * Fail closed matters when only the check's lookup fails: here the endpoint's own lookup, a moment later, finds the
	 * guest. A check that took the failure as "anonymous" would let the guest's publish through.
	 */
	@Test
	public void aGuestIsNotLetThroughWhenOnlyTheChecksLookupFails() {
		Response response = send(Method.POST, "/api/v0/publication/7", FLAKY_GUEST_TOKEN, publishForm());
		assertEquals(Status.SERVER_ERROR_SERVICE_UNAVAILABLE, response.getStatus());
		assertEquals(List.of(), calls, "the guest's publish reached the service");
	}

	/** A failed lookup does not affect reads: the request goes on, and the endpoint treats the caller as anonymous. */
	@Test
	public void aFailedLookupDoesNotBlockBrowsing() {
		Response response = send(Method.GET, "/api/v0/biomodel?category=public", BROKEN_TOKEN, null);
		assertEquals(Status.SUCCESS_OK, response.getStatus());
		assertEquals(List.of("queryBioModels:anonymous"), calls);
	}
}
