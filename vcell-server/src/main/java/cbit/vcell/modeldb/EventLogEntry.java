package cbit.vcell.modeldb;

import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.time.Instant;

/**
 * One row of {@code vc_eventlog} ({@link EventLogTable}), as the poll reads it.
 *
 * @param id         the event id, from {@code newSeq}; the cursor order
 * @param ownerKey   who receives it, or null for every user (announcements)
 * @param serverID   the site that wrote it
 * @param eventType  {@code simulation-job}, later {@code export-job}, {@code announcement}
 * @param subject    for example {@code simulations/<simKey>/jobs/<jobIndex>}
 * @param payload    the event body as JSON
 * @param insertDate the database clock at insert
 */
public record EventLogEntry(KeyValue id, KeyValue ownerKey, VCellServerID serverID, String eventType, String subject,
							String payload, Instant insertDate) {
}
