package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.BitSet;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.arrow.ShortArrowStreamException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.simdata.SimDataBlock;

/**
 * {@link FieldValuesMapper#blockFromArrow}, the desktop's direct read of a field's Arrow stream (field values step 9):
 * the same block as {@code toSimDataBlock(fromArrow(…))} for every kind of value, fill and batch size, and the same
 * refusals (a short stream, a subdomain's values).
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class FieldValuesBlockFromArrowTest {

    static final User OWNER = new User("schaff", new KeyValue("17"));

    private static byte[] arrow(String subdomain, double[] values, BitSet missing, int batch) throws Exception {
        return FieldValuesArrowTest.bytes(FieldValuesMapper.toArrow("C_cyt", VariableKind.MEMBRANE, "pm", 3, 0.25, "0",
                subdomain, "v1", values, missing, batch));
    }

    @Test
    public void theBlockIsTheBoxedPathsBlock() throws Exception {
        double[] values = {1.5, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -0.0, 7.25,
                Double.MIN_VALUE, Double.MAX_VALUE, 3.0};
        BitSet missing = new BitSet();
        missing.set(4);
        missing.set(9);
        for (double fill : new double[]{0.0, Double.NaN}) {
            for (int batch : new int[]{1, 3, 4, ArrowStream.DEFAULT_BATCH_VALUES}) {
                byte[] bytes = arrow(null, values, missing, batch);
                SimDataBlock boxed = FieldValuesMapper.toSimDataBlock(FieldValuesMapper.fromArrow(new ByteArrayInputStream(bytes)),
                        OWNER, "SimID_1_0_", 0L, fill);
                FieldValuesMapper.ArrowBlock direct = FieldValuesMapper.blockFromArrow(new ByteArrayInputStream(bytes),
                        OWNER, "SimID_1_0_", 0L, fill);
                String what = "fill " + fill + ", batch " + batch;
                assertEquals(boxed.getData().length, direct.block().getData().length, what);
                for (int i = 0; i < values.length; i++) {
                    assertEquals(Double.doubleToRawLongBits(boxed.getData()[i]), Double.doubleToRawLongBits(direct.block().getData()[i]),
                            what + ", element " + i);
                }
                assertEquals(boxed.getVariableType(), direct.block().getVariableType(), what);
                assertEquals(boxed.getPDEDataInfo().getVarName(), direct.block().getPDEDataInfo().getVarName(), what);
                assertEquals(boxed.getPDEDataInfo().getSimTime(), direct.block().getPDEDataInfo().getSimTime(), what);
                FieldValues header = direct.header();
                assertEquals(3, header.timeIndex());
                assertEquals("v1", header.valuesVersion());
                assertTrue(header.values().isEmpty(), "the header carries no values");
            }
        }
        // negative control: the fill is applied (a different fill gives a different block)
        byte[] bytes = arrow(null, values, missing, 4);
        double[] zero = FieldValuesMapper.blockFromArrow(new ByteArrayInputStream(bytes), OWNER, "s", 0L, 0.0).block().getData();
        double[] nan = FieldValuesMapper.blockFromArrow(new ByteArrayInputStream(bytes), OWNER, "s", 0L, Double.NaN).block().getData();
        assertNotEquals(Arrays.toString(zero), Arrays.toString(nan));
    }

    @Test
    public void anEmptyFieldIsAnEmptyBlock() throws Exception {
        assertArrayEquals(new double[0], FieldValuesMapper.blockFromArrow(new ByteArrayInputStream(arrow(null, new double[0],
                null, 4)), OWNER, "s", 0L, 0.0).block().getData());
    }

    /** As {@code fromArrow}: a stream cut at a batch boundary is refused, not read as a shorter field. */
    @Test
    public void aShortStreamIsRefused() throws Exception {
        double[] values = new double[64];
        Arrays.fill(values, 2.0);
        byte[] whole = arrow(null, values, null, 16);
        boolean refused = false;
        for (int cut = whole.length - 8; cut > whole.length / 2 && !refused; cut -= 8) {
            byte[] prefix = Arrays.copyOf(whole, cut);
            try {
                SimDataBlock b = FieldValuesMapper.blockFromArrow(new ByteArrayInputStream(prefix), OWNER, "s", 0L, 0.0).block();
                assertEquals(64, b.getData().length, "a prefix that reads must be the whole field");
            } catch (ShortArrowStreamException e) {
                refused = true;
            } catch (IOException e) {
                // cut inside a message: malformed, also refused
            }
        }
        assertTrue(refused, "some cut at a batch boundary reads as short and is refused");
    }

    @Test
    public void aSubdomainsValuesAreRefused() throws Exception {
        byte[] bytes = arrow("pm", new double[]{1, 2}, null, 4);
        IOException e = assertThrows(IOException.class, () -> FieldValuesMapper.blockFromArrow(new ByteArrayInputStream(bytes),
                OWNER, "s", 0L, 0.0));
        assertTrue(e.getMessage().contains("subdomain"), e.getMessage());
    }
}
