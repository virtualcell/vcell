package cbit.vcell.messaging.db;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.db.DatabaseSyntax;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * docs/sched-stop-robustness-proposal.md, change G: since change A, 0 rows from the guarded job-status update is an
 * expected outcome (the job is already done), so it must not be logged as an error with a stack trace. Every
 * other caller keeps the error for an unexpected row count.
 */
@Tag("Fast")
public class SimulationJobDbDriverRefusalLoggingTest {

	private final List<LogEvent> events = new ArrayList<>();
	private final AbstractAppender capture = new AbstractAppender("refusal-capture", null, null, true, Property.EMPTY_ARRAY) {
		@Override
		public void append(LogEvent event) {
			events.add(event.toImmutable());
		}
	};
	private Level previousLevel;

	@BeforeEach
	public void attach() {
		capture.start();
		Logger logger = (Logger) SimulationJobDbDriver.lg;
		previousLevel = logger.getLevel();
		logger.setLevel(Level.INFO);
		logger.addAppender(capture);
	}

	@AfterEach
	public void detach() {
		Logger logger = (Logger) SimulationJobDbDriver.lg;
		logger.removeAppender(capture);
		logger.setLevel(previousLevel);
		capture.stop();
	}

	/** the job-status dates are bound (#2310): one, as the insert and update bind them */
	private static final List<Object> BINDS = List.of(new Timestamp(0L));

	/**
	 * A JDBC connection whose prepared statements report {@code rows} changed rows, the path the job-status insert
	 * and guarded update take.
	 */
	private static Connection connectionChanging(int rows) {
		PreparedStatement statement = (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
				new Class<?>[]{PreparedStatement.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "executeUpdate" -> rows;
					case "setObject", "close" -> null;
					default -> throw new UnsupportedOperationException(method.getName());
				});
		return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
				(proxy, method, args) -> {
					if (method.getName().equals("prepareStatement")) return statement;
					throw new UnsupportedOperationException(method.getName());
				});
	}

	private long errors() {
		return events.stream().filter(e -> e.getLevel() == Level.ERROR).count();
	}

	@Test
	public void aRefusedGuardedUpdateIsNotAnError() throws Exception {
		int rows = new SimulationJobDbDriver(DatabaseSyntax.POSTGRES).executeUpdate(connectionChanging(0), "UPDATE vc_simulationjob SET x=?", BINDS, true);
		Assertions.assertEquals(0, rows);
		Assertions.assertEquals(0, errors(), "0 rows from the guarded update is expected, not an error");
	}

	@Test
	public void anUnexpectedRowCountIsStillAnErrorForOtherCallers() throws Exception {
		new SimulationJobDbDriver(DatabaseSyntax.POSTGRES).executeUpdate(connectionChanging(0), "UPDATE vc_simulationjob SET x=?", BINDS, false);
		Assertions.assertEquals(1, errors());
		events.clear();
		new SimulationJobDbDriver(DatabaseSyntax.POSTGRES).executeUpdate(connectionChanging(2), "UPDATE vc_simulationjob SET x=?", BINDS, true);
		Assertions.assertEquals(1, errors(), "more than one row is never expected");
	}
}
