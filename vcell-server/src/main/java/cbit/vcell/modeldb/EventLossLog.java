package cbit.vcell.modeldb;

import org.apache.logging.log4j.Logger;

import java.util.function.LongSupplier;

/**
 * Logs lost events at {@code ERROR}, at most once per interval, with the number lost since the last line
 * (docs/sched-event-log-proposal.md §3.7). An event insert that fails is rolled back to its savepoint and the status
 * write commits without it; a broken event table (a missing grant, the DDL not yet applied) would otherwise log one
 * error per job-status write.
 */
final class EventLossLog {

	private final Logger lg;
	private final long intervalMillis;
	private final LongSupplier clockMillis;

	private long lastLogMillis;
	private boolean logged = false;
	private long lostSinceLastLog = 0;
	private long lostTotal = 0;

	EventLossLog(Logger lg, long intervalMillis, LongSupplier clockMillis) {
		this.lg = lg;
		this.intervalMillis = intervalMillis;
		this.clockMillis = clockMillis;
	}

	/**
	 * Records one lost event. Logs at ERROR if this is the first loss or the interval has passed since the last line,
	 * otherwise only counts it (and logs it at DEBUG).
	 *
	 * @return true if this call wrote the ERROR line
	 */
	synchronized boolean lost(String subject, Throwable cause) {
		lostSinceLastLog++;
		lostTotal++;
		long now = clockMillis.getAsLong();
		if (!logged || now - lastLogMillis >= intervalMillis) {
			lg.error("event log: " + lostSinceLastLog + " event(s) lost since the last report (latest: " + subject
					+ "); each job status was written without its event", cause);
			logged = true;
			lastLogMillis = now;
			lostSinceLastLog = 0;
			return true;
		}
		if (lg.isDebugEnabled()) {
			lg.debug("event log: event lost (" + subject + "): " + cause);
		}
		return false;
	}

	/** Every event lost in this process (tests). */
	synchronized long lostTotal() {
		return lostTotal;
	}

	/** Forgets the last report, so the next loss logs at once (tests). */
	synchronized void reset() {
		logged = false;
		lostSinceLastLog = 0;
	}
}
