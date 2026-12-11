package org.vcell.api.mapping.exports;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import cbit.vcell.export.server.ExportFormat;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.CsvLayout;
import org.vcell.api.dto.exports.ExportDisplay;
import org.vcell.api.dto.exports.ExportFull;
import org.vcell.api.dto.exports.ExportGeometry;
import org.vcell.api.dto.exports.ExportPoint;
import org.vcell.api.dto.exports.ExportRendering;
import org.vcell.api.dto.exports.ExportSelection;
import org.vcell.api.dto.exports.ExportSelections;
import org.vcell.api.dto.exports.ExportSlice;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.MembraneCurveSelection;
import org.vcell.api.dto.exports.MembranePointSelection;
import org.vcell.api.dto.exports.N5DatasetExportRequest;
import org.vcell.api.dto.exports.SelectionVariableKind;
import org.vcell.api.dto.exports.TableDataType;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.exports.TableSimulation;
import org.vcell.api.dto.exports.VolumeCurveSelection;
import org.vcell.api.dto.exports.VolumeExportRequest;
import org.vcell.api.dto.exports.VolumePointSelection;
import org.vcell.api.dto.problem.FieldError;

/**
 * Checks an export request against its path before anything is resolved or queued (exports design §4.8): required
 * fields, ranges, and the {@code invalid-options} table (fields that do not fit the path). What needs the dataset
 * (time and job indexes against its counts, variable names, functions) is checked by the endpoint after it resolves
 * the dataset. An empty answer means the request may be mapped with {@link ExportRequestMapper#toExportSpecs}.
 */
public final class ExportRequestValidator {

    /** The most selections one table export takes. */
    public static final int MAX_SELECTIONS = 1000;
    /** The most simulations one table export takes. */
    public static final int MAX_SIMULATIONS = 100;

    private ExportRequestValidator() {
    }

    /** The problems of {@code body} on {@code path}; empty when it may be mapped. */
    /** A field error of an export request that vcell-rest finds against the dataset or the request's limits. */
    public static FieldError error(String field, String code, String message) {
        return new FieldError(field, code, message);
    }

    public static List<FieldError> validate(String path, Object body) {
        List<FieldError> e = new ArrayList<>();
        ExportFormat format = ExportFormats.fromPath(path);
        if (format == null) {
            e.add(new FieldError("format", FieldError.INVALID_VALUE, "'" + path + "' is not an export format."));
            return e;
        }
        ExportFormats.Family family = ExportFormats.family(format);
        if (body == null) {
            e.add(new FieldError("body", FieldError.REQUIRED, "A request body is required."));
            return e;
        }
        if (!family.requestClass().isInstance(body)) {
            e.add(new FieldError("body", FieldError.INVALID_VALUE, "A " + path + " export takes a " + family.requestClass().getSimpleName() + "."));
            return e;
        }
        switch (family) {
            case TABLE -> table(format, (TableExportRequest) body, e);
            case IMAGE -> image(format, (ImageExportRequest) body, e);
            case ANIMATION -> animation(format, (AnimationExportRequest) body, e);
            case VOLUME -> volume(format, (VolumeExportRequest) body, e);
            case N5 -> n5((N5DatasetExportRequest) body, e);
        }
        return e;
    }

    // ---- families

    private static void table(ExportFormat format, TableExportRequest r, List<FieldError> e) {
        shared(r.variables(), r.beginTimeIndex(), r.endTimeIndex(), e);
        List<TableSimulation> sims = r.simulations();
        if (sims == null || sims.isEmpty()) {
            e.add(new FieldError("simulations", FieldError.REQUIRED, "At least one simulation is required."));
        } else if (sims.size() > MAX_SIMULATIONS) {
            e.add(new FieldError("simulations", FieldError.TOO_MANY, "At most " + MAX_SIMULATIONS + " simulations."));
        } else {
            for (int i = 0; i < sims.size(); i++) {
                simulation("simulations[" + i + "]", sims.get(i), e);
            }
        }
        boolean simsOk = e.stream().noneMatch(f -> f.field().startsWith("simulations"));
        if (r.dataType() == null) {
            e.add(new FieldError("dataType", FieldError.REQUIRED, "Required: variables or particles."));
        } else if (r.dataType() == TableDataType.UNKNOWN) {
            e.add(new FieldError("dataType", FieldError.INVALID_VALUE, "Must be variables or particles."));
        }
        boolean particles = r.dataType() == TableDataType.PARTICLES;
        if (particles) {
            if (r.geometry() != null) {
                options(e, "geometry", "A particles table takes no geometry.");
            }
            if (simsOk && (sims.size() != 1 || sims.get(0).jobIndexes().size() != 1)) {
                options(e, "simulations", "A particles table reads one simulation and one job.");
            }
            if (format == ExportFormat.HDF5) {
                // ASCIIExporter writes particles as CSV only; the HDF5 path would read its output as a file name
                options(e, "dataType", "Particles are exported as CSV only.");
            }
        } else if (r.dataType() == TableDataType.VARIABLES) {
            if (r.geometry() == null) {
                options(e, "geometry", "A variables table needs a geometry: selections, slice or full.");
            } else {
                geometry("geometry", r.geometry(), true, true, true, e);
            }
            // the exporter applies one list of scan jobs to every simulation (ASCIIExporter :659-669); with one job each,
            // every simulation reads its own (the desktop sends the viewed job of a scan and job 0 of a simulation without)
            if (simsOk && sims.size() > 1 && sims.stream().anyMatch(t -> t.jobIndexes().size() > 1)) {
                List<Integer> first = sims.get(0).jobIndexes();
                for (int i = 1; i < sims.size(); i++) {
                    if (!first.equals(sims.get(i).jobIndexes())) {
                        options(e, "simulations[" + i + "].jobIndexes", "With several jobs per simulation, every simulation lists the same jobs.");
                    }
                }
            }
        }
        if (format == ExportFormat.CSV) {
            if (r.layout() == null) {
                options(e, "layout", "A CSV export needs a layout: var-time-val or time-sim-var.");
            } else if (r.layout() == CsvLayout.UNKNOWN) {
                e.add(new FieldError("layout", FieldError.INVALID_VALUE, "Must be var-time-val or time-sim-var."));
            } else if (r.layout() == CsvLayout.TIME_SIM_VAR) {
                if (!(r.geometry() instanceof ExportSelections)) {
                    options(e, "layout", "time-sim-var needs selections geometry.");
                }
                if (simsOk && sims.get(0).jobIndexes().size() > 1) {
                    options(e, "layout", "time-sim-var exports one job.");
                }
            }
        } else if (r.layout() != null) {
            options(e, "layout", "Only a CSV export takes a layout.");
        }
    }

    private static void simulation(String at, TableSimulation s, List<FieldError> e) {
        if (s == null) {
            e.add(new FieldError(at, FieldError.REQUIRED, "A simulation is required, not null."));
            return;
        }
        simulationId(at + ".simulationId", s.simulationId(), e);
        List<Integer> jobs = s.jobIndexes();
        if (jobs == null || jobs.isEmpty()) {
            e.add(new FieldError(at + ".jobIndexes", FieldError.REQUIRED, "At least one job index is required."));
            return;
        }
        HashSet<Integer> seen = new HashSet<>();
        for (int j = 0; j < jobs.size(); j++) {
            Integer job = jobs.get(j);
            if (job == null || job < 0) {
                e.add(new FieldError(at + ".jobIndexes[" + j + "]", FieldError.OUT_OF_RANGE, "A job index is 0 or more."));
            } else if (!seen.add(job)) {
                e.add(new FieldError(at + ".jobIndexes[" + j + "]", FieldError.DUPLICATE, "Job " + job + " appears more than once."));
            }
        }
        if (s.scanConstantValues() != null) {
            if (s.scanConstantValues().size() != jobs.size()) {
                e.add(new FieldError(at + ".scanConstantValues", FieldError.INVALID_VALUE, "One row per entry of jobIndexes."));
            }
            int names = s.scanConstantNames() == null ? 0 : s.scanConstantNames().size();
            for (int k = 0; k < s.scanConstantValues().size(); k++) {
                List<String> row = s.scanConstantValues().get(k);
                if (row == null || row.size() != names) {
                    e.add(new FieldError(at + ".scanConstantValues[" + k + "]", FieldError.INVALID_VALUE, "One value per scan constant name."));
                }
            }
        }
    }

    private static void image(ExportFormat format, ImageExportRequest r, List<FieldError> e) {
        oneJob(r.simulationId(), r.jobIndex(), e);
        shared(r.variables(), r.beginTimeIndex(), r.endTimeIndex(), e);
        imageGeometry(r.geometry(), e);
        rendering(r.rendering(), r.variables(), e);
        if (format == ExportFormat.FORMAT_JPEG) {
            quality(r.quality(), e);
        } else if (r.quality() != null) {
            options(e, "quality", "Only a JPEG export takes a quality.");
        }
    }

    private static void animation(ExportFormat format, AnimationExportRequest r, List<FieldError> e) {
        oneJob(r.simulationId(), r.jobIndex(), e);
        shared(r.variables(), r.beginTimeIndex(), r.endTimeIndex(), e);
        imageGeometry(r.geometry(), e);
        rendering(r.rendering(), r.variables(), e);
        if (!(r.durationMillis() >= 0) || Double.isInfinite(r.durationMillis())) {
            e.add(new FieldError("durationMillis", FieldError.OUT_OF_RANGE, "A finite duration, 0 or more."));
        }
        if (format == ExportFormat.QUICKTIME) {
            quality(r.quality(), e);
            if (r.qtvr() == null) options(e, "qtvr", "A QuickTime export needs qtvr.");
            if (r.looping() != null) options(e, "looping", "Only an animated GIF takes looping.");
        } else {
            if (r.looping() == null) {
                options(e, "looping", "An animated GIF needs looping (0 for forever).");
            } else if (r.looping() < 0) {
                e.add(new FieldError("looping", FieldError.OUT_OF_RANGE, "0 or more."));
            }
            if (r.quality() != null) options(e, "quality", "Only a QuickTime export takes a quality.");
            if (r.qtvr() != null) options(e, "qtvr", "Only a QuickTime export takes qtvr.");
        }
    }

    private static void volume(ExportFormat format, VolumeExportRequest r, List<FieldError> e) {
        oneJob(r.simulationId(), r.jobIndex(), e);
        shared(r.variables(), r.beginTimeIndex(), r.endTimeIndex(), e);
        boolean nrrd = format == ExportFormat.NRRD;
        if (nrrd) {
            if (r.geometry() == null) {
                options(e, "geometry", "An NRRD export needs a geometry: slice, or full without axis.");
            } else {
                geometry("geometry", r.geometry(), false, true, false, e);
            }
            if (r.layout() == null) {
                options(e, "layout", "An NRRD export needs a layout.");
            } else if (r.layout() == org.vcell.api.dto.exports.NrrdLayout.UNKNOWN) {
                e.add(new FieldError("layout", FieldError.INVALID_VALUE, "Must be single, by-time or by-variable."));
            }
            if (r.separateHeader() == null) options(e, "separateHeader", "An NRRD export needs separateHeader.");
        } else {
            if (r.geometry() != null) options(e, "geometry", "Only an NRRD export takes a geometry.");
            if (r.layout() != null) options(e, "layout", "Only an NRRD export takes a layout.");
            if (r.separateHeader() != null) options(e, "separateHeader", "Only an NRRD export takes separateHeader.");
        }
        if (format == ExportFormat.PLY) {
            displays("displays", r.displays(), r.variables(), e);
        } else if (r.displays() != null) {
            options(e, "displays", "Only a PLY export takes displays.");
        }
    }

    private static void n5(N5DatasetExportRequest r, List<FieldError> e) {
        oneJob(r.simulationId(), r.jobIndex(), e);
        shared(r.variables(), r.beginTimeIndex(), r.endTimeIndex(), e);
        if (r.compression() == null) {
            e.add(new FieldError("compression", FieldError.REQUIRED, "Required: raw, bzip or gzip."));
        } else if (r.compression() == org.vcell.api.dto.exports.N5Compression.UNKNOWN) {
            e.add(new FieldError("compression", FieldError.INVALID_VALUE, "Must be raw, bzip or gzip."));
        }
        if (r.datasetName() == null || r.datasetName().isBlank()) {
            e.add(new FieldError("datasetName", FieldError.REQUIRED, "A dataset name is required."));
        } else if (r.datasetName().length() > 255) {
            e.add(new FieldError("datasetName", FieldError.TOO_LONG, "At most 255 characters."));
        }
    }

    // ---- parts

    private static void shared(List<String> variables, int begin, int end, List<FieldError> e) {
        if (variables == null || variables.isEmpty()) {
            e.add(new FieldError("variables", FieldError.REQUIRED, "At least one variable is required."));
        } else {
            for (int i = 0; i < variables.size(); i++) {
                if (variables.get(i) == null || variables.get(i).isBlank()) {
                    e.add(new FieldError("variables[" + i + "]", FieldError.REQUIRED, "A variable name is required."));
                }
            }
        }
        if (begin < 0) {
            e.add(new FieldError("beginTimeIndex", FieldError.OUT_OF_RANGE, "0 or more."));
        }
        if (end < begin) {
            e.add(new FieldError("endTimeIndex", FieldError.OUT_OF_RANGE, "At least beginTimeIndex."));
        }
    }

    private static void oneJob(String simulationId, int jobIndex, List<FieldError> e) {
        simulationId("simulationId", simulationId, e);
        if (jobIndex < 0) {
            e.add(new FieldError("jobIndex", FieldError.OUT_OF_RANGE, "A job index is 0 or more."));
        }
    }

    private static void simulationId(String at, String id, List<FieldError> e) {
        if (id == null || id.isEmpty()) {
            e.add(new FieldError(at, FieldError.REQUIRED, "A simulation id is required."));
        } else if (!id.matches("[1-9][0-9]{0,18}")) {
            e.add(new FieldError(at, FieldError.INVALID_ID, "A simulation id is a decimal number."));
        }
    }

    private static void imageGeometry(ExportGeometry g, List<FieldError> e) {
        if (g == null) {
            options(e, "geometry", "An image or animation needs a geometry: slice, or full with axis.");
        } else {
            geometry("geometry", g, false, true, true, e);
        }
    }

    /** One geometry: which kinds the path takes, and whether {@code full} needs an axis (true) or refuses one. */
    private static void geometry(String at, ExportGeometry g, boolean selectionsAllowed, boolean sliceAllowed, boolean fullNeedsAxis,
                                 List<FieldError> e) {
        if (g instanceof ExportSelections s) {
            if (!selectionsAllowed) {
                options(e, at, "This format takes no selections geometry.");
                return;
            }
            if (s.selections() == null || s.selections().isEmpty()) {
                e.add(new FieldError(at + ".selections", FieldError.REQUIRED, "At least one selection is required."));
            } else if (s.selections().size() > MAX_SELECTIONS) {
                e.add(new FieldError(at + ".selections", FieldError.TOO_MANY, "At most " + MAX_SELECTIONS + " selections."));
            } else {
                for (int i = 0; i < s.selections().size(); i++) {
                    selection(at + ".selections[" + i + "]", s.selections().get(i), e);
                }
            }
        } else if (g instanceof ExportSlice s) {
            if (!sliceAllowed) {
                options(e, at, "This format takes no slice geometry.");
            }
            axis(at + ".axis", s.axis(), e);
            if (s.sliceIndex() < 0) {
                e.add(new FieldError(at + ".sliceIndex", FieldError.OUT_OF_RANGE, "0 or more."));
            }
        } else if (g instanceof ExportFull f) {
            if (fullNeedsAxis && f.axis() == null) {
                options(e, at + ".axis", "full needs the axis it is sliced along.");
            } else if (!fullNeedsAxis && f.axis() != null) {
                options(e, at + ".axis", "full takes no axis for this format.");
            } else if (f.axis() != null) {
                axis(at + ".axis", f.axis(), e);
            }
        } else {
            e.add(new FieldError(at + ".kind", FieldError.INVALID_VALUE, "Must be selections, slice or full."));
        }
    }

    private static void axis(String at, int axis, List<FieldError> e) {
        if (axis < 0 || axis > 2) {
            e.add(new FieldError(at, FieldError.OUT_OF_RANGE, "0 (x), 1 (y) or 2 (z)."));
        }
    }

    private static void selection(String at, ExportSelection s, List<FieldError> e) {
        if (s == null) {
            e.add(new FieldError(at, FieldError.REQUIRED, "A selection is required, not null."));
        } else if (s instanceof VolumePointSelection p) {
            point(at + ".point", p.point(), e);
            volumeKind(at, p.variableKind(), e);
        } else if (s instanceof VolumeCurveSelection c) {
            points(at + ".points", c.points(), 2, e);
            volumeKind(at, c.variableKind(), e);
        } else if (s instanceof MembranePointSelection m) {
            point(at + ".point", m.point(), e);
            int segments = membrane(at, m.membraneCurve(), m.membraneCurveClosed(), m.membraneIndexes(), m.variableKind(), e);
            segment(at + ".segment", m.segment(), segments, e);
        } else if (s instanceof MembraneCurveSelection m) {
            point(at + ".start", m.start(), e);
            point(at + ".end", m.end(), e);
            int segments = membrane(at, m.membraneCurve(), m.membraneCurveClosed(), m.membraneIndexes(), m.variableKind(), e);
            segment(at + ".beginSegment", m.beginSegment(), segments, e);
            segment(at + ".endSegment", m.endSegment(), segments, e);
            // CurveSelectionInfo refuses, on an open curve, a run against its direction ("curve selection is corrupted")
            if (segments >= 0 && !m.membraneCurveClosed()
                    && ((m.beginSegment() < m.endSegment() && m.directionNegative()) || (m.beginSegment() > m.endSegment() && !m.directionNegative()))) {
                e.add(new FieldError(at + ".directionNegative", FieldError.INVALID_VALUE,
                        "On an open membrane curve, a run from a lower to a higher segment is not negative, and the reverse is."));
            }
        } else {
            e.add(new FieldError(at + ".kind", FieldError.UNSUPPORTED_SELECTION,
                    "Must be volume-point, volume-curve, membrane-point or membrane-curve."));
        }
    }

    /** Checks a membrane curve and its indexes; answers its segment count, or -1 when it is not usable. */
    private static int membrane(String at, List<ExportPoint> curve, boolean closed, List<Integer> indexes, SelectionVariableKind kind,
                                List<FieldError> e) {
        if (kind != SelectionVariableKind.MEMBRANE && kind != SelectionVariableKind.MEMBRANE_REGION) {
            e.add(new FieldError(at + ".variableKind", FieldError.UNSUPPORTED_SELECTION, "A membrane selection samples membrane or membrane-region."));
        }
        if (!points(at + ".membraneCurve", curve, 2, e)) {
            return -1;
        }
        int segments = closed ? curve.size() : curve.size() - 1;
        if (indexes == null || indexes.size() != segments) {
            e.add(new FieldError(at + ".membraneIndexes", FieldError.INVALID_VALUE, "One index per segment of the membrane curve (" + segments + ")."));
            return -1;
        }
        for (int i = 0; i < indexes.size(); i++) {
            if (indexes.get(i) == null || indexes.get(i) < 0) {
                e.add(new FieldError(at + ".membraneIndexes[" + i + "]", FieldError.OUT_OF_RANGE, "0 or more."));
            }
        }
        return segments;
    }

    private static void segment(String at, int segment, int segments, List<FieldError> e) {
        if (segment < 0 || (segments >= 0 && segment >= segments)) {
            e.add(new FieldError(at, FieldError.OUT_OF_RANGE, "A segment of the membrane curve."));
        }
    }

    private static void volumeKind(String at, SelectionVariableKind kind, List<FieldError> e) {
        if (kind != SelectionVariableKind.VOLUME && kind != SelectionVariableKind.VOLUME_REGION && kind != SelectionVariableKind.POST_PROCESSING) {
            e.add(new FieldError(at + ".variableKind", FieldError.UNSUPPORTED_SELECTION, "A volume selection samples volume, volume-region or post-processing."));
        }
    }

    private static void point(String at, ExportPoint p, List<FieldError> e) {
        if (p == null) {
            e.add(new FieldError(at, FieldError.REQUIRED, "A point is required."));
        } else if (!Double.isFinite(p.x()) || !Double.isFinite(p.y()) || !Double.isFinite(p.z())) {
            e.add(new FieldError(at, FieldError.INVALID_VALUE, "Coordinates are finite numbers."));
        }
    }

    private static boolean points(String at, List<ExportPoint> points, int min, List<FieldError> e) {
        if (points == null || points.size() < min) {
            e.add(new FieldError(at, FieldError.REQUIRED, "At least " + min + " points."));
            return false;
        }
        int before = e.size();
        for (int i = 0; i < points.size(); i++) {
            point(at + "[" + i + "]", points.get(i), e);
        }
        return e.size() == before;
    }

    private static void rendering(ExportRendering g, List<String> variables, List<FieldError> e) {
        if (g == null) {
            e.add(new FieldError("rendering", FieldError.REQUIRED, "Rendering options are required."));
            return;
        }
        displays("rendering.displays", g.displays(), variables, e);
        if (g.mirroring() == null || g.mirroring() == org.vcell.api.dto.exports.ExportMirroring.UNKNOWN) {
            e.add(new FieldError("rendering.mirroring", g.mirroring() == null ? FieldError.REQUIRED : FieldError.INVALID_VALUE, "none, left, top, right or bottom."));
        }
        if (g.meshMode() == null || g.meshMode() == org.vcell.api.dto.exports.ExportMeshMode.UNKNOWN) {
            e.add(new FieldError("rendering.meshMode", g.meshMode() == null ? FieldError.REQUIRED : FieldError.INVALID_VALUE, "normal or mesh."));
        }
        if (g.particleMode() == null || g.particleMode() == org.vcell.api.dto.exports.ExportParticleMode.UNKNOWN) {
            e.add(new FieldError("rendering.particleMode", g.particleMode() == null ? FieldError.REQUIRED : FieldError.INVALID_VALUE, "none or selected."));
        }
        if (g.outlineThickness() < 0) e.add(new FieldError("rendering.outlineThickness", FieldError.OUT_OF_RANGE, "0 or more."));
        if (g.imageScale() < 1) e.add(new FieldError("rendering.imageScale", FieldError.OUT_OF_RANGE, "1 or more."));
        // 0 when no membrane variable is drawn (MediaSettingsPanel disables the slider and sends 0)
        if (g.membraneScale() < 0) e.add(new FieldError("rendering.membraneScale", FieldError.OUT_OF_RANGE, "0 or more."));
    }

    private static void displays(String at, List<ExportDisplay> displays, List<String> variables, List<FieldError> e) {
        if (displays == null) {
            options(e, at, "One display per variable is required.");
            return;
        }
        if (variables != null && displays.size() != variables.size()) {
            options(e, at, "One display per variable: " + (variables == null ? 0 : variables.size()) + ".");
        }
        for (int i = 0; i < displays.size(); i++) {
            ExportDisplay d = displays.get(i);
            String di = at + "[" + i + "]";
            if (d == null) {
                e.add(new FieldError(di, FieldError.REQUIRED, "A display is required, not null."));
                continue;
            }
            if (d.colorMode() == null || d.colorMode().isBlank()) {
                e.add(new FieldError(di + ".colorMode", FieldError.REQUIRED, "A colour map name is required."));
            }
            if ((d.scaleMin() == null) != (d.scaleMax() == null)) {
                e.add(new FieldError(di + ".scaleMax", FieldError.INVALID_VALUE, "scaleMin and scaleMax come together."));
            } else if (d.scaleMin() != null && !(Double.isFinite(d.scaleMin()) && Double.isFinite(d.scaleMax()) && d.scaleMin() <= d.scaleMax())) {
                e.add(new FieldError(di + ".scaleMax", FieldError.OUT_OF_RANGE, "Finite, with scaleMin at most scaleMax."));
            }
            if (d.specialColors() != null && d.specialColors().contains(null)) {
                e.add(new FieldError(di + ".specialColors", FieldError.INVALID_VALUE, "Colours are integers, not null."));
            }
        }
    }

    private static void quality(Float q, List<FieldError> e) {
        if (q == null) {
            options(e, "quality", "This format needs a quality, 0 to 1.");
        } else if (!(q >= 0f && q <= 1f)) {
            e.add(new FieldError("quality", FieldError.OUT_OF_RANGE, "0 to 1."));
        }
    }

    private static void options(List<FieldError> e, String field, String message) {
        e.add(new FieldError(field, FieldError.INVALID_OPTIONS, message));
    }
}
