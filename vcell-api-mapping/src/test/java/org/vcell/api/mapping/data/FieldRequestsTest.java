package org.vcell.api.mapping.data;

import org.junit.jupiter.api.parallel.ResourceLock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;

import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.types.pojo.Schema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;

import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;

/**
 * The field request's validation codes (docs/api-v2-field-values-mesh-design.md §2.6) and the field's Arrow form
 * (§2.3): {@link FieldValuesMapper#validate}, {@link FieldValuesMapper#validateSubdomain}, {@link FieldValuesMapper#toArrow}.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class FieldRequestsTest {

    @TempDir
    Path root;

    private static DatasetVariable variable(String name, VariableKind kind) {
        return new DatasetVariable(name, name, kind, "cyt", false, false, null, null, null);
    }

    private static DatasetInfo info(ResultsFormat format, DatasetVariable... variables) {
        return new DatasetInfo("1", 0, "1", "v", true, format, List.of(0.0, 0.5, 1.0), List.of(variables),
                new DatasetOutputs(false, false), null, null, null, null, null);
    }

    private static String code(List<FieldError> errors) {
        assertEquals(1, errors.size(), errors.toString());
        return errors.get(0).code();
    }

    @Test
    public void aValidRequestHasNoErrors() {
        DatasetInfo info = info(ResultsFormat.FINITE_VOLUME, variable("C", VariableKind.VOLUME));
        assertTrue(FieldValuesMapper.validate(info, "C", 0).isEmpty());
        assertTrue(FieldValuesMapper.validate(info, "C", 2).isEmpty());
    }

    @Test
    public void eachInvalidRequestHasItsCode() {
        DatasetInfo info = info(ResultsFormat.FINITE_VOLUME, variable("C", VariableKind.VOLUME),
                variable("pp", VariableKind.POST_PROCESSING), variable("ct", VariableKind.CONTOUR));
        assertEquals(FieldValuesMapper.UNKNOWN_NAME, code(FieldValuesMapper.validate(info, "nope", 0)));
        assertEquals(FieldError.OUT_OF_RANGE, code(FieldValuesMapper.validate(info, "C", 3)));
        assertEquals(FieldError.OUT_OF_RANGE, code(FieldValuesMapper.validate(info, "C", -1)));
        // post-processing variables are served since VD-5 (docs/api-v2-3d-viewer-data-design.md §4 E1); contour ones are not
        assertTrue(FieldValuesMapper.validate(info, "pp", 0).isEmpty());
        assertEquals(FieldValuesMapper.UNSUPPORTED_VARIABLE, code(FieldValuesMapper.validate(info, "ct", 0)));
        assertEquals(FieldValuesMapper.NOT_SPATIAL,
                code(FieldValuesMapper.validate(info(ResultsFormat.NONSPATIAL, variable("C", VariableKind.NONSPATIAL)), "C", 0)));
        assertEquals(FieldValuesMapper.UNSUPPORTED_VARIABLE,
                code(FieldValuesMapper.validate(info(ResultsFormat.COMSOL, variable("C", VariableKind.VOLUME)), "C", 0)));
        assertEquals(2, FieldValuesMapper.validate(info, "nope", 7).size(), "every error is reported");
    }

    /**
     * FM-20: a stored point variable (a moving boundary point object's position) has field values, its one value; a
     * function of kind point does not (no solver writes one; RPC sizes it by its arguments). Its array has one value,
     * index 0, for a time series. (Before FM-20 the stored one was {@code unsupported-variable} too; the HTTP tests'
     * negative control reverts the acceptance.)
     */
    @Test
    public void aStoredPointVariableIsServedAPointFunctionIsNot() {
        DatasetVariable posX = new DatasetVariable("posX", "posX", VariableKind.POINT, null, false, false, null, null, null);
        DatasetVariable fn = new DatasetVariable("fn", "fn", VariableKind.POINT, null, true, false, "posX", null, null);
        DatasetInfo info = info(ResultsFormat.MOVING_BOUNDARY, variable("C", VariableKind.VOLUME), posX, fn);
        assertTrue(FieldValuesMapper.isStoredPoint(posX));
        assertFalse(FieldValuesMapper.isStoredPoint(fn));
        assertFalse(FieldValuesMapper.isStoredPoint(variable("C", VariableKind.VOLUME)));
        assertTrue(FieldValuesMapper.validate(info, "posX", 2).isEmpty());
        assertEquals(FieldError.OUT_OF_RANGE, code(FieldValuesMapper.validate(info, "posX", 3)));
        assertEquals(FieldValuesMapper.UNSUPPORTED_VARIABLE, code(FieldValuesMapper.validate(info, "fn", 0)));
        assertEquals(FieldError.INVALID_VALUE, FieldValuesMapper.pointSubdomain("posX").code());
        assertEquals(FieldValuesMapper.SUBDOMAIN_PARAM, FieldValuesMapper.pointSubdomain("posX").field());
        assertEquals(1, TimeSeriesMapper.arraySize(null, VariableKind.POINT));
    }

    @Test
    public void aSubdomainIsCheckedAgainstTheMesh() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_2D_101, root);
        CartesianMesh mesh = s.controller().getMesh(s.id());
        String compartment = CartesianMeshFactory.subdomainInfo(mesh).getCompartmentSubdomainInfos()[0].getName();
        String membrane = CartesianMeshFactory.subdomainInfo(mesh).getMembraneSubdomainInfos()[0].getName();
        assertTrue(FieldValuesMapper.validateSubdomain(mesh, VariableKind.VOLUME, null).isEmpty());
        assertTrue(FieldValuesMapper.validateSubdomain(mesh, VariableKind.VOLUME, compartment).isEmpty());
        assertTrue(FieldValuesMapper.validateSubdomain(mesh, VariableKind.MEMBRANE, membrane).isEmpty());
        assertEquals(FieldValuesMapper.WRONG_DOMAIN, code(FieldValuesMapper.validateSubdomain(mesh, VariableKind.VOLUME, membrane)));
        assertEquals(FieldValuesMapper.WRONG_DOMAIN, code(FieldValuesMapper.validateSubdomain(mesh, VariableKind.MEMBRANE_REGION, compartment)));
        assertEquals(FieldValuesMapper.UNKNOWN_NAME, code(FieldValuesMapper.validateSubdomain(mesh, VariableKind.VOLUME, "nowhere")));
    }

    /**
     * The masking holds nothing per element beyond the mask itself (the data store reserves the mask, not temporaries):
     * measured as the thread's allocation. Negative control: the per-element region array the masking used to build is
     * caught by the same measurement.
     */
    @Test
    public void maskingAllocatesNoPerElementTemporaries() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_2D_101, root);
        CartesianMesh mesh = s.controller().getMesh(s.id());
        String compartment = CartesianMeshFactory.subdomainInfo(mesh).getCompartmentSubdomainInfos()[0].getName();
        int n = mesh.getISize().getXYZ();
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        for (int warm = 0; warm < 3; warm++) {
            FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, compartment);
            FieldValuesMapper.countOf(mesh, VariableKind.VOLUME, compartment);
        }
        long before = threads.getThreadAllocatedBytes(tid);
        BitSet mask = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, compartment);
        int count = FieldValuesMapper.countOf(mesh, VariableKind.VOLUME, compartment);
        long masking = threads.getThreadAllocatedBytes(tid) - before;
        assertTrue(mask.cardinality() > 0 && count > 0);
        assertTrue(masking < n / 2, n + " elements: the mask and count allocated " + masking + " bytes");

        before = threads.getThreadAllocatedBytes(tid);
        int[] regions = CartesianMeshFactory.volumeElementRegions(mesh);
        long perElement = threads.getThreadAllocatedBytes(tid) - before;
        assertEquals(n, regions.length);
        assertTrue(perElement >= 4L * n, "negative control: a per-element array is measured (" + perElement + " bytes)");
    }

    @Test
    public void theArrowFormCarriesTheValuesTheMissingBitsTheRowCountAndTheMetadata() throws Exception {
        double[] values = {1.5, Double.NaN, 0.0, Double.POSITIVE_INFINITY, 7.0};
        BitSet missing = new BitSet();
        missing.set(2);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FieldValuesMapper.toArrow("C", VariableKind.VOLUME, "cyt", 3, 1.5, "0", null, "abc", values, missing, 2).writeTo(out);
        List<Double> read = new ArrayList<>();
        BitSet readMissing = new BitSet();
        Schema schema = ArrowStream.read(new ByteArrayInputStream(out.toByteArray()), batch -> {
            Float8Vector v = (Float8Vector) batch.getVector(FieldValuesMapper.VALUE_COLUMN);
            for (int i = 0; i < batch.getRowCount(); i++) {
                if (v.isNull(i)) readMissing.set(read.size());
                read.add(v.isNull(i) ? null : v.get(i));
            }
        });
        assertEquals(missing, readMissing, "missing is the validity bitmap, NaN is a value");
        assertTrue(Double.isNaN(read.get(1)));
        assertEquals(Double.POSITIVE_INFINITY, read.get(3));
        Map<String, String> md = schema.getCustomMetadata();
        assertEquals("5", md.get(ArrowStream.ROW_COUNT_KEY));
        assertEquals("C", md.get(FieldValuesMapper.META_VARIABLE));
        assertEquals("volume", md.get(FieldValuesMapper.META_KIND));
        assertEquals("cyt", md.get(FieldValuesMapper.META_DOMAIN));
        assertEquals("3", md.get(FieldValuesMapper.META_TIME_INDEX));
        assertEquals("1.5", md.get(FieldValuesMapper.META_TIME));
        assertEquals("0", md.get(FieldValuesMapper.META_MESH_ID));
        assertEquals("abc", md.get(FieldValuesMapper.META_VALUES_VERSION));
        assertFalse(md.containsKey(FieldValuesMapper.META_SUBDOMAIN), "a null key is left out");
        assertEquals(1.5, values[0], "the values were not changed");
    }

    @Test
    public void aMissingBitBeyondTheValuesIsRefused() {
        BitSet missing = new BitSet();
        missing.set(5);
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.toArrow("C", VariableKind.VOLUME, null, 0, 0,
                "0", null, null, new double[3], missing, 2));
    }
}
