package org.vcell.api.mapping.exports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.CsvLayout;
import org.vcell.api.dto.exports.ExportDisplay;
import org.vcell.api.dto.exports.ExportFull;
import org.vcell.api.dto.exports.ExportGeometry;
import org.vcell.api.dto.exports.ExportMeshMode;
import org.vcell.api.dto.exports.ExportMirroring;
import org.vcell.api.dto.exports.ExportParticleMode;
import org.vcell.api.dto.exports.ExportPoint;
import org.vcell.api.dto.exports.ExportRendering;
import org.vcell.api.dto.exports.ExportSelections;
import org.vcell.api.dto.exports.ExportSlice;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.N5Compression;
import org.vcell.api.dto.exports.N5DatasetExportRequest;
import org.vcell.api.dto.exports.NrrdLayout;
import org.vcell.api.dto.exports.SelectionVariableKind;
import org.vcell.api.dto.exports.TableDataType;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.exports.TableSimulation;
import org.vcell.api.dto.exports.UnknownExportGeometry;
import org.vcell.api.dto.exports.UnknownExportSelection;
import org.vcell.api.dto.exports.VolumeExportRequest;
import org.vcell.api.dto.exports.VolumePointSelection;
import org.vcell.api.dto.problem.FieldError;

/** {@link ExportRequestValidator}: the {@code invalid-options} table of the exports design §4.8, row by row. */
@Tag("Fast")
public class ExportRequestValidatorTest {

    private static final List<String> VARS = List.of("Ca", "IP3");
    private static final ExportDisplay DISPLAY = new ExportDisplay("Default", null, null, null, true, false);
    private static final ExportRendering RENDERING = new ExportRendering(List.of(DISPLAY, DISPLAY), ExportMirroring.NONE, 1, 1, 1,
            ExportMeshMode.NORMAL, false, ExportParticleMode.NONE);
    private static final ExportGeometry SELECTIONS = new ExportSelections(List.of(
            new VolumePointSelection("p", new ExportPoint(1, 2, 0), SelectionVariableKind.VOLUME)));
    private static final ExportGeometry SLICE = new ExportSlice(2, 0);

    // ---- valid baselines (the control for every row below)

    private static TableExportRequest table(List<TableSimulation> sims, TableDataType type, ExportGeometry g, CsvLayout layout) {
        return new TableExportRequest(sims, VARS, 0, 1, null, type, g, false, layout, null, null);
    }

    private static TableSimulation sim(String id, Integer... jobs) {
        return new TableSimulation(id, List.of(jobs), null, null, null);
    }

    private static ImageExportRequest image(ExportGeometry g, ExportRendering r, Float quality) {
        return new ImageExportRequest("12", 0, VARS, 0, 1, null, g, r, quality, null);
    }

    private static AnimationExportRequest animation(Integer looping, Float quality, Boolean qtvr) {
        return new AnimationExportRequest("12", 0, VARS, 0, 1, null, SLICE, RENDERING, 100, looping, quality, qtvr, null);
    }

    private static VolumeExportRequest volume(ExportGeometry g, NrrdLayout layout, Boolean separate, List<ExportDisplay> displays) {
        return new VolumeExportRequest("12", 0, VARS, 0, 1, null, g, layout, separate, displays, null);
    }

    @Test
    public void baselinesAreValid() {
        ok("csv", table(List.of(sim("12", 0)), TableDataType.VARIABLES, SELECTIONS, CsvLayout.VAR_TIME_VAL));
        ok("csv", table(List.of(sim("12", 0)), TableDataType.VARIABLES, SELECTIONS, CsvLayout.TIME_SIM_VAR));
        ok("hdf5", table(List.of(sim("12", 0, 1), sim("13", 0, 1)), TableDataType.VARIABLES, new ExportFull(2), null));
        ok("csv", table(List.of(sim("12", 3)), TableDataType.PARTICLES, null, CsvLayout.VAR_TIME_VAL));
        ok("gif", image(SLICE, RENDERING, null));
        ok("jpeg", image(new ExportFull(0), RENDERING, 0.5f));
        ok("animated-gif", animation(0, null, null));
        ok("quicktime", animation(null, 0.8f, false));
        ok("nrrd", volume(new ExportFull(null), NrrdLayout.SINGLE, true, null));
        ok("nrrd", volume(SLICE, NrrdLayout.BY_TIME, false, null));
        for (String p : List.of("ucd", "vtk-image", "vtk-unstructured")) ok(p, volume(null, null, null, null));
        ok("ply", volume(null, null, null, List.of(DISPLAY, DISPLAY)));
        ok("n5", new N5DatasetExportRequest("12", 0, VARS, 0, 1, null, N5Compression.GZIP, "d", Map.of(0, "EC"), null));
    }

    // ---- §4.8 rows

    @Test
    public void selectionsOnlyOnTables() {
        for (String p : List.of("gif", "jpeg")) options(p, image(SELECTIONS, RENDERING, p.equals("jpeg") ? 1f : null), "geometry");
        options("nrrd", volume(SELECTIONS, NrrdLayout.SINGLE, true, null), "geometry");
    }

    @Test
    public void geometryRefused() {
        for (String p : List.of("ucd", "vtk-image", "vtk-unstructured")) options(p, volume(SLICE, null, null, null), "geometry");
        options("ply", volume(SLICE, null, null, List.of(DISPLAY, DISPLAY)), "geometry");
        options("csv", table(List.of(sim("12", 0)), TableDataType.PARTICLES, SLICE, CsvLayout.VAR_TIME_VAL), "geometry");
    }

    @Test
    public void geometryRequired() {
        options("csv", table(List.of(sim("12", 0)), TableDataType.VARIABLES, null, CsvLayout.VAR_TIME_VAL), "geometry");
        options("hdf5", table(List.of(sim("12", 0)), TableDataType.VARIABLES, null, null), "geometry");
        options("gif", image(null, RENDERING, null), "geometry");
        options("nrrd", volume(null, NrrdLayout.SINGLE, true, null), "geometry");
    }

    @Test
    public void fullAxis() {
        options("hdf5", table(List.of(sim("12", 0)), TableDataType.VARIABLES, new ExportFull(null), null), "geometry.axis");
        options("gif", image(new ExportFull(null), RENDERING, null), "geometry.axis");
        options("nrrd", volume(new ExportFull(2), NrrdLayout.SINGLE, true, null), "geometry.axis");
    }

    @Test
    public void formatOnlyFields() {
        options("hdf5", table(List.of(sim("12", 0)), TableDataType.VARIABLES, SELECTIONS, CsvLayout.VAR_TIME_VAL), "layout");
        options("csv", table(List.of(sim("12", 0)), TableDataType.VARIABLES, SELECTIONS, null), "layout");
        options("gif", image(SLICE, RENDERING, 0.5f), "quality");
        options("jpeg", image(SLICE, RENDERING, null), "quality");
        options("quicktime", animation(0, 0.8f, false), "looping");
        options("animated-gif", animation(null, null, null), "looping");
        options("animated-gif", animation(0, 0.8f, null), "quality");
        options("animated-gif", animation(0, null, true), "qtvr");
        options("quicktime", animation(null, null, false), "quality");
        options("quicktime", animation(null, 0.8f, null), "qtvr");
        options("ucd", volume(null, NrrdLayout.SINGLE, null, null), "layout");
        options("vtk-image", volume(null, null, true, null), "separateHeader");
        options("nrrd", volume(SLICE, null, true, null), "layout");
        options("nrrd", volume(SLICE, NrrdLayout.SINGLE, null, null), "separateHeader");
        options("nrrd", volume(SLICE, NrrdLayout.SINGLE, true, List.of(DISPLAY, DISPLAY)), "displays");
        options("ply", volume(null, null, null, null), "displays");
    }

    @Test
    public void timeSimVar() {
        options("csv", table(List.of(sim("12", 0)), TableDataType.VARIABLES, SLICE, CsvLayout.TIME_SIM_VAR), "layout");
        options("csv", table(List.of(sim("12", 0, 1)), TableDataType.VARIABLES, SELECTIONS, CsvLayout.TIME_SIM_VAR), "layout");
    }

    @Test
    public void simulationsAndJobs() {
        options("hdf5", table(List.of(sim("12", 0, 1), sim("13", 0)), TableDataType.VARIABLES, SLICE, null), "simulations[1].jobIndexes");
        options("csv", table(List.of(sim("12", 0), sim("13", 0)), TableDataType.PARTICLES, null, CsvLayout.VAR_TIME_VAL), "simulations");
        options("csv", table(List.of(sim("12", 0, 1)), TableDataType.PARTICLES, null, CsvLayout.VAR_TIME_VAL), "simulations");
        error("csv", table(List.of(sim("12", 0, 0)), TableDataType.VARIABLES, SLICE, CsvLayout.VAR_TIME_VAL), "simulations[0].jobIndexes[1]", FieldError.DUPLICATE);
        error("csv", table(List.of(sim("0x12", 0)), TableDataType.VARIABLES, SLICE, CsvLayout.VAR_TIME_VAL), "simulations[0].simulationId", FieldError.INVALID_ID);
    }

    @Test
    public void displayCount() {
        ExportRendering one = new ExportRendering(List.of(DISPLAY), ExportMirroring.NONE, 1, 1, 1, ExportMeshMode.NORMAL, false, ExportParticleMode.NONE);
        options("gif", image(SLICE, one, null), "rendering.displays");
        options("ply", volume(null, null, null, List.of(DISPLAY)), "displays");
    }

    // ---- review findings (PR #2561)

    @Test
    public void membraneScaleZeroIsTheDesktopsVolumeOnlyValue() {
        ExportRendering volumeOnly = new ExportRendering(List.of(DISPLAY, DISPLAY), ExportMirroring.NONE, 1, 1, 0,
                ExportMeshMode.NORMAL, false, ExportParticleMode.NONE);
        ok("gif", image(SLICE, volumeOnly, null));
        ExportRendering negative = new ExportRendering(List.of(DISPLAY, DISPLAY), ExportMirroring.NONE, 1, 1, -1,
                ExportMeshMode.NORMAL, false, ExportParticleMode.NONE);
        error("gif", image(SLICE, negative, null), "rendering.membraneScale", FieldError.OUT_OF_RANGE);
    }

    @Test
    public void severalSimulationsWithOneJobEachMayDiffer() {
        // the desktop: the viewed job of a scan, and job 0 of a simulation without a scan
        ok("csv", table(List.of(sim("12", 3), sim("13", 0)), TableDataType.VARIABLES, SLICE, CsvLayout.VAR_TIME_VAL));
        options("csv", table(List.of(sim("12", 0, 1), sim("13", 0, 2)), TableDataType.VARIABLES, SLICE, CsvLayout.VAR_TIME_VAL),
                "simulations[1].jobIndexes");
        options("csv", table(List.of(sim("12", 0), sim("13", 0, 1)), TableDataType.VARIABLES, SLICE, CsvLayout.VAR_TIME_VAL),
                "simulations[1].jobIndexes");
    }

    @Test
    public void particlesAreCsvOnly() {
        options("hdf5", table(List.of(sim("12", 0)), TableDataType.PARTICLES, null, null), "dataType");
    }

    @Test
    public void membraneRunAgainstItsDirectionOnAnOpenCurve() {
        List<ExportPoint> five = List.of(new ExportPoint(0, 0, 0), new ExportPoint(1, 0, 0), new ExportPoint(2, 0, 0),
                new ExportPoint(3, 0, 0), new ExportPoint(4, 0, 0));
        List<Integer> four = List.of(7, 8, 9, 10);
        for (boolean closed : List.of(false, true)) {
            List<Integer> indexes = closed ? List.of(7, 8, 9, 10, 11) : four;
            for (int[] run : new int[][] {{1, 3}, {3, 1}, {2, 2}}) {
                for (boolean negative : List.of(false, true)) {
                    TableExportRequest r = table(List.of(sim("12", 0)), TableDataType.VARIABLES, new ExportSelections(List.of(
                            new org.vcell.api.dto.exports.MembraneCurveSelection(org.vcell.api.dto.exports.MembraneCurveSelection.KIND, "m",
                                    five.get(0), five.get(4), five, closed, indexes, run[0], run[1], negative, SelectionVariableKind.MEMBRANE))),
                            CsvLayout.VAR_TIME_VAL);
                    boolean bad = !closed && ((run[0] < run[1] && negative) || (run[0] > run[1] && !negative));
                    List<FieldError> e = ExportRequestValidator.validate("csv", r);
                    assertEquals(bad, e.stream().anyMatch(f -> f.field().endsWith(".directionNegative")),
                            "closed " + closed + " run " + run[0] + "->" + run[1] + " negative " + negative + ": " + e);
                    if (!bad) assertEquals(List.of(), e);
                }
            }
        }
    }

    @Test
    public void unknownKindsFromJson() throws Exception {
        ObjectMapper json = new ObjectMapper();
        TableExportRequest r = json.readValue("""
                {"simulations":[{"simulationId":"12","jobIndexes":[0]}],"variables":["Ca"],"beginTimeIndex":0,"endTimeIndex":0,
                 "dataType":"variables","switchRowsColumns":false,"layout":"var-time-val",
                 "geometry":{"kind":"selections","selections":[{"kind":"contour-point","x":1}]}}""", TableExportRequest.class);
        assertInstanceOf(UnknownExportSelection.class, ((ExportSelections) r.geometry()).selections().get(0));
        error("csv", r, "geometry.selections[0].kind", FieldError.UNSUPPORTED_SELECTION);

        ImageExportRequest i = json.readValue("""
                {"simulationId":"12","jobIndex":0,"variables":["Ca"],"beginTimeIndex":0,"endTimeIndex":0,"geometry":{"kind":"sphere"},
                 "rendering":{"displays":[{"colorMode":"Default","auto":true,"allTimes":false}],"mirroring":"sideways","outlineThickness":1,
                 "imageScale":1,"membraneScale":1,"meshMode":"normal","overlay":false,"particleMode":"none"}}""", ImageExportRequest.class);
        assertInstanceOf(UnknownExportGeometry.class, i.geometry());
        assertEquals(ExportMirroring.UNKNOWN, i.rendering().mirroring());
        List<FieldError> e = ExportRequestValidator.validate("gif", i);
        assertTrue(e.contains(new FieldError("geometry.kind", FieldError.INVALID_VALUE, "Must be selections, slice or full.")), e.toString());
        assertTrue(e.stream().anyMatch(f -> f.field().equals("rendering.mirroring") && f.code().equals(FieldError.INVALID_VALUE)), e.toString());
    }

    @Test
    public void wrongFamilyAndUnknownPath() {
        error("gif", volume(null, null, null, null), "body", FieldError.INVALID_VALUE);
        error("bmp", volume(null, null, null, null), "format", FieldError.INVALID_VALUE);
    }

    // ---- helpers

    private static void ok(String path, Object body) {
        assertEquals(List.of(), ExportRequestValidator.validate(path, body), path);
    }

    private static void options(String path, Object body, String field) {
        error(path, body, field, FieldError.INVALID_OPTIONS);
    }

    private static void error(String path, Object body, String field, String code) {
        List<FieldError> errors = ExportRequestValidator.validate(path, body);
        assertTrue(errors.stream().anyMatch(f -> f.field().equals(field) && f.code().equals(code)),
                path + ": expected " + field + " " + code + " in " + errors);
    }
}
