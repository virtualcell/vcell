package org.vcell.restq.v2.data;

import org.vcell.api.dto.data.Particles;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ParticlesMapper;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * The particles of one saved time, read by {@link ParticleReader} for one response
 * (docs/api-v2-field-values-mesh-design.md §2.1 #9, §2.3): the table, its {@code ETag}, and the response's memory
 * reservation.
 *
 * <p><b>The reservation must be released</b> when the response ends, as for {@link FieldRead} and
 * {@link MeshTableRead}: {@link #toArrow}'s stream releases it when it has been written, aborted or failed; the
 * endpoint {@linkplain #close closes} this read when the response completes, whatever its form. The write deadline
 * ({@code vcell.api.data.write-timeout}) releases what is forgotten.
 */
public final class ParticleRead implements AutoCloseable {

    private final ParticlesMapper.ParticleTable table;
    private final int timeIndex;
    private final double time;
    private final String species;
    private final String version;
    private final ByteReservations.Reservation reservation;
    private final int batchRows;

    ParticleRead(ParticlesMapper.ParticleTable table, int timeIndex, double time, String species, String version,
                 ByteReservations.Reservation reservation, int batchRows) {
        this.table = table;
        this.timeIndex = timeIndex;
        this.time = time;
        this.species = species;
        this.version = version;
        this.reservation = reservation;
        this.batchRows = batchRows;
    }

    /** The {@code ETag}: the particle file's version, the species asked for and the representation. */
    public String version() {
        return version;
    }

    /** The number of particles. */
    public int count() {
        return table.count();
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
    public Particles toDto() {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                        reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException("this particle set's response was already built or written");
        }
        return ParticlesMapper.toDto(table, timeIndex, time);
    }

    /**
     * The Arrow form: writing it releases the reservation when the stream ends, however it ends, and aborts it before
     * the next batch once the reservation is released. It can be written once.
     */
    public ArrowStream toArrow() {
        return ParticlesMapper.toArrow(table, timeIndex, time, species, batchRows)
                .guardedBy(new ReservationGuard(reservation, "this particle set's response"));
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
