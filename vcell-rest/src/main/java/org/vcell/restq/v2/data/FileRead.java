package org.vcell.restq.v2.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import jakarta.ws.rs.core.StreamingOutput;

/**
 * One stored file streamed to one response, unchanged (docs/api-v2-3d-viewer-data-design.md §4 B1, M1; §6): a FEniCSx
 * bundle file, or a Chombo results' {@code .mesh.hdf5}. Found and measured on a storage worker, within its size cap;
 * its size is reserved in {@code inflight-bytes} (so the D-20 weights apply, design §6), and the reservation is released
 * when the stream ends, however it ends, or at the write deadline. It is never held whole in memory: at most
 * {@link #CHUNK_BYTES} at a time, and at most the size measured (a file that grew since sends its first bytes, as a
 * bundle's manifest that the solver rewrites; a file that shrank sends what it has).
 */
public final class FileRead implements AutoCloseable {

    /** The bytes read from storage at a time. */
    static final int CHUNK_BYTES = 256 * 1024;

    private final Path file;
    private final long size;
    private final String version;
    private final String mediaType;
    private final ByteReservations.Reservation reservation;

    FileRead(Path file, long size, String version, String mediaType, ByteReservations.Reservation reservation) {
        this.file = file;
        this.size = size;
        this.version = version;
        this.mediaType = mediaType;
        this.reservation = reservation;
    }

    /** The {@code ETag}: the file's path, size and modification time. */
    public String version() {
        return version;
    }

    /** The size measured before the read. */
    public long size() {
        return size;
    }

    /** The response's media type. */
    public String mediaType() {
        return mediaType;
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
     * The body: the file's bytes, at most {@link #size}, written once; the reservation released when it ends, and the
     * stream stopped before its next chunk once the reservation is released (a deadline passed).
     */
    public StreamingOutput body() {
        return out -> write(out);
    }

    private void write(OutputStream out) throws IOException {
        if (!reservation.start()) {
            reservation.close();
            throw new IOException("this file's response was already written, or its memory released");
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[(int) Math.min(CHUNK_BYTES, Math.max(1, size))];
            long left = size;
            while (left > 0) {
                if (reservation.isClosed()) {
                    throw new IOException(reservation.expired() ? "the response passed its write deadline"
                            : "the response's memory was released");
                }
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (n < 0) {
                    break;
                }
                out.write(buffer, 0, n);
                left -= n;
            }
            out.flush();
        } finally {
            reservation.close();
        }
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
