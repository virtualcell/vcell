package org.vcell.restq.v2.data;

import cbit.vcell.math.RowColumnResultSet;
import org.vcell.api.dto.data.NonSpatialTable;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * One non-spatial table, read by {@link NonSpatialReader} for one response (docs/api-v2-nonspatial-results-design.md
 * §3.1): the table as RPC reads it, its {@code ETag}, and the response's memory reservation.
 *
 * <p><b>The reservation must be released</b> when the response ends, as for {@link FieldRead}: {@link #toArrow}'s stream
 * releases it when it has been written, aborted or failed; the endpoint {@linkplain #close closes} this read when the
 * response completes, whatever its form. The write deadline ({@code vcell.api.data.write-timeout}) releases what is
 * forgotten.
 */
public final class NonSpatialTableRead implements AutoCloseable {

    private final RowColumnResultSet data;
    private final NonSpatialTableId table;
    private final String version;
    private final long modified;
    private final ByteReservations.Reservation reservation;
    private final int batchValues;

    NonSpatialTableRead(RowColumnResultSet data, NonSpatialTableId table, String version, long modified,
                        ByteReservations.Reservation reservation, int batchValues) {
        this.data = data;
        this.table = table;
        this.version = version;
        this.modified = modified;
        this.reservation = reservation;
        this.batchValues = batchValues;
    }

    /** The {@code ETag}: the table's files, the table and the representation (design §5.5). */
    public String version() {
        return version;
    }

    /** The number of rows. */
    public int rowCount() {
        return data.getRowCount();
    }

    /** The number of data columns. */
    public int dataColumnCount() {
        return data.getDataColumnCount();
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
     * The JSON form. Building it counts as the response's writing having started ({@code unwritten-timeout} no longer
     * applies); it is built once.
     *
     * @throws ServiceUnavailableException the reservation was released first (a deadline passed): nothing has been sent
     * @throws IllegalStateException       this read's response was already built or written
     */
    public NonSpatialTable toDto() {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                        reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException("this table's response was already built or written");
        }
        return NonSpatialTableMapper.toDto(data, table, version, modified);
    }

    /**
     * The Arrow form: writing it releases the reservation when the stream ends, however it ends, and aborts it before
     * the next batch once the reservation is released. It can be written once.
     */
    public ArrowStream toArrow() {
        return NonSpatialTableMapper.toArrow(data, table, version, modified, batchValues)
                .guardedBy(new ReservationGuard(reservation, "this table's response"));
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
