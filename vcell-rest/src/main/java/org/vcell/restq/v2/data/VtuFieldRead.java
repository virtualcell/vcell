package org.vcell.restq.v2.data;

import java.util.BitSet;

import org.vcell.api.dto.data.VtuFieldValues;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * The values of one VTU variable at one saved time, read by {@link VtuReader} for one response
 * (docs/api-v2-3d-viewer-data-design.md §4 V3): what RPC {@code getVtuMeshData} answers, Chombo's sentinel missing,
 * with its {@code valuesVersion} and the response's memory reservation, released as {@link FieldRead}'s is.
 */
public final class VtuFieldRead implements AutoCloseable {

    private final String variable;
    private final String domain;
    private final int timeIndex;
    private final double time;
    private final String valuesVersion;
    private final double[] values;
    private final BitSet missing;
    private final ByteReservations.Reservation reservation;
    private final int batchValues;

    VtuFieldRead(String variable, String domain, int timeIndex, double time, String valuesVersion, double[] values,
                 BitSet missing, ByteReservations.Reservation reservation, int batchValues) {
        this.variable = variable;
        this.domain = domain;
        this.timeIndex = timeIndex;
        this.time = time;
        this.valuesVersion = valuesVersion;
        this.values = values;
        this.missing = missing;
        this.reservation = reservation;
        this.batchValues = batchValues;
    }

    /** The {@code ETag}. */
    public String valuesVersion() {
        return valuesVersion;
    }

    /** The number of values. */
    public int size() {
        return values.length;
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
     * The JSON form; built once, counting as the response's writing having started.
     *
     * @throws ServiceUnavailableException the reservation was released first (a deadline passed)
     * @throws IllegalStateException       this read's response was already built or written
     */
    public VtuFieldValues toDto() {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                        reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException("this VTU variable's response was already built or written");
        }
        return VtuMapper.fieldToDto(variable, domain, timeIndex, time, valuesVersion, values, missing);
    }

    /** The Arrow form: writing it releases the reservation when the stream ends; it can be written once. */
    public ArrowStream toArrow() {
        return VtuMapper.fieldToArrow(variable, domain, timeIndex, time, valuesVersion, values, missing, batchValues)
                .guardedBy(new ReservationGuard(reservation, "this VTU variable's response"));
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
