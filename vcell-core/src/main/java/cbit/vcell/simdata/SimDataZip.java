package cbit.vcell.simdata;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.archivers.zip.ZipMethod;

/**
 * A results zip ({@code SimID_..._00.zip}) opened for reading values at known offsets, as the solver writes it: one
 * stored (uncompressed) {@code .sim} entry per saved time.
 *
 * <p>Two things {@link ZipFile}'s defaults cost on large results, which this avoids
 * (docs/api-v2-time-series-design.md §7.3):
 * <ul>
 * <li><b>Every local header read on open.</b> {@code new ZipFile(file)} reads the local file header of every entry in
 * the archive, one random read each, before any entry is used. A zip of a few hundred saved times on network storage
 * took seconds to open cold. Here the local headers are ignored at open, and an entry's own header is read only when
 * the entry is (commons-compress resolves its data offset lazily).</li>
 * <li><b>A skip that reads.</b> A stored entry's stream from {@link ZipFile#getInputStream} does not override
 * {@link InputStream#skip}, so skipping to a variable's block, or to an element inside it, reads (and discards) every
 * byte before it: a time series of three points of the second variable of a 10-million-element mesh read 80 MB per
 * saved time. Here a stored entry's skip moves the read position; only the bytes asked for are read.</li>
 * </ul>
 * Compressed entries (none are written by the solvers) are read through {@link ZipFile#getInputStream} as before.
 */
public final class SimDataZip implements Closeable {

    /**
     * Bytes read through stored entries' streams by the current thread; for tests of what a read touches (per thread:
     * test classes run concurrently).
     */
    static final ThreadLocal<long[]> BYTES_READ = ThreadLocal.withInitial(() -> new long[1]);

    private final FileChannel channel;
    private final ZipFile zip;

    private SimDataZip(FileChannel channel, ZipFile zip) {
        this.channel = channel;
        this.zip = zip;
    }

    /**
     * Opens {@code file}, with {@link DataSet#openZipFile}'s retry of a {@link java.util.zip.ZipException} (which
     * commons-compress wraps in a plain IOException, so in practice a zip that does not open fails at once, as before).
     */
    public static SimDataZip open(File file) throws IOException {
        for (int attempt = 1; ; attempt++) {
            FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.READ);
            try {
                ZipFile zip = new ZipFile(channel, file.getAbsolutePath(), "UTF8", true, true);
                return new SimDataZip(channel, zip);
            } catch (java.util.zip.ZipException e) {
                channel.close();
                if (attempt >= DataSet.ZIP_OPEN_ATTEMPTS) {
                    throw e;
                }
                DataSet.pauseBeforeZipRetry(file);
            } catch (IOException | RuntimeException | Error e) {
                channel.close();
                throw e;
            }
        }
    }

    /** A {@link ZipFile} of {@code file} that does not read every entry's local header when it opens. */
    static ZipFile openZipFile(File file) throws IOException {
        return new ZipFile(file, "UTF8", true, true);
    }

    public ZipArchiveEntry getEntry(String name) {
        return zip.getEntry(name);
    }

    /**
     * The entry's bytes, unbuffered: for a stored entry a stream whose {@link InputStream#skip} moves the position
     * without reading; otherwise {@link ZipFile#getInputStream}. Wrap it in a {@link java.io.BufferedInputStream}.
     */
    public InputStream getInputStream(ZipArchiveEntry entry) throws IOException {
        InputStream library = zip.getInputStream(entry);   // also resolves the entry's data offset from its local header
        if (ZipMethod.getMethodByCode(entry.getMethod()) != ZipMethod.STORED
                || entry.getDataOffset() < 0 || entry.getCompressedSize() < 0) {
            return library;
        }
        library.close();
        return new StoredEntryStream(channel, entry.getDataOffset(), entry.getCompressedSize());
    }

    @Override
    public void close() throws IOException {
        zip.close();   // closes the channel
    }

    /** The bytes {@code [start, start + length)} of the archive, read at a position that a skip moves. */
    private static final class StoredEntryStream extends InputStream {
        private final FileChannel channel;
        private final long end;
        private long position;

        StoredEntryStream(FileChannel channel, long start, long length) {
            this.channel = channel;
            this.position = start;
            this.end = start + length;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n <= 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (position >= end) {
                return -1;
            }
            int want = (int) Math.min(len, end - position);
            int n = channel.read(ByteBuffer.wrap(b, off, want), position);
            if (n > 0) {
                position += n;
                BYTES_READ.get()[0] += n;
            }
            return n;
        }

        @Override
        public long skip(long n) {
            if (n <= 0) {
                return 0;
            }
            long skipped = Math.min(n, end - position);
            position += skipped;
            return skipped;
        }

        @Override
        public int available() {
            return (int) Math.min(Integer.MAX_VALUE, end - position);
        }
    }
}
