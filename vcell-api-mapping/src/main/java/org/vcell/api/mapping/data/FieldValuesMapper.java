package org.vcell.api.mapping.data;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.util.document.User;

import cbit.vcell.math.MathException;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.PDEDataInfo;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.SubdomainInfo;

/**
 * Maps the values of one variable at one time between the wire ({@link FieldValues}) and the {@link SimDataBlock}
 * RPC {@code getSimDataBlock} (D15) answers (docs/api-v2-field-values-mesh-design.md §2.2, §2.4, §2.5).
 *
 * <p><b>Missing values.</b> The server marks a value missing (null on the wire, a cleared validity bit in Arrow)
 * where nothing is there (style §2.3 rule 1):
 * <ul>
 *   <li>outside the variable's domain (FM-5; {@link #outsideDomain}): finite volume stores 0.0 there for state
 *   variables and evaluates functions there anyway;</li>
 *   <li>where the Chombo solver stored its sentinel {@value #CHOMBO_SENTINEL} (FM-8; {@link #chomboSentinel}).</li>
 * </ul>
 * The desktop fills missing values back with what RPC returns there ({@link #fillFor}): 0.0 for finite volume, NaN
 * for Chombo (RPC turns the sentinel into NaN). So a state variable maps back bit-identical to RPC; a function
 * differs from RPC only outside its domain.
 */
public final class FieldValuesMapper {

    /** The value the Chombo solver stores where an element holds no value (DataSetControllerImpl.getSimDataBlock). */
    public static final double CHOMBO_SENTINEL = 1.23456789e300;

    private FieldValuesMapper() {
    }

    // ------------------------------------------------------------------ missing values (server)

    /**
     * FM-5: the elements of a variable's values that lie outside its domain. The values are indexed by the
     * variable's kind: volume elements, membrane elements, volume regions or membrane regions.
     *
     * <p>Nothing is outside when the variable has no domain, or when the mesh cannot tell (a moving boundary or
     * Chombo mesh, or results that do not name their subdomains).
     *
     * @param mesh   the dataset's mesh
     * @param kind   the variable's kind
     * @param domain the variable's domain, or null
     * @return one bit per value, set where the value is outside the domain
     * @throws IllegalArgumentException for a kind without per-element values (post-processing, contour,
     *                                  non-spatial, point, undetermined), or a domain the mesh does not have
     */
    public static BitSet outsideDomain(CartesianMesh mesh, VariableKind kind, String domain) {
        String[] names = elementDomains(mesh, kind);
        BitSet outside = new BitSet(names == null ? 0 : names.length);
        if (domain == null || names == null) {
            return outside;
        }
        boolean known = false;
        for (int i = 0; i < names.length; i++) {
            if (domain.equals(names[i])) {
                known = true;
            } else {
                outside.set(i);
            }
        }
        if (!known && !domainExists(mesh, kind, domain)) {
            throw new IllegalArgumentException("the mesh has no " + kind.value() + " domain named " + domain);
        }
        return outside;
    }

    /** FM-8: the values that are the Chombo solver's sentinel, read before RPC turns them into NaN. */
    public static BitSet chomboSentinel(double[] values) {
        BitSet missing = new BitSet(values.length);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == CHOMBO_SENTINEL) {
                missing.set(i);
            }
        }
        return missing;
    }

    /**
     * §2.4: the elements of one subdomain, in ascending element index, for a variable of this kind: a compartment's
     * volume elements or volume regions, or a membrane's membrane elements or membrane regions.
     *
     * @throws IllegalArgumentException if the mesh cannot tell, or {@code subdomain} is not a subdomain of the
     *                                  kind's sort (a membrane for a volume variable, or a name the mesh does not
     *                                  have)
     */
    public static int[] elementsOf(CartesianMesh mesh, VariableKind kind, String subdomain) {
        String[] names = elementDomains(mesh, kind);
        if (names == null) {
            throw new IllegalArgumentException("this mesh does not name its subdomains");
        }
        if (!domainExists(mesh, kind, subdomain)) {
            throw new IllegalArgumentException("the mesh has no " + kind.value() + " domain named " + subdomain);
        }
        return java.util.stream.IntStream.range(0, names.length).filter(i -> subdomain.equals(names[i])).toArray();
    }

    /** The values at {@code elements}, in that order. */
    public static double[] select(double[] values, int[] elements) {
        double[] out = new double[elements.length];
        for (int i = 0; i < elements.length; i++) {
            out[i] = values[elements[i]];
        }
        return out;
    }

    /** The bits at {@code elements}, renumbered from 0. */
    public static BitSet select(BitSet bits, int[] elements) {
        BitSet out = new BitSet(elements.length);
        for (int i = 0; i < elements.length; i++) {
            out.set(i, bits.get(elements[i]));
        }
        return out;
    }

    /**
     * The domain name of every value of a variable of this kind; null when the mesh cannot tell. A name is null
     * where the results name no subdomain for the element.
     */
    private static String[] elementDomains(CartesianMesh mesh, VariableKind kind) {
        switch (kind) {
            case VOLUME, MEMBRANE, VOLUME_REGION, MEMBRANE_REGION -> {
            }
            default -> throw new IllegalArgumentException("a " + kind.value() + " variable has no field values here");
        }
        if (MeshMapper.kindOf(mesh) != org.vcell.api.dto.data.MeshKind.CARTESIAN
                || !CartesianMeshFactory.isRepresentable(mesh) || CartesianMeshFactory.subdomainInfo(mesh) == null) {
            return null;
        }
        Names n = names(mesh);
        return switch (kind) {
            case VOLUME -> {
                int[] regions = CartesianMeshFactory.volumeElementRegions(mesh);
                String[] out = new String[regions.length];
                for (int i = 0; i < regions.length; i++) out[i] = n.volumeRegion.get(regions[i]);
                yield out;
            }
            case MEMBRANE -> {
                int[] regions = CartesianMeshFactory.membraneElementRegions(mesh);
                String[] out = new String[regions.length];
                for (int i = 0; i < regions.length; i++) out[i] = n.membraneRegion.get(regions[i]);
                yield out;
            }
            case VOLUME_REGION -> regionNames(CartesianMeshFactory.volumeRegions(mesh).stream()
                    .map(CartesianMeshFactory.VolumeRegion::id).toList(), n.volumeRegion);
            case MEMBRANE_REGION -> regionNames(CartesianMeshFactory.membraneRegions(mesh).stream()
                    .map(CartesianMeshFactory.MembraneRegion::id).toList(), n.membraneRegion);
            default -> throw new IllegalStateException();
        };
    }

    /** Region variables hold one value per region, in the mesh's region order. */
    private static String[] regionNames(List<Integer> ids, Map<Integer, String> byId) {
        String[] out = new String[ids.size()];
        for (int i = 0; i < out.length; i++) out[i] = byId.get(ids.get(i));
        return out;
    }

    private record Names(Map<Integer, String> volumeRegion, Map<Integer, String> membraneRegion) {
    }

    private static Names names(CartesianMesh mesh) {
        SubdomainInfo info = CartesianMeshFactory.subdomainInfo(mesh);
        Map<Integer, String> volume = new HashMap<>();
        Map<Integer, Integer> handle = new HashMap<>();
        for (CartesianMeshFactory.VolumeRegion r : CartesianMeshFactory.volumeRegions(mesh)) {
            volume.put(r.id(), r.subdomain());
            handle.put(r.id(), r.subvolumeHandle());
        }
        Map<Integer, String> membrane = new HashMap<>();
        for (CartesianMeshFactory.MembraneRegion r : CartesianMeshFactory.membraneRegions(mesh)) {
            String name = null;
            try {
                name = info.getMembraneSubdomainName(handle.get(r.insideVolumeRegion()), handle.get(r.outsideVolumeRegion()));
            } catch (MathException | NullPointerException e) {
                // no membrane named between these compartments
            }
            membrane.put(r.id(), name);
        }
        return new Names(volume, membrane);
    }

    /** True when the results name a compartment (volume kinds) or membrane (membrane kinds) {@code domain}. */
    private static boolean domainExists(CartesianMesh mesh, VariableKind kind, String domain) {
        SubdomainInfo info = CartesianMeshFactory.subdomainInfo(mesh);
        if (info == null || domain == null) {
            return false;
        }
        boolean volume = kind == VariableKind.VOLUME || kind == VariableKind.VOLUME_REGION;
        if (volume) {
            return Arrays.stream(info.getCompartmentSubdomainInfos()).anyMatch(c -> domain.equals(c.getName()));
        }
        return Arrays.stream(info.getMembraneSubdomainInfos()).anyMatch(m -> domain.equals(m.getName()));
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire: values with the missing ones marked.
     *
     * @param values  the values, one per element (of the subdomain, when one is named)
     * @param missing set where a value is missing; null for none
     * @throws IllegalArgumentException if {@code missing} has a bit beyond the values
     */
    public static FieldValues toDto(String variable, VariableKind kind, String domain, int timeIndex, double time,
                                    String meshId, String subdomain, String valuesVersion, double[] values,
                                    BitSet missing) {
        if (missing != null && missing.length() > values.length) {
            throw new IllegalArgumentException("a missing value beyond the " + values.length + " values");
        }
        List<Double> list = new ArrayList<>(values.length);
        for (int i = 0; i < values.length; i++) {
            list.add(missing != null && missing.get(i) ? null : values[i]);
        }
        return new FieldValues(variable, kind, domain, timeIndex, time, meshId, subdomain, valuesVersion,
                Collections.unmodifiableList(list));
    }

    /**
     * Domain to wire: a whole-mesh block, named and timed as RPC answered it.
     *
     * @param missing set where a value is missing ({@link #outsideDomain}, {@link #chomboSentinel}); null for none
     */
    public static FieldValues toDto(SimDataBlock block, VariableKind kind, String domain, int timeIndex,
                                    String meshId, String valuesVersion, BitSet missing) {
        PDEDataInfo info = block.getPDEDataInfo();
        return toDto(info.getVarName(), kind, domain, timeIndex, info.getSimTime(), meshId, null, valuesVersion,
                block.getData(), missing);
    }

    // ------------------------------------------------------------------ wire to domain

    /** FM-5 and FM-8: what RPC returns where v2 has a missing value: NaN for Chombo results, 0.0 otherwise. */
    public static double fillFor(ResultsFormat format) {
        return format == ResultsFormat.CHOMBO ? Double.NaN : 0.0;
    }

    /**
     * Wire to domain: the block RPC {@code getSimDataBlock} answers, missing values filled with {@code fill}.
     *
     * @param owner     the dataset's owner, as the desktop's identifier names it
     * @param simId     the dataset's id, as the desktop's identifier names it ({@code VCDataIdentifier.getID()})
     * @param timeStamp the block's modification time (the desktop caches by it)
     * @param fill      the value for a missing one ({@link #fillFor})
     * @throws IllegalArgumentException for a subdomain's values (a block is the whole mesh)
     */
    public static SimDataBlock toSimDataBlock(FieldValues values, User owner, String simId, long timeStamp, double fill) {
        if (values.subdomain() != null) {
            throw new IllegalArgumentException("a block holds the whole mesh, not subdomain " + values.subdomain());
        }
        double[] data = new double[values.values().size()];
        for (int i = 0; i < data.length; i++) {
            Double v = values.values().get(i);
            data[i] = v == null ? fill : v;
        }
        return new SimDataBlock(new PDEDataInfo(owner, simId, values.variable(), values.time(), timeStamp), data,
                DatasetVariableMapper.toVariableType(values.kind()));
    }

    /**
     * Domain to wire: the query for one variable at one time with the desktop's own functions (FM-10).
     *
     * @param context the desktop's output functions; null for none
     */
    public static FieldValuesQuery queryOf(String variable, int timeIndex, String subdomain, OutputContext context) {
        List<FunctionDefinition> functions = new ArrayList<>();
        if (context != null && context.getOutputFunctions() != null) {
            for (AnnotatedFunction f : context.getOutputFunctions()) {
                functions.add(new FunctionDefinition(f.getName(), f.getExpression().infix()));
            }
        }
        return new FieldValuesQuery(variable, timeIndex, subdomain, List.copyOf(functions));
    }
}
