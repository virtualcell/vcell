package org.vcell.restq.v2.data;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

import jakarta.ws.rs.core.StreamingOutput;
import org.vcell.util.DataAccessException;

/**
 * One stored file streamed to one response, unchanged (docs/api-v2-3d-viewer-data-design.md §4 B1, M1; §6): a FEniCSx
 * bundle file, or a Chombo results' {@code .mesh.hdf5}. Found and measured on a storage worker, within its size cap;
 * its size is reserved in {@code inflight-bytes} (so the D-20 weights apply, design §6), and the reservation is released
 * when the stream ends, however it ends, or at the write deadline. It is never held whole in memory: at most
 * {@link #CHUNK_BYTES} at a time.
 *
 * <p><b>Storage is read only on the data area's storage workers</b> (DM-9; a hard-mounted NFS read cannot be
 * interrupted): the file is opened and measured on a worker, and every chunk is read on a worker
 * ({@link ChunkReader}, with the worker timeout and the secondary-storage permits), never on the response's thread.
 * The file is read through the channel opened when it was measured, so a file replaced since (a manifest the solver
 * rewrites by rename) is still the one measured and tagged; a file truncated in place since ends the body short,
 * which the client sees as a broken response.
 */
public final class FileRead implements AutoCloseable {

    /** The bytes read from storage at a time. */
    static final int CHUNK_BYTES = 256 * 1024;

    /** Reads one chunk of the open file at a position, on a storage worker. */
    @FunctionalInterface
    public interface ChunkReader {
        int read(FileChannel channel, ByteBuffer buffer, long position) throws IOException;
    }

    private final FileChannel channel;
    private final ChunkReader reader;
    private final long size;
    private final String version;
    private final String mediaType;
    private final ByteReservations.Reservation reservation;

    FileRead(FileChannel channel, ChunkReader reader, long size, String version, String mediaType,
             ByteReservations.Reservation reservation) {
        this.channel = channel;
        this.reader = reader;
        this.size = size;
        this.version = version;
        this.mediaType = mediaType;
        this.reservation = reservation;
    }

    /**
     * A {@link ChunkReader} that reads each chunk on {@code workers} (the worker timeout, and a secondary-storage permit
     * when the file is not on primary storage), never on the calling thread.
     */
    static ChunkReader onWorkers(DataStorageWorkers workers, String what, boolean onPrimary) {
        return (channel, buffer, position) -> {
            try {
                return workers.call(what, () -> onPrimary ? channel.read(buffer, position)
                        : workers.onSecondary(what, () -> channel.read(buffer, position)));
            } catch (DataAccessException | RuntimeException e) {
                throw new IOException("could not read " + what + ": " + e.getMessage(), e);
            }
        };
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
            close();
            throw new IOException("this file's response was already written, or its memory released");
        }
        try {
            ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(CHUNK_BYTES, Math.max(1, size)));
            long position = 0;
            while (position < size) {
                if (reservation.isClosed()) {
                    throw new IOException(reservation.expired() ? "the response passed its write deadline"
                            : "the response's memory was released");
                }
                buffer.clear();
                buffer.limit((int) Math.min(buffer.capacity(), size - position));
                int n = reader.read(channel, buffer, position);
                if (n < 0) {
                    throw new IOException("the file ended at " + position + " of the " + size + " bytes measured");
                }
                out.write(buffer.array(), 0, n);
                position += n;
            }
            out.flush();
        } finally {
            close();
        }
    }

    /** Releases the memory reservation and closes the file; idempotent. */
    @Override
    public void close() {
        reservation.close();
        try {
            channel.close();
        } catch (IOException e) {
            // nothing more to read from it
        }
    }
}
