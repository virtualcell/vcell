package org.vcell.api.mapping.data;

import org.junit.jupiter.api.parallel.ResourceLock;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.apache.arrow.vector.types.pojo.ArrowType;
import org.apache.arrow.vector.types.pojo.Schema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.arrow.ShortArrowStreamException;

import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.MembraneElement;

/**
 * The element tables' Arrow form and the mesh requests' validation (docs/api-v2-field-values-mesh-design.md §2.2,
 * §2.3, §2.6, FM-3; build step 5): on every finite volume fixture, the tables written as Arrow IPC streams and read back
 * rebuild the mesh RPC {@code getMesh} answers, and equal the JSON form's records; only the columns asked for are
 * written; missing metrics are nulls in the validity bitmap; tables span several record batches when they are larger
 * than a batch; and the {@code columns} parameter has no default. Each rule has a negative control.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class MeshTablesArrowTest {

    @TempDir
    Path root;

    static Stream<DataFixtures.Fixture> finiteVolume() {
        return DataFixtures.finiteVolume();
    }

    private CartesianMesh rpcMesh(DataFixtures.Fixture fixture) throws Exception {
        DataFixtures.Server s = DataFixtures.install(fixture, root);
        return DataFixtures.overRpc(s.rpc().getMesh(DataFixtures.OWNER, s.id()));
    }

    static byte[] bytes(ArrowStream stream) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);
        return out.toByteArray();
    }

    static MeshVolumeElements volumeViaArrow(CartesianMesh mesh, String version, int batchRows) throws Exception {
        return MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(bytes(
                MeshMapper.volumeElementsToArrow(MeshMapper.volumeElementRegions(mesh), "0", version, batchRows))));
    }

    static MeshMembraneElements membraneViaArrow(CartesianMesh mesh, String version, List<String> columns, int batchRows)
            throws Exception {
        return MeshMapper.membraneElementsFromArrow(new ByteArrayInputStream(bytes(MeshMapper.membraneElementsToArrow(
                MeshMapper.membraneTable(mesh, columns), "0", version, batchRows))));
    }

    // ------------------------------------------------------------------ desktop equivalence (§7.3 D5)

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void theMeshRebuiltFromArrowTablesIsTheMeshRpcAnswers(DataFixtures.Fixture fixture) throws Exception {
        CartesianMesh rpc = rpcMesh(fixture);
        CartesianMesh served = rpcMesh(fixture);
        Mesh mesh = MeshMapperTest.viaJson(MeshMapper.toDto(served, "0", "v1"), Mesh.class);
        CartesianMesh rebuilt = MeshMapper.toCartesianMesh(mesh, volumeViaArrow(served, "v1", ArrowStream.DEFAULT_BATCH_VALUES),
                membraneViaArrow(served, "v1", null, ArrowStream.DEFAULT_BATCH_VALUES));
        assertEquals(CartesianMeshFactory.describe(rpc), CartesianMeshFactory.describe(rebuilt));
        rpc.getMembraneElements();   // compareEqual reads the fields directly: inflate the RPC copy first
        assertTrue(rpc.compareEqual(rebuilt), "compareEqual");
    }

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void theArrowAndJsonFormsAreTheSameRecords(DataFixtures.Fixture fixture) throws Exception {
        CartesianMesh served = rpcMesh(fixture);
        assertEquals(MeshMapperTest.viaJson(MeshMapper.volumeElementsToDto(served, "0", "v"), MeshVolumeElements.class),
                volumeViaArrow(served, "v", ArrowStream.DEFAULT_BATCH_VALUES));
        for (List<String> columns : List.of(MeshMapper.MEMBRANE_COLUMNS, List.of("inside", "outside", "region"),
                List.of("centroidZ", "n3"))) {
            assertEquals(MeshMapperTest.viaJson(MeshMapper.membraneElementsToDto(served, "0", "v", columns),
                    MeshMembraneElements.class), membraneViaArrow(served, "v", columns, ArrowStream.DEFAULT_BATCH_VALUES),
                    fixture + " " + columns);
        }
    }

    /** A table larger than a batch spans several; the reader puts them back in order. */
    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void tablesSpanSeveralRecordBatches(DataFixtures.Fixture fixture) throws Exception {
        CartesianMesh served = rpcMesh(fixture);
        assertEquals(volumeViaArrow(served, "v", ArrowStream.DEFAULT_BATCH_VALUES), volumeViaArrow(served, "v", 7));
        assertEquals(membraneViaArrow(served, "v", null, ArrowStream.DEFAULT_BATCH_VALUES),
                membraneViaArrow(served, "v", null, 7));
        AtomicInteger batches = new AtomicInteger();
        Schema schema = ArrowStream.read(new ByteArrayInputStream(bytes(MeshMapper.volumeElementsToArrow(
                MeshMapper.volumeElementRegions(served), "0", "v", 7))), b -> batches.incrementAndGet());
        int rows = served.getISize().getXYZ();
        assertEquals((rows + 6) / 7, batches.get());
        assertEquals(Integer.toString(rows), schema.getCustomMetadata().get(ArrowStream.ROW_COUNT_KEY));
        assertEquals("7", schema.getCustomMetadata().get(ArrowStream.BATCH_ROWS_KEY));
        assertEquals("0", schema.getCustomMetadata().get(FieldValuesMapper.META_MESH_ID));
        assertEquals("v", schema.getCustomMetadata().get(MeshMapper.META_MESH_VERSION));
    }

    @Test
    public void onlyTheColumnsAskedForAreWrittenWithTheirTypes() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_3D_MEMBRANE);
        Schema schema = ArrowStream.read(new ByteArrayInputStream(bytes(MeshMapper.membraneElementsToArrow(
                MeshMapper.membraneTable(served, List.of("area", "region", "inside")), "0", "v", 1 << 20))), b -> { });
        // table order, not the order asked
        assertEquals(List.of("inside", "region", "area"), schema.getFields().stream().map(f -> f.getName()).toList());
        assertEquals(new ArrowType.Int(32, true), schema.getFields().get(0).getType());
        assertTrue(!schema.getFields().get(0).isNullable(), "index columns are not nullable");
        assertTrue(schema.getFields().get(2).getType() instanceof ArrowType.FloatingPoint);
        assertTrue(schema.getFields().get(2).isNullable(), "metric columns are nullable");
        MeshMembraneElements m = membraneViaArrow(served, "v", List.of("area", "region", "inside"), 1 << 20);
        assertNull(m.outside());
        assertNull(m.n0());
        assertNull(m.normalX());
        assertEquals(1158, m.count());
        assertEquals(1158, m.area().size());
    }

    @Test
    public void metricsNotStoredAreNullsInTheValidityBitmap() throws Exception {
        DataFixtures.install(DataFixtures.FV_2D_15, root);
        String base = root.resolve("primary").resolve(DataFixtures.OWNER.getName()).resolve("SimID_597714292_0_").toString();
        CartesianMesh withoutMetrics = CartesianMesh.readFromFiles(new File(base + ".mesh"), null, new File(base + ".subdomains"));
        assertEquals(MembraneElement.AREA_UNDEFINED, withoutMetrics.getMembraneElements()[0].getArea());
        MeshMembraneElements m = membraneViaArrow(withoutMetrics, "v", null, 5);
        assertTrue(m.area().stream().allMatch(a -> a == null), "AREA_UNDEFINED is missing, not the sentinel");
        assertTrue(m.centroidY().stream().allMatch(a -> a == null));
        assertTrue(m.inside().stream().allMatch(i -> i >= 0), "the index columns are all there");
        CartesianMesh back = MeshMapper.toCartesianMesh(MeshMapper.toDto(withoutMetrics, "0", "v"),
                volumeViaArrow(withoutMetrics, "v", 5), m);
        assertEquals(CartesianMeshFactory.describe(withoutMetrics), CartesianMeshFactory.describe(back));
    }

    /** The tables are read from the mesh's fields: building them never replaces those of the shared mesh. */
    @Test
    public void buildingTheTablesLeavesTheMeshAsItWas() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_3D_MEMBRANE);
        MembraneElement[] before = CartesianMeshFactory.membraneElements(served);
        String described = CartesianMeshFactory.describe(served);
        MeshMapper.membraneTable(served, null);
        MeshMapper.volumeElementRegions(served);
        assertTrue(before == CartesianMeshFactory.membraneElements(served), "the same element array");
        assertEquals(described, CartesianMeshFactory.describe(served));
    }

    // ------------------------------------------------------------------ truncation and malformed streams

    @Test
    public void aStreamCutAtABatchBoundaryIsShortNotASmallerTable() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_2D_101);
        // the writer flushes after each batch: record where each batch ends
        List<Integer> flushedAt = new java.util.ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public void flush() {
                flushedAt.add(size());
            }
        };
        MeshMapper.volumeElementsToArrow(MeshMapper.volumeElementRegions(served), "0", "v", 1000).writeTo(out);
        byte[] whole = out.toByteArray();
        // the schema says 10,201 rows; the stream ends cleanly after the first batch, as a hop closing it early would
        byte[] firstBatch = Arrays.copyOf(whole, flushedAt.get(0));
        assertThrows(ShortArrowStreamException.class, () -> MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(firstBatch)));
        // negative control: the whole stream reads
        assertEquals(10_201, MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(whole)).count());
    }

    @Test
    public void aFieldStreamIsNotAnElementTable() throws Exception {
        byte[] field = bytes(FieldValuesMapper.toArrow("A", org.vcell.api.dto.data.VariableKind.VOLUME, null, 0, 0.0, "0",
                null, "v", new double[]{1, 2}, null, 10));
        assertThrows(java.io.IOException.class, () -> MeshMapper.volumeElementsFromArrow(new ByteArrayInputStream(field)));
        assertThrows(java.io.IOException.class, () -> MeshMapper.membraneElementsFromArrow(new ByteArrayInputStream(field)));
    }

    // ------------------------------------------------------------------ request validation (§2.6)

    private static List<FieldError> columns(Set<String> out, String... parameters) {
        return MeshMapper.validateColumns(parameters == null ? null : Arrays.asList(parameters), out);
    }

    /** FM-3 as noted in step 1: no default set of columns; a request names the ones it uses. */
    @Test
    public void theColumnsParameterHasNoDefault() {
        for (String[] none : new String[][]{null, {}, {(String) null}, {""}, {","}, {" , "}}) {
            Set<String> out = new LinkedHashSet<>();
            List<FieldError> errors = columns(out, none);
            assertEquals(1, errors.size(), Arrays.toString(none));
            assertEquals("columns", errors.get(0).field());
            assertEquals(FieldError.REQUIRED, errors.get(0).code());
            assertTrue(out.isEmpty());
        }
    }

    @Test
    public void namedColumnsComeBackInTableOrder() {
        Set<String> out = new LinkedHashSet<>();
        assertTrue(columns(out, "region, inside", "outside,inside").isEmpty());
        assertEquals(List.of("inside", "outside", "region"), List.copyOf(out));
        Set<String> all = new LinkedHashSet<>();
        assertTrue(columns(all, String.join(",", MeshMapper.MEMBRANE_COLUMNS)).isEmpty());
        assertEquals(MeshMapper.MEMBRANE_COLUMNS, List.copyOf(all));
    }

    @Test
    public void anUnknownColumnIsUnknownName() {
        Set<String> out = new LinkedHashSet<>();
        List<FieldError> errors = columns(out, "inside,volume,Region");
        assertEquals(List.of(FieldValuesMapper.UNKNOWN_NAME, FieldValuesMapper.UNKNOWN_NAME),
                errors.stream().map(FieldError::code).toList(), "names are case-sensitive");
        assertTrue(out.isEmpty(), "nothing is returned with an error");
    }

    @Test
    public void whichMeshesAreServed() {
        assertTrue(MeshMapper.validateServed(MeshKind.CARTESIAN, true, false).isEmpty());
        assertTrue(MeshMapper.validateServed(MeshKind.CARTESIAN, true, true).isEmpty());
        assertTrue(MeshMapper.validateServed(MeshKind.MOVING_BOUNDARY, true, false).isEmpty(), "its structure is served");
        for (Object[] refused : new Object[][]{{MeshKind.CHOMBO, true, false}, {MeshKind.CHOMBO, true, true},
                {MeshKind.MOVING_BOUNDARY, true, true}, {MeshKind.CARTESIAN, false, false}, {MeshKind.CARTESIAN, false, true},
                {MeshKind.UNKNOWN, true, false}}) {
            List<FieldError> errors = MeshMapper.validateServed((MeshKind) refused[0], (Boolean) refused[1], (Boolean) refused[2]);
            assertEquals(1, errors.size(), Arrays.toString(refused));
            assertEquals(MeshMapper.UNSUPPORTED_MESH, errors.get(0).code());
            assertEquals("meshId", errors.get(0).field());
        }
    }

    /** Negative control for the equivalence test: a table with one value changed does not rebuild the RPC mesh. */
    @Test
    public void theEquivalenceCheckSeesAChangedValue() throws Exception {
        CartesianMesh rpc = rpcMesh(DataFixtures.FV_3D_MEMBRANE);
        CartesianMesh served = rpcMesh(DataFixtures.FV_3D_MEMBRANE);
        MeshMembraneElements m = membraneViaArrow(served, "v", null, 1 << 20);
        List<Integer> outside = new java.util.ArrayList<>(m.outside());
        outside.set(17, outside.get(17) + 1);
        MeshMembraneElements broken = new MeshMembraneElements(m.meshId(), m.meshVersion(), m.count(), m.inside(), outside,
                m.region(), m.n0(), m.n1(), m.n2(), m.n3(), m.area(), m.normalX(), m.normalY(), m.normalZ(), m.centroidX(),
                m.centroidY(), m.centroidZ());
        CartesianMesh rebuilt = MeshMapper.toCartesianMesh(MeshMapper.toDto(served, "0", "v"),
                volumeViaArrow(served, "v", 1 << 20), broken);
        assertNotEquals(CartesianMeshFactory.describe(rpc), CartesianMeshFactory.describe(rebuilt));
    }
}
