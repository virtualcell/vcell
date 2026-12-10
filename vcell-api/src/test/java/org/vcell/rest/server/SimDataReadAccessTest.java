package org.vcell.rest.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.restlet.data.MediaType;
import org.restlet.data.Method;
import org.restlet.data.Preference;
import org.restlet.data.Status;
import org.vcell.rest.UserService;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.rpc.RpcService;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.message.VCMessagingService;
import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.DataSetMetadata;
import cbit.vcell.simdata.DataSetTimeSeries;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * {@code GET /api/v0/simdata/{key}} (metadata) and {@code GET /api/v0/simdata/{key}/jobindex/{n}} (time series): the
 * results are returned only to a caller who may read them ({@code AccessPolicy.canReadResults}; an anonymous caller,
 * public results only), and otherwise answered exactly as a simulation that does not exist, without asking the data
 * service. The decisions are stood in for here; {@code AccessPolicySqlTest} and {@code RpcDataReadAccessSqlTest}
 * (vcell-server) cover the rules against a database.
 */
@Tag("Fast")
public class SimDataReadAccessTest {

	private static final User OWNER = new User("owner1", new KeyValue("20"));
	private static final User MEMBER = new User("member1", new KeyValue("30"));   // in the group PRIVATE_SIM's model is shared with
	private static final User OTHER = new User("other1", new KeyValue("40"));
	private static final User ADMIN = new User("admin1", new KeyValue("10"));
	private static final Map<String, User> TOKENS = Map.of("owner-token", OWNER, "member-token", MEMBER,
			"other-token", OTHER, "admin-token", ADMIN);

	private static final KeyValue PRIVATE_SIM = new KeyValue("1001");   // OWNER's, private
	private static final KeyValue SHARED_SIM = new KeyValue("1002");    // OWNER's, in a model shared with MEMBER
	private static final KeyValue PUBLIC_SIM = new KeyValue("1003");    // OWNER's, in a public model
	private static final KeyValue MISSING_SIM = new KeyValue("1009");   // no such simulation
	private static final KeyValue NO_ROW_SIM = new KeyValue("1008");    // readable by the policy, but no simulation row
	private static final Set<KeyValue> SIMS = Set.of(PRIVATE_SIM, SHARED_SIM, PUBLIC_SIM);

	/** Every caller the access decision was asked about ("anonymous" for null), and every data service call. */
	private final List<String> decided = new ArrayList<>();
	private final List<String> fetched = new ArrayList<>();
	private Application previousApplication;
	private String previousPrefix;
	private Restlet root;

	private static final class FakeUserService extends UserService {
		FakeUserService() { super(null); }

		@Override
		public ApiAccessToken getApiAccessToken(String token, boolean validateJwt) {
			User user = TOKENS.get(token);
			return user == null ? null : new ApiAccessToken(new KeyValue("1"), token, new KeyValue("2"), user,
					new Date(), new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created);
		}
	}

	/** The database and the data service: every simulation here has results, with one variable, "A". */
	private final class FakeRestDatabaseService extends RestDatabaseService {
		/** As AccessPolicy decides for these rows: owner, group member, anyone for public, admins for all. */
		@Override
		protected boolean canReadResults(User caller, KeyValue simKey) {
			decided.add(caller == null ? "anonymous" : caller.getName());
			if (!SIMS.contains(simKey)) {
				return false;
			}
			if (PUBLIC_SIM.equals(simKey) || NO_ROW_SIM.equals(simKey)) {
				return true;
			}
			if (caller == null) {
				return false;
			}
			return caller.getID().equals(OWNER.getID()) || caller.getID().equals(ADMIN.getID())
					|| (SHARED_SIM.equals(simKey) && caller.getID().equals(MEMBER.getID()));
		}

		@Override
		public SimulationRep getSimulationRep(KeyValue key) {
			return SIMS.contains(key) ? new SimulationRep(key, new BigDecimal(key.toString()), "sim", OWNER, new KeyValue("7"),
					null, new MathOverrides.Element[0]) : null;
		}

		@Override
		public SimulationStatus getSimulationStatus(KeyValue simulationKey, User vcellUser) {
			return null;   // no status row read; the data service is asked
		}

		@Override
		protected DataSetMetadata fetchDataSetMetadata(UserLoginInfo userLoginInfo, VCDataIdentifier vcdID) throws DataAccessException {
			fetched.add("metadata " + vcdID.getID());
			return new DataSetMetadata(vcdID, series(vcdID));
		}

		@Override
		protected DataSetTimeSeries fetchDataSetTimeSeries(UserLoginInfo userLoginInfo, KeyValue simKey, User owner, int jobIndex,
				String[] variableNames) {
			VCDataIdentifier vcdID = new VCSimulationDataIdentifier(new VCSimulationIdentifier(simKey, owner), jobIndex);
			fetched.add("series " + vcdID.getID());
			return series(vcdID);
		}

		private DataSetTimeSeries series(VCDataIdentifier vcdID) {
			return new DataSetTimeSeries(vcdID, new DataSetTimeSeries.DataSetPostProcessData() {
				@Override public double[] getTimes() { return new double[]{0.0, 1.0}; }
				@Override public String[] getVariableStatNames() { return new String[]{"A"}; }
				@Override public double[] getVariableStatValues(String varName) { return new double[]{0.25, 0.75}; }
			});
		}
	}

	@BeforeEach
	public void startApplication() throws Exception {
		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory("v0-scripts").toFile();
		RpcService noRpc = new RpcService((VCMessagingService) Proxy.newProxyInstance(VCMessagingService.class.getClassLoader(),
				new Class<?>[]{VCMessagingService.class}, (proxy, m, args) -> null));   // no messaging in this test
		VCellApiApplication app = new VCellApiApplication(new FakeRestDatabaseService(), new FakeUserService(),
				noRpc, null, null, null, null, scripts);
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

	/** A JSON GET of {@code path}, signed in with {@code token}, or anonymous when it is null. */
	private Response get(String path, String token) {
		Request request = new Request(Method.GET, "http://localhost:8080" + path);
		request.getResourceRef().setBaseRef("http://localhost:8080");
		request.setOriginalRef(request.getResourceRef().getTargetRef());
		request.getClientInfo().getAcceptedMediaTypes().add(new Preference<>(MediaType.APPLICATION_JSON));
		if (token != null) {
			ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
			cr.setRawValue(token);
			request.setChallengeResponse(cr);
		}
		Response response = new Response(request);
		root.handle(request, response);
		return response;
	}

	private static String metadata(KeyValue sim) {
		return "/api/v0/simdata/" + sim;
	}

	private static String series(KeyValue sim) {
		return "/api/v0/simdata/" + sim + "/jobindex/0";
	}

	private static String text(Response response) throws Exception {
		return response.getEntity() == null ? null : response.getEntity().getText();
	}

	private void assertReturned(String path, String token) throws Exception {
		Response response = get(path, token);
		assertEquals(Status.SUCCESS_OK, response.getStatus(), path + " as " + token);
		assertTrue(text(response).contains("\"A\""), text(response));
	}

	private void assertNotFound(String path, String token) throws Exception {
		Response response = get(path, token);
		assertEquals(Status.CLIENT_ERROR_NOT_FOUND, response.getStatus(), path + " as " + token);
		String text = text(response);
		assertTrue(text == null || !text.contains("\"A\""), text);
	}

	@Test
	public void theOwnerReadsOwnResults() throws Exception {
		assertReturned(metadata(PRIVATE_SIM), "owner-token");
		assertReturned(series(PRIVATE_SIM), "owner-token");
		assertEquals(List.of("owner1", "owner1"), decided);
		assertEquals(List.of("metadata SimID_1001_0_", "series SimID_1001_0_"), fetched);
	}

	@Test
	public void aGroupMemberReadsSharedResults() throws Exception {
		assertReturned(metadata(SHARED_SIM), "member-token");
		assertReturned(series(SHARED_SIM), "member-token");
	}

	@Test
	public void anyoneReadsPublicResults_signedInOrNot() throws Exception {
		for (String token : new String[]{null, "other-token", "member-token"}) {
			assertReturned(metadata(PUBLIC_SIM), token);
			assertReturned(series(PUBLIC_SIM), token);
		}
	}

	@Test
	public void anAdministratorReadsAnyResults() throws Exception {
		assertReturned(metadata(PRIVATE_SIM), "admin-token");
		assertReturned(series(PRIVATE_SIM), "admin-token");
	}

	@Test
	public void anUnrelatedUserGetsNotFound_andTheDataServiceIsNotAsked() throws Exception {
		assertNotFound(metadata(PRIVATE_SIM), "other-token");
		assertNotFound(series(PRIVATE_SIM), "other-token");
		assertNotFound(metadata(SHARED_SIM), "other-token");
		assertNotFound(series(SHARED_SIM), "other-token");
		assertEquals(List.of(), fetched);
	}

	@Test
	public void anAnonymousCallerGetsNotFoundForPrivateOrSharedResults() throws Exception {
		assertNotFound(metadata(PRIVATE_SIM), null);
		assertNotFound(series(PRIVATE_SIM), null);
		assertNotFound(metadata(SHARED_SIM), null);
		assertNotFound(series(SHARED_SIM), null);
		assertEquals(List.of(), fetched);
		assertTrue(decided.stream().allMatch("anonymous"::equals), decided.toString());
	}

	/** An unknown or expired token is read as anonymous (as before), never as some user. */
	@Test
	public void anUnknownTokenIsAnonymous() throws Exception {
		assertNotFound(metadata(PRIVATE_SIM), "no-such-token");
		assertReturned(metadata(PUBLIC_SIM), "no-such-token");
		assertEquals(List.of("anonymous", "anonymous"), decided);
	}

	@Test
	public void aRefusalIsAnsweredAsASimulationThatDoesNotExist() throws Exception {
		for (String token : new String[]{null, "other-token"}) {
			Response refused = get(metadata(PRIVATE_SIM), token);
			Response missing = get(metadata(MISSING_SIM), token);
			assertEquals(missing.getStatus().getCode(), refused.getStatus().getCode());
			assertEquals(missing.getStatus().getDescription().replace(MISSING_SIM.toString(), "<key>"),
					refused.getStatus().getDescription().replace(PRIVATE_SIM.toString(), "<key>"));
			assertEquals(text(missing).replace(MISSING_SIM.toString(), "<key>"), text(refused).replace(PRIVATE_SIM.toString(), "<key>"));

			Response refusedSeries = get(series(PRIVATE_SIM), token);
			Response missingSeries = get(series(MISSING_SIM), token);
			assertEquals(missingSeries.getStatus().getCode(), refusedSeries.getStatus().getCode());
			assertEquals(missingSeries.getStatus().getDescription(), refusedSeries.getStatus().getDescription());
			assertEquals(text(missingSeries).replace(MISSING_SIM.toString(), "<key>"), text(refusedSeries).replace(PRIVATE_SIM.toString(), "<key>"));
		}
		assertEquals(List.of(), fetched);
	}

	/** The not-found after an allowed check (no simulation row) is the same as a refusal's. */
	@Test
	public void aRefusalIsAnsweredAsASimulationWithNoRow() throws Exception {
		for (String token : new String[]{null, "other-token"}) {
			for (boolean metadata : new boolean[]{true, false}) {
				Response refused = get(metadata ? metadata(PRIVATE_SIM) : series(PRIVATE_SIM), token);
				Response noRow = get(metadata ? metadata(NO_ROW_SIM) : series(NO_ROW_SIM), token);
				assertEquals(noRow.getStatus().getCode(), refused.getStatus().getCode());
				assertEquals(noRow.getStatus().getDescription().replace(NO_ROW_SIM.toString(), "<key>"),
						refused.getStatus().getDescription().replace(PRIVATE_SIM.toString(), "<key>"));
				assertEquals(text(noRow).replace(NO_ROW_SIM.toString(), "<key>"), text(refused).replace(PRIVATE_SIM.toString(), "<key>"));
			}
		}
		assertEquals(List.of(), fetched);
	}

	@Test
	public void theSignedInCallerIsTheTokensUser() throws Exception {
		get(metadata(PUBLIC_SIM), "member-token");
		assertEquals(List.of("member1"), decided);
		assertFalse(decided.contains(VCellApiApplication.DUMMY_USER.getName()));
	}
}
