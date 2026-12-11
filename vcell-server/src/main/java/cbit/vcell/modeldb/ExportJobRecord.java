package cbit.vcell.modeldb;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * One {@code vc_exportjob} row ({@link ExportJobTable}). Dates are wall-clock times of the database's zone-less
 * {@code DATE}/{@code timestamp} columns, read as {@link LocalDateTime} (docs/database-design-patterns.md, "Cross-database
 * SQL patterns").
 *
 * @param state the stored wire value of {@code ExportJobState} ({@link State}); a value this software does not know
 *              reads as {@link State#UNKNOWN}, so a row written by a newer writer never fails a read
 * @param problem the failure text, decoded (stored ASCII-encoded, {@link AsciiStoredText#encodeText})
 * @param request the request body's JSON in its stored form, {@link AsciiStoredText#json}: pure ASCII, and a JSON
 *                parser reads back the original strings
 * @param requestHash the SHA-256 of {@code request} as stored
 */
public record ExportJobRecord(
		long id,
		String serverID,
		long ownerKey,
		long simKey,
		long dataSimKey,
		int jobIndex,
		String format,
		State state,
		Double progress,
		String fileName,
		Long fileBytes,
		String problem,
		String request,
		String requestHash,
		String idempotencyKey,
		LocalDateTime createDate,
		LocalDateTime updateDate,
		LocalDateTime expireDate) {

	public ExportJobRecord {
		Objects.requireNonNull(serverID, "serverID");
		Objects.requireNonNull(format, "format");
		Objects.requireNonNull(state, "state");
		Objects.requireNonNull(request, "request");
		Objects.requireNonNull(requestHash, "requestHash");
		Objects.requireNonNull(idempotencyKey, "idempotencyKey");
	}

	/** The job states, with their stored (and wire) values: the {@code export-job} event's states. */
	public enum State {
		ASSEMBLING("assembling", true),
		STARTED("started", true),
		PROGRESS("progress", true),
		COMPLETED("completed", false),
		FAILED("failed", false),
		UNKNOWN("unknown", false);

		public final String dbValue;
		/** counted against a user's active exports ({@code export-active-max}) */
		public final boolean active;

		State(String dbValue, boolean active) {
			this.dbValue = dbValue;
			this.active = active;
		}

		public boolean isFinal() {
			return this == COMPLETED || this == FAILED;
		}

		public static State fromDatabase(String value) {
			for (State s : values()) {
				if (s.dbValue.equals(value)) {
					return s;
				}
			}
			return UNKNOWN;
		}
	}

	/** Whether the stored idempotency key is a client's key, not {@link ExportJobTable#noKey}. */
	public boolean hasClientKey() {
		return ExportJobTable.isValidClientKey(idempotencyKey);
	}
}
