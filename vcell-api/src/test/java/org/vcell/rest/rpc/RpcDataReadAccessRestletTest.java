package org.vcell.rest.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.Serializable;
import java.lang.reflect.Proxy;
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
import org.restlet.data.Status;
import org.restlet.representation.ByteArrayRepresentation;
import org.vcell.access.AccessPolicy;
import org.vcell.access.RpcDataReadAccess;
import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.db.ConnectionFactory;
import org.vcell.rest.UserService;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.server.RestDatabaseService;
import org.vcell.util.CompressionUtils;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;
import org.vcell.util.document.VCDataIdentifier;

import cbit.rmi.event.MessageEvent;
import cbit.vcell.export.server.ASCIISpecs;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.SimNameSimDataID;
import cbit.vcell.message.VCMessagingInvocationTargetException;
import cbit.vcell.message.VCMessagingService;
import cbit.vcell.message.VCRpcRequest;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.server.bootstrap.client.RpcDataServerProxy;
import cbit.vcell.message.server.bootstrap.client.RpcSender;
import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * {@code POST /api/v0/rpc} to the data service, called as a desktop calls it (its own {@link RpcDataServerProxy}, the
 * body as {@code RemoteProxyVCellConnectionFactory} wraps it): a data set the token's user can read is forwarded as
 * before; one it cannot read is answered as a data set the data service does not find (500, text), and never forwarded.
 * Calls to the other services are not checked. The access decisions are stood in for; {@code RpcDataReadAccessTest} and
 * {@code RpcDataReadAccessSqlTest} (vcell-server) cover the rules.
 */
@Tag("Fast")
public class RpcDataReadAccessRestletTest {

	private static final User OWNER = new User("owner1", new KeyValue("20"));
	private static final User OTHER = new User("other1", new KeyValue("40"));
	private static final User ADMIN = new User("admin1", new KeyValue("10"));
	private static final Map<String, User> TOKENS = Map.of("owner-token", OWNER, "other-token", OTHER, "admin-token", ADMIN);

	private static final KeyValue PRIVATE_SIM = new KeyValue("1001");   // OWNER's, private
	private static final KeyValue PUBLIC_SIM = new KeyValue("1003");    // OWNER's, linked by a public document
	private static final KeyValue OTHERS_SIM = new KeyValue("1005");    // OTHER's, private
	private static final Map<KeyValue, User> SIM_OWNERS = Map.of(PRIVATE_SIM, OWNER, PUBLIC_SIM, OWNER, OTHERS_SIM, OTHER);
	private static final OutputContext NO_FUNCTIONS = new OutputContext(new AnnotatedFunction[0]);

	private final List<String> forwarded = new ArrayList<>();
	private final List<String> checked = new ArrayList<>();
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

	/** The decisions the database would make: owners read their own, anyone reads public, admins read all. */
	private static final class StandInPolicy extends AccessPolicy {
		StandInPolicy() {
			super((ConnectionFactory) Proxy.newProxyInstance(ConnectionFactory.class.getClassLoader(),
					new Class<?>[]{ConnectionFactory.class}, (proxy, m, args) -> {
						throw new UnsupportedOperationException("no database in this test");
					}));
		}

		@Override
		public boolean isAdmin(User caller) {
			return caller != null && ADMIN.getID().equals(caller.getID());
		}

		@Override
		public boolean canReadResults(User caller, KeyValue sim) {
			User owner = SIM_OWNERS.get(sim);
			return owner != null && (isAdmin(caller) || PUBLIC_SIM.equals(sim) || owner.getID().equals(caller.getID()));
		}

		@Override
		public boolean canReadFieldData(User caller, KeyValue fieldDataKey) {
			return false;
		}
	}

	private final class FakeRestDatabaseService extends RestDatabaseService {
		private final RpcDataReadAccess access = new RpcDataReadAccess(new StandInPolicy(), new RpcDataReadAccess.Owners() {
			@Override public User simulationOwner(KeyValue key) { return SIM_OWNERS.get(key); }
			@Override public User fieldDataOwner(KeyValue key) { return null; }
		});

		@Override
		public SpecialUser getRpcCaller(User authenticatedUser) {
			// as the database answers: the user's real row, without claims (none of these users has any)
			return new SpecialUser(authenticatedUser.getName(), authenticatedUser.getID(), new SpecialUser.SPECIAL_CLAIM[0]);
		}

		@Override
		public void requireRpcDataReadable(User rpcCaller, String method, Object[] args) throws DataAccessException {
			checked.add(rpcCaller.getName() + ":" + method);
			access.requireReadable(rpcCaller, method, args);
		}
	}

	/** The data and db services: records what reaches them; a missing data set fails there as the data service fails. */
	private final class FakeRpcService extends RpcService {
		FakeRpcService() {
			super((VCMessagingService) Proxy.newProxyInstance(VCMessagingService.class.getClassLoader(),
					new Class<?>[]{VCMessagingService.class}, (proxy, m, args) -> null));
		}

		@Override
		public Serializable sendRpcMessage(VCellQueue queue, VCRpcRequest vcRpcRequest, boolean returnRequired,
				String[] specialProperties, Object[] specialValues, UserLoginInfo userLoginInfo) throws VCMessagingInvocationTargetException {
			forwarded.add(vcRpcRequest.getMethodName());
			if ("getDataSetTimes".equals(vcRpcRequest.getMethodName())) {
				// the data service's own answer for files it does not have
				throw new VCMessagingInvocationTargetException(new DataAccessException("no simResults for user owner1 with simID=SimID_1003_7_"));
			}
			return "reply to " + vcRpcRequest.getMethodName();
		}
	}

	@BeforeEach
	public void startApplication() throws Exception {
		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory("v0-scripts").toFile();
		VCellApiApplication app = new VCellApiApplication(new FakeRestDatabaseService(), new FakeUserService(),
				new FakeRpcService(), null, null, null, null, scripts);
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

	@FunctionalInterface
	private interface DesktopCall {
		void call(RpcDataServerProxy proxy) throws Exception;
	}

	/** {@code call} made by a desktop signed in as {@code desktopUser} with {@code token}: the HTTP response it gets. */
	private Response desktop(User desktopUser, String token, DesktopCall call) throws Exception {
		UserLoginInfo login = new UserLoginInfo(desktopUser.getName());
		login.setUser(desktopUser);
		List<Response> responses = new ArrayList<>();
		RpcSender sender = new RpcSender() {
			@Override
			public Object sendRpcMessage(VCellQueue queue, VCRpcRequest vcRpcRequest, boolean returnRequired, int timeoutMS,
					String[] specialProperties, Object[] specialValues, UserLoginInfo userLoginInfo) throws Exception {
				// as RemoteProxyVCellConnectionFactory.RemoteProxyRpcSender and VCellApiClient.sendRpcMessage
				VCellApiRpcBody.RpcDestination destination = VCellApiRpcBody.RpcDestination.DataRequestQueue;
				VCellApiRpcRequest apiRequest = new VCellApiRpcRequest(userLoginInfo.getUserName(), destination,
						vcRpcRequest.getMethodName(), vcRpcRequest.getArguments());
				VCellApiRpcBody body = new VCellApiRpcBody(destination, apiRequest, returnRequired, timeoutMS, specialProperties, specialValues);
				Request request = new Request(Method.POST, "http://localhost:8080/api/v0/rpc");
				request.getResourceRef().setBaseRef("http://localhost:8080");
				request.setOriginalRef(request.getResourceRef().getTargetRef());
				ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
				cr.setRawValue(token);
				request.setChallengeResponse(cr);
				request.getHeaders().add("Destination", destination.name());
				request.getHeaders().add("Method", vcRpcRequest.getMethodName());
				request.setEntity(new ByteArrayRepresentation(DTOModelTransformerV0.toCompressedSerialized(body)));
				Response response = new Response(request);
				root.handle(request, response);
				responses.add(response);
				return "getParticleDataExists".equals(vcRpcRequest.getMethodName()) ? Boolean.FALSE : null;
			}

			@Override
			public MessageEvent[] getMessageEvents() {
				return new MessageEvent[0];
			}
		};
		call.call(new RpcDataServerProxy(login, sender));
		assertEquals(1, responses.size());
		return responses.get(0);
	}

	private static VCSimulationDataIdentifier results(KeyValue sim) {
		return new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, SIM_OWNERS.get(sim)), 0);
	}

	private static String text(Response response) throws Exception {
		return response.getEntity().getText();
	}

	private static Serializable reply(Response response) throws Exception {
		return CompressionUtils.fromCompressedSerialized(response.getEntity().getStream().readAllBytes());
	}

	/** Some of the calls a results viewer makes, naming {@code id}. */
	private static List<DesktopCall> viewerCalls(VCDataIdentifier id) {
		return List.of(
				p -> p.getDataIdentifiers(NO_FUNCTIONS, id),
				p -> p.getMesh(id),
				p -> p.getSimDataBlock(NO_FUNCTIONS, id, "v", 0.0),
				p -> p.getODEData(id),
				p -> p.getParticleDataExists(id),
				p -> p.doDataOperation(new DataOperation.DataProcessingOutputInfoOP(id, false, NO_FUNCTIONS)));
	}

	@Test
	public void theOwnerReadsOwnResultsAsBefore() throws Exception {
		for (DesktopCall call : viewerCalls(results(PRIVATE_SIM))) {
			Response response = desktop(OWNER, "owner-token", call);
			assertEquals(Status.SUCCESS_OK, response.getStatus());
			assertTrue(((String) reply(response)).startsWith("reply to "));
		}
		assertEquals(6, forwarded.size());
		assertTrue(checked.stream().allMatch(c -> c.startsWith("owner1:")), checked.toString());
	}

	@Test
	public void anyoneReadsPublicResults_andAdminsReadAll() throws Exception {
		for (DesktopCall call : viewerCalls(results(PUBLIC_SIM))) {
			assertEquals(Status.SUCCESS_OK, desktop(OTHER, "other-token", call).getStatus());
		}
		for (DesktopCall call : viewerCalls(results(PRIVATE_SIM))) {
			assertEquals(Status.SUCCESS_OK, desktop(ADMIN, "admin-token", call).getStatus());
		}
		assertEquals(12, forwarded.size());
	}

	@Test
	public void anotherUsersPrivateResultsAreNotFound_andNotForwarded() throws Exception {
		for (DesktopCall call : viewerCalls(results(PRIVATE_SIM))) {
			Response response = desktop(OTHER, "other-token", call);
			assertEquals(Status.SERVER_ERROR_INTERNAL, response.getStatus());
			assertEquals(MediaType.TEXT_PLAIN, response.getEntity().getMediaType());
			String text = text(response);
			assertTrue(text.startsWith("internal error invoking DataRequestQueue:"), text);
			assertTrue(text.endsWith("data set SimID_1001_0_ not found"), text);
		}
		assertEquals(List.of(), forwarded);
	}

	@Test
	public void aRefusalLooksLikeTheDataServicesNotFound() throws Exception {
		Response refused = desktop(OTHER, "other-token", p -> p.getDataSetTimes(results(PRIVATE_SIM)));
		Response missing = desktop(OTHER, "other-token", p -> p.getDataSetTimes(results(PUBLIC_SIM)));   // the fake has no files
		assertEquals(List.of("getDataSetTimes"), forwarded);
		assertEquals(missing.getStatus(), refused.getStatus());
		assertEquals(missing.getEntity().getMediaType(), refused.getEntity().getMediaType());
		String prefix = "internal error invoking DataRequestQueue:getDataSetTimes(): ";
		assertTrue(text(missing).startsWith(prefix), text(missing));
		assertTrue(text(refused).startsWith(prefix), text(refused));
	}

	private static ExportSpecs csvExport(VCDataIdentifier main, SimNameSimDataID... extras) {
		ASCIISpecs ascii = new ASCIISpecs(extras, ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, ExportFormat.CSV,
				ASCIISpecs.CsvRoiLayout.var_time_val, false, false);
		return new ExportSpecs(main, ExportFormat.CSV, null, null, null, ascii, "sim", "app");
	}

	private static SimNameSimDataID extra(KeyValue sim) {
		return new SimNameSimDataID("extra", new VCSimulationIdentifier(sim, SIM_OWNERS.get(sim)), null);
	}

	@Test
	public void anExportNamingAnotherUsersPrivateSimulationIsRefused() throws Exception {
		Response response = desktop(OWNER, "owner-token",
				p -> p.makeRemoteFile(NO_FUNCTIONS, csvExport(results(PRIVATE_SIM), extra(PUBLIC_SIM), extra(OTHERS_SIM))));
		assertEquals(Status.SERVER_ERROR_INTERNAL, response.getStatus());
		assertTrue(text(response).endsWith("data set SimID_1005 not found"), text(response));
		assertEquals(List.of(), forwarded);
	}

	@Test
	public void anExportOfReadableSimulationsIsForwarded() throws Exception {
		Response response = desktop(OWNER, "owner-token",
				p -> p.makeRemoteFile(NO_FUNCTIONS, csvExport(results(PRIVATE_SIM), extra(PUBLIC_SIM), extra(PRIVATE_SIM))));
		assertEquals(Status.SUCCESS_OK, response.getStatus());
		assertEquals(List.of("makeRemoteFile"), forwarded);
	}

	@Test
	public void callsToTheOtherServicesAreNotChecked() throws Exception {
		VCellApiRpcRequest rpcRequest = new VCellApiRpcRequest(OTHER.getName(), VCellApiRpcBody.RpcDestination.DbRequestQueue,
				"getPreferences", new Object[]{OTHER});
		VCellApiRpcBody body = new VCellApiRpcBody(VCellApiRpcBody.RpcDestination.DbRequestQueue, rpcRequest, true, 120000, null, null);
		Request request = new Request(Method.POST, "http://localhost:8080/api/v0/rpc");
		request.getResourceRef().setBaseRef("http://localhost:8080");
		request.setOriginalRef(request.getResourceRef().getTargetRef());
		ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
		cr.setRawValue("other-token");
		request.setChallengeResponse(cr);
		request.getHeaders().add("Destination", VCellApiRpcBody.RpcDestination.DbRequestQueue.name());
		request.getHeaders().add("Method", "getPreferences");
		request.setEntity(new ByteArrayRepresentation(DTOModelTransformerV0.toCompressedSerialized(body)));
		Response response = new Response(request);
		root.handle(request, response);
		assertEquals(Status.SUCCESS_OK, response.getStatus());
		assertEquals(List.of("getPreferences"), forwarded);
		assertEquals(List.of(), checked);
	}

	@Test
	public void theCallerIsTheTokensUser_notTheDataSetsOwner() throws Exception {
		// a desktop signed in as OTHER names OWNER's data set (with OWNER as its owner): the token decides
		Response response = desktop(OTHER, "other-token", p -> p.getMesh(results(PRIVATE_SIM)));
		assertEquals(Status.SERVER_ERROR_INTERNAL, response.getStatus());
		assertEquals(List.of("other1:getMesh"), checked);
		assertEquals(Set.of(), Set.copyOf(forwarded));
	}
}
