package org.vcell.restq.v2.data;

import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * One element table of a mesh, read by {@link MeshReader} for one response (docs/api-v2-field-values-mesh-design.md
 * §2.1 #5, #6, §2.3): its columns as primitive arrays, its {@code ETag}, and the response's memory reservation.
 *
 * <p><b>The reservation must be released</b> when the response ends, as for {@link FieldRead}: {@link #toArrow}'s stream
 * releases it when it has been written, aborted or failed; the endpoint {@linkplain #close closes} this read when the
 * response completes, whatever its form. The write deadline ({@code vcell.api.data.write-timeout}) releases what is
 * forgotten.
 */
public final class MeshTableRead implements AutoCloseable {

    private final MeshReader.Table table;
    private final String meshId;
    private final String meshVersion;
    private final String tableVersion;
    private final int[] volumeRegions;
    private final MeshMapper.MembraneTable membrane;
    private final ByteReservations.Reservation reservation;
    private final int batchRows;

    MeshTableRead(MeshReader.Table table, String meshId, String meshVersion, String tableVersion, int[] volumeRegions,
                  MeshMapper.MembraneTable membrane, ByteReservations.Reservation reservation, int batchRows) {
        this.table = table;
        this.meshId = meshId;
        this.meshVersion = meshVersion;
        this.tableVersion = tableVersion;
        this.volumeRegions = volumeRegions;
        this.membrane = membrane;
        this.reservation = reservation;
        this.batchRows = batchRows;
    }

    public MeshReader.Table table() {
        return table;
    }

    /** The mesh's version, as the mesh's structure has it (the tables' {@code meshVersion}). */
    public String meshVersion() {
        return meshVersion;
    }

    /** The {@code ETag}: the mesh's version, the table, its columns and the representation (design §5.2). */
    public String tableVersion() {
        return tableVersion;
    }

    /** The number of rows. */
    public int count() {
        return table == MeshReader.Table.VOLUME ? volumeRegions.length : membrane.count();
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

    /** The JSON form of the volume element table; see {@link #startJson}. */
    public MeshVolumeElements toVolumeDto() {
        requireTable(MeshReader.Table.VOLUME);
        startJson();
        return MeshMapper.volumeElementsToDto(volumeRegions, meshId, meshVersion);
    }

    /** The JSON form of the membrane element table, the columns asked for; see {@link #startJson}. */
    public MeshMembraneElements toMembraneDto() {
        requireTable(MeshReader.Table.MEMBRANE);
        startJson();
        return MeshMapper.membraneElementsToDto(membrane, meshId, meshVersion);
    }

    /**
     * The Arrow form: writing it releases the reservation when the stream ends, however it ends, and aborts it before
     * the next batch once the reservation is released. It can be written once.
     */
    public ArrowStream toArrow() {
        ArrowStream stream = table == MeshReader.Table.VOLUME
                ? MeshMapper.volumeElementsToArrow(volumeRegions, meshId, meshVersion, batchRows)
                : MeshMapper.membraneElementsToArrow(membrane, meshId, meshVersion, batchRows);
        return stream.guardedBy(new ReservationGuard(reservation, "this element table's response"));
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }

    /**
     * Building the JSON form counts as the response's writing having started ({@code unwritten-timeout} no longer
     * applies); it is built once.
     *
     * @throws ServiceUnavailableException the reservation was released first (a deadline passed): nothing has been sent
     * @throws IllegalStateException       this read's response was already built or written
     */
    private void startJson() {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                        reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException("this element table's response was already built or written");
        }
    }

    private void requireTable(MeshReader.Table expected) {
        if (table != expected) {
            throw new IllegalStateException("this is the " + table.path() + " table, not " + expected.path());
        }
    }
}
