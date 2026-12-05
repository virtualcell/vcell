package cbit.vcell.modeldb;

import cbit.vcell.server.SimulationJobStatusPersistent;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * #2442: both {@code insertSimulationJobStatus} variants retry once on a bad connection, as every sibling method of
 * {@link AdminDBTopLevel} does. Until #2442 they reported the connection failed and returned, so the row was silently
 * lost.
 */
@Tag("Fast")
public class AdminDBTopLevelInsertRetryTest {

	/** Hands out numbered connections that accept commit and rollback; records which ones were reported failed. */
	static final class FakeConnectionFactory implements ConnectionFactory {
		final List<Connection> handedOut = new ArrayList<>();
		final List<Connection> failed = new ArrayList<>();
		final List<Connection> released = new ArrayList<>();

		@Override
		public Connection getConnection(Object lock) {
			Connection con = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
					(proxy, method, args) -> switch (method.getName()) {
						case "toString" -> "connection " + handedOut.indexOf(proxy);
						case "hashCode" -> System.identityHashCode(proxy);
						case "equals" -> proxy == args[0];
						default -> null; // commit, rollback: nothing to do
					});
			handedOut.add(con);
			return con;
		}

		@Override public void failed(Connection con, Object lock) { failed.add(con); }
		@Override public void release(Connection con, Object lock) { released.add(con); }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { throw new UnsupportedOperationException(); }
		@Override public DatabaseSyntax getDatabaseSyntax() { return DatabaseSyntax.POSTGRES; }
	}

	/**
	 * The row insert fails on the connections listed in {@code failingInserts} (by the order they were handed out); a
	 * failed connection is reported bad. Successful inserts, and the event step after each, are recorded.
	 */
	static final class FlakyAdminDB extends AdminDBTopLevel {
		final FakeConnectionFactory factory;
		final List<Integer> failingInserts;
		final List<Integer> insertedOn = new ArrayList<>();
		final List<Integer> eventStepOn = new ArrayList<>();

		FlakyAdminDB(FakeConnectionFactory factory, Integer... failingInserts) throws SQLException {
			super(factory);
			this.factory = factory;
			this.failingInserts = List.of(failingInserts);
		}

		private int index(Connection con) {
			return factory.handedOut.indexOf(con);
		}

		@Override
		void insertSimulationJobStatus(Connection con, SimulationJobStatusPersistent simulationJobStatus) throws SQLException {
			if (failingInserts.contains(index(con))) {
				throw new SQLException("connection " + index(con) + " broke during the insert");
			}
			insertedOn.add(index(con));
		}

		@Override
		void insertJobEventAtSavepoint(Connection con, SimulationJobStatusPersistent status, JobEvent event) {
			eventStepOn.add(index(con));
		}

		@Override
		protected boolean isBadConnection(Connection con) {
			return failingInserts.contains(index(con));
		}
	}

	@Test
	public void aBadConnectionOnTheFirstInsertRetriesOnceOnANewConnection() throws Exception {
		FlakyAdminDB db = new FlakyAdminDB(new FakeConnectionFactory(), 0);

		db.insertSimulationJobStatus(null, true);

		Assertions.assertEquals(List.of(1), db.insertedOn, "inserted by the retry, on the second connection");
		Assertions.assertEquals(List.of(db.factory.handedOut.get(0)), db.factory.failed, "the first connection was reported failed");
		Assertions.assertEquals(2, db.factory.handedOut.size(), "exactly one retry");
		Assertions.assertEquals(2, db.factory.released.size(), "both connections released");
	}

	@Test
	public void aBadConnectionOnTheFirstEventInsertRetriesTheWholeUnitOnce() throws Exception {
		FlakyAdminDB db = new FlakyAdminDB(new FakeConnectionFactory(), 0);

		db.insertSimulationJobStatus(null, null, true);

		Assertions.assertEquals(List.of(1), db.insertedOn, "inserted by the retry, on the second connection");
		Assertions.assertEquals(List.of(1), db.eventStepOn, "the event step runs with the retried row");
		Assertions.assertEquals(List.of(db.factory.handedOut.get(0)), db.factory.failed);
		Assertions.assertEquals(2, db.factory.handedOut.size(), "exactly one retry");
	}

	@Test
	public void aRetryThatFailsTooIsThrownAndNotRetriedAgain() throws Exception {
		FlakyAdminDB db = new FlakyAdminDB(new FakeConnectionFactory(), 0, 1);

		SQLException thrown = Assertions.assertThrows(SQLException.class, () -> db.insertSimulationJobStatus(null, true));
		Assertions.assertTrue(thrown.getMessage().contains("connection 1"), thrown.getMessage());
		Assertions.assertEquals(2, db.factory.handedOut.size(), "one retry, no more");

		FlakyAdminDB withEvents = new FlakyAdminDB(new FakeConnectionFactory(), 0, 1);
		Assertions.assertThrows(SQLException.class, () -> withEvents.insertSimulationJobStatus(null, null, true));
		Assertions.assertEquals(2, withEvents.factory.handedOut.size(), "one retry, no more");
	}

	@Test
	public void withoutRetryABadConnectionIsThrown() throws Exception {
		FlakyAdminDB db = new FlakyAdminDB(new FakeConnectionFactory(), 0);

		Assertions.assertThrows(SQLException.class, () -> db.insertSimulationJobStatus(null, false));
		Assertions.assertEquals(List.of(), db.insertedOn);
		Assertions.assertEquals(1, db.factory.handedOut.size());
	}
}
