package org.vcell.rest.events;

import cbit.rmi.event.MessageEvent;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationQueueEntryStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.types.events.EventWrapper;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Characterization (API v2 run-control design §1.5 / §5.2, build step 1): records how the v0 event
 * service addresses simulation-job events today. It does not say the behaviour is right.
 *
 * <p>Sched publishes a system abort with the user name "All"
 * ({@code SimulationStateMachineTest.systemAbortIsAddressedToAllWhileWorkerEventsAreAddressedToTheOwner}).
 * {@link RestEventService#query} returns an event to a user only when it is addressed to that user or
 * has no addressee, so the owner of an aborted job never receives that event; only an event addressed
 * to the owner, like a worker-driven one, reaches them.
 */
@Tag("Fast")
public class RestEventServiceAddressingTest {

	private static final User OWNER = new User("charOwner", new KeyValue("424242"));
	// RestEventService keeps its events in a static deque, so every event here uses its own sim key
	private static final AtomicLong NEXT_SIM_KEY = new AtomicLong(990_000_000L);

	@Test
	public void anEventAddressedToAllReachesNoUser_anEventAddressedToTheOwnerReachesThem() throws Exception {
		RestEventService service = new RestEventService(null);
		long before = System.currentTimeMillis() - 1;

		KeyValue abortedSim = deliverFailedStatus(service, VCMessagingConstants.USERNAME_PROPERTY_VALUE_ALL);
		KeyValue ownerSim = deliverFailedStatus(service, OWNER.getName());

		EventWrapper[] forOwner = service.query(OWNER.getName(), before);
		assertEquals(0, countFor(forOwner, abortedSim), "today the owner does not see an event addressed to \"All\"");
		assertEquals(1, countFor(forOwner, ownerSim), "the owner sees an event addressed to them (control)");

		EventWrapper[] forSomeoneElse = service.query("someoneElse", before);
		assertEquals(0, countFor(forSomeoneElse, abortedSim), "\"All\" is not a broadcast either");
	}

	private static KeyValue deliverFailedStatus(RestEventService service, String addressee) throws Exception {
		KeyValue simKey = new KeyValue(Long.toString(NEXT_SIM_KEY.getAndIncrement()));
		VCSimulationIdentifier simId = new VCSimulationIdentifier(simKey, OWNER);
		Date now = new Date();
		SimulationJobStatus failed = new SimulationJobStatus(VCellServerID.getServerID("TEST"), simId, 0, now,
				SimulationJobStatus.SchedulerStatus.FAILED, 0, SimulationMessage.jobFailed("characterization abort"),
				new SimulationQueueEntryStatus(now, 0, SimulationJobStatus.SimulationQueueID.QUEUE_ID_NULL),
				new SimulationExecutionStatus(now, null, now, now, false, null));
		SimulationJobStatusEvent event = new SimulationJobStatusEvent(service, simId.getID(), failed, null, null, addressee);

		// the path a message from the client status topic takes (ClientTopicMessageCollector -> listener)
		Method newEventMessage = RestEventService.class.getDeclaredMethod("newEventMessage", MessageEvent.class);
		newEventMessage.setAccessible(true);
		newEventMessage.invoke(service, event);
		return simKey;
	}

	private static long countFor(EventWrapper[] events, KeyValue simKey) {
		return Arrays.stream(events)
				.filter(e -> e.eventType == EventWrapper.EventType.SimJob)
				.filter(e -> e.eventJSON.contains(simKey.toString()))
				.count();
	}
}
