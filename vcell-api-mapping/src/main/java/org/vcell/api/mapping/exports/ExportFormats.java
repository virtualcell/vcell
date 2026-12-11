package org.vcell.api.mapping.exports;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import cbit.vcell.export.server.ExportFormat;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.N5DatasetExportRequest;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.dto.exports.VolumeExportRequest;

/**
 * The twelve export paths of {@code POST /api/v2/data/exports/{format}} (exports design §4.1, EX-1): each path's
 * {@link ExportFormat} and its request family.
 */
public final class ExportFormats {

    /** The five request families (§4.1), with the body class of each. */
    public enum Family {
        TABLE(TableExportRequest.class),
        IMAGE(ImageExportRequest.class),
        ANIMATION(AnimationExportRequest.class),
        VOLUME(VolumeExportRequest.class),
        N5(N5DatasetExportRequest.class);

        private final Class<?> requestClass;

        Family(Class<?> requestClass) {
            this.requestClass = requestClass;
        }

        /** The request body's class. */
        public Class<?> requestClass() {
            return requestClass;
        }
    }

    private static final Map<String, ExportFormat> BY_PATH = new LinkedHashMap<>();
    private static final Map<ExportFormat, String> PATH = new EnumMap<>(ExportFormat.class);
    private static final Map<ExportFormat, Family> FAMILY = new EnumMap<>(ExportFormat.class);

    static {
        put("csv", ExportFormat.CSV, Family.TABLE);
        put("hdf5", ExportFormat.HDF5, Family.TABLE);
        put("gif", ExportFormat.GIF, Family.IMAGE);
        put("jpeg", ExportFormat.FORMAT_JPEG, Family.IMAGE);
        put("animated-gif", ExportFormat.ANIMATED_GIF, Family.ANIMATION);
        put("quicktime", ExportFormat.QUICKTIME, Family.ANIMATION);
        put("nrrd", ExportFormat.NRRD, Family.VOLUME);
        put("ucd", ExportFormat.UCD, Family.VOLUME);
        put("vtk-image", ExportFormat.VTK_IMAGE, Family.VOLUME);
        put("vtk-unstructured", ExportFormat.VTK_UNSTRUCT, Family.VOLUME);
        put("ply", ExportFormat.PLY, Family.VOLUME);
        put("n5", ExportFormat.N5, Family.N5);
    }

    private static void put(String path, ExportFormat format, Family family) {
        BY_PATH.put(path, format);
        PATH.put(format, path);
        FAMILY.put(format, family);
    }

    private ExportFormats() {
    }

    /** The paths, in the order of §4.1. */
    public static List<String> paths() {
        return Collections.unmodifiableList(new ArrayList<>(BY_PATH.keySet()));
    }

    /** The format of a path segment, or null for a path that is not an export format. */
    public static ExportFormat fromPath(String path) {
        return BY_PATH.get(path);
    }

    /** The path segment of a format, or null for a format v2 does not offer. */
    public static String path(ExportFormat format) {
        return PATH.get(format);
    }

    /** The request family of a format, or null for a format v2 does not offer. */
    public static Family family(ExportFormat format) {
        return FAMILY.get(format);
    }
}
