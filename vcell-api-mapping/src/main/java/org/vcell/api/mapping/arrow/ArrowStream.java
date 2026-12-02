package org.vcell.api.mapping.arrow;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.arrow.memory.BufferAllocator;
import org.apache.arrow.memory.RootAllocator;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.VectorSchemaRoot;
import org.apache.arrow.vector.ipc.ArrowStreamWriter;
import org.apache.arrow.vector.types.FloatingPointPrecision;
import org.apache.arrow.vector.types.pojo.ArrowType;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.FieldType;
import org.apache.arrow.vector.types.pojo.Schema;

/**
 * An Apache Arrow IPC stream ({@value #MEDIA_TYPE}): the binary form of an {@code /api/v2} bulk array
 * (docs/api-v2-field-values-mesh-design.md §2.3, FM-1). A schema, and a producer that fills the stream's record
 * batches one at a time; {@link #writeTo} writes each batch to the output as soon as it is filled and flushes, so a
 * large result is never encoded whole in memory (§4.3: the server holds the values once, not an encoded copy).
 *
 * <p>It lives in vcell-api-mapping, with no JAX-RS dependency, so that vcell-rest (through its {@code MessageBodyWriter}
 * adapter) and the desktop's local viewer server write identical bytes (docs/api-v2-hosted-viewer-design.md §6.1).
 *
 * <p>The format: no Arrow buffer compression (HTTP's {@code Content-Encoding} compresses instead, FM-1); little-endian,
 * as written by every platform VCell runs on (style guide §2.5 rule 6); missing values in Arrow's validity bitmap, never
 * as NaN or a sentinel (style §2.3). The JVM needs {@code --add-opens=java.base/java.nio=ALL-UNNAMED} (FM-16).
 *
 * <p><b>Failure.</b> The end-of-stream marker is written only after the producer returns normally. If it throws, the
 * stream is left unterminated and the exception propagates, so the HTTP layer aborts the response instead of ending it:
 * a reader then sees a transport error, never a short result that looks complete.
 */
public final class ArrowStream {

    /** The media type of an Arrow IPC stream (IANA registered). */
    public static final String MEDIA_TYPE = "application/vnd.apache.arrow.stream";

    /** Values per record batch of a bulk column (design §4.3: "record-batch chunks of 1 M values"). */
    public static final int DEFAULT_BATCH_VALUES = 1 << 20;

    /** Every stream allocates from a child of this allocator, closed when the stream ends. */
    private static final RootAllocator ROOT = new RootAllocator();

    /** Writes the root's current contents as the next record batch, and flushes it to the output. */
    @FunctionalInterface
    public interface BatchSink {
        void writeBatch(int rowCount) throws IOException;
    }

    /**
     * Fills the stream: for each batch, fills the vectors of {@code root} (allocating them as needed) and calls
     * {@link BatchSink#writeBatch}. Vectors may be reallocated between batches; the stream releases them at the end.
     */
    @FunctionalInterface
    public interface BatchProducer {
        void produce(VectorSchemaRoot root, BatchSink sink) throws IOException;
    }

    private final Schema schema;
    private final BatchProducer producer;

    public ArrowStream(Schema schema, BatchProducer producer) {
        this.schema = Objects.requireNonNull(schema, "schema");
        this.producer = Objects.requireNonNull(producer, "producer");
    }

    public Schema schema() {
        return schema;
    }

    /**
     * Writes the whole stream to {@code out}: the schema, each batch as the producer fills it (flushed after each), and
     * the end-of-stream marker. {@code out} is flushed, not closed. See the class comment for what a failure leaves.
     */
    public void writeTo(OutputStream out) throws IOException {
        OutputStream target = new FilterOutputStream(out) {
            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                out.write(b, off, len);
            }

            @Override
            public void close() {
                // the caller owns the output: the channel must not close it
            }
        };
        try (BufferAllocator allocator = ROOT.newChildAllocator("arrow-stream", 0, Long.MAX_VALUE);
             VectorSchemaRoot root = VectorSchemaRoot.create(schema, allocator)) {
            // not closed: closing it would close the channel; it holds no buffers of its own beyond the root's
            ArrowStreamWriter writer = new ArrowStreamWriter(root, null, Channels.newChannel(target));
            writer.start();
            producer.produce(root, rowCount -> {
                root.setRowCount(rowCount);
                writer.writeBatch();
                out.flush();
            });
            writer.end();
            out.flush();
        }
    }

    /** Bytes currently allocated by all Arrow streams in this JVM: zero when none is being written. */
    public static long allocatedBytes() {
        return ROOT.getAllocatedMemory();
    }

    /**
     * A one-column stream of float64 values, {@code batchValues} per record batch (at least one batch, empty for no
     * values): the shape of a field's values (design §2.3). {@code missing} marks values that are missing (null in the
     * validity bitmap), or is null for none. NaN and ±Infinity are written as themselves. {@code metadata} is the
     * schema's (the {@code vcell.*} keys); may be null.
     */
    public static ArrowStream float64Column(String column, double[] values, BitSet missing, Map<String, String> metadata,
                                            int batchValues) {
        Objects.requireNonNull(values, "values");
        if (batchValues < 1) {
            throw new IllegalArgumentException("batchValues must be positive: " + batchValues);
        }
        Field field = new Field(column, FieldType.nullable(new ArrowType.FloatingPoint(FloatingPointPrecision.DOUBLE)), null);
        Schema schema = new Schema(List.of(field), metadata);
        return new ArrowStream(schema, (root, sink) -> {
            Float8Vector vector = (Float8Vector) root.getVector(0);
            int offset = 0;
            do {
                int n = Math.min(batchValues, values.length - offset);
                vector.reset();
                vector.allocateNew(n);
                for (int i = 0; i < n; i++) {
                    if (missing != null && missing.get(offset + i)) {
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
}
