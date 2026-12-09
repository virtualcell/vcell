package org.vcell.restq.v2.data;

import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.vis.io.VtuFileContainer;

/**
 * The VTU meshes of one saved time, read by {@link VtuReader} for one response (docs/api-v2-3d-viewer-data-design.md
 * §4 V2): the container RPC {@code getEmptyVtuMeshFiles} answers, its {@code meshVersion} (the {@code ETag}), and the
 * response's memory reservation, released as {@link FieldRead}'s is: when the Arrow stream ends, or when the endpoint
 * {@linkplain #close closes} this read at the response's end, or at the write deadline.
 */
public final class VtuMeshRead implements AutoCloseable {

    private final VtuFileContainer container;
    private final int timeIndex;
    private final String meshVersion;
    private final boolean generated;
    private final ByteReservations.Reservation reservation;

    VtuMeshRead(VtuFileContainer container, int timeIndex, String meshVersion, boolean generated,
                ByteReservations.Reservation reservation) {
        this.container = container;
        this.timeIndex = timeIndex;
        this.meshVersion = meshVersion;
        this.generated = generated;
        this.reservation = reservation;
    }

    /** The {@code ETag}. */
    public String meshVersion() {
        return meshVersion;
    }

    /** The container, as RPC answers it. */
    public VtuFileContainer container() {
        return container;
    }

    /** Whether this read wrote the VTU files into the scratch directory (telemetry), or found them there. */
    public boolean generated() {
        return generated;
    }

    /** True once the memory reservation is released. */
    public boolean released() {
        return reservation.isClosed();
    }

    /** Called with the response's connection-closing action: run if the write deadline passes first. */
    public void onWriteDeadline(Runnable closeConnection) {
        reservation.onExpiry(closeConnection);
    }

    /** The JSON form (the files in base64); built once, counting as the response's writing having started. */
    public org.vcell.api.dto.data.VtuMeshes toDto() {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new org.vcell.restq.v2.problems.ServiceUnavailableException("The server released this read's "
                        + "memory before answering. Try again.", reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException("these VTU meshes' response was already built or written");
        }
        return VtuMapper.meshesToDto(container, timeIndex, meshVersion);
    }

    /** The Arrow table (VD-3): writing it releases the reservation when the stream ends; it can be written once. */
    public ArrowStream toArrow() {
        return VtuMapper.meshesToArrow(container, timeIndex, meshVersion)
                .guardedBy(new ReservationGuard(reservation, "these VTU meshes' response"));
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
