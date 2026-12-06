package org.vcell.restq.v2.data;

import java.util.Map;

import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * An NFSim run's species list, read by {@link NonSpatialReader} for one response
 * (docs/api-v2-nonspatial-results-design.md §3.3): the map as RPC reads it, its {@code ETag}, and the response's memory
 * reservation, which the endpoint releases when the response completes.
 */
public final class NfsimSpeciesRead implements AutoCloseable {

    private final Map<String, Integer> species;
    private final String version;
    private final ByteReservations.Reservation reservation;

    NfsimSpeciesRead(Map<String, Integer> species, String version, ByteReservations.Reservation reservation) {
        this.species = species;
        this.version = version;
        this.reservation = reservation;
    }

    /** The {@code ETag}: the {@code .species} file's {@code stat}s and the dataset's job (design §5.5). */
    public String version() {
        return version;
    }

    /** The number of species. */
    public int count() {
        return species.size();
    }

    /** True once the memory reservation is released. */
    public boolean released() {
        return reservation.isClosed();
    }

    /**
     * The JSON form, built once; building it counts as the response's writing having started.
     *
     * @throws ServiceUnavailableException the reservation was released first (a deadline passed): nothing has been sent
     */
    public NfsimSpecies toDto() {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                        reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException("this species list's response was already built");
        }
        return NfsimSpeciesMapper.toDto(species, version);
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
