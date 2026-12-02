package cbit.vcell.solvers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URL;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;

/**
 * {@link CartesianMeshFactory} takes every finite volume fixture mesh apart and builds the same mesh back
 * (docs/api-v2-field-values-mesh-design.md section 2.5): equal by {@link CartesianMeshFactory#describe}, by
 * {@link CartesianMesh#compareEqual} and {@link CartesianMesh#compareMesh}, and in the lookups the desktop makes.
 */
@Tag("Fast")
public class CartesianMeshFactoryTest {

    /** The finite volume meshes in the repository: 2D and 3D, with and without membranes and subdomain files. */
    static Stream<String> fixtures() {
        return Stream.of(
                "/simdata/n5/ezequiel23/SimID_597714292_0_",      // 2D 15x15, 52 membrane elements
                "/simdata/n5/ezequiel23/SimID_868220316_0_",
                "/simdata/temp/SimID_1771409053_0_",              // 2D 101x101
                "/simdata/MembraneFrap3D/SimID_956955326_0_",     // 3D 21^3, 1,158 membrane elements
                "client:fv/SimID_1000_0_");                       // 3D 9x9x5, no membrane
    }

    static CartesianMesh read(String fixture) throws Exception {
        String base;
        if (fixture.startsWith("client:")) {
            base = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz")
                    .resolve(fixture.substring("client:".length())).toString();
        } else {
            URL url = CartesianMeshFactoryTest.class.getResource(fixture + ".mesh");
            assertTrue(url != null, "missing fixture " + fixture);
            String mesh = Paths.get(url.toURI()).toString();
            base = mesh.substring(0, mesh.length() - ".mesh".length());
        }
        File metrics = new File(base + ".meshmetrics");
        File subdomains = new File(base + ".subdomains");
        return CartesianMesh.readFromFiles(new File(base + ".mesh"), metrics.exists() ? metrics : null,
                subdomains.exists() ? subdomains : null);
    }

    static CartesianMesh rebuild(CartesianMesh mesh) {
        return CartesianMeshFactory.create(mesh.getISize(), mesh.getOrigin(), mesh.getExtent(),
                CartesianMeshFactory.volumeRegions(mesh), CartesianMeshFactory.membraneRegions(mesh),
                CartesianMeshFactory.volumeElementRegions(mesh), mesh.getMembraneElements(),
                CartesianMeshFactory.membraneElementRegions(mesh), CartesianMeshFactory.subdomainInfo(mesh));
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    public void everyFixtureRebuildsToTheSameMesh(String fixture) throws Exception {
        CartesianMesh original = read(fixture);
        CartesianMesh rebuilt = rebuild(original);
        assertEquals(CartesianMeshFactory.describe(original), CartesianMeshFactory.describe(rebuilt));
        assertTrue(original.compareEqual(rebuilt));
        assertTrue(CartesianMesh.compareMesh(original, rebuilt, new PrintWriter(new StringWriter())));
        assertSameLookups(original, rebuilt);
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    public void aRebuiltMeshSerializesAsTheOriginalDoes(String fixture) throws Exception {
        CartesianMesh original = read(fixture);
        CartesianMesh copy = serializeAndBack(rebuild(original));
        assertEquals(CartesianMeshFactory.describe(original), CartesianMeshFactory.describe(copy));
    }

    /** What the desktop reads from a mesh (PDEDataViewer, PDEDataContextPanel, DataInfoProvider, MembraneDataInfo). */
    static void assertSameLookups(CartesianMesh a, CartesianMesh b) throws Exception {
        assertEquals(a.getGeometryDimension(), b.getGeometryDimension());
        assertEquals(a.getNumVolumeRegions(), b.getNumVolumeRegions());
        assertEquals(a.getNumMembraneRegions(), b.getNumMembraneRegions());
        assertEquals(a.getVolumeRegionMapSubvolume(), b.getVolumeRegionMapSubvolume());
        assertEquals(a.hasSubvolumeInfo(), b.hasSubvolumeInfo());
        for (int i = 0; i < a.getNumVolumeElements(); i++) {
            assertEquals(a.getSubVolumeFromVolumeIndex(i), b.getSubVolumeFromVolumeIndex(i));
            assertEquals(a.getCoordinateFromVolumeIndex(i), b.getCoordinateFromVolumeIndex(i));
            if (CartesianMeshFactory.subdomainInfo(a) != null) {
                assertEquals(a.getCompartmentSubdomainNamefromVolIndex(i), b.getCompartmentSubdomainNamefromVolIndex(i));
            }
        }
        for (int i = 0; i < a.getNumMembraneElements(); i++) {
            assertEquals(a.getMembraneRegionIndex(i), b.getMembraneRegionIndex(i));
            assertEquals(a.getRegionMembraneSurfaceAreaFromMembraneIndex(i), b.getRegionMembraneSurfaceAreaFromMembraneIndex(i));
            if (CartesianMeshFactory.subdomainInfo(a) != null) {
                assertEquals(a.getMembraneSubdomainNamefromMemIndex(i), b.getMembraneSubdomainNamefromMemIndex(i));
            }
        }
        for (int r = 0; r < a.getNumVolumeRegions(); r++) {
            assertEquals(a.getVolumeROIFromVolumeRegionID(r), b.getVolumeROIFromVolumeRegionID(r));
        }
        for (int r = 0; r < a.getNumMembraneRegions(); r++) {
            assertEquals(a.getMembraneROIFromMembraneRegionID(r), b.getMembraneROIFromMembraneRegionID(r));
        }
    }

    static CartesianMesh serializeAndBack(CartesianMesh mesh) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(mesh);
        }
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))) {
            return (CartesianMesh) ois.readObject();
        }
    }

    /**
     * The data service shares one cached mesh between requests, and RPC's writeObject leaves its compressed bytes
     * beside its fields. Taking such a mesh apart must not inflate it again: that would replace the fields other
     * threads are reading.
     */
    @Test
    public void aMeshWithItsFieldsIsNeverInflatedAgain() throws Exception {
        CartesianMesh mesh = read("/simdata/MembraneFrap3D/SimID_956955326_0_");
        serializeAndBack(mesh);   // as RPC writes the cached mesh
        org.junit.jupiter.api.Assertions.assertNotNull(mesh.compressedBytes, "writeObject kept the compressed bytes");
        MeshRegionInfo info = mesh.meshRegionInfo;
        MembraneElement[] elements = mesh.membraneElements;
        SubdomainInfo subdomains = mesh.subdomainInfo;
        ISize size = mesh.size;
        String expected = CartesianMeshFactory.describe(mesh);
        rebuild(mesh);
        CartesianMeshFactory.isRepresentable(mesh);
        CartesianMeshFactory.subdomainInfo(mesh);
        org.junit.jupiter.api.Assertions.assertSame(info, mesh.meshRegionInfo);
        org.junit.jupiter.api.Assertions.assertSame(elements, mesh.membraneElements);
        org.junit.jupiter.api.Assertions.assertSame(subdomains, mesh.subdomainInfo);
        org.junit.jupiter.api.Assertions.assertSame(size, mesh.size);
        assertEquals(expected, CartesianMeshFactory.describe(mesh));

        // mapped from several threads at once, the fields stay the same objects and every description agrees
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Future<String>> answers = new java.util.ArrayList<>();
            for (int i = 0; i < 64; i++) {
                answers.add(pool.submit(() -> CartesianMeshFactory.describe(mesh)));
            }
            for (java.util.concurrent.Future<String> a : answers) {
                assertEquals(expected, a.get());
            }
        } finally {
            pool.shutdownNow();
        }
        org.junit.jupiter.api.Assertions.assertSame(info, mesh.meshRegionInfo);

        // negative control: an unconditional inflate, as the factory first did, replaces the fields
        mesh.inflate();
        org.junit.jupiter.api.Assertions.assertNotSame(info, mesh.meshRegionInfo);
    }

    /** A mesh that holds only its compressed bytes (what the desktop receives) is inflated once, by the getters. */
    @Test
    public void aSerializedMeshIsInflatedOnUse() throws Exception {
        CartesianMesh original = read("/simdata/n5/ezequiel23/SimID_597714292_0_");
        CartesianMesh copy = serializeAndBack(original);
        assertTrue(copy.size == null && copy.meshRegionInfo == null, "only compressed bytes before use");
        assertTrue(CartesianMeshFactory.isRepresentable(copy));
        MeshRegionInfo info = copy.meshRegionInfo;
        assertEquals(CartesianMeshFactory.describe(original), CartesianMeshFactory.describe(copy));
        org.junit.jupiter.api.Assertions.assertSame(info, copy.meshRegionInfo);
    }

    @Test
    public void regionIdsAbove255AreKept() {
        int[] regions = new int[300];
        for (int i = 0; i < regions.length; i++) {
            regions[i] = i;
        }
        List<CartesianMeshFactory.VolumeRegion> volumeRegions = java.util.stream.IntStream.range(0, 300)
                .mapToObj(i -> new CartesianMeshFactory.VolumeRegion(i, 0, 1.0, null)).toList();
        CartesianMesh mesh = CartesianMeshFactory.create(new ISize(300, 1, 1), new Origin(0, 0, 0),
                new Extent(1, 1, 1), volumeRegions, List.of(), regions, new MembraneElement[0], new int[0], null);
        assertEquals(299, mesh.getVolumeRegionIndex(299));
        assertEquals(256, CartesianMeshFactory.volumeElementRegions(mesh)[256]);
    }

    // ------------------------------------------------------------------ negative controls

    /** The comparison can fail: one volume element moved to another region is a different mesh. */
    @Test
    public void aChangedElementRegionIsADifferentMesh() throws Exception {
        CartesianMesh original = read("/simdata/temp/SimID_1771409053_0_");
        int[] regions = CartesianMeshFactory.volumeElementRegions(original);
        regions[0] = regions[0] == 0 ? 1 : 0;
        CartesianMesh changed = CartesianMeshFactory.create(original.getISize(), original.getOrigin(),
                original.getExtent(), CartesianMeshFactory.volumeRegions(original),
                CartesianMeshFactory.membraneRegions(original), regions, original.getMembraneElements(),
                CartesianMeshFactory.membraneElementRegions(original), CartesianMeshFactory.subdomainInfo(original));
        assertNotEquals(CartesianMeshFactory.describe(original), CartesianMeshFactory.describe(changed));
        // compareEqual does not see it: that is why the checks compare descriptions
        assertTrue(original.compareEqual(changed));
    }

    /** ... and a changed extent too, which neither compareEqual nor the lookups above see. */
    @Test
    public void aChangedExtentIsADifferentMesh() throws Exception {
        CartesianMesh original = read("/simdata/n5/ezequiel23/SimID_597714292_0_");
        Extent e = original.getExtent();
        CartesianMesh changed = CartesianMeshFactory.create(original.getISize(), original.getOrigin(),
                new Extent(Math.nextUp(e.getX()), e.getY(), e.getZ()), CartesianMeshFactory.volumeRegions(original),
                CartesianMeshFactory.membraneRegions(original), CartesianMeshFactory.volumeElementRegions(original),
                original.getMembraneElements(), CartesianMeshFactory.membraneElementRegions(original),
                CartesianMeshFactory.subdomainInfo(original));
        assertNotEquals(CartesianMeshFactory.describe(original), CartesianMeshFactory.describe(changed));
    }

    @Test
    public void wrongLengthsAndIndexesAreRefused() throws Exception {
        CartesianMesh m = read("/simdata/n5/ezequiel23/SimID_597714292_0_");
        List<CartesianMeshFactory.VolumeRegion> vr = CartesianMeshFactory.volumeRegions(m);
        List<CartesianMeshFactory.MembraneRegion> mr = CartesianMeshFactory.membraneRegions(m);
        int[] ver = CartesianMeshFactory.volumeElementRegions(m);
        int[] mer = CartesianMeshFactory.membraneElementRegions(m);
        MembraneElement[] me = m.getMembraneElements();
        assertThrows(IllegalArgumentException.class, () -> CartesianMeshFactory.create(m.getISize(), m.getOrigin(),
                m.getExtent(), vr, mr, java.util.Arrays.copyOf(ver, ver.length - 1), me, mer, null));
        assertThrows(IllegalArgumentException.class, () -> CartesianMeshFactory.create(m.getISize(), m.getOrigin(),
                m.getExtent(), vr, mr, ver, me, java.util.Arrays.copyOf(mer, mer.length - 1), null));
        MembraneElement[] shuffled = me.clone();
        shuffled[0] = me[1];
        shuffled[1] = me[0];
        assertThrows(IllegalArgumentException.class, () -> CartesianMeshFactory.create(m.getISize(), m.getOrigin(),
                m.getExtent(), vr, mr, ver, shuffled, mer, null));
        int[] negative = ver.clone();
        negative[3] = -1;
        assertThrows(IllegalArgumentException.class, () -> CartesianMeshFactory.create(m.getISize(), m.getOrigin(),
                m.getExtent(), vr, mr, negative, me, mer, null));
    }

    @Test
    public void otherMeshFamiliesAreNotRepresented() throws Exception {
        CartesianMeshMovingBoundary mb = CartesianMeshMovingBoundary.create(2, new ISize(12, 12, 1),
                new Origin(0, 0, 0.5), new Extent(1, 1, 0.5));
        assertFalse(CartesianMeshFactory.isRepresentable(mb));
        assertThrows(IllegalArgumentException.class, () -> CartesianMeshFactory.volumeRegions(mb));
        assertTrue(CartesianMeshFactory.isRepresentable(read("/simdata/n5/ezequiel23/SimID_597714292_0_")));
    }

    @Test
    public void aMovingBoundaryMeshIsBuiltFromItsFourValues() {
        CartesianMeshMovingBoundary mb = CartesianMeshMovingBoundary.create(2, new ISize(12, 12, 1),
                new Origin(-1, -2, 0.5), new Extent(3, 4, 0.5));
        assertEquals(2, mb.getDimension());
        assertEquals(2, mb.getGeometryDimension());
        assertEquals("(12,12,1)", mb.getISize().toString());
        assertEquals(144, mb.getNumVolumeElements());
        assertEquals(-2.0, mb.getOrigin().getY());
        assertEquals(4.0, mb.getExtent().getY());
    }
}
