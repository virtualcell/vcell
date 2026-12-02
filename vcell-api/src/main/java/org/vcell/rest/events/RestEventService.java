package org.vcell.rest.events;

import cbit.rmi.event.*;
import cbit.vcell.message.VCMessagingService;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.types.events.*;
import org.vcell.rest.server.ClientTopicMessageCollector;
import org.vcell.util.Compare;
import org.vcell.util.document.User;
import org.vcell.api.types.utils.DTOModelTransformerV0;

import java.util.ArrayList;

public class RestEventService {
	private final static Logger lg = LogManager.getLogger(RestEventService.class);
	
	/**
	 * Serializes events, tolerating non-finite doubles.
	 *
	 * <p>JSON has no representation for Infinity or NaN, so a stock {@link Gson}
	 * throws {@code IllegalArgumentException} on one. That used to be caught, logged
	 * and the event dropped - but the message was then redelivered, failed again, and
	 * kept failing: a single export whose {@code progress} came out Infinity produced
	 * roughly 4,900 error lines a minute on production, and because the consumer loop
	 * creates a JMS connection and temporary queue per message, each redelivery cost
	 * one of each.
	 *
	 * <p>A non-finite value is written as {@code null} instead - a last-resort net so
	 * serialization can never throw. Clients tolerate a missing value here: the Python
	 * client declares {@code Optional[float] = None}, the TypeScript client
	 * {@code progress?: number}, and the desktop client null-checks sim-job progress
	 * ({@code SimulationListPanel}).
	 *
	 * <p><b>Export progress is the exception</b> and is clamped before it reaches this
	 * net - see {@link #withFiniteProgress}. The desktop client dereferences it without
	 * a null check for EXPORT_PROGRESS events, so emitting null there would swap a
	 * server-side serialization failure for a client-side NPE.
	 *
	 * <p>Neither excuses producing a non-finite progress - the WARN below names the
	 * value so the upstream division stays findable.
	 */
	private final static Gson gson = new GsonBuilder()
			.registerTypeAdapter(Double.class, nonFiniteAsNull())
			.registerTypeAdapter(double.class, nonFiniteAsNull())
			.create();

	private static JsonSerializer<Double> nonFiniteAsNull() {
		return (src, typeOfSrc, context) -> {
			if (src == null || src.isInfinite() || src.isNaN()) {
				if (src != null) {
					lg.warn("non-finite value {} in an outgoing event; sending null instead", src);
				}
				return JsonNull.INSTANCE;
			}
			return new JsonPrimitive(src);
		};
	}

	/**
	 * A copy whose {@code progress} is guaranteed finite, or the original if it already
	 * was (or is null, which is normal for EXPORT_START / EXPORT_ASSEMBLING).
	 *
	 * <p>Clamped into [0,1] rather than nulled because the desktop client does
	 * {@code event.getProgress().doubleValue() * 100} inside {@code case EXPORT_PROGRESS}
	 * ({@code ExportMonitorTableModel}) and compares two progress values by auto-unboxing
	 * in {@code ExportEvent.isSupercededBy} - a null in either place is an NPE. A wrong
	 * but finite progress bar is a far better failure than a crashed client.
	 */
	private static ExportEventRepresentation withFiniteProgress(ExportEventRepresentation rep) {
		if (rep.progress == null || !(rep.progress.isInfinite() || rep.progress.isNaN())) {
			return rep;
		}
		double clamped = rep.progress.isNaN() ? 0.0 : (rep.progress > 0 ? 1.0 : 0.0);
		lg.warn("export job {} reported non-finite progress {}; clamping to {}",
				rep.jobid, rep.progress, clamped);
		return new ExportEventRepresentation(rep.eventType, clamped, rep.format, rep.location,
				rep.username, rep.userkey, rep.jobid, rep.dataIdString, rep.dataKey,
				rep.exportTimeSpecs, rep.exportVariableSpecs, rep.exportHumanReadableDataSpec);
	}

	/**
	 * The most job, export and data events kept, across all users. Desktops poll {@code /events} about every 3 s with
	 * the newest timestamp they have seen, so the cap only has to outlast the gap between two polls (longer for a
	 * desktop that is reconnecting). At 300 events a second, a burst far above normal, 20,000 events still
	 * cover more than a minute. At roughly 1 to 2 KB of JSON each they take a few tens of MB at most. The broadcast is
	 * not counted.
	 */
	final static int MAX_EVENTS = 20_000;
	/**
	 * How long an event is kept: 24 hours, the retention of the v2 event log ({@code vcell.eventlog.cleanup.retention}
	 * in vcell-rest). No client polls further back than its own last poll, except a desktop's first poll, which is from 0
	 * and so used to get every event since the pod started. The broadcast does not age out.
	 */
	final static long MAX_EVENT_AGE_MS = 24L * 60 * 60 * 1000;
	/** Shared by every RestEventService: the pod has one. */
	final static EventStore events = new EventStore(MAX_EVENTS, MAX_EVENT_AGE_MS, System::currentTimeMillis);
	ClientTopicMessageCollector clientTopicMessageCollector = null;
	VCMessagingService vcMessagingService = null;

	public RestEventService(VCMessagingService vcMessagingService) {
		this.vcMessagingService = vcMessagingService;
		if (this.vcMessagingService!=null){
			clientTopicMessageCollector = new ClientTopicMessageCollector(vcMessagingService);
			clientTopicMessageCollector.init();
			clientTopicMessageCollector.addMessageListener((e) -> newEventMessage(e));
		}
	}
		
	/** Queues an event. A {@code Broadcast} event replaces the current broadcast instead of being queued. */
	public void insert(String userid, EventWrapper.EventType eventType, String eventJSON) {
		events.add(userid, eventType, eventJSON);
	}
	
	private void newEventMessage(MessageEvent event) {
		if (lg.isTraceEnabled()) lg.trace("newEventMessage("+event.getClass().getSimpleName()+": "+event);
		if (event instanceof ExportEvent) {
			ExportEvent exportEvent = (ExportEvent) event;
			try {
				ExportEventRepresentation exportEventRep = DTOModelTransformerV0.exportEventToJsonRep(exportEvent);
				ExportEvent event2 = DTOModelTransformerV0.exportEventFromJsonRep(this, exportEventRep);
				if (!Compare.isEqual(event2.getFormat(),exportEvent.getFormat())) {
					throw new RuntimeException("Export event round-trip failed");
				}
				if (!Compare.isEqual(event2.getJobID(),exportEvent.getJobID())) {
					throw new RuntimeException("Export event round-trip failed");
				}
				exportEventRep = withFiniteProgress(exportEventRep);
				String eventJSON = gson.toJson(exportEventRep);
				insert(exportEventRep.username, EventWrapper.EventType.ExportEvent,eventJSON);
			}catch (Exception e) {
				lg.error(e.getMessage(), e);
			}
		}else if (event instanceof SimulationJobStatusEvent) {
			SimulationJobStatusEvent simJobEvent = (SimulationJobStatusEvent)event;
			try {
				// convert the SimulationJobStatusEvent into a SimulationJobStatusEventRepresentation
				SimulationJobStatusEventRepresentation simJobEventRep = DTOModelTransformerV0.simulationJobStatusEventToJsonRep(simJobEvent);
				SimulationJobStatusEvent event2 = DTOModelTransformerV0.simulationJobStatusEventFromJsonRep(this, simJobEventRep);
				if (!Compare.isEqual(event2.getJobStatus(),simJobEvent.getJobStatus())) {
					throw new RuntimeException("SimulationJobStatus event round-trip failed");
				}
				if (!Compare.isEqual(event2.getProgress(),simJobEvent.getProgress())) {
					throw new RuntimeException("SimulationJobStatus <PROGRESS> event round-trip failed");
				}
				if (!Compare.isEqual(event2.getEstimatedTime(),simJobEvent.getEstimatedTime())) {
					throw new RuntimeException("SimulationJobStatus <ESTIMATED TIME> event round-trip failed");
				}

				// see example at the bottom of this file for what the JSON looks like
				String eventJSON = gson.toJson(simJobEventRep);
				insert(simJobEventRep.username, EventWrapper.EventType.SimJob,eventJSON);	// queue it for the user
			}catch (Exception e) {
				lg.error(e.getMessage(), e);
			}
		}else if (event instanceof VCellMessageEvent) {
			VCellMessageEvent vcellMessageEvent = (VCellMessageEvent)event;
			if(vcellMessageEvent.getEventTypeID() == VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST) {
				BroadcastEventRepresentation broadcastEventRepresentation = new BroadcastEventRepresentation(vcellMessageEvent.getMessageData().getData().toString());
				// 'clear' removes the current broadcast message
				if(broadcastEventRepresentation.message.trim().equalsIgnoreCase("clear")) {
					events.clearBroadcast();
					return;
				}
				//Add new broadcast message, replacing the current one
				String eventJSON = gson.toJson(broadcastEventRepresentation);
				insert(null, EventWrapper.EventType.Broadcast,eventJSON);
			}else {
				lg.error("event of type VCellMessageEvent:"+vcellMessageEvent.getEventTypeID()+" not supported");
			}
		}else if (event instanceof WorkerEvent) {
			lg.error("event of type WorkerEvent not supported");
			WorkerEvent workerEvent = (WorkerEvent)event;
		}else if (event instanceof PerformanceMonitorEvent) {
			lg.error("event of type PerformanceMonitorEvent not supported");
			PerformanceMonitorEvent performanceMonitorEvent = (PerformanceMonitorEvent)event;
		}else if (event instanceof DataJobEvent) {
			DataJobEvent dataJobEvent = (DataJobEvent)event;
			try {
				DataJobEventRepresentation dataJobEventRep = DTOModelTransformerV0.dataJobRepToJsonRep(dataJobEvent);
				DataJobEvent event2 = DTOModelTransformerV0.dataJobEventFromJsonRep(this, dataJobEventRep);
				if (!Compare.isEqual(event2.getDataIdString(),dataJobEvent.getDataIdString())) {
					throw new RuntimeException("DataJob event round-trip failed");
				}
				if (!Compare.isEqual(event2.getProgress(),dataJobEvent.getProgress())) {
					throw new RuntimeException("DataJob <PROGRESS> event round-trip failed");
				}
				String eventJSON = gson.toJson(dataJobEventRep);
				insert(dataJobEventRep.username, EventWrapper.EventType.DataJob,eventJSON);
			}catch (Exception e) {
				lg.error(e.getMessage(), e);
			}
		}
	}
	
	
	/**
	 * The events after {@code lasttimestamp} for {@code userid}: those addressed to the user and those addressed to
	 * nobody (broadcasts). The guest account is shared by every guest desktop, so the guest gets broadcasts only, never
	 * job, export or data events.
	 */
	public EventWrapper[] query(String userid, long lasttimestamp) {
		boolean bGuest = User.isGuest(userid);
		ArrayList<EventWrapper> eventList = new ArrayList<EventWrapper>();
		for (EventWrapper eventWrapper : events.since(lasttimestamp)) {
			if (eventWrapper.userid==null || (!bGuest && eventWrapper.userid.equals(userid))) {
				if (lg.isTraceEnabled()) lg.trace("returning event to userid: ("+eventWrapper.id+", "+eventWrapper.timestamp+", "+eventWrapper.userid+", "+eventWrapper.eventJSON+")");
				eventList.add(eventWrapper);
			}
		}
		EventWrapper[] eventArray = eventList.toArray(new EventWrapper[0]);
		return eventArray;
	}

	/*
				- example of one event from gson.toJson(simJobEventRep):
				  a Langevin batch job that is 42% done with an ETA of 2 days
				- the values are illustrative and borrowed from a test (SimID_999999999, user danv, server TEST2)
				- null fields are left out entirely. That's why there's no simexe_endDate (the job isn't finished)
				- for Langevin, hasData is false while running, no results until postprocessing finishes
				- estimatedTime is the total job duration in seconds (not remaining time); for all other solvers
				  it's null, so the key is absent
				{
				  "jobStatus": {
				    "vcellServerID": "TEST2",
				    "timeDateStamp": "Oct 30, 2026, 3:14:15 PM",
				    "simulationKey": "999999999",
				    "taskID": 0,
				    "jobIndex": 0,
				    "submitDate": "Oct 30, 2026, 9:02:41 AM",
				    "owner_userid": "danv",
				    "onwer_userkey": "26766043",
				    "schedulerStatus": "RUNNING",
				    "detailedState": "WORKEREVENT_PROGRESS",
				    "detailedStateMessage": "0.42",
				    "htcJobNumber": 1200725,
				    "htcBatchSystemType": "SLURM",
				    "queuePriority": 5,
				    "queueDate": "Oct 30, 2026, 9:02:41 AM",
				    "queueId": "QUEUE_ID_NULL",
				    "simexe_startDate": "Oct 30, 2026, 9:03:10 AM",
				    "simexe_latestUpdateDate": "Oct 30, 2026, 3:14:15 PM",
				    "computeHost": "mantis-043",
				    "hasData": false
				  },
				  "progress": 0.42,
				  "estimatedTime": 172800,
				  "timePoint": 0.00168,
				  "username": "danv"
				}
	*/

}
