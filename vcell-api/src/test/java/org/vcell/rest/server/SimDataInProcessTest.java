package org.vcell.rest.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.DataSetTimeSeries;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * {@code GET /api/v0/simdata/{key}} and {@code /simdata/{key}/jobindex/{n}} read results in-process
 * ({@link SimResultsReader}, over {@code DataSetControllerImpl}), not from the data service over {@code dataReq}
 * (plan §5.1.2 item 2, D-26). The results here are real files (a non-spatial IDA data set) in temporary primary and
 * secondary storage; the database's answers (access, simulation row, status) are stood in for, as in
 * {@link SimDataReadAccessTest}, which covers the access check.
 */
@Tag("Fast")
public class SimDataInProcessTest {

	private static final User OWNER = new User("owner1", new KeyValue("20"));
	private static final User ARCHIVED_OWNER = new User("archived1", new KeyValue("21"));   // results on secondary only
	private static final Map<String, User> TOKENS = Map.of("owner-token", OWNER, "archived-token", ARCHIVED_OWNER);
	private static final KeyValue SIM = new KeyValue("1001");
	private static final KeyValue ARCHIVED_SIM = new KeyValue("1002");
	private static final KeyValue NO_FILES_SIM = new KeyValue("1003");   // a row, a status with data, but no files

	@TempDir
	Path tmp;
	private File primary;
	private File secondary;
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

	/** The database: each user may read their own simulation, which has results. Storage is real. */
	private static final class FakeRestDatabaseService extends RestDatabaseService {
		FakeRestDatabaseService(SimResultsReader reader) {
			super(reader);
		}

		private static User ownerOf(KeyValue simKey) {
			return ARCHIVED_SIM.equals(simKey) ? ARCHIVED_OWNER : OWNER;
		}

		@Override
		protected boolean canReadResults(User caller, KeyValue simKey) {
			return caller != null && caller.getID().equals(ownerOf(simKey).getID());
		}

		@Override
		public SimulationRep getSimulationRep(KeyValue key) {
			return new SimulationRep(key, new BigDecimal(key.toString()), "sim", ownerOf(key), new KeyValue("7"), null,
					new MathOverrides.Element[0]);
		}

		@Override
		public SimulationStatus getSimulationStatus(KeyValue simulationKey, User vcellUser) {
			return null;   // no status row read; storage is asked
		}
	}

	/** A non-spatial (IDA) data set of job 0 of {@code simKey}, with variable A, in {@code root/<user>}. */
	private static void writeResults(File root, User owner, KeyValue simKey) throws Exception {
		File userDir = new File(root, owner.getName());
		Files.createDirectories(userDir.toPath());
		String base = "SimID_" + simKey + "_0_";
		Files.writeString(new File(userDir, base + ".log").toPath(),
				"IDAData logfile\nIDAData text format version 1\n" + base + ".ida\nKeepMost 1000\n");
		Files.writeString(new File(userDir, base + ".functions").toPath(), "##---------------------------------------------\n");
		Files.writeString(new File(userDir, base + ".ida").toPath(), "t:A:\n0.0 0.25\n1.0 0.75\n");
	}

	@BeforeEach
	public void startApplication() throws Exception {
		primary = Files.createDirectory(tmp.resolve("primary")).toFile();
		secondary = Files.createDirectory(tmp.resolve("secondary")).toFile();
		writeResults(primary, OWNER, SIM);
		writeResults(secondary, ARCHIVED_OWNER, ARCHIVED_SIM);
		Files.createDirectories(new File(primary, OWNER.getName()).toPath());

		previousPrefix = System.getProperty(PropertyLoader.vcellServerPrefixV0);
		System.setProperty(PropertyLoader.vcellServerPrefixV0, "/api/v0");
		File scripts = Files.createTempDirectory(tmp, "v0-scripts").toFile();
		// no RPC service and no messaging: these paths must not need them
		VCellApiApplication app = new VCellApiApplication(new FakeRestDatabaseService(new SimResultsReader(primary, secondary, 100_000)),
				new FakeUserService(), null, null, null, null, null, scripts);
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
		ChallengeResponse cr = new ChallengeResponse(ChallengeScheme.HTTP_OAUTH_BEARER);
		cr.setRawValue(token);
		request.setChallengeResponse(cr);
		Response response = new Response(request);
		root.handle(request, response);
		return response;
	}

	private static String text(Response response) throws Exception {
		return response.getEntity() == null ? "" : response.getEntity().getText();
	}

	@Test
	public void theTimeSeriesIsReadFromStorageInProcess() throws Exception {
		Response response = get("/api/v0/simdata/" + SIM + "/jobindex/0", "owner-token");

		assertEquals(Status.SUCCESS_OK, response.getStatus(), text(response));
		String body = text(response);
		assertTrue(body.contains("\"A\""), body);
		assertTrue(body.contains("0.75"), body);
	}

	@Test
	public void theMetadataIsReadFromStorageInProcess() throws Exception {
		Response response = get("/api/v0/simdata/" + SIM, "owner-token");

		assertEquals(Status.SUCCESS_OK, response.getStatus(), text(response));
		assertTrue(text(response).contains("\"A\""), text(response));
	}

	/** As rest-data: results only on secondary storage are found there, and no primary directory is created for them. */
	@Test
	public void resultsOnlyOnSecondaryStorageAreRead_withoutCreatingAPrimaryDirectory() throws Exception {
		Response response = get("/api/v0/simdata/" + ARCHIVED_SIM + "/jobindex/0", "archived-token");

		assertEquals(Status.SUCCESS_OK, response.getStatus(), text(response));
		assertTrue(text(response).contains("0.25"), text(response));
		assertFalse(new File(primary, ARCHIVED_OWNER.getName()).exists(), "a primary directory was created");
	}

	@Test
	public void theReaderReadsTimesAndValues() throws Exception {
		SimResultsReader reader = new SimResultsReader(primary, secondary, 100_000);
		DataSetTimeSeries series = reader.getDataSetTimeSeries(
				new VCSimulationDataIdentifier(new VCSimulationIdentifier(SIM, OWNER), 0), null);
		assertTrue(java.util.Arrays.asList(series.getVarNames()).contains("A"), java.util.Arrays.toString(series.getVarNames()));
		for (DataSetTimeSeries.VarData varData : series.varDatas) {
			if (varData.name.equals("t")) {
				assertArrayEquals(new double[]{0.0, 1.0}, varData.values);
			} else if (varData.name.equals("A")) {
				assertArrayEquals(new double[]{0.25, 0.75}, varData.values);
			}
		}
	}

	/** A user with no results directory anywhere: the data service's answer, a DataAccessException; nothing is created. */
	@Test
	public void missingResultsAreADataAccessException_andCreateNoDirectory() throws Exception {
		SimResultsReader reader = new SimResultsReader(primary, secondary, 100_000);
		User nobody = new User("nobody1", new KeyValue("99"));
		assertThrows(DataAccessException.class, () -> reader.getDataSetTimeSeries(
				new VCSimulationDataIdentifier(new VCSimulationIdentifier(NO_FILES_SIM, nobody), 0), null));
		assertFalse(new File(primary, nobody.getName()).exists());
		assertFalse(new File(secondary, nobody.getName()).exists());
	}
}
