package org.vcell.rest.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.Serializable;
import java.lang.reflect.Proxy;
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
import org.restlet.data.Method;
import org.restlet.data.Status;
import org.restlet.representation.ByteArrayRepresentation;
import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.rest.UserService;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.server.RestDatabaseService;
import org.vcell.util.CompressionUtils;
import org.vcell.util.Preference;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;

import cbit.vcell.message.VCMessagingService;
import cbit.vcell.message.VCRpcRequest;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.resource.PropertyLoader;

/**
 * {@code POST /api/v0/rpc} with the legacy-client refusal switch off and on: when on, {@code getPreferences} answers 500
 * with a serialized RuntimeException carrying the configured message (what an 8.1 desktop shows as "Server connection
 * failed"), and nothing else changes.
 */
@Tag("Fast")
public class RpcLegacyClientRefusalTest {

	private static final String MESSAGE = "This version of VCell is no longer supported. Please download the current version from https://vcell.org.";
	private static final String USER_TOKEN = "user-token";
	private static final User USER = new User("alice", new KeyValue("17"));
	private static final Preference[] SAVED = {new Preference("someKey", "someValue")};

	private final List<String> forwarded = new ArrayList<>();
	private String previousPrefix;
	private String previousMessage;
	private Application previousApplication;
	private Restlet root;

	private static final class FakeUserService extends UserService {
		FakeUserService() { super(null); }

		@Override
		public ApiAccessToken getApiAccessToken(String token, boolean validateJwt) {
			User user = USER_TOKEN.equals(token) ? USER : null;
			return user == null ? null : new ApiAccessToken(new KeyValue("1"), token, new KeyValue("2"), user,
					new Date(), new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created);
		}
	}

	private static final class FakeRestDatabaseService extends RestDatabaseService {
		@Override
		public SpecialUser getRpcCaller(User authenticatedUser) {
			return new SpecialUser(authenticatedUser.getName(), authenticatedUser.getID(), new SpecialUser.SPECIAL_CLAIM[0]);
		}
	}

	/** Answers every forwarded call itself, as the db service would, and records its method. */
	private final class FakeRpcService extends RpcService {
		FakeRpcService() {
			super((VCMessagingService) Proxy.newProxyInstance(VCMessagingService.class.getClassLoader(),
					new Class<?>[]{VCMessagingService.class}, (proxy, m, args) -> null));
		}

		@Override
		public Serializable sendRpcMessage(VCellQueue queue, VCRpcRequest vcRpcRequest, boolean returnRequired,
				String[] specialProperties, Object[] specialValues, UserLoginInfo userLoginInfo) {
			forwarded.add(vcRpcRequest.getMethodName());
			return "getPreferences".equals(vcRpcRequest.getMethodName()) ? SAVED : "reply to " + vcRpcRequest.getMethodName();
		}
	}

	@BeforeEach
	public void startApplication() throws Exception {
		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		previousMessage = System.getProperty(PropertyLoader.legacyClientRefusalMessage);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		System.clearProperty(PropertyLoader.legacyClientRefusalMessage);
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
		restoreProperty(PropertyLoader.vcellServerPrefixV0, previousPrefix);
		restoreProperty(PropertyLoader.legacyClientRefusalMessage, previousMessage);
	}

	private static void restoreProperty(String name, String value) {
		if (value == null) {
			System.clearProperty(name);
		} else {
			System.setProperty(name, value);
		}
	}

	/** An RPC call as the desktop sends it; {@code clientVersion} null sends no VCell-Client-Version header, as 8.1. */
	private Response rpc(String method, String clientVersion) throws Exception {
		VCellApiRpcRequest rpcRequest = new VCellApiRpcRequest(USER.getName(), VCellApiRpcBody.RpcDestination.DbRequestQueue,
				method, new Object[]{USER});
		VCellApiRpcBody body = new VCellApiRpcBody(VCellApiRpcBody.RpcDestination.DbRequestQueue, rpcRequest, true, 120000, null, null);
		Request request = new Request(Method.POST, "http://localhost:8080/api/v0/rpc");
		request.getResourceRef().setBaseRef("http://localhost:8080");
		request.setOriginalRef(request.getResourceRef().getTargetRef());
		ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
		cr.setRawValue(USER_TOKEN);
		request.setChallengeResponse(cr);
		request.getHeaders().add("Destination", VCellApiRpcBody.RpcDestination.DbRequestQueue.name());
		request.getHeaders().add("Method", method);
		if (clientVersion != null) {
			request.getHeaders().add(RpcRestlet.CLIENT_VERSION_HEADER, clientVersion);
		}
		request.setEntity(new ByteArrayRepresentation(DTOModelTransformerV0.toCompressedSerialized(body)));
		Response response = new Response(request);
		root.handle(request, response);
		return response;
	}

	/** The reply as an 8.1 desktop reads it: an unfiltered ObjectInputStream over the inflated body. */
	private static Serializable replyOf(Response response) throws Exception {
		return CompressionUtils.fromCompressedSerialized(response.getEntity().getStream().readAllBytes());
	}

	private static void assertRefused(Response response) throws Exception {
		assertEquals(Status.SERVER_ERROR_INTERNAL, response.getStatus());
		Serializable reply = replyOf(response);
		assertEquals(RuntimeException.class, reply.getClass());
		assertEquals(MESSAGE, ((RuntimeException) reply).getMessage());
	}

	private static void assertPreferences(Response response) throws Exception {
		assertEquals(Status.SUCCESS_OK, response.getStatus());
		Preference[] reply = assertInstanceOf(Preference[].class, replyOf(response));
		assertEquals(1, reply.length);
		assertTrue(SAVED[0].compareEqual(reply[0]));
	}

	@Test
	public void switchOff_getPreferencesIsAnsweredAsToday() throws Exception {
		assertPreferences(rpc("getPreferences", null));
		assertEquals(List.of("getPreferences"), forwarded);
	}

	@Test
	public void blankSetting_isOff() throws Exception {
		System.setProperty(PropertyLoader.legacyClientRefusalMessage, "   ");
		assertPreferences(rpc("getPreferences", null));
		assertEquals(List.of("getPreferences"), forwarded);
	}

	@Test
	public void switchOn_getPreferencesIsRefusedWithTheMessage() throws Exception {
		System.setProperty(PropertyLoader.legacyClientRefusalMessage, MESSAGE);
		assertRefused(rpc("getPreferences", null));
		assertRefused(rpc("getPreferences", "Rel_Version_8.1.9_build_3"));
		assertEquals(List.of(), forwarded, "a refused call never reaches the db service");
	}

	@Test
	public void switchOn_otherMethodsAreUnaffected() throws Exception {
		System.setProperty(PropertyLoader.legacyClientRefusalMessage, MESSAGE);
		Response response = rpc("getBioModelXML", null);
		assertEquals(Status.SUCCESS_OK, response.getStatus());
		assertEquals("reply to getBioModelXML", replyOf(response));
		assertEquals(List.of("getBioModelXML"), forwarded);
	}

	@Test
	public void switchOn_aDesktopOf83OrLaterIsNotRefused() throws Exception {
		System.setProperty(PropertyLoader.legacyClientRefusalMessage, MESSAGE);
		assertPreferences(rpc("getPreferences", "Rel_Version_8.3.5_build_2"));
		assertEquals(List.of("getPreferences"), forwarded);
	}
}
