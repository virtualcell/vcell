package org.vcell.restq.v2.data;

import java.util.function.Function;

import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * A value read for one response and the response's memory reservation (docs/api-v2-3d-viewer-data-design.md §6), for
 * the FEniCSx bundle endpoints: released as {@link FieldRead}'s is, when the Arrow stream ends, or when the endpoint
 * {@linkplain #close closes} it at the response's end, or at the write deadline.
 */
public final class HeldRead<T> implements AutoCloseable {

    private final T value;
    private final ByteReservations.Reservation reservation;
    private final String what;

    HeldRead(T value, ByteReservations.Reservation reservation, String what) {
        this.value = value;
        this.reservation = reservation;
        this.what = what;
    }

    /** The value, for tests; a response uses {@link #toDto} or {@link #toArrow}. */
    public T value() {
        return value;
    }

    /** The bytes this read holds of {@code vcell.api.data.inflight-bytes}; 0 once released. */
    public long reservedBytes() {
        return reservation.bytes();
    }

    /** True once the memory reservation is released. */
    public boolean released() {
        return reservation.isClosed();
    }

    /** Called with the response's connection-closing action: run if the write deadline passes first. */
    public void onWriteDeadline(Runnable closeConnection) {
        reservation.onExpiry(closeConnection);
    }

    /**
     * The JSON form, built once by {@code mapper}, counting as the response's writing having started.
     *
     * @throws ServiceUnavailableException the reservation was released first (a deadline passed)
     * @throws IllegalStateException       this read's response was already built or written
     */
    public <D> D toDto(Function<T, D> mapper) {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                        reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException(what + " was already built or written");
        }
        return mapper.apply(value);
    }

    /** The Arrow form built by {@code mapper}: writing it releases the reservation when the stream ends. */
    public ArrowStream toArrow(Function<T, ArrowStream> mapper) {
        return mapper.apply(value).guardedBy(new ReservationGuard(reservation, what));
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
