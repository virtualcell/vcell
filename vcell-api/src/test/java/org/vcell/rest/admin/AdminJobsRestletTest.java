package org.vcell.rest.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
import org.restlet.data.Method;
import org.restlet.data.Reference;
import org.restlet.data.Status;
import org.vcell.rest.UserService;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.server.RestDatabaseService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationJobStatus;

/**
 * Admin endpoints require an administrator: {@code /api/v0/admin/jobs} answers 401 without a valid token and 403 to any
 * account without the admins claim (the guest included), and an administrator's query returns at most
 * {@value AdminJobsRestlet#MAX_ROWS_LIMIT} rows whatever it asks for.
 */
@Tag("Fast")
public class AdminJobsRestletTest {

	private static final String ADMIN_TOKEN = "admin-token";
	private static final String USER_TOKEN = "user-token";
	private static final String GUEST_TOKEN = "guest-token";
	private static final User ADMIN = new User("anAdmin", new KeyValue("5"));
	private static final User USER = new User("alice", new KeyValue("17"));

	private final List<SimpleJobStatusQuerySpec> queries = new ArrayList<>();
	private String previousPrefix;
	private Application previousApplication;
	private Restlet root;

	private static final class FakeUserService extends UserService {
		FakeUserService() { super(null); }

		@Override
		public ApiAccessToken getApiAccessToken(String token, boolean validateJwt) {
			User user = ADMIN_TOKEN.equals(token) ? ADMIN : USER_TOKEN.equals(token) ? USER : GUEST_TOKEN.equals(token) ? User.VCELL_GUEST : null;
			return user == null ? null : new ApiAccessToken(new KeyValue("1"), token, new KeyValue("2"), user,
					new Date(), new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created);
		}
	}

	private static final class FakeRestDatabaseService extends RestDatabaseService {
		@Override
		public SpecialUser.SPECIAL_CLAIM[] getSpecialClaims(User user) {
			return ADMIN.equals(user) ? new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.admins}
					: new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.publicationEditors};
		}
	}

	private final class FakeAdminService extends AdminService {
		FakeAdminService() throws Exception { super(null, null); }

		@Override
		public SimulationJobStatus[] query(SimpleJobStatusQuerySpec querySpec) {
			queries.add(querySpec);
			return new SimulationJobStatus[0];
		}
	}

	@BeforeEach
	public void startApplication() throws Exception {
		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory("v0-scripts").toFile();
		VCellApiApplication app = new VCellApiApplication(new FakeRestDatabaseService(), new FakeUserService(), null, null,
				new FakeAdminService(), null, null, scripts);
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

	private Response get(String pathAndQuery, String token) {
		Request request = new Request(Method.GET, "http://localhost:8080" + pathAndQuery);
		request.getResourceRef().setBaseRef("http://localhost:8080");
		request.setOriginalRef(request.getResourceRef().getTargetRef());
		if (token != null) {
			ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
			cr.setRawValue(token);
			request.setChallengeResponse(cr);
		}
		Response response = new Response(request);
		root.handle(request, response);
		return response;
	}

	@Test
	public void anAnonymousCallerIsRefused() {
		assertEquals(Status.CLIENT_ERROR_UNAUTHORIZED, get("/api/v0/admin/jobs", null).getStatus());
		assertEquals(Status.CLIENT_ERROR_UNAUTHORIZED, get("/api/v0/admin/jobs", "unknown-token").getStatus());
		assertEquals(List.of(), queries);
	}

	@Test
	public void aNonAdministratorIsRefused() {
		assertEquals(Status.CLIENT_ERROR_FORBIDDEN, get("/api/v0/admin/jobs?userid=alice", USER_TOKEN).getStatus());
		assertEquals(Status.CLIENT_ERROR_FORBIDDEN, get("/api/v0/admin/jobs", GUEST_TOKEN).getStatus());
		assertEquals(List.of(), queries);
	}

	@Test
	public void anAdministratorGetsTheJobs() {
		assertEquals(Status.SUCCESS_OK, get("/api/v0/admin/jobs?maxRows=50", ADMIN_TOKEN).getStatus());
		assertEquals(1, queries.size());
		assertEquals(50, queries.get(0).maxRows);
	}

	@Test
	public void maxRowsIsCapped() {
		get("/api/v0/admin/jobs?maxRows=100000000", ADMIN_TOKEN);
		get("/api/v0/admin/jobs?maxRows=-1", ADMIN_TOKEN);
		get("/api/v0/admin/jobs?query=" + Reference.encode("{\"maxRows\":100000000}"), ADMIN_TOKEN);
		assertEquals(List.of(AdminJobsRestlet.MAX_ROWS_LIMIT, AdminJobsRestlet.MAX_ROWS_LIMIT, AdminJobsRestlet.MAX_ROWS_LIMIT),
				queries.stream().map(q -> q.maxRows).toList());
	}
}
