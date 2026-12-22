/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.message.server.dispatcher;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.*;
import cbit.vcell.message.VCQueueConsumer.QueueListener;
import cbit.vcell.message.jms.activeMQ.VCMessagingServiceActiveMQ;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.message.messages.StatusMessage;
import cbit.vcell.message.messages.WorkerEventMessage;
import cbit.vcell.message.jms.InternalBroker;
import cbit.vcell.message.server.ServerMessagingDelegate;
import cbit.vcell.message.server.dispatcher.BatchScheduler.ActiveJob;
import cbit.vcell.message.server.dispatcher.BatchScheduler.SchedulerDecisions;
import cbit.vcell.message.server.htc.HtcException;
import cbit.vcell.message.server.htc.HtcJobStatus;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.message.server.ManageUtils;
import cbit.vcell.message.server.htc.HtcProxy;
import cbit.vcell.message.server.htc.HtcProxy.HtcJobInfo;
import cbit.vcell.message.server.htc.HtcProxy.PartitionStatistics;
import cbit.vcell.message.server.htc.slurm.SlurmProxy;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.messaging.db.SimulationRequirements;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.*;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.VCSimulationIdentifier;
import com.google.gson.Gson;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseService;
import org.vcell.db.KeyFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;
import org.vcell.util.exe.ExecutableException;

import java.io.StringWriter;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * Insert the type's description here.
 * Creation date: (10/18/2001 4:31:11 PM)
 * @author: Jim Schaff
 */
public class SimulationDispatcher {
	public static final String METHOD_NAME_STARTSIMULATION = "startSimulation";
	public static final String METHOD_NAME_STOPSIMULATION = "stopSimulation";
	/**
	 * message prepended to fail to load simluation exception message
	 */
	public static final String FAILED_LOAD_MESSAGE = "Unable to load simulation ";
	/**
	 * minutes between zombie kill runs
	 */
	public static final int ZOMBIE_MINUTES = 1;
	// changed only for testing
	static int INITIAL_ZOMBIE_DELAY = 0;
	/**
	 * minutes between queue flushing
	 */
	public static final int FLUSH_QUEUE_MINUTES = 4; 
	/**
	 * queue flush wait time
	 */
	public final static long QUEUE_FLUSH_WAITIME = MessageConstants.MINUTE_IN_MS*5;

	private final VCMessagingService vcMessagingService_int;
	private final VCMessagingService vcMessagingService_sim;

	private final SimulationDatabase simulationDatabase;
	private final VCQueueConsumer workerEventConsumer_sim;

	protected final SimulationDispatcherEngine simDispatcherEngine = new SimulationDispatcherEngine();

	protected final RunRequestProcessor runRequestProcessor;

	protected final DispatchThread dispatchThread;
	protected final SimulationMonitor simMonitor;
	private final VCMessageSession dispatcherQueueSession_int;
	private final VCMessageSession clientStatusTopicSession_int;
	private final VCMessageSession simMonitorThreadSession_sim;

	private final HtcProxy htcProxy;
	public static Logger lg = LogManager.getLogger(SimulationDispatcher.class);
	public final SimulationService simServiceImpl;

	/**
	 * What a stop does, for RPC stop and for a STOP request (docs/sched-run-request-proposal.md §3.2): the engine's
	 * stop of this site's active jobs of the simulation, then the batch-job kill, which runs even if the first part
	 * fails (docs/sched-stop-robustness-proposal.md, change D). Moved unchanged out of
	 * {@link SimulationServiceImpl#stopSimulation}, so the two paths cannot drift. Static, so that
	 * {@link RunRequestProcessor#create} builds the processor's stop from this same code wherever it runs.
	 *
	 * <p>The kill is precise when the engine's stop succeeded (#2442): only the batch jobs of the tasks it set STOPPED,
	 * by exact job name, so that a run started just after the stop keeps its solver. See {@link #killBatchJobsOfStop}
	 * for when the kill falls back to every batch job of the simulation.
	 *
	 * @param bReadStatus RPC stop reads and returns the simulation's status (before the kill, as it always has);
	 *                    a STOP request does not need it
	 * @return the simulation's status, or null if {@code bReadStatus} is false
	 */
	static SimulationStatus stopSimulationAndKillJobs(SimulationDispatcherEngine simDispatcherEngine, SimulationDatabase simulationDatabase,
			VCMessageSession dispatcherQueueSession_int, HtcProxy htcProxy,
			User user, VCSimulationIdentifier vcSimulationIdentifier, boolean bReadStatus) throws DataAccessException {
		// what the engine's stop returned; stays null if it threw, and the kill then falls back to the broad one
		List<StatusMessage> stopResult = null;
		try {
			try {
				stopResult = simDispatcherEngine.onStopRequest(vcSimulationIdentifier, user, simulationDatabase, dispatcherQueueSession_int);
			} catch (VCMessagingException | SQLException e) {
				lg.error("failed to stop simulation "+vcSimulationIdentifier, e);
				throw new DataAccessException(e.getMessage(),e);
			}
			if (!bReadStatus) {
				return null;
			}
			SimulationStatus simulationStatus = simulationDatabase.getSimulationStatus(vcSimulationIdentifier.getSimulationKey());
			if (lg.isDebugEnabled()) {
				lg.debug("stopped simulation processed for "+vcSimulationIdentifier+", status="+simulationStatus);
			}
			return simulationStatus;
		} finally {
			// kill the batch jobs even if recording the stop failed: a stop must not leave solvers running
			// (docs/sched-stop-robustness-proposal.md, change D)
			killBatchJobsOfStop(htcProxy, vcSimulationIdentifier.getSimulationKey(), stopResult);
		}
	}

	/**
	 * The batch-job kill of a stop (#2442). {@code stopResult} is what the engine's
	 * {@link SimulationDispatcherEngine#onStopRequest} returned:
	 * <ul>
	 * <li>it lists jobs: only the batch jobs of the tasks it set STOPPED are killed, by exact job name
	 * ({@link HtcProxy#killJobsNamed}). A newer task of the simulation, started after the stop, is left alone. A job
	 * the stop refused (a user who does not own the simulation) is not killed.</li>
	 * <li>null (the stop threw, so which tasks were stopped is unknown) or empty (the stop found no active job of
	 * this site): every batch job of the simulation on this site is killed ({@code killJobs("_<simKey>_")}), as
	 * before #2442. A stop must never leave a solver running, and with no active job the broad kill is what still
	 * ends a stray solver whose job is already done.</li>
	 * </ul>
	 * Never throws: a failed kill is logged.
	 */
	static void killBatchJobsOfStop(HtcProxy htcProxy, KeyValue simKey, List<StatusMessage> stopResult) {
		try {
			Set<String> stoppedJobNames = new LinkedHashSet<>();
			boolean anyJob = false;
			if (stopResult != null) {
				for (StatusMessage message : stopResult) {
					if (message == null || message.getJobStatus() == null) {
						continue;
					}
					anyJob = true;
					SimulationJobStatus stopped = message.getJobStatus();
					if (stopped.getSchedulerStatus() == SchedulerStatus.STOPPED
							&& simKey.equals(stopped.getVCSimulationIdentifier().getSimulationKey())) {
						stoppedJobNames.add(HtcProxy.createHtcSimJobName(
								new HtcProxy.SimTaskInfo(simKey, stopped.getJobIndex(), stopped.getTaskID())));
					}
				}
			}
			if (anyJob) {
				if (lg.isTraceEnabled()) lg.trace("killing batch jobs named "+stoppedJobNames);
				htcProxy.killJobsNamed(stoppedJobNames);
			} else {
				String htcJobNameSubstring = "_"+simKey+"_";
				if (lg.isTraceEnabled()) lg.trace("killing batch jobs with jobName substring of "+htcJobNameSubstring
						+ (stopResult == null ? " (the stop failed)" : " (the stop found no active job)"));
				htcProxy.killJobs(htcJobNameSubstring);
			}
		}catch (Exception e) {
			lg.error("failed to kill one or more simulation jobs for Simid "+simKey, e);
		}
	}

	public class SimulationServiceImpl implements SimulationService {

		@Override
		public SimulationStatus stopSimulation(User user, VCSimulationIdentifier vcSimulationIdentifier) throws DataAccessException {
			if (lg.isDebugEnabled()) {
				lg.debug("stop simulation requested for "+vcSimulationIdentifier);
			}
			return stopSimulationAndKillJobs(simDispatcherEngine, simulationDatabase, dispatcherQueueSession_int, htcProxy,
					user, vcSimulationIdentifier, true);
		}

		@Override
		public SimulationStatus startSimulation(User user, VCSimulationIdentifier vcSimulationIdentifier,int numSimulationScanJobs) throws DataAccessException {
			if (lg.isDebugEnabled()) {
				lg.debug("start simulation requested for "+vcSimulationIdentifier+" with "+numSimulationScanJobs+" jobs");
			}
			try {
				simDispatcherEngine.onStartRequest(vcSimulationIdentifier, user, numSimulationScanJobs, simulationDatabase, dispatcherQueueSession_int, dispatcherQueueSession_int);
			} catch (VCMessagingException | SQLException e1) {
				lg.error("failed to start simulation "+vcSimulationIdentifier, e1);
				throw new DataAccessException(e1.getMessage(),e1);
			}

			// wake up dispatcher thread
			if (dispatchThread!=null){
				try {
					synchronized (dispatchThread.dispatcherNotifyObject){
						dispatchThread.dispatcherNotifyObject.notify();
					}
				}catch (IllegalMonitorStateException e){
					lg.error("failed to notify dispatchThread",e);
				}
			}
			SimulationStatus simulationStatus = simulationDatabase.getSimulationStatus(vcSimulationIdentifier.getSimulationKey());
			if (lg.isDebugEnabled()) {
				lg.debug("start simulation processed for "+vcSimulationIdentifier+", status="+simulationStatus);
			}
			return simulationStatus;
		}

		@Override
		public SimulationStatus getSimulationStatus(User user, KeyValue simulationKey) throws DataAccessException {
			if (lg.isDebugEnabled()) {
				lg.debug("getting simulation status for sim "+simulationKey+" for user "+user);
			}
			SimulationStatus simStatus = simulationDatabase.getSimulationStatus(simulationKey);
			if (simStatus.getVCSimulationIdentifier().getOwner().equals(user) || user.getName().equals(PropertyLoader.ADMINISTRATOR_USERID)){
				if (lg.isDebugEnabled()) {
					lg.debug("simulation status for sim "+simulationKey+" is '"+simStatus+"'");
				}
				return simStatus;
			}else{
				lg.error("User "+user.getName()+" doesn't have access to simulation "+simulationKey);
				throw new PermissionException("User "+user.getName()+" doesn't have access to simulation "+simulationKey);
			}
		}

		@Override
		public SimulationStatus[] getSimulationStatus(User user, KeyValue[] simKeys) throws DataAccessException {
			if (lg.isDebugEnabled()) {
				lg.debug("getting simulation status for sims "+Arrays.asList(simKeys)+" for user "+user);
			}
			SimulationStatus[] simStatusArray = simulationDatabase.getSimulationStatus(simKeys);
			for (SimulationStatus simStatus : simStatusArray){
				if (simStatus!=null){
					if (simStatus.getVCSimulationIdentifier().getOwner().equals(user) || user.getName().equals(PropertyLoader.ADMINISTRATOR_USERID)){
						continue;
					}
					lg.error("User "+user.getName()+" doesn't have access to simulation "+simStatus.getVCSimulationIdentifier().getSimulationKey());
					//throw new PermissionException("User "+user.getName()+" doesn't have access to simulation "+simStatus.getVCSimulationIdentifier().getSimulationKey());
				}
			}
			return simStatusArray;
		}

		@Override
		public SimpleJobStatus[] getSimpleJobStatus(User user, SimpleJobStatusQuerySpec simJobStatusQuerySpec) throws DataAccessException {
			if (lg.isDebugEnabled()) {
				Gson gson = new Gson();
				lg.debug("getting simpleJobStatus for query "+gson.toJson(simJobStatusQuerySpec)+" for user "+user);
			}
			SimpleJobStatus[] simpleJobStatusArray = simulationDatabase.getSimpleJobStatus(user,simJobStatusQuerySpec);
			for (SimpleJobStatus simStatus : simpleJobStatusArray){
				if (simStatus!=null){
					if (simStatus.simulationMetadata.vcSimID.getOwner().equals(user) || user.getName().equals(PropertyLoader.ADMINISTRATOR_USERID)){
						continue;
					}
					lg.error("User "+user.getName()+" doesn't have access to simulation "+simStatus.simulationMetadata.vcSimID.getSimulationKey());
					//throw new PermissionException("User "+user.getName()+" doesn't have access to simulation "+simStatus.simulationMetadata.vcSimID.getSimulationKey());
				}
			}
			return simpleJobStatusArray;
		}
	};

	private User[] quotaExemptUsers;//TreeMap<User.SPECIALS,TreeMap<User,String>> specialUsers;
	private long lastSpecialUserCheck;
	private void reloadSpecialUsers() {
		try {
			ArrayList<User> adminUserList = new ArrayList<User>();
			TreeMap<SpecialUser.SPECIAL_CLAIM,TreeMap<User,String>> specialUsers = simulationDatabase.getSpecialUsers();
			final Iterator<SpecialUser.SPECIAL_CLAIM> iterator = specialUsers.keySet().iterator();
			while(iterator.hasNext()) {
				final SpecialUser.SPECIAL_CLAIM next = iterator.next();
				if(next == SpecialUser.SPECIAL_CLAIM.admins) {//Admin Users
					final Iterator<User> iter = specialUsers.get(next).keySet().iterator();
					while(iter.hasNext()) {
						adminUserList.add(iter.next());
					}
					break;
				}
			}
			quotaExemptUsers = adminUserList.toArray(new User[0]);
		} catch (Exception e1) {
			lg.error(e1.getMessage(), e1);
		}
		lastSpecialUserCheck = System.currentTimeMillis();
	}
	/**
	 * Lets a test wait for a worker to finish a pass without racing it.
	 * <p>
	 * A bare {@code wait()}/{@code notify()} pair cannot do this: these workers start as soon as
	 * they are constructed, so the pass often completes before the test reaches its {@code wait()},
	 * the notification is lost, and the test blocks until the suite times out. Counting completed
	 * passes gives the waiter a condition it can test, so it can see a pass that already happened.
	 */
	public static final class CompletionSignal {
		private int completedPasses;

		/** Called by the worker at the end of every pass. */
		synchronized void signalCompleted() {
			completedPasses++;
			notifyAll();
		}

		public synchronized int getCompletedPasses() {
			return completedPasses;
		}

		/**
		 * Wait until at least {@code targetPasses} passes have completed.
		 *
		 * @return false if the timeout expired first
		 */
		public synchronized boolean awaitCompletedPasses(int targetPasses, long timeoutMs) throws InterruptedException {
			long deadline = System.currentTimeMillis() + timeoutMs;
			while (completedPasses < targetPasses) {
				long remaining = deadline - System.currentTimeMillis();
				if (remaining <= 0) {
					return false;
				}
				wait(remaining);
			}
			return true;
		}
	}

	public class DispatchThread extends Thread {

		final Object dispatcherNotifyObject = new Object();
		public final CompletionSignal finishListener = new CompletionSignal(); //used for tests

		public DispatchThread() {
			super();
			setDaemon(true);
			setName("Simulation Dispatch Thread");
		}

		public void run() {
			reloadSpecialUsers();
			while (true) {
				if((System.currentTimeMillis()-lastSpecialUserCheck) > (5*60*1000)) {
					reloadSpecialUsers();
				}
				boolean bDispatchedAnyJobs = false;

				try {
					// start and stop requests recorded by other processes (vc_simrunrequest), first, so that a start
					// accepted here is scheduled in this pass like any other waiting job (docs/sched-run-request-proposal.md §3.2)
					runRequestProcessor.processPendingRequests();

					final SimulationJobStatus[] allActiveJobsAllSites = simulationDatabase.getActiveJobs(null);
					Set<KeyValue> simKeys = new LinkedHashSet<KeyValue>(); //Linked hash set maintains insertion order
					for (SimulationJobStatus simJobStatus : allActiveJobsAllSites){
						KeyValue simKey = simJobStatus.getVCSimulationIdentifier().getSimulationKey();
						if (!simKeys.contains(simKey)){
							simKeys.add(simKey);
						}
					}
					if (lg.isDebugEnabled()) {
						int numRunning = 0;
						int numWaiting = 0;
						int numDispatched = 0;
						int numQueued = 0;
						for (SimulationJobStatus simJobStatus : allActiveJobsAllSites) {
							if (simJobStatus.getSchedulerStatus().isRunning()) numRunning++;
							if (simJobStatus.getSchedulerStatus().isWaiting()) numWaiting++;
							if (simJobStatus.getSchedulerStatus().isDispatched()) numDispatched++;
							if (simJobStatus.getSchedulerStatus().isQueued()) numQueued++;
						}
						if (numWaiting>0 || numDispatched>0 || numQueued>0){
							lg.debug("Dispatcher starting, database shows "+
										allActiveJobsAllSites.length+" active sim jobs ("+numWaiting+" waiting,"+numDispatched+" dispatched,"+numQueued+" queued,"+numRunning+" running)" +
										" with "+simKeys.size()+" unique sims for this site");
						}
					}
					if (allActiveJobsAllSites != null && allActiveJobsAllSites.length > 0) {
						PartitionStatistics partitionStatistics = htcProxy.getPartitionStatistics();
						int maxOdePerUser = BatchScheduler.getMaxOdeJobsPerUser();
						int maxPdePerUser = BatchScheduler.getMaxPdeJobsPerUser();
						VCellServerID serverID = VCellServerID.getSystemServerID();

						final Map<KeyValue,SimulationRequirements> simulationRequirementsMap = simulationDatabase.getSimulationRequirements(simKeys);
						ArrayList<BatchScheduler.ActiveJob> activeJobs = new ArrayList<BatchScheduler.ActiveJob>();
						for (SimulationJobStatus simJobStatus : allActiveJobsAllSites) {
							SimulationRequirements simulationRequirements = simulationRequirementsMap.get(simJobStatus.getVCSimulationIdentifier().getSimulationKey());
							boolean isPDE = (simulationRequirements!=null)?(simulationRequirements.isPDE()):(false);
							BatchScheduler.ActiveJob activeJob = new BatchScheduler.ActiveJob(simJobStatus, isPDE);
							activeJobs.add(activeJob);
						}
						SchedulerDecisions schedulerDecisions = BatchScheduler.schedule(activeJobs, partitionStatistics, maxOdePerUser, maxPdePerUser, serverID,quotaExemptUsers);
						if (lg.isTraceEnabled()) {
							lg.trace("Dispatcher limits: partitionStatistics="+partitionStatistics+", maxOdePerUser="+maxOdePerUser+", maxPdePerUser="+maxPdePerUser);
							lg.trace(schedulerDecisions.getRunnableThisSite().size() + " runnable jobs to process");
						}

						//
						// temporarily save simulations during this dispatch iteration (to expedite dispatching multiple simulation jobs for same simulation).
						// cache is discarded after use.
						//
						HashMap<KeyValue,Simulation> tempSimulationMap = new HashMap<KeyValue,Simulation>();
						for (ActiveJob jobToRun : schedulerDecisions.getRunnableThisSite()){
							SimulationJobStatus jobStatus = (SimulationJobStatus)jobToRun.jobObject;
							VCSimulationIdentifier vcSimID = jobStatus.getVCSimulationIdentifier();
							try {
								final KeyValue simKey = vcSimID.getSimulationKey();
								Simulation sim = tempSimulationMap.get(simKey);
								if (sim==null){
									sim = simulationDatabase.getSimulation(vcSimID.getOwner(), simKey);
									tempSimulationMap.put(simKey, sim);
								}
								if (lg.isDebugEnabled()) {
                                    lg.debug("dispatching simKey={}, jobId={}, taskId={}", vcSimID, jobStatus.getJobIndex(), jobStatus.getTaskID());
								}
								simDispatcherEngine.onDispatch(sim, jobStatus, simulationDatabase, dispatcherQueueSession_int);
								bDispatchedAnyJobs = true;
							} catch (UpdateSynchronizationException e) {
								// the job was stopped (e.g. through v1) after this pass read it as WAITING; leave it stopped
								lg.warn("dispatch not applied for simKey="+vcSimID+", jobId="+jobStatus.getJobIndex()+", taskId="+jobStatus.getTaskID()+": "+e.getMessage());
							} catch (Exception e) {
								lg.error("failed to dispatch simKey="+vcSimID+", jobId="+jobStatus.getJobIndex()+", taskId="+jobStatus.getTaskID(), e);
								final String failureMessage = FAILED_LOAD_MESSAGE + e.getMessage();
								simDispatcherEngine.onSystemAbort(jobStatus, failureMessage, simulationDatabase, clientStatusTopicSession_int);
							}
							Thread.yield();
						}
					}
				} catch (Exception ex) {
					lg.error(ex.getMessage(), ex);
				}
				finally {
					finishListener.signalCompleted();
				}

				// if there are no messages or no qualified jobs or exceptions, sleep for a few seconds while
				// this will be interrupted if there is a start request.
				if (!bDispatchedAnyJobs){
					synchronized (dispatcherNotifyObject) {
						try {
							long waitTime = 5 * MessageConstants.SECOND_IN_MS;
							dispatcherNotifyObject.wait(waitTime);
						} catch (InterruptedException ex) {
							lg.debug("Dispatch thread wait interrupted", ex);
						}
					}
				}else {
					try { 
						Thread.sleep(1000);
					}catch (InterruptedException e) {
					}
				}
			} // while(true)
		}
	}

	/**
	 * A job DISPATCHED for longer than {@link MessageConstants#INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_NOT_SUBMITTED_TIMEOUT_MS}
	 * (plus the flush time) with no batch job id: submit never sbatch'ed it, so its simJob message was lost. A job
	 * with a batch job id is left alone, as it may wait in SLURM's queue for hours.
	 */
	static boolean isDispatchedButNeverSubmitted(SimulationJobStatus jobStatus, long timeSinceLastUpdateMS, long messageFlushTimeMS) {
		if (!jobStatus.getSchedulerStatus().isDispatched()) {
			return false;
		}
		SimulationExecutionStatus exeStatus = jobStatus.getSimulationExecutionStatus();
		if (exeStatus != null && exeStatus.getHtcJobID() != null) {
			return false;
		}
		return timeSinceLastUpdateMS > MessageConstants.INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_NOT_SUBMITTED_TIMEOUT_MS + messageFlushTimeMS;
	}

	class SimulationMonitor implements ThreadFactory, RejectedExecutionHandler {
		protected final ScheduledThreadPoolExecutor executor;
		private int threadCount;
		ZombieKiller initialZombieKiller = new ZombieKiller();
		QueueFlusher initialQueueFlusher = new QueueFlusher();
		/**
		 * synchronizes {@link SimulationDispatcher#onWorkerEventMessage(VCMessage, VCMessageSession)} and
		 * {@link QueueFlusher#flushWorkerEventQueue()}
		 */
		final Object monitorNotifyObject = new Object();

		public SimulationMonitor( ) {
			threadCount = 1;
			executor =  new ScheduledThreadPoolExecutor(2,this,this);
			executor.scheduleAtFixedRate(initialZombieKiller, INITIAL_ZOMBIE_DELAY, ZOMBIE_MINUTES, TimeUnit.MINUTES);
			executor.scheduleAtFixedRate(initialQueueFlusher, 1,FLUSH_QUEUE_MINUTES,TimeUnit.MINUTES);
			executor.scheduleAtFixedRate(initialTerminalStateReporter, INITIAL_ZOMBIE_DELAY, ZOMBIE_MINUTES, TimeUnit.MINUTES);
		}


		/**
		 * Reports jobs that ended on the cluster without saying so.
		 *
		 * A job the scheduler kills -- out of time, out of memory, node lost, preempted -- never
		 * gets to send a worker event, so without this the simulation sits "running" until the
		 * queue flusher fails it for ten minutes of silence and reports "failed: timed out". Asking
		 * slurm directly gives the actual reason within a minute, which for a SpringSaLaD run that
		 * hit its per-task time limit is the difference between a user knowing what happened and
		 * going looking for a fault in their model.
		 *
		 * The set of jobs to ask about comes from the database, not from a file: whatever is active
		 * for this server and already has a cluster job id. Recovery after a restart is then
		 * automatic, because the database is the thing that survives.
		 *
		 * <b>Two sources, and absence is never failure.</b> squeue answers "alive right now" and
		 * carries a job before accounting does; sacct answers "how did it end" and keeps that for
		 * weeks. A job missing from both is ambiguous -- too new, or purged -- so nothing is
		 * concluded from it and the queue flusher's timeout remains the backstop. Only an explicit
		 * terminal state from sacct is acted on.
		 */
		class TerminalStateReporter implements Runnable {
			@Override
			public void run() {
				try {
					traceThread(this);

					List<HtcJobInfo> requested = new ArrayList<HtcJobInfo>();
					Map<HtcJobInfo, SimulationJobStatus> jobsByHtcInfo = new HashMap<HtcJobInfo, SimulationJobStatus>();
					for (SimulationJobStatus activeJobStatus : simulationDatabase.getActiveJobs(VCellServerID.getSystemServerID())) {
						SimulationExecutionStatus exeStatus = activeJobStatus.getSimulationExecutionStatus();
						if (exeStatus == null || exeStatus.getHtcJobID() == null) {
							// dispatched but not yet in slurm: there is nothing to ask about, and
							// the queue flusher already covers a job that never gets there
							continue;
						}
						KeyValue simKey = activeJobStatus.getVCSimulationIdentifier().getSimulationKey();
						String jobName = HtcProxy.createHtcSimJobName(
								new HtcProxy.SimTaskInfo(simKey, activeJobStatus.getJobIndex(), activeJobStatus.getTaskID()));
						HtcJobInfo htcJobInfo = new HtcJobInfo(exeStatus.getHtcJobID(), jobName);
						requested.add(htcJobInfo);
						jobsByHtcInfo.put(htcJobInfo, activeJobStatus);
					}
					if (requested.isEmpty()) {
						return;
					}

					Map<HtcJobInfo, HtcJobStatus> aliveNow = htcProxy.getRunningJobs();
					Map<HtcJobInfo, HtcJobStatus> accounted = htcProxy.getJobStatus(requested);

					for (HtcJobInfo htcJobInfo : requested) {
						if (aliveNow.containsKey(htcJobInfo)) {
							continue;   // still in the queue
						}
						HtcJobStatus htcJobStatus = accounted.get(htcJobInfo);
						if (htcJobStatus == null) {
							continue;   // not yet in accounting, or purged -- never a failure
						}
						SimulationJobStatus jobStatus = jobsByHtcInfo.get(htcJobInfo);
						VCSimulationIdentifier vcSimID = jobStatus.getVCSimulationIdentifier();
						if (htcJobStatus.isFailed()) {
							WorkerEventMessage.sendWorkerExitError(simMonitorThreadSession_sim, SimulationDispatcher.class.getName(),
									ManageUtils.getHostName(), vcSimID, jobStatus.getJobIndex(), jobStatus.getTaskID(),
									SimulationMessage.jobFailed("ended on the cluster: " + htcJobStatus
											+ " (slurm job " + htcJobInfo.getHtcJobID().getJobNumber() + ")"));
						} else if (htcJobStatus.isStopped()) {
							WorkerEventMessage.sendWorkerExitError(simMonitorThreadSession_sim, SimulationDispatcher.class.getName(),
									ManageUtils.getHostName(), vcSimID, jobStatus.getJobIndex(), jobStatus.getTaskID(),
									SimulationMessage.solverStopped("simulation was cancelled on the cluster (slurm job "
											+ htcJobInfo.getHtcJobID().getJobNumber() + ")"));
						} else if (htcJobStatus.isComplete()) {
							WorkerEventMessage.sendAlternateCompleted(simMonitorThreadSession_sim, SimulationDispatcher.class.getName(),
									vcSimID, ManageUtils.getHostName(), jobStatus.getJobIndex(), jobStatus.getTaskID());
						}
					}
				} catch (Exception e) {
					lg.error("terminal state reporter failed: " + e.getMessage(), e);
				}
			}
		}

		private final TerminalStateReporter initialTerminalStateReporter = new TerminalStateReporter();

		/**
		 * find and kill zombie processes
		 */
		class ZombieKiller implements Runnable {
			public static final String noJob = "no jobStatus found in database for running htc job";
			public static final String newJobFound = "newer task found in database for running htc job";
			public static final String jobIsAlreadyDone = "jobStatus Done in database for running htc job";
			@Override
			public void run() {
				try {
					traceThread(this);
					Map<HtcJobInfo, HtcJobStatus> runningJobs = htcProxy.getRunningJobs();
					for (HtcJobInfo htcJobInfo : runningJobs.keySet()){
						try {
							String simJobName = htcJobInfo.getJobName();
							if (!simJobName.startsWith(HtcProxy.JOB_NAME_PREFIX_SIMULATION)){
								continue;
							}
							HtcProxy.SimTaskInfo simTaskInfo = HtcProxy.getSimTaskInfoFromSimJobName(simJobName);
							SimulationJobStatus simJobStatus = simulationDatabase.getLatestSimulationJobStatus(simTaskInfo.simId, simTaskInfo.jobIndex);
							String failureMessage = null;
							boolean killJob = false;
							if (simJobStatus==null){
								failureMessage = noJob;
								killJob = true;
							}else if (simTaskInfo.taskId < simJobStatus.getTaskID()){
								failureMessage = newJobFound;
								killJob = true;
							}else if (simJobStatus.getSchedulerStatus().isDone()){
								failureMessage = jobIsAlreadyDone;
								if (simJobStatus.getSimulationExecutionStatus()==null){
									killJob = true;
								}else if (simJobStatus.getSchedulerStatus().isStopped() && simTaskInfo.taskId == simJobStatus.getTaskID()){
									// A STOPPED job's solver is killed at once. Its worker events restart the activity clock
									// below, so while it keeps reporting it would never be killed: a stop that lands during
									// dispatch, or a stop whose own kill failed, would leave it running to completion.
									// (docs/sched-stop-robustness-proposal.md, change E)
									killJob = true;
								}else{
									// COMPLETED and FAILED keep a deliberate 10-minute grace (lead architect, 2026-11-30): a
									// solver may still be finishing its work after it reports a terminal state.
									SimulationStateMachine ssm = simDispatcherEngine.getSimulationStateMachine(simTaskInfo.simId, simTaskInfo.jobIndex);
									long elapsedTimeMS = System.currentTimeMillis() - ssm.getSolverProcessTimestamp(); 
									if (elapsedTimeMS > MessageConstants.INTERVAL_HTCJOBKILL_DONE_TIMEOUT_MS){
										killJob = true;
									}
								}
							}
							if (killJob && HtcProxy.isMySimulationJob(htcJobInfo)){
								if (lg.isWarnEnabled()) {
                                    lg.warn("killing {}; {}; {}", htcJobInfo, failureMessage, simJobStatus);
								}
								htcProxy.killJobSafe(htcJobInfo);
							}
						}catch (Exception e){
							lg.error(e.getMessage(), e);
						}
					}
				}
				catch (Exception e) {
					//in case of transient status failure, reset timestamps to avoid premature termination of 
					//jobs
					simDispatcherEngine.resetTimeStamps();
					lg.error(e.getMessage(), e);
				}
			}
		}

		/**
		 * flush message queue
		 */
		 class QueueFlusher implements Runnable {
			protected final static String timeOutFailure = "failed: timed out";
			protected final static String unreferencedFailure = "failed: unreferenced simulation";
			protected final static String notSubmittedFailure = "failed: the simulation was not submitted to the compute cluster within an hour; please run it again";
			protected final CompletionSignal finishListener = new CompletionSignal(); //used for tests
			public void run() {
				try {
					traceThread(this);
					//
					// flush the message queue and measure processing time.
					//
					long startFlushTimeMS = System.currentTimeMillis();
					flushWorkerEventQueue();
					long endFlushTimeMS = System.currentTimeMillis();
					long messageFlushTimeMS = endFlushTimeMS - startFlushTimeMS;

					//
					// abort unresponsive or unreferenced jobs
					//
					abortStalledOrUnreferencedSimulationTasks(messageFlushTimeMS);
				} catch (Exception e1) {
					lg.error(e1.getMessage(), e1);
				} finally {
					finishListener.signalCompleted();
				}
			}
			
			private void flushWorkerEventQueue() throws VCMessagingException{
				VCMessage message = simMonitorThreadSession_sim.createObjectMessage(VCMongoMessage.getServiceStartupTime());
				message.setStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY,MessageConstants.MESSAGE_TYPE_FLUSH_VALUE);
				synchronized (monitorNotifyObject) {
					simMonitorThreadSession_sim.sendQueueMessage(VCellQueue.WorkerEventQueue, message, false, MessageConstants.MINUTE_IN_MS*5L);
					try {
						long startWaitTime = System.currentTimeMillis();
						monitorNotifyObject.wait(QUEUE_FLUSH_WAITIME);
						long endWaitTime = System.currentTimeMillis();
						long elapsedFlushTime = endWaitTime-startWaitTime;
                        lg.info("flushed worker event queue: elapsedTime={} s", elapsedFlushTime / 1000.0);
						if (elapsedFlushTime >= QUEUE_FLUSH_WAITIME){
							throw new VCMessagingException("worker event queue flush timed out (>"+QUEUE_FLUSH_WAITIME+" s), considerable message backlog?");
						}
					} catch (InterruptedException e) {
						lg.warn("flush worker queue interrupted",e);
					}
				}
			}

			private void abortStalledOrUnreferencedSimulationTasks(long messageFlushTimeMS) throws SQLException, DataAccessException{

				//
				// message queue has already been flushed ... and the time it took was recorded in messageFlushTimeMS
				//
				// because of this, we don't have to worry about killing jobs prematurely.
				//
				// here we want to kill jobs that are:
				//
				//  1) "timed out" (same VCellServerID)  ("Running" or "Dispatched")   (last update older than 10 minutes + flush time)
				//
				// or
				//
				//  2) "unreferenced" (same VCellServerID)   ("Waiting" or "Queued" or "Dispatched" or "Running")   (not referenced by BioModel, MathModel, or Simulation parent reference)
				//
				//
				long currentTimeMS = System.currentTimeMillis();
				SimulationJobStatus[] activeJobStatusArray = simulationDatabase.getActiveJobs(VCellServerID.getSystemServerID());
				Set<KeyValue> unreferencedSimKeys = simulationDatabase.getUnreferencedSimulations();
				for (SimulationJobStatus activeJobStatus : activeJobStatusArray){
					SchedulerStatus schedulerStatus = activeJobStatus.getSchedulerStatus();

					KeyValue simId = activeJobStatus.getVCSimulationIdentifier().getSimulationKey();
					int jobIndex = activeJobStatus.getJobIndex();
					SimulationStateMachine ssm = simDispatcherEngine.getSimulationStateMachine(simId, jobIndex);
					long timeSinceLastUpdateMS = currentTimeMS - ssm.getSolverProcessTimestamp(); 

					//
					// fail any active jobs
					//
					boolean bTimedOutSimulation = (schedulerStatus.isRunning() || schedulerStatus.isDispatched()) && (timeSinceLastUpdateMS > (MessageConstants.INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_RUNNING_TIMEOUT_MS + messageFlushTimeMS));

					//
					// fail any dispatched job that never reached the cluster (no batch job id) within the hour
					//
					boolean bNotSubmitted = !bTimedOutSimulation && isDispatchedButNeverSubmitted(activeJobStatus, timeSinceLastUpdateMS, messageFlushTimeMS);

					//
					// fail any queued jobs
					//
					if (schedulerStatus.isQueued() && (timeSinceLastUpdateMS > MessageConstants.INTERVAL_SIMULATIONJOBSTATUS_QUEUED_TIMEOUT_MS + messageFlushTimeMS)){
						bTimedOutSimulation = true;
					}

					boolean bUnreferencedSimulation = unreferencedSimKeys.contains(activeJobStatus.getVCSimulationIdentifier().getSimulationKey());

					if (bTimedOutSimulation || bNotSubmitted || bUnreferencedSimulation){
						String failureMessage = (bTimedOutSimulation) ? timeOutFailure : (bNotSubmitted ? notSubmittedFailure : unreferencedFailure);
                        lg.info("obsolete job detected at timestampMS={}, status={}", currentTimeMS, activeJobStatus);
						//SimulationStateMachine simStateMachine = simDispatcherEngine.getSimulationStateMachine(activeJobStatus.getVCSimulationIdentifier().getSimulationKey(), activeJobStatus.getJobIndex());
						//					lg.debug(simStateMachine.show());
						lg.warn("{} {}", activeJobStatus, failureMessage);
						simDispatcherEngine.onSystemAbort(activeJobStatus, failureMessage, simulationDatabase, clientStatusTopicSession_int);
						if (activeJobStatus.getSimulationExecutionStatus()!=null && activeJobStatus.getSimulationExecutionStatus().getHtcJobID()!=null){
							HtcJobID htcJobId = activeJobStatus.getSimulationExecutionStatus().getHtcJobID();
							try {
								htcProxy.killJobUnsafe(htcJobId);
							} catch (ExecutableException | HtcException e) {
								lg.error(e);
							}
						}
					}
				}			
			}
		}

		@Override
		public void rejectedExecution(Runnable r, ThreadPoolExecutor arg1) {
			lg.warn("Failed to execute " + r.getClass( ).getName());
		}

		@Override
		public Thread newThread(Runnable r) {
			Thread t = new Thread(r,"SimulationMonitor " + threadCount++);
			t.setDaemon(true);
			t.setPriority(Thread.MIN_PRIORITY + 1);
			return t;
		}
	}

	/**
	 * <b>Tests only: run-request processing is OFF.</b> The dispatcher gets a request store that is always empty, so
	 * start and stop requests in {@code vc_simrunrequest} are never carried out. For tests of the other parts of
	 * sched; production uses {@link #simulationDispatcherCreator()}, which always passes the real table.
	 */
	public static SimulationDispatcher simulationDispatcherCreator(SimulationDatabase simulationDatabase, VCMessagingService messagingServiceInternal,
																   VCMessagingService messagingServiceSim, HtcProxy htcProxy, boolean startDispatcher){
		RunRequestProcessor.RunRequestStore noRequests = new RunRequestProcessor.RunRequestStore() {
			@Override
			public List<SimRunRequest> getPendingSimRunRequests(VCellServerID serverID, int limit) {
				return List.of();
			}

			@Override
			public boolean completeSimRunRequest(KeyValue requestKey, SimRunRequest.State state, Integer runID, String problem, String detail) {
				throw new IllegalStateException("there are no run requests");
			}

			@Override
			public SimRunRequest getSimRunRequest(KeyValue requestKey) {
				return null;
			}
		};
		return simulationDispatcherCreator(simulationDatabase, messagingServiceInternal, messagingServiceSim, htcProxy, noRequests, startDispatcher);
	}

	public static SimulationDispatcher simulationDispatcherCreator(SimulationDatabase simulationDatabase, VCMessagingService messagingServiceInternal,
																   VCMessagingService messagingServiceSim, HtcProxy htcProxy,
																   RunRequestProcessor.RunRequestStore runRequestStore, boolean startDispatcher){
		return new SimulationDispatcher(simulationDatabase, messagingServiceInternal, messagingServiceSim, htcProxy, runRequestStore, startDispatcher);
	}

	public static SimulationDispatcher simulationDispatcherCreator() throws SQLException, DataAccessException {
		ConnectionFactory conFactory = DatabaseService.getInstance().createConnectionFactory();
		KeyFactory keyFactory = conFactory.getKeyFactory();
		DatabaseServerImpl databaseServerImpl = new DatabaseServerImpl(conFactory, keyFactory);
		AdminDBTopLevel adminDbTopLevel = new AdminDBTopLevel(conFactory);
		SimulationDatabase simulationDatabase = new SimulationDatabaseDirect(adminDbTopLevel, databaseServerImpl, true);

		// simJob and clientStatus: Artemis by default, activemqint if vcell.jms.int.broker=activemq (InternalBroker)
		VCMessagingService vcMessagingServiceInternal = InternalBroker.createForLongLivedConsumerService("sched");

		VCMessagingService vcMessagingServiceSim = VCMessagingServiceActiveMQ.createForLongLivedConsumerService();
		String jmshost_sim = PropertyLoader.getRequiredProperty(PropertyLoader.jmsSimHostInternal);
		int jmsport_sim = Integer.parseInt(PropertyLoader.getRequiredProperty(PropertyLoader.jmsSimPortInternal));
		vcMessagingServiceSim.setConfiguration(new ServerMessagingDelegate(), jmshost_sim, jmsport_sim);

		return SimulationDispatcher.simulationDispatcherCreator(simulationDatabase,
				vcMessagingServiceInternal, vcMessagingServiceSim, SlurmProxy.createRemoteProxy(),
				RunRequestProcessor.RunRequestStore.of(adminDbTopLevel), true);
	}

	private SimulationDispatcher(SimulationDatabase simulationDatabase, VCMessagingService messagingServiceInternal,
								 VCMessagingService messagingServiceSim, HtcProxy htcProxy,
								 RunRequestProcessor.RunRequestStore runRequestStore, boolean startDispatcher){
		this.simulationDatabase = simulationDatabase;
		this.vcMessagingService_int = messagingServiceInternal;
		this.vcMessagingService_sim = messagingServiceSim;

		QueueListener workerEventListener = new QueueListener() {
			public void onQueueMessage(VCMessage vcMessage, VCMessageSession session) throws RollbackException {
				onWorkerEventMessage(vcMessage, session);
			}
		};
		VCMessageSelector workerEventSelector = null;
		String threadName = "Worker Event Consumer";
		workerEventConsumer_sim = new VCQueueConsumer(VCellQueue.WorkerEventQueue, workerEventListener, workerEventSelector, threadName, MessageConstants.PREFETCH_LIMIT_WORKER_EVENT);
		this.vcMessagingService_sim.addMessageConsumer(workerEventConsumer_sim);

		// No consumer on simReq: RPC was removed (plan §5.1.2 item 3, D-26). Runs are started and stopped through run
		// requests in the database (RunRequestProcessor). SimulationServiceImpl stays as the tests' entry point.
		simServiceImpl = new SimulationServiceImpl();

		this.dispatcherQueueSession_int = this.vcMessagingService_int.createProducerSession();
		this.clientStatusTopicSession_int = this.vcMessagingService_int.createProducerSession();


		this.simMonitorThreadSession_sim = this.vcMessagingService_sim.createProducerSession();
		this.htcProxy = htcProxy;
		this.runRequestProcessor = RunRequestProcessor.create(runRequestStore, simulationDatabase, simDispatcherEngine,
				dispatcherQueueSession_int, htcProxy);

		// Wait until all resources are created to start separate threads

		this.simMonitor = new SimulationMonitor();
		this.dispatchThread = new DispatchThread();
		if (startDispatcher){
			this.dispatchThread.start();
		}
	}


	void onWorkerEvent(WorkerEvent workerEvent) {
		boolean refusedAsAlreadyDone = simDispatcherEngine.onWorkerEvent(workerEvent, simulationDatabase, clientStatusTopicSession_int);
		if (refusedAsAlreadyDone) {
			stopSolverOfJobStoppedElsewhere(workerEvent);
		}
	}

	/**
	 * A worker event was refused because its job is already done in the database, although sched still
	 * held it as active: another process changed it. If that process stopped the job (a v1 stop through
	 * vcell-rest writes STOPPED and nothing else), the solver is still running and was never told. Do
	 * what sched's own stop does (SimulationServiceImpl.stopSimulation, SimulationStateMachine.onStopRequest):
	 * send StopSimulation on the service-control topic for the one task that reported. The batch job is killed
	 * by the ZombieKiller at its next pass (change E of docs/sched-stop-robustness-proposal.md).
	 *
	 * <p>Runs once per such job: the refusal drops sched's cached copy, so later events from the same
	 * solver read STOPPED and are discarded by the state machine without reaching the database.
	 * See docs/sched-status-guard-proposal.md, change B1.
	 */
	void stopSolverOfJobStoppedElsewhere(WorkerEvent workerEvent) {
		KeyValue simKey = workerEvent.getVCSimulationDataIdentifier().getSimulationKey();
		int jobIndex = workerEvent.getJobIndex();
		int taskID = workerEvent.getTaskID();
		try {
			SimulationJobStatus jobStatus = simulationDatabase.getLatestSimulationJobStatus(simKey, jobIndex);
			if (jobStatus == null || !jobStatus.getSchedulerStatus().isStopped() || jobStatus.getTaskID() != taskID) {
				return; // completed or failed, or a newer task exists: nothing to stop here
			}
			lg.warn("simKey={}, jobIndex={}, taskID={} was stopped outside sched but its solver is still reporting; stopping the solver",
					simKey, jobIndex, taskID);

			VCMessage msg = clientStatusTopicSession_int.createMessage();
			msg.setStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY, MessageConstants.MESSAGE_TYPE_STOPSIMULATION_VALUE);
			msg.setLongProperty(MessageConstants.SIMKEY_PROPERTY, Long.parseLong(simKey.toString()));
			msg.setIntProperty(MessageConstants.JOBINDEX_PROPERTY, jobIndex);
			msg.setIntProperty(MessageConstants.TASKID_PROPERTY, taskID);
			msg.setStringProperty(VCMessagingConstants.USERNAME_PROPERTY, jobStatus.getVCSimulationIdentifier().getOwner().getName());
			if (jobStatus.getSimulationExecutionStatus() != null && jobStatus.getSimulationExecutionStatus().getHtcJobID() != null) {
				msg.setStringProperty(MessageConstants.HTCJOBID_PROPERTY, jobStatus.getSimulationExecutionStatus().getHtcJobID().toDatabase());
			}
			clientStatusTopicSession_int.sendTopicMessage(VCellTopic.ServiceControlTopic, msg);
			// The batch job itself is killed by the ZombieKiller at its next pass (within a minute), which treats a
			// STOPPED job's running solver as a zombie and keeps retrying while it runs. Killing it here would need
			// squeue over ssh on the worker-event thread (docs/sched-stop-robustness-proposal.md, change E).
		} catch (Exception e) {
			lg.error("failed to stop the solver of simKey=" + simKey + ", jobIndex=" + jobIndex + ", taskID=" + taskID, e);
		}
	}

	/**
	 * @param vcMessage
	 * @param session
	 */
	private void onWorkerEventMessage(VCMessage vcMessage, VCMessageSession session) {
		try {
			//
			// process WorkerEventQueue flush message
			//
			if (vcMessage.propertyExists(VCMessagingConstants.MESSAGE_TYPE_PROPERTY) && vcMessage.getStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY).equals(MessageConstants.MESSAGE_TYPE_FLUSH_VALUE)){
				if (simMonitor!=null){
					try {
						synchronized (simMonitor.monitorNotifyObject){
							simMonitor.monitorNotifyObject.notify();
						}
					}catch (IllegalMonitorStateException e){
						lg.warn(e);
					}
				}
				return;
			}

			WorkerEventMessage.UserResolver userResolver = new WorkerEventMessage.UserResolver() {
				@Override
				public User getUser(String username) {
					try {
						return simulationDatabase.getUser(username);
					}catch (SQLException | DataAccessException e){
						throw new RuntimeException("cannot resolve user from userid "+username,e);
					}
				}
			};
			
			WorkerEventMessage workerEventMessage = new WorkerEventMessage(userResolver, vcMessage);
			WorkerEvent workerEvent = workerEventMessage.getWorkerEvent();
			onWorkerEvent(workerEvent);

		} catch (Exception ex) {
			lg.error(ex.getMessage(), ex);
		}
	}
	
	/**
	 * log time and thread id if {@link #lg} {@link Logger#isTraceEnabled()} is true
	 * @param source used to print class name
	 */
	private void traceThread(Object source) {
		if (lg.isDebugEnabled()) {
			lg.debug(source.getClass( ).getName() + " thread id "  + Thread.currentThread().getId( ) + 
				" commencing run cycle at " +  new SimpleDateFormat("k:m:s").format(new Date( )) );
		}
	}

}
