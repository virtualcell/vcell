/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.api.server;
import javax.swing.event.EventListenerList;

import cbit.vcell.client.server.JobManager;
import cbit.vcell.client.server.SimStatusEvent;
import cbit.vcell.client.server.SimStatusListener;
import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.DataAccessException;

import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.server.ExportJobStatus;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.SimulationJobStatus;
import org.vcell.api.messaging.PolledSimulationStatusListener;
import org.vcell.util.document.KeyValue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;
/**
 * Insert the type's description here.
 * Creation date: (6/1/2004 11:07:51 PM)
 * @author: Ion Moraru
 */
public class ClientJobManager implements JobManager, PolledSimulationStatusListener {
	private final static Logger lg = LogManager.getLogger(ClientJobManager.class);

	private ClientServerManager clientServerManager = null;
	private EventListenerList listenerList = new EventListenerList();
	/** Tests only: the document manager, instead of the server manager's. */
	private DocumentManager documentManager = null;
	/** Tests only: the simulation controller, instead of the server manager's. */
	private SimulationController simulationController = null;

	/**
	 * Failures already announced to the windows, so that one failure reaches the user once. While the desktop polls
	 * /api/v2 (run-control step 8a), v0 events keep arriving for the same runs, and both paths report a failure.
	 * A job's failure is known by its simulation, job and task; a refused start (sched's v0 refusal, jobIndex -1, or a
	 * refused or rejected v2 start, which has no job) by its simulation, announced once within REFUSAL_WINDOW_MILLIS.
	 * The most recent 1000 are kept.
	 */
	private final Map<String, Long> announcedFailures = new LinkedHashMap<>() {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
			return size() > 1000;
		}
	};
	static final long REFUSAL_WINDOW_MILLIS = 120_000;
	private LongSupplier clock = System::currentTimeMillis;

/**
 * Insert the method's description here.
 * Creation date: (6/1/2004 11:12:34 PM)
 * @param csm org.vcell.api.server.ClientServerManager
 */
public ClientJobManager(ClientServerManager csm) {
	clientServerManager = csm;
}

/** Tests: a job manager over this document manager, with this clock. */
ClientJobManager(DocumentManager documentManager, LongSupplier clock) {
	this.documentManager = documentManager;
	this.clock = clock;
}

/** Tests: a job manager over this document manager and simulation controller, with this clock. */
ClientJobManager(DocumentManager documentManager, SimulationController simulationController, LongSupplier clock) {
	this(documentManager, clock);
	this.simulationController = simulationController;
}

private DocumentManager getDocumentManager() {
	return documentManager != null ? documentManager : getClientServerManager().getDocumentManager();
}

private SimulationController getSimulationController() {
	return simulationController != null ? simulationController : getClientServerManager().getSimulationController();
}

/**
 * The /api/v2 event cursor expired (run-control design §3.3, §4.1 point 4): status events may have been missed, so
 * the status of every simulation the desktop has cached (what it follows: the simulations of the documents it opened)
 * is read again, cached and announced as a polled status is. Only what changed in the gap is news: a failure is
 * announced only if the cached status did not already show that job and task failed (a simulation that had failed
 * before the gap pops up nothing), and new data only if the cached status had none. A status that cannot be read is
 * dropped from the cache, so the next look at it asks the server. Called on the event poll's thread, before the events
 * after the new cursor are delivered.
 */
public void resyncSimulationStatuses() {
	DocumentManager dm = getDocumentManager();
	SimulationController controller = getSimulationController();
	int read = 0;
	for (KeyValue key : dm.getCachedServerSimulationStatusKeys()) {
		try {
			SimulationStatus before = dm.getServerSimulationStatus(new VCSimulationIdentifier(key, null));   // cached
			SimulationStatus status = controller.getSimulationStatus(key);
			// a status made on the desktop has no jobs, and so no owner
			VCSimulationIdentifier statusId = status == null || status.getJobStatus(0) == null ? null : status.getVCSimulationIdentifier();
			SimulationJobStatus newlyFailed = firstNewlyFailedJob(before, status);
			boolean newData = status != null && status.getHasData() && !jobsSignature(status).equals(jobsSignature(before));
			simulationStatusPolled(new VCSimulationIdentifier(key, statusId == null ? null : statusId.getOwner()), status,
					newData, newlyFailed != null, newlyFailed == null ? 0 : newlyFailed.getJobIndex());
			read++;
		} catch (Exception e) {
			dm.forgetServerSimulationStatus(key);
			lg.warn("resync: reading the status of simulation " + key + " failed; it is read again when next shown", e);
		}
	}
	lg.info("resync: read the status of " + read + " simulation(s) again after the event cursor expired");
}

/**
 * The first job of {@code status} that failed and that {@code before} did not already show failed (same job and
 * task); null if none. For a scan whose job 0 failed before the gap and job 3 in it, job 3.
 */
static SimulationJobStatus firstNewlyFailedJob(SimulationStatus before, SimulationStatus status) {
	for (int i = 0; status != null && status.getJobStatus(i) != null; i++) {
		SimulationJobStatus job = status.getJobStatus(i);
		if (job.getSchedulerStatus().isFailed() && !failedBefore(before, job)) {
			return job;
		}
	}
	return null;
}

/**
 * What the result windows show of a status's jobs: each job's state, task, progress, estimated duration and end date.
 * A status with data whose signature changed (a run that progressed or finished) is new data for them; one that did
 * not is not. The estimate (langevin only) is part of it so that an event that changes only the estimate is announced:
 * a long batch keeps progress at 0 for hours while its estimate is already known and refreshed.
 */
static String jobsSignature(SimulationStatus status) {
	if (status == null) {
		return "never-ran";
	}
	StringBuilder sb = new StringBuilder(String.valueOf(status.getStatusString())).append('|').append(status.getHasData());
	for (int i = 0; status.getJobStatus(i) != null; i++) {
		SimulationJobStatus job = status.getJobStatus(i);
		sb.append('|').append(job.getJobIndex()).append('/').append(job.getSchedulerStatus()).append('/').append(job.getTaskID())
				.append('/').append(job.hasData()).append('/').append(status.getProgressAt(job.getJobIndex()))
				.append('/').append(status.getEstimatedTimeAt(job.getJobIndex()))
				.append('/').append(job.getEndDate() == null ? "-" : job.getEndDate().getTime())
				.append('/').append(job.getSimulationMessage() == null ? "-" : job.getSimulationMessage().getDisplayMessage());
	}
	return sb.toString();
}

/** True if the status cached before already showed this job, with this task, failed. */
static boolean failedBefore(SimulationStatus before, SimulationJobStatus failedJob) {
	for (int i = 0; before != null && before.getJobStatus(i) != null; i++) {
		SimulationJobStatus job = before.getJobStatus(i);
		if (job.getJobIndex() == failedJob.getJobIndex() && job.getTaskID() == failedJob.getTaskID()
				&& job.getSchedulerStatus().isFailed()) {
			return true;
		}
	}
	return false;
}


/**
 * addSimulationStatusEventListener method comment.
 */
public synchronized void addSimStatusListener(SimStatusListener listener) {
	listenerList.add(SimStatusListener.class, listener);
}


/**
 * Insert the method's description here.
 * Creation date: (11/17/2000 11:43:22 AM)
 * @param event cbit.rmi.event.JobCompletedEvent
 */
protected void fireSimStatusEvent(SimStatusEvent event) {
	// Guaranteed to return a non-null array
	Object[] listeners = listenerList.getListenerList();
	// Process the listeners last to first, notifying
	// those that are interested in this event
	for (int i = listeners.length-2; i>=0; i-=2) {
	    if (listeners[i]==SimStatusListener.class) {
		    fireSimStatusEvent(event, (SimStatusListener)listeners[i+1]);
	    }	       
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 3:49:15 PM)
 */
private void fireSimStatusEvent(SimStatusEvent event, SimStatusListener listener) {
    listener.simStatusChanged(event);
}


/**
 * Insert the method's description here.
 * Creation date: (6/2/2004 1:58:19 AM)
 * @return org.vcell.api.server.ClientServerManager
 */
private ClientServerManager getClientServerManager() {
	return clientServerManager;
}


/**
 * Insert the method's description here.
 * Creation date: (6/4/2004 3:22:42 PM)
 */
public ExportJobStatus getExportJobStatus(ExportSpecs exportSpecs) throws org.vcell.util.DataAccessException {
	try {
		return getClientServerManager().getExportController().getExportJobStatus(exportSpecs);
	} catch (RemoteProxyException rexc) {
		handleRemoteProxyException(rexc);
		// once more before we fail
		try {
			return getClientServerManager().getExportController().getExportJobStatus(exportSpecs);
		} catch (RemoteProxyException rexc2) {
			handleRemoteProxyException(rexc2);
			throw new DataAccessException("ExportJobStatus inquiry for '"+exportSpecs.getVCDataIdentifier()+"' failed\n"+rexc2.getMessage());
		}
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/4/2004 3:22:42 PM)
 */
public SimulationStatus getServerSimulationStatus(VCSimulationIdentifier vcSimulationIdentifier) throws org.vcell.util.DataAccessException {
	return getDocumentManager().getServerSimulationStatus(vcSimulationIdentifier);
}


/**
 * Insert the method's description here.
 * Creation date: (1/4/01 1:38:14 PM)
 * @param remoteProxyException RemoteProxyException
 */
private void handleRemoteProxyException(cbit.vcell.message.server.bootstrap.client.RemoteProxyException remoteProxyException) {
	lg.error(remoteProxyException);
}


/**
 * removeSimulationStatusEventListener method comment.
 */
public synchronized void removeSimStatusListener(SimStatusListener listener) {
	listenerList.remove(SimStatusListener.class, listener);
}


public void simulationJobStatusChanged(cbit.rmi.event.SimulationJobStatusEvent simJobStatusEvent) {
	try {
		DocumentManager dm = getDocumentManager();
		String before = jobsSignature(dm.getServerSimulationStatus(simJobStatusEvent.getVCSimulationIdentifier()));
		dm.updateServerSimulationStatusFromJobEvent(simJobStatusEvent);
		boolean changed = !before.equals(jobsSignature(dm.getServerSimulationStatus(simJobStatusEvent.getVCSimulationIdentifier())));
		SimulationJobStatus jobStatus = simJobStatusEvent.getJobStatus();
		boolean newFailure = jobStatus.getSchedulerStatus().isFailed()
				&& firstAnnouncement(failureKey(simJobStatusEvent.getVCSimulationIdentifier().getSimulationKey(), jobStatus));
		boolean newData = simJobStatusEvent.getTimepoint() != null;
		if (!changed && !newData && !newFailure) {
			// nothing to tell the windows: the same change already came (a v2 event replayed, or a polled status that
			// showed it first), or an older event that the status ignored
			return;
		}
		fireSimStatusEvent(new SimStatusEvent(this, simJobStatusEvent.getVCSimulationIdentifier(), newData, newFailure, jobStatus.getJobIndex()));
	} catch (Exception e) {
		lg.error(e.getMessage(), e);
	}
}


/**
 * A status the /api/v2 run-control facade read by polling (run-control design §4.1, step 8a): cached and announced
 * as a status event is, so the windows update the same way.
 */
@Override
public void simulationStatusPolled(VCSimulationIdentifier vcSimulationIdentifier, SimulationStatus simulationStatus,
		boolean newData, boolean newFailure, int jobIndex) {
	try {
		getDocumentManager().setServerSimulationStatus(vcSimulationIdentifier, simulationStatus);
		boolean announce = newFailure && simulationStatus != null
				&& firstAnnouncement(failureKey(vcSimulationIdentifier.getSimulationKey(), failedJobOf(simulationStatus, jobIndex)));
		fireSimStatusEvent(new SimStatusEvent(this, vcSimulationIdentifier, newData, announce, jobIndex));
	} catch (Exception e) {
		lg.error(e.getMessage(), e);
	}
}

/** The failure a job status reports: its job and task, or a refused start (no job, or sched's jobIndex -1). */
static String failureKey(KeyValue simKey, SimulationJobStatus failedJob) {
	if (failedJob == null || failedJob.getJobIndex() < 0) {
		return simKey + "#refused";
	}
	return simKey + "#" + failedJob.getJobIndex() + "#" + failedJob.getTaskID();
}

/** The failed job the status reports: the job announced if it failed, else the first failed job; null if none. */
private static SimulationJobStatus failedJobOf(SimulationStatus status, int jobIndex) {
	SimulationJobStatus firstFailed = null;
	for (int i = 0; status.getJobStatus(i) != null; i++) {
		SimulationJobStatus job = status.getJobStatus(i);
		if (job.getSchedulerStatus().isFailed()) {
			if (job.getJobIndex() == jobIndex) {
				return job;
			}
			if (firstFailed == null) {
				firstFailed = job;
			}
		}
	}
	return firstFailed;
}

/** True the first time a failure is announced (a refused start: the first time within the refusal window). */
private boolean firstAnnouncement(String failureKey) {
	synchronized (announcedFailures) {
		long now = clock.getAsLong();
		Long previous = announcedFailures.get(failureKey);
		if (previous != null && (!failureKey.endsWith("#refused") || now - previous < REFUSAL_WINDOW_MILLIS)) {
			return false;
		}
		announcedFailures.put(failureKey, now);
		return true;
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/4/2004 3:22:42 PM)
 */
public void startExport(OutputContext outputContext,ExportSpecs exportSpecs) throws DataAccessException {
	try {
		getClientServerManager().getExportController().startExport(outputContext,exportSpecs);
	} catch (RemoteProxyException rexc) {
		handleRemoteProxyException(rexc);
		// the export dialog shows it (a refusal to a session that is not signed in, with its Sign in button)
		throw new DataAccessException(rexc.getMessage(), rexc);
		// once more before we fail
//		try {
//			getClientServerManager().getExportController().startExport(outputContext,exportSpecs);
//		} catch (RemoteProxyException rexc2) {
//			handleRemoteProxyException(rexc2);
//			throw new DataAccessException("Start export for '"+exportSpecs.getVCDataIdentifier()+"' failed\n"+rexc2.getMessage());
//		}
	}
}


/**
 * @Override
 */
public SimulationStatus startSimulation(VCSimulationIdentifier vcSimulationIdentifier, int numSimulationScanJobs) throws DataAccessException {
	try {
		SimulationStatus simulationStatus = getClientServerManager().getSimulationController().startSimulation(vcSimulationIdentifier, numSimulationScanJobs);
		return simulationStatus;
	} catch (RemoteProxyException rexc) {
		handleRemoteProxyException(rexc);
		// once more before we fail
		try {
			SimulationStatus simulationStatus = getClientServerManager().getSimulationController().startSimulation(vcSimulationIdentifier, numSimulationScanJobs);
			return simulationStatus;
		} catch (RemoteProxyException rexc2) {
			handleRemoteProxyException(rexc2);
			throw new DataAccessException("Start simulation '"+vcSimulationIdentifier+"' failed\n"+rexc2.getMessage());
		}
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/4/2004 3:22:42 PM)
 */
public SimulationStatus stopSimulation(VCSimulationIdentifier vcSimulationIdentifier) throws DataAccessException {
	try {
		SimulationStatus simulationStatus = getClientServerManager().getSimulationController().stopSimulation(vcSimulationIdentifier);
		return simulationStatus;
	} catch (RemoteProxyException rexc) {
		handleRemoteProxyException(rexc);
		// once more before we fail
		try {
			SimulationStatus simulationStatus = getClientServerManager().getSimulationController().stopSimulation(vcSimulationIdentifier);
			return simulationStatus;
		} catch (RemoteProxyException rexc2) {
			handleRemoteProxyException(rexc2);
			throw new DataAccessException("Stop simulation '"+vcSimulationIdentifier+"' failed\n"+rexc2.getMessage());
		}
	}
}
}
