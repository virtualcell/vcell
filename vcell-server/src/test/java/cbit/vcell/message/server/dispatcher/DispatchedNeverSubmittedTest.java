package cbit.vcell.message.server.dispatcher;

import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The queue flusher fails a DISPATCHED job that never reached the cluster (no batch job id) after an hour, so a
 * simJob message lost with a broker restart does not leave the job dispatched for the 365-day timeout. A job that has
 * a batch job id may wait in SLURM's queue for hours and is left alone.
 */
@Tag("Fast")
public class DispatchedNeverSubmittedTest {

	private static final long HOUR = MessageConstants.INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_NOT_SUBMITTED_TIMEOUT_MS;
	private static final long FLUSH = 2_000;

	private static SimulationJobStatus job(SchedulerStatus status, HtcJobID htcJobID) {
		SimulationExecutionStatus exe = (htcJobID == null) ? null : new SimulationExecutionStatus(null, null, new Date(), null, false, htcJobID);
		return new SimulationJobStatus(VCellServerID.getServerID("TEST"),
				new VCSimulationIdentifier(new KeyValue("123"), new User("someone", new KeyValue("7"))),
				0, new Date(), status, 1, SimulationMessage.MESSAGE_JOB_DISPATCHED, null, exe);
	}

	@Test
	public void dispatchedWithoutBatchJob_failsAfterTheHourPlusFlush() {
		SimulationJobStatus lost = job(SchedulerStatus.DISPATCHED, null);
		assertFalse(SimulationDispatcher.isDispatchedButNeverSubmitted(lost, 5 * 60_000L, FLUSH), "five minutes: may still be on its way");
		assertFalse(SimulationDispatcher.isDispatchedButNeverSubmitted(lost, HOUR + FLUSH, FLUSH), "exactly the limit");
		assertTrue(SimulationDispatcher.isDispatchedButNeverSubmitted(lost, HOUR + FLUSH + 1, FLUSH), "past the hour");
	}

	@Test
	public void dispatchedWithExecutionStatusButNoBatchJob_alsoFails() {
		SimulationJobStatus lost = new SimulationJobStatus(VCellServerID.getServerID("TEST"),
				new VCSimulationIdentifier(new KeyValue("123"), new User("someone", new KeyValue("7"))),
				0, new Date(), SchedulerStatus.DISPATCHED, 1, SimulationMessage.MESSAGE_JOB_DISPATCHED, null,
				new SimulationExecutionStatus(null, null, new Date(), null, false, null));
		assertTrue(SimulationDispatcher.isDispatchedButNeverSubmitted(lost, 2 * HOUR, FLUSH));
	}

	@Test
	public void dispatchedWithBatchJob_waitingInSlurm_isLeftAlone() {
		SimulationJobStatus queuedInSlurm = job(SchedulerStatus.DISPATCHED, new HtcJobID("1200725", HtcJobID.BatchSystemType.SLURM));
		assertFalse(SimulationDispatcher.isDispatchedButNeverSubmitted(queuedInSlurm, 30 * HOUR, FLUSH));
	}

	@Test
	public void otherStates_areLeftToTheirOwnRules() {
		for (SchedulerStatus s : new SchedulerStatus[] { SchedulerStatus.WAITING, SchedulerStatus.QUEUED, SchedulerStatus.RUNNING }) {
			assertFalse(SimulationDispatcher.isDispatchedButNeverSubmitted(job(s, null), 30 * HOUR, FLUSH), s.name());
		}
	}
}
