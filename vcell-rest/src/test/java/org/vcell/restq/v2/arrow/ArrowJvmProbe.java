package org.vcell.restq.v2.arrow;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import org.apache.arrow.memory.BufferAllocator;
import org.apache.arrow.memory.RootAllocator;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.ipc.ArrowStreamReader;
import org.vcell.api.mapping.arrow.ArrowStream;

/**
 * Run in a child JVM by {@link RestImageJvmOptionsTest}: writes an Arrow stream with the shared encoder and reads it
 * back. Prints {@code available=<ArrowStream.available()>}; then exits 0 and prints {@code arrow ok} when Arrow works
 * under the JVM options it was started with, or exits 3 when the probe says it does not.
 */
public final class ArrowJvmProbe {

    private ArrowJvmProbe() {
    }

    public static void main(String[] args) throws Exception {
        // the capability probe a client uses to fall back to JSON (design §6.1): it must answer, never throw
        boolean available = ArrowStream.available();
        System.out.println("available=" + available);
        if (!available) {
            System.exit(3);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrowStream.float64Column("value", new double[]{1.5, Double.NaN, -2}, null, null, 2).writeTo(out);
        double sum = 0;
        int rows = 0;
        try (BufferAllocator allocator = new RootAllocator();
             ArrowStreamReader reader = new ArrowStreamReader(new ByteArrayInputStream(out.toByteArray()), allocator)) {
            while (reader.loadNextBatch()) {
                Float8Vector v = (Float8Vector) reader.getVectorSchemaRoot().getVector(0);
                for (int i = 0; i < v.getValueCount(); i++, rows++) {
                    if (!Double.isNaN(v.get(i))) {
                        sum += v.get(i);
                    }
                }
            }
        }
        if (rows != 3 || sum != -0.5) {
            throw new IllegalStateException("read back " + rows + " rows, sum " + sum);
        }
        System.out.println("arrow ok");
    }
}
