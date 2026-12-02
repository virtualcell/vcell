package org.vcell.api.mapping.arrow;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;

import org.apache.arrow.memory.BufferAllocator;
import org.apache.arrow.memory.RootAllocator;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.VectorSchemaRoot;
import org.apache.arrow.vector.ipc.ArrowStreamReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The shared Arrow encoder (docs/api-v2-field-values-mesh-design.md §2.3, FM-1): what it writes is read back by Arrow
 * Java's own reader, batch by batch, with missing values distinct from NaN; each batch reaches the output before the
 * next is produced; a failure leaves no end-of-stream marker; no Arrow memory outlives a stream.
 */
@Tag("Fast")
public class ArrowStreamTest {

    /** The IPC end-of-stream marker: continuation token 0xFFFFFFFF, then a zero metadata length. */
    private static final byte[] EOS = {-1, -1, -1, -1, 0, 0, 0, 0};

    @AfterEach
    public void noArrowMemoryOutlivesAStream() {
        assertEquals(0, ArrowStream.allocatedBytes(), "a stream left Arrow buffers allocated");
    }

    private static List<double[]> readBatches(byte[] bytes, BitSet missingOut, Map<String, String> metadataOut) throws IOException {
        List<double[]> batches = new ArrayList<>();
        try (BufferAllocator allocator = new RootAllocator();
             ArrowStreamReader reader = new ArrowStreamReader(new ByteArrayInputStream(bytes), allocator)) {
            VectorSchemaRoot root = reader.getVectorSchemaRoot();
            if (metadataOut != null) {
                metadataOut.putAll(root.getSchema().getCustomMetadata());
            }
            int base = 0;
            while (reader.loadNextBatch()) {
                Float8Vector v = (Float8Vector) root.getVector("value");
                double[] batch = new double[root.getRowCount()];
                for (int i = 0; i < batch.length; i++) {
                    if (v.isNull(i)) {
                        missingOut.set(base + i);
                        batch[i] = -12345.0;
                    } else {
                        batch[i] = v.get(i);
                    }
                }
                batches.add(batch);
                base += batch.length;
            }
        }
        return batches;
    }

    @Test
    public void aMultiBatchColumnReadsBackExactly() throws IOException {
        double[] values = new double[25];
        for (int i = 0; i < values.length; i++) {
            values[i] = i * 0.5 - 3;
        }
        values[3] = Double.NaN;
        values[4] = Double.POSITIVE_INFINITY;
        values[5] = Double.NEGATIVE_INFINITY;
        values[6] = -0.0;
        BitSet missing = new BitSet();
        missing.set(7);
        missing.set(24);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream.float64Column("value", values, missing, Map.of("vcell.variable", "C_cyt", "vcell.timeIndex", "3"), 10)
                .writeTo(out);

        BitSet readMissing = new BitSet();
        Map<String, String> metadata = new java.util.HashMap<>();
        List<double[]> batches = readBatches(out.toByteArray(), readMissing, metadata);
        assertEquals(List.of(10, 10, 5), batches.stream().map(b -> b.length).toList(), "batch sizes");
        assertEquals(missing, readMissing, "missing values come back as nulls, and only those");
        double[] all = batches.stream().flatMapToDouble(Arrays::stream).toArray();
        for (int i = 0; i < values.length; i++) {
            if (!missing.get(i)) {
                assertEquals(Double.doubleToRawLongBits(values[i]), Double.doubleToRawLongBits(all[i]), "value " + i);
            }
        }
        assertTrue(Double.isNaN(all[3]), "NaN stays NaN, distinct from missing");
        assertEquals("C_cyt", metadata.get("vcell.variable"));
        assertEquals("3", metadata.get("vcell.timeIndex"));
        byte[] bytes = out.toByteArray();
        assertArrayEquals(EOS, Arrays.copyOfRange(bytes, bytes.length - EOS.length, bytes.length), "ends with EOS");
    }

    @Test
    public void noValuesIsOneEmptyBatch() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream.float64Column("value", new double[0], null, null, 10).writeTo(out);
        List<double[]> batches = readBatches(out.toByteArray(), new BitSet(), null);
        assertEquals(1, batches.size());
        assertEquals(0, batches.get(0).length);
    }

    @Test
    public void eachBatchIsFlushedBeforeTheNextIsProduced() throws IOException {
        // a sink that records how many bytes had been flushed each time the producer is asked for the next batch
        List<Integer> flushedAt = new ArrayList<>();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int[] flushed = {0};
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) {
                bytes.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                bytes.write(b, off, len);
            }

            @Override
            public void flush() {
                flushed[0] = bytes.size();
            }
        };
        double[] values = new double[30];
        new ArrowStream(ArrowStream.float64Column("value", values, null, null, 10).schema(), (root, sink) -> {
            Float8Vector v = (Float8Vector) root.getVector(0);
            for (int b = 0; b < 3; b++) {
                flushedAt.add(flushed[0]);
                v.allocateNew(10);
                for (int i = 0; i < 10; i++) {
                    v.set(i, b * 10 + i);
                }
                v.setValueCount(10);
                sink.writeBatch(10);
                assertEquals(bytes.size(), flushed[0], "batch " + b + " written and flushed by writeBatch");
            }
        }).writeTo(out);
        assertTrue(flushedAt.get(1) > flushedAt.get(0) && flushedAt.get(2) > flushedAt.get(1),
                "every earlier batch had reached the output: " + flushedAt);
    }

    @Test
    public void aFailingProducerLeavesTheStreamUnterminated() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream failing = new ArrowStream(ArrowStream.float64Column("value", new double[0], null, null, 1).schema(),
                (root, sink) -> {
                    Float8Vector v = (Float8Vector) root.getVector(0);
                    v.allocateNew(2);
                    v.set(0, 1.0);
                    v.set(1, 2.0);
                    v.setValueCount(2);
                    sink.writeBatch(2);
                    throw new IOException("storage failed");
                });
        IOException e = assertThrows(IOException.class, () -> failing.writeTo(out));
        assertEquals("storage failed", e.getMessage());
        byte[] bytes = out.toByteArray();
        assertTrue(bytes.length > EOS.length, "the first batch was written");
        assertFalse(Arrays.equals(EOS, Arrays.copyOfRange(bytes, bytes.length - EOS.length, bytes.length)),
                "no end-of-stream marker after a failure");
    }

    @Test
    public void theMediaTypeIsArrowsRegisteredStreamType() {
        assertEquals("application/vnd.apache.arrow.stream", ArrowStream.MEDIA_TYPE);
    }

    @Test
    public void jaxRsIsNotOnThisModulesClasspath() {
        // hosted viewer design §6.1: the encoder has no JAX-RS dependency, so the desktop's own server can use it
        assertThrows(ClassNotFoundException.class, () -> Class.forName("jakarta.ws.rs.ext.MessageBodyWriter"));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("javax.ws.rs.ext.MessageBodyWriter"));
    }
}
