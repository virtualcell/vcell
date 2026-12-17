package org.vcell.api.mapping.exports;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import cbit.image.DisplayPreferences;
import cbit.vcell.export.server.ASCIISpecs;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportParamScanInfo;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.FormatSpecificSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.HumanReadableExportData;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.MovieSpecs;
import cbit.vcell.export.server.N5Specs;
import cbit.vcell.export.server.PLYSpecs;
import cbit.vcell.export.server.RasterSpecs;
import cbit.vcell.export.server.SimNameSimDataID;
import cbit.vcell.export.server.TimeSpecs;
import cbit.vcell.export.server.VariableSpecs;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.CsvLayout;
import org.vcell.api.dto.exports.ExportDisplay;
import org.vcell.api.dto.exports.ExportFull;
import org.vcell.api.dto.exports.ExportGeometry;
import org.vcell.api.dto.exports.ExportLabels;
import org.vcell.api.dto.exports.ExportMeshMode;
import org.vcell.api.dto.exports.ExportMirroring;
import org.vcell.api.dto.exports.ExportParticleMode;
import org.vcell.api.dto.exports.ExportRendering;
import org.vcell.api.dto.exports.ExportSelections;
import org.vcell.api.dto.exports.ExportSlice;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.N5Compression;
import org.vcell.api.dto.exports.N5DatasetExportRequest;
import org.vcell.api.dto.exports.NrrdLayout;
import org.vcell.api.dto.exports.TableDataType;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.exports.TableSimulation;
import org.vcell.api.dto.exports.VolumeExportRequest;
import org.vcell.util.Range;
import org.vcell.util.document.VCDataIdentifier;

/**
 * The five export request families to and from the RPC's {@link ExportSpecs} (exports design §4.2).
 * <p>
 * {@link #toExportSpecs} is the export pod's direction: it builds the same {@code ExportSpecs} the RPC path builds,
 * with every field no exporter reads set to the fixed value of §4.2's table, the time array from the dataset's
 * times, and no display masks (the export pod adds them, {@link ExportDisplayMasks}). {@link #toRequest} is the
 * desktop's direction. A request is checked with {@link ExportRequestValidator} before it is mapped.
 */
public final class ExportRequestMapper {

    /** A simulation the server resolved for a request: its identifier, and its job count. */
    public record SimulationRef(VCSimulationIdentifier id, int jobCount) {
    }

    /** Resolves a request's simulation id; the caller has checked access. */
    @FunctionalInterface
    public interface SimulationResolver {
        SimulationRef resolve(String simulationId);
    }

    /** A request as the desktop sends it: the path segment and the body. */
    public record ExportCall(String format, Object body) {
    }

    /** The default slice axis for a geometry no exporter reads: z. */
    static final int AXIS_Z = 2;

    private ExportRequestMapper() {
    }

    // =========================================================================================================
    // request -> ExportSpecs (export pod)

    /**
     * The RPC export specification of a v2 request.
     *
     * @param path    the format's path segment ({@link ExportFormats})
     * @param body    the request, of the path's family
     * @param sims    resolves each simulation id
     * @param times   the dataset's times ({@code info.times})
     * @param mesh    the dataset's mesh, for spatial selections (may be null when there are none)
     */
    public static ExportSpecs toExportSpecs(String path, Object body, SimulationResolver sims, double[] times, CartesianMesh mesh) {
        ExportFormat format = ExportFormats.fromPath(path);
        if (format == null) {
            throw new IllegalArgumentException("unknown export format '" + path + "'");
        }
        ExportFormats.Family family = ExportFormats.family(format);
        if (!family.requestClass().isInstance(body)) {
            throw new IllegalArgumentException("a " + path + " export takes a " + family.requestClass().getSimpleName());
        }
        return switch (family) {
            case TABLE -> table(format, (TableExportRequest) body, sims, times, mesh);
            case IMAGE -> image(format, (ImageExportRequest) body, sims, times);
            case ANIMATION -> animation(format, (AnimationExportRequest) body, sims, times);
            case VOLUME -> volume(format, (VolumeExportRequest) body, sims, times);
            case N5 -> n5((N5DatasetExportRequest) body, sims, times);
        };
    }

    private static ExportSpecs table(ExportFormat format, TableExportRequest r, SimulationResolver sims, double[] times, CartesianMesh mesh) {
        List<TableSimulation> simulations = r.simulations();
        SimNameSimDataID[] ids = new SimNameSimDataID[simulations.size()];
        VCSimulationIdentifier firstId = null;
        for (int i = 0; i < ids.length; i++) {
            TableSimulation s = simulations.get(i);
            SimulationRef ref = sims.resolve(s.simulationId());
            if (i == 0) {
                firstId = ref.id();
            }
            ids[i] = new SimNameSimDataID(s.name() == null ? "" : s.name(), ref.id(), scanInfo(s, ref.jobCount()));
        }
        List<Integer> jobs = simulations.get(0).jobIndexes();
        int[] multiple = jobs.size() > 1 ? ints(jobs) : null;
        boolean hdf5 = format == ExportFormat.HDF5;
        boolean particles = r.dataType() == TableDataType.PARTICLES;
        ASCIISpecs specs = new ASCIISpecs(ids,
                particles ? ExportEnums.ExportableDataType.PDE_PARTICLE_DATA : ExportEnums.ExportableDataType.PDE_VARIABLE_DATA,
                ExportFormat.CSV, multiple,
                hdf5 || r.layout() != CsvLayout.TIME_SIM_VAR ? ASCIISpecs.CsvRoiLayout.var_time_val : ASCIISpecs.CsvRoiLayout.time_sim_var,
                hdf5, r.switchRowsColumns());
        GeometrySpecs geometry = particles ? unreadGeometry() : geometry(r.geometry(), mesh);
        return new ExportSpecs(new VCSimulationDataIdentifier(firstId, jobs.get(0)), format,
                variables(r.variables()), times(r.beginTimeIndex(), r.endTimeIndex(), times), geometry, specs,
                simulationName(r.labels()), r.contextName() == null ? "" : r.contextName(), labels(r.labels(), "", null));
    }

    /**
     * The RPC's scan info for one simulation (§4.2, "Tables' simulations"): null for a simulation with one job;
     * otherwise every job of the simulation, the request's first job as the default, and the request's scan values
     * in the rows of the jobs it lists (the exporter prints only those).
     */
    static ExportParamScanInfo scanInfo(TableSimulation s, int jobCount) {
        if (jobCount <= 1) {
            return null;
        }
        String[] names = s.scanConstantNames() == null ? new String[0] : s.scanConstantNames().toArray(new String[0]);
        int[] jobIndexes = new int[jobCount];
        String[][] values = new String[jobCount][];
        for (int i = 0; i < jobCount; i++) {
            jobIndexes[i] = i;
            values[i] = new String[names.length];
        }
        List<List<String>> given = s.scanConstantValues();
        for (int k = 0; given != null && k < s.jobIndexes().size() && k < given.size(); k++) {
            List<String> row = given.get(k);
            int job = s.jobIndexes().get(k);
            if (row != null && job >= 0 && job < jobCount) {
                values[job] = row.toArray(new String[0]);
            }
        }
        return new ExportParamScanInfo(jobIndexes, s.jobIndexes().get(0), names, values);
    }

    private static ExportSpecs image(ExportFormat format, ImageExportRequest r, SimulationResolver sims, double[] times) {
        ExportRendering g = r.rendering();
        boolean jpeg = format == ExportFormat.FORMAT_JPEG;
        ImageSpecs specs = new ImageSpecs(displays(g.displays()), format,
                jpeg ? ExportEnums.CompressionFormats.COMPRESSED_JPEG_DEFAULT : ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT,
                mirroring(g.mirroring()), 0.0, 0, g.outlineThickness(), g.imageScale(), g.membraneScale(), meshMode(g.meshMode()),
                jpeg ? r.quality() : 1.0f, g.overlay(), particleMode(g.particleMode()));
        return spec(format, r.simulationId(), r.jobIndex(), sims, r.variables(), r.beginTimeIndex(), r.endTimeIndex(), times,
                geometry(r.geometry(), null), specs, r.labels(), "", null);
    }

    private static ExportSpecs animation(ExportFormat format, AnimationExportRequest r, SimulationResolver sims, double[] times) {
        ExportRendering g = r.rendering();
        FormatSpecificSpecs specs;
        if (format == ExportFormat.QUICKTIME) {
            specs = new MovieSpecs(r.durationMillis(), g.overlay(), displays(g.displays()), ExportFormat.FORMAT_JPEG,
                    mirroring(g.mirroring()), g.outlineThickness(), g.imageScale(), g.membraneScale(), meshMode(g.meshMode()),
                    FormatSpecificSpecs.CODEC_JPEG, r.quality(), r.qtvr(), particleMode(g.particleMode()));
        } else {
            specs = new ImageSpecs(displays(g.displays()), format, ExportEnums.CompressionFormats.COMPRESSED_GIF_DEFAULT,
                    mirroring(g.mirroring()), r.durationMillis(), r.looping(), g.outlineThickness(), g.imageScale(), g.membraneScale(),
                    meshMode(g.meshMode()), 1.0f, g.overlay(), particleMode(g.particleMode()));
        }
        return spec(format, r.simulationId(), r.jobIndex(), sims, r.variables(), r.beginTimeIndex(), r.endTimeIndex(), times,
                geometry(r.geometry(), null), specs, r.labels(), "", null);
    }

    private static ExportSpecs volume(ExportFormat format, VolumeExportRequest r, SimulationResolver sims, double[] times) {
        FormatSpecificSpecs specs = null;
        GeometrySpecs geometry = unreadGeometry();
        if (format == ExportFormat.NRRD) {
            specs = new RasterSpecs(rasterFormat(r.layout()), r.separateHeader());
            geometry = geometry(r.geometry(), null);
        } else if (format == ExportFormat.PLY) {
            specs = new PLYSpecs(true, displays(r.displays()));
        }
        return spec(format, r.simulationId(), r.jobIndex(), sims, r.variables(), r.beginTimeIndex(), r.endTimeIndex(), times,
                geometry, specs, r.labels(), "", null);
    }

    private static ExportSpecs n5(N5DatasetExportRequest r, SimulationResolver sims, double[] times) {
        N5Specs specs = new N5Specs(ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, ExportFormat.N5,
                compression(r.compression()), r.datasetName());
        // two copies, as v1's listener has them: the N5 specs' map and the labels' map (which the exporter reads)
        Map<Integer, String> subVolumes = r.subVolumes() == null ? null : new TreeMap<>(r.subVolumes());
        specs.subVolumeMapping = r.subVolumes() == null ? null : new TreeMap<>(r.subVolumes());
        return spec(ExportFormat.N5, r.simulationId(), r.jobIndex(), sims, r.variables(), r.beginTimeIndex(),
                r.endTimeIndex(), times, unreadGeometry(), specs, r.labels(), r.datasetName(), subVolumes);
    }

    private static ExportSpecs spec(ExportFormat format, String simulationId, int jobIndex, SimulationResolver sims,
                                     List<String> variables, int begin, int end, double[] times, GeometrySpecs geometry,
                                     FormatSpecificSpecs specs, ExportLabels labels, String savedName, Map<Integer, String> subVolumes) {
        VCSimulationIdentifier id = sims.resolve(simulationId).id();
        HumanReadableExportData human = format == ExportFormat.N5 && labels == null
                ? new HumanReadableExportData(null, null, null, null, savedName, null, false, subVolumes)
                : labels(labels, savedName, subVolumes);
        return new ExportSpecs(new VCSimulationDataIdentifier(id, jobIndex), format, variables(variables),
                times(begin, end, times), geometry, specs, simulationName(labels), "", human);
    }

    // =========================================================================================================
    // ExportSpecs -> request (desktop)

    /**
     * The v2 request of the desktop's RPC export specification, without {@code functions} (the facade adds the
     * user's functions from the {@code OutputContext}). Throws {@link IllegalArgumentException} (or its subclass
     * {@link ExportSelectionMapper.UnsupportedSelectionException}) for a specification v2 does not carry; the
     * facade reports it as an error (design §6: no RPC fallback once the switch is on).
     */
    public static ExportCall toRequest(ExportSpecs specs) {
        String path = ExportFormats.path(specs.getFormat());
        if (path == null) {
            throw new IllegalArgumentException("export format " + specs.getFormat() + " is not offered by v2");
        }
        if (!(specs.getVCDataIdentifier() instanceof VCSimulationDataIdentifier vcd)) {
            throw new IllegalArgumentException("export of a " + specs.getVCDataIdentifier() + " is not offered by v2");
        }
        String simulationId = vcd.getVcSimID().getSimulationKey().toString();
        int jobIndex = vcd.getJobIndex();
        List<String> variables = Arrays.asList(specs.getVariableSpecs().getVariableNames());
        int begin = specs.getTimeSpecs().getBeginTimeIndex();
        int end = specs.getTimeSpecs().getEndTimeIndex();
        ExportLabels labels = labels(specs.getHumanReadableExportData());
        FormatSpecificSpecs f = specs.getFormatSpecificSpecs();
        Object body = switch (ExportFormats.family(specs.getFormat())) {
            case TABLE -> tableRequest(specs, (ASCIISpecs) f, variables, begin, end, labels);
            case IMAGE -> {
                ImageSpecs s = (ImageSpecs) f;
                yield new ImageExportRequest(simulationId, jobIndex, variables, begin, end, null,
                        geometryOf(specs.getGeometrySpecs(), true), rendering(s), specs.getFormat() == ExportFormat.FORMAT_JPEG ? s.getcompressionQuality() : null, labels);
            }
            case ANIMATION -> {
                if (f instanceof MovieSpecs m) {
                    yield new AnimationExportRequest(simulationId, jobIndex, variables, begin, end, null,
                            geometryOf(specs.getGeometrySpecs(), true), rendering(m), m.getDuration(), null, m.getcompressionQuality(), m.isQTVR(), labels);
                }
                ImageSpecs s = (ImageSpecs) f;
                yield new AnimationExportRequest(simulationId, jobIndex, variables, begin, end, null,
                        geometryOf(specs.getGeometrySpecs(), true), rendering(s), s.getDuration(), s.getLoopingMode(), null, null, labels);
            }
            case VOLUME -> {
                if (specs.getFormat() == ExportFormat.NRRD) {
                    RasterSpecs s = (RasterSpecs) f;
                    yield new VolumeExportRequest(simulationId, jobIndex, variables, begin, end, null,
                            geometryOf(specs.getGeometrySpecs(), false), nrrdLayout(s.getFormat()), s.isSeparateHeader(), null, labels);
                }
                List<ExportDisplay> displays = specs.getFormat() == ExportFormat.PLY ? displaysOf(((PLYSpecs) f).getDisplayPreferences()) : null;
                yield new VolumeExportRequest(simulationId, jobIndex, variables, begin, end, null, null, null, null, displays, labels);
            }
            case N5 -> {
                N5Specs s = (N5Specs) f;
                Map<Integer, String> subVolumes = s.getSubVolumeMapping();
                if (subVolumes == null && specs.getHumanReadableExportData() != null) {
                    subVolumes = specs.getHumanReadableExportData().subVolume;
                }
                yield new N5DatasetExportRequest(simulationId, jobIndex, variables, begin, end, null,
                        compression(s.getCompressionLevel()), s.dataSetName, subVolumes == null ? null : new TreeMap<>(subVolumes), labels);
            }
        };
        return new ExportCall(path, body);
    }

    /**
     * {@code body}, a request of {@link #toRequest}, with {@code functions} (the user's functions the export needs; null
     * for none) in place of its own. Every request family has the component {@code functions}.
     */
    public static Object withFunctions(Object body, List<org.vcell.api.dto.data.FunctionDefinition> functions) {
        java.lang.reflect.RecordComponent[] components = body.getClass().getRecordComponents();
        if (components == null) {
            throw new IllegalArgumentException(body.getClass().getSimpleName() + " is not an export request");
        }
        Object[] values = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        boolean found = false;
        try {
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                if (components[i].getName().equals("functions")) {
                    values[i] = functions;
                    found = true;
                } else {
                    values[i] = components[i].getAccessor().invoke(body);
                }
            }
            if (!found) {
                throw new IllegalArgumentException(body.getClass().getSimpleName() + " has no functions");
            }
            return body.getClass().getDeclaredConstructor(types).newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("could not copy " + body.getClass().getSimpleName(), e);
        }
    }

    private static TableExportRequest tableRequest(ExportSpecs specs, ASCIISpecs s, List<String> variables, int begin, int end, ExportLabels labels) {
        SimNameSimDataID[] ids = s.getSimNameSimDataIDs();
        if (ids == null || ids.length == 0) {
            throw new IllegalArgumentException("a table export without simulations is not offered by v2");
        }
        boolean particles;
        switch (s.getDataType()) {
            case PDE_VARIABLE_DATA -> particles = false;
            case PDE_PARTICLE_DATA -> particles = true;
            default -> throw new IllegalArgumentException("table data type " + s.getDataType() + " is not offered by v2");
        }
        if (particles) {
            // the particle exporter reads only the export's own data identifier (ASCIIExporter.exportParticleData)
            VCSimulationDataIdentifier vcd = (VCSimulationDataIdentifier) specs.getVCDataIdentifier();
            TableSimulation viewed = new TableSimulation(vcd.getVcSimID().getSimulationKey().toString(), List.of(vcd.getJobIndex()),
                    ids[0].getSimulationName(), null, null);
            return new TableExportRequest(List.of(viewed), variables, begin, end, null, TableDataType.PARTICLES, null,
                    s.getSwitchRowsColumns(), specs.getFormat() == ExportFormat.HDF5 ? null : CsvLayout.VAR_TIME_VAL,
                    specs.getContextName(), labels);
        }
        List<TableSimulation> simulations = new ArrayList<>(ids.length);
        int[] multiple = s.getExportMultipleParamScans();
        for (SimNameSimDataID id : ids) {
            ExportParamScanInfo info = id.getExportParamScanInfo();
            List<Integer> jobs = new ArrayList<>();
            if (multiple != null && info != null) {
                for (int m : multiple) {
                    if (m < 0 || m >= info.getParamScanJobIndexes().length) {
                        throw new IllegalArgumentException("scan index " + m + " is outside simulation '" + id.getSimulationName() + "'");
                    }
                    jobs.add(info.getParamScanJobIndexes()[m]);
                }
            } else {
                jobs.add(id.getDefaultJobIndex());
            }
            List<String> names = null;
            List<List<String>> values = null;
            if (info != null) {
                names = Arrays.asList(info.getParamScanConstantNames());
                values = new ArrayList<>();
                for (int job : jobs) {
                    String[][] all = info.getParamScanConstantValues();
                    String[] row = all != null && job >= 0 && job < all.length ? all[job] : null;
                    values.add(row == null ? null : Arrays.asList(row));
                }
            }
            simulations.add(new TableSimulation(id.getVCSimulationIdentifier().getSimulationKey().toString(), jobs,
                    id.getSimulationName(), names, values));
        }
        boolean hdf5 = specs.getFormat() == ExportFormat.HDF5;
        CsvLayout layout = hdf5 ? null
                : s.getCSVRoiLayout() == ASCIISpecs.CsvRoiLayout.time_sim_var ? CsvLayout.TIME_SIM_VAR : CsvLayout.VAR_TIME_VAL;
        return new TableExportRequest(simulations, variables, begin, end, null,
                particles ? TableDataType.PARTICLES : TableDataType.VARIABLES,
                particles ? null : geometryOf(specs.getGeometrySpecs(), true),
                s.getSwitchRowsColumns(), layout, specs.getContextName(), labels);
    }

    // =========================================================================================================
    // parts

    private static VariableSpecs variables(List<String> names) {
        return new VariableSpecs(names.toArray(new String[0]), ExportEnums.VariableMode.VARIABLE_MULTI);
    }

    private static TimeSpecs times(int begin, int end, double[] times) {
        return new TimeSpecs(begin, end, times, ExportEnums.TimeMode.TIME_RANGE);
    }

    /** The geometry of the families that read none (UCD, VTK, PLY, N5, particle tables): full, axis z, slice 0. */
    static GeometrySpecs unreadGeometry() {
        return new GeometrySpecs(null, AXIS_Z, 0, ExportEnums.GeometryMode.GEOMETRY_FULL);
    }

    static GeometrySpecs geometry(ExportGeometry g, CartesianMesh mesh) {
        if (g instanceof ExportSelections s) {
            return new GeometrySpecs(ExportSelectionMapper.toSpatialSelections(s.selections(), mesh), AXIS_Z, 0,
                    ExportEnums.GeometryMode.GEOMETRY_SELECTIONS);
        }
        if (g instanceof ExportSlice s) {
            return new GeometrySpecs(null, s.axis(), s.sliceIndex(), ExportEnums.GeometryMode.GEOMETRY_SLICE);
        }
        if (g instanceof ExportFull f) {
            return new GeometrySpecs(null, f.axis() == null ? AXIS_Z : f.axis(), 0, ExportEnums.GeometryMode.GEOMETRY_FULL);
        }
        throw new IllegalArgumentException("geometry kind '" + (g == null ? null : g.kind()) + "' is not supported");
    }

    private static ExportGeometry geometryOf(GeometrySpecs g, boolean fullHasAxis) {
        return switch (g.getMode()) {
            case GEOMETRY_SELECTIONS -> new ExportSelections(ExportSelectionMapper.fromSpatialSelections(g.getSelections()));
            case GEOMETRY_SLICE -> new ExportSlice(g.getAxis(), g.getSliceNumber());
            case GEOMETRY_FULL -> new ExportFull(fullHasAxis ? Integer.valueOf(g.getAxis()) : null);
        };
    }

    private static String simulationName(ExportLabels labels) {
        return labels == null || labels.simulationName() == null ? "" : labels.simulationName();
    }

    private static HumanReadableExportData labels(ExportLabels l, String savedName, Map<Integer, String> subVolumes) {
        if (l == null) {
            return null;
        }
        return new HumanReadableExportData(l.simulationName(), l.applicationName(), l.bioModelName(),
                l.scanParameterValues() == null ? null : new ArrayList<>(l.scanParameterValues()),
                savedName, l.applicationType(), l.nonSpatial(), subVolumes);
    }

    private static ExportLabels labels(HumanReadableExportData h) {
        if (h == null) {
            return null;
        }
        return new ExportLabels(h.biomodelName, h.applicationName, h.simulationName, h.applicationType,
                h.differentParameterValues == null ? null : new ArrayList<>(h.differentParameterValues), h.nonSpatial);
    }

    private static DisplayPreferences[] displays(List<ExportDisplay> displays) {
        DisplayPreferences[] out = new DisplayPreferences[displays.size()];
        for (int i = 0; i < out.length; i++) {
            ExportDisplay d = displays.get(i);
            Range range = d.scaleMin() == null || d.scaleMax() == null ? null : new Range(d.scaleMin(), d.scaleMax());
            out[i] = new DisplayPreferences(d.colorMode(), range, d.specialColors() == null ? null : ints(d.specialColors()),
                    d.auto(), d.allTimes());
        }
        return out;
    }

    private static List<ExportDisplay> displaysOf(DisplayPreferences[] prefs) {
        List<ExportDisplay> out = new ArrayList<>(prefs.length);
        for (DisplayPreferences p : prefs) {
            Range r = p.getScaleSettings();
            List<Integer> colors = null;
            if (p.getSpecialColors() != null) {
                colors = new ArrayList<>();
                for (int c : p.getSpecialColors()) colors.add(c);
            }
            out.add(new ExportDisplay(p.getColorMode(), r == null ? null : r.getMin(), r == null ? null : r.getMax(), colors,
                    p.isAuto(), p.isAlltimes()));
        }
        return out;
    }

    private static ExportRendering rendering(ImageSpecs s) {
        return new ExportRendering(displaysOf(s.getDisplayPreferences()), mirroring(s.getMirroringType()), s.getVolVarMembrOutlineThickness(),
                s.getImageScaling(), s.getMembraneScaling(), meshMode(s.getMeshMode()), s.getOverlayMode(), particleMode(s.getParticleMode()));
    }

    private static ExportRendering rendering(MovieSpecs s) {
        return new ExportRendering(displaysOf(s.getDisplayPreferences()), mirroring(s.getMirroringType()), s.getVolVarMembrOutlineThickness(),
                s.getImageScaling(), s.getMembraneScaling(), meshMode(s.getMeshMode()), s.getOverlayMode(), particleMode(s.getParticleMode()));
    }

    static ExportEnums.MirroringMethod mirroring(ExportMirroring m) {
        return switch (m) {
            case NONE -> ExportEnums.MirroringMethod.NO_MIRRORING;
            case LEFT -> ExportEnums.MirroringMethod.MIRROR_LEFT;
            case TOP -> ExportEnums.MirroringMethod.MIRROR_TOP;
            case RIGHT -> ExportEnums.MirroringMethod.MIRROR_RIGHT;
            case BOTTOM -> ExportEnums.MirroringMethod.MIRROR_BOTTOM;
            case UNKNOWN -> throw new IllegalArgumentException("unknown mirroring");
        };
    }

    static ExportMirroring mirroring(ExportEnums.MirroringMethod m) {
        return switch (m) {
            case NO_MIRRORING -> ExportMirroring.NONE;
            case MIRROR_LEFT -> ExportMirroring.LEFT;
            case MIRROR_TOP -> ExportMirroring.TOP;
            case MIRROR_RIGHT -> ExportMirroring.RIGHT;
            case MIRROR_BOTTOM -> ExportMirroring.BOTTOM;
        };
    }

    /** {@code ImagePaneModel.NORMAL_MODE} (0) and {@code MESH_MODE} (1). */
    static int meshMode(ExportMeshMode m) {
        return switch (m) {
            case NORMAL -> 0;
            case MESH -> 1;
            case UNKNOWN -> throw new IllegalArgumentException("unknown mesh mode");
        };
    }

    static ExportMeshMode meshMode(int m) {
        return switch (m) {
            case 0 -> ExportMeshMode.NORMAL;
            case 1 -> ExportMeshMode.MESH;
            default -> throw new IllegalArgumentException("mesh mode " + m + " is not offered by v2");
        };
    }

    /** {@code FormatSpecificSpecs.PARTICLE_NONE} (0) and {@code PARTICLE_SELECT} (2). */
    static int particleMode(ExportParticleMode m) {
        return switch (m) {
            case NONE -> FormatSpecificSpecs.PARTICLE_NONE;
            case SELECTED -> FormatSpecificSpecs.PARTICLE_SELECT;
            case UNKNOWN -> throw new IllegalArgumentException("unknown particle mode");
        };
    }

    static ExportParticleMode particleMode(int m) {
        if (m == FormatSpecificSpecs.PARTICLE_NONE) return ExportParticleMode.NONE;
        if (m == FormatSpecificSpecs.PARTICLE_SELECT) return ExportParticleMode.SELECTED;
        throw new IllegalArgumentException("particle mode " + m + " is not offered by v2");
    }

    static ExportEnums.RasterFormats rasterFormat(NrrdLayout l) {
        return switch (l) {
            case SINGLE -> ExportEnums.RasterFormats.NRRD_SINGLE;
            case BY_TIME -> ExportEnums.RasterFormats.NRRD_BY_TIME;
            case BY_VARIABLE -> ExportEnums.RasterFormats.NRRD_BY_VARIABLE;
            case UNKNOWN -> throw new IllegalArgumentException("unknown NRRD layout");
        };
    }

    static NrrdLayout nrrdLayout(ExportEnums.RasterFormats f) {
        return switch (f) {
            case NRRD_SINGLE -> NrrdLayout.SINGLE;
            case NRRD_BY_TIME -> NrrdLayout.BY_TIME;
            case NRRD_BY_VARIABLE -> NrrdLayout.BY_VARIABLE;
        };
    }

    static N5Specs.CompressionLevel compression(N5Compression c) {
        return switch (c) {
            case RAW -> N5Specs.CompressionLevel.RAW;
            case BZIP -> N5Specs.CompressionLevel.BZIP;
            case GZIP -> N5Specs.CompressionLevel.GZIP;
            case UNKNOWN -> throw new IllegalArgumentException("unknown N5 compression");
        };
    }

    static N5Compression compression(N5Specs.CompressionLevel c) {
        return switch (c) {
            case RAW -> N5Compression.RAW;
            case BZIP -> N5Compression.BZIP;
            case GZIP -> N5Compression.GZIP;
        };
    }

    private static int[] ints(List<Integer> values) {
        int[] out = new int[values.size()];
        for (int i = 0; i < out.length; i++) out[i] = values.get(i);
        return out;
    }
}
