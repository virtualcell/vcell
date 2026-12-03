package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.data.VolumeRegion;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;

import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.MembraneElement;
import cbit.vcell.solvers.SubdomainInfo;
import cbit.vcell.solvers.SubdomainInfo.CompartmentSubdomainInfo;
import cbit.vcell.solvers.SubdomainInfo.MembraneSubdomainInfo;

/**
 * A mesh built to break what the fixtures cannot (their compartment handles equal their region ids, each compartment
 * is one region, and each has one membrane): compartment handles that are not region ids, a compartment of two
 * volume regions, and two membranes, one of them in two membrane regions. {@link MeshMapper} must rebuild it and the
 * FM-5 masks must follow names, not ids.
 *
 * <pre>
 *   volume elements (4 x 2), by volume region      regions: id handle subdomain
 *     y=0:  0 1 2 1                                         0    5     ec
 *     y=1:  0 3 3 0                                         1    2     cyt
 *                                                           2    9     nuc
 *   membranes: pm (cyt | ec), ne (nuc | cyt)                3    2     cyt
 *   membrane regions: 0 pm (1|0), 1 ne (2|1), 2 pm (3|0)
 *   membrane elements: 0 (1|0) region 0, 1 (2|3) region 1, 2 (5|4) region 2, 3 (6|7) region 2
 * </pre>
 */
@Tag("Fast")
public class SyntheticMeshTest {

    static final int[] VOLUME_REGIONS = {0, 1, 2, 1, 0, 3, 3, 0};
    static final int[] HANDLES = {5, 2, 9, 2};

    static CartesianMesh mesh() throws Exception {
        List<CartesianMeshFactory.VolumeRegion> volumes = List.of(
                new CartesianMeshFactory.VolumeRegion(0, 5, 3.0, "ec"),
                new CartesianMeshFactory.VolumeRegion(1, 2, 2.0, "cyt"),
                new CartesianMeshFactory.VolumeRegion(2, 9, 1.0, "nuc"),
                new CartesianMeshFactory.VolumeRegion(3, 2, 2.0, "cyt"));
        List<CartesianMeshFactory.MembraneRegion> membranes = List.of(
                new CartesianMeshFactory.MembraneRegion(0, 1, 0, 1.5),
                new CartesianMeshFactory.MembraneRegion(1, 2, 1, 0.5),
                new CartesianMeshFactory.MembraneRegion(2, 3, 0, 1.0));
        MembraneElement[] elements = {
                new MembraneElement(0, 1, 0, 2, -1, -1, -1, 0.5f, 1f, 0f, 0f, 0.25f, 0.5f, 0f),
                new MembraneElement(1, 2, 3, -1, -1, -1, -1, 0.5f, -1f, 0f, 0f, 2.5f, 0.5f, 0f),
                new MembraneElement(2, 5, 4, 0, 3, -1, -1, 0.5f, 0f, 1f, 0f, 0.75f, 1.5f, 0f),
                new MembraneElement(3, 6, 7, 2, -1, -1, -1, 0.5f, 0f, -1f, 0f, 2.75f, 1.5f, 0f)};
        CompartmentSubdomainInfo ec = new CompartmentSubdomainInfo("ec", 5);
        CompartmentSubdomainInfo cyt = new CompartmentSubdomainInfo("cyt", 2);
        CompartmentSubdomainInfo nuc = new CompartmentSubdomainInfo("nuc", 9);
        SubdomainInfo subdomains = new SubdomainInfo(new CompartmentSubdomainInfo[]{ec, cyt, nuc},
                new MembraneSubdomainInfo[]{new MembraneSubdomainInfo("pm", cyt, ec),
                        new MembraneSubdomainInfo("ne", nuc, cyt)});
        return CartesianMeshFactory.create(new ISize(4, 2, 1), new Origin(0, 0, 0), new Extent(3, 1, 1), volumes,
                membranes, VOLUME_REGIONS.clone(), elements, new int[]{0, 1, 2, 2}, subdomains);
    }

    private static CartesianMesh overV2(Mesh mesh, MeshVolumeElements v, MeshMembraneElements m) throws Exception {
        return MeshMapper.toCartesianMesh(MeshMapperTest.viaJson(mesh, Mesh.class),
                MeshMapperTest.viaJson(v, MeshVolumeElements.class), MeshMapperTest.viaJson(m, MeshMembraneElements.class));
    }

    private static BitSet bits(int... set) {
        BitSet b = new BitSet();
        for (int i : set) b.set(i);
        return b;
    }

    // ------------------------------------------------------------------ the mapper

    @Test
    public void theMeshRoundTripsWithHandlesAndNames() throws Exception {
        CartesianMesh mesh = mesh();
        Mesh dto = MeshMapper.toDto(mesh, "0", "v");
        assertEquals(List.of(5, 2, 9, 2), dto.volumeRegions().stream().map(VolumeRegion::subdomainHandle).toList());
        assertEquals(List.of("ec", "cyt", "nuc", "cyt"), dto.volumeRegions().stream().map(VolumeRegion::subdomain).toList());
        assertEquals(List.of("pm", "ne", "pm"), dto.membraneRegions().stream()
                .map(org.vcell.api.dto.data.MembraneRegion::membrane).toList());
        CartesianMesh back = overV2(dto, MeshMapper.volumeElementsToDto(mesh, "0", "v"),
                MeshMapper.membraneElementsToDto(mesh, "0", "v", null));
        assertEquals(CartesianMeshFactory.describe(mesh), CartesianMeshFactory.describe(back));
        MeshMapperTest.assertSameLookups(mesh, back);
        for (int i = 0; i < VOLUME_REGIONS.length; i++) {
            assertEquals(HANDLES[VOLUME_REGIONS[i]], back.getSubVolumeFromVolumeIndex(i), "handle of element " + i);
        }
        assertEquals(List.of("pm", "ne", "pm", "pm"), java.util.stream.IntStream.range(0, 4).mapToObj(i -> {
            try {
                return back.getMembraneSubdomainNamefromMemIndex(i);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).toList());
    }

    /** Negative control: a mapper that put the handle where the region id goes builds another mesh. */
    @Test
    public void swappedRegionIdAndHandleAreDetected() throws Exception {
        CartesianMesh mesh = mesh();
        Mesh dto = MeshMapper.toDto(mesh, "0", "v");
        List<VolumeRegion> swapped = new ArrayList<>();
        for (VolumeRegion r : dto.volumeRegions()) {
            swapped.add(new VolumeRegion(r.subdomainHandle(), r.subdomain(), r.volume(), r.index()));
        }
        Mesh broken = new Mesh(dto.meshId(), dto.kind(), dto.dimension(), dto.size(), dto.origin(), dto.extent(),
                dto.elementCenters(), dto.volumeElementCount(), dto.membraneElementCount(), List.copyOf(swapped),
                dto.membraneRegions(), dto.subdomains(), dto.meshVersion());
        CartesianMesh back = overV2(broken, MeshMapper.volumeElementsToDto(mesh, "0", "v"),
                MeshMapper.membraneElementsToDto(mesh, "0", "v", null));
        assertNotEquals(CartesianMeshFactory.describe(mesh), CartesianMeshFactory.describe(back));
        // and FM-5's mask follows it astray: the names now hang on the wrong regions
        BitSet right = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, "cyt");
        BitSet wrong = FieldValuesMapper.outsideDomain(back, VariableKind.VOLUME, "cyt");
        assertNotEquals(right, wrong);
    }

    // ------------------------------------------------------------------ FM-5 masks

    @Test
    public void aCompartmentOfTwoRegions() throws Exception {
        CartesianMesh mesh = mesh();
        // cyt is regions 1 and 3: elements 1, 3, 5, 6
        assertEquals(bits(0, 2, 4, 7), FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, "cyt"));
        assertArrayEquals(new int[]{1, 3, 5, 6}, FieldValuesMapper.elementsOf(mesh, VariableKind.VOLUME, "cyt"));
        assertEquals(bits(0, 2), FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME_REGION, "cyt"));
        assertEquals(bits(0, 1, 3, 4, 5, 6, 7), FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, "nuc"));
        assertEquals(bits(1, 2, 3, 5, 6), FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, "ec"));
    }

    @Test
    public void eachMembrane() throws Exception {
        CartesianMesh mesh = mesh();
        assertEquals(bits(1), FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE, "pm"));
        assertEquals(bits(0, 2, 3), FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE, "ne"));
        assertEquals(bits(1), FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE_REGION, "pm"));
        assertEquals(bits(0, 2), FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE_REGION, "ne"));
        assertArrayEquals(new int[]{0, 2, 3}, FieldValuesMapper.elementsOf(mesh, VariableKind.MEMBRANE, "pm"));
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE, "cyt"));
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.elementsOf(mesh, VariableKind.VOLUME, "pm"));
    }

    /**
     * A state variable on pm is 0.0 off pm (element 1): masked by pm it comes back bit-identical; masked by the
     * wrong membrane (negative control) it loses its values on pm.
     */
    @Test
    public void theWrongMembraneIsDetected() throws Exception {
        CartesianMesh mesh = mesh();
        double[] values = {1.0, 0.0, 3.0, 4.0};
        for (String membrane : List.of("pm", "ne")) {
            FieldValues wire = MeshMapperTest.viaJson(FieldValuesMapper.toDto("J", VariableKind.MEMBRANE, "pm", 0, 0.0,
                    "0", null, "v", values, FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE, membrane)),
                    FieldValues.class);
            double[] back = FieldValuesMapper.toSimDataBlock(wire, DataFixtures.OWNER, "1", 0L, 0.0).getData();
            if (membrane.equals("pm")) {
                assertEquals(-1, FieldValuesMapperTest.firstDifference(values, back, null));
            } else {
                assertNotEquals(-1, FieldValuesMapperTest.firstDifference(values, back, null));
            }
        }
    }
}
