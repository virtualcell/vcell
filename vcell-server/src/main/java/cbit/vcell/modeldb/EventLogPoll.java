package cbit.vcell.modeldb;

import java.time.Instant;
import java.util.List;

/**
 * One poll of {@code vc_eventlog} ({@link AdminDBTopLevel#pollEvents}): settled events only (design §3.3).
 *
 * @param databaseNow the database clock when the poll ran; a new cursor's issue time
 * @param events      the caller's and everyone's settled events after the cursor, in id order, at most the limit
 * @param hasMore     true when more settled events are waiting after {@code events}
 * @param lastId      the position after this poll: the last event's id, the cursor's own id when there are none, or the
 *                    log's settled head for a poll without a cursor
 */
public record EventLogPoll(Instant databaseNow, List<EventLogEntry> events, boolean hasMore, long lastId) {
}
