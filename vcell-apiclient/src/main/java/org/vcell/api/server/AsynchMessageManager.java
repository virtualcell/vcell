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
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

import javax.swing.SwingUtilities;
import javax.swing.event.EventListenerList;

import cbit.vcell.client.server.AsyncMessageManagerInterface;
import cbit.vcell.client.server.SimStatusEvent;
import cbit.vcell.client.server.SimStatusListener;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.messaging.AnnouncementPoll;
import org.vcell.api.messaging.SimulationControllerV2Facade;
import org.vcell.api.messaging.V0EventsOnDemand;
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
 * A signed-in session reads the v2 event log, with no capability check (decision of 2026-12-02); it replaces v1
 * {@code /export/status}, which is no longer read, and carries the job events. v0 {@code /events} keeps running only
 * for what has no v2 writer yet: the heartbeat, data-job events, legacy JMS export events and the old broadcasts
 * ({@link V2EventSession}; docs/api-v2-run-control-design.md §4.1 point 4). A session that is not signed in has no
 * token, so it reads neither v0 {@code /events} nor {@code /users/me}: it polls the current announcement alone
 * ({@link AnnouncementPoll}), and that poll is its heartbeat, its failures counting toward a reconnect as the v0
 * poll's do (docs/api-v2-anonymous-access-design.md §4.2). It polls every {@value #SIGNED_OUT_POLL_SECONDS} s, not
 * every {@value #BASE_POLL_SECONDS} s: a classroom of signed-out desktops shares one address, and its heartbeats must
 * not use up that address's anonymous share (docs/api-v2-anonymous-limits-design.md D20-12, amended 2026-12-04).
 * After a failed poll, after (re)starting, and once signed in, the next poll is {@value #BASE_POLL_SECONDS} s away.
 * <p>
 * <b>While an export is outstanding</b> (decided 2026-12-18, docs/api-v2-exports-postprocessing-design.md §7.4), a
 * signed-in session's next poll after a successful one is {@value #EXPORT_POLL_PROPERTY} ms away (default
 * {@value #DEFAULT_EXPORT_POLL_MILLIS}), not {@value #BASE_POLL_SECONDS} s, so the export's final event is seen sooner.
 * An export is outstanding from its start ({@link org.vcell.api.messaging.ExportsV2Facade#setOnStarted}, which brings a
 * poll further away forward) until its final event, and for at most
 * {@link org.vcell.api.messaging.ExportsV2Facade#FAST_POLL_CEILING} ({@code ExportsV2Facade.wantsFastPoll}). It is the
 * same single poll, only sooner: several exports outstanding do not add polls. A failed poll retries at the usual pace.
 * Only with the events switch on: off, every poll reads v0 {@code /events} (the fallback), which stays at 3 s. On, v0 is
 * read on a poll only while an RPC waits for its events, so v0 is read every second only while such an RPC (an RPC
 * export, a background time series) overlaps a v2 export, for at most the ceiling.
 * <p>
 * <b>The events switch</b> ({@value V0EventsOnDemand#PROPERTY}; docs/api-v2-identity-events-design.md §5.3, EV-1). On:
 * a signed-in session's heartbeat is its v2 event poll (three reads of {@code /users/me/events} in a row with no
 * answer or a {@code 5xx} reconnect; a {@code 4xx}, such as a lost sign-in, is an answer), and v0 {@code /events} is read only while an RPC waits for events only v0 carries
 * ({@link V0EventsOnDemand}); a v0 failure is then logged, at most once a minute, and never counted. Off (the default,
 * the fallback): v0 is read on every poll and is the heartbeat, and a v2 failure is only logged, as before.
 */
public class AsynchMessageManager implements AsyncMessageManagerInterface {
    /** A signed-in session's poll of its events (v0 and v2), and the first poll after polling (re)starts. */
    static final long BASE_POLL_SECONDS = 3;
    /** The next poll after a failed one (three in a row reconnect), signed in or not. */
    static final long ATTEMPT_POLL_SECONDS = 3;
    /** The heartbeat of a session that is not signed in: its announcement poll (D20-12, amended 2026-12-04). */
    static final long SIGNED_OUT_POLL_SECONDS = 60;
    /** The poll interval while an export is outstanding, in milliseconds (default {@value #DEFAULT_EXPORT_POLL_MILLIS}). */
    public static final String EXPORT_POLL_PROPERTY = "vcell.desktop.events.exportPollMillis";
    static final long DEFAULT_EXPORT_POLL_MILLIS = 1000;
    /** The shortest fast interval taken from {@value #EXPORT_POLL_PROPERTY}: a typo must not flood the server. */
    static final long MIN_EXPORT_POLL_MILLIS = 250;
	private static Logger lg = LogManager.getLogger(AsynchMessageManager.class);

	private EventListenerList listenerList = new EventListenerList();
    private ClientServerManager clientServerManager = null;
    private volatile int failureCount = 0;
    private ScheduledExecutorService executorService = null;
    private long counter = 0;
    private long pollTime = BASE_POLL_SECONDS;
	private AtomicBoolean bPoll = new AtomicBoolean(false);
	private ScheduledFuture<?> pollingHandle = null;
	/** The v2 event log's reader, kept across reconnects of the same user. */
	private final V2EventSession v2Events = new V2EventSession();
	/** The session's exports over v2, followed through the v2 events (null: none started over v2). */
	private volatile org.vcell.api.messaging.ExportsV2Facade exportsV2;
	/** The announcement poll of a session that is not signed in: its heartbeat. */
	private final AnnouncementPoll announcements = new AnnouncementPoll();
	/** The events switch ({@value V0EventsOnDemand#PROPERTY}), read on every poll. */
	private final BooleanSupplier eventsV2Only;
	/** The poll interval while an export is outstanding (ms), read each time a poll is scheduled. */
	private final java.util.function.LongSupplier exportPollMillis;
	/** When a failed on-demand v0 read was last logged (monotonic ms); at most one warning a minute. */
	private long lastV0FailureLogMillis = Long.MIN_VALUE;
	/**
	 * for {@link #schedule(long, boolean)} and {@link #exportStarted()}
	 */
	private final ReentrantLock scheduleLock = new ReentrantLock();

/**
 * Insert the method's description here.
 * Creation date: (6/9/2004 4:55:22 PM)
 */
public AsynchMessageManager(ClientServerManager csm) {
	this.clientServerManager = csm;
	this.eventsV2Only = V0EventsOnDemand::v2OnlyFromProperty;
	this.exportPollMillis = AsynchMessageManager::exportPollMillisFromProperty;
}

/** Tests: polls are scheduled on this executor; the events switch off. */
AsynchMessageManager(ClientServerManager csm, ScheduledExecutorService executorService) {
	this(csm, executorService, () -> false);
}

/** Tests: polls are scheduled on this executor, with this events switch (tests must not set a JVM-wide property). */
AsynchMessageManager(ClientServerManager csm, ScheduledExecutorService executorService, BooleanSupplier eventsV2Only) {
	this(csm, executorService, eventsV2Only, () -> DEFAULT_EXPORT_POLL_MILLIS);
}

/** Tests: also the fast interval (ms), without a JVM-wide property. */
AsynchMessageManager(ClientServerManager csm, ScheduledExecutorService executorService, BooleanSupplier eventsV2Only,
		java.util.function.LongSupplier exportPollMillis) {
	this.clientServerManager = csm;
	this.executorService = executorService;
	this.eventsV2Only = eventsV2Only;
	this.exportPollMillis = exportPollMillis;
}

/**
 * {@value #EXPORT_POLL_PROPERTY}: default {@value #DEFAULT_EXPORT_POLL_MILLIS} ms; a value that is not a number or is
 * not positive is the default, and one below {@value #MIN_EXPORT_POLL_MILLIS} ms is raised to it.
 */
static long exportPollMillisFromProperty() {
	return exportPollMillisOf(System.getProperty(EXPORT_POLL_PROPERTY));
}

static long exportPollMillisOf(String value) {
	if (value == null || value.isBlank()) {
		return DEFAULT_EXPORT_POLL_MILLIS;
	}
	try {
		long millis = Long.parseLong(value.trim());
		return millis <= 0 ? DEFAULT_EXPORT_POLL_MILLIS : Math.max(millis, MIN_EXPORT_POLL_MILLIS);
	} catch (NumberFormatException e) {
		return DEFAULT_EXPORT_POLL_MILLIS;
	}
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
		// soon, whatever the last session polled at: a sign-in must not wait out a signed-out session's 60 s
		pollTime = BASE_POLL_SECONDS;
		schedule(TimeUnit.SECONDS.toMillis(pollTime), false);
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
	schedule(0, false);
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
	boolean exportPace = false;   // a signed-in poll that read its v2 events: may be fast while an export is outstanding
	boolean resyncFirst = false;
	Exception heartbeatFailure = null;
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
	    		pollTime = ATTEMPT_POLL_SECONDS;   // checking on the reconnect: not at a signed-out heartbeat's pace
	    		clientServerManager.attemptReconnect( );
	    		return;
	    	}
		    pollTime = BASE_POLL_SECONDS;
			SimulationControllerV2Facade v2Session;
			if (!clientServerManager.isSignedIn()) {
				// not signed in: no token, so no v0 /events and no /users/me events (nor exports); the announcement
				// alone, and a failure to read it is a failed heartbeat (thrown, counted below)
				v2Events.reset();
				SimulationControllerV2Facade source = v2EventSource();
				if (source == null) {
					throw new IllegalStateException("no connection to read the announcement through");
				}
				MessageEvent announcement = announcements.poll(source.v2Client());
				queuedEvents = announcement == null ? null : new MessageEvent[] { announcement };
				pollTime = SIGNED_OUT_POLL_SECONDS;   // read: the next heartbeat in a minute (a failure retries sooner)
			} else if ((v2Session = v2EventSource()) != null) {
				announcements.reset();
				boolean v2Only = eventsV2Only.getAsBoolean();
				// switch on: v0 is a side channel, read only while an RPC waits for its events (no request otherwise),
				// and its failures are not the heartbeat's; off: v0 every poll, the heartbeat (a failure throws)
				queuedEvents = v2Only ? v0SideChannel() : clientServerManager.getMessageEvents();
				// v2 events, whatever the server's capabilities say; v0's are kept only for what v2 does not carry
				// (data-job, legacy export and broadcast events), merged without repeats (V2EventSession)
				V2EventSession.Result v2 = v2Events.poll(v2Session, clientServerManager.getUser());
				queuedEvents = v2Events.merge(queuedEvents, withExports(v2));
				resyncFirst = v2.resync();
				// only with the events switch on: off, v0 /events is read on every poll (the fallback's heartbeat), and the
				// legacy api must not be read every second
				exportPace = v2Only && v2.failure() == null;
				if (v2Only) {
					// the heartbeat; the events read before it are still delivered
					heartbeatFailure = isServerUnreachable(v2.failure()) ? v2.failure() : null;
				}
				if (v2.more()) {
					nextPollSeconds = 0;   // hasMore: ask again at once
				}
			} else if (eventsV2Only.getAsBoolean()) {
				// no v2 feed this poll (no connection's controller): the connection check could not run, a failed
				// heartbeat; v0 still only for an outstanding RPC
				queuedEvents = v0SideChannel();
				heartbeatFailure = new IllegalStateException("no connection to read v2 events through");
			} else {
				queuedEvents = clientServerManager.getMessageEvents();
			}
		}
    	if (report) {
		    end = System.currentTimeMillis();
    	}
	    if (heartbeatFailure == null) {
	    	failureCount = 0; //this is skipped if the connection has failed
	    }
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
	    if (heartbeatFailure != null) {
	    	nextPollSeconds = -1;
	    	throw heartbeatFailure;   // counted below, after this poll's events were delivered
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
	    exportPace = false;   // a failed poll retries at the usual pace (three in a row reconnect)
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
    		schedule(TimeUnit.SECONDS.toMillis(nextPollSeconds >= 0 ? nextPollSeconds : pollTime), exportPace);
    	}
    }
}

/**
 * Whether a failed v2 event read means the server is not there (the heartbeat fails): no answer (a transport failure,
 * HTTP code 0) or a server error ({@code 5xx}, which is also what the ingress answers when the pod is down). A {@code 4xx}
 * is an answer: a lost sign-in ({@code 401}) is the sign-in watch's to handle, not a reason to reconnect.
 */
static boolean isServerUnreachable(Exception failure) {
	if (failure == null) {
		return false;
	}
	if (failure instanceof org.vcell.restclient.ApiException apiException) {
		return apiException.getCode() == 0 || apiException.getCode() >= 500;
	}
	return true;
}

/**
 * v0 {@code /events} as a side channel (the events switch on): the events an RPC waits for, if any is outstanding (else
 * no request is made, {@link V0EventsOnDemand}); a failure is logged at most once a minute and gives no events, never a
 * failed heartbeat.
 */
private MessageEvent[] v0SideChannel() {
	try {
		return clientServerManager.getMessageEvents();
	} catch (Exception e) {
		long now = System.nanoTime() / 1_000_000;
		if (lastV0FailureLogMillis == Long.MIN_VALUE || now - lastV0FailureLogMillis >= 60_000) {
			lastV0FailureLogMillis = now;
			lg.warn("events: reading v0 /events for an outstanding RPC failed; not counted against the connection", e);
		}
		return null;
	}
}

/**
 * The session's exports over v2 ({@code ClientServerManager}, once its data set controller exists). A new data set
 * controller (a reconnect) takes over the exports the previous one was following.
 */
public void setExportsV2(org.vcell.api.messaging.ExportsV2Facade exportsV2) {
	org.vcell.api.messaging.ExportsV2Facade previous = this.exportsV2;
	if (exportsV2 != null && previous != null && previous != exportsV2) {
		exportsV2.adopt(previous);
	}
	if (previous != null && previous != exportsV2) {
		previous.setOnStarted(null);
	}
	if (exportsV2 != null) {
		exportsV2.setOnStarted(this::exportStarted);
	}
	this.exportsV2 = exportsV2;
}

/** The session's exports over v2, for the download of their files; null before any data set controller. */
public org.vcell.api.messaging.ExportsV2Facade getExportsV2() {
	return exportsV2;
}

/**
 * A poll's v2 events with those of this session's v2 exports that X2 found finished with no event (exports design
 * §6); the exports' events get the labels they were sent with.
 */
private java.util.List<MessageEvent> withExports(V2EventSession.Result v2) {
	org.vcell.api.messaging.ExportsV2Facade exports = exportsV2;
	if (exports == null || v2.failure() != null) {
		// the feed failed: the server is likely unreachable, so no X2 reads under this poll's lock; the next poll tries
		return v2.events();
	}
	java.util.List<MessageEvent> found = exports.polled(v2.events(), v2.resync(), clientServerManager.getUser());
	if (found.isEmpty()) {
		return v2.events();
	}
	java.util.List<MessageEvent> all = new java.util.ArrayList<>(v2.events());
	all.addAll(found);
	return all;
}

/**
 * The run-control facade whose v2 calls this session's events are read through; null without one (no connection
 * now: the next poll reconnects first).
 */
private SimulationControllerV2Facade v2EventSource() {
	try {
		return V2EventSession.sourceOf(clientServerManager.getSimulationController());
	} catch (RuntimeException e) {
		lg.warn("events: no simulation controller ({}); no v2 events in this poll", e.getMessage());
		return null;
	}
}

/**
 * Schedules the next poll, replacing the one scheduled, if any. With {@code exportPace}, while an export is outstanding
 * ({@code ExportsV2Facade.wantsFastPoll}) the delay is at most the fast interval. Decided under the schedule lock, so
 * an export that starts while a poll runs is seen either here or by {@link #exportStarted}.
 */
private void schedule(long delayMillis, boolean exportPace) {
	scheduleLock.lock();
	try {
		long delay = delayMillis;
		if (exportPace && outstandingExport()) {
			delay = Math.min(delay, exportPollMillis.getAsLong());
		}
		if (pollingHandle != null && !pollingHandle.isDone()) {
			pollingHandle.cancel(true);
		}
		pollingHandle =  executorService.schedule(this::poll, delay, TimeUnit.MILLISECONDS);
	}
	finally {
		scheduleLock.unlock();
	}
}

/** Whether some v2 export of this session keeps the poll fast. */
private boolean outstandingExport() {
	org.vcell.api.messaging.ExportsV2Facade exports = exportsV2;
	return exports != null && exports.wantsFastPoll();
}

/**
 * An export started over v2: a poll scheduled further away than the fast interval is brought forward to it. A poll
 * that is running now is left alone (its own scheduling sees the export); so are a stopped poll and a failed poll's
 * retry, and so is every poll with the events switch off. (No sign-in check: an
 * export starts only signed in, and the client server manager's lock must not be taken on the exporting thread.)
 */
void exportStarted() {
	if (!bPoll.get() || failureCount > 0 || !eventsV2Only.getAsBoolean()) {
		return;   // stopped, a failure's retry (kept at its usual pace), or the events switch off (no fast pace)
	}
	scheduleLock.lock();
	try {
		long fast = exportPollMillis.getAsLong();
		if (pollingHandle != null && !pollingHandle.isDone() && pollingHandle.getDelay(TimeUnit.MILLISECONDS) > fast) {
			schedule(fast, false);   // the lock is reentrant
		}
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
