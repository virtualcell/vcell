package org.vcell.restq.v2.data;

import java.io.IOException;

import org.vcell.api.mapping.arrow.ArrowStream;

/**
 * Ties an Arrow response's stream to its memory reservation (docs/api-v2-field-values-mesh-design.md §4.3): the stream
 * is written once, and only while the reservation is held; it stops before its next batch once the reservation is
 * released (a write deadline passed); and the reservation is released when the stream ends, however it ends. Shared by
 * field values ({@link FieldRead}) and element tables ({@link MeshTableRead}).
 */
final class ReservationGuard implements ArrowStream.WriteGuard {

    private final ByteReservations.Reservation reservation;
    private final String what;

    /** @param what the response, for the refusal's message ("this field's response") */
    ReservationGuard(ByteReservations.Reservation reservation, String what) {
        this.reservation = reservation;
        this.what = what;
    }

    @Override
    public void started() throws IOException {
        if (!reservation.start()) {
            throw new IOException(what + " was already written, or its memory released");
        }
    }

    @Override
    public void beforeBatch() throws IOException {
        if (reservation.isClosed()) {
            throw new IOException(reservation.expired() ? "the response passed its write deadline"
                    : "the response's memory was released");
        }
    }

    @Override
    public void finished(boolean complete) {
        reservation.close();
    }
}
