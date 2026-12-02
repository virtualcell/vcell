package cbit.vcell.simdata;

import cbit.vcell.math.VariableType;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.MembraneElement;
import org.vcell.util.CompressionUtils;
import org.vcell.util.Coordinate;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.vis.io.VtuFileContainer;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPOutputStream;

/**
 * The payload and server-time harness of docs/api-v2-field-values-mesh-design.md §1.4 (§7.1 step 1): what the legacy
 * data service costs for the mesh (D5), one field (D15), particles (D13) and the VTU mesh (D21), against the encodings
 * the design proposes, measured in process on {@link DataServerImpl} as the data service calls it.
 * <ul>
 *   <li><b>RPC bytes</b>: the reply as RPC serializes it ({@link CompressionUtils#toCompressedSerialized}). RPC
 *   compresses the reply once more on the JMS hop, so the wire is close to this.</li>
 *   <li><b>raw</b>: little-endian float64, which is also the size of an Arrow IPC stream's data (plus under 1 KB of
 *   schema); <b>gzip</b> (level 6, the JDK default), the byte-shuffled gzip, and the JSON text the design's JSON form
 *   would send (non-finite values as strings).</li>
 *   <li><b>cold</b>: a fresh controller with the data service's cache settings. For D15 the dataset's times and mesh
 *   are read first, so cold is the block read (the operating system's page cache may already hold the file); for D5 it
 *   is the first call, reading the {@code .log} and the mesh files. <b>warm</b>: the same call again. Both read a
 *   fresh local copy through the operating system's page cache, never NFS or Isilon: storage latency is not measured
 *   here but end to end in step 9 (§7.4).</li>
 *   <li><b>RPC encode/decode</b>: {@code toCompressedSerialized} on the server and {@code fromCompressedSerialized} on
 *   the client, the RPC path's added latency per reply; <b>v2 encode</b>: little-endian bytes and gzip, the v2 path's.
 *   Network time is the bytes over the link, not measured here (§7.4 measures it end to end).</li>
 * </ul>
 * Used by {@code FieldPayloadMeasurementTest} (repository fixtures) and the dev-gated
 * {@code DevFieldDataMeasurementTest} (real datasets).
 */
public final class FieldPayloadHarness {

	private FieldPayloadHarness() {}

	/** The data service's cache settings ({@code SimDataServer}: 20 minutes, {@code vcell.simdataCacheSize} 10,000,000). */
	public static DataServerImpl newServer(Path primary, Path secondary) throws IOException {
		Cachetable cache = new Cachetable(20 * Cachetable.minute, 10_000_000L);
		return new DataServerImpl(new DataSetControllerImpl(cache, primary.toFile(), secondary.toFile()), null);
	}

	public record MeshRow(String mesh, int dimension, String size, int volumeElements, int membraneElements,
						  int volumeRegions, int membraneRegions, long rpcBytes, double coldMs, double warmMs,
						  long regionRaw, long regionGzip, long membraneIntRaw, long membraneIntGzip,
						  long membraneMetricsRaw, long membraneMetricsGzip, double rpcEncodeMs, double rpcDecodeMs) {}

	public record FieldRow(String variable, String type, int values, int nan, long raw, long gzip, long shuffleGzip,
						   long json, long jsonGzip, long rpcBytes, double coldMs, double warmMs,
						   double rpcEncodeMs, double rpcDecodeMs, double v2EncodeMs) {}

	public record ParticleRow(double time, int species, int particles, long rpcBytes, long rawXyz, long rawXyzGzip) {}

	public record VtuRow(int domains, long vtuBytes, long rpcBytes, double ms) {}

	/**
	 * D5 as the first call on a fresh controller (cold: it reads the {@code .log} and parses the mesh files), then again
	 * (warm), and the sizes of the design's element tables with all their columns (§2.2, §2.3).
	 */
	public static MeshRow mesh(Path primary, Path secondary, User owner, VCDataIdentifier id) throws Exception {
		DataServerImpl s = newServer(primary, secondary);
		long t0 = System.nanoTime();
		CartesianMesh mesh = s.getMesh(owner, id);
		double cold = ms(System.nanoTime() - t0);
		t0 = System.nanoTime();
		s.getMesh(owner, id);
		double warm = ms(System.nanoTime() - t0);
		t0 = System.nanoTime();
		byte[] rpc = CompressionUtils.toCompressedSerialized(mesh);
		double enc = ms(System.nanoTime() - t0);
		t0 = System.nanoTime();
		CompressionUtils.fromCompressedSerialized(rpc);
		double dec = ms(System.nanoTime() - t0);

		int nv = mesh.getNumVolumeElements();
		long regionRaw = -1, regionGzip = -1, memIntRaw = -1, memIntGzip = -1, metricsRaw = -1, metricsGzip = -1;
		try {
			ByteBuffer vol = le(4L * nv);
			for (int i = 0; i < nv; i++) vol.putInt(mesh.getVolumeRegionIndex(i));
			regionRaw = vol.capacity();
			regionGzip = gzip(vol.array());
		} catch (RuntimeException e) { /* Chombo and MovingBoundary meshes have no region map */ }
		MembraneElement[] me = mesh.getMembraneElements();
		int nm = me == null ? 0 : me.length;
		try {
			ByteBuffer ints = le(4L * 7 * nm);
			ByteBuffer metrics = le(8L * 7 * nm);
			for (int i = 0; i < nm; i++) {
				ints.putInt(me[i].getInsideVolumeIndex()).putInt(me[i].getOutsideVolumeIndex()).putInt(mesh.getMembraneRegionIndex(i));
				int[] nb = me[i].getMembraneNeighborIndexes();
				for (int k = 0; k < 4; k++) ints.putInt(nb == null || k >= nb.length ? -1 : nb[k]);
				metrics.putDouble(me[i].getArea());
				metrics.putDouble(me[i].getNormal() == null ? Double.NaN : me[i].getNormal().getX());
				metrics.putDouble(me[i].getNormal() == null ? Double.NaN : me[i].getNormal().getY());
				metrics.putDouble(me[i].getNormal() == null ? Double.NaN : me[i].getNormal().getZ());
				Coordinate c = me[i].getCentroid();
				metrics.putDouble(c == null ? Double.NaN : c.getX()).putDouble(c == null ? Double.NaN : c.getY()).putDouble(c == null ? Double.NaN : c.getZ());
			}
			memIntRaw = ints.capacity();
			memIntGzip = gzip(ints.array());
			metricsRaw = metrics.capacity();
			metricsGzip = gzip(metrics.array());
		} catch (RuntimeException e) { /* as above */ }
		int vr = -1, mr = -1;
		try { vr = mesh.getNumVolumeRegions(); mr = mesh.getNumMembraneRegions(); } catch (RuntimeException e) { /* as above */ }
		return new MeshRow(mesh.getClass().getSimpleName(), mesh.getGeometryDimension(),
				mesh.getSizeX() + "x" + mesh.getSizeY() + "x" + mesh.getSizeZ(), nv, mesh.getNumMembraneElements(), vr, mr,
				rpc.length, cold, warm, regionRaw, regionGzip, memIntRaw, memIntGzip, metricsRaw, metricsGzip, enc, dec);
	}

	/** D15 for one variable at one time on a fresh controller (times and mesh already read), cold then warm. */
	public static FieldRow field(Path primary, Path secondary, User owner, VCDataIdentifier id, String variable, double time) throws Exception {
		OutputContext empty = new OutputContext(new AnnotatedFunction[0]);
		DataServerImpl s = newServer(primary, secondary);
		s.getDataSetTimes(owner, id);
		s.getMesh(owner, id);
		long t0 = System.nanoTime();
		SimDataBlock block = s.getSimDataBlock(empty, owner, id, variable, time);
		double cold = ms(System.nanoTime() - t0);
		t0 = System.nanoTime();
		s.getSimDataBlock(empty, owner, id, variable, time);
		double warm = ms(System.nanoTime() - t0);
		t0 = System.nanoTime();
		byte[] rpc = CompressionUtils.toCompressedSerialized(block);
		double enc = ms(System.nanoTime() - t0);
		t0 = System.nanoTime();
		CompressionUtils.fromCompressedSerialized(rpc);
		double dec = ms(System.nanoTime() - t0);
		double[] v = block.getData();
		t0 = System.nanoTime();
		byte[] raw = float64(v);
		long gz = gzip(raw);
		double v2 = ms(System.nanoTime() - t0);
		int nan = 0;
		for (double x : v) if (Double.isNaN(x)) nan++;
		byte[] json = json(v).getBytes(StandardCharsets.UTF_8);
		VariableType type = block.getVariableType();
		return new FieldRow(variable, type == null ? "null" : type.getTypeName(), v.length, nan, raw.length, gz,
				gzip(shuffle(raw)), json.length, gzip(json), rpc.length, cold, warm, enc, dec, v2);
	}

	/** D13 at one time: RPC bytes against x, y, z float64 per molecule. */
	public static ParticleRow particles(Path primary, Path secondary, User owner, VCDataIdentifier id, double time) throws Exception {
		DataServerImpl s = newServer(primary, secondary);
		ParticleDataBlock p = s.getParticleDataBlock(owner, id, time);
		int n = 0;
		for (String sp : p.getSpecies()) n += p.getCoordinates(sp).size();
		ByteBuffer xyz = le(24L * n);
		for (String sp : p.getSpecies()) for (Coordinate c : p.getCoordinates(sp)) xyz.putDouble(c.getX()).putDouble(c.getY()).putDouble(c.getZ());
		return new ParticleRow(time, p.getSpecies().size(), n, CompressionUtils.toCompressedSerialized(p).length, xyz.capacity(), gzip(xyz.array()));
	}

	/** D21 at time index 0 (writes into storage, §1.5: call it only on a copy). */
	public static VtuRow vtu(Path primary, Path secondary, User owner, VCDataIdentifier id) throws Exception {
		DataServerImpl s = newServer(primary, secondary);
		long t0 = System.nanoTime();
		VtuFileContainer c = s.getEmptyVtuMeshFiles(owner, id, 0);
		double t = ms(System.nanoTime() - t0);
		long raw = 0;
		for (VtuFileContainer.VtuMesh m : c.getVtuMeshes()) raw += m.vtuMeshContents.length;
		return new VtuRow(c.getVtuMeshes().size(), raw, CompressionUtils.toCompressedSerialized(c).length, t);
	}

	/**
	 * Header counts of a finite-volume {@code .mesh} file, read without building the mesh (for the dev counts).
	 * {@code contourElements} is -1 when the file was not read to its end; {@code bytesRead} is what was read.
	 */
	public record MeshHeader(int sizeX, int sizeY, int sizeZ, int volumeRegions, int membraneRegions,
							 int volumeElements, int membraneElements, int contourElements, long bytesRead) {
		public MeshHeader(int sizeX, int sizeY, int sizeZ, int volumeRegions, int membraneRegions,
						  int volumeElements, int membraneElements, int contourElements) {
			this(sizeX, sizeY, sizeZ, volumeRegions, membraneRegions, volumeElements, membraneElements, contourElements, 0);
		}
		public int dimension() { return sizeZ > 1 ? 3 : sizeY > 1 ? 2 : 1; }
	}

	/** {@link #readMeshHeader(Path, boolean)} read to the end of the file, contour elements included. */
	public static MeshHeader readMeshHeader(Path meshFile) throws IOException {
		return readMeshHeader(meshFile, true);
	}

	/**
	 * Reads the counts from a {@code .mesh} text file: {@code Size}, the region tables' counts, the volume element count
	 * of {@code VolumeElementsMapVolumeRegion}, and the {@code MembraneElements} count, never parsing it into a mesh. A
	 * section that is absent counts 0.
	 * <p>
	 * {@code ContourElements}, when a file has them, come after every membrane element line, so counting them means
	 * reading the whole file. The section's presence is not announced earlier: the version line is {@code 1.2} for files
	 * with and without it (the reader accepts the section in any version, {@code CartesianMesh.read}, and no Java writer
	 * emits it). So with {@code toEnd} false the read stops at the {@code MembraneElements} count, which is a few KB to a
	 * few hundred KB into the file, and {@code contourElements} is -1 (not counted).
	 */
	public static MeshHeader readMeshHeader(Path meshFile, boolean toEnd) throws IOException {
		int sx = 0, sy = 0, sz = 0, vr = 0, mr = 0, ve = 0, me = 0, ce = toEnd ? 0 : -1;
		long bytes = 0;
		String pending = null;   // the section whose count is on the next non-blank line
		try (BufferedReader r = Files.newBufferedReader(meshFile, StandardCharsets.ISO_8859_1)) {
			for (String line = r.readLine(); line != null; line = r.readLine()) {
				bytes += line.length() + 1;
				String s = line.strip();
				if (s.isEmpty() || s.startsWith("//")) continue;
				if (pending != null) {
					int n = Integer.parseInt(s.split("\\s+")[0]);
					switch (pending) {
						case "VolumeRegionsMapSubvolume" -> vr = n;
						case "MembraneRegionsMapVolumeRegion" -> mr = n;
						case "VolumeElementsMapVolumeRegion" -> ve = n;
						case "MembraneElements" -> me = n;
						case "ContourElements" -> ce = n;
						default -> { }
					}
					boolean stop = !toEnd && pending.equals("MembraneElements");
					pending = null;
					if (stop) break;
					continue;
				}
				String[] t = s.split("\\s+");
				if (t[0].equals("Size") && t.length >= 4) {
					sx = Integer.parseInt(t[1]); sy = Integer.parseInt(t[2]); sz = Integer.parseInt(t[3]);
				} else if (t.length >= 2 && t[t.length - 1].equals("{") && SECTIONS.contains(t[0])) {
					pending = t[0];
				}
			}
		}
		if (ce >= 0) bytes = Files.size(meshFile);   // read to the end
		return new MeshHeader(sx, sy, sz, vr, mr, ve, me, ce, bytes);
	}

	private static final List<String> SECTIONS = List.of("VolumeRegionsMapSubvolume", "MembraneRegionsMapVolumeRegion",
			"VolumeElementsMapVolumeRegion", "MembraneElements", "ContourElements");

	// ---------- printing

	public static void printMeshHeader(PrintStream out) {
		out.println("| dataset | mesh | size | vol / mem elements | regions vol / mem | D5 RPC B | cold / warm ms (local copy, page cache) | RPC enc / dec ms | region int32 raw / gzip | membrane int32 raw / gzip | membrane float64 raw / gzip |");
		out.println("|---|---|---|---|---|---|---|---|---|---|---|");
	}

	public static void print(PrintStream out, String dataset, MeshRow m) {
		out.println(String.format(Locale.ROOT, "| %s | %s %dD | %s | %,d / %,d | %d / %d | %,d | %.1f / %.2f | %.1f / %.1f | %s | %s | %s |",
				dataset, m.mesh(), m.dimension(), m.size(), m.volumeElements(), m.membraneElements(), m.volumeRegions(), m.membraneRegions(),
				m.rpcBytes(), m.coldMs(), m.warmMs(), m.rpcEncodeMs(), m.rpcDecodeMs(),
				pair(m.regionRaw(), m.regionGzip()), pair(m.membraneIntRaw(), m.membraneIntGzip()), pair(m.membraneMetricsRaw(), m.membraneMetricsGzip())));
	}

	public static void printFieldHeader(PrintStream out) {
		out.println("| dataset | variable | type | values | NaN | raw | gzip | shuffle+gzip | JSON | JSON gzip | D15 RPC | cold / warm ms (local copy, page cache) | RPC enc / dec ms | v2 enc (LE+gzip) ms |");
		out.println("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|");
	}

	public static void print(PrintStream out, String dataset, FieldRow f) {
		out.println(String.format(Locale.ROOT, "| %s | %s | %s | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %.1f / %.2f | %.1f / %.1f | %.1f |",
				dataset, f.variable(), f.type(), f.values(), f.nan(), f.raw(), f.gzip(), f.shuffleGzip(), f.json(), f.jsonGzip(),
				f.rpcBytes(), f.coldMs(), f.warmMs(), f.rpcEncodeMs(), f.rpcDecodeMs(), f.v2EncodeMs()));
	}

	public static void print(PrintStream out, String dataset, ParticleRow p) {
		out.println(String.format(Locale.ROOT, "D13 %s @ %s: %d species, %,d particles | RPC %,d B | xyz float64 %,d B, gzip %,d B",
				dataset, p.time(), p.species(), p.particles(), p.rpcBytes(), p.rawXyz(), p.rawXyzGzip()));
	}

	public static void print(PrintStream out, String dataset, VtuRow v) {
		out.println(String.format(Locale.ROOT, "D21 %s (time index 0): %d domains, %,d B of VTU, RPC %,d B, %.0f ms (first call builds and writes it)",
				dataset, v.domains(), v.vtuBytes(), v.rpcBytes(), v.ms()));
	}

	private static String pair(long raw, long gz) {
		return raw < 0 ? "—" : String.format(Locale.ROOT, "%,d / %,d", raw, gz);
	}

	// ---------- encodings

	public static byte[] float64(double[] v) {
		ByteBuffer b = le(8L * v.length);
		for (double x : v) b.putDouble(x);
		return b.array();
	}

	/** The JSON form of a field's values: numbers, non-finite values as strings (style guide §2.3). */
	public static String json(double[] v) {
		StringBuilder b = new StringBuilder(v.length * 8 + 2).append('[');
		for (int i = 0; i < v.length; i++) {
			if (i > 0) b.append(',');
			double x = v[i];
			if (Double.isFinite(x)) b.append(x); else b.append('"').append(x).append('"');
		}
		return b.append(']').toString();
	}

	/** Groups the k-th byte of every double together (the HDF5/Blosc shuffle filter). */
	public static byte[] shuffle(byte[] in) {
		int n = in.length / 8;
		byte[] out = new byte[in.length];
		for (int i = 0; i < n; i++) for (int k = 0; k < 8; k++) out[k * n + i] = in[i * 8 + k];
		return out;
	}

	public static long gzip(byte[] in) throws IOException {
		ByteArrayOutputStream bo = new ByteArrayOutputStream();
		try (GZIPOutputStream g = new GZIPOutputStream(bo)) { g.write(in); }
		return bo.size();
	}

	private static ByteBuffer le(long bytes) {
		return ByteBuffer.allocate(Math.toIntExact(bytes)).order(ByteOrder.LITTLE_ENDIAN);
	}

	static double ms(long nanos) { return nanos / 1e6; }

	/** Variables to measure from D1: the first stored volume, membrane and region variable, and the first function. */
	public static List<DataIdentifier> sample(DataIdentifier[] ids) {
		List<DataIdentifier> picked = new ArrayList<>();
		pick(picked, ids, d -> !d.isFunction() && VariableType.VOLUME.equals(d.getVariableType()));
		pick(picked, ids, d -> !d.isFunction() && VariableType.MEMBRANE.equals(d.getVariableType()));
		pick(picked, ids, d -> !d.isFunction() && VariableType.POSTPROCESSING.equals(d.getVariableType()));
		pick(picked, ids, d -> d.isFunction() && VariableType.VOLUME.equals(d.getVariableType()));
		pick(picked, ids, d -> d.isFunction() && VariableType.MEMBRANE.equals(d.getVariableType()));
		return picked;
	}

	private static void pick(List<DataIdentifier> picked, DataIdentifier[] ids, java.util.function.Predicate<DataIdentifier> p) {
		for (DataIdentifier d : ids) if (p.test(d)) { picked.add(d); return; }
	}
}
