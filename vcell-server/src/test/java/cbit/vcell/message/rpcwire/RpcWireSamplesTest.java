package cbit.vcell.message.rpcwire;

import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import cbit.vcell.message.rpcwire.RpcWireReverseCheck.Row;
import cbit.vcell.message.rpcwire.RpcWireSamples.Case;

/**
 * The RPC wire-compatibility gate, strong tier: golden serialized samples (docs/rpc-wire-compatibility.md). The core
 * tier ({@link RpcWireCompatibilityTest}) holds UIDs, field lists, enums and implementors still; it cannot see a change
 * that keeps all of those but changes what the bytes mean, such as a reordered {@code writeObject}, or a change in how a
 * reader decodes or evaluates what it receives. These tests read real bytes instead.
 * <p>
 * {@code src/test/resources/rpc-wire/samples/} holds, per case of {@link RpcWireSamples}: {@code <case>.ser}, the case
 * serialized by the BASELINE code, and {@code <case>.txt}, the {@link RpcWireDescriber description} of what the baseline
 * read back from those bytes; {@code manifest.tsv} lists the cases with their class and the commit that wrote them. A
 * {@code <case>.current.txt} records an accepted change in what the current code writes (reviewed like any golden diff).
 * <ul>
 * <li>forward (old bytes, new code): the current code reads each baseline .ser and must see what the baseline saw;</li>
 * <li>current writer: the current code builds each case, writes it, reads it back, and must see the same (or the accepted
 * drift); a mismatch means the writer changed what a reader gets, or someone edited a case instead of adding one;</li>
 * <li>reverse (new bytes, released code) is not here: it needs the released jars, so it runs as its own CI job
 * ({@code tools/rpc-wire-reverse-check.sh}); {@link #writeCurrentSamples()} produces its input.</li>
 * </ul>
 * Regenerate with {@code -Drpc.wire.update=true} (adds new cases, drops departed ones, records accepted drift; never
 * rewrites an existing fixture) or, only when moving the baseline, {@code -Drpc.wire.rebaseline=true} on a checkout of
 * the new baseline.

 */
@Tag("Fast")
public class RpcWireSamplesTest {

	static final String DIR = RpcWireCompatibilityTest.DIR;
	static final String SAMPLES = DIR + "samples/";
	static final String OUT_PROPERTY = "rpc.wire.samples.out";
	static final String REBASELINE_PROPERTY = "rpc.wire.rebaseline";
	static final String MANIFEST_HEADER = "file\tclass\twritten by (commit)\tbyte-stable\tdescription";
	/** Accepted drift: what a reader sees in the CURRENT code's bytes for a case, where that differs from the baseline's. */
	static final String CURRENT_SUFFIX = ".current.txt";

	static final String RUN = "mvn test -pl vcell-server -am -Dgroups=Fast -Dtest=RpcWireSamplesTest -Dsurefire.failIfNoSpecifiedTests=false";

	static final String POLICY = "\n\nPOLICY (docs/rpc-wire-compatibility.md, strong tier): desktops from the 2027-01-05 baseline on read these"
			+ " objects with their own, older classes. The bytes a server writes must mean to them what they meant at the baseline,"
			+ " unless the release forces a desktop update (raise VCELL_CLIENT_MINIMUM_VERSION). A fixture is never rewritten to make"
			+ " this test pass: it records what the baseline wrote. To cover new behaviour, add a case to RpcWireSamples and run\n    "
			+ RUN + " -D" + RpcWireCompatibilityTest.UPDATE_PROPERTY + "=true\nwhich writes only the new case's fixture.";

	// ---------------------------------------------------------------- forward: baseline bytes, current code

	@Test
	public void theCurrentCodeReadsTheBaselineSamplesAsTheBaselineDid() throws IOException {
		maybeUpdate();
		List<String> problems = new ArrayList<>();
		for (Row row : manifest()) {
			byte[] ser = resource(row.name() + ".ser");
			Object o;
			try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(ser))) {
				o = in.readObject();
			} catch (Exception e) {
				problems.add(row.name() + ": the current code cannot deserialize the baseline's bytes: " + e);
				continue;
			}
			List<String> diff = new ArrayList<>();
			if (!o.getClass().getName().equals(row.className())) diff.add("read a " + o.getClass().getName() + ", manifest says " + row.className());
			try {
				diff.addAll(RpcWireDescriber.compare(lines(row.name() + ".txt"), RpcWireDescriber.describe(o)));
			} catch (RuntimeException e) {
				diff.add("decoding what was read failed: " + e);
			}
			if (!diff.isEmpty()) problems.add(summary(row.name(), diff));
		}
		report("the current code reads a baseline sample differently from the baseline (old bytes -> new code)", problems,
				"The class's UID and field list may well be unchanged (the core tier would have said otherwise); what changed is what the"
						+ " bytes mean to the reader: a custom writeObject/readObject reordered or reinterpreted, a lazily decoded format changed,"
						+ " or a getter that decodes or evaluates the data (function columns, expressions) now gives a different answer. Old"
						+ " servers and other readers still produce these bytes.");
	}

	// ---------------------------------------------------------------- the current writer

	@Test
	public void whatTheCurrentCodeWritesReadsAsTheBaselineSamplesDo() throws Exception {
		maybeUpdate();
		Map<String, Row> rows = RpcWireReverseCheck.byName(manifest());
		List<String> problems = new ArrayList<>();
		for (Case c : RpcWireSamples.cases()) {
			if (!rows.containsKey(c.name())) continue; // reported by theManifestListsEveryCase
			List<String> diff;
			try {
				diff = RpcWireDescriber.compare(currentExpectation(c.name()), RpcWireDescriber.describe(roundTrip(c)));
			} catch (Exception e) {
				diff = List.of("building, writing or reading the case failed: " + e);
			}
			if (!diff.isEmpty()) problems.add(summary(c.name(), diff));
		}
		report("what the current code writes reads differently from the baseline sample", problems,
				"Either the writer changed what a reader gets (a writeObject or getOutputFields change, a value written differently or no"
						+ " longer written), which deployed desktops reading the new bytes will see too (the reverse check runs them); or a case in"
						+ " RpcWireSamples was edited, which it must not be: its fixture records the baseline, so add a new case instead.\nIf the"
						+ " writer change is deliberate, classify it against the policy and accept it with -D" + RpcWireCompatibilityTest.UPDATE_PROPERTY
						+ "=true, which records what the current code writes in <case>.current.txt (the baseline .ser/.txt stay); commit that"
						+ " file and name the category in the PR.");
	}

	/** What a reader of the current writer's bytes should see: the accepted drift if there is one, else the baseline view. */
	static List<String> currentExpectation(String name) throws IOException {
		return RpcWireSamplesTest.class.getClassLoader().getResource(SAMPLES + name + CURRENT_SUFFIX) != null
				? lines(name + CURRENT_SUFFIX) : lines(name + ".txt");
	}

	// ---------------------------------------------------------------- bookkeeping

	@Test
	public void theManifestListsEveryCaseAndNothingElse() throws IOException {
		maybeUpdate();
		List<String> problems = new ArrayList<>();
		TreeSet<String> caseNames = new TreeSet<>();
		for (Case c : RpcWireSamples.cases()) {
			if (!caseNames.add(c.name())) problems.add("duplicate case name " + c.name());
			if (!c.name().matches("[A-Za-z0-9]+-[A-Za-z0-9-]+")) problems.add("case name " + c.name() + " is not <Class>-<case>");
		}
		TreeSet<String> listed = new TreeSet<>();
		for (Row row : manifest()) {
			listed.add(row.name());
			if (!caseNames.contains(row.name())) problems.add("manifest lists " + row.name() + ", which RpcWireSamples no longer builds");
			if (!row.name().startsWith(row.className().substring(row.className().lastIndexOf('.') + 1) + "-")) {
				problems.add(row.name() + ": file name does not start with its class's simple name " + row.className());
			}
			for (String ext : new String[] {".ser", ".txt"}) {
				if (getClass().getClassLoader().getResource(SAMPLES + row.name() + ext) == null) problems.add("missing " + SAMPLES + row.name() + ext);
			}
		}
		for (String n : caseNames) if (!listed.contains(n)) problems.add("case " + n + " has no fixture yet");
		report("the samples manifest and RpcWireSamples disagree", problems,
				"Run with -D" + RpcWireCompatibilityTest.UPDATE_PROPERTY + "=true to write the fixtures of new cases and drop departed ones, then"
						+ " review and commit the diff under src/test/resources/" + SAMPLES + ".");
	}

	// ---------------------------------------------------------------- input of the reverse check

	/**
	 * Writes each case as serialized by the CURRENT code into the directory named by {@code -Drpc.wire.samples.out}, for
	 * {@code tools/rpc-wire-reverse-check.sh} to read with the released jars. Skipped unless the property is set.
	 */
	@Test
	public void writeCurrentSamples() throws Exception {
		String out = System.getProperty(OUT_PROPERTY);
		Assumptions.assumeTrue(out != null && !out.isBlank(), "set -D" + OUT_PROPERTY + "=<dir> to write the current samples");
		Path dir = Paths.get(out);
		Files.createDirectories(dir);
		for (Case c : RpcWireSamples.cases()) Files.write(dir.resolve(c.name() + ".ser"), serialize(c.builder().build()));
		System.out.println("RPC wire samples written by the current code to " + dir);
	}

	// ---------------------------------------------------------------- regeneration

	private static boolean updated;

	/**
	 * Under {@code -Drpc.wire.update=true}: writes the fixture of each case that has none and drops departed ones.
	 * Under {@code -Drpc.wire.rebaseline=true}: rewrites every fixture whose description changed (moving the baseline).
	 * A fixture whose description is unchanged keeps its bytes, so regenerating is idempotent.
	 */
	private static synchronized void maybeUpdate() throws IOException {
		boolean rebaseline = Boolean.getBoolean(REBASELINE_PROPERTY);
		if (updated || !(rebaseline || Boolean.getBoolean(RpcWireCompatibilityTest.UPDATE_PROPERTY))) return;
		updated = true;
		Path dir = Paths.get(System.getProperty("basedir", System.getProperty("user.dir")), "src/test/resources", SAMPLES);
		Files.createDirectories(dir);
		Map<String, Row> old = Files.exists(dir.resolve(RpcWireReverseCheck.MANIFEST))
				? RpcWireReverseCheck.byName(RpcWireReverseCheck.readManifest(Files.readAllLines(dir.resolve(RpcWireReverseCheck.MANIFEST))))
				: new LinkedHashMap<>();
		String commit = commit();
		List<String> manifest = new ArrayList<>();
		manifest.add("# RPC wire-compatibility golden samples (strong tier), generated by RpcWireSamplesTest; policy: docs/rpc-wire-compatibility.md");
		manifest.add("# Each <file>.ser was serialized by the commit named here; <file>.txt describes what that code read back from it.");
		manifest.add("# Do not edit by hand. New cases: " + RUN + " -D" + RpcWireCompatibilityTest.UPDATE_PROPERTY + "=true");
		manifest.add(MANIFEST_HEADER);
		TreeSet<String> names = new TreeSet<>();
		for (Case c : RpcWireSamples.cases()) {
			names.add(c.name());
			Row prev = old.get(c.name());
			Path ser = dir.resolve(c.name() + ".ser");
			Path txt = dir.resolve(c.name() + ".txt");
			String writtenBy = prev == null ? commit : prev.writtenBy();
			String stable = prev == null ? "?" : prev.byteStable();
			try {
				Object built = c.builder().build();
				byte[] bytes = serialize(built);
				byte[] again = serialize(c.builder().build());
				List<String> desc = RpcWireDescriber.describe(deserialize(bytes));
				boolean exists = prev != null && Files.exists(ser) && Files.exists(txt);
				boolean same = exists && Files.readAllLines(txt, StandardCharsets.UTF_8).equals(desc);
				if (!exists || (rebaseline && !same)) {
					Files.write(ser, bytes);
					Files.write(txt, RpcWireDescriber.utf8(desc));
					writtenBy = commit;
					System.out.println("RPC wire sample written: " + c.name() + " (" + bytes.length + " bytes)");
				} else if (!same) {
					System.out.println("RPC wire sample " + c.name() + " now reads differently; NOT rewritten (use -D" + REBASELINE_PROPERTY
							+ "=true only when moving the baseline)");
				}
				if (!exists || rebaseline) stable = Arrays.equals(bytes, again) ? "yes" : "no (compared by description)";
				// accepted drift: record what the current writer's bytes read as, when it is not what the baseline's read as
				Path current = dir.resolve(c.name() + CURRENT_SUFFIX);
				List<String> baselineView = Files.readAllLines(txt, StandardCharsets.UTF_8);
				if (RpcWireDescriber.compare(baselineView, desc).isEmpty()) {
					if (Files.deleteIfExists(current)) System.out.println("RPC wire sample " + c.name() + ": accepted drift no longer needed, removed");
				} else if (!Files.exists(current) || !Files.readAllLines(current, StandardCharsets.UTF_8).equals(desc)) {
					Files.write(current, RpcWireDescriber.utf8(desc));
					System.out.println("RPC wire sample " + c.name() + ": the current writer differs from the baseline; recorded in " + current.getFileName()
							+ " (accepted drift: review it against the policy)");
				}
				manifest.add(c.name() + "\t" + built.getClass().getName() + "\t" + writtenBy + "\t" + stable + "\t" + c.description());
			} catch (Exception e) {
				throw new IllegalStateException("building sample " + c.name() + " failed", e);
			}
		}
		for (String gone : old.keySet()) {
			if (!names.contains(gone)) {
				Files.deleteIfExists(dir.resolve(gone + ".ser"));
				Files.deleteIfExists(dir.resolve(gone + ".txt"));
				Files.deleteIfExists(dir.resolve(gone + CURRENT_SUFFIX));

				System.out.println("RPC wire sample dropped: " + gone);
			}
		}
		Files.write(dir.resolve(RpcWireReverseCheck.MANIFEST), manifest, StandardCharsets.UTF_8);
		System.out.println("RPC wire samples regenerated in " + dir + ". Review the diff against docs/rpc-wire-compatibility.md before committing it.");
		// the forward test reads the classpath copy; refresh it so this run sees the new files
		Path classpathDir = Paths.get(System.getProperty("basedir", System.getProperty("user.dir")), "target/test-classes", SAMPLES);
		if (Files.isDirectory(classpathDir.getParent())) {
			Files.createDirectories(classpathDir);
			try (var files = Files.list(classpathDir)) {
				for (Path p : (Iterable<Path>) files::iterator) Files.delete(p);
			}
			try (var files = Files.list(dir)) {
				for (Path p : (Iterable<Path>) files::iterator) Files.copy(p, classpathDir.resolve(p.getFileName()));
			}
		}
	}

	/** HEAD of the checkout, with "+dirty" when the main code of the wire modules has uncommitted changes. */
	private static String commit() {
		try {
			String head = git("rev-parse", "--short=10", "HEAD").trim();
			String dirty = git("status", "--porcelain", "--", "../vcell-util/src/main", "../vcell-math/src/main", "../vcell-core/src/main",
					"../vcell-api-types/src/main").trim();
			return head + (dirty.isEmpty() ? "" : "+dirty");
		} catch (Exception e) {
			return "unknown";
		}
	}

	private static String git(String... args) throws IOException, InterruptedException {
		List<String> cmd = new ArrayList<>(List.of("git"));
		cmd.addAll(List.of(args));
		Process p = new ProcessBuilder(cmd).directory(Paths.get(System.getProperty("basedir", System.getProperty("user.dir"))).toFile())
				.redirectErrorStream(true).start();
		String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		if (!p.waitFor(30, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IOException("git failed: " + s);
		return s;
	}

	// ---------------------------------------------------------------- helpers

	static Object roundTrip(Case c) throws Exception {
		return deserialize(serialize(c.builder().build()));
	}

	static byte[] serialize(Object o) throws IOException {
		ByteArrayOutputStream bos = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(bos)) {
			out.writeObject(o);
		}
		return bos.toByteArray();
	}

	static Object deserialize(byte[] b) throws IOException {
		try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(b))) {
			return in.readObject();
		} catch (ClassNotFoundException e) {
			throw new IOException(e);
		}
	}

	static List<Row> manifest() throws IOException {
		return RpcWireReverseCheck.readManifest(lines(RpcWireReverseCheck.MANIFEST));
	}

	static List<String> lines(String name) throws IOException {
		return Arrays.asList(new String(resource(name), StandardCharsets.UTF_8).split("\r?\n"));
	}

	static byte[] resource(String name) throws IOException {
		try (InputStream in = RpcWireSamplesTest.class.getClassLoader().getResourceAsStream(SAMPLES + name)) {
			if (in == null) throw new IllegalStateException("missing " + SAMPLES + name + "; create it with " + RUN + " -D" + RpcWireCompatibilityTest.UPDATE_PROPERTY + "=true");
			return in.readAllBytes();
		}
	}

	private static String summary(String name, List<String> diff) {
		StringBuilder b = new StringBuilder(name + ":");
		diff.stream().limit(15).forEach(d -> b.append("\n      ").append(d));
		if (diff.size() > 15) b.append("\n      ... ").append(diff.size() - 15).append(" more");
		return b.toString();
	}

	private static void report(String what, List<String> problems, String why) {
		if (problems.isEmpty()) return;
		StringBuilder b = new StringBuilder("RPC wire-compatibility gate (strong tier): ").append(what).append(" (").append(problems.size()).append(")\n");
		problems.forEach(p -> b.append("  - ").append(p).append('\n'));
		b.append('\n').append(why).append(POLICY);
		fail(b.toString());
	}
}
