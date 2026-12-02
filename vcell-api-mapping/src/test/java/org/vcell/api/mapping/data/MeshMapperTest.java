package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.ElementCenters;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshSubdomain;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.mapping.events.WireJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.CartesianMeshMovingBoundary;
import cbit.vcell.solvers.MembraneElement;

/**
 * {@link MeshMapper} on every mesh family in the repository's fixtures (docs/api-v2-field-values-mesh-design.md
 * §7.2, §7.3): the mesh RPC {@code getMesh} answers, mapped to the wire, through JSON and back, is the same mesh the
 * desktop holds today (desktop equivalence); the wire records survive the domain and back; the element tables are
 * column-major JSON; and each rule has a negative control that shows the check can fail.
 */
@Tag("Fast")
public class MeshMapperTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;

    @TempDir
    Path root;

    static Stream<DataFixtures.Fixture> finiteVolume() {
        return DataFixtures.finiteVolume();
    }

    /** What the desktop holds after D5 today. */
    private CartesianMesh rpcMesh(DataFixtures.Fixture fixture) throws Exception {
        DataFixtures.Server s = DataFixtures.install(fixture, root);
        return DataFixtures.overRpc(s.rpc().getMesh(DataFixtures.OWNER, s.id()));
    }

    /** The server's three answers, as JSON text and read back, then the desktop's rebuild. */
    private static CartesianMesh overV2(CartesianMesh served) throws Exception {
        Mesh mesh = viaJson(MeshMapper.toDto(served, MeshMapper.MESH_ID, "v1"), Mesh.class);
        MeshVolumeElements volume = viaJson(MeshMapper.volumeElementsToDto(served, MeshMapper.MESH_ID, "v1"),
                MeshVolumeElements.class);
        MeshMembraneElements membrane = viaJson(MeshMapper.membraneElementsToDto(served, MeshMapper.MESH_ID, "v1",
                null), MeshMembraneElements.class);
        return MeshMapper.toCartesianMesh(mesh, volume, membrane);
    }

    static <T> T viaJson(T value, Class<T> type) throws Exception {
        return JSON.readValue(JSON.writeValueAsString(value), type);
    }

    // ------------------------------------------------------------------ desktop equivalence

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void theRebuiltMeshIsTheMeshRpcAnswers(DataFixtures.Fixture fixture) throws Exception {
        CartesianMesh rpc = rpcMesh(fixture);
        CartesianMesh v2 = overV2(rpcMesh(fixture));
        assertEquals(CartesianMeshFactory.describe(rpc), CartesianMeshFactory.describe(v2));
        rpc.getMembraneElements();   // compareEqual reads the fields directly: inflate the RPC copy first
        assertTrue(rpc.compareEqual(v2), "compareEqual");
        assertTrue(CartesianMesh.compareMesh(rpc, v2, new PrintWriter(new StringWriter())), "compareMesh");
        assertSameLookups(rpc, v2);
    }

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void wireRecordsSurviveTheDomainAndBack(DataFixtures.Fixture fixture) throws Exception {
        CartesianMesh served = rpcMesh(fixture);
        Mesh mesh = MeshMapper.toDto(served, "0", "v1");
        MeshVolumeElements volume = MeshMapper.volumeElementsToDto(served, "0", "v1");
        MeshMembraneElements membrane = MeshMapper.membraneElementsToDto(served, "0", "v1", null);
        CartesianMesh rebuilt = MeshMapper.toCartesianMesh(mesh, volume, membrane);
        assertEquals(mesh, MeshMapper.toDto(rebuilt, "0", "v1"));
        assertEquals(volume, MeshMapper.volumeElementsToDto(rebuilt, "0", "v1"));
        assertEquals(membrane, MeshMapper.membraneElementsToDto(rebuilt, "0", "v1", null));
    }

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void theStructureDescribesTheFixture(DataFixtures.Fixture fixture) throws Exception {
        CartesianMesh served = rpcMesh(fixture);
        Mesh mesh = MeshMapper.toDto(served, "0", "v1");
        assertEquals(MeshKind.CARTESIAN, mesh.kind());
        assertEquals(ElementCenters.NODES, mesh.elementCenters());
        assertEquals(served.getGeometryDimension(), mesh.dimension());
        assertEquals(mesh.size().get(0) * mesh.size().get(1) * mesh.size().get(2), mesh.volumeElementCount());
        assertEquals(served.getNumVolumeRegions(), mesh.volumeRegions().size());
        assertEquals(served.getNumMembraneRegions(), mesh.membraneRegions().size());
        assertTrue(mesh.subdomains() != null && !mesh.subdomains().isEmpty(), "every fixture names its subdomains");
        // every volume region names its compartment, and every membrane region its membrane
        Set<String> compartments = new TreeSet<>(), membranes = new TreeSet<>();
        for (MeshSubdomain s : mesh.subdomains()) {
            (s.handle() != null ? compartments : membranes).add(s.name());
        }
        mesh.volumeRegions().forEach(r -> assertTrue(compartments.contains(r.subdomain()), r.toString()));
        mesh.membraneRegions().forEach(r -> assertTrue(membranes.contains(r.membrane()), r.toString()));
        // FM-6: element i of an axis is where CartesianMesh puts it
        int last = mesh.volumeElementCount() - 1;
        double x = mesh.origin().get(0) + mesh.extent().get(0);   // the last element lies on origin + extent
        assertEquals(served.getCoordinateFromVolumeIndex(last).getX(), x, 1e-12 * Math.abs(x) + 1e-15);
    }

    @Test
    public void theFixturesCoverWhatTheyShould() throws Exception {
        Mesh d2 = MeshMapper.toDto(rpcMesh(DataFixtures.FV_2D_101), "0", "v");
        assertEquals(2, d2.dimension());
        assertEquals(List.of(101, 101, 1), d2.size());
        assertEquals(10201, d2.volumeElementCount());
        assertEquals(236, d2.membraneElementCount());
    }

    @Test
    public void the3dMembraneFixture() throws Exception {
        Mesh d3 = MeshMapper.toDto(rpcMesh(DataFixtures.FV_3D_MEMBRANE), "0", "v");
        assertEquals(3, d3.dimension());
        assertEquals(9261, d3.volumeElementCount());
        assertEquals(1158, d3.membraneElementCount());
        MeshMembraneElements m = MeshMapper.membraneElementsToDto(rpcMesh(DataFixtures.FV_3D_MEMBRANE), "0", "v", null);
        assertFalse(m.area().contains(null), "this fixture stored metrics for every element");
    }

    /** What the desktop reads from a mesh (PDEDataViewer, PDEDataContextPanel, DataInfoProvider, MembraneDataInfo). */
    static void assertSameLookups(CartesianMesh a, CartesianMesh b) throws Exception {
        assertEquals(a.getVolumeRegionMapSubvolume(), b.getVolumeRegionMapSubvolume());
        for (int i = 0; i < a.getNumVolumeElements(); i++) {
            assertEquals(a.getSubVolumeFromVolumeIndex(i), b.getSubVolumeFromVolumeIndex(i));
            assertEquals(a.getCompartmentSubdomainNamefromVolIndex(i), b.getCompartmentSubdomainNamefromVolIndex(i));
            assertEquals(a.getCoordinateFromVolumeIndex(i), b.getCoordinateFromVolumeIndex(i));
        }
        for (int i = 0; i < a.getNumMembraneElements(); i++) {
            assertEquals(a.getMembraneSubdomainNamefromMemIndex(i), b.getMembraneSubdomainNamefromMemIndex(i));
            assertEquals(a.getRegionMembraneSurfaceAreaFromMembraneIndex(i), b.getRegionMembraneSurfaceAreaFromMembraneIndex(i));
            assertEquals(a.getCoordinateFromMembraneIndex(i), b.getCoordinateFromMembraneIndex(i));
        }
    }

    // ------------------------------------------------------------------ other families

    @Test
    public void aMovingBoundaryMeshIsItsGridOnly() throws Exception {
        CartesianMesh rpc = rpcMesh(DataFixtures.MOVING_BOUNDARY);
        assertInstanceOf(CartesianMeshMovingBoundary.class, rpc);
        Mesh mesh = viaJson(MeshMapper.toDto(rpc, "0", "v"), Mesh.class);
        assertEquals(MeshKind.MOVING_BOUNDARY, mesh.kind());
        assertEquals(ElementCenters.CELL_CENTERS, mesh.elementCenters());
        assertEquals(2, mesh.dimension());
        assertEquals(List.of(12, 12, 1), mesh.size());
        assertEquals(144, mesh.volumeElementCount());
        assertEquals(0, mesh.membraneElementCount());
        assertEquals(List.of(), mesh.volumeRegions());
        assertNull(mesh.subdomains());
        CartesianMeshMovingBoundary back = (CartesianMeshMovingBoundary) MeshMapper.toCartesianMesh(mesh, null, null);
        CartesianMeshMovingBoundary original = (CartesianMeshMovingBoundary) rpc;
        assertEquals(original.getDimension(), back.getDimension());
        assertEquals(original.getISize().toString(), back.getISize().toString());
        assertTrue(original.getOrigin().compareEqual(back.getOrigin()));
        assertTrue(original.getExtent().compareEqual(back.getExtent()));
        for (int i = 0; i < original.getNumVolumeElements(); i++) {
            assertEquals(original.getCoordinateFromVolumeIndex(i), back.getCoordinateFromVolumeIndex(i));
        }
        // no element tables: a moving boundary mesh has no regions
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.volumeElementsToDto(rpc, "0", "v"));
    }

    @Test
    public void aChomboMeshStaysOnRpc() throws Exception {
        CartesianMesh rpc = rpcMesh(DataFixtures.CHOMBO);
        assertEquals(MeshKind.CHOMBO, MeshMapper.kindOf(rpc));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toDto(rpc, "0", "v"));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.volumeElementsToDto(rpc, "0", "v"));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.membraneElementsToDto(rpc, "0", "v", null));
    }

    // ------------------------------------------------------------------ metrics and columns

    @Test
    public void metricsNotStoredAreNullNotTheSentinel() throws Exception {
        DataFixtures.install(DataFixtures.FV_2D_15, root);
        Path userDir = root.resolve("primary").resolve(DataFixtures.OWNER.getName());
        String base = userDir.resolve("SimID_597714292_0_").toString();
        CartesianMesh withoutMetrics = CartesianMesh.readFromFiles(new java.io.File(base + ".mesh"), null,
                new java.io.File(base + ".subdomains"));
        assertEquals(MembraneElement.AREA_UNDEFINED, withoutMetrics.getMembraneElements()[0].getArea());
        MeshMembraneElements m = viaJson(MeshMapper.membraneElementsToDto(withoutMetrics, "0", "v", null),
                MeshMembraneElements.class);
        assertTrue(m.area().stream().allMatch(a -> a == null), "AREA_UNDEFINED is missing on the wire");
        assertTrue(m.centroidZ().stream().allMatch(a -> a == null));
        assertTrue(JSON.readTree(JSON.writeValueAsString(m)).get("area").get(0).isNull());
        CartesianMesh back = MeshMapper.toCartesianMesh(MeshMapper.toDto(withoutMetrics, "0", "v"),
                MeshMapper.volumeElementsToDto(withoutMetrics, "0", "v"), m);
        assertEquals(CartesianMeshFactory.describe(withoutMetrics), CartesianMeshFactory.describe(back));
        assertNull(back.getMembraneElements()[0].getNormal());
    }

    @Test
    public void onlyTheColumnsAskedForArePresent() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_2D_101);
        MeshMembraneElements m = MeshMapper.membraneElementsToDto(served, "0", "v", List.of("region", "inside", "outside"));
        JsonNode node = JSON.readTree(JSON.writeValueAsString(m));
        Set<String> arrays = new TreeSet<>();
        for (Iterator<String> it = node.fieldNames(); it.hasNext(); ) {
            String f = it.next();
            if (node.get(f).isArray()) arrays.add(f);
        }
        assertEquals(new TreeSet<>(List.of("inside", "outside", "region")), arrays);
        assertEquals(236, node.get("count").asInt());
        assertEquals(MeshMapper.MEMBRANE_COLUMNS, List.copyOf(MeshMapper.membraneColumns(null)));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.membraneColumns(List.of("area", "volume")));
        // the desktop's rebuild needs every column
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(MeshMapper.toDto(served, "0", "v"),
                MeshMapper.volumeElementsToDto(served, "0", "v"), m));
    }

    /**
     * The JSON element tables are column-major: one array per column, one entry per element in element index
     * order, beside the scalars meshId, meshVersion and count. This is the shape the viewer's
     * {@code toElementTable} (webapp-viewer/data.js) reads.
     */
    @Test
    public void elementTablesAreColumnMajorJson() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_2D_15);
        JsonNode volume = JSON.readTree(JSON.writeValueAsString(MeshMapper.volumeElementsToDto(served, "0", "v")));
        assertEquals(225, volume.get("count").asInt());
        assertTrue(volume.get("region").isArray());
        assertEquals(225, volume.get("region").size());
        for (int i = 0; i < 225; i++) {
            assertEquals(served.getVolumeRegionIndex(i), volume.get("region").get(i).asInt());
        }
        JsonNode membrane = JSON.readTree(JSON.writeValueAsString(MeshMapper.membraneElementsToDto(served, "0", "v", null)));
        for (String column : MeshMapper.MEMBRANE_COLUMNS) {
            assertEquals(52, membrane.get(column).size(), column);
        }
        assertEquals(served.getMembraneElements()[7].getInsideVolumeIndex(), membrane.get("inside").get(7).asInt());
        assertEquals(served.getMembraneElements()[7].getArea(), (float) membrane.get("area").get(7).asDouble());
    }

    // ------------------------------------------------------------------ negative controls

    /** The equivalence check fails on a table whose rows are not in element index order. */
    @Test
    public void aReorderedVolumeColumnIsDetected() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_2D_101);
        MeshVolumeElements volume = MeshMapper.volumeElementsToDto(served, "0", "v");
        // rows one element late (an off-by-one writer); the fixture's region map is symmetric in x and y, so a
        // transposed writer would go unseen on it, and a shift cannot
        List<Integer> shifted = new ArrayList<>(volume.region());
        java.util.Collections.rotate(shifted, 1);
        assertNotEquals(volume.region(), shifted);
        CartesianMesh broken = MeshMapper.toCartesianMesh(MeshMapper.toDto(served, "0", "v"),
                new MeshVolumeElements("0", "v", volume.count(), shifted),
                MeshMapper.membraneElementsToDto(served, "0", "v", null));
        assertNotEquals(CartesianMeshFactory.describe(served), CartesianMeshFactory.describe(broken));
    }

    /** ... and on a membrane table that lost the solver's neighbour order. */
    @Test
    public void aChangedNeighbourIsDetected() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_3D_MEMBRANE);
        MeshMembraneElements m = MeshMapper.membraneElementsToDto(served, "0", "v", null);
        List<Integer> n0 = new ArrayList<>(m.n0());
        List<Integer> n1 = new ArrayList<>(m.n1());
        n0.set(0, m.n1().get(0));
        n1.set(0, m.n0().get(0));
        MeshMembraneElements swapped = new MeshMembraneElements(m.meshId(), m.meshVersion(), m.count(), m.inside(),
                m.outside(), m.region(), n0, n1, m.n2(), m.n3(), m.area(), m.normalX(), m.normalY(), m.normalZ(),
                m.centroidX(), m.centroidY(), m.centroidZ());
        CartesianMesh broken = MeshMapper.toCartesianMesh(MeshMapper.toDto(served, "0", "v"),
                MeshMapper.volumeElementsToDto(served, "0", "v"), swapped);
        assertNotEquals(CartesianMeshFactory.describe(served), CartesianMeshFactory.describe(broken));
    }

    /** ... and on a structure without its subdomains, which the desktop's membrane names come from. */
    @Test
    public void droppedSubdomainsAreDetected() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_2D_15);
        Mesh mesh = MeshMapper.toDto(served, "0", "v");
        Mesh without = new Mesh(mesh.meshId(), mesh.kind(), mesh.dimension(), mesh.size(), mesh.origin(),
                mesh.extent(), mesh.elementCenters(), mesh.volumeElementCount(), mesh.membraneElementCount(),
                mesh.volumeRegions(), mesh.membraneRegions(), null, mesh.meshVersion());
        CartesianMesh broken = MeshMapper.toCartesianMesh(without, MeshMapper.volumeElementsToDto(served, "0", "v"),
                MeshMapper.membraneElementsToDto(served, "0", "v", null));
        assertNotEquals(CartesianMeshFactory.describe(served), CartesianMeshFactory.describe(broken));
    }

    /** The structure and the two tables are three requests: tables of another mesh or version are not stitched in. */
    @Test
    public void tablesOfAnotherMeshOrVersionAreRefused() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_2D_15);
        Mesh mesh = MeshMapper.toDto(served, "0", "v1");
        MeshVolumeElements volume = MeshMapper.volumeElementsToDto(served, "0", "v1");
        MeshMembraneElements membrane = MeshMapper.membraneElementsToDto(served, "0", "v1", null);
        MeshMapper.toCartesianMesh(mesh, volume, membrane);   // the same version: accepted
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(mesh,
                MeshMapper.volumeElementsToDto(served, "0", "v2"), membrane));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(mesh, volume,
                MeshMapper.membraneElementsToDto(served, "0", "v2", null)));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(mesh,
                MeshMapper.volumeElementsToDto(served, "1", "v1"), membrane));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(mesh, volume,
                MeshMapper.membraneElementsToDto(served, "1", "v1", null)));
    }

    @Test
    public void tablesThatDisagreeWithTheStructureAreRefused() throws Exception {
        CartesianMesh served = rpcMesh(DataFixtures.FV_2D_15);
        Mesh mesh = MeshMapper.toDto(served, "0", "v");
        MeshVolumeElements volume = MeshMapper.volumeElementsToDto(served, "0", "v");
        MeshMembraneElements m = MeshMapper.membraneElementsToDto(served, "0", "v", null);
        MeshVolumeElements shortVolume = new MeshVolumeElements("0", "v", 224, volume.region().subList(0, 224));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(mesh, shortVolume, m));
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(mesh, volume, null));
        // a metric that is not a float never came from a server
        List<Double> area = new ArrayList<>(m.area());
        area.set(0, 0.1);
        MeshMembraneElements notFloat = new MeshMembraneElements(m.meshId(), m.meshVersion(), m.count(), m.inside(),
                m.outside(), m.region(), m.n0(), m.n1(), m.n2(), m.n3(), area, m.normalX(), m.normalY(), m.normalZ(),
                m.centroidX(), m.centroidY(), m.centroidZ());
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(mesh, volume, notFloat));
        Mesh unknown = new Mesh("0", MeshKind.UNKNOWN, 2, mesh.size(), mesh.origin(), mesh.extent(),
                ElementCenters.UNKNOWN, 0, 0, List.of(), List.of(), null, "v");
        assertThrows(IllegalArgumentException.class, () -> MeshMapper.toCartesianMesh(unknown, volume, m));
    }
}
