package cbit.vcell.modeldb;

import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lost events are logged at ERROR at most once per interval (docs/sched-event-log-proposal.md §3.7).
 */
@Tag("Fast")
public class EventLossLogTest {

	@Test
	public void logsTheFirstLossThenAtMostOncePerInterval() {
		AtomicLong now = new AtomicLong(1_000_000L);
		EventLossLog log = new EventLossLog(LogManager.getLogger(EventLossLogTest.class), 60_000L, now::get);
		SQLException cause = new SQLException("table missing");

		assertTrue(log.lost("simulations/1/jobs/0", cause), "the first loss is logged");
		now.addAndGet(1_000);
		assertFalse(log.lost("simulations/1/jobs/0", cause), "within the minute: counted only");
		now.addAndGet(58_000);
		assertFalse(log.lost("simulations/1/jobs/1", cause), "still within the minute");
		now.addAndGet(1_000);
		assertTrue(log.lost("simulations/1/jobs/2", cause), "a minute after the last line: logged again");
		assertFalse(log.lost("simulations/1/jobs/2", cause), "and then quiet again");

		log.reset();
		assertTrue(log.lost("simulations/1/jobs/3", cause), "after a reset, the next loss is logged at once");
	}
}
