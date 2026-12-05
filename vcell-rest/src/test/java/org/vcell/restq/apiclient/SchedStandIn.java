package org.vcell.restq.apiclient;

import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.server.dispatcher.RunRequestProcessor;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.message.server.dispatcher.SimulationDispatcherEngine;
import cbit.vcell.message.server.htc.HtcJobStatus;
import cbit.vcell.message.server.htc.HtcProxy;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.simdata.PortableCommand;
import cbit.vcell.solvers.ExecutableCommand;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.io.File;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Sched in vcell-rest's tests: the real {@link RunRequestProcessor} of vcell-server, built with
 * {@link RunRequestProcessor#create} as sched builds it, over sched's real engine and its own
 * {@link SimulationDatabaseDirect} with the job-status cache on, sharing the test's database with vcell-rest. So the
 * real writer (vcell-rest) and the real processor are tested together.
 *
 * <p>Only Slurm and the broker are stand-ins: {@code killJobs} calls are recorded in {@link #killJobsCalls} and
 * {@code killJobsNamed} calls in {@link #killJobsNamedCalls}, and the
 * status messages sched publishes go nowhere ({@link #discardingSession()}).
 */
public final class SchedStandIn {

	public final SimulationDispatcherEngine engine = new SimulationDispatcherEngine();
	public final SimulationDatabaseDirect schedDb;
	/** The job-name substrings sched's {@code htcProxy.killJobs} was called with, in order. */
	public final List<String> killJobsCalls = Collections.synchronizedList(new ArrayList<>());
	/** The exact job names of each precise kill of a stop ({@code htcProxy.killJobsNamed}, #2442), in order. */
	public final List<List<String>> killJobsNamedCalls = Collections.synchronizedList(new ArrayList<>());
	/** Runs once, between the processor's poll and its work on the rows it read (another process acting then). */
	public volatile Runnable afterPoll;

	private final RunRequestProcessor processor;
	private int lastPollSize;

	public SchedStandIn(AgroalConnectionFactory connectionFactory) throws Exception {
		AdminDBTopLevel adminDb = new AdminDBTopLevel(connectionFactory);
		DatabaseServerImpl databaseServer = new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory());
		schedDb = new SimulationDatabaseDirect(adminDb, databaseServer, true);
		RunRequestProcessor.RunRequestStore table = RunRequestProcessor.RunRequestStore.of(adminDb);
		RunRequestProcessor.RunRequestStore observed = new RunRequestProcessor.RunRequestStore() {
			@Override
			public List<SimRunRequest> getPendingSimRunRequests(VCellServerID serverID, int limit) throws SQLException, DataAccessException {
				List<SimRunRequest> pending = table.getPendingSimRunRequests(serverID, limit);
				lastPollSize = pending.size();
				Runnable hook = afterPoll;
				if (hook != null) {
					afterPoll = null;
					hook.run();
				}
				return pending;
			}

			@Override
			public boolean completeSimRunRequest(KeyValue requestKey, SimRunRequest.State state, Integer runID, String problem, String detail)
					throws SQLException, DataAccessException {
				return table.completeSimRunRequest(requestKey, state, runID, problem, detail);
			}

			@Override
			public SimRunRequest getSimRunRequest(KeyValue requestKey) throws SQLException, DataAccessException {
				return table.getSimRunRequest(requestKey);
			}
		};
		processor = RunRequestProcessor.create(observed, schedDb, engine, discardingSession(), new RecordingHtcProxy());
	}

	/** The batch-job name of the latest task of a job, as sched names it on this site. */
	public String jobNameOfLatestTask(KeyValue simKey, int jobIndex) throws SQLException, DataAccessException {
		int taskID = schedDb.getLatestSimulationJobStatus(simKey, jobIndex).getTaskID();
		return HtcProxy.createHtcSimJobName(new HtcProxy.SimTaskInfo(simKey, jobIndex, taskID));
	}

	/** One pass of the real processor over this site's PENDING requests. Returns how many its poll read. */
	public int processRunRequests() {
		lastPollSize = 0;
		processor.processPendingRequests();
		return lastPollSize;
	}

	/** Slurm: records killJobs; nothing else is used by the request path. */
	private final class RecordingHtcProxy extends HtcProxy {
		RecordingHtcProxy() {
			super(null, "htcUser");
		}

		@Override public void killJobs(String htcJobSubstring) { killJobsCalls.add(htcJobSubstring); }
		@Override public void killJobsNamed(Collection<String> jobNames) { killJobsNamedCalls.add(List.copyOf(jobNames)); }
		@Override public void killJobSafe(HtcJobInfo htcJobInfo) { throw new UnsupportedOperationException(); }
		@Override public void killJobUnsafe(HtcJobID htcJobId) { throw new UnsupportedOperationException(); }
		@Override public Map<HtcJobInfo, HtcJobStatus> getJobStatus(List<HtcJobInfo> requestedHtcJobInfos) { return Map.of(); }
		@Override public HtcJobID submitJob(String jobName, File subFileInternal, File subFileExternal, ExecutableCommand.Container commandSet,
											int ncpus, double memSize, Collection<PortableCommand> postProcessingCommands, SimulationTask simTask,
											File primaryUserDirExternal) { throw new UnsupportedOperationException(); }
		@Override public HtcJobID submitOptimizationJob(String jobName, File subFileInternal, File subFileExternal, File optProblemInputFile,
														File optProblemOutputFile, File optReportFile) { throw new UnsupportedOperationException(); }
		@Override public HtcProxy cloneThreadsafe() { return this; }
		@Override public Map<HtcJobInfo, HtcJobStatus> getRunningJobs() { return Map.of(); }
		@Override public PartitionStatistics getPartitionStatistics() { return new PartitionStatistics(0, 100, 0); }
		@Override public String getSubmissionFileExtension() { return ""; }
	}

	/** Sched publishes each status on the client topic; the tests have no broker, so the messages go nowhere. */
	public static VCMessageSession discardingSession() {
		VCMessage message = (VCMessage) Proxy.newProxyInstance(VCMessage.class.getClassLoader(),
				new Class<?>[]{VCMessage.class}, (p, m, a) -> defaultFor(m.getReturnType()));
		return (VCMessageSession) Proxy.newProxyInstance(VCMessageSession.class.getClassLoader(),
				new Class<?>[]{VCMessageSession.class},
				(p, m, a) -> VCMessage.class.isAssignableFrom(m.getReturnType()) ? message : defaultFor(m.getReturnType()));
	}

	private static Object defaultFor(Class<?> type) {
		if (!type.isPrimitive() || type == void.class) return null;
		if (type == boolean.class) return false;
		if (type == char.class) return '\0';
		if (type == long.class) return 0L;
		if (type == float.class) return 0f;
		if (type == double.class) return 0d;
		if (type == byte.class) return (byte) 0;
		if (type == short.class) return (short) 0;
		return 0;
	}
}
