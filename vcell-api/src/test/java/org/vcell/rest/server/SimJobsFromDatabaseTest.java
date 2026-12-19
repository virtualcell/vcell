package org.vcell.rest.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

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
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.BioModelLink;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.SimulationJobStatus.SimulationQueueID;
import cbit.vcell.server.SimulationQueueEntryStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.SimulationMetadata;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;

/**
 * {@code GET /api/v0/simtask} and {@code GET /api/v0/simstatus} are answered from the database, not by an RPC to sched
 * over {@code simReq} (plan §5.1.2 item 2, D-26), with the same query (the caller's own jobs) and the same response.
 * The database is stood in for at {@code RestDatabaseService}'s seams; {@code SimulationDatabaseDirect}'s query is the
 * one sched answered the RPC with.
 */
@Tag("Fast")
public class SimJobsFromDatabaseTest {

	private static final User OWNER = new User("jdoe", new KeyValue("4567"));
	private static final Map<String, User> TOKENS = Map.of("owner-token", OWNER);
	private static final KeyValue SIM = new KeyValue("301234567");

	/** The job queries and status reads that reached the database. */
	private final List<String> reads = new ArrayList<>();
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

	private static SimulationJobStatus completedJob() {
		Date submitted = new Date(1_764_460_800_000L);
		SimulationExecutionStatus exe = new SimulationExecutionStatus(submitted, "compute-7", submitted, submitted, true,
				new HtcJobID("1234567", HtcJobID.BatchSystemType.SLURM));
		return new SimulationJobStatus(VCellServerID.getServerID("REL"), new VCSimulationIdentifier(SIM, OWNER), 0, submitted,
				SchedulerStatus.COMPLETED, 48,
				SimulationMessage.create(SimulationMessage.DetailedState.WORKEREVENT_COMPLETED, "done", null),
				new SimulationQueueEntryStatus(submitted, 0, SimulationQueueID.QUEUE_ID_NULL), exe);
	}

	/** The database: one completed job of OWNER's simulation, for the owner's query only. */
	private final class FakeRestDatabaseService extends RestDatabaseService {
		@Override
		protected SimpleJobStatus[] getSimpleJobStatus(User vcellUser, SimpleJobStatusQuerySpec spec) {
			reads.add("jobs of " + spec.userid + " sim " + spec.simId);
			if (!OWNER.getName().equals(spec.userid)) {
				return new SimpleJobStatus[0];
			}
			SimulationJobStatus job = completedJob();
			SimulationMetadata md = new SimulationMetadata(job.getVCSimulationIdentifier(), "Simulation 3", OWNER, null, null, null, null, 1);
			BioModelLink link = new BioModelLink("201234567", "201000000", "My model", "211234567", "211000000", "Application 1");
			return new SimpleJobStatus[]{new SimpleJobStatus(md, link, job, null)};
		}

		@Override
		public SimulationStatus[] getSimulationStatus(KeyValue[] simulationKeys, User vcellUser) {
			reads.add("status of " + Arrays.toString(simulationKeys));
			return new SimulationStatus[]{new SimulationStatus(new SimulationJobStatus[]{completedJob()})};
		}

		@Override
		public SimulationRep getSimulationRep(KeyValue key) {
			return new SimulationRep(key, new BigDecimal(key.toString()), "Simulation 3", OWNER, new KeyValue("7"), null,
					new MathOverrides.Element[0]);
		}
	}

	@BeforeEach
	public void startApplication() throws Exception {
		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory("v0-scripts").toFile();
		// no RPC service and no messaging: these paths must not need them
		VCellApiApplication app = new VCellApiApplication(new FakeRestDatabaseService(), new FakeUserService(),
				null, null, null, null, null, scripts);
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

	private static String text(Response response) throws Exception {
		return response.getEntity() == null ? "" : response.getEntity().getText();
	}

	@Test
	public void simtaskListsTheCallersJobsFromTheDatabase() throws Exception {
		Response response = get("/api/v0/simtask?simId=" + SIM + "&completed=on", "owner-token");

		assertEquals(Status.SUCCESS_OK, response.getStatus(), text(response));
		String body = text(response);
		assertTrue(body.contains("\"simKey\":\"301234567\""), body);
		assertTrue(body.contains("\"userName\":\"jdoe\""), body);
		assertTrue(body.contains("\"taskId\":48"), body);
		assertTrue(body.contains("\"schedulerStatus\":\"completed\""), body);
		assertEquals(List.of("jobs of jdoe sim 301234567"), reads);
	}

	@Test
	public void simstatusReadsTheJobsAndThenTheirSimulationsStatusFromTheDatabase() throws Exception {
		Response response = get("/api/v0/simstatus?simId=" + SIM + "&completed=on", "owner-token");

		assertEquals(Status.SUCCESS_OK, response.getStatus(), text(response));
		String body = text(response);
		assertTrue(body.contains("\"statusString\""), body);
		assertTrue(body.contains("\"bStatusCompleted\":true"), body);
		assertTrue(body.contains("\"bioModelLink\""), body);
		assertEquals(List.of("jobs of jdoe sim 301234567", "status of [301234567]"), reads);
	}

	/** As before: an anonymous caller's query is for the placeholder user, so it finds no jobs. */
	@Test
	public void anAnonymousCallerQueriesAsThePlaceholderUser_andGetsNoJobs() throws Exception {
		Response tasks = get("/api/v0/simtask", null);
		Response statuses = get("/api/v0/simstatus", null);

		assertEquals(Status.SUCCESS_OK, tasks.getStatus());
		assertEquals("[]", text(tasks).trim());
		assertEquals(Status.SUCCESS_OK, statuses.getStatus());
		assertEquals("[]", text(statuses).trim());
		String placeholder = VCellApiApplication.DUMMY_USER.getName();
		assertEquals(List.of("jobs of " + placeholder + " sim null", "jobs of " + placeholder + " sim null"), reads);
	}
}
