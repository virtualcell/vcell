package org.vcell.api.mapping.arrow;

import org.junit.jupiter.api.parallel.ResourceLock;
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
import org.apache.arrow.vector.types.pojo.Schema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The shared Arrow encoder and reader (docs/api-v2-field-values-mesh-design.md §2.3, §4.3, FM-1): what it writes reads
 * back batch by batch, with missing values distinct from NaN; each batch reaches the output before the next is produced;
 * a failure or a wrong row count leaves no end-of-stream marker; a stream cut cleanly at a batch boundary is detected
 * as short; the off-heap memory limit holds; no Arrow memory outlives a stream.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class ArrowStreamTest {

    /** The IPC end-of-stream marker: continuation token 0xFFFFFFFF, then a zero metadata length. */
    private static final byte[] EOS = {-1, -1, -1, -1, 0, 0, 0, 0};

    @AfterEach
    public void noArrowMemoryOutlivesAStream() {
        ArrowStream.setMaxBytes(ArrowStream.DEFAULT_MAX_BYTES);
        assertEquals(0, ArrowStream.allocatedBytes(), "a stream left Arrow buffers allocated");
    }

    /** Reads with the checking reader; each batch's values, missing ones as -12345 and recorded in {@code missingOut}. */
    private static List<double[]> readBatches(byte[] bytes, BitSet missingOut, Map<String, String> metadataOut) throws IOException {
        List<double[]> batches = new ArrayList<>();
        int[] base = {0};
        Schema schema = ArrowStream.read(new ByteArrayInputStream(bytes), root -> {
            Float8Vector v = (Float8Vector) root.getVector("value");
            double[] batch = new double[root.getRowCount()];
            for (int i = 0; i < batch.length; i++) {
                if (v.isNull(i)) {
                    missingOut.set(base[0] + i);
                    batch[i] = -12345.0;
                } else {
                    batch[i] = v.get(i);
                }
            }
            batches.add(batch);
            base[0] += batch.length;
        });
        if (metadataOut != null) {
            metadataOut.putAll(schema.getCustomMetadata());
        }
        return batches;
    }

    /** Arrow Java's own reader, without the row-count check: the batch count it reads. */
    private static int plainArrowReaderBatches(byte[] bytes) throws IOException {
        int batches = 0;
        try (BufferAllocator allocator = new RootAllocator();
             ArrowStreamReader reader = new ArrowStreamReader(new ByteArrayInputStream(bytes), allocator)) {
            while (reader.loadNextBatch()) {
                batches++;
            }
        }
        return batches;
    }

    /** An output that records how many bytes it held at each flush. */
    private static final class FlushRecorder extends OutputStream {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final List<Integer> flushes = new ArrayList<>();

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
            flushes.add(bytes.size());
        }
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
        assertEquals(Map.of("vcell.variable", "C_cyt", "vcell.timeIndex", "3", ArrowStream.ROW_COUNT_KEY, "25",
                ArrowStream.BATCH_ROWS_KEY, "10"), metadata);
        byte[] bytes = out.toByteArray();
        assertArrayEquals(EOS, Arrays.copyOfRange(bytes, bytes.length - EOS.length, bytes.length), "ends with EOS");
    }

    /**
     * A missing value's slot holds 0.0, not the previous batch's value there (one buffer serves every batch): readers
     * never see it, but gzip carries it, and stale values doubled a sparse field's compressed size (FM §7.4).
     */
    @Test
    public void aMissingValuesSlotIsZeroNotThePreviousBatchsValue() throws IOException {
        double[] values = new double[20];
        Arrays.fill(values, 0, 10, 7.25);
        BitSet missing = new BitSet();
        missing.set(10, 20);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream.float64Column("value", values, missing, null, 10).writeTo(out);
        List<Double> secondBatchSlots = new ArrayList<>();
        int[] batch = {0};
        ArrowStream.read(new ByteArrayInputStream(out.toByteArray()), root -> {
            Float8Vector v = (Float8Vector) root.getVector("value");
            if (batch[0]++ == 1) {
                for (int i = 0; i < root.getRowCount(); i++) {
                    assertTrue(v.isNull(i));
                    secondBatchSlots.add(v.getDataBuffer().getDouble((long) i * Float8Vector.TYPE_WIDTH));
                }
            }
        });
        assertEquals(java.util.Collections.nCopies(10, 0.0), secondBatchSlots);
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
        FlushRecorder out = new FlushRecorder();
        List<Integer> heldWhenAsked = new ArrayList<>();
        new ArrowStream(new Schema(List.of(ArrowStream.float64Field("value"))), 30, (root, sink) -> {
            Float8Vector v = (Float8Vector) root.getVector(0);
            v.allocateNew(10);
            for (int b = 0; b < 3; b++) {
                heldWhenAsked.add(out.bytes.size());
                for (int i = 0; i < 10; i++) {
                    v.set(i, b * 10 + i);
                }
                v.setValueCount(10);
                sink.writeBatch(10);
                assertEquals(out.bytes.size(), (int) out.flushes.get(out.flushes.size() - 1),
                        "batch " + b + " written and flushed by writeBatch");
            }
        }).writeTo(out);
        assertTrue(heldWhenAsked.get(1) > heldWhenAsked.get(0) && heldWhenAsked.get(2) > heldWhenAsked.get(1),
                "every earlier batch had reached the output: " + heldWhenAsked);
    }

    @Test
    public void aFailingProducerLeavesTheStreamUnterminated() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream failing = new ArrowStream(new Schema(List.of(ArrowStream.float64Field("value"))), 4, (root, sink) -> {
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
        assertNoEos(out.toByteArray());
    }

    /**
     * A stream with a dictionary (particles' species, field-values design step 8): the writer keeps a copy of each
     * dictionary it wrote, which must be freed whether the stream completes or fails, and a failed one still has no
     * end-of-stream marker (closing the writer writes one, which must not reach the output).
     */
    @Test
    public void aDictionaryStreamLeavesNoArrowMemoryAndAFailedOneStaysUnterminated() throws IOException {
        Schema schema = new Schema(List.of(ArrowStream.dictionaryField("species", 0)));
        List<ArrowStream.StringDictionary> dictionary = List.of(new ArrowStream.StringDictionary(0, List.of("A", "B")));
        ArrowStream.BatchProducer two = (root, sink) -> {
            org.apache.arrow.vector.IntVector v = (org.apache.arrow.vector.IntVector) root.getVector(0);
            v.allocateNew(2);
            v.set(0, 1);
            v.set(1, 0);
            v.setValueCount(2);
            sink.writeBatch(2);
        };
        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        new ArrowStream(schema, 2, dictionary, two).writeTo(whole);
        assertEquals(0, ArrowStream.allocatedBytes(), "no Arrow memory is left after a complete stream");
        List<String> read = new ArrayList<>();
        ArrowStream.readWithDictionaries(new ByteArrayInputStream(whole.toByteArray()), (batch, dictionaries) -> {
            List<String> names = ArrowStream.dictionaryValues(batch.getSchema().findField("species"), dictionaries);
            org.apache.arrow.vector.IntVector v = (org.apache.arrow.vector.IntVector) batch.getVector(0);
            for (int i = 0; i < batch.getRowCount(); i++) {
                read.add(names.get(v.get(i)));
            }
        });
        assertEquals(List.of("B", "A"), read);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        IOException e = assertThrows(IOException.class, () -> new ArrowStream(schema, 2, dictionary, (root, sink) -> {
            two.produce(root, sink);
            throw new IOException("storage failed");
        }).writeTo(out));
        assertEquals("storage failed", e.getMessage());
        assertNoEos(out.toByteArray());
        assertEquals(0, ArrowStream.allocatedBytes(), "no Arrow memory is left after a failed stream");
    }

    @Test
    public void aProducerWritingFewerRowsThanDeclaredLeavesTheStreamUnterminated() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream wrong = new ArrowStream(new Schema(List.of(ArrowStream.float64Field("value"))), 5, (root, sink) -> {
            Float8Vector v = (Float8Vector) root.getVector(0);
            v.allocateNew(2);
            v.setValueCount(2);
            sink.writeBatch(2);
        });
        IOException e = assertThrows(IOException.class, () -> wrong.writeTo(out));
        assertTrue(e.getMessage().contains("2 rows, not the 5"), e.getMessage());
        assertNoEos(out.toByteArray());
    }

    /** A recording guard: what the data store's reservation and write deadline hang on (design §4.3). */
    private static class RecordingGuard implements ArrowStream.WriteGuard {
        final List<String> events = new ArrayList<>();
        int failBeforeBatch = -1;
        int batches;

        @Override
        public void beforeBatch() throws IOException {
            if (batches++ == failBeforeBatch) {
                events.add("deadline");
                throw new IOException("deadline passed");
            }
            events.add("batch");
        }

        @Override
        public void finished(boolean complete) {
            events.add("finished:" + complete + ":allocated=" + ArrowStream.allocatedBytes());
        }
    }

    @Test
    public void aGuardSeesEachBatchAndTheEndOnceWithNoArrowMemoryLeft() throws IOException {
        RecordingGuard guard = new RecordingGuard();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream.float64Column("value", new double[]{1, 2, 3, 4, 5}, null, null, 2).guardedBy(guard).writeTo(out);
        assertEquals(List.of("batch", "batch", "batch", "finished:true:allocated=0"), guard.events);
        assertEquals(5, readBatches(out.toByteArray(), new BitSet(), null).stream().mapToInt(b -> b.length).sum(),
                "a guarded stream still declares and carries its row count");
    }

    @Test
    public void aGuardThrowingBeforeABatchAbortsTheStreamUnterminatedAndIsToldOnce() {
        RecordingGuard guard = new RecordingGuard();
        guard.failBeforeBatch = 1;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream s = ArrowStream.float64Column("value", new double[]{1, 2, 3, 4, 5}, null, null, 2).guardedBy(guard);
        assertThrows(IOException.class, () -> s.writeTo(out));
        assertEquals(List.of("batch", "deadline", "finished:false:allocated=0"), guard.events);
        assertNoEos(out.toByteArray());
        assertThrows(ShortArrowStreamException.class, () -> readBatches(out.toByteArray(), new BitSet(), null));
    }

    @Test
    public void aGuardRefusingTheStartWritesNothingAndIsNotToldItFinished() {
        RecordingGuard guard = new RecordingGuard() {
            @Override
            public void started() throws IOException {
                events.add("refused");
                throw new IOException("already written");
            }
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream s = ArrowStream.float64Column("value", new double[]{1, 2}, null, null, 2).guardedBy(guard);
        assertThrows(IOException.class, () -> s.writeTo(out));
        assertEquals(0, out.size());
        assertEquals(List.of("refused"), guard.events, "the stream that owns the guard's resource is not ended by a refused one");
    }

    @Test
    public void aGuardIsToldOfAFailingProducer() {
        RecordingGuard guard = new RecordingGuard();
        ArrowStream failing = new ArrowStream(new Schema(List.of(ArrowStream.float64Field("value"))), 4, (root, sink) -> {
            throw new IOException("storage failed");
        }).guardedBy(guard);
        assertThrows(IOException.class, () -> failing.writeTo(new ByteArrayOutputStream()));
        assertEquals(List.of("finished:false:allocated=0"), guard.events);
    }

    private static void assertNoEos(byte[] bytes) {
        assertTrue(bytes.length > EOS.length, "the first batch was written");
        assertFalse(Arrays.equals(EOS, Arrays.copyOfRange(bytes, bytes.length - EOS.length, bytes.length)),
                "no end-of-stream marker");
    }

    /**
     * The review-round finding: a stream cut cleanly at a batch boundary (a hop closing the response after an upstream
     * abort) reads as complete with Arrow's own reader. The checking reader detects it from the declared row count.
     */
    @Test
    public void aStreamCutAtABatchBoundaryIsDetectedAsShort() throws IOException {
        FlushRecorder out = new FlushRecorder();
        ArrowStream.float64Column("value", new double[30], null, null, 10).writeTo(out);
        byte[] whole = out.bytes.toByteArray();
        byte[] cut = Arrays.copyOf(whole, out.flushes.get(0));   // the schema and the first batch, nothing after

        assertEquals(1, plainArrowReaderBatches(cut), "Arrow's reader takes the cut stream for a complete one-batch stream");
        ShortArrowStreamException e = assertThrows(ShortArrowStreamException.class,
                () -> ArrowStream.read(new ByteArrayInputStream(cut), batch -> { }));
        assertEquals(30, e.declaredRows());
        assertEquals(10, e.readRows());
        // control: the whole stream passes the same check
        assertEquals(3, readBatches(whole, new BitSet(), null).size());
    }

    @Test
    public void aStreamWithoutARowCountIsRefused() throws IOException {
        // written by plain Arrow, as another producer might
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (BufferAllocator allocator = new RootAllocator();
             VectorSchemaRoot root = VectorSchemaRoot.create(new Schema(List.of(ArrowStream.float64Field("value"))), allocator)) {
            org.apache.arrow.vector.ipc.ArrowStreamWriter writer = new org.apache.arrow.vector.ipc.ArrowStreamWriter(root, null, out);
            writer.start();
            root.setRowCount(0);
            writer.writeBatch();
            writer.end();
        }
        IOException e = assertThrows(IOException.class, () -> ArrowStream.read(new ByteArrayInputStream(out.toByteArray()), b -> { }));
        assertTrue(e.getMessage().contains(ArrowStream.ROW_COUNT_KEY), e.getMessage());
    }

    @Test
    public void anAllocationOverTheLimitIsMemoryExhaustedBeforeAnythingIsFlushed() throws IOException {
        ArrowStream.setMaxBytes(64 * 1024);
        double[] values = new double[100_000];   // 800 KB in one batch: over the limit
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowMemoryExhaustedException e = assertThrows(ArrowMemoryExhaustedException.class,
                () -> ArrowStream.float64Column("value", values, null, null, 100_000).writeTo(out));
        assertTrue(e.nothingFlushed());
        // control: the same values in 1,000-value batches fit, because a stream holds one batch at a time
        ByteArrayOutputStream ok = new ByteArrayOutputStream();
        ArrowStream.float64Column("value", values, null, null, 1_000).writeTo(ok);
        assertEquals(100, readBatches(ok.toByteArray(), new BitSet(), null).size());
    }

    @Test
    public void arrowIsAvailableUnderTheTestJvmsOptions() {
        assertTrue(ArrowStream.available(), "surefire's argLine opens java.nio");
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
