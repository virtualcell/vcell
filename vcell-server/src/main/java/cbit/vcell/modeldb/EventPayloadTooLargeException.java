package cbit.vcell.modeldb;

/**
 * An event payload over {@link EventLogTable#PAYLOAD_MAX_BYTES} bytes as stored (ASCII, {@link AsciiStoredText#json}),
 * refused before it reaches the database.
 * In a status write it is a lost event like any other failed event insert: the status commits and the loss is logged
 * (docs/sched-event-log-proposal.md §3.7). The writer (3b) truncates the message so that this does not happen.
 */
public class EventPayloadTooLargeException extends IllegalArgumentException {

	public EventPayloadTooLargeException(int bytes) {
		super("event payload is " + bytes + " bytes as stored, over the " + EventLogTable.PAYLOAD_MAX_BYTES + "-byte limit");
	}
}
