package cbit.vcell.modeldb;

import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.FieldPayloadHarness;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The dev measurements of docs/api-v2-field-values-mesh-design.md §7.1 (§9 step 1), against real datasets:
 * <ol>
 *   <li><b>counts</b>: for every dataset with results files in the sampled user directories, its solver family
 *   (finite volume, field data, Smoldyn, SpringSaLaD, Chombo, MovingBoundary, FEniCSx, COMSOL, non-spatial), whether
 *   it has particle files and a post-processing {@code .hdf5}, and, for the finite-volume and field-data ones the
 *   database indexes (a {@code vc_simulation} or {@code vc_externaldata} row), the distribution of volume and membrane
 *   element counts read from the {@code .mesh} headers, <b>one mesh per simulation key</b> (the jobs of a scan share
 *   it) (§1.4: "the distribution of mesh sizes in storage", to set FM-2 and §4.3 on evidence);</li>
 *   <li><b>payload and server time at real sizes</b>: for the largest indexed finite-volume meshes, some near the 90th
 *   percentile and the median (distinct simulation keys, job 0 of each), and one Chombo, MovingBoundary, field data and
 *   particle dataset each, the {@link FieldPayloadHarness} tables: D5, D15 (a volume, membrane, post-processing variable
 *   and functions at the last saved time) and D13, RPC bytes against raw / gzip / JSON, server time cold and warm, RPC
 *   encode and decode against v2's encode. <b>The times are of a fresh local copy</b> (the operating system's page
 *   cache), not of NFS or Isilon: storage latency is measured end to end in step 9 (§7.4).</li>
 * </ol>
 * <b>Gated, never in CI</b>, exactly as {@link DevDatabaseCountsTest}: {@link #measureOnDev} runs only when
 * {@code VCELL_DEVDB_FIELDS=1} (or {@code -Dvcell.devdb.fields=true}), carries the {@code live-database} tag that no CI
 * group selects, and is otherwise skipped. <b>Account</b>: {@code vcell_dev}, used <b>once</b> with the password the lead
 * architect gives: one connection attempt, no retry; {@code vcell} and {@code vcell_service} are refused before any
 * connection. <b>Read-only</b>: a read-only connection and transaction, {@code SELECT}s only, rolled back; storage is
 * listed and read, never written: each measured dataset's files are <b>copied</b> to a temporary directory and the data
 * service's classes read the copy (no VTU call is made: it writes into storage, §1.5).
 * <p>
 * Settings, as environment variables or system properties (the same names as {@link DevDatabaseCountsTest}):
 * <pre>
 *   VCELL_DEVDB_URL, VCELL_DEVDB_USER (vcell_dev), VCELL_DEVDB_PASSWORD, VCELL_DEVDB_SCHEMA (default VCELL)
 *   VCELL_DEVDB_SIMDATA         required: a storage root of user directories with the real files (the .mesh headers and
 *                               the measured datasets are read), e.g. /simdata on a host that mounts it
 *   VCELL_DEVDB_SIMDATA_USERS   required: only these user directories, comma-separated (the 23-directory sample of the
 *                               first design's §6.4); the test refuses to walk all of /simdata
 *   VCELL_DEVDB_CONTOURS        optional: 1 to read every .mesh to its end to count contour elements (default: each
 *                               .mesh is read only up to its MembraneElements count, the contour count is not taken)
 *   VCELL_DEVDB_MEASURE         optional: datasets per size class to measure (default 3; 0 = counts only)
 *   VCELL_DEVDB_MEASURE_MAX_BYTES  optional: skip a dataset whose files to copy exceed this (default 2 GiB)
 *   VCELL_DEVDB_REPETITIONS     optional: repetitions of each field read, the median reported (default 5)
 * </pre>
 * <b>Load on storage</b> is kept small: only the listed directories are listed, each indexed mesh is read up to its
 * membrane element count (a few KB to a few hundred KB), and only the measured datasets' files are copied.
 * <p>
 * Counts and tables are printed; nothing is asserted about them. User directory names and dataset keys are printed on
 * the console only; the design records totals.
 */
public class DevFieldDataMeasurementTest {

	enum Family { FINITE_VOLUME, FIELD_DATA, SMOLDYN, SPRINGSALAD, CHOMBO, MOVING_BOUNDARY, FENICSX, COMSOL, NON_SPATIAL }

	/** One dataset found in storage: its user directory, key, job, family and the files that decided it. */
	record Found(String userDir, long key, int job, Family family, boolean particles, boolean postProcessingFile) {}

	/**
	 * The family of dataset {@code SimID_<key>_<job>_} from the names in its user directory. {@code fieldDataKeys} are
	 * {@code vc_externaldata} ids (field data has finite-volume files).
	 * <ul>
	 *   <li><b>Smoldyn</b> also writes a {@code .mesh} ({@code SmoldynFileWriter.writeMeshFile}), but no
	 *   {@code .meshmetrics}, which only the FiniteVolume solver writes; a {@code .mesh} without {@code .meshmetrics}
	 *   beside Smoldyn files ({@code .smoldynOutput}, {@code .smoldynInput} or {@code .hrvs}) is Smoldyn. A finite-volume
	 *   run with embedded Smoldyn particles has both, and stays finite volume, with particles.</li>
	 *   <li><b>SpringSaLaD</b> (Langevin) leaves a {@code .langevinInput} or {@code .langevinMessagingConfig} beside its
	 *   {@code .ida}; it has no mesh.</li>
	 * </ul>
	 */
	static Found classify(String userDir, long key, int job, Set<String> names, Set<Long> fieldDataKeys) {
		String p = "SimID_" + key + "_" + job + "_";
		boolean smoldynFiles = names.contains(p + ".smoldynInput") || names.contains(p + ".hrvs")
				|| names.stream().anyMatch(n -> n.startsWith(p) && n.endsWith(".smoldynOutput"));
		Family f;
		if (names.contains(p + ".fenics")) f = Family.FENICSX;
		else if (names.contains(p + ".mesh.hdf5")) f = Family.CHOMBO;
		else if (names.contains(p + ".h5")) f = Family.MOVING_BOUNDARY;
		else if (names.contains(p + ".comsoldat")) f = Family.COMSOL;
		else if (names.contains(p + ".mesh") && fieldDataKeys.contains(key)) f = Family.FIELD_DATA;
		else if (names.contains(p + ".mesh") && !names.contains(p + ".meshmetrics") && smoldynFiles) f = Family.SMOLDYN;
		else if (names.contains(p + ".mesh")) f = Family.FINITE_VOLUME;
		else if (names.contains(p + ".langevinInput") || names.contains(p + ".langevinMessagingConfig")) f = Family.SPRINGSALAD;
		else f = Family.NON_SPATIAL;
		boolean particles = names.stream().anyMatch(n -> n.startsWith(p + "_") && n.endsWith(".smoldynOutput"));
		return new Found(userDir, key, job, f, particles, names.contains(p + ".hdf5"));
	}

	static int intSetting(String name, int dflt) {
		String v = DevDatabaseCountsTest.setting(name);
		return v == null ? dflt : Integer.parseInt(v);
	}

	@Test
	@Tag("Fast")
	public void classifiesByTheFilesPresent() {
		Set<String> names = Set.of("SimID_1_0_.log", "SimID_1_0_.mesh", "SimID_1_0_.meshmetrics", "SimID_1_0_.hdf5", "SimID_1_0__000.smoldynOutput",
				"SimID_2_0_.log", "SimID_2_0_.mesh.hdf5", "SimID_2_0_.mesh",
				"SimID_3_0_.log", "SimID_3_0_.h5",
				"SimID_4_0_.log", "SimID_4_0_.ida",
				"SimID_5_0_.log", "SimID_5_0_.mesh",
				"SimID_6_0_.fenics",
				"SimID_7_0_.log", "SimID_7_0_.mesh", "SimID_7_0_.smoldynInput", "SimID_7_0__001.smoldynOutput",
				"SimID_8_0_.log", "SimID_8_0_.mesh", "SimID_8_0_.meshmetrics", "SimID_8_0_.smoldynInput", "SimID_8_0__001.smoldynOutput",
				"SimID_9_0_.log", "SimID_9_0_.ida", "SimID_9_0_.langevinInput");
		assertEquals(new Found("u", 1, 0, Family.FINITE_VOLUME, true, true), classify("u", 1, 0, names, Set.of()));
		assertEquals(Family.CHOMBO, classify("u", 2, 0, names, Set.of()).family(), ".mesh.hdf5 decides before .mesh");
		assertEquals(Family.MOVING_BOUNDARY, classify("u", 3, 0, names, Set.of()).family());
		assertEquals(Family.NON_SPATIAL, classify("u", 4, 0, names, Set.of()).family());
		assertEquals(Family.FIELD_DATA, classify("u", 5, 0, names, Set.of(5L)).family());
		assertEquals(Family.FENICSX, classify("u", 6, 0, names, Set.of()).family());
		assertEquals(new Found("u", 5, 0, Family.FINITE_VOLUME, false, false), classify("u", 5, 0, names, Set.of()));
		assertEquals(new Found("u", 7, 0, Family.SMOLDYN, true, false), classify("u", 7, 0, names, Set.of()),
				"a .mesh without .meshmetrics beside Smoldyn files is Smoldyn, not finite volume");
		assertEquals(new Found("u", 8, 0, Family.FINITE_VOLUME, true, false), classify("u", 8, 0, names, Set.of()),
				"finite volume with embedded Smoldyn particles stays finite volume");
		assertEquals(Family.SPRINGSALAD, classify("u", 9, 0, names, Set.of()).family());
	}

	@Test
	@Tag("Fast")
	public void meshesCountOncePerSimulationAndAnEmptyListChoosesNothing() {
		FieldPayloadHarness.MeshHeader small = new FieldPayloadHarness.MeshHeader(2, 2, 1, 1, 0, 4, 0, -1);
		FieldPayloadHarness.MeshHeader big = new FieldPayloadHarness.MeshHeader(9, 9, 9, 1, 0, 729, 0, -1);
		List<Measured> perJob = List.of(
				new Measured(new Found("u", 1, 0, Family.FINITE_VOLUME, false, false), big),
				new Measured(new Found("u", 1, 1, Family.FINITE_VOLUME, false, false), big),
				new Measured(new Found("u", 1, 2, Family.FINITE_VOLUME, false, false), big),
				new Measured(new Found("u", 2, 0, Family.FINITE_VOLUME, false, false), small));
		List<Measured> perMesh = onePerSimulation(perJob);
		assertEquals(2, perMesh.size(), "a three-job scan counts its mesh once");
		assertEquals(0, perMesh.get(0).found().job());
		assertEquals(List.of(1L, 2L), sizeClasses(perMesh, 1).stream().map(Found::key).toList());
		assertEquals(List.of(), sizeClasses(List.of(), 3), "no finite-volume mesh: nothing chosen, no exception");
	}

	@Test
	@Tag("Fast")
	public void quantilesAndDecades() {
		List<Integer> v = new ArrayList<>();
		for (int i = 1; i <= 100; i++) v.add(i * 1000);
		assertEquals(50_000, quantile(v, 0.5));
		assertEquals(90_000, quantile(v, 0.9));
		assertEquals(100_000, quantile(v, 1.0));
		Map<String, Integer> d = decades(List.of(5, 50, 500, 5_000, 50_000, 500_000, 5_000_000, 50_000_000));
		assertEquals(Integer.valueOf(1), d.get("[10^7, …)"));
		assertEquals(8, d.values().stream().mapToInt(Integer::intValue).sum());
	}

	@Test
	@Tag("live-database")
	public void measureOnDev(@TempDir Path scratch) throws Exception {
		Assumptions.assumeTrue("1".equals(System.getenv("VCELL_DEVDB_FIELDS")) || Boolean.getBoolean("vcell.devdb.fields"),
				"dev field-data measurement skipped: set VCELL_DEVDB_FIELDS=1 (read-only, vcell_dev)");
		String url = DevDatabaseCountsTest.url(DevDatabaseCountsTest.setting("url"));
		String user = DevDatabaseCountsTest.account(DevDatabaseCountsTest.setting("user"));
		String password = DevDatabaseCountsTest.setting("password");
		assertTrue(url != null && password != null, "set VCELL_DEVDB_URL and VCELL_DEVDB_PASSWORD");
		String simdata = DevDatabaseCountsTest.setting("simdata");
		assertTrue(simdata != null, "set VCELL_DEVDB_SIMDATA to a storage root with the real files");
		String schema = DevDatabaseCountsTest.setting("schema") == null ? "VCELL" : DevDatabaseCountsTest.setting("schema");
		assertTrue(schema.matches("[A-Za-z_][A-Za-z0-9_$]*"), "schema must be a plain identifier");
		UnaryOperator<String> t = table -> schema + "." + table;
		PrintStream out = System.out;
		Path root = Paths.get(simdata);

		// 1. storage: list the sampled user directories (names only)
		long t0 = System.nanoTime();
		List<Path> userDirs = new ArrayList<>();
		String users = DevDatabaseCountsTest.setting("simdataUsers");
		assertTrue(users != null, "set VCELL_DEVDB_SIMDATA_USERS to the sampled user directories: the test does not walk all of storage");
		for (String u : users.split(",")) if (!u.isBlank()) userDirs.add(root.resolve(u.trim()));
		boolean contours = "1".equals(DevDatabaseCountsTest.setting("contours"));
		Map<Path, Set<String>> namesByDir = new TreeMap<>();
		Set<Long> keys = new TreeSet<>();
		for (Path dir : userDirs) {
			Set<String> names = new HashSet<>();
			try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "SimID_*")) {
				for (Path f : files) names.add(f.getFileName().toString());
			} catch (IOException e) {
				out.println("cannot list " + dir + ": " + e);
			}
			namesByDir.put(dir, names);
			for (String n : names) {
				DevDatabaseCountsTest.Dataset d = DevDatabaseCountsTest.datasetOf(n);
				if (d != null) keys.add(d.simKey());
			}
		}
		out.printf(Locale.ROOT, "listed %d user directories, %d keys in %.1f s%n", userDirs.size(), keys.size(), (System.nanoTime() - t0) / 1e9);

		// 2. database: which keys are indexed simulations or field data (one connection attempt, read-only)
		Set<Long> simulations = new HashSet<>();
		Set<Long> fieldData = new HashSet<>();
		DriverManager.setLoginTimeout(30);
		try (Connection c = DriverManager.getConnection(url, user, password)) {  // one attempt, no retry
			c.setAutoCommit(false);
			c.setReadOnly(true);
			if (c.getMetaData().getDatabaseProductName().toLowerCase().contains("oracle")) {
				try (Statement s = c.createStatement()) { s.execute("SET TRANSACTION READ ONLY"); }
			}
			try {
				List<Long> all = new ArrayList<>(keys);
				for (int i = 0; i < all.size(); i += 500) {
					List<Long> batch = all.subList(i, Math.min(all.size(), i + 500));
					String in = String.join(",", Collections.nCopies(batch.size(), "?"));
					select(c, "SELECT id FROM " + t.apply("vc_simulation") + " WHERE id IN (" + in + ")", batch, simulations);
					select(c, "SELECT id FROM " + t.apply("vc_externaldata") + " WHERE id IN (" + in + ")", batch, fieldData);
				}
			} finally {
				c.rollback();
			}
		}

		// 3. classify every new-style dataset; read the .mesh headers of the indexed finite-volume and field-data ones
		List<Found> found = new ArrayList<>();
		for (Map.Entry<Path, Set<String>> e : namesByDir.entrySet()) {
			Set<String> names = e.getValue();
			for (String n : names) {
				DevDatabaseCountsTest.Dataset d = DevDatabaseCountsTest.datasetOf(n);
				if (d == null || !n.matches("SimID_\\d+_\\d+_\\.(log|fenics)")) continue;   // old-style datasets: counted below
				found.add(classify(e.getKey().getFileName().toString(), d.simKey(), d.jobIndex(), names, fieldData));
			}
		}
		long oldStyle = namesByDir.values().stream().flatMap(Set::stream).filter(n -> n.matches("SimID_\\d+\\.log")).count();
		Map<Family, int[]> byFamily = new TreeMap<>();   // [indexed, orphaned, indexed with particles, indexed with post-processing file]
		List<Measured> meshes = new ArrayList<>();
		Set<Long> meshKeysRead = new HashSet<>();   // one mesh per simulation key: the jobs of a scan share it
		int meshErrors = 0;
		long meshBytes = 0;
		t0 = System.nanoTime();
		found.sort(Comparator.comparingLong(Found::key).thenComparingInt(Found::job));
		for (Found f : found) {
			boolean indexed = f.family() == Family.FIELD_DATA ? fieldData.contains(f.key()) : simulations.contains(f.key());
			int[] row = byFamily.computeIfAbsent(f.family(), k -> new int[4]);
			row[indexed ? 0 : 1]++;
			if (!indexed) continue;
			if (f.particles()) row[2]++;
			if (f.postProcessingFile()) row[3]++;
			if ((f.family() == Family.FINITE_VOLUME || f.family() == Family.FIELD_DATA) && meshKeysRead.add(f.key())) {
				Path mesh = root.resolve(f.userDir()).resolve("SimID_" + f.key() + "_" + f.job() + "_.mesh");
				try {
					FieldPayloadHarness.MeshHeader h = FieldPayloadHarness.readMeshHeader(mesh, contours);
					meshBytes += h.bytesRead();
					meshes.add(new Measured(f, h));
				} catch (IOException | RuntimeException ex) {
					meshErrors++;
				}
			}
		}
		out.printf(Locale.ROOT, "read %d .mesh headers (%,d bytes read%s) in %.1f s, %d unreadable%n", meshes.size(), meshBytes,
				contours ? ", whole files" : ", each up to its MembraneElements count", (System.nanoTime() - t0) / 1e9, meshErrors);
		out.println("datasets by family, unit: dataset = (simulation key, job) (new-style; indexed = a vc_simulation or vc_externaldata row): [indexed, orphaned, indexed with particle files, indexed with a post-processing .hdf5]");
		byFamily.forEach((k, v) -> out.println("  " + k + ": " + v[0] + ", " + v[1] + ", " + v[2] + ", " + v[3]));
		out.println("old-style datasets (SimID_<key>.log), not classified: " + oldStyle);
		out.println("mesh distributions, unit: one mesh per simulation key (indexed finite volume + field data; Smoldyn excluded)");
		printDistribution(out, "volume elements", meshes.stream().map(m -> m.header().volumeElements()).toList());
		printDistribution(out, "membrane elements", meshes.stream().map(m -> m.header().membraneElements()).toList());
		Map<Integer, Integer> dims = new TreeMap<>();
		meshes.forEach(m -> dims.merge(m.header().dimension(), 1, Integer::sum));
		out.println("dimension: " + dims);
		if (contours) {
			out.println("meshes with contour elements: " + meshes.stream().filter(m -> m.header().contourElements() > 0).count()
					+ " (max " + meshes.stream().mapToInt(m -> m.header().contourElements()).max().orElse(0) + ")");
		} else {
			out.println("meshes with contour elements: not counted (set VCELL_DEVDB_CONTOURS=1 to read each .mesh to its end)");
		}

		// 4. payload and server time at real sizes, on copies
		int perClass = intSetting("measure", 3);
		if (perClass <= 0) return;
		long maxBytes = Long.parseLong(DevDatabaseCountsTest.setting("measureMaxBytes") == null ? String.valueOf(2L << 30) : DevDatabaseCountsTest.setting("measureMaxBytes"));
		int reps = intSetting("repetitions", 5);
		Set<Found> chosen = new LinkedHashSet<>(sizeClasses(meshes.stream().filter(m -> m.found().family() == Family.FINITE_VOLUME).toList(), perClass));
		Set<Long> chosenKeys = new HashSet<>();
		chosen.forEach(f -> chosenKeys.add(f.key()));
		for (Family f : new Family[] { Family.CHOMBO, Family.MOVING_BOUNDARY, Family.FIELD_DATA }) {
			found.stream().filter(x -> x.family() == f && (f == Family.FIELD_DATA ? fieldData : simulations).contains(x.key()) && chosenKeys.add(x.key()))
					.findFirst().ifPresent(chosen::add);
		}
		found.stream().filter(x -> x.family() == Family.FINITE_VOLUME && x.particles() && simulations.contains(x.key()) && !chosenKeys.contains(x.key()))
				.findFirst().ifPresent(x -> { chosen.add(x); chosenKeys.add(x.key()); });

		out.println("\n## measured datasets (" + chosen.size() + " distinct simulation keys), each copied to a temporary directory; medians of " + reps + " reads");
		out.println("cold and warm times are of the local copy (page cache), not NFS/Isilon; storage latency is step 9's end-to-end measurement (design §7.4)\n");
		List<String[]> meshRows = new ArrayList<>(), fieldRows = new ArrayList<>(), other = new ArrayList<>();
		for (Found f : chosen) {
			String label = f.family() + " " + f.userDir() + "/" + f.key() + "_" + f.job();
			Path copyRoot = scratch.resolve(f.key() + "_" + f.job());
			Path primary = copyRoot.resolve("primary"), secondary = copyRoot.resolve("secondary");
			try {
				long bytes = copy(root.resolve(f.userDir()), primary.resolve(f.userDir()), f, maxBytes);
				Files.createDirectories(secondary.resolve(f.userDir()));
				if (bytes < 0) { other.add(new String[] { label + ": skipped, files over " + maxBytes + " bytes" }); continue; }
				User owner = new User(f.userDir(), new KeyValue("0"));
				VCDataIdentifier id = f.family() == Family.FIELD_DATA
						? new ExternalDataIdentifier(new KeyValue(String.valueOf(f.key())), owner, "measured")
						: new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(String.valueOf(f.key())), owner), f.job());
				meshRows.add(capture(o -> {
					try { FieldPayloadHarness.print(o, label + " (" + bytes / 1_000_000 + " MB copied)", FieldPayloadHarness.mesh(primary, secondary, owner, id)); }
					catch (Exception ex) { o.println("| " + label + " | D5 failed: " + ex.getMessage() + " |"); }
				}));
				DataServerImpl s = FieldPayloadHarness.newServer(primary, secondary);
				double[] times = s.getDataSetTimes(owner, id);
				DataIdentifier[] ids = s.getDataIdentifiers(new OutputContext(new AnnotatedFunction[0]), owner, id);
				double last = times[times.length - 1];
				for (DataIdentifier d : FieldPayloadHarness.sample(ids)) {
					fieldRows.add(capture(o -> {
						try {
							List<FieldPayloadHarness.FieldRow> runs = new ArrayList<>();
							for (int r = 0; r < reps; r++) runs.add(FieldPayloadHarness.field(primary, secondary, owner, id, d.getName(), last));
							runs.sort(Comparator.comparingDouble(FieldPayloadHarness.FieldRow::coldMs));
							FieldPayloadHarness.FieldRow median = runs.get(runs.size() / 2);
							FieldPayloadHarness.print(o, label, median);
						} catch (Exception ex) { o.println("| " + label + " | " + d.getName() + " | failed: " + ex.getMessage() + " |"); }
					}));
				}
				if (f.particles()) {
					other.add(capture(o -> {
						try { FieldPayloadHarness.print(o, label, FieldPayloadHarness.particles(primary, secondary, owner, id, last)); }
						catch (Exception ex) { o.println("D13 " + label + " failed: " + ex.getMessage()); }
					}));
				}
			} catch (Exception ex) {
				other.add(new String[] { label + ": failed: " + ex });
			} finally {
				deleteQuietly(copyRoot);
			}
		}
		out.println("### D5 mesh\n");
		FieldPayloadHarness.printMeshHeader(out);
		meshRows.forEach(r -> out.print(r[0]));
		out.println("\n### D15 one field at the last saved time\n");
		FieldPayloadHarness.printFieldHeader(out);
		fieldRows.forEach(r -> out.print(r[0]));
		out.println("\n### D13 and skipped\n");
		other.forEach(r -> out.println(r[0].strip()));
	}

	record Measured(Found found, FieldPayloadHarness.MeshHeader header) {}

	/** One entry per simulation key (the lowest job, the list being in key and job order is not required). */
	static List<Measured> onePerSimulation(List<Measured> meshes) {
		Map<Long, Measured> byKey = new TreeMap<>();
		for (Measured m : meshes) byKey.merge(m.found().key(), m, (a, b) -> a.found().job() <= b.found().job() ? a : b);
		return new ArrayList<>(byKey.values());
	}

	/**
	 * The finite-volume datasets to measure: the {@code perClass} largest meshes, then {@code perClass} from the 90th
	 * percentile and from the median, one per simulation key (job 0 of a scan, or its lowest job). Empty for no meshes.
	 */
	static List<Found> sizeClasses(List<Measured> meshes, int perClass) {
		List<Measured> fv = new ArrayList<>(onePerSimulation(meshes));
		fv.sort(Comparator.comparingInt((Measured m) -> m.header().volumeElements()).thenComparingLong(m -> m.found().key()));
		Set<Found> chosen = new LinkedHashSet<>();
		if (fv.isEmpty() || perClass <= 0) return List.of();
		for (int i = 0; i < perClass && i < fv.size(); i++) chosen.add(fv.get(fv.size() - 1 - i).found());           // largest
		for (double q : new double[] { 0.9, 0.5 }) {
			int at = (int) Math.floor(q * (fv.size() - 1));
			for (int i = 0; i < perClass && at + i < fv.size(); i++) chosen.add(fv.get(at + i).found());
		}
		return new ArrayList<>(chosen);
	}

	private static void select(Connection c, String sql, List<Long> batch, Set<Long> into) throws Exception {
		try (PreparedStatement ps = c.prepareStatement(sql)) {
			for (int k = 0; k < batch.size(); k++) ps.setLong(k + 1, batch.get(k));
			try (ResultSet rs = ps.executeQuery()) { while (rs.next()) into.add(rs.getLong(1)); }
		}
	}

	/**
	 * Copies the dataset's files ({@code SimID_<key>_<job>_*}) from {@code from} to {@code to}, except the result zips
	 * other than the one holding the last saved time (named on the {@code .log}'s last line). Reads the source only.
	 * Returns the bytes copied, or -1 (nothing copied) when they would exceed {@code maxBytes}.
	 */
	static long copy(Path from, Path to, Found f, long maxBytes) throws IOException {
		String p = "SimID_" + f.key() + "_" + f.job() + "_";
		String lastZip = null;
		Path log = from.resolve(p + ".log");
		if (Files.exists(log)) {
			try (BufferedReader r = Files.newBufferedReader(log)) {
				for (String line = r.readLine(); line != null; line = r.readLine()) {
					String[] tok = line.strip().split("\\s+");
					if (tok.length == 4 && tok[2].endsWith(".zip")) lastZip = tok[2];
				}
			}
		}
		List<Path> files = new ArrayList<>();
		long total = 0;
		try (DirectoryStream<Path> s = Files.newDirectoryStream(from, p + "*")) {
			for (Path file : s) {
				String n = file.getFileName().toString();
				if (!Files.isRegularFile(file)) continue;
				if (n.endsWith(".zip") && !n.equals(lastZip)) continue;
				if (n.endsWith(".vtu") || n.endsWith(".fvindex") || n.endsWith(".visMesh") || n.endsWith(".chomboindex")) continue;
				files.add(file);
				total += Files.size(file);
			}
		}
		if (total > maxBytes) return -1;
		Files.createDirectories(to);
		for (Path file : files) Files.copy(file, to.resolve(file.getFileName().toString()));
		return total;
	}

	/** Nearest-rank quantile. */
	static int quantile(List<Integer> values, double q) {
		List<Integer> s = new ArrayList<>(values);
		Collections.sort(s);
		if (s.isEmpty()) return 0;
		int rank = (int) Math.ceil(q * s.size() - 1e-9);
		return s.get(Math.min(s.size() - 1, Math.max(0, rank - 1)));
	}

	static Map<String, Integer> decades(List<Integer> values) {
		Map<String, Integer> d = new TreeMap<>(Comparator.comparingInt(DevFieldDataMeasurementTest::decadeOrder));
		for (int v : values) {
			int e = v <= 0 ? 0 : (int) Math.floor(Math.log10(v));
			d.merge(e < 3 ? "[0, 10^3)" : e >= 7 ? "[10^7, …)" : "[10^" + e + ", 10^" + (e + 1) + ")", 1, Integer::sum);
		}
		return d;
	}

	private static int decadeOrder(String label) {
		return label.startsWith("[0") ? 0 : label.charAt(4) - '0';
	}

	static void printDistribution(PrintStream out, String what, List<Integer> v) {
		out.printf(Locale.ROOT, "%s: n=%d p50=%,d p90=%,d p99=%,d max=%,d; over 100,000 (FM-2 JSON cap): %d; over 16,777,216 (field-max-values): %d%n",
				what, v.size(), quantile(v, 0.5), quantile(v, 0.9), quantile(v, 0.99), quantile(v, 1.0),
				v.stream().filter(x -> x > 100_000).count(), v.stream().filter(x -> x > 16_777_216).count());
		out.println("  by decade: " + decades(v));
	}

	private interface Printer { void print(PrintStream out); }

	private static String[] capture(Printer p) {
		java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
		try (PrintStream ps = new PrintStream(b, true, java.nio.charset.StandardCharsets.UTF_8)) { p.print(ps); }
		return new String[] { b.toString(java.nio.charset.StandardCharsets.UTF_8) };
	}

	private static void deleteQuietly(Path dir) {
		try (var walk = Files.walk(dir)) {
			walk.sorted(Comparator.reverseOrder()).forEach(x -> { try { Files.deleteIfExists(x); } catch (IOException ignored) { } });
		} catch (IOException ignored) { }
	}
}
