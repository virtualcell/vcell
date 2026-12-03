package org.vcell.rest.auth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.Serializable;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.restlet.Component;
import org.restlet.Server;
import org.restlet.data.Protocol;
import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.rest.UserService;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.common.OverrideRepresentation;
import org.vcell.rest.server.BiomodelSimulationSaveServerResource;
import org.vcell.rest.server.RestDatabaseService;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationStatus;

/**
 * The guest's read-only rule over real HTTP, through the whole v0 application as deployed (a Restlet component and
 * server, the application's own services, then the authenticators, the central check, the router): an allowlisted RPC
 * call from the guest succeeds, and a method override through Restlet's tunnel service cannot turn a guest's request
 * into a write.
 */
@Tag("Fast")
public class GuestReadOnlyHttpTest {

	private static final String GUEST_TOKEN = "guest-token";
	private static final String OWNER_TOKEN = "owner-token";
	private static final User OWNER = new User("modelOwner", new KeyValue("17"));
	private static final String SIM = "/api/v0/biomodel/100/simulation/200";

	private final List<String> calls = Collections.synchronizedList(new ArrayList<>());
	private String previousPrefix;
	private Component component;
	private String base;
	private final HttpClient http = HttpClient.newHttpClient();

	private static final class FakeUserService extends UserService {
		FakeUserService() { super(null); }

		@Override
		public ApiAccessToken getApiAccessToken(String token, boolean validateJwt) {
			User user = GUEST_TOKEN.equals(token) ? User.VCELL_GUEST : OWNER_TOKEN.equals(token) ? OWNER : null;
			return user == null ? null : new ApiAccessToken(new KeyValue("1"), token, new KeyValue("2"), user,
					new Date(), new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created);
		}
	}

	private final class FakeRestDatabaseService extends RestDatabaseService {
		@Override
		public SimulationStatus[] getSimulationStatus(KeyValue[] simulationKeys, User user) {
			calls.add("getSimulationStatus:" + user.getName() + ":" + simulationKeys.length);
			return new SimulationStatus[0];
		}

		@Override
		public SimulationSaveResponse saveSimulation(BiomodelSimulationSaveServerResource resource, User user, List<OverrideRepresentation> overrides) throws ObjectNotFoundException {
			calls.add("saveSimulation:" + user.getName());
			throw new ObjectNotFoundException("test double");
		}
	}

	@BeforeEach
	public void startServer() throws Exception {
		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory("v0-scripts").toFile();
		component = new Component();
		Server server = component.getServers().add(Protocol.HTTP, 0);
		VCellApiApplication app = new VCellApiApplication(new FakeRestDatabaseService(), new FakeUserService(), null, null, null, null, null, scripts);
		component.getDefaultHost().attach(app);
		component.start();
		base = "http://localhost:" + server.getActualPort();
	}

	@AfterEach
	public void stopServer() throws Exception {
		component.stop();
		if (previousPrefix == null) {
			System.clearProperty(PropertyLoader.vcellServerPrefixV0);
		} else {
			System.setProperty(PropertyLoader.vcellServerPrefixV0, previousPrefix);
		}
	}

	private HttpResponse<byte[]> rpc(String token, String method, Object[] args) throws Exception {
		VCellApiRpcRequest request = new VCellApiRpcRequest(User.VCELL_GUEST_NAME, VCellApiRpcBody.RpcDestination.DbRequestQueue, method, args);
		byte[] body = DTOModelTransformerV0.toCompressedSerialized(new VCellApiRpcBody(VCellApiRpcBody.RpcDestination.DbRequestQueue,
				request, true, 10_000, null, null));
		return http.send(HttpRequest.newBuilder(URI.create(base + "/api/v0/rpc"))
						.header("Authorization", "Bearer " + token)
						.header("Destination", VCellApiRpcBody.RpcDestination.DbRequestQueue.name())
						.header("Method", method)
						.header("ReturnRequired", "true")
						.header("TimeoutMS", "10000")
						.header("Compressed", "zip")
						.header("Class", VCellApiRpcBody.class.getCanonicalName())
						.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
				HttpResponse.BodyHandlers.ofByteArray());
	}

	/** An allowlisted RPC call from the guest passes the central check and the allowlist, and is answered. */
	@Test
	public void theGuestsAllowlistedRpcCallSucceeds() throws Exception {
		KeyValue[] simKeys = {new KeyValue("200"), new KeyValue("201")};
		HttpResponse<byte[]> response = rpc(GUEST_TOKEN, "getSimulationStatus", new Object[]{User.VCELL_GUEST, simKeys});
		assertEquals(200, response.statusCode(), new String(response.body()));
		Serializable result = DTOModelTransformerV0.fromCompressedSerialized(new ByteArrayInputStream(response.body()));
		assertArrayEquals(new SimulationStatus[0], (SimulationStatus[]) result);
		assertEquals(List.of("getSimulationStatus:" + User.VCELL_GUEST_NAME + ":2"), calls);
	}

	/** A guest's RPC call to a method outside the allowlist is refused before its body is read. */
	@Test
	public void theGuestsOtherRpcCallsAreRefused() throws Exception {
		HttpResponse<byte[]> response = rpc(GUEST_TOKEN, "saveBioModel", new Object[]{User.VCELL_GUEST});
		assertEquals(500, response.statusCode());
		assertTrue(new String(response.body()).contains(User.VCELL_GUEST_NAME + " not allowed"), new String(response.body()));
		assertEquals(List.of(), calls);
	}

	private HttpResponse<String> send(String method, String pathAndQuery, String token, String overrideHeader) throws Exception {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + pathAndQuery))
				.header("Authorization", "Bearer " + token)
				.header("Content-Type", "application/json");
		if (overrideHeader != null) {
			builder.header("X-HTTP-Method-Override", overrideHeader);
		}
		HttpRequest.BodyPublisher body = method.equals("GET") ? HttpRequest.BodyPublishers.noBody()
				: HttpRequest.BodyPublishers.ofString("{\"overrides\":[]}");
		return http.send(builder.method(method, body).build(), HttpResponse.BodyHandlers.ofString());
	}

	/**
	 * Restlet's tunnel service runs before the central check, so the check sees the method after any override. The owner's
	 * POST overridden to GET (query or header) reaches no save, which shows the override is applied; the guest's GET
	 * overridden to POST, and a PUT overridden to POST, are refused like a plain POST.
	 */
	@Test
	public void aMethodOverrideCannotTurnAGuestsRequestIntoAWrite() throws Exception {
		// the tunnel is live: an owner's POST made a GET does not save
		assertEquals(405, send("POST", SIM + "/save?method=GET", OWNER_TOKEN, null).statusCode());
		assertEquals(405, send("POST", SIM + "/save", OWNER_TOKEN, "GET").statusCode());
		assertEquals(List.of(), calls);

		// the guest: whatever the override, no save. Restlet applies the header override to a GET (it becomes a POST,
		// refused by the check); it ignores the query override on a GET (it stays a GET, which the save route does not
		// answer)
		for (String[] attempt : new String[][]{
				{"GET", SIM + "/save", "POST", "401"},
				{"GET", SIM + "/save?method=POST", null, "405"},
				{"PUT", SIM + "/save?method=POST", null, "401"},
				{"PUT", SIM + "/save", "POST", "401"},
				{"POST", SIM + "/save?method=POST", null, "401"},
				{"POST", SIM + "/save", "POST", "401"}}) {
			HttpResponse<String> response = send(attempt[0], attempt[1], GUEST_TOKEN, attempt[2]);
			String what = attempt[0] + " " + attempt[1] + (attempt[2] == null ? "" : " override " + attempt[2]);
			assertEquals(Integer.parseInt(attempt[3]), response.statusCode(), what);
		}
		assertEquals(List.of(), calls, "a guest's request reached the save");

		// the control: the owner's plain POST does reach the save
		assertEquals(404, send("POST", SIM + "/save", OWNER_TOKEN, null).statusCode());
		assertEquals(List.of("saveSimulation:" + OWNER.getName()), calls);
	}
}
