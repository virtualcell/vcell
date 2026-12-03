package org.vcell.restq.apiclient;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * A v1 restart after the job finished is accepted (docs/sched-status-guard-proposal.md, change C). Since step 2c
 * (docs/sched-run-request-proposal.md §3.8) the start is recorded as a request and sched writes the job rows.
 *
 * <p>vcell-rest used to read job statuses through its own cache. A v1 start cached the new task as
 * WAITING; sched then ran and completed the job, writing to the database behind that cache; a second v1
 * start on the same pod within 30 minutes still saw WAITING and refused with "running already". With
 * vcell-rest reading the database, the restart sees COMPLETED and creates the next task.
 */
@QuarkusTest
public class V1RestartAfterCompletionTest {

	@Inject
	AgroalConnectionFactory agroalConnectionFactory;

	@Inject
	BioModelRestService bioModelRestService;

	@Inject
	SimulationRestService simulationRestService;

	private static String previousServerID;
	private static boolean previousMongoEnabled;

	private final User owner = TestEndpointUtils.administratorUser;
	private KeyValue simKey;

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
		String xml = XmlHelper.bioModelToXML(TestEndpointUtils.getTestBioModel());
		BioModel saved = bioModelRestService.save(owner, xml, null, null);
		BioModelRep rep = bioModelRestService.getBioModelRep(saved.getVersion().getVersionKey(), owner);
		simKey = rep.getSimKeyList()[0];
	}

	@AfterEach
	public void cleanup() throws Exception {
		TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
	}

	@Test
	public void aV1RestartAfterSchedCompletedTheJobIsAccepted() throws Exception {
		// since step 2c a v1 start records a request and sched (the real RunRequestProcessor, via SchedStandIn) writes the job rows
		SchedStandIn sched = new SchedStandIn(agroalConnectionFactory);
		Assertions.assertTrue(simulationRestService.startSimulation(simKey.toString(), owner).isEmpty());
		sched.processRunRequests();
		int firstTask = sched.schedDb.getLatestSimulationJobStatus(simKey, 0).getTaskID();

		// sched runs and completes the job, writing to the database (not through vcell-rest)
		writeStatus(sched.schedDb, SchedulerStatus.RUNNING);
		writeStatus(sched.schedDb, SchedulerStatus.COMPLETED);

		Assertions.assertTrue(simulationRestService.startSimulation(simKey.toString(), owner).isEmpty(), "not refused");
		sched.processRunRequests();
		SimulationJobStatus second = sched.schedDb.getLatestSimulationJobStatus(simKey, 0);
		Assertions.assertEquals(SchedulerStatus.WAITING, second.getSchedulerStatus());
		Assertions.assertTrue(second.getTaskID() > firstTask, "a new task");
	}

	private void writeStatus(SimulationDatabaseDirect db, SchedulerStatus status) throws Exception {
		SimulationJobStatus old = db.getLatestSimulationJobStatus(simKey, 0);
		db.updateSimulationJobStatus(new SimulationJobStatus(old.getServerID(), old.getVCSimulationIdentifier(), 0, old.getSubmitDate(),
				status, old.getTaskID(), SimulationMessage.workerProgress(1.0), old.getSimulationQueueEntryStatus(), old.getSimulationExecutionStatus()));
	}
}
