package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A streamed file (docs/api-v2-nonspatial-results-design.md §5.2, §5.3): it holds only its copy buffer, reports its
 * length as the D-20 size debit once, writes at most the length it was checked at, releases its reservation however it
 * ends, and stops once the reservation is released.
 */
@Tag("Fast")
public class OutputFileReadTest {

    @TempDir
    Path dir;

    /** A share that records its debits. */
    static final class RecordingShare implements DataShare {
        final List<Long> debits = new ArrayList<>();

        @Override
        public boolean anonymous() {
            return true;
        }

        @Override
        public void debitReservedBytes(long bytes) {
            debits.add(bytes);
        }
    }

    private OutputFileRead read(File f, long length, RecordingShare share, ByteReservations reservations) {
        ByteReservations.Reservation r = reservations.open("test", share);
        r.resize(OutputFileRead.copyBufferBytes(length));
        return new OutputFileRead(new DatasetStorage.StoredFile(f, "fp", length), "v", r);
    }

    @Test
    public void aStreamDebitsItsLengthOnceAndReleasesItsReservation() throws Exception {
        byte[] content = new byte[200_000];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) ('a' + i % 26);
        }
        File f = Files.write(dir.resolve("viewer.txt"), content).toFile();
        RecordingShare share = new RecordingShare();
        ByteReservations reservations = new ByteReservations(1L << 20, 1L << 20, Duration.ofMinutes(5),
                Duration.ofSeconds(60), 10, 5);
        OutputFileRead read = read(f, content.length, share, reservations);
        assertEquals(OutputFileRead.COPY_BUFFER_BYTES, reservations.reservedBytes(), "the copy buffer only");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        read.writeTo(out);
        assertArrayEquals(content, out.toByteArray());
        assertTrue(read.released());
        assertEquals(0, reservations.reservedBytes());
        // the reservation's own debit (its most bytes, the buffer) and the stream's length (D-20 §5.3)
        assertTrue(share.debits.contains((long) content.length), "the length is debited: " + share.debits);
        assertThrows(IOException.class, () -> read.writeTo(new ByteArrayOutputStream()), "written once");
    }

    @Test
    public void aStreamWritesAtMostTheLengthItWasCheckedAt() throws Exception {
        File f = Files.writeString(dir.resolve("grown.txt"), "0123456789-grown-since").toFile();
        RecordingShare share = new RecordingShare();
        ByteReservations reservations = new ByteReservations(1L << 20, Duration.ofMinutes(5), 10);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        read(f, 10, share, reservations).writeTo(out);
        assertEquals("0123456789", out.toString());
    }

    @Test
    public void aReleasedReservationStopsTheStream() throws Exception {
        File f = Files.write(dir.resolve("big.txt"), new byte[300_000]).toFile();
        ByteReservations reservations = new ByteReservations(1L << 20, Duration.ofMinutes(5), 10);
        OutputFileRead read = read(f, 300_000, new RecordingShare(), reservations);
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public synchronized void write(byte[] b, int off, int len) {
                super.write(b, off, len);
                read.close();   // the write deadline passed after the first chunk
            }
        };
        assertThrows(IOException.class, () -> read.writeTo(out));
        assertEquals(OutputFileRead.COPY_BUFFER_BYTES, out.size(), "stopped before the next chunk");
        assertEquals(0, reservations.reservedBytes());
    }
}
