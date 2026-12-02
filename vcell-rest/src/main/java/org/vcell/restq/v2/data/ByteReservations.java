package org.vcell.restq.v2.data;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * The memory budget of field reads in flight, {@code vcell.api.data.inflight-bytes}
 * (docs/api-v2-field-values-mesh-design.md §4.3, FM-12). The worker pool bounds threads; this bounds what they hold: a
 * 10⁷-value field is an 80 MB {@code double[]}, and its Arrow stream holds a record batch off the heap besides.
 *
 * <p>A read {@linkplain #open opens} a reservation before it is handed to a worker, and the worker
 * {@linkplain Reservation#resize sizes} it before reading anything, counting every copy the response will hold:
 * the heap array (twice while a function is evaluated, since it holds its arguments), and the off-heap record batch
 * of an Arrow stream. It never waits: when the budget cannot take it, the request answers {@code 503} with
 * {@code Retry-After} at once, like a full worker pool (DM-9). A reservation larger than the whole budget could never
 * be granted, so it is {@code 413 too-large} instead.
 *
 * <p>A reservation is released when its response ends ({@link Reservation#close}, idempotent, from any thread). A
 * response that has not ended by its <b>write deadline</b> ({@code vcell.api.data.write-timeout}, from when it was
 * opened) is expired by {@link #expireOverdue}, run every few seconds: its bytes are released, its expiry hooks run
 * (an endpoint registers one that closes the connection), and its stream aborts before its next batch
 * ({@link Reservation#expired}). A worker still reading when the request has given up (a stalled storage read) finds
 * its reservation closed and cannot grow it again.
 */
public final class ByteReservations {

    private static final Logger lg = LogManager.getLogger(ByteReservations.class);

    private final long capacity;
    private final Duration writeTimeout;
    private final int retryAfterSeconds;
    private final AtomicLong reserved = new AtomicLong();
    private final Set<Reservation> open = ConcurrentHashMap.newKeySet();

    /**
     * @param capacity          {@code vcell.api.data.inflight-bytes}
     * @param writeTimeout      {@code vcell.api.data.write-timeout}: the longest a reservation is held
     * @param retryAfterSeconds the {@code Retry-After} of the {@code 503}
     */
    public ByteReservations(long capacity, Duration writeTimeout, int retryAfterSeconds) {
        if (capacity < 1) {
            throw new IllegalArgumentException("vcell.api.data.inflight-bytes must be positive: " + capacity);
        }
        if (writeTimeout.isNegative() || writeTimeout.isZero()) {
            throw new IllegalArgumentException("vcell.api.data.write-timeout must be positive: " + writeTimeout);
        }
        this.capacity = capacity;
        this.writeTimeout = writeTimeout;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** A reservation of no bytes yet, whose write deadline starts now. */
    public Reservation open(String what) {
        Reservation r = new Reservation(what, System.nanoTime() + writeTimeout.toNanos());
        open.add(r);
        return r;
    }

    /** The budget. */
    public long capacity() {
        return capacity;
    }

    /** Bytes reserved by open reservations. */
    public long reservedBytes() {
        return reserved.get();
    }

    /** The number of open reservations. */
    public int openCount() {
        return open.size();
    }

    public Duration writeTimeout() {
        return writeTimeout;
    }

    /** Expires every reservation past its write deadline; returns how many. */
    public int expireOverdue() {
        return expireOverdue(System.nanoTime());
    }

    int expireOverdue(long now) {
        int n = 0;
        for (Reservation r : open) {
            if (now - r.deadline >= 0 && r.expire()) {
                n++;
            }
        }
        return n;
    }

    /** Takes {@code bytes} from the budget if it has them, without waiting. */
    private boolean take(long bytes) {
        while (true) {
            long now = reserved.get();
            if (now + bytes > capacity) {
                return false;
            }
            if (reserved.compareAndSet(now, now + bytes)) {
                return true;
            }
        }
    }

    /** One response's share of the budget. Thread-safe: a worker sizes it, the response's end or the sweep closes it. */
    public final class Reservation implements AutoCloseable {
        private final String what;
        private final long deadline;
        private long bytes;               // guarded by this
        private boolean closed;           // guarded by this
        private volatile boolean expired;
        private final java.util.List<Runnable> onExpiry = new java.util.concurrent.CopyOnWriteArrayList<>();

        private Reservation(String what, long deadline) {
            this.what = what;
            this.deadline = deadline;
        }

        /**
         * Grows or shrinks the reservation to {@code newBytes}. Shrinking always succeeds; growing takes the difference
         * from the budget without waiting.
         *
         * @throws ProblemException            {@code too-large}: {@code newBytes} is more than the whole budget
         * @throws ServiceUnavailableException the budget does not have the bytes now, or the reservation was closed
         *                                     (its request gave up, or its deadline passed)
         */
        public synchronized void resize(long newBytes) {
            if (newBytes < 0) {
                throw new IllegalArgumentException("a reservation cannot be negative: " + newBytes);
            }
            if (closed) {
                throw new ServiceUnavailableException("The read was abandoned. Try again later.", retryAfterSeconds, null);
            }
            long delta = newBytes - bytes;
            if (delta > 0) {
                if (newBytes > capacity) {
                    throw new ProblemException(ProblemType.TOO_LARGE, "Reading this result needs " + newBytes
                            + " bytes of server memory, more than the " + capacity + " the server reads with. Export the results instead.");
                }
                if (!take(delta)) {
                    lg.debug("field reads: {} bytes reserved of {}, refusing {} more for {}", reserved.get(), capacity, delta, what);
                    throw new ServiceUnavailableException("The server is reading too much data now. Try again later.",
                            retryAfterSeconds, null);
                }
            } else if (delta < 0) {
                reserved.addAndGet(delta);
            }
            bytes = newBytes;
        }

        /** The bytes held. */
        public synchronized long bytes() {
            return bytes;
        }

        /** True once the write deadline passed and the reservation was expired: the stream must stop. */
        public boolean expired() {
            return expired;
        }

        /**
         * Runs {@code hook} if the reservation expires (at once if it already has); an endpoint closes its connection.
         * A hook added while the reservation expires may run twice, so it must be idempotent.
         */
        public void onExpiry(Runnable hook) {
            onExpiry.add(hook);
            if (expired) {
                runHook(hook);
            }
        }

        /** Releases the bytes; idempotent. */
        @Override
        public void close() {
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                reserved.addAndGet(-bytes);
                bytes = 0;
            }
            open.remove(this);
        }

        public synchronized boolean isClosed() {
            return closed;
        }

        private boolean expire() {
            long held;
            synchronized (this) {
                if (closed) {
                    return false;
                }
                held = bytes;
                expired = true;
            }
            close();
            lg.warn("field read {} still held {} bytes at its write deadline ({} s); released, and its response closed",
                    what, held, writeTimeout.toSeconds());
            for (Runnable hook : onExpiry) {
                runHook(hook);
            }
            return true;
        }

        private void runHook(Runnable hook) {
            try {
                hook.run();
            } catch (RuntimeException e) {
                lg.warn("expiry hook of {} failed: {}", what, e.getMessage());
            }
        }

        @Override
        public String toString() {
            return what;
        }
    }
}
