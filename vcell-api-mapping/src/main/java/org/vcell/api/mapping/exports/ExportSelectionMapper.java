package org.vcell.api.mapping.exports;

import java.util.ArrayList;
import java.util.List;

import cbit.vcell.geometry.ControlPointCurve;
import cbit.vcell.geometry.Curve;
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
import org.vcell.api.dto.exports.ExportPoint;
import org.vcell.api.dto.exports.ExportSelection;
import org.vcell.api.dto.exports.MembraneCurveSelection;
import org.vcell.api.dto.exports.MembranePointSelection;
import org.vcell.api.dto.exports.SelectionVariableKind;
import org.vcell.api.dto.exports.VolumeCurveSelection;
import org.vcell.api.dto.exports.VolumePointSelection;
import org.vcell.util.Coordinate;

/**
 * {@link ExportSelection} to and from the RPC's {@link SpatialSelection} (exports design §4.2, "Selections").
 * <p>
 * A selection names only what the exporters read: the sampled curve's points (or the point), the variable kind, the
 * name printed in the header, and for a membrane the membrane curve of the viewed slice with the index each segment
 * samples, the selected segments and the picked point or the drawn curve's two ends. Rebuilt against the dataset's mesh,
 * it samples the same indexes as the desktop's selection.
 * <p>
 * The desktop draws volume selections as a {@code SinglePoint} or a {@code PolyLine} (its {@code
 * projectCurveOntoSlice}); any other sampled curve rebuilds as a {@code PolyLine} through the same points, which
 * samples the same. A membrane-curve selection's source rebuilds as a {@link CurveSelectionCurve} through its two ends,
 * as the desktop draws it: the exporter reads of it only its name and its first point.
 */
public final class ExportSelectionMapper {

    /** A selection this mapper cannot express: answered {@code 400 unsupported-selection}, or the desktop's RPC fallback. */
    public static final class UnsupportedSelectionException extends IllegalArgumentException {
        public UnsupportedSelectionException(String message) {
            super(message);
        }
    }

    private ExportSelectionMapper() {
    }

    // ---- to the RPC form (export pod)

    /** The RPC selections, rebuilt against {@code mesh}. */
    public static SpatialSelection[] toSpatialSelections(List<ExportSelection> selections, CartesianMesh mesh) {
        SpatialSelection[] out = new SpatialSelection[selections.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = toSpatialSelection(selections.get(i), mesh);
        }
        return out;
    }

    /** One RPC selection, rebuilt against {@code mesh}. */
    public static SpatialSelection toSpatialSelection(ExportSelection selection, CartesianMesh mesh) {
        if (selection instanceof VolumePointSelection p) {
            SinglePoint point = new SinglePoint(coordinate(p.point()));
            point.setDescription(p.name());
            return new SpatialSelectionVolume(new CurveSelectionInfo(point), volumeType(p.variableKind()), mesh);
        }
        if (selection instanceof VolumeCurveSelection c) {
            PolyLine line = new PolyLine(coordinates(c.points()));
            line.setDescription(c.name());
            return new SpatialSelectionVolume(new CurveSelectionInfo(line), volumeType(c.variableKind()), mesh);
        }
        if (selection instanceof MembranePointSelection m) {
            SampledCurve membrane = membraneCurve(m.membraneCurve(), m.membraneCurveClosed());
            SinglePoint source = new SinglePoint(coordinate(m.point()));
            source.setDescription(m.name());
            CurveSelectionInfo csi = new CurveSelectionInfo(membrane, CurveSelectionInfo.CurveSelectionType.SEGMENT.intValue, m.segment());
            return SpatialSelectionMembrane.withSampledDataIndexes(csi, membraneType(m.variableKind()), mesh,
                    ints(m.membraneIndexes()), source);
        }
        if (selection instanceof MembraneCurveSelection m) {
            SampledCurve membrane = membraneCurve(m.membraneCurve(), m.membraneCurveClosed());
            CurveSelectionCurve source = new CurveSelectionCurve(membraneCurve(m.membraneCurve(), m.membraneCurveClosed()));
            source.appendControlPoint(coordinate(m.start()));
            source.appendControlPoint(coordinate(m.end()));
            source.setDescription(m.name());
            CurveSelectionInfo csi = new CurveSelectionInfo(membrane, m.beginSegment(), m.endSegment(), m.directionNegative());
            return SpatialSelectionMembrane.withSampledDataIndexes(csi, membraneType(m.variableKind()), mesh,
                    ints(m.membraneIndexes()), source);
        }
        throw new UnsupportedSelectionException("selection kind '" + (selection == null ? null : selection.kind()) + "' is not supported");
    }

    // ---- from the RPC form (desktop)

    /** The v2 selections of the desktop's RPC selections. */
    public static List<ExportSelection> fromSpatialSelections(SpatialSelection[] selections) {
        List<ExportSelection> out = new ArrayList<>(selections.length);
        for (SpatialSelection s : selections) {
            out.add(fromSpatialSelection(s));
        }
        return out;
    }

    /** One v2 selection; {@link UnsupportedSelectionException} for a kind v2 does not carry (contours, …). */
    public static ExportSelection fromSpatialSelection(SpatialSelection selection) {
        if (selection instanceof SpatialSelectionVolume v) {
            Curve curve = v.getCurveSelectionInfo().getCurve();
            SelectionVariableKind kind = kind(v.getVariableType());
            if (curve instanceof SinglePoint p) {
                return new VolumePointSelection(p.getDescription(), point(p.getControlPoint(0)), kind);
            }
            if (curve instanceof SampledCurve c && !(curve instanceof CurveSelectionCurve)) {
                return new VolumeCurveSelection(c.getDescription(), points(c), kind);
            }
            throw new UnsupportedSelectionException("volume selection of a " + className(curve) + " is not supported");
        }
        if (selection instanceof SpatialSelectionMembrane m) {
            CurveSelectionInfo csi = m.getCurveSelectionInfo();
            if (!(csi.getCurve() instanceof SampledCurve membrane) || csi.getType() != CurveSelectionInfo.CurveSelectionType.SEGMENT.intValue) {
                throw new UnsupportedSelectionException("membrane selection of a " + className(csi.getCurve()) + " is not supported");
            }
            SampledCurve source = m.getSelectionSource();
            if (source == null) {
                throw new UnsupportedSelectionException("membrane selection without a source is not supported");
            }
            SelectionVariableKind kind = kind(m.getVariableType());
            List<Integer> indexes = list(m.getSampledDataIndexes());
            if (source instanceof SinglePoint p) {
                return new MembranePointSelection(MembranePointSelection.KIND, p.getDescription(), point(p.getControlPoint(0)),
                        points(membrane), membrane.isClosed(), indexes, csi.getSegment(), kind);
            }
            int begin = csi.getSegment();
            int end = csi.getSegmentExtended() == -1 ? begin : csi.getSegmentExtended();
            if (source.getControlPointCount() < 2) {
                throw new UnsupportedSelectionException("membrane selection whose drawn curve has fewer than two points is not supported");
            }
            return new MembraneCurveSelection(MembraneCurveSelection.KIND, source.getDescription(), point(source.getControlPoint(0)),
                    point(source.getControlPoint(source.getControlPointCount() - 1)), points(membrane), membrane.isClosed(), indexes, begin, end, csi.getDirectionNegative(), kind);
        }
        throw new UnsupportedSelectionException("selection " + className(selection) + " is not supported");
    }

    // ---- variable kinds

    /** The v2 kind of a variable type, or {@link SelectionVariableKind#UNKNOWN}. */
    public static SelectionVariableKind kind(VariableType type) {
        if (VariableType.VOLUME.equals(type)) return SelectionVariableKind.VOLUME;
        if (VariableType.VOLUME_REGION.equals(type)) return SelectionVariableKind.VOLUME_REGION;
        if (VariableType.POSTPROCESSING.equals(type)) return SelectionVariableKind.POST_PROCESSING;
        if (VariableType.MEMBRANE.equals(type)) return SelectionVariableKind.MEMBRANE;
        if (VariableType.MEMBRANE_REGION.equals(type)) return SelectionVariableKind.MEMBRANE_REGION;
        return SelectionVariableKind.UNKNOWN;
    }

    static VariableType volumeType(SelectionVariableKind kind) {
        return switch (kind == null ? SelectionVariableKind.UNKNOWN : kind) {
            case VOLUME -> VariableType.VOLUME;
            case VOLUME_REGION -> VariableType.VOLUME_REGION;
            case POST_PROCESSING -> VariableType.POSTPROCESSING;
            default -> throw new UnsupportedSelectionException("a volume selection's variableKind must be volume, volume-region or post-processing");
        };
    }

    static VariableType membraneType(SelectionVariableKind kind) {
        return switch (kind == null ? SelectionVariableKind.UNKNOWN : kind) {
            case MEMBRANE -> VariableType.MEMBRANE;
            case MEMBRANE_REGION -> VariableType.MEMBRANE_REGION;
            default -> throw new UnsupportedSelectionException("a membrane selection's variableKind must be membrane or membrane-region");
        };
    }

    // ---- helpers

    private static SampledCurve membraneCurve(List<ExportPoint> points, boolean closed) {
        SampledCurve curve = new SampledCurve(coordinates(points));
        curve.setClosed(closed);
        return curve;
    }

    private static Coordinate coordinate(ExportPoint p) {
        return new Coordinate(p.x(), p.y(), p.z());
    }

    private static Coordinate[] coordinates(List<ExportPoint> points) {
        Coordinate[] out = new Coordinate[points.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = coordinate(points.get(i));
        }
        return out;
    }

    private static ExportPoint point(Coordinate c) {
        return new ExportPoint(c.getX(), c.getY(), c.getZ());
    }

    private static List<ExportPoint> points(ControlPointCurve curve) {
        List<ExportPoint> out = new ArrayList<>(curve.getControlPointCount());
        for (int i = 0; i < curve.getControlPointCount(); i++) {
            out.add(point(curve.getControlPoint(i)));
        }
        return out;
    }

    private static int[] ints(List<Integer> values) {
        int[] out = new int[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private static List<Integer> list(int[] values) {
        List<Integer> out = new ArrayList<>(values == null ? 0 : values.length);
        if (values != null) {
            for (int v : values) out.add(v);
        }
        return out;
    }

    private static String className(Object o) {
        return o == null ? "null" : o.getClass().getSimpleName();
    }
}
