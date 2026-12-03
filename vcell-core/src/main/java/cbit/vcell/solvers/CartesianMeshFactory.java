package cbit.vcell.solvers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;

/**
 * Takes a finite volume {@link CartesianMesh} apart into plain values and builds one back from them, for the
 * {@code /api/v2} mesh mapper (docs/api-v2-field-values-mesh-design.md section 2.5): the server reads the parts to
 * write the mesh's structure and element tables, and the desktop rebuilds from them the same mesh the RPC call
 * {@code getMesh} returns. Its fields are protected and its region info package-private, hence a factory here.
 *
 * <p>What a rebuilt mesh holds is what {@link CartesianMesh#readFromFiles} reads from a version 1.2 {@code .mesh},
 * its {@code .meshmetrics} and {@code .subdomains}: size, origin, extent, the volume and membrane regions, the
 * region of every volume and membrane element, the membrane elements, and the subdomain names. Contour elements and
 * meshes without regions (versions before 1.2) are not represented.
 */
public final class CartesianMeshFactory {

    /** A volume region: its id, the handle of its compartment subdomain, its volume, and that subdomain's name. */
    public record VolumeRegion(int id, int subvolumeHandle, double volume, String subdomain) {
    }

    /** A membrane region: its id, the volume regions inside and outside it, and its area. */
    public record MembraneRegion(int id, int insideVolumeRegion, int outsideVolumeRegion, double area) {
    }

    private CartesianMeshFactory() {
    }

    // ------------------------------------------------------------------ taking a mesh apart

    /**
     * True when this factory represents {@code mesh}: a finite volume mesh (not Chombo, not moving boundary) with
     * regions and without contour elements.
     */
    public static boolean isRepresentable(CartesianMesh mesh) {
        inflated(mesh);
        return mesh.getClass() == CartesianMesh.class && mesh.meshRegionInfo != null
                && (mesh.contourElements == null || mesh.contourElements.length == 0);
    }

    /**
     * The mesh with its fields readable. A mesh read back from Java serialization holds only its compressed bytes
     * until a getter inflates it; one that has its fields (read from files, or already inflated) is never inflated
     * again. CartesianMesh.writeObject keeps the compressed bytes beside the fields, so inflating
     * unconditionally would replace the fields of a mesh that the data service shares between requests while RPC
     * may be writing it; the getters inflate only when a field is null, and so does this.
     */
    private static void inflated(CartesianMesh mesh) {
        mesh.getISize();
    }

    /** The volume regions, in the mesh's order. */
    public static List<VolumeRegion> volumeRegions(CartesianMesh mesh) {
        MeshRegionInfo info = regionInfo(mesh);
        List<VolumeRegion> list = new ArrayList<>();
        for (MeshRegionInfo.VolumeRegionMapSubvolume r : info.getVolumeRegionMapSubvolume()) {
            list.add(new VolumeRegion(r.volumeRegionID, r.subvolumeID, r.volumeRegionVolume, r.subdomain));
        }
        return List.copyOf(list);
    }

    /** The membrane regions, in the mesh's order. */
    public static List<MembraneRegion> membraneRegions(CartesianMesh mesh) {
        MeshRegionInfo info = regionInfo(mesh);
        List<MembraneRegion> list = new ArrayList<>();
        for (MeshRegionInfo.MembraneRegionMapVolumeRegion r : info.getMembraneRegionMapVolumeRegion()) {
            list.add(new MembraneRegion(r.membraneRegionID, r.volumeRegionInsideID, r.volumeRegionOutsideID,
                    r.membraneRegionSurface));
        }
        return List.copyOf(list);
    }

    /** The volume region of every volume element, in element index order. */
    public static int[] volumeElementRegions(CartesianMesh mesh) {
        regionInfo(mesh);
        int[] regions = new int[mesh.getNumVolumeElements()];
        for (int i = 0; i < regions.length; i++) {
            regions[i] = mesh.getVolumeRegionIndex(i);
        }
        return regions;
    }

    /** The membrane region of every membrane element, in element index order. */
    public static int[] membraneElementRegions(CartesianMesh mesh) {
        regionInfo(mesh);
        MembraneElement[] elements = membraneElements(mesh);
        int[] regions = new int[elements == null ? 0 : elements.length];
        for (int i = 0; i < regions.length; i++) {
            regions[i] = mesh.getMembraneRegionIndex(i);
        }
        return regions;
    }

    /**
     * The membrane elements, element {@code i} at index {@code i}; null when the mesh has none. Read from the field:
     * {@link CartesianMesh#getMembraneElements} (and {@code getContourElements}) inflate again whenever their field is
     * null, and on a mesh that keeps its compressed bytes beside its fields, as RPC leaves the data service's cached
     * one, that replaces the fields other threads are reading.
     */
    public static MembraneElement[] membraneElements(CartesianMesh mesh) {
        inflated(mesh);
        return mesh.membraneElements;
    }

    /** The subdomain names and handles read from the {@code .subdomains} file; null when there was none. */
    public static SubdomainInfo subdomainInfo(CartesianMesh mesh) {
        inflated(mesh);
        return mesh.subdomainInfo;
    }

    private static MeshRegionInfo regionInfo(CartesianMesh mesh) {
        if (!isRepresentable(mesh)) {
            throw new IllegalArgumentException("not a finite volume mesh with regions and no contour elements: "
                    + mesh.getClass().getSimpleName());
        }
        return mesh.meshRegionInfo;
    }

    // ------------------------------------------------------------------ building a mesh

    /**
     * Builds the mesh that {@link CartesianMesh#readFromFiles} would read from the same content.
     *
     * @param size                   elements per axis
     * @param origin                 the origin
     * @param extent                 the extent
     * @param volumeRegions          the volume regions, in order
     * @param membraneRegions        the membrane regions, in order
     * @param volumeElementRegions   the volume region of every volume element (length x*y*z); each region id
     *                               must be in 0..65535
     * @param membraneElements       the membrane elements, element {@code i} at index {@code i}
     * @param membraneElementRegions the membrane region of every membrane element
     * @param subdomainInfo          the subdomain names, or null
     * @throws IllegalArgumentException if a length or an element index does not match, or a region id is out of
     *                                  range
     */
    public static CartesianMesh create(ISize size, Origin origin, Extent extent, List<VolumeRegion> volumeRegions,
                                       List<MembraneRegion> membraneRegions, int[] volumeElementRegions,
                                       MembraneElement[] membraneElements, int[] membraneElementRegions,
                                       SubdomainInfo subdomainInfo) {
        int volumeCount = size.getX() * size.getY() * size.getZ();
        if (volumeElementRegions.length != volumeCount) {
            throw new IllegalArgumentException(volumeElementRegions.length + " volume element regions for "
                    + volumeCount + " volume elements");
        }
        if (membraneElementRegions.length != membraneElements.length) {
            throw new IllegalArgumentException(membraneElementRegions.length + " membrane element regions for "
                    + membraneElements.length + " membrane elements");
        }
        for (int i = 0; i < membraneElements.length; i++) {
            if (membraneElements[i].getMembraneIndex() != i) {
                throw new IllegalArgumentException("membrane element " + i + " has index "
                        + membraneElements[i].getMembraneIndex());
            }
        }
        CartesianMesh mesh = new CartesianMesh();
        mesh.version = CartesianMesh.VERSION_1_2;
        mesh.setSize(size.getX(), size.getY(), size.getZ());
        mesh.setOrigin(origin);
        mesh.setExtent(extent);
        mesh.subdomainInfo = subdomainInfo;
        MeshRegionInfo info = new MeshRegionInfo();
        for (VolumeRegion r : volumeRegions) {
            info.mapVolumeRegionToSubvolume(r.id(), r.subvolumeHandle(), r.volume(), r.subdomain());
        }
        for (MembraneRegion r : membraneRegions) {
            info.mapMembraneRegionToVolumeRegion(r.id(), r.insideVolumeRegion(), r.outsideVolumeRegion(), r.area());
        }
        try {
            info.setCompressedVolumeElementMapVolumeRegion(deflate(encode(volumeElementRegions)), volumeCount);
        } catch (IOException e) {
            throw new IllegalStateException(e);   // in memory
        }
        info.mapMembraneElementsToMembraneRegions(membraneElementRegions.clone());
        mesh.meshRegionInfo = info;
        mesh.membraneElements = membraneElements.clone();
        return mesh;
    }

    // ------------------------------------------------------------------ comparing meshes

    /**
     * Everything {@link #create} rebuilds, as text, every number written so that it parses back to the same bits:
     * two meshes with equal descriptions answer every read the same way. {@link CartesianMesh#compareEqual} compares
     * only the membrane elements, size and origin; this is what the v2 equivalence checks compare
     * (docs/api-v2-field-values-mesh-design.md section 7.3).
     */
    public static String describe(CartesianMesh mesh) {
        StringBuilder b = new StringBuilder();
        b.append("size ").append(mesh.getISize()).append('\n');
        b.append("origin ").append(mesh.getOrigin().getX()).append(' ').append(mesh.getOrigin().getY()).append(' ')
                .append(mesh.getOrigin().getZ()).append('\n');
        b.append("extent ").append(mesh.getExtent().getX()).append(' ').append(mesh.getExtent().getY()).append(' ')
                .append(mesh.getExtent().getZ()).append('\n');
        for (VolumeRegion r : volumeRegions(mesh)) {
            b.append("volume region ").append(r).append('\n');
        }
        for (MembraneRegion r : membraneRegions(mesh)) {
            b.append("membrane region ").append(r).append('\n');
        }
        b.append("volume element regions ").append(java.util.Arrays.toString(volumeElementRegions(mesh))).append('\n');
        b.append("membrane element regions ").append(java.util.Arrays.toString(membraneElementRegions(mesh))).append('\n');
        MembraneElement[] elements = membraneElements(mesh);
        b.append(elements == null ? "membrane elements null" : "membrane elements " + elements.length).append('\n');
        for (int i = 0; elements != null && i < elements.length; i++) {
            MembraneElement e = elements[i];
            b.append(e.getMembraneIndex()).append(' ').append(e.getInsideVolumeIndex()).append(' ')
                    .append(e.getOutsideVolumeIndex()).append(' ')
                    .append(java.util.Arrays.toString(e.getMembraneNeighborIndexes())).append(' ')
                    .append(e.area).append(' ').append(e.normalX).append(' ').append(e.normalY).append(' ')
                    .append(e.normalZ).append(' ').append(e.centroidX).append(' ').append(e.centroidY).append(' ')
                    .append(e.centroidZ).append('\n');
        }
        SubdomainInfo s = subdomainInfo(mesh);
        if (s == null) {
            b.append("subdomains null\n");
        } else {
            for (SubdomainInfo.CompartmentSubdomainInfo c : s.getCompartmentSubdomainInfos()) {
                b.append("compartment ").append(c.getName()).append(' ').append(c.getHandle()).append('\n');
            }
            for (SubdomainInfo.MembraneSubdomainInfo m : s.getMembraneSubdomainInfos()) {
                b.append("membrane ").append(m.getName())
                        .append(' ').append(m.getInsideCompartmentSubdomainInfo().getName())
                        .append(' ').append(m.getInsideCompartmentSubdomainInfo().getHandle())
                        .append(' ').append(m.getOutsideCompartmentSubdomainInfo().getName())
                        .append(' ').append(m.getOutsideCompartmentSubdomainInfo().getHandle()).append('\n');
            }
        }
        b.append("contour elements ").append(mesh.contourElements == null ? "null" : mesh.contourElements.length);
        return b.toString();
    }

    /** One byte per element while every region id fits, otherwise two (low byte first), as {@link MeshRegionInfo} reads them. */
    private static byte[] encode(int[] regions) {
        int max = 0;
        for (int i = 0; i < regions.length; i++) {
            if (regions[i] < 0 || regions[i] > 0xFFFF) {
                throw new IllegalArgumentException("volume element " + i + " has region " + regions[i]);
            }
            max = Math.max(max, regions[i]);
        }
        if (max <= 0xFF) {
            byte[] bytes = new byte[regions.length];
            for (int i = 0; i < regions.length; i++) {
                bytes[i] = (byte) regions[i];
            }
            return bytes;
        }
        byte[] bytes = new byte[2 * regions.length];
        for (int i = 0; i < regions.length; i++) {
            bytes[2 * i] = (byte) (regions[i] & 0xFF);
            bytes[2 * i + 1] = (byte) ((regions[i] >> 8) & 0xFF);
        }
        return bytes;
    }

    private static byte[] deflate(byte[] bytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DeflaterOutputStream dos = new DeflaterOutputStream(bos)) {
            dos.write(bytes);
        }
        return bos.toByteArray();
    }
}
