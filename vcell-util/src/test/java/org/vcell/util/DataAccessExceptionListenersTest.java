package org.vcell.util;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Every DataAccessException constructor notifies the listeners, on any thread, while listeners are added and removed
 * (the desktop's AsynchMessageManager; tests running in parallel). That must never fail the constructor.
 */
@Tag("Fast")
public class DataAccessExceptionListenersTest {

    @Test
    public void constructingWhileListenersChangeNeverFails() throws Exception {
        AtomicBoolean stop = new AtomicBoolean();
        List<Throwable> failures = new ArrayList<>();
        Thread churn = new Thread(() -> {
            while (!stop.get()) {
                DataAccessException.Listener l = dae -> { };
                DataAccessException.addListener(l);
                DataAccessException.removeListener(l);
            }
        });
        DataAccessException.Listener kept = dae -> { };
        DataAccessException.addListener(kept);
        churn.start();
        try {
            for (int i = 0; i < 200_000; i++) {
                try {
                    new DataAccessException("x");
                } catch (ConcurrentModificationException e) {
                    failures.add(e);
                    break;
                }
            }
        } finally {
            stop.set(true);
            churn.join();
            DataAccessException.removeListener(kept);
        }
        Assertions.assertEquals(List.of(), failures);
    }

    @Test
    public void aListenerIsNotifiedOnceAndNotAfterRemoval() {
        AtomicInteger calls = new AtomicInteger();
        DataAccessException.Listener l = dae -> calls.incrementAndGet();
        DataAccessException.addListener(l);
        DataAccessException.addListener(l);
        new DataAccessException("once");
        DataAccessException.removeListener(l);
        new DataAccessException("not seen");
        Assertions.assertEquals(1, calls.get());
    }
}
