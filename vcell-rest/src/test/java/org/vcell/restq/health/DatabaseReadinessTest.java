package org.vcell.restq.health;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.db.DatabaseSyntax;
import org.vcell.restq.db.AgroalConnectionFactory;

/**
 * {@link DatabaseReadiness} without the application: its own connection is kept between checks and replaced when it
 * is no longer valid; DOWN when the database refuses, the connection is not valid, or the database does not answer,
 * within the timeout and holding one thread. The exhausted-pool case needs the real pool:
 * {@link DatabaseReadinessPoolExhaustedTest}.
 */
@Tag("Fast")
public class DatabaseReadinessTest {

    private static final Duration TIMEOUT = Duration.ofMillis(300);

    /** Opens fake connections whose validity the test sets; counts opens. */
    private static final class FakeDatabase implements DatabaseReadiness.Connections {
        final List<FakeConnection> opened = new CopyOnWriteArrayList<>();
        volatile boolean newConnectionsValid = true;
        volatile boolean newConnectionsThrow = false;

        @Override
        public Connection open() {
            FakeConnection c = new FakeConnection();
            c.valid.set(newConnectionsValid);
            c.throwsOnIsValid.set(newConnectionsThrow);
            opened.add(c);
            return c.proxy;
        }
    }

    /** A connection whose validity the test sets; discarding it (abort or close) marks it closed. */
    private static final class FakeConnection {
        final AtomicBoolean valid = new AtomicBoolean(true);
        final AtomicBoolean throwsOnIsValid = new AtomicBoolean(false);
        final AtomicBoolean closed = new AtomicBoolean(false);
        final AtomicBoolean aborted = new AtomicBoolean(false);
        final Connection proxy = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (p, m, args) -> switch (m.getName()) {
                    case "isValid" -> {
                        if (throwsOnIsValid.get()) {
                            throw new IllegalStateException("driver bug (test)");
                        }
                        yield valid.get() && !closed.get();
                    }
                    case "close" -> {
                        closed.set(true);
                        yield null;
                    }
                    case "abort" -> {
                        aborted.set(true);
                        closed.set(true);
                        yield null;
                    }
                    case "isClosed" -> closed.get();
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    @Test
    public void upWhenTheConnectionIsValidAndTheConnectionIsKept() {
        FakeDatabase db = new FakeDatabase();
        try (DatabaseReadiness readiness = new DatabaseReadiness(db, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
            assertEquals(1, db.opened.size(), "the connection is kept between checks");
            assertFalse(db.opened.get(0).closed.get());
        }
        assertTrue(db.opened.get(0).closed.get(), "closing the readiness closes its connection");
    }

    @Test
    public void aConnectionThatIsNoLongerValidIsReplacedAndClosed() {
        FakeDatabase db = new FakeDatabase();
        try (DatabaseReadiness readiness = new DatabaseReadiness(db, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
            db.opened.get(0).valid.set(false);
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
            assertEquals(2, db.opened.size(), "a connection that is not valid is replaced");
            assertTrue(db.opened.get(0).aborted.get(), "and aborted, not closed: a logoff could wait on a dead network");
        }
    }

    @Test
    public void downWhenANewConnectionIsNotValid() {
        FakeDatabase db = new FakeDatabase();
        db.newConnectionsValid = false;
        try (DatabaseReadiness readiness = new DatabaseReadiness(db, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.failed("connection not valid"), readiness.check());
        }
        assertTrue(db.opened.get(0).closed.get());
    }

    @Test
    public void anIsValidThatThrowsNeitherLeaksNorSticks() {
        FakeDatabase db = new FakeDatabase();
        try (DatabaseReadiness readiness = new DatabaseReadiness(db, TIMEOUT)) {
            // the held connection throws: it is dropped and replaced, not kept forever
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
            db.opened.get(0).throwsOnIsValid.set(true);
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
            assertEquals(2, db.opened.size());
            assertTrue(db.opened.get(0).closed.get(), "the throwing held connection is discarded");

            // from now on every connection throws: each probe is DOWN and discards what it opened
            db.newConnectionsThrow = true;
            db.opened.get(1).throwsOnIsValid.set(true);
            for (int i = 0; i < 3; i++) {
                assertEquals(DatabaseReadiness.Result.failed("connection not valid"), readiness.check(), "check " + i);
            }
            assertEquals(5, db.opened.size(), "one new connection per probe");
            for (FakeConnection c : db.opened) {
                assertTrue(c.closed.get(), "no connection is left open while the probe runs");
            }
        }
        for (FakeConnection c : db.opened) {
            assertTrue(c.closed.get(), "no connection is left open");
        }
    }

    @Test
    public void aNewConnectionWhoseIsValidThrowsIsDownAndDiscarded() {
        FakeConnection c = new FakeConnection();
        c.throwsOnIsValid.set(true);
        try (DatabaseReadiness readiness = new DatabaseReadiness(() -> c.proxy, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.failed("connection not valid"), readiness.check());
            assertTrue(c.closed.get(), "discarded, not leaked");
        }
    }

    @Test
    public void aConnectionOpenedWhileClosingIsDiscarded() throws Exception {
        CountDownLatch opening = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        FakeConnection c = new FakeConnection();
        DatabaseReadiness readiness = new DatabaseReadiness(() -> {
            opening.countDown();
            while (true) {  // like a driver blocked in a socket read, it does not stop on interrupt
                try {
                    release.await();
                    break;
                } catch (InterruptedException ignored) {
                    // keep waiting
                }
            }
            return c.proxy;
        }, TIMEOUT);
        assertFalse(readiness.check().up(), "the open is still running");
        assertTrue(opening.await(5, TimeUnit.SECONDS));
        // close interrupts the prober; an open that ignores the interrupt still returns its connection
        readiness.close();
        release.countDown();
        for (int i = 0; i < 100 && !c.closed.get(); i++) {
            Thread.sleep(20);
        }
        assertTrue(c.closed.get(), "a connection opened after close() is discarded, not held");
    }

    @Test
    public void downWhenOpeningFails() {
        try (DatabaseReadiness readiness = new DatabaseReadiness(() -> {
            throw new SQLException("Connection refused");
        }, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.failed("SQLException"), readiness.check());
        }
    }

    @Test
    public void aHungDatabaseAnswersWithinTheTimeoutAndHoldsOneThread() throws Exception {
        CountDownLatch unblock = new CountDownLatch(1);
        AtomicInteger opens = new AtomicInteger();
        DatabaseReadiness.Connections hanging = () -> {
            opens.incrementAndGet();
            unblock.await();  // as a connection attempt hanging on the network
            throw new SQLException("connect timed out");
        };
        try (DatabaseReadiness readiness = new DatabaseReadiness(hanging, TIMEOUT)) {
            long start = System.nanoTime();
            DatabaseReadiness.Result first = readiness.check();
            long firstMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertFalse(first.up());
            assertEquals("the database did not answer within 300 ms", first.reason());
            assertTrue(firstMillis < 2_000, "answered in " + firstMillis + " ms");

            start = System.nanoTime();
            DatabaseReadiness.Result second = readiness.check();
            long secondMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertEquals(DatabaseReadiness.Result.failed("the previous database probe has not answered yet"), second);
            assertTrue(secondMillis < TIMEOUT.toMillis(), "answered at once, in " + secondMillis + " ms");
            assertEquals(1, opens.get(), "no second probe while the first is blocked");

            unblock.countDown();
            // once the blocked probe ends, the next check probes again
            for (int i = 0; i < 50 && opens.get() < 2; i++) {
                readiness.check();
                Thread.sleep(20);
            }
            assertEquals(2, opens.get());
        }
    }

    // ---------------------------------------------- a real JDBC driver against a local port

    @Test
    public void aDatabaseRefusingConnectionsIsDownWithinTheBound() throws IOException {
        int port;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = s.getLocalPort();
        }
        try (DatabaseReadiness readiness = new DatabaseReadiness(() -> postgres(port), Duration.ofSeconds(1))) {
            long start = System.nanoTime();
            DatabaseReadiness.Result r = readiness.check();
            long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertEquals(DatabaseReadiness.Result.failed("PSQLException"), r);
            assertTrue(millis < 2_000, "answered in " + millis + " ms");
        }
    }

    @Test
    public void aStalledDatabaseIsDownWithinTheBoundAndIsNotProbedAgainWhileStalled() throws Exception {
        // accepts the connection and never answers, like a database host that stopped responding
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        AtomicInteger opens = new AtomicInteger();
        try (ServerSocket stalled = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread acceptor = new Thread(() -> {
                try {
                    accepted.add(stalled.accept());
                } catch (IOException ignored) {
                    // closed by the test
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();
            DatabaseReadiness.Connections connections = () -> {
                opens.incrementAndGet();
                return postgres(stalled.getLocalPort());
            };
            try (DatabaseReadiness readiness = new DatabaseReadiness(connections, Duration.ofSeconds(1))) {
                for (int i = 0; i < 3; i++) {
                    long start = System.nanoTime();
                    DatabaseReadiness.Result r = readiness.check();
                    long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                    assertFalse(r.up(), "check " + i);
                    assertTrue(millis < 2_000, "check " + i + " answered in " + millis + " ms");
                }
                assertEquals(1, opens.get(), "later checks do not start another connection attempt while one is stalled");
            }
        } finally {
            for (Socket s : accepted) {
                s.close();
            }
        }
    }

    /** The probe connection's driver timeouts in the recovery tests. */
    private static final Duration DRIVER_TIMEOUT = Duration.ofSeconds(2);

    @Test
    public void aStalledPostgresThatRecoversIsUpAgainWithinTheDriverTimeouts() throws Exception {
        assertRecovers(new org.postgresql.Driver(), port -> "jdbc:postgresql://127.0.0.1:" + port + "/postgres",
                DatabaseSyntax.POSTGRES);
    }

    @Test
    public void aStalledOracleThatRecoversIsUpAgainWithinTheDriverTimeouts() throws Exception {
        assertRecovers(new oracle.jdbc.OracleDriver(), port -> "jdbc:oracle:thin:@//127.0.0.1:" + port + "/ORCLPDB1",
                DatabaseSyntax.ORACLE);
    }

    /**
     * A database that accepts TCP and never answers (a stalled logon), then recovers: the probe's attempt ends at its
     * driver timeouts ({@link AgroalConnectionFactory#withProbeTimeouts}), so the check is UP again soon after, instead
     * of answering "the previous probe has not answered yet" for as long as TCP keeps the socket.
     */
    private static void assertRecovers(Driver driver, java.util.function.IntFunction<String> url, DatabaseSyntax syntax)
            throws Exception {
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        try (ServerSocket stalled = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            Thread acceptor = new Thread(() -> {
                try {
                    while (true) {
                        accepted.add(stalled.accept());
                    }
                } catch (IOException ignored) {
                    // closed by the test
                }
            });
            acceptor.setDaemon(true);
            acceptor.start();

            AtomicBoolean recovered = new AtomicBoolean(false);
            FakeConnection healthy = new FakeConnection();
            Properties credentials = new Properties();
            credentials.setProperty("user", "vcell_test");
            credentials.setProperty("password", "not-a-password");
            // pgjdbc's SSL request has a bound of its own (about 5 s); without SSL its logon has none
            credentials.setProperty("sslmode", "disable");
            DatabaseReadiness.Connections connections = () -> recovered.get() ? healthy.proxy
                    : AgroalConnectionFactory.connect(driver, url.apply(stalled.getLocalPort()),
                    AgroalConnectionFactory.withProbeTimeouts(credentials, syntax, DRIVER_TIMEOUT), DRIVER_TIMEOUT);
            try (DatabaseReadiness readiness = new DatabaseReadiness(connections, Duration.ofSeconds(1))) {
                assertFalse(readiness.check().up(), "the stalled database is DOWN");
                long start = System.nanoTime();
                recovered.set(true);
                boolean up = false;
                long deadline = start + TimeUnit.SECONDS.toNanos(15);
                while (!up && System.nanoTime() < deadline) {
                    up = readiness.check().up();
                    if (!up) {
                        Thread.sleep(200);
                    }
                }
                long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                assertTrue(up, "UP again after the database recovered (waited " + millis + " ms)");
                assertTrue(millis < DRIVER_TIMEOUT.toMillis() + 3_000, "UP again in " + millis + " ms");
            }
        } finally {
            for (Socket s : accepted) {
                s.close();
            }
        }
    }

    /** A real PostgreSQL connection attempt to a local port, with the driver's own timeouts long. */
    private static Connection postgres(int port) throws SQLException {
        Properties p = new Properties();
        p.setProperty("user", "postgres");
        p.setProperty("password", "postgres");
        p.setProperty("connectTimeout", "60");
        p.setProperty("socketTimeout", "0");
        return new org.postgresql.Driver().connect("jdbc:postgresql://127.0.0.1:" + port + "/postgres", p);
    }
}
