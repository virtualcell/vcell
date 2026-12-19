package cbit.vcell.export.v2mapping;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import cbit.image.DisplayPreferences;
import cbit.vcell.export.server.ASCIISpecs;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportParamScanInfo;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.HumanReadableExportData;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.SimNameSimDataID;
import cbit.vcell.geometry.CurveSelectionCurve;
import cbit.vcell.geometry.CurveSelectionInfo;
import cbit.vcell.geometry.PolyLine;
import cbit.vcell.geometry.SampledCurve;
import cbit.vcell.geometry.SinglePoint;
import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.simdata.SpatialSelectionMembrane;
import cbit.vcell.simdata.SpatialSelectionVolume;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.MeshDisplayAdapter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.exports.ExportSelection;
import org.vcell.api.dto.exports.ExportSelections;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.exports.ExportFormats;
import org.vcell.api.mapping.exports.ExportRequestMapper;
import org.vcell.api.mapping.exports.ExportRequestMapper.ExportCall;
import org.vcell.api.mapping.exports.ExportRequestMapper.SimulationRef;
import org.vcell.api.mapping.exports.ExportRequestValidator;
import org.vcell.api.mapping.exports.ExportSelectionMapper;
import org.vcell.util.Coordinate;

/**
 * API v2 exports (docs/api-v2-exports-postprocessing-design.md §4.2, "Mapper equality"): each sample
 * {@code ExportSpecs} ({@link ExportSpecsSamples}, once the RPC wire gate's samples), and a specification built for
 * each format without a sample, goes desktop → v2 request → JSON → export pod → {@code ExportSpecs}, and reads the
 * same through {@link ExportSpecsDescriber} except for the
 * fields §4.2's table drops, each listed here with the value the mapper sets. Some samples are synthetic in ways the
 * desktop never is (one display for two variables): the validator's refusal is asserted, and the mapping still checked.
 */
@Tag("Fast")
public class ExportSpecsV2MappingTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    // ---- the six samples

    @Test
    public void asciiSample() throws Exception {
        roundTrip(ExportSpecsSamples.exportAscii(), 2, List.of(), List.of(
                // the export's own simulation name is not on the wire (no exporter reads it); the labels are null
                "$.simulatioName: expected \"sim one\" but read \"\"",
                // the sample's line is a Line; v2 carries the points, and rebuilds the PolyLine the desktop sends
                "$.geometrySpecs.getSelections()[1].curveSelectionInfo.fieldCurve: expected cbit.vcell.geometry.Line but read cbit.vcell.geometry.PolyLine"));
    }

    @Test
    public void imageSample() throws Exception {
        // the sample has one display for two variables (§4.8 refuses that); its context name is table header text only
        roundTrip(ExportSpecsSamples.exportImage(), 1, List.of("rendering.displays"), List.of("$.contextName: expected \"app one\" but read \"\"", "$.simulatioName: expected \"sim one\" but read \"\""));
    }

    @Test
    public void movieSample() throws Exception {
        roundTrip(ExportSpecsSamples.exportMovie(), 1, List.of("rendering.displays"), List.of("$.contextName: expected \"app one\" but read \"\"", "$.simulatioName: expected \"sim one\" but read \"\"",
                "$.formatSpecificSpecs.encodingFormat: expected enum cbit.vcell.export.server.ExportFormat.QUICKTIME but read enum cbit.vcell.export.server.ExportFormat.FORMAT_JPEG",
                "$.formatSpecificSpecs.compressionType: expected Integer 0 but read Integer 1"));
    }

    @Test
    public void rasterSample() throws Exception {
        roundTrip(ExportSpecsSamples.exportRaster(), 1, List.of(), List.of("$.contextName: expected \"app one\" but read \"\"", "$.simulatioName: expected \"sim one\" but read \"\""));
    }

    @Test
    public void plySample() throws Exception {
        roundTrip(ExportSpecsSamples.exportPly(), 1, List.of("displays"), List.of("$.contextName: expected \"app one\" but read \"\"", "$.simulatioName: expected \"sim one\" but read \"\""));
    }

    @Test
    public void n5Sample() throws Exception {
        roundTrip(ExportSpecsSamples.exportN5(), 1, List.of(), List.of("$.contextName: expected \"app one\" but read \"\"",
                // v1's listener copies the labels' sub-volume map into the N5 specs; the mapper sets both
                "$.formatSpecificSpecs.subVolumeMapping: expected null but read java.util.TreeMap size 2",
                "$.formatSpecificSpecs.subVolumeMapping{Integer 0}: MISSING-IN-EXPECTED",
                "$.formatSpecificSpecs.subVolumeMapping{Integer 1}: MISSING-IN-EXPECTED"));
    }

    // ---- formats without a sample

    @Test
    public void hdf5Built() throws Exception {
        CartesianMesh mesh = ExportSpecsSamples.mesh2d();
        SpatialSelection point = new SpatialSelectionVolume(new CurveSelectionInfo(named(new SinglePoint(new Coordinate(1.0, 2.0, 0.0)), "p1")), VariableType.VOLUME, mesh);
        SimNameSimDataID id = new SimNameSimDataID("sim one", ExportSpecsSamples.VCDATA_ID.getVcSimID(), null);
        ExportSpecs specs = ExportSpecsSamples.export(ExportFormat.HDF5,
                new ASCIISpecs(new SimNameSimDataID[] {id}, ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, ExportFormat.CSV, null,
                        ASCIISpecs.CsvRoiLayout.var_time_val, true, true),
                new GeometrySpecs(new SpatialSelection[] {point}, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SELECTIONS), labels(null));
        roundTrip(specs, 1, List.of(), List.of());
    }

    @Test
    public void jpegBuilt() throws Exception {
        roundTrip(ExportSpecsSamples.export(ExportFormat.FORMAT_JPEG, new ImageSpecs(new DisplayPreferences[] {ExportSpecsSamples.prefs(), ExportSpecsSamples.prefs()}, ExportFormat.FORMAT_JPEG,
                        ExportEnums.CompressionFormats.COMPRESSED_JPEG_DEFAULT, ExportEnums.MirroringMethod.MIRROR_BOTTOM, 0.0, 0, 2, 3, 2, 1, 0.6f, true, 2),
                new GeometrySpecs(null, 0, 4, ExportEnums.GeometryMode.GEOMETRY_SLICE), labels(null)), 1, List.of(), List.of("$.contextName: expected \"app one\" but read \"\""));
    }

    @Test
    public void animatedGifBuilt() throws Exception {
        roundTrip(ExportSpecsSamples.export(ExportFormat.ANIMATED_GIF, new ImageSpecs(new DisplayPreferences[] {ExportSpecsSamples.prefs(), ExportSpecsSamples.prefs()}, ExportFormat.ANIMATED_GIF,
                        ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT, ExportEnums.MirroringMethod.MIRROR_TOP, 250.0, 3, 1, 1, 1, 0, 1.0f, false, 0),
                new GeometrySpecs(null, 1, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), null), 1, List.of(), List.of("$.contextName: expected \"app one\" but read \"\"", "$.simulatioName: expected \"sim one\" but read \"\""));
    }

    @Test
    public void ucdAndVtkBuilt() throws Exception {
        for (ExportFormat f : List.of(ExportFormat.UCD, ExportFormat.VTK_IMAGE, ExportFormat.VTK_UNSTRUCT)) {
            roundTrip(ExportSpecsSamples.export(f, null, new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), labels(null)), 1, List.of(), List.of("$.contextName: expected \"app one\" but read \"\""));
        }
    }

    // ---- membrane selections, as the desktop builds them (PDEDataContextPanel.fetchSpatialSelections0)

    @Test
    public void membraneSelections() throws Exception {
        CartesianMesh mesh = ExportSpecsSamples.mesh2d();
        Map<SampledCurve, int[]> curves = new MeshDisplayAdapter(mesh).getCurvesAndMembraneIndexes(2, 0);
        assertFalse(curves.isEmpty(), "mesh2d has a membrane");
        Map.Entry<SampledCurve, int[]> membrane = curves.entrySet().iterator().next();
        SampledCurve curve = membrane.getKey();
        int[] mi = membrane.getValue();
        assertTrue(curve.getSegmentCount() >= 4);
        List<SpatialSelection> selections = new ArrayList<>();
        for (VariableType vt : List.of(VariableType.MEMBRANE, VariableType.MEMBRANE_REGION)) {
            SinglePoint picked = named(new SinglePoint(curve.getControlPoint(2)), "membrane point");
            selections.add(new SpatialSelectionMembrane(new CurveSelectionInfo(curve, CurveSelectionInfo.CurveSelectionType.SEGMENT.intValue, 2), vt, mesh, mi, picked));
            CurveSelectionCurve drawn = new CurveSelectionCurve(new PolyLine(new Coordinate[] {curve.getControlPoint(1), curve.getControlPoint(3)}));
            drawn.appendControlPoint(curve.getControlPoint(1));
            drawn.appendControlPoint(curve.getControlPoint(3));
            drawn.setDescription("membrane line");
            selections.add(new SpatialSelectionMembrane(new CurveSelectionInfo(curve, 1, 3, true), vt, mesh, mi, drawn));
        }
        SimNameSimDataID id = new SimNameSimDataID("sim one", ExportSpecsSamples.VCDATA_ID.getVcSimID(), null);
        ExportSpecs specs = ExportSpecsSamples.export(ExportFormat.CSV,
                new ASCIISpecs(new SimNameSimDataID[] {id}, ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, ExportFormat.CSV, null,
                        ASCIISpecs.CsvRoiLayout.var_time_val, false, false),
                new GeometrySpecs(selections.toArray(new SpatialSelection[0]), 2, 0, ExportEnums.GeometryMode.GEOMETRY_SELECTIONS), labels(null));
        ExportSpecs back = roundTrip(specs, 1, List.of(), List.of(
                // the drawn curve's source rebuilds from the membrane curve and its start; the exporter reads its name
                // and first point only (ASCIIExporter.getSpatialSelectionName/Coordinate)
                "*selectionSource*"));
        SpatialSelection[] before = specs.getGeometrySpecs().getSelections();
        SpatialSelection[] after = back.getGeometrySpecs().getSelections();
        for (int i = 0; i < before.length; i++) {
            SpatialSelectionMembrane b = (SpatialSelectionMembrane) before[i];
            SpatialSelectionMembrane a = (SpatialSelectionMembrane) after[i];
            a.setMesh(mesh);
            assertArrayEquals(b.getIndexSamples().getSampledIndexes(), a.getIndexSamples().getSampledIndexes(), "selection " + i);
            assertEquals(b.getSelectionSource().getDescription(), a.getSelectionSource().getDescription());
            assertEquals(b.getSelectionSource().getBeginningCoordinate(), a.getSelectionSource().getBeginningCoordinate());
            assertEquals(b.getSelectionSource() instanceof SinglePoint, a.getSelectionSource() instanceof SinglePoint);
        }
        for (int i = 0; i < before.length; i++) {
            assertArrayEquals(((SpatialSelectionMembrane) before[i]).getSampledDataIndexes(), ((SpatialSelectionMembrane) after[i]).getSampledDataIndexes());
        }
        // the membrane-region selections hold region indexes, not the element indexes they were built from: a mapper
        // that carried (or re-converted) element indexes would fail the equality above
        assertFalse(java.util.Arrays.equals(mi, ((SpatialSelectionMembrane) before[2]).getSampledDataIndexes()));
    }

    @Test
    public void membraneRegionIndexesAreHeldAsSent() throws Exception {
        // mesh2d has one membrane region, so its region indexes are all 0 and converting them again changes nothing;
        // indexes that are not region indexes show whether the mapper converts (it must not: they arrive as held)
        CartesianMesh mesh = ExportSpecsSamples.mesh2d();
        Map.Entry<SampledCurve, int[]> membrane = new MeshDisplayAdapter(mesh).getCurvesAndMembraneIndexes(2, 0).entrySet().iterator().next();
        SampledCurve curve = membrane.getKey();
        List<org.vcell.api.dto.exports.ExportPoint> points = new ArrayList<>();
        for (int i = 0; i < curve.getControlPointCount(); i++) {
            points.add(new org.vcell.api.dto.exports.ExportPoint(curve.getControlPoint(i).getX(), curve.getControlPoint(i).getY(), curve.getControlPoint(i).getZ()));
        }
        List<Integer> held = new ArrayList<>();
        for (int v : membrane.getValue()) held.add(v);
        org.vcell.api.dto.exports.MembranePointSelection dto = new org.vcell.api.dto.exports.MembranePointSelection(
                org.vcell.api.dto.exports.MembranePointSelection.KIND, "p", points.get(0), points, curve.isClosed(), held, 0,
                org.vcell.api.dto.exports.SelectionVariableKind.MEMBRANE_REGION);
        SpatialSelectionMembrane rebuilt = (SpatialSelectionMembrane) ExportSelectionMapper.toSpatialSelection(dto, mesh);
        assertArrayEquals(membrane.getValue(), rebuilt.getSampledDataIndexes());
        assertEquals(VariableType.MEMBRANE_REGION, rebuilt.getVariableType());
        // control: the converting constructor gives other indexes for the same input
        assertFalse(java.util.Arrays.equals(membrane.getValue(), new SpatialSelectionMembrane(rebuilt.getCurveSelectionInfo(),
                VariableType.MEMBRANE_REGION, mesh, membrane.getValue(), rebuilt.getSelectionSource()).getSampledDataIndexes()));
    }

    @Test
    public void membraneDirectionRuleMatchesCurveSelectionInfo() throws Exception {
        // the validator's rule for begin/end/direction agrees with what CurveSelectionInfo can actually run
        for (boolean closed : List.of(false, true)) {
            SampledCurve curve = new SampledCurve(new Coordinate[] {new Coordinate(0, 0, 0), new Coordinate(1, 0, 0),
                    new Coordinate(2, 0, 0), new Coordinate(3, 0, 0), new Coordinate(4, 0, 0)});
            curve.setClosed(closed);
            int segments = curve.getSegmentCount();
            List<org.vcell.api.dto.exports.ExportPoint> points = new ArrayList<>();
            for (int i = 0; i < 5; i++) points.add(new org.vcell.api.dto.exports.ExportPoint(i, 0, 0));
            List<Integer> indexes = new ArrayList<>();
            for (int i = 0; i < segments; i++) indexes.add(i);
            for (int begin = 0; begin < segments; begin++) {
                for (int end = 0; end < segments; end++) {
                    for (boolean negative : List.of(false, true)) {
                        boolean runs;
                        try {
                            new CurveSelectionInfo(curve, begin, end, negative).getSegmentsInSelectionOrder();
                            runs = true;
                        } catch (RuntimeException e) {
                            runs = false;
                        }
                        TableExportRequest r = new TableExportRequest(List.of(new org.vcell.api.dto.exports.TableSimulation("12", List.of(0), null, null, null)),
                                List.of("Ca"), 0, 0, null, org.vcell.api.dto.exports.TableDataType.VARIABLES,
                                new ExportSelections(List.of(new org.vcell.api.dto.exports.MembraneCurveSelection(
                                        org.vcell.api.dto.exports.MembraneCurveSelection.KIND, "m", points.get(0), points.get(4), points, closed,
                                        indexes, begin, end, negative, org.vcell.api.dto.exports.SelectionVariableKind.MEMBRANE))),
                                false, org.vcell.api.dto.exports.CsvLayout.VAR_TIME_VAL, null, null);
                        boolean accepted = ExportRequestValidator.validate("csv", r).isEmpty();
                        assertEquals(runs, accepted, "closed " + closed + " " + begin + "->" + end + " negative " + negative);
                    }
                }
            }
        }
    }

    @Test
    public void particleTableReadsTheViewedJob() throws Exception {
        // the desktop picked another simulation in "Select Simulations"; the particle exporter reads the viewed one
        SimNameSimDataID other = new SimNameSimDataID("other", new cbit.vcell.solver.VCSimulationIdentifier(
                new org.vcell.util.document.KeyValue("999"), ExportSpecsSamples.USER), null);
        ExportSpecs specs = ExportSpecsSamples.export(ExportFormat.CSV,
                new ASCIISpecs(new SimNameSimDataID[] {other}, ExportEnums.ExportableDataType.PDE_PARTICLE_DATA, ExportFormat.CSV, null,
                        ASCIISpecs.CsvRoiLayout.var_time_val, false, false),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), labels(null));
        TableExportRequest r = (TableExportRequest) ExportRequestMapper.toRequest(specs).body();
        assertEquals(List.of(ExportSpecsSamples.VCDATA_ID.getVcSimID().getSimulationKey().toString()),
                r.simulations().stream().map(org.vcell.api.dto.exports.TableSimulation::simulationId).toList());
        assertEquals(List.of(0), r.simulations().get(0).jobIndexes());
        assertEquals(List.of(), ExportRequestValidator.validate("csv", r));
    }

    @Test
    public void volumeOnlyImageWithMembraneScaleZero() throws Exception {
        roundTrip(ExportSpecsSamples.export(ExportFormat.GIF, new ImageSpecs(new DisplayPreferences[] {ExportSpecsSamples.prefs(), ExportSpecsSamples.prefs()}, ExportFormat.GIF,
                        ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT, ExportEnums.MirroringMethod.NO_MIRRORING, 0.0, 0, 1, 2, 0, 0, 1.0f, false, 0),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_SLICE), labels(null)), 1, List.of(),
                List.of("$.contextName: expected \"app one\" but read \"\""));
    }

    @Test
    public void unsupportedSelectionIsRefusedOnTheDesktop() throws Exception {
        CartesianMesh mesh = ExportSpecsSamples.mesh2d();
        SpatialSelection spline = new SpatialSelectionVolume(new CurveSelectionInfo(new cbit.vcell.geometry.Spline(
                new Coordinate[] {new Coordinate(0, 0, 0), new Coordinate(1, 1, 0), new Coordinate(2, 0, 0), new Coordinate(3, 1, 0)})), VariableType.VOLUME, mesh);
        assertThrows(ExportSelectionMapper.UnsupportedSelectionException.class, () -> ExportSelectionMapper.fromSpatialSelection(spline));
    }

    // ---- helpers

    private static <T extends cbit.vcell.geometry.Curve> T named(T curve, String name) {
        curve.setDescription(name);
        return curve;
    }

    private static HumanReadableExportData labels(Map<Integer, String> subVolumes) {
        return new HumanReadableExportData("sim one", "app one", "model one", new ArrayList<>(List.of("k1=2.0")), "", "Spatial", false, subVolumes);
    }

    /**
     * Desktop → v2 → JSON → export pod; asserts the description differs from the original exactly in {@code dropped}
     * (an entry {@code *x*} allows any difference on a path containing x). Answers the rebuilt specification.
     */
    private static ExportSpecs roundTrip(ExportSpecs original, int jobCount, List<String> refusedFields, List<String> dropped) throws Exception {
        ExportCall call = ExportRequestMapper.toRequest(original);
        assertEquals(ExportFormats.path(original.getFormat()), call.format());
        String json = JSON.writeValueAsString(call.body());
        Object body = JSON.readValue(json, ExportFormats.family(original.getFormat()).requestClass());
        assertEquals(call.body(), body, "JSON round trip of " + json);
        List<FieldError> errors = ExportRequestValidator.validate(call.format(), body);
        assertEquals(refusedFields, errors.stream().map(FieldError::field).toList(), json);
        ExportSpecs back = ExportRequestMapper.toExportSpecs(call.format(), body,
                id -> {
                    assertEquals(ExportSpecsSamples.VCDATA_ID.getVcSimID().getSimulationKey().toString(), id);
                    return new SimulationRef(ExportSpecsSamples.VCDATA_ID.getVcSimID(), jobCount);
                },
                original.getTimeSpecs().getAllTimes(), ExportSpecsSamples.mesh2d());
        List<String> before = ExportSpecsDescriber.describe(original);
        List<String> after = ExportSpecsDescriber.describe(back);
        TreeSet<String> diff = new TreeSet<>(ExportSpecsDescriber.compare(before, after));
        for (String p : ExportSpecsDescriber.compare(after, before)) {
            if (p.endsWith(": MISSING (expected " + p.substring(p.indexOf("(expected ") + 10))) {
                diff.add(p.substring(0, p.indexOf(':')) + ": MISSING-IN-EXPECTED");
            }
        }
        List<String> unexpected = new ArrayList<>();
        for (String d : diff) {
            boolean allowed = dropped.contains(d) || dropped.stream().anyMatch(a -> a.startsWith("*") && d.contains(a.substring(1, a.length() - 1)));
            if (!allowed) unexpected.add(d);
        }
        List<String> missing = dropped.stream().filter(a -> !a.startsWith("*") && !diff.contains(a)).toList();
        assertEquals(List.of(), unexpected, "differences not in §4.2's dropped fields for " + original.getFormat() + "\n" + json);
        assertEquals(List.of(), missing, "listed drops that did not occur");
        return back;
    }
}
