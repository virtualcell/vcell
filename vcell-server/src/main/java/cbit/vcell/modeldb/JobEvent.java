package cbit.vcell.modeldb;

import org.vcell.util.document.KeyValue;

/**
 * A {@code simulation-job} event to be written with a job-status change, in the same transaction
 * (docs/sched-event-log-proposal.md §3.2). The owner is not part of it: the insert reads it from
 * {@code vc_simulation.ownerRef} (§3.3). The site is the status's {@code serverID}.
 *
 * @param subject {@code simulations/<simKey>/jobs/<jobIndex>} ({@link #subjectOf})
 * @param payload the event body as JSON, built before the transaction opens (§3.4)
 */
public record JobEvent(String subject, String payload) {

	/** The {@code eventType} of every job event. */
	public static final String EVENT_TYPE = "simulation-job";

	/** {@code simulations/<simKey>/jobs/<jobIndex>} */
	public static String subjectOf(KeyValue simKey, int jobIndex) {
		return "simulations/" + simKey + "/jobs/" + jobIndex;
	}
}
