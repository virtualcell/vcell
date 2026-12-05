package org.vcell.restq.apiclient;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.message.server.dispatcher.RunRequestProcessor;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.SimulationResourceApi;
import org.vcell.restq.Simulations.SimulationStatusPersistentRecord;
import org.vcell.restq.Simulations.SimulationStatusPersistentRecord.Status;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.errors.exceptions.ConflictWebException;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * v1 start, stop and status through the request table (docs/sched-run-request-proposal.md §3.8, the "v1 (2c)"
 * tests of §5). vcell-rest records requests and writes no job row; sched is {@link SchedStandIn}: the real
 * {@code RunRequestProcessor} of vcell-server over sched's real engine, so writer and processor are tested together.
 */
@QuarkusTest
public class V1RunRequestTest {

	@ConfigProperty(name = "quarkus.http.test-port")
	Integer testPort;

	@Inject
	AgroalConnectionFactory agroalConnectionFactory;

	@Inject
	BioModelRestService bioModelRestService;

	@Inject
	SimulationRestService simulationRestService;

	private static String previousServerID;
	private static boolean previousMongoEnabled;

	private final KeycloakTestClient keycloakClient = new KeycloakTestClient();
	private final User owner = TestEndpointUtils.administratorUser;
	private KeyValue simKey;
	private String bmKey;
	private AdminDBTopLevel adminDb;
	private SchedStandIn sched;

	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
		previousServerID = PropertyLoader.getProperty(PropertyLoader.vcellServerIDProperty, null);
		PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, "TEST2");
		previousMongoEnabled = VCMongoMessage.enabled;
		VCMongoMessage.enabled = false;
	}

	@AfterAll
	public static void restoreConfig() {
		if (previousServerID != null) PropertyLoader.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
		VCMongoMessage.enabled = previousMongoEnabled;
	}

	@BeforeEach
	public void saveModel() throws Exception {
		BioModelRep rep = save(owner);
		simKey = rep.getSimKeyList()[0];
		bmKey = rep.getBmKey().toString();
		adminDb = new AdminDBTopLevel(agroalConnectionFactory);
		sched = new SchedStandIn(agroalConnectionFactory);
	}

	@AfterEach
	public void cleanup() throws Exception {
		simulationRestService.setRaceHookForTesting(null);
		TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
	}

	@Test
	public void aStartIsStartRequestedUntilSchedsPassThenTheRunsOwnStatus() throws Exception {
		Assertions.assertTrue(start().isEmpty(), "the response is an empty list");
		Assertions.assertNull(sched.schedDb.getLatestSimulationJobStatus(simKey, 0), "vcell-rest writes no job row");
		SimRunRequest request = onlyPending();
		Assertions.assertEquals(SimRunRequest.Kind.START, request.kind());
		Assertions.assertEquals(owner.getID(), request.requesterKey(), "the caller is the requester");
		Assertions.assertEquals("TEST2", request.serverID().toString(), "this vcell-rest's site");
		Assertions.assertEquals(Status.START_REQUESTED, status().status());

		sched.processRunRequests();
		Assertions.assertEquals(SimRunRequest.State.ACCEPTED, adminDb.getSimRunRequest(request.id(), true).state());
		Assertions.assertEquals(Status.WAITING, status().status(), "the run's own status");
	}

	/**
	 * Simulations keep their key across saved versions, so a rerun starts from the previous run's COMPLETED. While
	 * the start is pending, the status must not be that COMPLETED, or pyvcell would take it as the new run's.
	 */
	@Test
	public void aRerunOfACompletedSimulationNeverShowsTheOldCompletedWhileTheStartIsPending() throws Exception {
		runToCompletion();
		Assertions.assertEquals(Status.COMPLETED, status().status(), "precondition");

		start();
		Assertions.assertEquals(Status.START_REQUESTED, status().status(), "not the previous run's COMPLETED");
		Assertions.assertEquals(Status.START_REQUESTED, status().status(), "still pending: sched has not run");

		sched.processRunRequests();
		Assertions.assertEquals(Status.WAITING, status().status(), "the new run");
	}

	/**
	 * A poll that overlaps sched's pass: sched commits the new run's rows and marks the START ACCEPTED between the
	 * status's two reads. The poll must not return the previous run's COMPLETED (pyvcell treats it as terminal and
	 * would return the old results). Reading the pending requests before the job rows guarantees it.
	 */
	@Test
	public void aPollOverlappingSchedsAcceptanceNeverReturnsThePreviousRunsCompleted() throws Exception {
		runToCompletion();
		start();
		AtomicBoolean schedRan = new AtomicBoolean();
		simulationRestService.setRaceHookForTesting(point -> {
			if (point == SimulationRestService.RacePoint.STATUS_BETWEEN_READS && schedRan.compareAndSet(false, true)) {
				try {
					Assertions.assertEquals(1, sched.processRunRequests(), "sched accepts the start between the reads");
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			}
		});
		Status overlapping = status().status();
		Assertions.assertTrue(schedRan.get(), "precondition: the pass ran between the two reads");
		Assertions.assertNotEquals(Status.COMPLETED, overlapping, "the previous run's COMPLETED, returned for the new start");
		Assertions.assertEquals(Status.WAITING, status().status(), "the next poll sees the new run");
	}

	@Test
	public void aSecondStartWhilePendingOrRunningIsAConflict() throws Exception {
		start();
		ConflictWebException pending = Assertions.assertThrows(ConflictWebException.class, this::start, "a start is pending");
		Assertions.assertTrue(pending.getMessage().startsWith(SimulationRestService.PROBLEM_SIMULATION_RUNNING), pending.getMessage());
		Assertions.assertEquals(1, adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).size(), "no second request");

		sched.processRunRequests();
		ConflictWebException running = Assertions.assertThrows(ConflictWebException.class, this::start, "a run is active");
		Assertions.assertTrue(running.getMessage().startsWith(SimulationRestService.PROBLEM_SIMULATION_RUNNING), running.getMessage());
		Assertions.assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty(), "no request recorded");
	}

	@Test
	public void aSecondStartWhileRunningIs409OverHttp() throws Exception {
		start();
		sched.processRunRequests();
		ApiException e = Assertions.assertThrows(ApiException.class,
				() -> new SimulationResourceApi(adminApiClient()).startSimulation(simKey.toString()));
		Assertions.assertEquals(409, e.getCode(), "not 500 as before step 2c");
	}

	@Test
	public void aStartOverThePerScanLimitIsAConflictForANonAdminAndRecordsNothing() throws Exception {
		User nonAdmin = TestEndpointUtils.vcellNagiosUser;
		KeyValue nonAdminSim = save(nonAdmin).getSimKeyList()[0];
		String previous = PropertyLoader.getProperty(PropertyLoader.maxJobsPerScan, null);
		PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, "0"); // the test model has one job
		try {
			ConflictWebException e = Assertions.assertThrows(ConflictWebException.class,
					() -> simulationRestService.startSimulation(nonAdminSim.toString(), nonAdmin));
			Assertions.assertTrue(e.getMessage().startsWith(SimulationRestService.PROBLEM_TOO_MANY_JOBS), e.getMessage());
			Assertions.assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(nonAdminSim, true).isEmpty(), "no request row");

			// an admin owner is not limited
			Assertions.assertTrue(start().isEmpty());
			Assertions.assertEquals(1, adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).size());
		} finally {
			PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, previous != null ? previous : "100");
		}
	}

	/**
	 * Review of #2316, finding 4: admin status is asked only for a scan over the per-scan limit, so an ordinary start
	 * makes no admin query and cannot fail on one.
	 */
	@Test
	public void anOrdinaryStartAsksNoAdminQuestion() throws Exception {
		SimRunRequest request = simulationRestService.recordStartRequest(simulationRestService.readSimulationRep(simKey), owner,
				user -> { throw new AssertionError("admin status asked for a start within the limit"); });
		Assertions.assertEquals(SimRunRequest.State.PENDING, request.state());
	}

	@Test
	public void aStopWhileAStartIsPendingCancelsItAndItNeverRuns() throws Exception {
		runToCompletion();
		start();
		SimRunRequest pendingStart = onlyPending();

		Assertions.assertTrue(stop().isEmpty());
		SimRunRequest cancelled = adminDb.getSimRunRequest(pendingStart.id(), true);
		Assertions.assertEquals(SimRunRequest.State.REJECTED, cancelled.state());
		Assertions.assertEquals(SimulationRestService.PROBLEM_CANCELLED, cancelled.problem());

		int completedTask = sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID();
		sched.processRunRequests(); // the STOP of the completed run: a no-op in the database
		Assertions.assertEquals(completedTask, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID(), "the start never ran");
		Assertions.assertEquals(Status.COMPLETED, status().status(), "back to the previous run's status");
	}

	@Test
	public void aStopOfASimulationThatNeverRanCancelsThePendingStartAndRecordsNoStop() throws Exception {
		start();
		stop();
		Assertions.assertTrue(adminDb.getPendingSimRunRequestsOfSimulation(simKey, true).isEmpty(), "no STOP: there is no run");
		Assertions.assertEquals(0, sched.processRunRequests());
		Assertions.assertNull(sched.schedDb.getLatestSimulationJobStatus(simKey, 0), "never ran");
		Assertions.assertEquals(Status.NEVER_RAN, status().status(), "status as before the start (never an empty body)");
	}

	@Test
	public void aStopWithNoActiveRunStillRecordsAStopOfTheLatestRunAndLeadsToOneKill() throws Exception {
		runToCompletion();
		int run = sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID() >> 4;

		stop();
		SimRunRequest stopRequest = onlyPending();
		Assertions.assertEquals(SimRunRequest.Kind.STOP, stopRequest.kind());
		Assertions.assertEquals(run, stopRequest.runID(), "the latest run, although it ended");
		Assertions.assertEquals(Status.STOP_REQUESTED, status().status());

		sched.processRunRequests();
		Assertions.assertEquals(List.of("_" + simKey + "_"), sched.killJobsCalls, "one site-filtered kill (stray processes)");
		Assertions.assertEquals(List.of(), sched.killJobsNamedCalls, "no job was active, so no precise kill");
		Assertions.assertEquals(Status.COMPLETED, status().status(), "the ended run is untouched");
	}

	@Test
	public void aStopIsStopRequestedThenStoppedWithOneKill() throws Exception {
		start();
		sched.processRunRequests();

		stop();
		Assertions.assertEquals(Status.STOP_REQUESTED, status().status());
		Assertions.assertEquals(SchedulerStatus.WAITING, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus(),
				"vcell-rest writes no job row");

		sched.processRunRequests();
		Assertions.assertEquals(Status.STOPPED, status().status());
		Assertions.assertEquals(List.of(), sched.killJobsCalls, "the stop succeeded: no broad kill (#2442)");
		Assertions.assertEquals(List.of(List.of(sched.jobNameOfLatestTask(simKey, 0))), sched.killJobsNamedCalls,
				"one precise kill of the stopped task");
	}

	/**
	 * The simulation is deleted between vcell-rest's lookup and the insert (prod's cleanup sweep, docs proposal
	 * §3.5): the start is 404, not 500.
	 */
	@Test
	public void aStartWhoseSimulationIsDeletedAfterTheLookupIs404() throws Exception {
		ApiClient client = adminApiClient();
		// the lookup and the checks pass; then the simulation is deleted; then the insert finds none
		simulationRestService.setRaceHookForTesting(point -> {
			if (point == SimulationRestService.RacePoint.START_BEFORE_INSERT) {
				try {
					TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			}
		});
		ApiException e = Assertions.assertThrows(ApiException.class,
				() -> new SimulationResourceApi(client).startSimulation(simKey.toString()));
		Assertions.assertEquals(404, e.getCode(), e.getResponseBody());
	}

	/**
	 * vcell-rest caches simulation lookups and never evicts them. A start or stop of a simulation that was deleted
	 * after it was cached must still be 404, so the write paths read the simulation from the database.
	 */
	@Test
	public void aStartOrStopOfADeletedSimulationIs404EvenWhenItsLookupIsCached() throws Exception {
		runToCompletion(); // a run exists, so a stop would otherwise record a STOP
		ApiClient client = adminApiClient();
		Assertions.assertNotNull(simulationRestService.getSimulationRep(simKey), "cached");
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);

		ApiException stop = Assertions.assertThrows(ApiException.class,
				() -> new SimulationResourceApi(client).stopSimulation(simKey.toString()));
		Assertions.assertEquals(404, stop.getCode(), stop.getResponseBody());
		ApiException start = Assertions.assertThrows(ApiException.class,
				() -> new SimulationResourceApi(client).startSimulation(simKey.toString()));
		Assertions.assertEquals(404, start.getCode(), start.getResponseBody());
	}

	/** The normal pairing (as pyvcell sends it): the saved BioModel's key with that version's simulation key. */
	@Test
	public void theStatusOfASimulationOfTheGivenBioModelIsAnswered() throws Exception {
		SimulationResourceApi api = new SimulationResourceApi(adminApiClient());
		start();
		Assertions.assertEquals(org.vcell.restclient.model.Status.START_REQUESTED,
				api.getSimulationStatus(simKey.toString(), bmKey, null).getStatus());
	}

	/** Input validation: the simulation must belong to the given BioModel; a mismatched pair is answered like an unknown simulation. */
	@Test
	public void theStatusOfASimulationOfAnotherUsersBioModelIs404() throws Exception {
		KeyValue otherUsersSim = save(TestEndpointUtils.vcellNagiosUser).getSimKeyList()[0];
		// the other simulation has a status to answer (a pending start), so only the validation makes this 404
		simulationRestService.startSimulation(otherUsersSim.toString(), TestEndpointUtils.vcellNagiosUser);
		SimulationResourceApi api = new SimulationResourceApi(adminApiClient());

		ApiException mismatched = Assertions.assertThrows(ApiException.class,
				() -> api.getSimulationStatus(otherUsersSim.toString(), bmKey, null));
		Assertions.assertEquals(404, mismatched.getCode(), mismatched.getResponseBody());
		ApiException unknown = Assertions.assertThrows(ApiException.class,
				() -> api.getSimulationStatus("999999999", bmKey, null));
		Assertions.assertEquals(404, unknown.getCode(), "an unknown simulation is answered the same way");
	}

	/** A simulation added in a later version of the same model is not one of this version's simulations. */
	@Test
	public void theStatusOfASimulationThisVersionDoesNotLinkIs404() throws Exception {
		BioModel firstVersion = bioModelRestService.save(owner, XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel()), "VersionedTestBioModel", null);
		BioModelRep firstRep = bioModelRestService.getBioModelRep(firstVersion.getVersion().getVersionKey(), owner);
		firstVersion.getSimulationContext(0).copySimulation(firstVersion.getSimulation(0));
		BioModel secondVersion = bioModelRestService.save(owner, XmlHelper.bioModelToXML(firstVersion), null, null);
		BioModelRep secondRep = bioModelRestService.getBioModelRep(secondVersion.getVersion().getVersionKey(), owner);
		KeyValue addedSim = java.util.Arrays.stream(secondRep.getSimKeyList())
				.filter(k -> !java.util.Arrays.asList(firstRep.getSimKeyList()).contains(k))
				.findFirst().orElseThrow(() -> new AssertionError("the second version has a new simulation"));
		SimulationResourceApi api = new SimulationResourceApi(adminApiClient());
		// the added simulation has a status to answer (a pending start), so only the validation makes this 404
		simulationRestService.startSimulation(addedSim.toString(), owner);

		ApiException e = Assertions.assertThrows(ApiException.class,
				() -> api.getSimulationStatus(addedSim.toString(), firstRep.getBmKey().toString(), null));
		Assertions.assertEquals(404, e.getCode(), e.getResponseBody());
		Assertions.assertEquals(org.vcell.restclient.model.Status.START_REQUESTED,
				api.getSimulationStatus(addedSim.toString(), secondRep.getBmKey().toString(), null).getStatus(),
				"with the version that links it, the status is answered");
	}

	// ---- round 3: a START that sched rejects must not show the previous run's status; cancel mid-start ----

	@Test
	public void aStartSchedRejectsAsTooManyJobsIsFailedNotThePreviousRunsCompleted() throws Exception {
		User nonAdmin = TestEndpointUtils.vcellNagiosUser;
		BioModelRep rep = save(nonAdmin);
		KeyValue sim = rep.getSimKeyList()[0];
		String bm = rep.getBmKey().toString();
		simulationRestService.startSimulation(sim.toString(), nonAdmin);
		String previous = PropertyLoader.getProperty(PropertyLoader.maxJobsPerScan, null);
		PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, "0"); // lowered after the request was recorded
		try {
			sched.processRunRequests(); // the real processor rejects it
		} finally {
			PropertyLoader.setProperty(PropertyLoader.maxJobsPerScan, previous != null ? previous : "100");
		}
		SimulationStatusPersistentRecord status = simulationRestService.getBioModelSimulationStatus(sim.toString(), bm, nonAdmin);
		Assertions.assertEquals(Status.FAILED, status.status(), "never ran, and the start was rejected: not an empty body");
		Assertions.assertTrue(status.details().contains("too-many-jobs"), status.details());
	}

	@Test
	public void aStartRejectedAsInternalErrorAfterACompletedRunIsFailedNotCompleted() throws Exception {
		assertRejectedStartIsFailed(RunRequestProcessor.PROBLEM_INTERNAL_ERROR, "run 1 was created with 1 of 3 jobs and was stopped");
	}

	@Test
	public void aStartRejectedAsSimulationRunningShowsTheStoredStatusNotFailed() throws Exception {
		runToCompletion();
		start();
		SimRunRequest pendingStart = onlyPending();
		Assertions.assertTrue(adminDb.completeSimRunRequest(pendingStart.id(), SimRunRequest.State.REJECTED, null,
				SimulationRestService.PROBLEM_SIMULATION_RUNNING, "run 1 was started on site OTHER", true));

		Assertions.assertEquals(Status.COMPLETED, status().status(),
				"simulation-running means another run is going: the stored status, never FAILED");
	}

	/**
	 * The real race: a competing run (here an RPC start through sched's engine) is created after v1's active check and
	 * before the request is inserted, so the request's baseTaskID already is that run. Sched rejects the start as
	 * simulation-running; the v1 status must follow the running run, not report FAILED while it runs to completion.
	 */
	@Test
	public void aStartThatLosesARaceToAnotherRunShowsThatRunsStatusNotFailed() throws Exception {
		simulationRestService.setRaceHookForTesting(point -> {
			if (point == SimulationRestService.RacePoint.START_BEFORE_INSERT) {
				try {
					sched.engine.onStartRequest(new VCSimulationIdentifier(simKey, owner), owner, 1, sched.schedDb,
							SchedStandIn.discardingSession(), SchedStandIn.discardingSession());
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
			}
		});
		start();
		simulationRestService.setRaceHookForTesting(null);
		SimRunRequest request = onlyPending();
		int competingTask = sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID();
		Assertions.assertEquals(competingTask, request.baseTaskID(), "precondition: the request was recorded against the competing run");

		sched.processRunRequests();
		SimRunRequest decided = adminDb.getSimRunRequest(request.id(), true);
		Assertions.assertEquals(SimRunRequest.State.REJECTED, decided.state());
		Assertions.assertEquals(SimulationRestService.PROBLEM_SIMULATION_RUNNING, decided.problem());

		Assertions.assertEquals(Status.WAITING, status().status(), "the running run's status, not FAILED");
	}

	/** A rejected start is superseded by a later start that sched accepts. */
	@Test
	public void aLaterAcceptedStartSupersedesARejectedOne() throws Exception {
		assertRejectedStartIsFailed(RunRequestProcessor.PROBLEM_INTERNAL_ERROR, "test");
		start();
		Assertions.assertEquals(Status.START_REQUESTED, status().status());
		sched.processRunRequests();
		Assertions.assertEquals(Status.WAITING, status().status(), "the new run");
	}

	/** A start that sched rejects (decided as sched does) after a completed run; the status must not be that COMPLETED. */
	private void assertRejectedStartIsFailed(String problem, String detail) throws Exception {
		runToCompletion();
		start();
		SimRunRequest pendingStart = onlyPending();
		Assertions.assertTrue(adminDb.completeSimRunRequest(pendingStart.id(), SimRunRequest.State.REJECTED, null, problem, detail, true));

		SimulationStatusPersistentRecord status = status();
		Assertions.assertEquals(Status.FAILED, status.status(), "not the previous run's COMPLETED");
		Assertions.assertTrue(status.details().contains(problem) && status.details().contains(detail), status.details());
	}

	/**
	 * The real processor and the real writer: a v1 stop cancels the START after sched's poll read it and before sched
	 * starts it. No run is created; the stop of the completed run is a no-op; the status returns to the previous run's.
	 */
	@Test
	public void aStopThatCancelsAStartBetweenSchedsPollAndItsStartCreatesNoRun() throws Exception {
		runToCompletion();
		int completedTask = sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID();
		start();
		SimRunRequest pendingStart = onlyPending();
		sched.afterPoll = () -> {
			try {
				stop();
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		};

		Assertions.assertEquals(1, sched.processRunRequests(), "the poll read the start");
		SimRunRequest cancelled = adminDb.getSimRunRequest(pendingStart.id(), true);
		Assertions.assertEquals(SimulationRestService.PROBLEM_CANCELLED, cancelled.problem());
		Assertions.assertEquals(completedTask, sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID(), "no run was created");

		sched.processRunRequests(); // the STOP of the completed run
		Assertions.assertEquals(Status.COMPLETED, status().status(), "back to the previous run's status");
	}

	@Test
	public void aStopThatCancelsTheFirstStartBetweenSchedsPollAndItsStartLeavesItNeverRan() throws Exception {
		start();
		sched.afterPoll = () -> {
			try {
				stop();
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		};
		sched.processRunRequests();

		Assertions.assertNull(sched.schedDb.getLatestSimulationJobStatus(simKey, 0), "no run was created");
		Assertions.assertEquals(Status.NEVER_RAN, status().status());
		Assertions.assertEquals(List.of(), sched.killJobsCalls);
	}

	@Test
	public void cleanupDeletesDecidedRequestsAndNeverAPendingOne() throws Exception {
		start();
		SimRunRequest accepted = onlyPending();
		sched.processRunRequests();
		stop();
		SimRunRequest pendingStop = onlyPending();

		// a negative retention makes every decided row "old"
		Assertions.assertTrue(simulationRestService.deleteFinishedRunRequests(Duration.ofHours(-1)) >= 1);
		Assertions.assertNull(adminDb.getSimRunRequest(accepted.id(), true), "the ACCEPTED start is deleted");
		Assertions.assertNotNull(adminDb.getSimRunRequest(pendingStop.id(), true), "a PENDING request is never deleted");

		Assertions.assertEquals(0, simulationRestService.deleteFinishedRunRequests(Duration.ofHours(24)),
				"nothing decided more than 24 h ago");
	}

	private List<?> start() throws Exception {
		return simulationRestService.startSimulation(simKey.toString(), owner);
	}

	private List<?> stop() throws Exception {
		return simulationRestService.stopSimulation(simKey.toString(), owner);
	}

	private SimulationStatusPersistentRecord status() throws Exception {
		return simulationRestService.getBioModelSimulationStatus(simKey.toString(), bmKey, owner);
	}

	private SimRunRequest onlyPending() throws Exception {
		List<SimRunRequest> pending = adminDb.getPendingSimRunRequestsOfSimulation(simKey, true);
		Assertions.assertEquals(1, pending.size(), pending.toString());
		return pending.get(0);
	}

	/** Start through v1 and let sched start and complete the run. */
	private void runToCompletion() throws Exception {
		start();
		sched.processRunRequests();
		writeStatus(sched.schedDb, SchedulerStatus.RUNNING);
		writeStatus(sched.schedDb, SchedulerStatus.COMPLETED);
	}

	private void writeStatus(SimulationDatabaseDirect db, SchedulerStatus status) throws Exception {
		SimulationJobStatus old = db.getLatestSimulationJobStatus(simKey, 0);
		db.updateSimulationJobStatus(new SimulationJobStatus(old.getServerID(), old.getVCSimulationIdentifier(), 0, old.getSubmitDate(),
				status, old.getTaskID(), SimulationMessage.workerProgress(1.0), old.getSimulationQueueEntryStatus(), old.getSimulationExecutionStatus()));
	}

	private BioModelRep save(User user) throws Exception {
		String xml = XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel());
		BioModel saved = bioModelRestService.save(user, xml, null, null);
		return bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), user);
	}

	private ApiClient adminApiClient() throws Exception {
		ApiClient client = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestEndpointUtils.TestOIDCUsers.alice);
		TestEndpointUtils.mapApiClientToAdmin(client);
		return client;
	}
}
