package org.vcell.rest.health;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext.MathMappingCallback;
import cbit.vcell.mapping.SimulationContext.NetworkGenerationRequirements;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.SimRunRequestWriter;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.rest.server.SimResultsReader;
import org.vcell.util.BigString;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.UserInfo;

import java.util.ArrayList;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The {@code /health} simulation canary: every few minutes it saves a small model as the test user, runs its
 * simulation through to completion, reads its results, and deletes the model. {@code /health?check=sim} reports how
 * the latest attempt went and how long it took (submit through to completion).
 *
 * <p>No RPC (plan §5.1.2 item 2, D-26): the canary starts its simulation as {@code /api/v2} run control does, by
 * recording a START run request in the database for this site's sched ({@link SimRunRequestWriter}), and stops it the
 * same way. It follows the run in the database (the run request, then the simulation's job rows) and reads the results
 * in-process ({@link SimResultsReader}).
 */
public class HealthService {
	
	private static final long SIMULATION_TIME_WARNING = 45*1000;
	private static final long SIMULATION_TIMEOUT = 8*60*1000;
	private static final long SIMULATION_LOOP_START_DELAY = 60*1000;
	private static final long SIMULATION_LOOP_SLEEP = 5*60*1000;
	/** How often the canary reads its run request and its simulation's status while it waits. */
	static final long POLL_INTERVAL = 1000;
	/** How long the cleanup waits for sched to carry out a stop before it deletes the model. */
	static final long STOP_WAIT = 60*1000;
	
	Logger lg = LogManager.getLogger(HealthService.class);

	public enum HealthEventType {
		RUNSIM_START,
		RUNSIM_SUBMIT,
		RUNSIM_FAILED,
		RUNSIM_SUCCESS
	}
	
	public static class HealthEvent {
		public final long timestamp_MS;
		public final long transactionId;
		public final HealthEventType eventType;
		public final String message;
		
		public HealthEvent(long transactionId, HealthEventType eventType, String message) {
			this.timestamp_MS = System.currentTimeMillis();
			this.transactionId = transactionId;
			this.eventType = eventType;
			this.message = message;
		}
		
		public String toString() {
			return "HealthEvent("+transactionId+","+timestamp_MS+","+eventType+","+message;
		}
	}
	
	public static class NagiosStatus {
		String nagiosStatusName;
		int nagiosStatusCode;
		String message;
		Long elapsedTime_MS;
		String tags;
		
		// exit with parsed nagios code (0-OK,1-Warning,2-Critical,3-Unknown)
		NagiosStatus(String nagiosStatusName, int nagiosStatusCode, String message, Long elapsedTime_MS, String tags){
			this.nagiosStatusName = nagiosStatusName;
			this.nagiosStatusCode = nagiosStatusCode;
			this.message = message;
			this.elapsedTime_MS = elapsedTime_MS;
			this.tags = tags;
		}

		static NagiosStatus OK(Long elapsedTime_MS) {
			return new NagiosStatus("OK",0,null,elapsedTime_MS, "UP");
		}
		static NagiosStatus Warning(Long elapsedTime_MS) {
			return new NagiosStatus("Warning",1,null,elapsedTime_MS, "UP WARNING");
		}
		static NagiosStatus Critical(Long elapsedTime_MS, String message) {
			return new NagiosStatus("Critical",2,message,elapsedTime_MS, "DOWN");
		}
		static NagiosStatus Unknown() {
			return new NagiosStatus("Unknown",3,null,null, "WARNING");
		}
	}

	final DatabaseServerImpl databaseServer;
	final SimulationDatabaseDirect simulationDatabaseDirect;
	final SimRunRequestWriter runRequestWriter;
	final SimResultsReader simResultsReader;
	final AtomicLong eventSequence = new AtomicLong(0);
	final ConcurrentLinkedDeque<HealthEvent> healthEvents = new ConcurrentLinkedDeque<>();
	Thread runsimThread;
	final boolean bIgnoreCertProblems;
	final boolean bIgnoreHostMismatch;
	final UserInfo testUserinfo;

	/**
	 * @param runRequestWriter records the canary's start and stop requests (as v2 run control does)
	 * @param simResultsReader reads the canary's results in-process
	 */
	public HealthService(DatabaseServerImpl databaseServer, SimRunRequestWriter runRequestWriter, SimResultsReader simResultsReader,
						 boolean bIgnoreCertProblems, boolean bIgnoreHostMismatch,
						 UserInfo testUserinfo) {
		this.databaseServer = databaseServer;
		this.simulationDatabaseDirect = databaseServer == null ? null
				: new SimulationDatabaseDirect(databaseServer.getAdminDBTopLevel(), databaseServer, false);
		this.runRequestWriter = runRequestWriter;
		this.simResultsReader = simResultsReader;
		this.bIgnoreCertProblems = bIgnoreCertProblems;
		this.bIgnoreHostMismatch = bIgnoreHostMismatch;
		this.testUserinfo = testUserinfo;
	}
			
	private long simStartEvent() {
		long id = eventSequence.getAndIncrement();
		HealthEvent healthEvent = new HealthEvent(id, HealthEventType.RUNSIM_START, "starting simulation loop ("+id+")");
		addHealthEvent(healthEvent);
		return id;
	}
	
	/** Sched has accepted the start request: the simulation's jobs are submitted. */
	private void simSubmitEvent(long id, VCSimulationIdentifier vcSimId) {
		HealthEvent healthEvent = new HealthEvent(id, HealthEventType.RUNSIM_SUBMIT, "simulation "+vcSimId.getID()+"_0_0"+" submitted ("+id+")");
		addHealthEvent(healthEvent);
	}
	
	private void simFailed(long id, String message) {
		HealthEvent healthEvent = new HealthEvent(id, HealthEventType.RUNSIM_FAILED, "simulation failed ("+id+"): " + message);
		addHealthEvent(healthEvent);
	}
	
	private void simSuccess(long id) {
		HealthEvent healthEvent = new HealthEvent(id, HealthEventType.RUNSIM_SUCCESS, "simulation success ("+id+")");
		addHealthEvent(healthEvent);
	}
	
	private void addHealthEvent(HealthEvent healthEvent) {
		if (lg.isDebugEnabled()) {
			lg.debug(healthEvent.toString());
		}
		healthEvents.addFirst(healthEvent);
	}

	public HealthEvent[] query(long starttimestamp_MS, long endtimestamp_MS) {
		var eventList = new ArrayList<HealthEvent>();
        for (HealthEvent event : healthEvents) {
            if (event.timestamp_MS >= starttimestamp_MS && event.timestamp_MS <= endtimestamp_MS) {
                eventList.add(0, event);
            }
        }
        return eventList.toArray(new HealthEvent[0]);
	}

	public void start() {
		if (runsimThread!=null) {
			throw new RuntimeException("only call start() once.");
		}
		runsimThread = new Thread(() -> runsimLoop(), "runsim monitor thread");
		runsimThread.setDaemon(true);
		runsimThread.setPriority(Thread.currentThread().getPriority()-1);
		runsimThread.start();
	}
	
	private void runsimLoop() {
		try {
			Thread.sleep(SIMULATION_LOOP_START_DELAY);
		} catch (InterruptedException e1) {
		}
		User user = new User(testUserinfo.userid, testUserinfo.id);
		while (true) {
			runCanaryOnce(user);
			try {
				Thread.sleep(SIMULATION_LOOP_SLEEP);
			} catch (InterruptedException e) {
				lg.error(e.getMessage(), e);
			}
		}
	}

	/**
	 * One canary attempt, from {@link HealthEventType#RUNSIM_START} to {@link HealthEventType#RUNSIM_SUCCESS} or
	 * {@link HealthEventType#RUNSIM_FAILED}:
	 * <ol>
	 *   <li>save a fresh copy of the canary model as {@code user};</li>
	 *   <li>record a START run request for its simulation (sched carries it out on its next dispatch pass);</li>
	 *   <li>wait for sched to decide the request: accepted is {@link HealthEventType#RUNSIM_SUBMIT}, rejected fails;</li>
	 *   <li>wait for the run to finish, reading its status from the database; it must complete;</li>
	 *   <li>read its results (the time array is enough);</li>
	 *   <li>always: stop a run that did not finish (a STOP run request), and delete the model.</li>
	 * </ol>
	 * The attempt fails if it has not finished {@code SIMULATION_TIMEOUT} after the request was recorded.
	 */
	void runCanaryOnce(User user) {
		long id = simStartEvent();
		KeyValue savedBioModelKey = null;
		VCSimulationIdentifier runningSimId = null;
		try {
			SavedCanary saved = saveCanaryModel(user);
			savedBioModelKey = saved.bioModelKey();
			KeyValue simKey = saved.simKey();
			VCSimulationIdentifier vcSimId = new VCSimulationIdentifier(simKey, saved.owner());

			// start the simulation as /api/v2 run control does: a START run request in the database, for sched
			SimRunRequest startRequest = requestStart(simKey, user);
			runningSimId = vcSimId;

			long startTime_MS = now();
			SimRunRequest decided = startRequest;
			SimulationStatus simStatus = null;
			while (true) {
				if ((now() - startTime_MS) > SIMULATION_TIMEOUT) {
					throw new RuntimeException("simulation took longer than "+SIMULATION_TIMEOUT+" to complete"
							+ (decided.state().isFinal() ? "" : " (its start request was never carried out by sched)"));
				}
				pause(POLL_INTERVAL);
				if (!decided.state().isFinal()) {
					decided = readRunRequest(startRequest.id());
					if (decided == null) {
						throw new RuntimeException("start request "+startRequest.id()+" of simulation "+vcSimId.getID()+" is gone");
					}
					if (!decided.state().isFinal()) {
						continue;
					}
					if (decided.state() != SimRunRequest.State.ACCEPTED) {
						throw new RuntimeException("start request "+startRequest.id()+" was "+decided.state()+": "
								+ decided.problem()+": "+decided.detail());
					}
					simSubmitEvent(id, vcSimId);
				}
				// accepted: sched has written the run's job rows, so the status read from the database is this run's
				simStatus = readSimulationStatus(simKey);
				if (simStatus != null && !simStatus.isActive()) {
					break;
				}
			}
			runningSimId = null;

			if (!simStatus.isCompleted()) {
				throw new RuntimeException("failed: "+simStatus.getDetails());
			}

			// before declaring success, retrieve some data (time array is sufficient)
			readResults(simKey, saved.owner());

			simSuccess(id);

		}catch (Throwable e) {

			simFailed(id, e.getMessage());

		}finally {
			// cleanup
			try {
				if (runningSimId!=null) {
					try {
						requestStop(runningSimId.getSimulationKey(), user);
					}catch (Exception e) {
						lg.error(e.getMessage(), e);
					}
				}
				if (savedBioModelKey!=null) {
					deleteCanaryModel(user, savedBioModelKey);
				}
			}catch (Exception e) {
				lg.error(e.getMessage(), e);
			}
		}
	}

	/** The saved canary model and its one simulation. */
	record SavedCanary(KeyValue bioModelKey, KeyValue simKey, User owner) {}

	/** Saves a fresh copy of the canary model ({@code /TestTemplate.vcml}, one new simulation) as {@code user}. */
	protected SavedCanary saveCanaryModel(User user) throws Exception {
		String vcmlString = IOUtils.toString(getClass().getResourceAsStream("/TestTemplate.vcml"));

		BioModel templateBioModel = XmlHelper.XMLToBioModel(new XMLSource(vcmlString));
		templateBioModel.clearVersion();
		templateBioModel.visitChildVersionables(new BioModel.ClearVersion());
		String newBiomodelName = "test_"+System.currentTimeMillis();
		templateBioModel.setName(newBiomodelName);
		// remove all existing simulations from stored template model, and add new one
		while (templateBioModel.getNumSimulations()>0) {
			templateBioModel.removeSimulation(templateBioModel.getSimulation(0));
		}
		MathMappingCallback callback = new MathMappingCallback() {
			@Override public void setProgressFraction(float fractionDone) { }
			@Override public void setMessage(String message) { }
			@Override public boolean isInterrupted() { return false; }
		};
		templateBioModel.getSimulationContext(0).addNewSimulation("sim", callback, NetworkGenerationRequirements.ComputeFullStandardTimeout);

		BigString vcml = new BigString(XmlHelper.bioModelToXML(templateBioModel));
		String[] independentSims = new String[0];
		BigString savedBioModelVCML = databaseServer.saveBioModel(user, vcml, independentSims);
		BioModel savedBioModel = XmlHelper.XMLToBioModel(new XMLSource(savedBioModelVCML.toString()));
		Simulation sim = savedBioModel.getSimulation(0);
		return new SavedCanary(savedBioModel.getVersion().getVersionKey(), sim.getKey(), sim.getVersion().getOwner());
	}

	/**
	 * Records a START run request, with the checks v2 run control applies ({@link SimRunRequestWriter#recordStartRequest}).
	 * The canary's simulation has one job, so the per-scan limit never applies and the admin check is never asked.
	 */
	protected SimRunRequest requestStart(KeyValue simKey, User user) throws Exception {
		SimulationRep simRep = readSimulationRep(simKey);
		if (simRep == null) {
			throw new ObjectNotFoundException("canary simulation "+simKey+" not found");
		}
		return runRequestWriter.recordStartRequest(simRep, user, requester -> false);
	}

	/** The simulation as the database holds it, or null. */
	protected SimulationRep readSimulationRep(KeyValue simKey) throws Exception {
		return databaseServer.getSimulationRep(simKey);
	}

	/** The run request with this id, or null. */
	protected SimRunRequest readRunRequest(KeyValue requestKey) throws Exception {
		return runRequestWriter.getRunRequest(requestKey);
	}

	/** The simulation's status from the database, or null while it has no job rows. */
	protected SimulationStatus readSimulationStatus(KeyValue simKey) throws Exception {
		try {
			return simulationDatabaseDirect.getSimulationStatus(simKey);
		} catch (ObjectNotFoundException e) {
			return null;
		}
	}

	/**
	 * Stops the canary's run as v2 run control does (cancels a pending start, records a STOP of the latest run), then
	 * waits up to {@link #STOP_WAIT} for sched to carry the stop out, so the model is not deleted under a running job.
	 */
	protected void requestStop(KeyValue simKey, User user) throws Exception {
		SimRunRequest stop = runRequestWriter.stopLatestRun(runRequestWriter.dataSimulationKey(simKey), user);
		if (stop == null) {
			return;
		}
		long stopTime_MS = now();
		SimRunRequest decided = stop;
		while (decided != null && !decided.state().isFinal() && (now() - stopTime_MS) < STOP_WAIT) {
			pause(POLL_INTERVAL);
			decided = readRunRequest(stop.id());
		}
		if (decided != null && !decided.state().isFinal()) {
			lg.warn("canary: stop request {} of simulation {} not carried out within {} ms", stop.id(), simKey, STOP_WAIT);
		}
	}

	/** Reads the run's time array, in-process. */
	protected void readResults(KeyValue simKey, User owner) throws Exception {
		VCSimulationDataIdentifier vcdID = new VCSimulationDataIdentifier(new VCSimulationIdentifier(simKey, owner), 0);
		simResultsReader.getDataSetTimeSeries(vcdID, new String[] { "t" });
	}

	protected void deleteCanaryModel(User user, KeyValue bioModelKey) throws Exception {
		databaseServer.deleteBioModel(user, bioModelKey);
	}

	protected long now() {
		return System.currentTimeMillis();
	}

	protected void pause(long millis) throws InterruptedException {
		Thread.sleep(millis);
	}

	public NagiosStatus getRunsimStatus(long status_timestamp) {
		// get last 5 minutes of events to determine status
		HealthEvent[] events = query(status_timestamp-(SIMULATION_TIMEOUT+SIMULATION_LOOP_SLEEP+120000), status_timestamp);
		
		// find last completed sim event (if any)
		HealthEvent loginCompleteEvent = null;
		for (HealthEvent event : events) {
			if (event.eventType == HealthEventType.RUNSIM_SUCCESS 
					|| event.eventType == HealthEventType.RUNSIM_FAILED) {
				if (loginCompleteEvent==null || loginCompleteEvent.timestamp_MS < event.timestamp_MS) {
					loginCompleteEvent = event;
				}
			}
		}

		// find corresponding START event to determine elapsed time
		Long elapsedTime_MS = null;
		if (loginCompleteEvent!=null) {
			for (HealthEvent event : events) {
				if (event.eventType == HealthEventType.RUNSIM_START 
						&& event.transactionId == loginCompleteEvent.transactionId) {
					elapsedTime_MS = loginCompleteEvent.timestamp_MS - event.timestamp_MS;
				}
			}
		}
		
		if (loginCompleteEvent==null) {
			return NagiosStatus.Unknown(); // no completed simulation attempts
			
		} else if (loginCompleteEvent.eventType==HealthEventType.RUNSIM_SUCCESS) {
			//
			// OK or WARNING depending on time
			//
			if (elapsedTime_MS==null || elapsedTime_MS > SIMULATION_TIMEOUT) {
				return NagiosStatus.Critical(elapsedTime_MS, "simulation timeout");
			}
			if (elapsedTime_MS < SIMULATION_TIME_WARNING) {
				return NagiosStatus.OK(elapsedTime_MS);
			}
			return NagiosStatus.Warning(elapsedTime_MS);

		} else if (loginCompleteEvent.eventType==HealthEventType.RUNSIM_FAILED) {
			return NagiosStatus.Critical(elapsedTime_MS, loginCompleteEvent.message);
		} else {
			throw new RuntimeException("unexpected HealthEventType");
		}
	}
	
}
