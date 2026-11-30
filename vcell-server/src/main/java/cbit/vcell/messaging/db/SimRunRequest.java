package cbit.vcell.messaging.db;

import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.time.Instant;

/**
 * One row of {@code vc_simrunrequest}: a request to start or stop a simulation, recorded by a writer
 * (vcell-rest) and carried out by the sched of site {@link #serverID}.
 * See docs/sched-run-request-proposal.md §3.1 and §3.4.
 *
 * @param id           request id; also the processing order
 * @param simKey       the simulation
 * @param serverID     the site whose sched carries the request out
 * @param kind         {@link Kind#START} or {@link Kind#STOP}
 * @param ownerKey     the simulation's owner, read from the database when the request was recorded
 * @param requesterKey who asked (the owner, or an admin for a stop)
 * @param baseTaskID   START only: job 0's latest task id when the request was recorded, -1 if none; null for STOP
 * @param runID        STOP: the run to stop. Accepted START: the run it created. Otherwise null
 * @param state        {@link State#PENDING}, {@link State#ACCEPTED} or {@link State#REJECTED}
 * @param problem      REJECTED: the problem slug (e.g. {@code simulation-running}); otherwise null
 * @param detail       human-readable reason, or null
 * @param createDate   when the request was recorded (database clock)
 * @param processDate  when sched decided it (database clock); null while PENDING
 */
public record SimRunRequest(
		KeyValue id,
		KeyValue simKey,
		VCellServerID serverID,
		Kind kind,
		KeyValue ownerKey,
		KeyValue requesterKey,
		Integer baseTaskID,
		Integer runID,
		State state,
		String problem,
		String detail,
		Instant createDate,
		Instant processDate) {

	/**
	 * {@link #UNKNOWN} stands for a value this software does not know (written by a newer writer); reading such a row
	 * must not fail, or one row would stop a site's whole poll.
	 */
	public enum Kind {
		START, STOP, UNKNOWN;

		/** The stored value, or {@link #UNKNOWN} for one this software does not know. */
		public static Kind fromDatabase(String value) {
			for (Kind kind : values()) {
				if (kind != UNKNOWN && kind.name().equals(value)) return kind;
			}
			return UNKNOWN;
		}
	}

	/** {@link #UNKNOWN} as for {@link Kind}; it is never PENDING, so it is treated as decided. */
	public enum State {
		PENDING, ACCEPTED, REJECTED, UNKNOWN;

		public boolean isFinal() {
			return this != PENDING;
		}

		/** The stored value, or {@link #UNKNOWN} for one this software does not know. */
		public static State fromDatabase(String value) {
			for (State state : values()) {
				if (state != UNKNOWN && state.name().equals(value)) return state;
			}
			return UNKNOWN;
		}
	}
}
