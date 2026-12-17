package org.vcell.api.mapping.exports;

import java.util.BitSet;
import java.util.Map;
import java.util.function.Supplier;

import cbit.image.DisplayPreferences;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.FormatSpecificSpecs;
import cbit.vcell.export.server.ImageSpecs;
import cbit.vcell.export.server.MovieSpecs;
import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.mapping.data.DatasetVariableMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.MeshMapper;

/**
 * The display masks of image and animation exports, computed by the server (exports design §4.2, "Display masks:
 * computed by the server", lead architect 2026-12-09). RPC's {@code DisplayPreferences.domainValid} is built by the
 * desktop ({@code PDEExportDataPanel.startExport}, from {@code DataInfoProvider.isDefined}); a v2 request carries none,
 * so the export pod computes the same mask per variable and puts it in that variable's {@code DisplayPreferences}
 * ({@link #apply}). {@code IMGExporter} then runs unchanged.
 *
 * <p>Per variable, from the dataset's mesh and the variable's {@code DataIdentifier} as the dataset lists it with the
 * request's functions ({@code DataServerImpl.getDataIdentifiers(outputContext, …)}):
 * <ul>
 *   <li>a Chombo mesh: no fixed mask; the renderer masks each frame by the variable's own undefined values (NaN or the
 *       sentinel) at that time ({@link DisplayPreferences#setMaskEachFrameByOwnValues});</li>
 *   <li>no domain, or a post-processing variable: every bit of {@code mesh.getDataLength(type)} set;</li>
 *   <li>a finite volume mesh whose results name their subdomains ({@code .subdomains}): set unless
 *       {@link FieldValuesMapper#outsideDomain} sets it (FM-5); a domain the mesh does not name gives an empty mask,
 *       as the desktop's lookups never match it;</li>
 *   <li>otherwise (results without {@code .subdomains}; a moving boundary mesh) the desktop's own rule, element by
 *       element, with the geometry's sub-volume names by handle read from the simulation's stored geometry
 *       ({@code geometryNames}), where the desktop reads the open document's: a volume element is set where its
 *       sub-volume has no name or the domain's; a membrane element where the mesh names its membrane the domain (which
 *       throws without {@code .subdomains}, so the mask is empty, as the desktop's is); a lookup that throws clears the
 *       element.</li>
 * </ul>
 */
public final class ExportDisplayMasks {

    private ExportDisplayMasks() {
    }

    /** The geometry's sub-volume names by handle; null when they cannot be read. */
    @FunctionalInterface
    public interface GeometryNames {
        Map<Integer, String> read() throws Exception;
    }

    /**
     * Puts each variable's mask into the display preferences of an image or animation export (its {@code ImageSpecs}
     * or {@code MovieSpecs}); does nothing for any other format.
     *
     * @param specs         the export, as {@link ExportRequestMapper#toExportSpecs} built it
     * @param mesh          the dataset's mesh
     * @param identifiers   the dataset's variables and the request's functions, as {@code getDataIdentifiers} lists
     *                      them with the request's {@code OutputContext}
     * @param geometryNames read only when the mesh cannot name the elements' compartments itself
     * @throws IllegalArgumentException for a variable the dataset does not list (the desktop refuses the export too)
     */
    public static void apply(ExportSpecs specs, CartesianMesh mesh, DataIdentifier[] identifiers, GeometryNames geometryNames)
            throws Exception {
        DisplayPreferences[] displays = displaysOf(specs.getFormatSpecificSpecs());
        if (displays == null) {
            return;
        }
        String[] variables = specs.getVariableSpecs().getVariableNames();
        if (displays.length != variables.length) {
            throw new IllegalArgumentException("one display per variable: " + displays.length + " displays, "
                    + variables.length + " variables");
        }
        Once names = new Once(geometryNames);
        for (int i = 0; i < displays.length; i++) {
            DataIdentifier id = identifierOf(identifiers, variables[i]);
            if (id == null) {
                throw new IllegalArgumentException("No DataIdentifer found for variable name '" + variables[i] + "'");
            }
            DisplayPreferences masked;
            if (mesh.isChomboMesh()) {
                masked = new DisplayPreferences(displays[i], null);
                masked.setMaskEachFrameByOwnValues(true);
            } else {
                masked = new DisplayPreferences(displays[i], mask(mesh, id.getVariableType(),
                        id.getDomain() == null ? null : id.getDomain().getName(), names));
            }
            displays[i] = masked;
        }
    }

    /**
     * One variable's mask on a mesh that is not Chombo's.
     *
     * @param mesh          the dataset's mesh
     * @param type          the variable's type
     * @param domain        the variable's domain name, or null
     * @param geometryNames the geometry's sub-volume names by handle, asked for only when the mesh cannot tell (a
     *                      handle without a name is absent)
     * @return the mask, {@code mesh.getDataLength(type)} bits
     */
    public static BitSet mask(CartesianMesh mesh, VariableType type, String domain, Supplier<Map<Integer, String>> geometryNames) {
        if (mesh.isChomboMesh()) {
            throw new IllegalArgumentException("a Chombo mesh is masked per frame by the renderer");
        }
        int length = mesh.getDataLength(type);
        BitSet mask = new BitSet(length);
        if (domain == null || type.equals(VariableType.POSTPROCESSING)) {
            mask.set(0, length);
            return mask;
        }
        boolean volume = type.equals(VariableType.VOLUME) || type.equals(VariableType.VOLUME_REGION);
        boolean membrane = type.equals(VariableType.MEMBRANE) || type.equals(VariableType.MEMBRANE_REGION);
        if (!volume && !membrane) {
            return mask;   // the desktop's rule sets nothing for any other type (the renderer draws none of them)
        }
        if (namesItsSubdomains(mesh)) {
            BitSet outside;
            try {
                outside = FieldValuesMapper.outsideDomain(mesh, DatasetVariableMapper.kindOf(type), domain);
            } catch (IllegalArgumentException e) {
                return mask;   // a domain the mesh does not name: the desktop's lookups never match it
            }
            mask.set(0, length);
            mask.andNot(outside);
            return mask;
        }
        // the desktop's rule, element by element (DataInfoProvider.isDefined)
        Map<Integer, String> names = volume ? geometryNames.get() : null;
        for (int j = 0; j < length; j++) {
            try {
                if (volume) {
                    String name = names.get(mesh.getSubVolumeFromVolumeIndex(j));
                    if (name == null || name.equals(domain)) {
                        mask.set(j);
                    }
                } else if (domain.equals(mesh.getMembraneSubdomainNamefromMemIndex(j))) {
                    mask.set(j);
                }
            } catch (Exception e) {
                // cleared, as the desktop's isDefined answers false when a lookup throws
            }
        }
        return mask;
    }

    /** True for a finite volume mesh whose results name their compartments and membranes ({@code .subdomains}). */
    static boolean namesItsSubdomains(CartesianMesh mesh) {
        return MeshMapper.kindOf(mesh) == MeshKind.CARTESIAN && CartesianMeshFactory.isRepresentable(mesh)
                && CartesianMeshFactory.subdomainInfo(mesh) != null;
    }

    /** The identifier of that name; the last one listed, as the desktop's loop takes it. */
    static DataIdentifier identifierOf(DataIdentifier[] identifiers, String name) {
        DataIdentifier found = null;
        for (DataIdentifier id : identifiers) {
            if (id.getName().equals(name)) {
                found = id;
            }
        }
        return found;
    }

    private static DisplayPreferences[] displaysOf(FormatSpecificSpecs specs) {
        if (specs instanceof ImageSpecs i) {
            return i.getDisplayPreferences();
        }
        if (specs instanceof MovieSpecs m) {
            return m.getDisplayPreferences();
        }
        return null;
    }

    /** Reads the geometry's names at most once, and only when asked. */
    private static final class Once implements Supplier<Map<Integer, String>> {
        private final GeometryNames source;
        private Map<Integer, String> names;

        Once(GeometryNames source) {
            this.source = source;
        }

        @Override
        public Map<Integer, String> get() {
            if (names == null) {
                try {
                    names = source == null ? null : source.read();
                } catch (Exception e) {
                    // the cause (a database error, say) is logged by the caller with the exception; the job's problem
                    // text, which its user reads, does not carry it
                    throw new IllegalStateException("The geometry's sub-volume names could not be read.", e);
                }
                if (names == null) {
                    throw new IllegalStateException("The geometry's sub-volume names could not be read.");
                }
            }
            return names;
        }
    }
}
