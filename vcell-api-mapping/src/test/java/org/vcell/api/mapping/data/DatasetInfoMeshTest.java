package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ElementCenters;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.mapping.events.WireJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;

/**
 * {@code DatasetInfo}'s additive spatial fields (docs/api-v2-field-values-mesh-design.md §2.2): dimension, origin,
 * extent, lengthUnit and meshes, from each mesh family's fixture; absent for non-spatial results; and the new enums'
 * wire values (style §2.2).
 */
@Tag("Fast")
public class DatasetInfoMeshTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;

    @TempDir
    Path root;

    private DatasetInfo infoOf(DataFixtures.Fixture fixture, ResultsFormat format) throws Exception {
        DataFixtures.Server s = DataFixtures.install(fixture, root);
        CartesianMesh mesh = DataFixtures.overRpc(s.rpc().getMesh(DataFixtures.OWNER, s.id()));
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        DatasetInfo info = DatasetInfoMapper.toDto(fixture.simKey(), 0, fixture.simKey(), "v", true, format, times,
                new DataIdentifier[0], new AnnotatedFunction[0], false, false);
        return MeshMapperTest.viaJson(DatasetInfoMapper.withMesh(info, mesh), DatasetInfo.class);
    }

    @Test
    public void finiteVolume() throws Exception {
        DatasetInfo info = infoOf(DataFixtures.FV_2D_101, ResultsFormat.FINITE_VOLUME);
        assertEquals(2, info.dimension());
        assertEquals(3, info.origin().size());
        assertEquals(3, info.extent().size());
        assertEquals("um", info.lengthUnit());
        assertEquals(List.of(new MeshSummary("0", MeshKind.CARTESIAN, 0, info.times().size() - 1)), info.meshes());
        DatasetInfo d3 = infoOf(DataFixtures.FV_3D_MEMBRANE, ResultsFormat.FINITE_VOLUME);
        assertEquals(3, d3.dimension());
    }

    @Test
    public void movingBoundaryAndChombo() throws Exception {
        DatasetInfo mb = infoOf(DataFixtures.MOVING_BOUNDARY, ResultsFormat.MOVING_BOUNDARY);
        assertEquals(2, mb.dimension());
        assertEquals(MeshKind.MOVING_BOUNDARY, mb.meshes().get(0).kind());
        assertEquals(mb.times().size() - 1, mb.meshes().get(0).toTimeIndex());
        DatasetInfo chombo = infoOf(DataFixtures.CHOMBO, ResultsFormat.CHOMBO);
        assertEquals(3, chombo.dimension());
        assertEquals(MeshKind.CHOMBO, chombo.meshes().get(0).kind());
    }

    @Test
    public void nonSpatialResultsHaveNoSpatialFields() throws Exception {
        DatasetInfo info = DatasetInfoMapper.toDto("1", 0, "1", "v", true, ResultsFormat.NONSPATIAL,
                new double[]{0.0}, null, null, false, false);
        JsonNode node = JSON.readTree(JSON.writeValueAsString(info));
        for (String f : List.of("dimension", "origin", "extent", "lengthUnit", "meshes")) {
            assertFalse(node.has(f), f + " is absent");
        }
        assertNull(JSON.readValue(JSON.writeValueAsString(info), DatasetInfo.class).meshes());
    }

    @Test
    public void noSavedTimeIsNoMesh() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_2D_15, root);
        CartesianMesh mesh = s.rpc().getMesh(DataFixtures.OWNER, s.id());
        DatasetInfo info = DatasetInfoMapper.toDto("1", 0, "1", "v", false, ResultsFormat.FINITE_VOLUME, null, null,
                null, false, false);
        DatasetInfo spatial = DatasetInfoMapper.withMesh(info, mesh);
        assertEquals(List.of(), spatial.meshes());
        assertEquals(2, spatial.dimension());
        assertThrows(IllegalArgumentException.class, () -> DatasetInfoMapper.withMesh(spatial, mesh));
    }

    @Test
    public void newEnumsHaveKebabWireValuesAndTolerateNewOnes() throws Exception {
        for (MeshKind k : MeshKind.values()) {
            assertEquals(k.name().toLowerCase().replace('_', '-'), k.value());
        }
        for (ElementCenters c : ElementCenters.values()) {
            assertEquals(c.name().toLowerCase().replace('_', '-'), c.value());
        }
        assertEquals("\"moving-boundary\"", JSON.writeValueAsString(MeshKind.MOVING_BOUNDARY));
        assertEquals("\"cell-centers\"", JSON.writeValueAsString(ElementCenters.CELL_CENTERS));
        assertEquals(MeshKind.UNKNOWN, JSON.readValue("\"unstructured\"", MeshKind.class));
        assertEquals(ElementCenters.UNKNOWN, JSON.readValue("\"vertices\"", ElementCenters.class));
        assertEquals(MeshKind.UNKNOWN, JSON.readValue("\"unknown\"", MeshKind.class));
        assertTrue(MeshMapper.elementCentersOf(MeshKind.CARTESIAN) == ElementCenters.NODES);
    }
}
