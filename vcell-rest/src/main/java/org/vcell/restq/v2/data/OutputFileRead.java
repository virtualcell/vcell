package org.vcell.restq.v2.data;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * A file a non-spatial result serves as stored, checked by {@link NonSpatialReader} for one response
 * (docs/api-v2-nonspatial-results-design.md §3.2, NS-3): the file, its {@code ETag}, and the response's memory
 * reservation, which holds only the copy buffer (§5.2: a file is streamed from storage, never loaded whole).
 *
 * <p><b>The reservation must be released</b> when the response ends: {@link #writeTo} releases it when it returns or
 * throws; the endpoint {@linkplain #close closes} this read when the response completes. The write deadline
 * ({@code vcell.api.data.write-timeout}) stops the copy before its next chunk and releases what is forgotten.
 *
 * <p><b>D-20</b> (§5.3): a stream reports its length as the size debit, once, when it starts writing.
 */
public final class OutputFileRead implements AutoCloseable {

    /** The largest copy buffer, which is all a stream holds (and reserves). */
    static final int COPY_BUFFER_BYTES = 64 << 10;

    /** The copy buffer of a file of {@code length} bytes: at most {@value #COPY_BUFFER_BYTES}, at least 1. */
    static int copyBufferBytes(long length) {
        return (int) Math.max(1, Math.min(COPY_BUFFER_BYTES, length));
    }

    private final DatasetStorage.StoredFile file;
    private final String version;
    private final ByteReservations.Reservation reservation;

    OutputFileRead(DatasetStorage.StoredFile file, String version, ByteReservations.Reservation reservation) {
        this.file = file;
        this.version = version;
        this.reservation = reservation;
    }

    /** The {@code ETag}: the file's {@code stat}s and the dataset's job (design §5.5). */
    public String version() {
        return version;
    }

    /** The file's length when it was checked: the most a response writes. */
    public long length() {
        return file.length();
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
     * Copies the file to {@code out}, at most the length it had when it was checked (the {@code ETag}'s), chunk by
     * chunk, stopping before the next chunk once the reservation is released (a write deadline passed); releases the
     * reservation however it ends. It can be written once.
     *
     * @throws IOException the file cannot be read, the client went away, or the reservation was released
     */
    public void writeTo(OutputStream out) throws IOException {
        if (!reservation.start()) {
            reservation.close();
            throw new IOException("this file's response was already written, or its memory released");
        }
        try {
            reservation.share().debitReservedBytes(file.length());
            byte[] buffer = new byte[copyBufferBytes(file.length())];
            long left = file.length();
            try (InputStream in = new FileInputStream(file.file())) {
                while (left > 0) {
                    if (reservation.isClosed()) {
                        throw new IOException(reservation.expired() ? "the response passed its write deadline"
                                : "the response's memory was released");
                    }
                    int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                    if (n < 0) {
                        break;   // the file shrank since it was checked: send what it has
                    }
                    out.write(buffer, 0, n);
                    left -= n;
                }
            }
            out.flush();
        } finally {
            reservation.close();
        }
    }

    /**
     * Fails the request when the reservation was released before the response started (a deadline passed): nothing
     * has been sent.
     */
    void requireHeld() {
        if (reservation.isClosed()) {
            throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                    reservation.retryAfterSeconds(), null);
        }
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
