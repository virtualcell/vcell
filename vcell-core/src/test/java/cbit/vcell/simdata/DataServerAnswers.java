package cbit.vcell.simdata;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Records what the legacy data service answers today for a dataset's metadata (RPC D1, D2, D3, D14, D19, D24, D25;
 * docs/api-v2-dataset-metadata-design.md §1.1, §6.2), as plain text: the baseline the v2 {@code info} resource is
 * compared with (§8 step 1).
 * <p>
 * Each fixture's files are copied to {@code <root>/<owner>/}, and {@link DataServerImpl} is called the way the data
 * service calls it: over a {@link DataSetControllerImpl} with the service's cache settings
 * ({@code SimDataServer}: 20 minutes, 10,000,000 "bytes"), a primary and an empty secondary directory.
 * <p>
 * Three sections per job, each on a fresh cache, because a {@link SimulationData} keeps state between calls:
 * <ol>
 *   <li>an empty {@link OutputContext} (what the field viewer sends): D2 first, as the viewer's {@code /info} does,
 *   then D1, D2 again, D3, D14, D19, D24, D25;</li>
 *   <li>the desktop's own output function added (D1, D3);</li>
 *   <li>a desktop function whose name clashes with a stored one (D1, D3).</li>
 * </ol>
 * Times are written with {@link Double#toString}, which parses back to the same bits. A failure is written as its
 * exception class and message, with the temporary root replaced by {@code <root>}.
 * <p>
 * {@link FieldAnswers} extends these recordings to the mesh and field values (D5, D13, D15, D21-D23;
 * docs/api-v2-field-values-mesh-design.md §7.1) with the same conventions.
 */
public final class DataServerAnswers {

	static final User OWNER = new User("schaff", new KeyValue("17"));
	static final String CLIENT_FUNCTION = "desktopOutputFunction";

	/**
	 * A dataset on disk: {@code files} holds {@code SimID_<simKey>_…} (other names are not copied), or is a FEniCSx
	 * bundle directory, copied as {@code SimID_<simKey>_0_.fenics}.
	 */
	public record Fixture(String name, Path files, String simKey, int jobCount, boolean spatial, boolean fenicsBundle) {
		@Override public String toString() { return name; }
	}

	private DataServerAnswers() {}

	/** The fixtures of the design's §6.2, plus the FEniCSx bundle Q-2 asks about. */
	public static List<Fixture> fixtures() throws URISyntaxException {
		Path client = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");
		return List.of(
				new Fixture("fv_597714292", resourceDir("/simdata/n5/ezequiel23/SimID_597714292_0_.log"), "597714292", 1, true, false),
				new Fixture("fv_membrane_956955326", resourceDir("/simdata/MembraneFrap3D/SimID_956955326_0_.log"), "956955326", 1, true, false),
				new Fixture("fv_particles_1000", client.resolve("fv"), "1000", 1, true, false),
				new Fixture("chombo_104116603", resourceDir("/org/vcell/vis/chombo/SimID_104116603_0_.log"), "104116603", 1, true, false),
				new Fixture("mb_1737498523", client.resolve("mb"), "1737498523", 1, true, false),
				new Fixture("scan_284673710", resourceDir("/cbit/vcell/simdata/SimID_284673710_0_.log"), "284673710", 3, false, false),
				new Fixture("nfsim_274642453", resourceDir("/cbit/vcell/simdata/nfsim/SimID_274642453_0_.log"), "274642453", 1, false, false),
				new Fixture("langevin_batch_303404574", resourceDir("/cbit/vcell/simdata/langevin/batch/SimID_303404574_0_.log"), "303404574", 1, false, false),
				new Fixture("fenicsx_274514696", resourceDir("/org/vcell/solver/fenics/bundles/membrane_efflux.fenics/.zattrs"), "274514696", 1, true, true));
	}

	private static Path resourceDir(String fileInIt) throws URISyntaxException {
		java.net.URL url = DataServerAnswers.class.getResource(fileInIt);
		if (url == null) throw new IllegalStateException("fixture resource missing: " + fileInIt);
		return Paths.get(url.toURI()).getParent();
	}

	/** Copies the fixture under {@code root/<owner>/} and makes the empty secondary directory. */
	public static void install(Fixture fixture, Path root) throws IOException {
		Path userDir = Files.createDirectories(root.resolve("primary").resolve(OWNER.getName()));
		Files.createDirectories(root.resolve("secondary").resolve(OWNER.getName()));
		if (!Files.isDirectory(fixture.files())) throw new IOException("fixture directory missing: " + fixture.files().toAbsolutePath());
		if (fixture.fenicsBundle()) {
			Path target = userDir.resolve("SimID_" + fixture.simKey() + "_0_.fenics");
			try (Stream<Path> paths = Files.walk(fixture.files())) {
				for (Path p : (Iterable<Path>) paths::iterator) {
					Path dest = target.resolve(fixture.files().relativize(p).toString());
					if (Files.isDirectory(p)) Files.createDirectories(dest); else Files.copy(p, dest);
				}
			}
			return;
		}
		String prefix = "SimID_" + fixture.simKey() + "_";
		try (Stream<Path> files = Files.list(fixture.files())) {
			for (Path p : (Iterable<Path>) files::iterator) {
				if (Files.isRegularFile(p) && p.getFileName().toString().startsWith(prefix)) {
					Files.copy(p, userDir.resolve(p.getFileName().toString()));
				}
			}
		}
	}

	/** What the data service answers for one job of an installed fixture. */
	public static String record(Fixture fixture, int jobIndex, Path root) throws Exception {
		VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(
				new VCSimulationIdentifier(new KeyValue(fixture.simKey()), OWNER), jobIndex);
		Recorder r = new Recorder(root);

		r.heading("empty OutputContext, fresh cache");
		OutputContext empty = new OutputContext(new AnnotatedFunction[0]);
		DataServerImpl server = newServer(root);
		r.call("D2 getDataSetTimes (first call)", () -> times(server.getDataSetTimes(OWNER, id)));
		DataIdentifier[] stored = r.call("D1 getDataIdentifiers", () -> server.getDataIdentifiers(empty, OWNER, id), DataServerAnswers::identifiers);
		r.call("D2 getDataSetTimes (after D1)", () -> times(server.getDataSetTimes(OWNER, id)));
		r.call("D3 getFunctions", () -> functions(server.getFunctions(empty, OWNER, id)));
		r.call("D14 getParticleDataExists", () -> String.valueOf(server.getParticleDataExists(OWNER, id)));
		r.call("D19 getDataSetMetadata", () -> metadata(server.getDataSetMetadata(OWNER, id)));
		r.call("D24 getVtuTimes", () -> times(server.getVtuTimes(OWNER, id)));
		r.call("D25 getNFSimMolecularConfigurations", () -> configurations(server.getNFSimMolecularConfigurations(OWNER, id)));

		VariableType type = fixture.spatial() ? VariableType.VOLUME : VariableType.NONSPATIAL;
		r.heading("OutputContext with one desktop function, fresh cache");
		OutputContext added = new OutputContext(new AnnotatedFunction[] { clientFunction(CLIENT_FUNCTION, type) });
		DataServerImpl server2 = newServer(root);
		r.call("D1 getDataIdentifiers", () -> identifiers(server2.getDataIdentifiers(added, OWNER, id)));
		r.call("D3 getFunctions", () -> functions(server2.getFunctions(added, OWNER, id)));

		r.heading("OutputContext with a desktop function named like a stored one, fresh cache");
		if (stored == null || stored.length == 0) {
			r.line("(skipped: D1 named nothing)");
		} else {
			OutputContext clash = new OutputContext(new AnnotatedFunction[] { clientFunction(stored[0].getName(), type) });
			DataServerImpl server3 = newServer(root);
			r.call("D1 getDataIdentifiers", () -> identifiers(server3.getDataIdentifiers(clash, OWNER, id)));
			r.call("D3 getFunctions", () -> functions(server3.getFunctions(clash, OWNER, id)));
		}
		return r.text();
	}

	private static DataServerImpl newServer(Path root) throws IOException {
		Cachetable cache = new Cachetable(20 * Cachetable.minute, 10_000_000L);
		return new DataServerImpl(new DataSetControllerImpl(cache, root.resolve("primary").toFile(), root.resolve("secondary").toFile()), null);
	}

	private static AnnotatedFunction clientFunction(String name, VariableType type) throws Exception {
		return new AnnotatedFunction(name, new Expression("2 * t"), null, null, type, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION);
	}

	static String times(double[] times) {
		if (times == null) return "null";
		StringBuilder b = new StringBuilder(times.length + " times");
		for (double t : times) b.append('\n').append(Double.toString(t));
		return b.toString();
	}

	static String identifiers(DataIdentifier[] ids) {
		if (ids == null) return "null";
		StringBuilder b = new StringBuilder(ids.length + " identifiers (name | displayName | type | domain | function)");
		for (DataIdentifier d : ids) {
			b.append('\n').append(d.getName()).append(" | ").append(d.getDisplayName())
					.append(" | ").append(d.getVariableType() == null ? "null" : d.getVariableType().getTypeName())
					.append(" | ").append(d.getDomain() == null ? "null" : d.getDomain().getName())
					.append(" | ").append(d.isFunction());
		}
		return b.toString();
	}

	static String functions(AnnotatedFunction[] fns) {
		if (fns == null) return "null";
		StringBuilder b = new StringBuilder(fns.length + " functions (name | expression | domain | type | category | error)");
		for (AnnotatedFunction f : fns) {
			b.append('\n').append(f.getName())
					.append(" | ").append(f.getExpression() == null ? "null" : f.getExpression().infix())
					.append(" | ").append(f.getDomain() == null ? "null" : f.getDomain().getName())
					.append(" | ").append(f.getFunctionType() == null ? "null" : f.getFunctionType().getTypeName())
					.append(" | ").append(f.getFunctionCatogery())
					.append(" | ").append(f.getErrorString());
		}
		return b.toString();
	}

	static String metadata(DataSetMetadata m) {
		if (m == null) return "null";
		return m.getVarNames().length + " varNames\n" + String.join("\n", m.getVarNames());
	}

	static String configurations(NFSimMolecularConfigurations c) {
		if (c == null) return "null";
		Map<String, Integer> sorted = new TreeMap<>(c.getMolecularConfigurations());
		StringBuilder b = new StringBuilder(sorted.size() + " configurations (sorted)");
		sorted.forEach((k, v) -> b.append('\n').append(k).append(" = ").append(v));
		return b.toString();
	}

	private interface Call<T> { T get() throws Exception; }
	private interface Format<T> { String apply(T t) throws Exception; }

	private static final class Recorder {
		private final StringBuilder out = new StringBuilder();
		private final String[] roots;

		Recorder(Path root) throws IOException {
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
				String message = String.valueOf(e.getMessage());
				for (String root : roots) message = message.replace(root, "<root>");
				line("! " + e.getClass().getSimpleName() + ": " + message.replace("\r", "").replace("\n", "\\n"));
				return null;
			}
		}

		String text() { return out.toString(); }
	}
}
