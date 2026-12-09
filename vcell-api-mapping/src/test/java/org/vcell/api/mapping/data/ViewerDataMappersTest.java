package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import cbit.vcell.math.VariableType.VariableDomain;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VtuDomainKind;
import org.vcell.api.dto.data.VtuFieldValues;
import org.vcell.api.dto.data.VtuMeshes;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

/**
 * Round trips of the 3D viewer's thin v2 data mappers (docs/api-v2-3d-viewer-data-design.md §5; build step 3): every
 * RPC class the desktop holds today maps to the wire and back unchanged, through Arrow (with its row-count check) and
 * JSON; and the requests' checks.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class ViewerDataMappersTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;

    private static byte[] bytes(ArrowStream stream) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ VTU

    @Test
    public void vtuVariablesRoundTrip() throws Exception {
        VtuVarInfo[] infos = {
                new VtuVarInfo("C_cyt", "(subdomain1)  C_cyt", "subdomain1", VariableDomain.VARIABLEDOMAIN_VOLUME, null,
                        VtuVarInfo.DataType.CellData, false),
                new VtuVarInfo("boxlevel", "(subdomain1)  boxlevel", "subdomain1", VariableDomain.VARIABLEDOMAIN_VOLUME,
                        null, VtuVarInfo.DataType.CellData, true),
                new VtuVarInfo("f", "f", "membrane", VariableDomain.VARIABLEDOMAIN_MEMBRANE, "C_cyt + 1",
                        VtuVarInfo.DataType.PointData, false),
                new VtuVarInfo("odd", "odd", "x", null, null, VtuVarInfo.DataType.CellData, false),
                new VtuVarInfo("u", "u", "x", VariableDomain.VARIABLEDOMAIN_UNKNOWN, null, VtuVarInfo.DataType.CellData, false)};
        VtuVariables dto = JSON.readValue(JSON.writeValueAsString(VtuMapper.toDto("rv", infos)), VtuVariables.class);
        assertEquals(VtuDomainKind.UNDETERMINED, dto.variables().get(4).domainKind(), "the domain's UNKNOWN is sent as undetermined");
        assertNull(dto.variables().get(3).domainKind());
        VtuVarInfo[] back = VtuMapper.fromDto(dto);
        for (int i = 0; i < infos.length; i++) {
            assertEquals(infos[i].name, back[i].name);
            assertEquals(infos[i].displayName, back[i].displayName);
            assertEquals(infos[i].domainName, back[i].domainName);
            assertEquals(infos[i].variableDomain, back[i].variableDomain);
            assertEquals(infos[i].functionExpression, back[i].functionExpression);
            assertEquals(infos[i].dataType, back[i].dataType);
            assertEquals(infos[i].bMeshVariable, back[i].bMeshVariable);
        }
        assertEquals("C_cyt", VtuMapper.find(infos, "C_cyt", "subdomain1").name);
        assertNull(VtuMapper.find(infos, "C_cyt", "membrane"), "a variable is named by its name and domain");
        // a value added later reads as unknown
        assertEquals(VtuDomainKind.UNKNOWN, JSON.readValue("\"filament\"", VtuDomainKind.class));
    }

    @Test
    public void vtuMeshesRoundTripThroughArrowAndJson() throws Exception {
        VtuFileContainer c = new VtuFileContainer();
        c.addVtuMesh(new VtuFileContainer.VtuMesh("subdomain1", 0.0, "<VTKFile/>".getBytes()));
        c.addVtuMesh(new VtuFileContainer.VtuMesh("membrane", 0.5, new byte[]{0, 1, 2, (byte) 255}));
        byte[] arrow = bytes(VtuMapper.meshesToArrow(c, 3, "mv"));
        VtuFileContainer back = VtuMapper.meshesFromArrow(new ByteArrayInputStream(arrow));
        VtuFileContainer json = VtuMapper.meshesFromDto(JSON.readValue(JSON.writeValueAsString(VtuMapper.meshesToDto(c, 3, "mv")),
                VtuMeshes.class));
        for (VtuFileContainer b : List.of(back, json)) {
            assertEquals(2, b.getVtuMeshes().size());
            for (int i = 0; i < 2; i++) {
                assertEquals(c.getVtuMeshes().get(i).domainName, b.getVtuMeshes().get(i).domainName);
                assertEquals(c.getVtuMeshes().get(i).time, b.getVtuMeshes().get(i).time);
                assertArrayEquals(c.getVtuMeshes().get(i).vtuMeshContents, b.getVtuMeshes().get(i).vtuMeshContents);
            }
        }
        // truncated: the row count catches it
        byte[] cut = Arrays.copyOf(arrow, arrow.length / 2);
        assertThrows(Exception.class, () -> VtuMapper.meshesFromArrow(new ByteArrayInputStream(cut)));
    }

    @Test
    public void vtuValuesMissingChomboSentinelIsFilledBack() throws Exception {
        double[] values = {1.0, FieldValuesMapper.CHOMBO_SENTINEL, Double.NaN, -0.0, Double.POSITIVE_INFINITY};
        BitSet missing = VtuMapper.missingOf(values, ResultsFormat.CHOMBO);
        assertEquals(BitSet.valueOf(new long[]{2}), missing);
        assertTrue(VtuMapper.missingOf(values, ResultsFormat.MOVING_BOUNDARY).isEmpty());
        double fill = VtuMapper.fillFor(ResultsFormat.CHOMBO);
        double[] fromArrow = VtuMapper.fieldFromArrow(new ByteArrayInputStream(bytes(
                VtuMapper.fieldToArrow("v", "d", 0, 0.0, "vv", values, missing, 2))), fill);
        VtuFieldValues dto = JSON.readValue(JSON.writeValueAsString(VtuMapper.fieldToDto("v", "d", 0, 0.0, "vv", values,
                missing)), VtuFieldValues.class);
        assertNull(dto.values().get(1), "the sentinel is missing on the wire");
        double[] fromJson = VtuMapper.fieldFromDto(dto, fill);
        for (double[] back : List.of(fromArrow, fromJson)) {
            assertEquals(values.length, back.length);
            for (int i = 0; i < values.length; i++) {
                assertEquals(Double.doubleToRawLongBits(values[i]), Double.doubleToRawLongBits(back[i]), "value " + i);
            }
        }
    }

    @Test
    public void vtuRequestsAreChecked() {
        assertEquals(FieldError.REQUIRED, VtuMapper.validateMeshesQuery(List.of()).get(0).code());
        assertEquals(FieldError.INVALID_VALUE, VtuMapper.validateMeshesQuery(List.of("x")).get(0).code());
        assertEquals(FieldError.INVALID_VALUE, VtuMapper.validateMeshesQuery(List.of("0", "1")).get(0).code());
        assertTrue(VtuMapper.validateMeshesQuery(List.of("2")).isEmpty());
        List<FieldError> e = VtuMapper.validateFieldQuery(List.of("v"), null, List.of("0"));
        assertEquals("domain", e.get(0).field());
        DatasetInfo chombo = DataFixturesInfo.info(ResultsFormat.CHOMBO, 3);
        assertTrue(VtuMapper.validate(chombo, 0, true).isEmpty());
        assertEquals(FieldError.OUT_OF_RANGE, VtuMapper.validate(chombo, 1, true).get(0).code(), "Chombo has one mesh");
        assertTrue(VtuMapper.validate(chombo, 2, false).isEmpty(), "but values at every time");
        assertEquals(FieldError.OUT_OF_RANGE, VtuMapper.validate(chombo, 3, false).get(0).code());
        assertEquals(VtuMapper.UNSUPPORTED_FORMAT,
                VtuMapper.validate(DataFixturesInfo.info(ResultsFormat.FINITE_VOLUME, 3), 0, false).get(0).code());
    }

    /** A Chombo run saved only in VCell's format has no VTU meshes: info says so, and every VTU request is refused. */
    @Test
    public void chomboResultsSavedInVCellFormatHaveNoVtu() {
        DatasetInfo chombo = DataFixturesInfo.info(ResultsFormat.CHOMBO, 3, false);
        assertFalse(VtuMapper.hasVtu(chombo));
        for (boolean meshes : new boolean[]{true, false}) {
            List<FieldError> errors = VtuMapper.validate(chombo, 0, meshes);
            assertEquals(1, errors.size());
            assertEquals(VtuMapper.UNSUPPORTED_FORMAT, errors.get(0).code());
            assertTrue(errors.get(0).message().contains("VCell's format"), errors.get(0).message());
        }
        assertTrue(VtuMapper.hasVtu(DataFixturesInfo.info(ResultsFormat.CHOMBO, 3)));
        assertTrue(VtuMapper.hasVtu(DataFixturesInfo.info(ResultsFormat.MOVING_BOUNDARY, 3)));
        assertFalse(VtuMapper.hasVtu(DataFixturesInfo.info(ResultsFormat.FINITE_VOLUME, 3)));
        // no outputs: no VTU
        assertFalse(VtuMapper.hasVtu(new DatasetInfo("1", 0, "1", "rv", true, ResultsFormat.CHOMBO, List.of(0.0),
                List.of(), null, null, null, null, null, null)));
        // the server never claims VTU meshes for a format without them
        assertThrows(IllegalArgumentException.class, () -> DatasetInfoMapper.toDto("1", 0, "1", "rv", true,
                ResultsFormat.FINITE_VOLUME, new double[]{0}, new cbit.vcell.simdata.DataIdentifier[0],
                new cbit.vcell.solver.AnnotatedFunction[0], false, false, List.of(), false, false, true));
        assertFalse(DatasetInfoMapper.toDto("1", 0, "1", "rv", true, ResultsFormat.CHOMBO, new double[]{0},
                new cbit.vcell.simdata.DataIdentifier[0], new cbit.vcell.solver.AnnotatedFunction[0], false, false,
                List.of(), false, false, false).outputs().vtu());
    }

    // ------------------------------------------------------------------ FEniCSx bundles

    @Test
    public void bundleFilesRoundTripWithAbsentFiles() throws Exception {
        List<String> paths = List.of(".zattrs", "cyto/u/3.0", "mesh/cyto.vtu");
        byte[][] files = {"{}".getBytes(), null};   // a prefix: two of three answered, the second absent
        byte[][] back = FenicsBundleMapper.filesFromArrow(new ByteArrayInputStream(bytes(FenicsBundleMapper.filesToArrow(paths, files))));
        assertEquals(2, back.length);
        assertArrayEquals(files[0], back[0]);
        assertNull(back[1]);
        byte[][] json = FenicsBundleMapper.filesFromDto(JSON.readValue(JSON.writeValueAsString(
                FenicsBundleMapper.filesToDto(paths, files)), org.vcell.api.dto.data.FenicsBundleFiles.class));
        assertArrayEquals(files[0], json[0]);
        assertNull(json[1]);
    }

    @Test
    public void samplesRoundTripThroughArrowAndJson() throws Exception {
        FenicsSamples s = new FenicsSamples(new int[]{4, 7},
                new double[][][]{{{1, 2, Double.NaN}, {3, 4, 5}}, {{-1, Double.NEGATIVE_INFINITY, 0}, {9, 9, 9}}},
                new boolean[][]{{true, false}, {true, true}});
        for (FenicsSamples back : List.of(
                FenicsBundleMapper.samplesFromArrow(new ByteArrayInputStream(bytes(FenicsBundleMapper.samplesToArrow(s, 2, 3)))),
                FenicsBundleMapper.samplesFromDto(JSON.readValue(JSON.writeValueAsString(FenicsBundleMapper.samplesToDto(s)),
                        org.vcell.api.dto.data.FenicsSamples.class)))) {
            assertArrayEquals(s.rows, back.rows);
            for (int a = 0; a < 2; a++) {
                assertArrayEquals(s.written[a], back.written[a]);
                for (int r = 0; r < 2; r++) {
                    assertArrayEquals(s.values[a][r], back.values[a][r]);
                }
            }
        }
        // an empty prefix (no row fits) still reads back
        FenicsSamples none = new FenicsSamples(new int[0], new double[][][]{{}}, new boolean[][]{{}});
        assertEquals(0, FenicsBundleMapper.samplesFromArrow(new ByteArrayInputStream(bytes(
                FenicsBundleMapper.samplesToArrow(none, 1, 3)))).rows.length);
    }

    @Test
    public void locatedSamplesRoundTripNullsAsEmptyLists() throws Exception {
        FenicsLocatedSamples s = new FenicsLocatedSamples(new int[]{0, 1}, new int[][]{{3, -1}, {2, 5}},
                new int[][][]{{{0, 1, 2}, null}, {{1, 2, 3}, {4, 5, 6}}}, new int[][]{{5, -1}, {5, 5}},
                new double[][]{null, {0.5, 0.5, 0, Double.NaN, Double.NaN, Double.NaN}}, new int[][]{{0, 1, 2}, {1, 2, 3, 4, 5, 6}},
                new double[][]{{0, 0, 0, 1, 0, 0, 0, 1, 0}, new double[18]}, new boolean[]{true, false},
                new double[][][]{{{1, 2, 3}, {4, 5, 6, 7, 8, 9}}}, new boolean[][]{{true, true}});
        FenicsLocatedSamples back = FenicsBundleMapper.locatedFromDto(JSON.readValue(JSON.writeValueAsString(
                FenicsBundleMapper.locatedToDto(s)), org.vcell.api.dto.data.FenicsLocatedSamples.class));
        assertArrayEquals(s.rows, back.rows);
        assertNull(back.cellVertices[0][1], "outside: null again");
        assertNull(back.snapped[0], "nothing moved: null again");
        assertArrayEquals(s.snapped[1], back.snapped[1]);
        assertArrayEquals(s.cellVertices[1][1], back.cellVertices[1][1]);
        assertArrayEquals(s.coordsWritten, back.coordsWritten);
        assertArrayEquals(s.values[0][1], back.values[0][1]);
    }

    @Test
    public void bundleRequestsAreChecked() {
        assertEquals(FieldError.REQUIRED, FenicsBundleMapper.validateFileQuery(List.of()).get(0).code());
        for (String bad : List.of("/abs", "a/../b", "a//b", "./a", "a\\b")) {
            assertEquals(FieldError.INVALID_VALUE, FenicsBundleMapper.validateFileQuery(List.of(bad)).get(0).code(), bad);
        }
        assertTrue(FenicsBundleMapper.validateFileQuery(List.of(".zattrs")).isEmpty());
        assertEquals(ClientFunctions.TOO_MANY, FenicsBundleMapper.validate(new FenicsBundleFilesQuery(
                java.util.Collections.nCopies(257, "a"))).get(0).code());
        assertEquals(FieldError.REQUIRED, FenicsBundleMapper.validate(new FenicsBundleFilesQuery(List.of())).get(0).code());
        assertEquals(FieldError.INVALID_VALUE, FenicsBundleMapper.validate(new FenicsSamplesQuery(List.of("a"),
                List.of(3, 3), List.of(0))).get(0).code(), "indices strictly increasing");
        assertEquals(ClientFunctions.TOO_MANY, FenicsBundleMapper.validate(new FenicsSamplesQuery(
                java.util.Collections.nCopies(17, "a"), List.of(0), List.of(0))).get(0).code());
        assertTrue(FenicsBundleMapper.validate(new FenicsSamplesQuery(List.of("a"), List.of(0, 1), List.of(0))).isEmpty());
        assertEquals("points[1]", FenicsBundleMapper.validate(new FenicsLocatedSamplesQuery("m.vtu", "c", List.of(),
                List.of(0.0, Double.NaN, 0.0), false, List.of(0))).get(0).field(), "non-finite points");
        assertEquals(FieldError.INVALID_VALUE, FenicsBundleMapper.validate(new FenicsLocatedSamplesQuery("m.vtu", "c",
                List.of(), List.of(0.0, 1.0), false, List.of(0))).get(0).code(), "not triples");
        assertTrue(FenicsBundleMapper.validate(new FenicsLocatedSamplesQuery("m.vtu", "c", List.of(),
                List.of(0.0, 1.0, 2.0), null, List.of(0))).isEmpty());
    }

    /** Minimal {@code DatasetInfo}s for the checks. */
    static final class DataFixturesInfo {
        /** With VTU meshes whenever the format has them. */
        static DatasetInfo info(ResultsFormat format, int times) {
            return info(format, times, VtuMapper.VTU_FORMATS.contains(format));
        }

        static DatasetInfo info(ResultsFormat format, int times, boolean vtu) {
            List<Double> t = new java.util.ArrayList<>();
            for (int i = 0; i < times; i++) {
                t.add((double) i);
            }
            return new DatasetInfo("1", 0, "1", "rv", true, format, t, List.of(),
                    new org.vcell.api.dto.data.DatasetOutputs(false, false, List.of(), false, false, vtu),
                    null, null, null, null, null);
        }
    }
}
