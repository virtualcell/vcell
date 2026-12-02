package cbit.vcell.simdata;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.MembraneElement;
import org.vcell.util.Coordinate;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Records what the legacy data service answers today for the mesh and field values (RPC D5, D13, D15, D21, D22, D23;
 * docs/api-v2-field-values-mesh-design.md §1.1, §7.1), as plain text: the baseline the v2 mesh, field-values and
 * particles resources are compared with (§7.3). It extends {@link DataServerAnswers} (the dataset-metadata recordings)
 * with the same conventions: {@link DataServerImpl} over a {@link DataSetControllerImpl} with the data service's cache
 * settings, a fresh cache per section, failures as class and message with the temporary root replaced by
 * {@code <root>}.
 * <p>
 * Arrays are not written out. Each is recorded as its length, NaN and infinity counts, first and last value
 * ({@link Double#toString}, which parses back to the same bits), and the SHA-256 of its little-endian bytes, so a
 * single changed bit changes the recording. The VTU calls (D21, D22) are recorded more loosely, because finite volume's
 * VTU is written by Python VTK: D21 as each domain's point and cell counts, D22 as the SHA-256 of the <em>sorted</em>
 * values (independent of VTK's cell order). Every file a call adds to simulation storage is listed after it: today's
 * VTU path writes into the owner's directory (§1.5).
 */
public final class FieldAnswers {

	/** Where a fixture's files are installed. */
	public enum Storage { PRIMARY, SECONDARY }

	/**
	 * A dataset on disk: {@code files} holds {@code SimID_<key>_…} (other names are not copied); {@code fieldData} when the
	 * dataset is field data (an {@link ExternalDataIdentifier}), installed in {@code storage}.
	 */
	public record Fixture(String name, Path files, String key, int jobCount, boolean fieldData, Storage storage) {
		@Override public String toString() { return name; }
	}

	static final String CLIENT_FUNCTION = DataServerAnswers.CLIENT_FUNCTION;
	static final String PRIMARY_DIR_PROPERTY = cbit.vcell.resource.PropertyLoader.primarySimDataDirInternalProperty;
	static final String PYTHON_VTK_PROPERTY = cbit.vcell.resource.PropertyLoader.vtkPythonDir;
	static final Path PYTHON_VTK_DIR = Paths.get("../pythonVtk");

	private static void restore(String property, String value) {
		if (value == null) System.clearProperty(property); else System.setProperty(property, value);
	}

	private FieldAnswers() {}

	/**
	 * The fixtures of §7.1: the six of §1.4, the field data, a spatial parameter scan, a 3D finite-volume run with two
	 * membranes, more than 10⁵ volume elements and post-processing variables, and datasets on secondary storage.
	 */
	public static List<Fixture> fixtures() throws URISyntaxException {
		Path client = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");
		Path fields = resourceDir("/cbit/vcell/simdata/fields/scan_1002/SimID_1002_0_.log").getParent();
		Path fv597 = resourceDir("/simdata/n5/ezequiel23/SimID_597714292_0_.log");
		Path chombo = resourceDir("/org/vcell/vis/chombo/SimID_104116603_0_.log");
		return List.of(
				new Fixture("fv_597714292", fv597, "597714292", 1, false, Storage.PRIMARY),
				new Fixture("fv_1771409053", resourceDir("/simdata/temp/SimID_1771409053_0_.log"), "1771409053", 1, false, Storage.PRIMARY),
				new Fixture("fv_membrane_956955326", resourceDir("/simdata/MembraneFrap3D/SimID_956955326_0_.log"), "956955326", 1, false, Storage.PRIMARY),
				new Fixture("fv_particles_1000", client.resolve("fv"), "1000", 1, false, Storage.PRIMARY),
				new Fixture("chombo_104116603", chombo, "104116603", 1, false, Storage.PRIMARY),
				new Fixture("mb_1737498523", client.resolve("mb"), "1737498523", 1, false, Storage.PRIMARY),
				new Fixture("fv_scan_1002", fields.resolve("scan_1002"), "1002", 2, false, Storage.PRIMARY),
				new Fixture("fv3d_postprocessing_1003", fields.resolve("fv3d_1003"), "1003", 1, false, Storage.PRIMARY),
				new Fixture("fielddata_1004", fields.resolve("fielddata_1004"), "1004", 1, true, Storage.PRIMARY),
				new Fixture("fv_597714292_secondary", fv597, "597714292", 1, false, Storage.SECONDARY),
				new Fixture("chombo_104116603_secondary", chombo, "104116603", 1, false, Storage.SECONDARY));
	}

	private static Path resourceDir(String fileInIt) throws URISyntaxException {
		java.net.URL url = FieldAnswers.class.getResource(fileInIt);
		if (url == null) throw new IllegalStateException("fixture resource missing: " + fileInIt);
		return Paths.get(url.toURI()).getParent();
	}

	/** Copies the fixture under {@code root/<primary|secondary>/<owner>/}; both user directories exist. */
	public static void install(Fixture fixture, Path root) throws IOException {
		Path primary = Files.createDirectories(root.resolve("primary").resolve(DataServerAnswers.OWNER.getName()));
		Path secondary = Files.createDirectories(root.resolve("secondary").resolve(DataServerAnswers.OWNER.getName()));
		Path userDir = fixture.storage() == Storage.PRIMARY ? primary : secondary;
		if (!Files.isDirectory(fixture.files())) throw new IOException("fixture directory missing: " + fixture.files().toAbsolutePath());
		String prefix = "SimID_" + fixture.key() + "_";
		try (Stream<Path> files = Files.list(fixture.files())) {
			for (Path p : (Iterable<Path>) files::iterator) {
				String n = p.getFileName().toString();
				// the generated fixtures keep only the files the data service reads (no .fvinput, .vcg, .simtask.xml)
				if (Files.isRegularFile(p) && n.startsWith(prefix)) Files.copy(p, userDir.resolve(n));
			}
		}
	}

	static VCDataIdentifier identifier(Fixture fixture, int jobIndex) {
		KeyValue key = new KeyValue(fixture.key());
		if (fixture.fieldData()) return new ExternalDataIdentifier(key, DataServerAnswers.OWNER, "fixtureFieldData");
		return new VCSimulationDataIdentifier(new VCSimulationIdentifier(key, DataServerAnswers.OWNER), jobIndex);
	}

	static DataServerImpl newServer(Path root) throws IOException {
		Cachetable cache = new Cachetable(20 * Cachetable.minute, 10_000_000L);
		return new DataServerImpl(new DataSetControllerImpl(cache, root.resolve("primary").toFile(), root.resolve("secondary").toFile()), null);
	}

	/** What the data service answers for the mesh and fields of one job of an installed fixture. */
	public static String record(Fixture fixture, int jobIndex, Path root) throws Exception {
		VCDataIdentifier id = identifier(fixture, jobIndex);
		var owner = DataServerAnswers.OWNER;
		Recorder r = new Recorder(root);
		OutputContext empty = new OutputContext(new AnnotatedFunction[0]);

		r.heading("D5 getMesh, fresh cache");
		DataServerImpl meshServer = newServer(root);
		r.call("D5 getMesh", () -> mesh(meshServer.getMesh(owner, id)));

		r.heading("D15 getSimDataBlock, empty OutputContext, fresh cache");
		DataServerImpl server = newServer(root);
		double[] times = r.call("D2 getDataSetTimes", () -> server.getDataSetTimes(owner, id), t -> t.length + " times");
		DataIdentifier[] ids = r.call("D1 getDataIdentifiers", () -> server.getDataIdentifiers(empty, owner, id), d -> d.length + " identifiers");
		DataSetMetadata metadata = r.call("D19 getDataSetMetadata (post-processing names)", () -> server.getDataSetMetadata(owner, id),
				m -> m.getVarNames().length + " names: " + String.join(", ", m.getVarNames()));
		Set<String> names = new LinkedHashSet<>();
		if (ids != null) for (DataIdentifier d : ids) names.add(d.getName());
		Set<String> postProcessing = new LinkedHashSet<>();
		if (metadata != null) for (String n : metadata.getVarNames()) if (!"t".equals(n) && !names.contains(n)) postProcessing.add(n);
		if (times != null && times.length > 0) {
			for (double time : sampleTimes(times)) {
				for (String name : names) {
					r.call("D15 " + name + " @ " + time, () -> block(server.getSimDataBlock(empty, owner, id, name, time)));
				}
				for (String name : postProcessing) {
					r.call("D15 " + name + " (post-processing) @ " + time, () -> block(server.getSimDataBlock(empty, owner, id, name, time)));
				}
			}
			if (!names.isEmpty()) {
				String first = names.iterator().next();
				double last = times[times.length - 1];
				double notSaved = Math.nextUp(last);
				r.call("D15 " + first + " @ " + notSaved + " (one ulp after the last saved time)",
						() -> block(server.getSimDataBlock(empty, owner, id, first, notSaved)));
			}
		}

		r.heading("D15 getSimDataBlock, OutputContext with one desktop function, fresh cache");
		DataIdentifier volumeVariable = ids == null ? null : Arrays.stream(ids)
				.filter(d -> !d.isFunction() && d.getVariableType() != null && d.getVariableType().equals(VariableType.VOLUME))
				.findFirst().orElse(null);
		if (volumeVariable == null || times == null || times.length == 0) {
			r.line("(skipped: no stored volume variable)");
		} else {
			AnnotatedFunction fn = new AnnotatedFunction(CLIENT_FUNCTION, new Expression("2 * " + volumeVariable.getName() + " + t"),
					volumeVariable.getDomain(), null, VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION);
			OutputContext withFunction = new OutputContext(new AnnotatedFunction[] { fn });
			DataServerImpl fnServer = newServer(root);
			double last = times[times.length - 1];
			r.line("function " + CLIENT_FUNCTION + " = " + fn.getExpression().infix() + " on " + (fn.getDomain() == null ? "null" : fn.getDomain().getName()));
			r.call("D15 " + CLIENT_FUNCTION + " @ " + last, () -> block(fnServer.getSimDataBlock(withFunction, owner, id, CLIENT_FUNCTION, last)));
		}

		r.heading("D13 getParticleDataBlock, fresh cache");
		DataServerImpl particleServer = newServer(root);
		r.call("D14 getParticleDataExists", () -> String.valueOf(particleServer.getParticleDataExists(owner, id)));
		if (times != null && times.length > 0) {
			for (double time : new double[] { times[0], times[times.length - 1] }) {
				r.call("D13 @ " + time, () -> particles(particleServer.getParticleDataBlock(owner, id, time)));
			}
		}

		// The VTU paths resolve the storage root from a property, as the data service sets it (DSI:3947, 4048), not from
		// the controller's own directories; finite volume's VTU is written by the pythonVtk Poetry environment
		// (BUILDING.md step 1; CI installs it for the Fast tests). Both restored afterwards.
		r.heading("D23, D21, D22 (VTU), fresh cache, " + PRIMARY_DIR_PROPERTY + " = <root>/primary, " + PYTHON_VTK_PROPERTY + " = pythonVtk");
		String previous = System.getProperty(PRIMARY_DIR_PROPERTY);
		String previousPython = System.getProperty(PYTHON_VTK_PROPERTY);
		System.setProperty(PRIMARY_DIR_PROPERTY, root.resolve("primary").toString());
		System.setProperty(PYTHON_VTK_PROPERTY, PYTHON_VTK_DIR.toAbsolutePath().normalize().toString());
		try {
			DataServerImpl vtuServer = newServer(root);
			VtuVarInfo[] infos = r.call("D23 getVtuVarInfos", () -> vtuServer.getVtuVarInfos(owner, empty, id), FieldAnswers::vtuVarInfos);
			r.callWritingStorage("D21 getEmptyVtuMeshFiles (time index 0)", () -> vtuMeshes(vtuServer.getEmptyVtuMeshFiles(owner, id, 0)));
			if (infos != null && times != null && times.length > 0) {
				double last = times[times.length - 1];
				// per domain: the first non-mesh variable (often a function or a post-processing variable), and the first
				// stored variable (no function expression: a state or post-processing variable) when that is a different one
				Set<String> firstDone = new TreeSet<>();
				Set<String> stateDone = new TreeSet<>();
				for (VtuVarInfo info : infos) {
					if (info.bMeshVariable) continue;
					String domain = String.valueOf(info.domainName);
					boolean first = firstDone.add(domain);
					boolean state = info.functionExpression == null && stateDone.add(domain);
					if (!first && !state) continue;
					r.callWritingStorage("D22 getVtuMeshData " + info.name + " (" + info.domainName + ")"
									+ (info.functionExpression == null ? " stored" : " function") + " @ " + last,
							() -> sortedValues(vtuServer.getVtuMeshData(owner, empty, id, info, last)));
				}
			}
		} finally {
			restore(PRIMARY_DIR_PROPERTY, previous);
			restore(PYTHON_VTK_PROPERTY, previousPython);
		}
		return r.text();
	}

	/** The first, middle and last saved times, without repeats. */
	static double[] sampleTimes(double[] times) {
		return Arrays.stream(new double[] { times[0], times[times.length / 2], times[times.length - 1] }).distinct().toArray();
	}

	static String mesh(CartesianMesh mesh) {
		if (mesh == null) return "null";
		StringBuilder b = new StringBuilder();
		b.append("class ").append(mesh.getClass().getSimpleName()).append('\n');
		b.append(Recorder.safe("dimension", () -> String.valueOf(mesh.getGeometryDimension()))).append('\n');
		b.append(Recorder.safe("size", () -> mesh.getSizeX() + " " + mesh.getSizeY() + " " + mesh.getSizeZ())).append('\n');
		b.append(Recorder.safe("origin", () -> mesh.getOrigin().getX() + " " + mesh.getOrigin().getY() + " " + mesh.getOrigin().getZ())).append('\n');
		b.append(Recorder.safe("extent", () -> mesh.getExtent().getX() + " " + mesh.getExtent().getY() + " " + mesh.getExtent().getZ())).append('\n');
		b.append(Recorder.safe("volume elements", () -> String.valueOf(mesh.getNumVolumeElements()))).append('\n');
		b.append(Recorder.safe("membrane elements", () -> String.valueOf(mesh.getNumMembraneElements()))).append('\n');
		b.append(Recorder.safe("volume regions", () -> String.valueOf(mesh.getNumVolumeRegions()))).append('\n');
		b.append(Recorder.safe("membrane regions", () -> String.valueOf(mesh.getNumMembraneRegions()))).append('\n');
		b.append(Recorder.safe("contour elements", () -> String.valueOf(mesh.getContourElements() == null ? 0 : mesh.getContourElements().length))).append('\n');
		// the region tables as the mesh writes them (the part of its text form before the per-element map)
		b.append(Recorder.safe("region tables", () -> {
			String text = meshText(mesh);
			int end = text.indexOf("VolumeElementsMapVolumeRegion");
			String head = end < 0 ? text : text.substring(0, end);
			StringBuilder t = new StringBuilder();
			boolean in = false;
			for (String line : head.split("\n")) {
				String s = line.strip();
				if (s.startsWith("VolumeRegionsMapSubvolume") || s.startsWith("MembraneRegionsMapVolumeRegion")) in = true;
				if (in && !s.isEmpty()) t.append("\n  ").append(s.replaceAll("\\s+", " "));
				if (s.equals("}")) in = false;
			}
			return t.toString();
		})).append('\n');
		b.append(Recorder.safe("mesh text sha256", () -> sha256(meshText(mesh).getBytes(StandardCharsets.UTF_8)))).append('\n');
		b.append(Recorder.safe("volume element region sha256 (int32)", () -> {
			int n = mesh.getNumVolumeElements();
			ByteBuffer buf = le(4L * n);
			for (int i = 0; i < n; i++) buf.putInt(mesh.getVolumeRegionIndex(i));
			return sha256(buf.array());
		})).append('\n');
		b.append(Recorder.safe("volume element subvolume sha256 (int32)", () -> {
			int n = mesh.getNumVolumeElements();
			ByteBuffer buf = le(4L * n);
			for (int i = 0; i < n; i++) buf.putInt(mesh.getSubVolumeFromVolumeIndex(i));
			return sha256(buf.array());
		})).append('\n');
		b.append(Recorder.safe("membrane inside/outside/region/n0-n3 sha256 (int32)", () -> {
			MembraneElement[] me = mesh.getMembraneElements();
			int n = me == null ? 0 : me.length;
			ByteBuffer buf = le(4L * 7 * n);
			for (int i = 0; i < n; i++) {
				buf.putInt(me[i].getInsideVolumeIndex()).putInt(me[i].getOutsideVolumeIndex()).putInt(mesh.getMembraneRegionIndex(i));
				int[] nb = me[i].getMembraneNeighborIndexes();
				for (int k = 0; k < 4; k++) buf.putInt(nb == null || k >= nb.length ? -1 : nb[k]);
			}
			return n + " elements " + sha256(buf.array());
		})).append('\n');
		b.append(Recorder.safe("membrane area/normal/centroid sha256 (float64)", () -> {
			MembraneElement[] me = mesh.getMembraneElements();
			int n = me == null ? 0 : me.length;
			ByteBuffer buf = le(8L * 7 * n);
			for (int i = 0; i < n; i++) {
				buf.putDouble(me[i].getArea());
				if (me[i].getNormal() == null) { buf.putDouble(Double.NaN).putDouble(Double.NaN).putDouble(Double.NaN); }
				else buf.putDouble(me[i].getNormal().getX()).putDouble(me[i].getNormal().getY()).putDouble(me[i].getNormal().getZ());
				Coordinate c = me[i].getCentroid();
				if (c == null) { buf.putDouble(Double.NaN).putDouble(Double.NaN).putDouble(Double.NaN); }
				else buf.putDouble(c.getX()).putDouble(c.getY()).putDouble(c.getZ());
			}
			return sha256(buf.array());
		}));
		return b.toString();
	}

	private static String meshText(CartesianMesh mesh) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8)) { mesh.write(out); }
		return bytes.toString(StandardCharsets.UTF_8).replace("\r", "");
	}

	static String block(SimDataBlock block) throws Exception {
		if (block == null) return "null";
		return (block.getVariableType() == null ? "null" : block.getVariableType().getTypeName()) + " " + values(block.getData());
	}

	/** Length, NaN and infinity counts, first and last value, SHA-256 of the little-endian float64 bytes. */
	static String values(double[] v) throws Exception {
		if (v == null) return "null";
		int nan = 0, inf = 0;
		for (double x : v) { if (Double.isNaN(x)) nan++; else if (Double.isInfinite(x)) inf++; }
		return "n=" + v.length + " nan=" + nan + " inf=" + inf
				+ (v.length == 0 ? "" : " first=" + v[0] + " last=" + v[v.length - 1])
				+ " sha256=" + sha256(float64(v));
	}

	static String sortedValues(double[] v) throws Exception {
		if (v == null) return "null";
		double[] sorted = v.clone();
		Arrays.sort(sorted);
		int nan = 0;
		for (double x : v) if (Double.isNaN(x)) nan++;
		return "n=" + v.length + " nan=" + nan + " sorted sha256=" + sha256(float64(sorted));
	}

	static String particles(ParticleDataBlock p) throws Exception {
		if (p == null) return "null";
		StringBuilder b = new StringBuilder(p.getSpecies().size() + " species (name | count | xyz float64 sha256)");
		for (String s : new TreeSet<>(p.getSpecies())) {
			List<Coordinate> cs = p.getCoordinates(s);
			ByteBuffer buf = le(24L * cs.size());
			for (Coordinate c : cs) buf.putDouble(c.getX()).putDouble(c.getY()).putDouble(c.getZ());
			b.append('\n').append(s).append(" | ").append(cs.size()).append(" | ").append(sha256(buf.array()));
		}
		return b.toString();
	}

	static String vtuVarInfos(VtuVarInfo[] infos) {
		if (infos == null) return "null";
		StringBuilder b = new StringBuilder(infos.length + " vtu variables (name | displayName | domain | variableDomain | mesh | dataType | expression)");
		for (VtuVarInfo i : infos) {
			b.append('\n').append(i.name).append(" | ").append(i.displayName).append(" | ").append(i.domainName)
					.append(" | ").append(i.variableDomain).append(" | ").append(i.bMeshVariable).append(" | ").append(i.dataType)
					.append(" | ").append(i.functionExpression);
		}
		return b.toString();
	}

	private static final Pattern PIECE = Pattern.compile("<Piece[^>]*NumberOfPoints=\"(\\d+)\"[^>]*NumberOfCells=\"(\\d+)\"");

	static String vtuMeshes(VtuFileContainer c) {
		if (c == null) return "null";
		StringBuilder b = new StringBuilder(c.getVtuMeshes().size() + " domains (domain | time | points | cells)");
		for (VtuFileContainer.VtuMesh m : c.getVtuMeshes()) {
			String text = new String(m.vtuMeshContents, 0, Math.min(m.vtuMeshContents.length, 4096), StandardCharsets.ISO_8859_1);
			Matcher pm = PIECE.matcher(text);
			b.append('\n').append(m.domainName).append(" | ").append(m.time).append(" | ")
					.append(pm.find() ? pm.group(1) + " | " + pm.group(2) : "(no Piece header)");
		}
		return b.toString();
	}

	static byte[] float64(double[] v) {
		ByteBuffer buf = le(8L * v.length);
		for (double x : v) buf.putDouble(x);
		return buf.array();
	}

	private static ByteBuffer le(long bytes) {
		return ByteBuffer.allocate(Math.toIntExact(bytes)).order(ByteOrder.LITTLE_ENDIAN);
	}

	static String sha256(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	interface Call<T> { T get() throws Exception; }
	interface Format<T> { String apply(T t) throws Exception; }

	static final class Recorder {
		private final StringBuilder out = new StringBuilder();
		private final Path root;
		private final String[] roots;

		Recorder(Path root) throws IOException {
			this.root = root;
			// macOS temp paths have a /private alias; replace the longer spelling first
			roots = new String[] { root.toRealPath().toString(), root.toAbsolutePath().toString() };
		}

		void heading(String title) { out.append("\n### ").append(title).append('\n'); }
		void line(String s) { out.append(s).append('\n'); }

		void call(String label, Call<String> call) { call(label, call, s -> s); }

		<T> T call(String label, Call<T> call, Format<T> format) {
			out.append("== ").append(label).append('\n');
			try {
				T value = call.get();
				line(format.apply(value));
				return value;
			} catch (Exception e) {
				line(failure(e));
				return null;
			}
		}

		/** A call, then the files it added under the storage root (a read that writes, §1.5). */
		void callWritingStorage(String label, Call<String> call) throws IOException {
			Set<String> before = files();
			call(label, call);
			Set<String> added = files();
			added.removeAll(before);
			if (!added.isEmpty()) line("   wrote into storage: " + String.join(", ", added));
		}

		private Set<String> files() throws IOException {
			try (Stream<Path> s = Files.walk(root)) {
				return s.filter(Files::isRegularFile).map(p -> root.relativize(p).toString().replace('\\', '/'))
						.collect(Collectors.toCollection(TreeSet::new));
			}
		}

		String failure(Throwable e) {
			String message = String.valueOf(e.getMessage());
			for (String r : roots) message = message.replace(r, "<root>");
			return "! " + e.getClass().getSimpleName() + ": " + message.replace("\r", "").replace("\n", "\\n");
		}

		/** One mesh property, or its failure on the same line (Chombo and MovingBoundary meshes lack several). */
		static String safe(String label, Call<String> call) {
			try {
				return label + ": " + call.get();
			} catch (Throwable e) {
				return label + ": ! " + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replace("\n", "\\n");
			}
		}

		String text() { return out.toString(); }
	}

	/** Every (fixture, job) of {@link #fixtures()}. */
	static List<Object[]> jobs() throws URISyntaxException {
		List<Object[]> jobs = new ArrayList<>();
		for (Fixture f : fixtures()) for (int j = 0; j < f.jobCount(); j++) jobs.add(new Object[] { f, j });
		return jobs;
	}
}
