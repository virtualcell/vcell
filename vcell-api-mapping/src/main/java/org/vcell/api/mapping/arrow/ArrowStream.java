package org.vcell.api.mapping.arrow;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.arrow.memory.BufferAllocator;
import org.apache.arrow.memory.OutOfMemoryException;
import org.apache.arrow.memory.RootAllocator;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.VarCharVector;
import org.apache.arrow.vector.VectorSchemaRoot;
import org.apache.arrow.vector.dictionary.Dictionary;
import org.apache.arrow.vector.dictionary.DictionaryProvider;
import org.apache.arrow.vector.ipc.ArrowStreamReader;
import org.apache.arrow.vector.ipc.ArrowStreamWriter;
import org.apache.arrow.vector.types.FloatingPointPrecision;
import org.apache.arrow.vector.types.pojo.ArrowType;
import org.apache.arrow.vector.types.pojo.DictionaryEncoding;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.FieldType;
import org.apache.arrow.vector.types.pojo.Schema;

/**
 * An Apache Arrow IPC stream ({@value #MEDIA_TYPE}): the binary form of an {@code /api/v2} bulk array
 * (docs/api-v2-field-values-mesh-design.md §2.3, FM-1). A schema, the number of rows the stream will carry, and a
 * producer that fills the stream's record batches one at a time; {@link #writeTo} writes each batch to the output as
 * soon as it is filled and flushes, so a large result is never encoded whole in memory (§4.3).
 *
 * <p>It lives in vcell-api-mapping, with no JAX-RS dependency, so that vcell-rest (through its {@code MessageBodyWriter}
 * adapter) and the desktop's local viewer server write identical bytes (docs/api-v2-hosted-viewer-design.md §6.1).
 *
 * <p>The format: no Arrow buffer compression (HTTP's {@code Content-Encoding} compresses instead, FM-1); little-endian,
 * as written by every platform VCell runs on (style guide §2.5 rule 6); missing values in Arrow's validity bitmap, never
 * as NaN or a sentinel (style §2.3). A result may span several record batches; a reader reads until the stream ends.
 *
 * <p><b>Truncation.</b> Arrow readers (Java's and pyarrow's) take a clean end of input at a message boundary for the
 * end of the stream, so an HTTP hop that closes a response cleanly after an upstream abort would deliver a short
 * result that reads as complete. Every stream therefore carries its row count in the schema metadata
 * ({@value #ROW_COUNT_KEY}), and every reader must check it: {@link #read} does, and throws
 * {@link ShortArrowStreamException} when the stream ended short. The writer also refuses to end a stream whose
 * producer wrote a different number of rows, and writes the end-of-stream marker only after the producer succeeds.
 *
 * <p><b>Memory.</b> Arrow's buffers are off-heap (arrow-memory-unsafe), outside both the heap and
 * {@code MaxDirectMemorySize}, so every stream allocates from one root allocator with a limit ({@link #setMaxBytes},
 * {@value #DEFAULT_MAX_BYTES} bytes by default). An allocation over it is an {@link ArrowMemoryExhaustedException}.
 *
 * <p><b>Availability.</b> Arrow needs {@code --add-opens=java.base/java.nio=ALL-UNNAMED} (FM-16). The allocator is
 * created on first use, not when this class loads, and {@link #available()} reports whether Arrow works in this JVM, so
 * a client started without the option can fall back to JSON (design §6.1) instead of failing.
 */
public final class ArrowStream {

    /** The media type of an Arrow IPC stream (IANA registered). */
    public static final String MEDIA_TYPE = "application/vnd.apache.arrow.stream";

    /** Values per record batch of a bulk column (design §4.3: "record-batch chunks of 1 M values"). */
    public static final int DEFAULT_BATCH_VALUES = 1 << 20;

    /** Schema metadata key: the total number of rows (values, for one column) in the stream, as a decimal. */
    public static final String ROW_COUNT_KEY = "vcell.rowCount";

    /** Schema metadata key: the most rows a record batch of the stream holds, as a decimal. */
    public static final String BATCH_ROWS_KEY = "vcell.batchRows";

    /** Default limit of all Arrow memory in this JVM: 256 MB. */
    public static final long DEFAULT_MAX_BYTES = 256L << 20;

    private static volatile long maxBytes = DEFAULT_MAX_BYTES;
    private static RootAllocator rootAllocator;   // guarded by ArrowStream.class
    private static Boolean available;             // guarded by ArrowStream.class

    /** Writes the root's current contents as the next record batch, and flushes it to the output. */
    @FunctionalInterface
    public interface BatchSink {
        void writeBatch(int rowCount) throws IOException;
    }

    /**
     * Fills the stream: for each batch, fills the vectors of {@code root} (allocating them as needed) and calls
     * {@link BatchSink#writeBatch}. The batches' row counts must add up to the stream's row count.
     */
    @FunctionalInterface
    public interface BatchProducer {
        void produce(VectorSchemaRoot root, BatchSink sink) throws IOException;
    }

    /**
     * Watches a stream while {@link #writeTo} writes it (vcell-rest: the field's memory reservation and its write
     * deadline, docs/api-v2-field-values-mesh-design.md §4.3).
     */
    public interface WriteGuard {
        /**
         * Called when {@link #writeTo} starts, before anything is allocated or written; throwing refuses the write (a
         * stream already written, or whose memory was released).
         */
        default void started() throws IOException {
        }

        /** Called before each record batch is written; throwing aborts the stream, unterminated. */
        void beforeBatch() throws IOException;

        /**
         * Called once when {@link #writeTo} returns or throws after {@link #started} accepted it; {@code complete} when
         * the whole stream was written.
         */
        void finished(boolean complete);
    }

    /** Receives each record batch {@link #read} reads; the root's vectors are valid only during the call. */
    @FunctionalInterface
    public interface BatchConsumer {
        void accept(VectorSchemaRoot batch) throws IOException;
    }

    /**
     * Receives each record batch {@link #readWithDictionaries} reads, with the stream's dictionaries (a
     * dictionary-encoded column's vector holds indexes into its dictionary, {@link #dictionaryValues}); both are valid
     * only during the call.
     */
    @FunctionalInterface
    public interface DictionaryBatchConsumer {
        void accept(VectorSchemaRoot batch, DictionaryProvider dictionaries) throws IOException;
    }

    /**
     * The values of a dictionary-encoded string column ({@link #dictionaryField}): written once, before the first
     * record batch; the column's int32 indexes point into {@code values}.
     */
    public record StringDictionary(long id, List<String> values) {
        public StringDictionary {
            values = List.copyOf(values);
        }
    }

    private final Schema schema;
    private final long rowCount;
    private final List<StringDictionary> dictionaries;
    private final BatchProducer producer;
    private final WriteGuard guard;

    /** A stream of {@code rowCount} rows; {@value #ROW_COUNT_KEY} is added to the schema's metadata. */
    public ArrowStream(Schema schema, long rowCount, BatchProducer producer) {
        this(schema, rowCount, List.of(), producer, null);
    }

    /**
     * A stream of {@code rowCount} rows whose dictionary-encoded columns ({@link #dictionaryField}) index into
     * {@code dictionaries}, one per dictionary id the schema uses.
     */
    public ArrowStream(Schema schema, long rowCount, List<StringDictionary> dictionaries, BatchProducer producer) {
        this(schema, rowCount, dictionaries, producer, null);
    }

    private ArrowStream(Schema schema, long rowCount, List<StringDictionary> dictionaries, BatchProducer producer,
                        WriteGuard guard) {
        Objects.requireNonNull(schema, "schema");
        if (rowCount < 0) {
            throw new IllegalArgumentException("rowCount must not be negative: " + rowCount);
        }
        Map<String, String> metadata = new HashMap<>();
        if (schema.getCustomMetadata() != null) {
            metadata.putAll(schema.getCustomMetadata());
        }
        metadata.put(ROW_COUNT_KEY, Long.toString(rowCount));
        this.schema = new Schema(schema.getFields(), metadata);
        this.rowCount = rowCount;
        this.dictionaries = List.copyOf(dictionaries);
        this.producer = Objects.requireNonNull(producer, "producer");
        this.guard = guard;
    }

    /**
     * The same stream, watched by {@code guard} while it is written: {@link WriteGuard#beforeBatch} before each batch,
     * {@link WriteGuard#finished} once at the end, whether the stream completed, failed or was never fully written.
     * Replaces any guard this stream had.
     */
    public ArrowStream guardedBy(WriteGuard guard) {
        return new ArrowStream(schema, rowCount, dictionaries, producer, Objects.requireNonNull(guard, "guard"));
    }

    public Schema schema() {
        return schema;
    }

    public long rowCount() {
        return rowCount;
    }

    // ------------------------------------------------------------------ the allocator

    /**
     * Sets the limit of all Arrow memory in this JVM (vcell-rest: {@code vcell.api.data.arrow-max-bytes}). Applies to the
     * allocator now if it exists, and when it is created otherwise.
     */
    public static synchronized void setMaxBytes(long bytes) {
        if (bytes < 1) {
            throw new IllegalArgumentException("the Arrow memory limit must be positive: " + bytes);
        }
        maxBytes = bytes;
        if (rootAllocator != null) {
            rootAllocator.setLimit(bytes);
        }
    }

    /** The limit of all Arrow memory in this JVM. */
    public static long maxBytes() {
        return maxBytes;
    }

    /**
     * Whether Arrow works in this JVM: false when it was started without
     * {@code --add-opens=java.base/java.nio=ALL-UNNAMED} (or Arrow's memory module cannot initialise for another
     * reason). Decided once, on the first call, without throwing.
     */
    public static synchronized boolean available() {
        if (available == null) {
            try {
                root();
            } catch (ArrowUnavailableException e) {
                // recorded by root()
            }
        }
        return available;
    }

    /** The root allocator, created on first use. */
    private static synchronized BufferAllocator root() {
        if (rootAllocator != null) {
            return rootAllocator;
        }
        if (Boolean.FALSE.equals(available)) {
            throw new ArrowUnavailableException(null);
        }
        try {
            RootAllocator created = new RootAllocator(maxBytes);
            // what the IPC path does: wrap an Arrow buffer as a java.nio buffer, which needs the private
            // DirectByteBuffer constructor and so fails here, not mid-stream, without --add-opens
            try (org.apache.arrow.memory.ArrowBuf probe = created.buffer(8)) {
                probe.nioBuffer(0, 8);
            }
            rootAllocator = created;
            available = true;
            return created;
        } catch (Throwable t) {   // UnsupportedOperationException, ExceptionInInitializerError, NoClassDefFoundError
            available = false;
            throw new ArrowUnavailableException(t);
        }
    }

    /** Bytes currently allocated by all Arrow streams in this JVM: zero when none is being written or read. */
    public static synchronized long allocatedBytes() {
        return rootAllocator == null ? 0 : rootAllocator.getAllocatedMemory();
    }

    // ------------------------------------------------------------------ writing

    /**
     * Writes the whole stream to {@code out}: the schema, each batch as the producer fills it (flushed after each), and
     * the end-of-stream marker. {@code out} is flushed, not closed. If the producer throws, or writes a different number
     * of rows than {@link #rowCount()}, the stream is left without its end-of-stream marker and an exception
     * propagates. An allocation over the memory limit is an {@link ArrowMemoryExhaustedException}, which says whether
     * anything had been flushed to {@code out} yet.
     */
    public void writeTo(OutputStream out) throws IOException {
        boolean[] discard = {false};
        OutputStream target = new FilterOutputStream(out) {
            @Override
            public void write(int b) throws IOException {
                if (!discard[0]) {
                    out.write(b);
                }
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                if (!discard[0]) {
                    out.write(b, off, len);
                }
            }

            @Override
            public void close() {
                // the caller owns the output: the channel must not close it
            }
        };
        long[] rowsWritten = {0};
        boolean[] flushed = {false};
        boolean complete = false;
        if (guard != null) {
            guard.started();   // a refused write is not this stream's: the guard is not told it finished
        }
        try (BufferAllocator allocator = root().newChildAllocator("arrow-stream", 0, Long.MAX_VALUE);
             VectorSchemaRoot root = VectorSchemaRoot.create(schema, allocator);
             Dictionaries provider = new Dictionaries(dictionaries, allocator)) {
            ArrowStreamWriter writer = new ArrowStreamWriter(root, dictionaries.isEmpty() ? null : provider.map,
                    Channels.newChannel(target));
            try {
                writer.start();
                producer.produce(root, rows -> {
                    if (guard != null) {
                        guard.beforeBatch();
                    }
                    root.setRowCount(rows);
                    writer.writeBatch();
                    out.flush();
                    flushed[0] = true;
                    rowsWritten[0] += rows;
                });
                if (rowsWritten[0] != rowCount) {
                    throw new IOException("the producer wrote " + rowsWritten[0] + " rows, not the " + rowCount + " declared");
                }
                writer.end();
                out.flush();
                complete = true;
            } finally {
                // Closed before the allocator: the writer keeps a copy of each dictionary it wrote, in that allocator.
                // Closing it ends the stream and closes the channel; neither may reach the caller's output: the
                // channel's close does not close it, and a stream that failed stays without its end-of-stream marker
                // (the output discards what closing writes).
                discard[0] = !complete;
                try {
                    writer.close();
                } catch (RuntimeException e) {
                    if (complete) {
                        throw e;
                    }
                    // the stream already failed; that failure propagates
                }
            }
        } catch (OutOfMemoryException e) {
            throw new ArrowMemoryExhaustedException(maxBytes, flushed[0], e);
        } finally {
            if (guard != null) {
                guard.finished(complete);
            }
        }
    }

    /**
     * A one-column stream of float64 values, {@code batchValues} per record batch (at least one batch, empty for no
     * values): the shape of a field's values (design §2.3). {@code missing} marks values that are missing (null in the
     * validity bitmap), or is null for none. NaN and ±Infinity are written as themselves. {@code metadata} is the
     * schema's (the {@code vcell.*} keys); may be null. {@value #ROW_COUNT_KEY} and {@value #BATCH_ROWS_KEY} are added.
     */
    public static ArrowStream float64Column(String column, double[] values, BitSet missing, Map<String, String> metadata,
                                            int batchValues) {
        Objects.requireNonNull(values, "values");
        if (batchValues < 1) {
            throw new IllegalArgumentException("batchValues must be positive: " + batchValues);
        }
        Map<String, String> md = new HashMap<>();
        if (metadata != null) {
            md.putAll(metadata);
        }
        md.put(BATCH_ROWS_KEY, Integer.toString(batchValues));
        Schema schema = new Schema(List.of(float64Field(column)), md);
        return new ArrowStream(schema, values.length, (root, sink) -> {
            Float8Vector vector = (Float8Vector) root.getVector(0);
            // one buffer for every batch: each batch sets every slot, a missing one to 0.0 and null. Arrow leaves a null
            // slot's value undefined, but setNull alone kept the previous batch's value there, which no reader sees
            // and gzip has to carry (a field with many missing values compressed to twice RPC's bytes, FM §7.4)
            vector.allocateNew(Math.min(batchValues, values.length));
            int offset = 0;
            do {
                int n = Math.min(batchValues, values.length - offset);
                for (int i = 0; i < n; i++) {
                    if (missing != null && missing.get(offset + i)) {
                        vector.set(i, 0.0);
                        vector.setNull(i);
                    } else {
                        vector.set(i, values[offset + i]);
                    }
                }
                vector.setValueCount(n);
                sink.writeBatch(n);
                offset += n;
            } while (offset < values.length);
        });
    }

    /** A nullable float64 column. */
    public static Field float64Field(String column) {
        return new Field(column, FieldType.nullable(new ArrowType.FloatingPoint(FloatingPointPrecision.DOUBLE)), null);
    }

    /** A non-nullable int32 column (an element table's index columns, docs/api-v2-field-values-mesh-design.md §2.3). */
    public static Field int32Field(String column) {
        return new Field(column, FieldType.notNullable(new ArrowType.Int(32, true)), null);
    }

    /** A non-nullable float64 column: values that are never missing (particle positions, design §2.3). */
    public static Field float64NonNullField(String column) {
        return new Field(column, FieldType.notNullable(new ArrowType.FloatingPoint(FloatingPointPrecision.DOUBLE)), null);
    }

    /** The index type of a dictionary-encoded column: int32. */
    private static final ArrowType.Int INDEX_TYPE = new ArrowType.Int(32, true);

    /**
     * A non-nullable dictionary-encoded string column: its vector holds int32 indexes into the stream's
     * {@link StringDictionary} of id {@code dictionaryId} (a particle table's {@code species}, design §2.3).
     */
    public static Field dictionaryField(String column, long dictionaryId) {
        return new Field(column, new FieldType(false, INDEX_TYPE, new DictionaryEncoding(dictionaryId, false, INDEX_TYPE)),
                null);
    }

    /**
     * The values of the dictionary of a dictionary-encoded string column, from the dictionaries
     * {@link #readWithDictionaries} hands its consumer.
     *
     * @throws IOException the column is not dictionary-encoded, or the stream has no such dictionary of strings
     */
    public static List<String> dictionaryValues(Field column, DictionaryProvider dictionaries) throws IOException {
        DictionaryEncoding encoding = column.getDictionary();
        Dictionary dictionary = encoding == null ? null : dictionaries.lookup(encoding.getId());
        if (dictionary == null || !(dictionary.getVector() instanceof VarCharVector values)) {
            throw new IOException("the column " + column.getName() + " is not a dictionary-encoded string column");
        }
        List<String> out = new java.util.ArrayList<>(values.getValueCount());
        for (int i = 0; i < values.getValueCount(); i++) {
            if (values.isNull(i)) {
                throw new IOException("the dictionary of " + column.getName() + " has a null value");
            }
            out.add(new String(values.get(i), java.nio.charset.StandardCharsets.UTF_8));
        }
        return out;
    }

    /** A stream's dictionaries as vectors of its allocator, closed with the stream. */
    private static final class Dictionaries implements AutoCloseable {
        final DictionaryProvider.MapDictionaryProvider map = new DictionaryProvider.MapDictionaryProvider();
        private final List<VarCharVector> vectors = new java.util.ArrayList<>();

        Dictionaries(List<StringDictionary> dictionaries, BufferAllocator allocator) {
            try {
                for (StringDictionary d : dictionaries) {
                    VarCharVector values = new VarCharVector("dictionary-" + d.id(), allocator);
                    vectors.add(values);
                    values.allocateNew(d.values().size());
                    for (int i = 0; i < d.values().size(); i++) {
                        values.setSafe(i, d.values().get(i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    values.setValueCount(d.values().size());
                    map.put(new Dictionary(values, new DictionaryEncoding(d.id(), false, INDEX_TYPE)));
                }
            } catch (RuntimeException e) {
                close();
                throw e;
            }
        }

        @Override
        public void close() {
            vectors.forEach(VarCharVector::close);
        }
    }

    // ------------------------------------------------------------------ reading

    /**
     * Reads a whole stream, handing each record batch to {@code consumer}, and checks it is complete: the schema must
     * carry {@value #ROW_COUNT_KEY}, and the batches must add up to exactly that many rows. Every {@code /api/v2} Arrow
     * consumer reads through this (or checks the same way, as pyvcell must), because a stream cut cleanly at a batch
     * boundary otherwise reads as a complete, shorter result. Returns the schema. Does not close {@code in}.
     *
     * @throws ShortArrowStreamException the stream ended before (or ran past) its declared row count
     * @throws IOException                the stream is malformed, lacks the row count, or could not be read
     */
    public static Schema read(InputStream in, BatchConsumer consumer) throws IOException {
        return readWithDictionaries(in, (batch, dictionaries) -> consumer.accept(batch));
    }

    /**
     * {@link #read}, handing each record batch to {@code consumer} together with the stream's dictionaries, for a
     * stream with dictionary-encoded columns ({@link #dictionaryValues}). The same checks.
     */
    public static Schema readWithDictionaries(InputStream in, DictionaryBatchConsumer consumer) throws IOException {
        try (BufferAllocator allocator = root().newChildAllocator("arrow-read", 0, Long.MAX_VALUE);
             ArrowStreamReader reader = new ArrowStreamReader(new FilterInputStreamNoClose(in), allocator)) {
            VectorSchemaRoot root = reader.getVectorSchemaRoot();
            Schema schema = root.getSchema();
            long expected = declaredRowCount(schema);
            long rows = 0;
            while (reader.loadNextBatch()) {
                rows += root.getRowCount();
                if (rows > expected) {
                    throw new ShortArrowStreamException(expected, rows);
                }
                consumer.accept(root, reader);
            }
            if (rows != expected) {
                throw new ShortArrowStreamException(expected, rows);
            }
            return schema;
        } catch (OutOfMemoryException e) {
            throw new ArrowMemoryExhaustedException(maxBytes, false, e);
        }
    }

    /** The {@value #ROW_COUNT_KEY} of a schema. */
    static long declaredRowCount(Schema schema) throws IOException {
        String declared = schema.getCustomMetadata() == null ? null : schema.getCustomMetadata().get(ROW_COUNT_KEY);
        if (declared == null) {
            throw new IOException("the Arrow stream does not declare " + ROW_COUNT_KEY + "; it cannot be checked for truncation");
        }
        try {
            long n = Long.parseLong(declared);
            if (n < 0) {
                throw new NumberFormatException();
            }
            return n;
        } catch (NumberFormatException e) {
            throw new IOException("the Arrow stream's " + ROW_COUNT_KEY + " is not a row count: " + declared);
        }
    }

    /** Keeps Arrow's reader from closing the caller's input. */
    private static final class FilterInputStreamNoClose extends java.io.FilterInputStream {
        FilterInputStreamNoClose(InputStream in) {
            super(in);
        }

        @Override
        public void close() {
        }
    }
}
