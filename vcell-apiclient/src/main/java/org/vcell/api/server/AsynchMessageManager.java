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
import org.vcell.util.document.User;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

import javax.swing.SwingUtilities;
import javax.swing.event.EventListenerList;

import cbit.vcell.client.server.AsyncMessageManagerInterface;
import cbit.vcell.client.server.SimStatusEvent;
import cbit.vcell.client.server.SimStatusListener;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.client.ExceptionHandler;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.utils.DtoModelTransforms;
import org.vcell.util.DataAccessException;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.DataJobListener;
import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.ExportListener;
import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.PerformanceData;
import cbit.rmi.event.PerformanceDataEntry;
import cbit.rmi.event.PerformanceMonitorEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.rmi.event.SimulationJobStatusListener;
import cbit.rmi.event.VCellMessageEvent;
import cbit.rmi.event.VCellMessageEventListener;
import cbit.vcell.resource.VCellExecutorService;
import cbit.vcell.server.VCellConnection;
import edu.uchc.connjur.wb.ExecutionTrace;

/**
 * {@link AsynchMessageManager} polls from {@link VCellConnection} to get remote messages. Remote Messages include the following:
 * {@link SimulationJobStatusEvent} : simulation running event.
 * {@link ExportEvent} : export data event.
 * {@link DataJobEvent} : spatial plot, kymograph, etc
 * {@link VCellMessageEvent} : broadcase messages.
 * {@link AsynchMessageManager} also listens to {@link ClientJobManager} if user stops the simulation, then it will notify TopLevelWindowManager
 * to update the status.
 * <p>
 * When the session's run control is on /api/v2 (the server lists {@code simulations.runs}), the v2 event log replaces
 * v1 {@code /export/status}, and its events are merged with v0 {@code /events}, which keeps running for the heartbeat,
 * the events v2 does not carry, and as a second source of job events and broadcasts ({@link V2EventSession};
 * docs/api-v2-run-control-design.md §4.1 point 4).
 */
public class AsynchMessageManager implements AsyncMessageManagerInterface {
    private static final long BASE_POLL_SECONDS = 3;
    private static final long ATTEMPT_POLL_SECONDS = 3;
	private static Logger lg = LogManager.getLogger(AsynchMessageManager.class);

	private EventListenerList listenerList = new EventListenerList();
    private ClientServerManager clientServerManager = null;
    private int failureCount = 0;
    private ScheduledExecutorService executorService = null;
    private long counter = 0;
    private long pollTime = BASE_POLL_SECONDS;
	private AtomicBoolean bPoll = new AtomicBoolean(false);
	private ScheduledFuture<?> pollingHandle = null;
	private long lastPollEpochSecond = Instant.now().getEpochSecond();
	/** The v2 event log's reader, kept across reconnects of the same user. */
	private final V2EventSession v2Events = new V2EventSession();
	/**
	 * for {@link #schedule(long)} method
	 */
	private final ReentrantLock scheduleLock = new ReentrantLock();

/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 4:55:22 PM)
 */
public AsynchMessageManager(ClientServerManager csm) {
	this.clientServerManager = csm;
}

/** Tests: the time (epoch seconds) the next v1 export-status poll asks from. */
long v1ExportStatusSince() {
	return lastPollEpochSecond;
}

/** Tests: polls are scheduled on this executor. */
AsynchMessageManager(ClientServerManager csm, ScheduledExecutorService executorService) {
	this.clientServerManager = csm;
	this.executorService = executorService;
}
/**
 * start polling for connection. Should be called after connect
 * no-op if already called
 */
public synchronized void startPolling() {
	if (!bPoll.get() && !clientServerManager.isLocalConnection()) {
		bPoll.set(true);
		if (executorService == null) {
			executorService = VCellExecutorService.get();
			DataAccessException.addListener(this);
		}
		schedule(pollTime);
	}
}

public void stopPolling() {
//	lg.trace("stopping polling");
	bPoll.set(false);
}

@Override
public void created(DataAccessException dae) {
//	if (lg.isTraceEnabled()) {
//		lg.trace("scheduling now due to " + dae.getMessage());
//	}
	schedule(0);
}
void poll( )  {
	if (!bPoll.get()) {
		if (lg.isDebugEnabled()){
			lg.debug("polling stopped");
		}
		return;
	}
	
	if (lg.isDebugEnabled()){
		lg.debug("polling");
	}
	boolean report = counter%50 == 0;
	long begin = 0;
	long end = 0;
	long nextPollSeconds = -1;
	boolean resyncFirst = false;
	 //
    // ask remote message listener (really should be "message producer") for any queued events.
    //
    try {
    	MessageEvent[] queuedEvents = null;
    	if (report) {
	    	// time the call
		    begin = System.currentTimeMillis();
    	}
	    synchronized (this) {
	    	if (!bPoll.get()) return; // stopped since this poll began
	    	if (!clientServerManager.isStatusConnected()) {
	    		clientServerManager.attemptReconnect( );
	    		return;
	    	}
		    pollTime = BASE_POLL_SECONDS;
	    	queuedEvents = clientServerManager.getMessageEvents();
			SimulationControllerV2Facade v2Session;
			// exports are for users logged in: a guest isn't, so asking would fail (401) every poll, and every third
			// failure drops the connection to reconnect
			if (User.isGuest(clientServerManager.getClientServerInfo().getUsername())) {
				v2Events.reset();
				lastPollEpochSecond = Instant.now().getEpochSecond();
			} else if ((v2Session = v2EventSource()) != null) {
				// v2 events replace v1's export status; v0's events still apply, merged without repeats (V2EventSession)
				V2EventSession.Result v2 = v2Events.poll(v2Session, clientServerManager.getUser());
				queuedEvents = v2Events.merge(queuedEvents, v2.events());
				resyncFirst = v2.resync();
				if (v2.more()) {
					nextPollSeconds = 0;   // hasMore: ask again at once
				}
				// should the session go back to RPC, v1 export status starts before the events v2 has not delivered yet
				// (its settle window); a completion read twice is dropped (V2EventSession.rpcSessionEvents)
				lastPollEpochSecond = Instant.now().getEpochSecond() - V2EventSession.V1_EXPORT_STATUS_OVERLAP_SECONDS;
			} else try{
				v2Events.reset();   // not a v2 session (now): a later v2 session starts at the head
				List<org.vcell.restclient.model.ExportEvent> setOfExports = clientServerManager.getVCellApiClient().getExportApi().exportStatus(lastPollEpochSecond);
				List<ExportEvent> exportEvents = setOfExports.stream().map(DtoModelTransforms::dtoToExportEvent).toList();
				queuedEvents = v2Events.rpcSessionEvents(Stream.concat(exportEvents.stream(), Stream.of(queuedEvents)).toArray(MessageEvent[]::new));
				lastPollEpochSecond = Instant.now().getEpochSecond();
			} catch (ApiException ex){
				throw ExceptionHandler.getProperException(ex);
			}
		}
    	if (report) {
		    end = System.currentTimeMillis();
    	}
	    failureCount = 0; //this is skipped if the connection has failed:w
	    if (resyncFirst && clientServerManager.getJobManager() instanceof ClientJobManager clientJobManager) {
	    	// the v2 event cursor expired: read the followed statuses again before the events after the new cursor
	    	clientJobManager.resyncSimulationStatuses();
	    }
	    // deal with events, if any
	    if (queuedEvents != null) {
		    for (MessageEvent messageEvent : queuedEvents){
		    	onMessageEvent(messageEvent);
		    }
	    }
	    // report polling call performance
	    if (report) {
		    double duration = ((double)(end - begin)) / 1000;
	    	PerformanceMonitorEvent performanceMonitorEvent = new PerformanceMonitorEvent(
			    this, null, new PerformanceData(
				    "AsynchMessageManager.poll()",
				    MessageEvent.POLLING_STAT,
				    new PerformanceDataEntry[] {new PerformanceDataEntry("remote call duration", Double.toString(duration))}
			    )
			);
	    }
    } catch (Exception exc) {
	    lg.warn("Polling the server failed ({} in a row)", failureCount + 1, exc);
	    pollTime = ATTEMPT_POLL_SECONDS;
	    failureCount ++;
	    // unless polling was stopped meanwhile (a logout, say), which wants no reconnecting
	    if (failureCount % 3 == 0 && bPoll.getAndSet(false)) {
	    	clientServerManager.setDisconnected();
	    }
    }
    finally {
    	if (lg.isDebugEnabled()) {
    		lg.debug(ExecutionTrace.justClassName(this) + " poll time " + pollTime + " seconds");
    	}
    	if (bPoll.get()){
    		schedule(nextPollSeconds >= 0 ? nextPollSeconds : pollTime);
    	}
    }
}

/**
 * The run-control facade when this session reads v2 events (its run control is on /api/v2), else null. The first call
 * makes the facade's capability check (once per connection).
 */
private SimulationControllerV2Facade v2EventSource() {
	try {
		return V2EventSession.sourceOf(clientServerManager.getSimulationController());
	} catch (RuntimeException e) {
		lg.warn("events: no simulation controller ({}); reading v0 events", e.getMessage());
		return null;
	}
}

/**
 * schedule poll, replacing previously scheduled instance, if any
 * @param delay
 */
private void schedule(long delay) {
	scheduleLock.lock();
	try {
		if (pollingHandle != null && !pollingHandle.isDone()) {
			pollingHandle.cancel(true);
		}
		pollingHandle =  executorService.schedule(this::poll, delay,TimeUnit.SECONDS);
	}
	finally {
		scheduleLock.unlock();
	}
}


private void onMessageEvent(MessageEvent event) {
	if (event instanceof SimulationJobStatusEvent) {
		fireSimulationJobStatusEvent((SimulationJobStatusEvent)event);
	} else if (event instanceof ExportEvent) {
		fireExportEvent((ExportEvent)event);
	} else if (event instanceof DataJobEvent) {
		fireDataJobEvent((DataJobEvent)event);
	} else if (event instanceof VCellMessageEvent) {
		fireVCellMessageEvent((VCellMessageEvent)event);
	} else {
		System.err.println("AsynchMessageManager.onMessageEvent() : unknown message event " + event);
	}
}

/**
 * Insert the method's description here.
 * Creation date: (3/29/2001 5:18:16 PM)
 * @param listener ExportListener
 */
public synchronized void addDataJobListener(DataJobListener listener) {
	listenerList.add(DataJobListener.class, listener);
}


/**
 * Insert the method's description here.
 * Creation date: (3/29/2001 5:18:16 PM)
 * @param listener ExportListener
 */
public synchronized void addExportListener(ExportListener listener) {
	listenerList.add(ExportListener.class, listener);
}


/**
 * addSimulationStatusEventListener method comment.
 */
public synchronized void addSimStatusListener(SimStatusListener listener) {
	listenerList.add(SimStatusListener.class, listener);
}


/**
 * addSimulationStatusEventListener method comment.
 */
public synchronized void addSimulationJobStatusListener(SimulationJobStatusListener listener) {
	listenerList.add(SimulationJobStatusListener.class, listener);
}


/**
 * Insert the method's description here.
 * Creation date: (6/19/2006 12:51:56 PM)
 * @param listener cbit.vcell.desktop.controls.ExportListener
 */
public void addVCellMessageEventListener(VCellMessageEventListener listener) {
	listenerList.add(VCellMessageEventListener.class, listener);
}

/**
 * Insert the method's description here.
 * Creation date: (11/17/2000 11:43:22 AM)
 * @param event cbit.rmi.event.ExportEvent
 */
protected void fireDataJobEvent(DataJobEvent event) {
	// Guaranteed to return a non-null array
	Object[] listeners = listenerList.getListenerList();
	// Reset the source to allow proper wiring
	event.setSource(this);
	// Process the listeners last to first, notifying
	// those that are interested in this event
	for (int i = listeners.length-2; i>=0; i-=2) {
	    if (listeners[i]==DataJobListener.class) {
		    fireDataJobEvent(event, (DataJobListener)listeners[i+1]);
	    }
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 3:49:15 PM)
 */
private void fireDataJobEvent(final DataJobEvent event, final DataJobListener listener) {
	SwingUtilities.invokeLater(new Runnable() {
	    public void run() {
		    listener.dataJobMessage(event);
	    }
	});
}


/**
 * Insert the method's description here.
 * Creation date: (11/17/2000 11:43:22 AM)
 * @param event cbit.rmi.event.ExportEvent
 */
protected void fireExportEvent(ExportEvent event) {
	// Guaranteed to return a non-null array
	Object[] listeners = listenerList.getListenerList();
	// Reset the source to allow proper wiring
	event.setSource(this);
	// Process the listeners last to first, notifying
	// those that are interested in this event
	for (int i = listeners.length-2; i>=0; i-=2) {
	    if (listeners[i]==ExportListener.class) {
		    fireExportEvent(event, (ExportListener)listeners[i+1]);
	    }
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 3:49:15 PM)
 */
private void fireExportEvent(final ExportEvent event, final ExportListener listener) {
	SwingUtilities.invokeLater(new Runnable() {
	    public void run() {
		    listener.exportMessage(event);
	    }
	});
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
private void fireSimStatusEvent(final SimStatusEvent event, final SimStatusListener listener) {
	listener.simStatusChanged(event);
}


/**
 * Insert the method's description here.
 * Creation date: (11/17/2000 11:43:22 AM)
 * @param event cbit.rmi.event.JobCompletedEvent
 */
protected void fireSimulationJobStatusEvent(SimulationJobStatusEvent event) {
	// Guaranteed to return a non-null array
	Object[] listeners = listenerList.getListenerList();
	// Reset the source to allow proper wiring
	event.setSource(this);
	// Process the listeners last to first, notifying
	// those that are interested in this event
	for (int i = listeners.length-2; i>=0; i-=2) {
	    if (listeners[i]==SimulationJobStatusListener.class) {
		    fireSimulationJobStatusEvent(event, (SimulationJobStatusListener)listeners[i+1]);
	    }
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 3:49:15 PM)
 */
private void fireSimulationJobStatusEvent(final SimulationJobStatusEvent event, final SimulationJobStatusListener listener) {
    listener.simulationJobStatusChanged(event);
}


/**
 * Insert the method's description here.
 * Creation date: (11/17/2000 11:43:22 AM)
 * @param event cbit.rmi.event.ExportEvent
 */
protected void fireVCellMessageEvent(VCellMessageEvent event) {
	// Guaranteed to return a non-null array
	Object[] listeners = listenerList.getListenerList();
	// Reset the source to allow proper wiring
	event.setSource(this);
	// Process the listeners last to first, notifying
	// those that are interested in this event
	for (int i = listeners.length-2; i>=0; i-=2) {
	    if (listeners[i]==VCellMessageEventListener.class) {
		    fireVCellMessageEvent(event, (VCellMessageEventListener)listeners[i+1]);
	    }
	}
}


/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 3:49:15 PM)
 */
private void fireVCellMessageEvent(final VCellMessageEvent event, final VCellMessageEventListener listener) {
	SwingUtilities.invokeLater(new Runnable() {
	    public void run() {
		    listener.onVCellMessageEvent(event);
	    }
	});
}

/**
 * Insert the method's description here.
 * Creation date: (3/29/2001 5:18:16 PM)
 * @param listener ExportListener
 */
public synchronized void removeDataJobListener(DataJobListener listener) {
	listenerList.remove(DataJobListener.class, listener);
}


/**
 * Insert the method's description here.
 * Creation date: (3/29/2001 5:18:16 PM)
 * @param listener ExportListener
 */
public synchronized void removeExportListener(ExportListener listener) {
	listenerList.remove(ExportListener.class, listener);
}


/**
 * removeSimulationStatusEventListener method comment.
 */
public synchronized void removeSimStatusListener(SimStatusListener listener) {
	listenerList.remove(SimStatusListener.class, listener);
}


/**
 * removeSimulationStatusEventListener method comment.
 */
public synchronized void removeSimulationJobStatusListener(SimulationJobStatusListener listener) {
	listenerList.remove(SimulationJobStatusListener.class, listener);
}


/**
 * Insert the method's description here.
 * Creation date: (6/19/2006 12:54:05 PM)
 * @param listener cbit.vcell.desktop.controls.ExportListener
 */
public void removeVCellMessageEventListener(VCellMessageEventListener listener) {
	listenerList.remove(VCellMessageEventListener.class, listener);
}

/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 2:27:28 PM)
 * @param newJobStatus cbit.vcell.messaging.db.SimulationJobStatus
 * @param progress java.lang.Double
 * @param timePoint java.lang.Double
 */
public void simStatusChanged(SimStatusEvent simStatusEvent) {
	// refire for swing
	fireSimStatusEvent(simStatusEvent);
}

}
