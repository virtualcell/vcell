package cbit.vcell.modeldb;

import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.DataAccessException;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Transactions on {@code vc_exportjob} (docs/api-v2-exports-postprocessing-design.md §4.4): the create with its
 * idempotency key and the per-user active limit (EX-5, CD-93), the export pod's state changes, and the row cleanup
 * (EX-9). Each method uses one connection and one transaction, with the connection handling of the other top levels.
 */
public class ExportJobDBTopLevel extends AbstractDBTopLevel {

	/** Ids drawn for one create before giving up: a 63-bit random id collides with probability ~n/2^63. */
	static final int MAX_ID_ATTEMPTS = 5;

	private final ExportJobDbDriver driver;

	public ExportJobDBTopLevel(ConnectionFactory conFactory) {
		super(conFactory);
		this.driver = new ExportJobDbDriver(conFactory.getDatabaseSyntax());
	}

	/** The outcome of {@link #create}. */
	public sealed interface CreateResult {
		/** A new job, in state {@code assembling}. */
		record Created(ExportJobRecord job) implements CreateResult {}
		/**
		 * The caller's job stored under the same idempotency key within the key window. The caller compares
		 * {@link ExportJobRecord#requestHash()} with its own {@link NewJob#requestHash()} (of the stored, escaped form, never
		 * of the raw body): the same body is the same job, another is a misuse of the
		 * key.
		 */
		record Replayed(ExportJobRecord job) implements CreateResult {}
		/** The user already has {@code activeMax} active exports on this site. */
		record TooManyActive(int active) implements CreateResult {}
		/** The user or a simulation was deleted meanwhile (a foreign-key failure, "Shared database" rule 5). */
		record ReferenceGone() implements CreateResult {}
	}

	/**
	 * What a new job holds, before it has an id. {@code request} is the request body's JSON as the caller wrote it; the
	 * record holds its stored form, {@link AsciiStoredText#json} (every non-ASCII character escaped, so it survives
	 * prod's WE8MSWIN1252 character set; lead architect 2026-12-11), and {@link #requestHash()} is taken over that form,
	 * which is also what a replay compares.
	 *
	 * @param clientKey the caller's {@code Idempotency-Key}, or null; must pass {@link ExportJobTable#isValidClientKey}
	 */
	public record NewJob(String serverID, long ownerKey, long simKey, long dataSimKey, int jobIndex, String format,
						 String request, String clientKey) {
		public NewJob {
			Objects.requireNonNull(serverID, "serverID");
			Objects.requireNonNull(format, "format");
			Objects.requireNonNull(request, "request");
			request = AsciiStoredText.json(request);
			if (clientKey != null && !ExportJobTable.isValidClientKey(clientKey)) {
				throw new IllegalArgumentException("invalid idempotency key");
			}
		}

		/** The SHA-256 of the stored request, as stored in {@code requestHash}. */
		public String requestHash() {
			return AsciiStoredText.sha256Hex(request);
		}
	}

	/**
	 * Creates a job, in one transaction:
	 * <ol>
	 *   <li>with a client key: the caller's job under that key created within {@code keyWindow} is returned as
	 *   {@link CreateResult.Replayed}, and nothing is written; an older one releases the key
	 *   ({@link ExportJobDbDriver#releaseKey}), so it can name the new job;</li>
	 *   <li>if the user has {@code activeMax} or more active jobs on this site, changed within {@code activeStaleAfter},
	 *   {@link CreateResult.TooManyActive}, and nothing is written;</li>
	 *   <li>the insert, with an id from {@code ids}, drawn again if it is taken (by any site). A concurrent create with
	 *   the same key that commits first makes this one a {@link CreateResult.Replayed} of it.</li>
	 * </ol>
	 * The active count is read before the insert without a lock, so concurrent creates by one user can pass it
	 * together: the limit is exact for one request at a time, and bounds a user's concurrent requests.
	 */
	public CreateResult create(NewJob job, int activeMax, Duration activeStaleAfter, Duration keyWindow, LongSupplier ids)
			throws SQLException, DataAccessException {
		Object lock = new Object();
		Connection con = conFactory.getConnection(lock);
		try {
			LocalDateTime now = driver.databaseNow(con);
			if (job.clientKey() != null) {
				ExportJobRecord existing = driver.getByKey(con, job.ownerKey(), job.serverID(), job.clientKey());
				if (existing != null) {
					if (!existing.createDate().isBefore(now.minus(keyWindow))) {
						con.rollback();
						return new CreateResult.Replayed(existing);
					}
					driver.releaseKey(con, existing.id(), job.clientKey());
				}
			}
			int active = driver.countActive(con, job.ownerKey(), job.serverID(), now.minus(activeStaleAfter));
			if (active >= activeMax) {
				con.rollback();
				return new CreateResult.TooManyActive(active);
			}
			for (int attempt = 0; attempt < MAX_ID_ATTEMPTS; attempt++) {
				long id = ids.getAsLong();
				if (id <= 0 || driver.idExists(con, id)) {
					continue;
				}
				String key = job.clientKey() != null ? job.clientKey() : ExportJobTable.noKey(id);
				ExportJobRecord row = new ExportJobRecord(id, job.serverID(), job.ownerKey(), job.simKey(), job.dataSimKey(),
						job.jobIndex(), job.format(), ExportJobRecord.State.ASSEMBLING, null, null, null, null,
						job.request(), job.requestHash(), key, null, null, null);
				Savepoint savepoint = con.setSavepoint();
				try {
					driver.insert(con, row);
				} catch (SQLException e) {
					con.rollback(savepoint); // PostgreSQL aborts the transaction on a failed statement
					if (isForeignKeyViolation(e)) {
						con.rollback();
						return new CreateResult.ReferenceGone();
					}
					if (!isUniqueViolation(e)) {
						throw e;
					}
					if (job.clientKey() != null) {
						ExportJobRecord concurrent = driver.getByKey(con, job.ownerKey(), job.serverID(), job.clientKey());
						if (concurrent != null) {
							con.rollback();
							return new CreateResult.Replayed(concurrent);
						}
					}
					continue; // the id was taken meanwhile
				}
				ExportJobRecord created = driver.get(con, id, job.serverID());
				con.commit();
				return new CreateResult.Created(created);
			}
			throw new SQLException("no free export job id after " + MAX_ID_ATTEMPTS + " attempts");
		} catch (Throwable e) {
			lg.error("failure in create()", e);
			rollback(con);
			if (isBadConnection(con)) {
				conFactory.failed(con, lock);
			}
			handle_DataAccessException_SQLException(e);
			return null; // never gets here
		} finally {
			conFactory.release(con, lock);
		}
	}

	/** The job of site {@code serverID} with this id, or null. */
	public ExportJobRecord get(long id, String serverID) throws SQLException, DataAccessException {
		return inTransaction("get", con -> driver.get(con, id, serverID));
	}

	/** See {@link ExportJobDbDriver#failIfUnclaimed}. */
	public boolean failIfUnclaimed(long id, String problem) throws SQLException, DataAccessException {
		return inTransaction("failIfUnclaimed", con -> driver.failIfUnclaimed(con, id, problem));
	}

	/** See {@link ExportJobDbDriver#failStale}; {@code staleAfter} is measured on the database clock. */
	public int failStale(String serverID, Duration staleAfter, String problem) throws SQLException, DataAccessException {
		return inTransaction("failStale", con -> driver.failStale(con, serverID, driver.databaseNow(con).minus(staleAfter), problem));
	}

	/** See {@link ExportJobDbDriver#claim}. */
	public boolean claim(long id) throws SQLException, DataAccessException {
		return inTransaction("claim", con -> driver.claim(con, id));
	}

	/** See {@link ExportJobDbDriver#updateProgress}. */
	public boolean updateProgress(long id, ExportJobRecord.State state, Double progress) throws SQLException, DataAccessException {
		if (state.isFinal() || state == ExportJobRecord.State.UNKNOWN) {
			throw new IllegalArgumentException("not a progress state: " + state);
		}
		return inTransaction("updateProgress", con -> driver.updateProgress(con, id, state, progress));
	}

	/**
	 * Completes a job; its output expires {@code retention} after now on the database clock.
	 * See {@link ExportJobDbDriver#complete}.
	 */
	public boolean complete(long id, String fileName, long fileBytes, Duration retention) throws SQLException, DataAccessException {
		return inTransaction("complete", con -> driver.complete(con, id, fileName, fileBytes,
				driver.databaseNow(con).plus(retention)));
	}

	/** See {@link ExportJobDbDriver#fail}. */
	public boolean fail(long id, String problem) throws SQLException, DataAccessException {
		return inTransaction("fail", con -> driver.fail(con, id, problem));
	}

	/** See {@link ExportJobDbDriver#getExpired}; {@code now} is the database clock. */
	public java.util.List<ExportJobRecord> getExpired(String serverID, String skipFormat, int limit)
			throws SQLException, DataAccessException {
		if (limit < 1) {
			throw new IllegalArgumentException("limit " + limit);
		}
		return inTransaction("getExpired", con -> driver.getExpired(con, serverID, skipFormat, driver.databaseNow(con), limit));
	}

	/** See {@link ExportJobDbDriver#markFileRemoved}. */
	public boolean markFileRemoved(long id, String fileName) throws SQLException, DataAccessException {
		return inTransaction("markFileRemoved", con -> driver.markFileRemoved(con, id, fileName));
	}

	/** The database clock, as a wall-clock time of the JVM's zone (as the date columns hold it). */
	public LocalDateTime databaseNow() throws SQLException, DataAccessException {
		return inTransaction("databaseNow", driver::databaseNow);
	}

	/**
	 * Deletes this site's rows created more than {@code age} ago (on the database clock), {@code batchSize} rows per
	 * transaction, until none remain.
	 *
	 * @return the number of rows deleted
	 */
	public int deleteCreatedBefore(String serverID, Duration age, int batchSize) throws SQLException, DataAccessException {
		if (batchSize < 1) {
			throw new IllegalArgumentException("batchSize " + batchSize);
		}
		LocalDateTime cutoff = databaseNow().minus(age);
		int total = 0;
		while (true) {
			int batch = inTransaction("deleteCreatedBefore", con -> driver.deleteCreatedBefore(con, serverID, cutoff, batchSize));
			total += batch;
			if (batch < batchSize) {
				return total;
			}
		}
	}

	@FunctionalInterface
	private interface Work<T> {
		T run(Connection con) throws SQLException;
	}

	private <T> T inTransaction(String what, Work<T> work) throws SQLException, DataAccessException {
		Object lock = new Object();
		Connection con = conFactory.getConnection(lock);
		try {
			T result = work.run(con);
			con.commit();
			return result;
		} catch (Throwable e) {
			lg.error("failure in " + what + "()", e);
			rollback(con);
			if (isBadConnection(con)) {
				conFactory.failed(con, lock);
			}
			handle_DataAccessException_SQLException(e);
			return null; // never gets here
		} finally {
			conFactory.release(con, lock);
		}
	}

	private static void rollback(Connection con) {
		try {
			con.rollback();
		} catch (Throwable rbe) {
			lg.error("exception during rollback", rbe);
		}
	}

	private boolean isUniqueViolation(SQLException e) {
		return conFactory.getDatabaseSyntax() == DatabaseSyntax.ORACLE ? e.getErrorCode() == 1 : "23505".equals(e.getSQLState());
	}

	private boolean isForeignKeyViolation(SQLException e) {
		return conFactory.getDatabaseSyntax() == DatabaseSyntax.ORACLE ? e.getErrorCode() == 2291 : "23503".equals(e.getSQLState());
	}
}
