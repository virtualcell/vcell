package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A streamed stored file (docs/api-v2-3d-viewer-data-design.md §4 B1, M1): every chunk is read on the storage workers,
 * never on the response's thread (a hard-mounted NFS read cannot be interrupted, DM-9); the file measured is the one
 * sent, even if it is replaced meanwhile; the reservation is released when the body ends.
 */
@Tag("Fast")
public class FileReadTest {

    @TempDir
    Path root;

    @Test
    public void chunksAreReadOnTheStorageWorkersAndTheMeasuredFileIsSent() throws Exception {
        byte[] content = new byte[FileRead.CHUNK_BYTES * 2 + 17];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) i;
        }
        Path file = Files.write(root.resolve(".zattrs"), content);
        DataStorageWorkers workers = new DataStorageWorkers(2, 1, Duration.ofSeconds(5), 30);
        ByteReservations reservations = new ByteReservations(1L << 30, Duration.ofMinutes(5), 10);
        try {
            Set<String> threads = ConcurrentHashMap.newKeySet();
            FileRead.ChunkReader onWorkers = FileRead.onWorkers(workers, "test", true);
            FileRead.ChunkReader recorded = (channel, buffer, position) -> {
                int n = onWorkers.read(channel, buffer, position);
                return n;
            };
            FileChannel channel = FileChannel.open(file, StandardOpenOption.READ);
            ByteReservations.Reservation reservation = reservations.open("test");
            reservation.resize(content.length);
            FileRead read = new FileRead(channel, (c, b, p) -> {
                threads.add(Thread.currentThread().getName());   // the response's thread calls the reader...
                try {
                    return workers.call("test", () -> {
                        threads.add("worker:" + Thread.currentThread().getName());   // ...which reads on a worker
                        return c.read(b, p);
                    });
                } catch (org.vcell.util.DataAccessException e) {
                    throw new java.io.IOException(e);
                }
            }, content.length, "v", "application/json", reservation);
            // replaced by rename after it was measured: the measured file is still the one sent
            Path replacement = Files.write(root.resolve("new"), new byte[]{1, 2, 3});
            Files.move(replacement, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            read.body().write(out);
            assertArrayEquals(content, out.toByteArray());
            assertTrue(threads.stream().anyMatch(t -> t.startsWith("worker:") && t.contains("storage")), threads.toString());
            assertTrue(read.released(), "released when the body ends");
            assertFalse(channel.isOpen(), "the file is closed");
            assertEquals(0, reservations.reservedBytes());
            // and the production reader reads too
            FileChannel again = FileChannel.open(file, StandardOpenOption.READ);
            assertEquals(3, recorded.read(again, java.nio.ByteBuffer.allocate(10), 0));
            again.close();
        } finally {
            workers.close();
        }
    }
}
