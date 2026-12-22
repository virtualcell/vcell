package org.vcell.restq.v0.health;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext.MathMappingCallback;
import cbit.vcell.mapping.SimulationContext.NetworkGenerationRequirements;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.SimRunRequestWriter;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.ScheduledExecution;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.BigString;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code /api/v0/health} simulation canary, ported from vcell-api's {@code HealthService} (#2658 step 3). Every
 * few minutes it saves a small model as the test user ({@value PropertyLoader#TESTACCOUNT_USERID}), runs its
 * simulation through to completion, reads its results, and deletes the model. {@code /api/v0/health?check=sim}
 * ({@link V0HealthResource}) reports how the latest attempt went and how long it took (submit through to completion).
 *
 * <p>As in vcell-api since D-26 (plan §5.1.2 item 2), no RPC: the canary starts its simulation as {@code /api/v2}
 * run control does, by recording a START run request in the database for this site's sched
 * ({@link SimRunRequestWriter}), and stops it the same way. It follows the run in the database (the run request, then
 * the simulation's job rows) and reads the results in-process. Nothing here changes how sched dispatches.
 *
 * <p><b>Opt-in, off by default</b> ({@code vcell.health.canary.enabled}, env {@code VCELL_HEALTH_CANARY_ENABLED}).
 * The {@code rest-data} deployment, dev services, tests and IDE runs use the same code and must not run a canary; a
 * site sets the flag on its {@code rest} deployment only. Both outcomes are logged at startup.
 *
 * <p><b>State is in memory, per replica, as in vcell-api</b> (where each of prod's {@code api} replicas ran a canary of
 * its own and answered {@code /health} from its own events). A replica with the canary off has no events, so
 * {@code check=sim} answers {@code Unknown} and {@code check=all} an empty list. Keeping the events in the database
 * would need DDL on the shared schema; not done.
 *
 * <p><b>Cadence:</b> vcell-api waited 60 s after startup, then ran an attempt, slept 5 minutes, and repeated (end to
 * start). Here the scheduler starts an attempt every {@code vcell.health.canary.every} (default 5 minutes, start to
 * start) after the same 60 s delay, and skips a tick while an attempt is still running, so attempts never overlap and
 * come at least as often as before.
 */
@Singleton
public class V0HealthCanary {
	private static final Logger lg = LogManager.getLogger(V0HealthCanary.class);

	static final String SCHEDULE_IDENTITY = "v0-health-canary";
	static final String ENABLED_SETTING = "vcell.health.canary.enabled";
	static final String TEMPLATE_RESOURCE = "TestTemplate.vcml";

	/** A successful attempt slower than this is a Warning. */
	static final long SIMULATION_TIME_WARNING = 45 * 1000;
	/** vcell-api's sleep between attempts, which {@link #getRunsimStatus}'s look-back window still includes. */
	static final long SIMULATION_LOOP_SLEEP = 5 * 60 * 1000;
	/** How often an attempt reads its run request and its simulation's status while it waits. */
	static final long POLL_INTERVAL = 1000;
	/** Events kept: the last 24 hours (see {@link #addHealthEvent}). */
	static final long EVENT_RETENTION_MS = 24 * 60 * 60 * 1000L;
	/** The canary's model names: {@code test_<save time in ms>}. */
	static final Pattern CANARY_MODEL_NAME = Pattern.compile("test_(\\d{10,})");
	/** Beyond an attempt's longest life (timeout + stop wait), before a leftover canary model counts as stale. */
	static final long STALE_MARGIN_MS = 2 * 60 * 1000L;
	/**
	 * At most this many leftovers deleted per attempt, oldest first. Unbounded, the first attempt on dev (2026-12-21)
	 * deleted 12,234 leftovers from 2020-2026 in about five minutes on the shared database; capped, a backlog drains
	 * over many attempts (10 every 5 minutes per replica) and a normal attempt finds none or one.
	 */
	static final int MAX_STALE_DELETES_PER_ATTEMPT = 10;
	int maxStaleDeletesPerAttempt = MAX_STALE_DELETES_PER_ATTEMPT;   // tests lower it

	public enum HealthEventType {
		RUNSIM_START,
		RUNSIM_SUBMIT,
		RUNSIM_FAILED,
		RUNSIM_SUCCESS
	}

	/** One canary event. Serialized with Gson, field by field and in this order, as vcell-api serialized it. */
	public static class HealthEvent {
		public final long timestamp_MS;
		public final long transactionId;
		public final HealthEventType eventType;
		public final String message;

		HealthEvent(long timestamp_MS, long transactionId, HealthEventType eventType, String message) {
			this.timestamp_MS = timestamp_MS;
			this.transactionId = transactionId;
			this.eventType = eventType;
			this.message = message;
		}

		@Override
		public String toString() {
			return "HealthEvent(" + transactionId + "," + timestamp_MS + "," + eventType + "," + message;
		}
	}

	/** The {@code check=sim} answer. Serialized with Gson as vcell-api did; a null field is left out. */
	public static class NagiosStatus {
		String nagiosStatusName;
		int nagiosStatusCode;
		String message;
		Long elapsedTime_MS;
		String tags;

		// nagios codes: 0-OK, 1-Warning, 2-Critical, 3-Unknown
		NagiosStatus(String nagiosStatusName, int nagiosStatusCode, String message, Long elapsedTime_MS, String tags) {
			this.nagiosStatusName = nagiosStatusName;
			this.nagiosStatusCode = nagiosStatusCode;
			this.message = message;
			this.elapsedTime_MS = elapsedTime_MS;
			this.tags = tags;
		}

		static NagiosStatus OK(Long elapsedTime_MS) { return new NagiosStatus("OK", 0, null, elapsedTime_MS, "UP"); }
		static NagiosStatus Warning(Long elapsedTime_MS) { return new NagiosStatus("Warning", 1, null, elapsedTime_MS, "UP WARNING"); }
		static NagiosStatus Critical(Long elapsedTime_MS, String message) { return new NagiosStatus("Critical", 2, message, elapsedTime_MS, "DOWN"); }
		static NagiosStatus Unknown() { return new NagiosStatus("Unknown", 3, null, null, "WARNING"); }
	}

	/** Skips every tick while the canary is off. */
	@ApplicationScoped
	public static class Disabled implements Scheduled.SkipPredicate {
		@Inject
		V0HealthCanary canary;

		@Override
		public boolean test(ScheduledExecution execution) {
			return !canary.enabled || canary.stopping;
		}
	}

	@ConfigProperty(name = ENABLED_SETTING, defaultValue = "false")
	boolean enabled;

	/** How long an attempt may take, from its start request to a finished run; vcell-api's 8 minutes. */
	@ConfigProperty(name = "vcell.health.canary.timeout", defaultValue = "8m")
	Duration timeout;

	/** How long the cleanup waits for sched to carry out a stop before it deletes the model; vcell-api's 60 s. */
	@ConfigProperty(name = "vcell.health.canary.stop-wait", defaultValue = "60s")
	Duration stopWait;

	@Inject
	AgroalConnectionFactory connectionFactory;

	final AtomicLong eventSequence = new AtomicLong(0);
	final ConcurrentLinkedDeque<HealthEvent> healthEvents = new ConcurrentLinkedDeque<>();

	/** Each attempt's START request, by attempt id, and the attempts whose cleanup is done; for tests. */
	final Map<Long, SimRunRequest> startRequests = new ConcurrentHashMap<>();
	final Set<Long> finishedAttempts = ConcurrentHashMap.newKeySet();

	/**
	 * Set when the application shuts down (or an attempt is interrupted): an attempt stops waiting at once, records its
	 * STOP without waiting for sched to carry it out, and still deletes its model, so shutdown is bounded by a few
	 * database calls rather than the 60 s stop wait, inside the pod's termination grace period.
	 */
	volatile boolean stopping;

	DatabaseServerImpl databaseServer;   // package-private: tests list the canary account's models
	private AdminDBTopLevel adminDBTopLevel;
	private SimulationDatabaseDirect simulationDatabaseDirect;
	private SimRunRequestWriter runRequestWriter;
	private DataSetControllerImpl resultsReader;

	void onStart(@Observes StartupEvent event) {
		if (enabled) {
			lg.info("health canary ENABLED on this deployment ({}=true): a simulation as {} every tick of {}",
					ENABLED_SETTING, PropertyLoader.TESTACCOUNT_USERID, SCHEDULE_IDENTITY);
		} else {
			lg.info("health canary DISABLED on this deployment ({}!=true); /api/v0/health answers Unknown here",
					ENABLED_SETTING);
		}
	}

	void onStop(@Observes ShutdownEvent event) {
		stopping = true;
	}

	@Scheduled(identity = SCHEDULE_IDENTITY, every = "${vcell.health.canary.every:5m}",
			delayed = "${vcell.health.canary.delayed:60s}",
			concurrentExecution = Scheduled.ConcurrentExecution.SKIP, skipExecutionIf = Disabled.class)
	void scheduledAttempt() {
		try {
			runCanaryOnce(testUser());
		} catch (Throwable e) {
			// runCanaryOnce records its own failures; this is only the test user's lookup
			lg.error("health canary: could not start an attempt: {}", e.getMessage(), e);
		}
	}

	private synchronized void init() throws Exception {
		if (databaseServer != null) {
			return;
		}
		databaseServer = new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory());
		adminDBTopLevel = new AdminDBTopLevel(connectionFactory);
		simulationDatabaseDirect = new SimulationDatabaseDirect(adminDBTopLevel, databaseServer, false);
		// the canary's one-job simulation is never over the per-scan limit, and sched applies it again (as vcell-api)
		runRequestWriter = new SimRunRequestWriter(connectionFactory, databaseServer, adminDBTopLevel,
				() -> Integer.parseInt(PropertyLoader.getProperty(PropertyLoader.maxJobsPerScan, String.valueOf(Integer.MAX_VALUE))));
	}

	/** The canary's account, {@value PropertyLoader#TESTACCOUNT_USERID}. */
	User testUser() throws Exception {
		init();
		User user = adminDBTopLevel.getUser(PropertyLoader.TESTACCOUNT_USERID, true);
		if (user == null) {
			throw new ObjectNotFoundException("no user " + PropertyLoader.TESTACCOUNT_USERID);
		}
		return new User(user.getName(), user.getID());
	}

	private long simStartEvent() {
		long id = eventSequence.getAndIncrement();
		addHealthEvent(new HealthEvent(now(), id, HealthEventType.RUNSIM_START, "starting simulation loop (" + id + ")"));
		return id;
	}

	/** Sched has accepted the start request: the simulation's jobs are submitted. */
	private void simSubmitEvent(long id, VCSimulationIdentifier vcSimId) {
		addHealthEvent(new HealthEvent(now(), id, HealthEventType.RUNSIM_SUBMIT,
				"simulation " + vcSimId.getID() + "_0_0" + " submitted (" + id + ")"));
	}

	private void simFailed(long id, String message) {
		addHealthEvent(new HealthEvent(now(), id, HealthEventType.RUNSIM_FAILED, "simulation failed (" + id + "): " + message));
	}

	private void simSuccess(long id) {
		addHealthEvent(new HealthEvent(now(), id, HealthEventType.RUNSIM_SUCCESS, "simulation success (" + id + ")"));
	}

	/**
	 * Adds an event (newest first) and drops every event more than {@link #EVENT_RETENTION_MS} older than it, so the
	 * history stays bounded (about 1,150 events a day otherwise; vcell-api never trimmed). 24 hours is well past what the
	 * endpoint is used for: {@code check=sim} looks back 15 minutes and {@code check=all} defaults to two hours.
	 */
	void addHealthEvent(HealthEvent healthEvent) {
		if (lg.isDebugEnabled()) {
			lg.debug(healthEvent.toString());
		}
		healthEvents.addFirst(healthEvent);
		long oldestKept = healthEvent.timestamp_MS - EVENT_RETENTION_MS;
		HealthEvent oldest;
		while ((oldest = healthEvents.peekLast()) != null && oldest.timestamp_MS < oldestKept) {
			healthEvents.remove(oldest);
		}
	}

	/** The events between the two times (inclusive), oldest first. */
	public HealthEvent[] query(long starttimestamp_MS, long endtimestamp_MS) {
		var eventList = new ArrayList<HealthEvent>();
		for (HealthEvent event : healthEvents) {
			if (event.timestamp_MS >= starttimestamp_MS && event.timestamp_MS <= endtimestamp_MS) {
				eventList.add(0, event);
			}
		}
		return eventList.toArray(new HealthEvent[0]);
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
	 * The attempt fails if it has not finished {@code vcell.health.canary.timeout} after the request was recorded.
	 */
	void runCanaryOnce(User user) {
		long id = simStartEvent();
		KeyValue savedBioModelKey = null;
		VCSimulationIdentifier runningSimId = null;
		boolean interrupted = false;
		try {
			init();
			deleteStaleCanaryModels(user, now());
			SavedCanary saved = saveCanaryModel(user);
			savedBioModelKey = saved.bioModelKey();
			KeyValue simKey = saved.simKey();
			VCSimulationIdentifier vcSimId = new VCSimulationIdentifier(simKey, saved.owner());

			// start the simulation as /api/v2 run control does: a START run request in the database, for sched
			SimRunRequest startRequest = requestStart(simKey, user);
			startRequests.put(id, startRequest);
			runningSimId = vcSimId;

			long timeout_MS = timeout.toMillis();
			long startTime_MS = now();
			SimRunRequest decided = startRequest;
			SimulationStatus simStatus = null;
			while (true) {
				if (stopping) {
					throw new RuntimeException("the service is shutting down");
				}
				if ((now() - startTime_MS) > timeout_MS) {
					throw new RuntimeException("simulation took longer than " + timeout_MS + " to complete"
							+ (decided.state().isFinal() ? "" : " (its start request was never carried out by sched)"));
				}
				Thread.sleep(POLL_INTERVAL);
				if (!decided.state().isFinal()) {
					decided = runRequestWriter.getRunRequest(startRequest.id());
					if (decided == null) {
						throw new RuntimeException("start request " + startRequest.id() + " of simulation " + vcSimId.getID() + " is gone");
					}
					if (!decided.state().isFinal()) {
						continue;
					}
					if (decided.state() != SimRunRequest.State.ACCEPTED) {
						throw new RuntimeException("start request " + startRequest.id() + " was " + decided.state() + ": "
								+ decided.problem() + ": " + decided.detail());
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
				throw new RuntimeException("failed: " + simStatus.getDetails());
			}

			// before declaring success, retrieve some data (the time array is sufficient)
			readResults(simKey, saved.owner());

			simSuccess(id);

		} catch (Throwable e) {

			if (e instanceof InterruptedException) {
				// the scheduler's thread is being stopped: clean up without waiting, and keep the interrupt
				interrupted = true;
				Thread.currentThread().interrupt();
			}
			simFailed(id, e.getMessage());

		} finally {
			// cleanup
			try {
				if (runningSimId != null) {
					try {
						requestStop(runningSimId.getSimulationKey(), user, !(interrupted || stopping));
					} catch (Exception e) {
						lg.error(e.getMessage(), e);
					}
				}
				if (savedBioModelKey != null) {
					databaseServer.deleteBioModel(user, savedBioModelKey);
				}
			} catch (Exception e) {
				lg.error(e.getMessage(), e);
			}
			finishedAttempts.add(id);
		}
	}

	/** The saved canary model and its one simulation. */
	record SavedCanary(KeyValue bioModelKey, KeyValue simKey, User owner) {}

	/** Saves a fresh copy of the canary model ({@value #TEMPLATE_RESOURCE}, one new simulation) as {@code user}. */
	SavedCanary saveCanaryModel(User user) throws Exception {
		String vcmlString;
		try (InputStream in = V0HealthCanary.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
			vcmlString = IOUtils.toString(in, StandardCharsets.UTF_8);
		}
		BioModel templateBioModel = XmlHelper.XMLToBioModel(new XMLSource(vcmlString));
		templateBioModel.clearVersion();
		templateBioModel.visitChildVersionables(new BioModel.ClearVersion());
		templateBioModel.setName("test_" + System.currentTimeMillis());
		// remove all existing simulations from the stored template model, and add a new one
		while (templateBioModel.getNumSimulations() > 0) {
			templateBioModel.removeSimulation(templateBioModel.getSimulation(0));
		}
		MathMappingCallback callback = new MathMappingCallback() {
			@Override public void setProgressFraction(float fractionDone) { }
			@Override public void setMessage(String message) { }
			@Override public boolean isInterrupted() { return false; }
		};
		templateBioModel.getSimulationContext(0).addNewSimulation("sim", callback, NetworkGenerationRequirements.ComputeFullStandardTimeout);

		BigString vcml = new BigString(XmlHelper.bioModelToXML(templateBioModel));
		BigString savedBioModelVCML = databaseServer.saveBioModel(user, vcml, new String[0]);
		BioModel savedBioModel = XmlHelper.XMLToBioModel(new XMLSource(savedBioModelVCML.toString()));
		Simulation sim = savedBioModel.getSimulation(0);
		return new SavedCanary(savedBioModel.getVersion().getVersionKey(), sim.getKey(), sim.getVersion().getOwner());
	}

	/**
	 * Records a START run request, with the checks v2 run control applies ({@link SimRunRequestWriter#recordStartRequest}).
	 * The canary's simulation has one job, so the per-scan limit never applies and the admin check is never asked.
	 */
	SimRunRequest requestStart(KeyValue simKey, User user) throws Exception {
		SimulationRep simRep = databaseServer.getSimulationRep(simKey);
		if (simRep == null) {
			throw new ObjectNotFoundException("canary simulation " + simKey + " not found");
		}
		return runRequestWriter.recordStartRequest(simRep, user, requester -> false);
	}

	/** The simulation's status from the database, or null while it has no job rows. */
	SimulationStatus readSimulationStatus(KeyValue simKey) throws Exception {
		try {
			return simulationDatabaseDirect.getSimulationStatus(simKey);
		} catch (ObjectNotFoundException e) {
			return null;
		}
	}

	/** The run request with this id, or null; for tests. */
	SimRunRequest readRunRequest(KeyValue requestKey) throws Exception {
		init();
		return runRequestWriter.getRunRequest(requestKey);
	}

	/**
	 * Stops the canary's run as v2 run control does (cancels a pending start, records a STOP of the latest run), then
	 * waits up to {@code vcell.health.canary.stop-wait} for sched to carry the stop out, so the model is not deleted
	 * under a running job.
	 */
	/**
	 * Records a STOP for the run; when {@code wait}, waits up to {@code vcell.health.canary.stop-wait} for sched to carry
	 * it out (vcell-api's 60 s). On shutdown or interruption there is no wait: sched still carries the STOP out later.
	 */
	void requestStop(KeyValue simKey, User user, boolean wait) throws Exception {
		SimRunRequest stop = runRequestWriter.stopLatestRun(runRequestWriter.dataSimulationKey(simKey), user);
		if (stop == null || !wait) {
			return;
		}
		long stopWait_MS = stopWait.toMillis();
		long stopTime_MS = now();
		SimRunRequest decided = stop;
		while (decided != null && !decided.state().isFinal() && (now() - stopTime_MS) < stopWait_MS && !stopping) {
			Thread.sleep(POLL_INTERVAL);
			decided = runRequestWriter.getRunRequest(stop.id());
		}
		if (decided != null && !decided.state().isFinal()) {
			lg.warn("canary: stop request {} of simulation {} not carried out within {} ms", stop.id(), simKey, stopWait_MS);
		}
	}

	/**
	 * Deletes the canary models {@code user} still owns from earlier attempts: models named {@code test_<ms>} saved more
	 * than an attempt's longest life ago (timeout + stop wait + {@link #STALE_MARGIN_MS}). An attempt deletes its own
	 * model, but one cut off by a pod's termination (or a database error during cleanup) leaves it; the next attempt,
	 * on any replica, removes it here. A younger model may be another replica's attempt in flight, so it is left.
	 * At most {@link #maxStaleDeletesPerAttempt}, oldest first. Returns how many were deleted.
	 */
	int deleteStaleCanaryModels(User user, long now_MS) throws Exception {
		long staleBefore_MS = now_MS - (timeout.toMillis() + stopWait.toMillis() + STALE_MARGIN_MS);
		java.util.List<java.util.Map.Entry<Long, BioModelInfo>> stale = new java.util.ArrayList<>();
		for (BioModelInfo info : databaseServer.getBioModelInfos(user, false)) {
			if (info == null || info.getVersion() == null || !user.compareEqual(info.getVersion().getOwner())) {
				continue;
			}
			Matcher m = CANARY_MODEL_NAME.matcher(info.getVersion().getName());
			if (!m.matches() || Long.parseLong(m.group(1)) >= staleBefore_MS) {
				continue;
			}
			stale.add(java.util.Map.entry(Long.parseLong(m.group(1)), info));
		}
		stale.sort(java.util.Map.Entry.comparingByKey());
		if (stale.size() > maxStaleDeletesPerAttempt) {
			lg.info("canary: {} leftover canary models; deleting the oldest {} this attempt", stale.size(), maxStaleDeletesPerAttempt);
		}
		int deleted = 0;
		for (java.util.Map.Entry<Long, BioModelInfo> entry : stale.subList(0, Math.min(stale.size(), maxStaleDeletesPerAttempt))) {
			BioModelInfo info = entry.getValue();
			try {
				databaseServer.deleteBioModel(user, info.getVersion().getVersionKey());
				deleted++;
				lg.info("canary: deleted leftover canary model {} ({})", info.getVersion().getName(), info.getVersion().getVersionKey());
			} catch (Exception e) {
				lg.warn("canary: could not delete leftover canary model {}: {}", info.getVersion().getName(), e.getMessage());
			}
		}
		return deleted;
	}

	/** Reads the run's time array, in-process (the canary's results are new, so on primary storage). */
	void readResults(KeyValue simKey, User owner) throws Exception {
		VCSimulationDataIdentifier vcdID = new VCSimulationDataIdentifier(new VCSimulationIdentifier(simKey, owner), 0);
		resultsReader().getDataSetTimeSeries(vcdID, new String[] { "t" });
	}

	private synchronized DataSetControllerImpl resultsReader() throws Exception {
		if (resultsReader == null) {
			File primary = new File(PropertyLoader.getRequiredProperty(PropertyLoader.primarySimDataDirInternalProperty));
			String secondary = PropertyLoader.getProperty(PropertyLoader.secondarySimDataDirInternalProperty, null);
			// no cache and no block caching: one small read per attempt
			resultsReader = new DataSetControllerImpl(null, primary, secondary == null ? primary : new File(secondary), false);
		}
		return resultsReader;
	}

	long now() {
		return System.currentTimeMillis();
	}

	/** The {@code check=sim} answer at {@code status_timestamp}, from the attempts in the window before it. */
	public NagiosStatus getRunsimStatus(long status_timestamp) {
		long simulationTimeout = timeout.toMillis();
		HealthEvent[] events = query(status_timestamp - (simulationTimeout + SIMULATION_LOOP_SLEEP + 120000), status_timestamp);

		// find the last completed attempt (if any)
		HealthEvent completeEvent = null;
		for (HealthEvent event : events) {
			if (event.eventType == HealthEventType.RUNSIM_SUCCESS || event.eventType == HealthEventType.RUNSIM_FAILED) {
				if (completeEvent == null || completeEvent.timestamp_MS < event.timestamp_MS) {
					completeEvent = event;
				}
			}
		}

		// find its START event to determine the elapsed time
		Long elapsedTime_MS = null;
		if (completeEvent != null) {
			for (HealthEvent event : events) {
				if (event.eventType == HealthEventType.RUNSIM_START && event.transactionId == completeEvent.transactionId) {
					elapsedTime_MS = completeEvent.timestamp_MS - event.timestamp_MS;
				}
			}
		}

		if (completeEvent == null) {
			return NagiosStatus.Unknown(); // no completed attempts
		} else if (completeEvent.eventType == HealthEventType.RUNSIM_SUCCESS) {
			if (elapsedTime_MS == null || elapsedTime_MS > simulationTimeout) {
				return NagiosStatus.Critical(elapsedTime_MS, "simulation timeout");
			}
			if (elapsedTime_MS < SIMULATION_TIME_WARNING) {
				return NagiosStatus.OK(elapsedTime_MS);
			}
			return NagiosStatus.Warning(elapsedTime_MS);
		} else {
			return NagiosStatus.Critical(elapsedTime_MS, completeEvent.message);
		}
	}
}
