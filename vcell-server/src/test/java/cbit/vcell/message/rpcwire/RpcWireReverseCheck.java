package cbit.vcell.message.rpcwire;

import java.io.InputStream;
import java.io.ObjectInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The reverse direction of the RPC wire-compatibility strong tier: can a RELEASED desktop read what the current
 * server writes? (docs/rpc-wire-compatibility.md, "Strong tier".)
 * <p>
 * Run by {@code tools/rpc-wire-reverse-check.sh} in a JVM whose classpath is only the baseline release's jars plus this
 * class and {@link RpcWireDescriber} (both JDK-only, compiled against those jars), so every VCell class it resolves is
 * the released one. For each case in the manifest it deserializes the bytes the CURRENT code wrote, describes what the
 * released classes read, and compares that with the committed description of what the baseline read from its own
 * bytes. A class the release lacks (a new class or subclass), an enum constant it does not know, a changed UID, or a
 * changed custom stream format fails the case.
 * <p>
 * Usage: {@code java -cp <reader>:<baseline jars> cbit.vcell.message.rpcwire.RpcWireReverseCheck <dir of current .ser> <samples dir>}
 */
public final class RpcWireReverseCheck {

	static final String MANIFEST = "manifest.tsv";

	/** One manifest row: file stem, root class, the commit that wrote the committed fixture, description. */
	record Row(String name, String className, String writtenBy, String byteStable, String description) { }

	public static void main(String[] args) throws Exception {
		if (args.length != 2) {
			System.err.println("usage: RpcWireReverseCheck <dir of .ser written by current code> <committed samples dir>");
			System.exit(2);
		}
		Path current = Paths.get(args[0]);
		Path samples = Paths.get(args[1]);
		List<Row> rows = readManifest(Files.readAllLines(samples.resolve(MANIFEST), StandardCharsets.UTF_8));
		List<String> failures = new ArrayList<>();
		int checked = 0;
		for (Row row : rows) {
			Path ser = current.resolve(row.name() + ".ser");
			if (!Files.exists(ser)) {
				failures.add(row.name() + ": the current code wrote no sample (expected " + ser + ")");
				continue;
			}
			List<String> expected = expectation(samples, row.name());
			List<String> problems = check(ser, row, expected);
			checked++;
			if (problems.isEmpty()) {
				System.out.println("ok      " + row.name());
			} else {
				System.out.println("FAILED  " + row.name());
				StringBuilder b = new StringBuilder(row.name() + " (" + row.className() + "):");
				problems.stream().limit(25).forEach(p -> b.append("\n      ").append(p));
				if (problems.size() > 25) b.append("\n      ... ").append(problems.size() - 25).append(" more");
				failures.add(b.toString());
			}
		}
		System.out.println();
		System.out.println("baseline classes loaded from: " + where("cbit.vcell.solvers.CartesianMesh") + " , " + where("org.vcell.api.types.rpc.VCellApiRpcBody"));
		if (failures.isEmpty()) {
			System.out.println("RPC wire reverse check: the baseline release reads all " + checked + " samples written by the current code as it read its own.");
			return;
		}
		System.out.println("RPC wire reverse check FAILED: a desktop from the baseline release cannot read what the current server writes ("
				+ failures.size() + " of " + rows.size() + " samples)");
		failures.forEach(f -> System.out.println("  - " + f));
		System.out.println("\nThis is the direction that breaks deployed desktops. Either keep the wire as the baseline release reads it, or ship the"
				+ " change with a forced desktop update (raise VCELL_CLIENT_MINIMUM_VERSION). Policy: docs/rpc-wire-compatibility.md.");
		System.exit(1);
	}

	/**
	 * What the baseline should read from the current bytes: its own view of its own bytes ({@code <case>.txt}), with the
	 * values of any accepted drift ({@code <case>.current.txt}) for the paths the baseline has. Paths only in the drift
	 * file are fields the baseline lacks, which it skips.
	 */
	static List<String> expectation(Path samples, String name) throws java.io.IOException {
		List<String> baseline = Files.readAllLines(samples.resolve(name + ".txt"), StandardCharsets.UTF_8);
		Path drift = samples.resolve(name + ".current.txt");
		if (!Files.exists(drift)) return baseline;
		Map<String, String> accepted = new LinkedHashMap<>();
		for (String l : Files.readAllLines(drift, StandardCharsets.UTF_8)) {
			int tab = l.indexOf('\t');
			if (tab > 0) accepted.put(l.substring(0, tab), l);
		}
		List<String> merged = new ArrayList<>();
		for (String l : baseline) {
			int tab = l.indexOf('\t');
			merged.add(tab > 0 && accepted.containsKey(l.substring(0, tab)) ? accepted.get(l.substring(0, tab)) : l);
		}
		return merged;
	}

	static List<String> check(Path ser, Row row, List<String> expected) {

		Object o;
		try (InputStream in = Files.newInputStream(ser); ObjectInputStream ois = new ObjectInputStream(in)) {
			o = ois.readObject();
		} catch (Throwable t) {
			return List.of("the baseline cannot deserialize it: " + t);
		}
		List<String> problems = new ArrayList<>();
		if (!o.getClass().getName().equals(row.className())) {
			problems.add("read a " + o.getClass().getName() + ", manifest says " + row.className());
		}
		try {
			problems.addAll(RpcWireDescriber.compare(expected, RpcWireDescriber.describe(o)));
		} catch (Throwable t) {
			problems.add("the baseline read it, but failed decoding it: " + t);
		}
		return problems;
	}

	static List<Row> readManifest(List<String> lines) {
		List<Row> rows = new ArrayList<>();
		boolean header = true;
		for (String l : lines) {
			if (l.isBlank() || l.startsWith("#")) continue;
			if (header) {
				header = false;
				continue;
			}
			String[] f = l.split("\t", -1);
			if (f.length != 5) throw new IllegalStateException("malformed manifest line: " + l);
			rows.add(new Row(f[0], f[1], f[2], f[3], f[4]));
		}
		return rows;
	}

	static Map<String, Row> byName(List<Row> rows) {
		Map<String, Row> m = new LinkedHashMap<>();
		rows.forEach(r -> m.put(r.name(), r));
		return m;
	}

	private static String where(String className) {
		try {
			CodeSource cs = Class.forName(className).getProtectionDomain().getCodeSource();
			return cs == null ? "?" : cs.getLocation().toString();
		} catch (Throwable t) {
			return "(" + className + " not found)";
		}
	}
}
