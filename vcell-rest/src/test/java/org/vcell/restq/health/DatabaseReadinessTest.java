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

        @Override
        public Connection open() {
            FakeConnection c = new FakeConnection();
            c.valid.set(newConnectionsValid);
            opened.add(c);
            return c.proxy;
        }
    }

    /** A connection whose validity the test sets. */
    private static final class FakeConnection {
        final AtomicBoolean valid = new AtomicBoolean(true);
        final AtomicBoolean closed = new AtomicBoolean(false);
        final Connection proxy = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (p, m, args) -> switch (m.getName()) {
                    case "isValid" -> valid.get() && !closed.get();
                    case "close" -> {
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
            assertTrue(db.opened.get(0).closed.get(), "and closed");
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
