package org.vcell.restq.health;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * {@link DatabaseReadiness} with a fake pool: DOWN when the pool fails or the connection is not valid, and an answer
 * within the timeout, holding one thread, when the database hangs.
 */
@Tag("Fast")
public class DatabaseReadinessTest {

    private static final Duration TIMEOUT = Duration.ofMillis(300);

    /** A pool handing out connections whose isValid answers {@code valid}; counts takes and releases. */
    private static final class FakePool implements DatabaseReadiness.Connections {
        final AtomicInteger taken = new AtomicInteger();
        final AtomicInteger released = new AtomicInteger();
        final boolean valid;

        FakePool(boolean valid) {
            this.valid = valid;
        }

        @Override
        public Connection get() throws Exception {
            taken.incrementAndGet();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("isValid")) {
                            return valid;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
        }

        @Override
        public void release(Connection connection) {
            released.incrementAndGet();
        }
    }

    @Test
    public void upWhenTheConnectionIsValid() {
        FakePool pool = new FakePool(true);
        try (DatabaseReadiness readiness = new DatabaseReadiness(pool, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
            assertEquals(DatabaseReadiness.Result.ok(), readiness.check());
        }
        assertEquals(2, pool.taken.get());
        assertEquals(2, pool.released.get(), "every connection goes back to the pool");
    }

    @Test
    public void downWhenTheConnectionIsNotValid() {
        FakePool pool = new FakePool(false);
        try (DatabaseReadiness readiness = new DatabaseReadiness(pool, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.failed("connection not valid"), readiness.check());
        }
        assertEquals(1, pool.released.get());
    }

    @Test
    public void downWhenThePoolFails() {
        DatabaseReadiness.Connections failing = new DatabaseReadiness.Connections() {
            @Override
            public Connection get() throws SQLException {
                throw new SQLException("Connection refused");
            }

            @Override
            public void release(Connection connection) {
            }
        };
        try (DatabaseReadiness readiness = new DatabaseReadiness(failing, TIMEOUT)) {
            assertEquals(DatabaseReadiness.Result.failed("SQLException"), readiness.check());
        }
    }

    @Test
    public void aHungDatabaseAnswersWithinTheTimeoutAndHoldsOneThread() throws Exception {
        CountDownLatch unblock = new CountDownLatch(1);
        AtomicInteger taken = new AtomicInteger();
        DatabaseReadiness.Connections hanging = new DatabaseReadiness.Connections() {
            @Override
            public Connection get() throws Exception {
                taken.incrementAndGet();
                unblock.await();  // as a pool waiting out its acquisition timeout
                throw new SQLException("acquisition timeout");
            }

            @Override
            public void release(Connection connection) {
            }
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
            assertEquals(1, taken.get(), "no second probe while the first is blocked");

            unblock.countDown();
            // once the blocked probe ends, the next check probes again
            for (int i = 0; i < 50 && taken.get() < 2; i++) {
                readiness.check();
                Thread.sleep(20);
            }
            assertEquals(2, taken.get());
        }
    }
}
