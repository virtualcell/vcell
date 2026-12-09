package cbit.vcell.message.rpcwire;

import static org.junit.jupiter.api.Assertions.fail;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import cbit.vcell.message.RpcMethodAllowlist;
import cbit.vcell.message.rpcwire.RpcWireClosure.Entry;
import cbit.vcell.message.rpcwire.RpcWireClosure.Kind;

/**
 * The RPC wire-compatibility gate (core tier). Desktops from the 2027-01-05 release on keep talking to newer
 * servers over Java serialization, so a server release must not silently change any class a live RPC call puts on
 * the wire. This test walks that closure ({@link RpcWireClosure}, configured by {@link RpcWireConfig}) and holds it
 * to golden files in {@code src/test/resources/rpc-wire/}:
 * <ul>
 * <li>serial-uids.tsv: every class in the closure, its kind and serialVersionUID (new or departed classes fail);</li>
 * <li>serial-fields.tsv: each descriptor's serialized fields and custom-serialization hooks;</li>
 * <li>enum-constants.tsv: the constants of each enum on the wire, in order;</li>
 * <li>open-types.tsv: the implementors each open type (interface, abstract or subclassed class) expands to;</li>
 * <li>pre-pin-uids.tsv: the UIDs the pinned classes computed before they were pinned (never regenerated).</li>
 * </ul>
 * Policy and how to accept a change: docs/rpc-wire-compatibility.md. Regenerate with {@code -Drpc.wire.update=true}.
 */
@Tag("Fast")
public class RpcWireCompatibilityTest {

	static final String UPDATE_PROPERTY = "rpc.wire.update";
	static final String DIR = "rpc-wire/";
	static final String UIDS = "serial-uids.tsv";
	static final String FIELDS = "serial-fields.tsv";
	static final String ENUMS = "enum-constants.tsv";
	static final String OPEN = "open-types.tsv";
	static final String PRE_PIN = "pre-pin-uids.tsv";

	static final String REGENERATE = "mvn test -pl vcell-server -am -Dgroups=Fast -Dtest=RpcWireCompatibilityTest"
			+ " -Dsurefire.failIfNoSpecifiedTests=false -D" + UPDATE_PROPERTY + "=true";

	static final String POLICY = "\n\nPOLICY (docs/rpc-wire-compatibility.md): desktops from the 2027-01-05 baseline on talk to newer"
			+ " servers through Java serialization of these classes, using their own copy of the code. A server release may only"
			+ " make wire changes that are safe for them (adding a field, adding a method) unless it ships with a forced desktop"
			+ " update (raise VCELL_CLIENT_MINIMUM_VERSION). Renaming, removing or retyping a field, a new class, subclass or enum"
			+ " constant on the wire, moving or renaming a class, and changing a custom serialized format all need the forced update."
			+ "\nTO ACCEPT a deliberate change: classify it against the policy, regenerate the golden files with\n    " + REGENERATE
			+ "\nand commit the diff under vcell-server/src/test/resources/rpc-wire/ with the change, naming its category in the PR."
			+ " The reviewer approves that diff against the policy; a breaking change also needs the VCELL_CLIENT_MINIMUM_VERSION"
			+ " bump scheduled for its release.";

	static RpcWireClosure closure;
	static boolean update;
	static Map<String, String> uids, fields, enums, open;

	@BeforeAll
	static void walk() throws Exception {
		update = Boolean.getBoolean(UPDATE_PROPERTY);
		long t0 = System.currentTimeMillis();
		closure = new RpcWireClosure(RpcWireCompatibilityTest.class.getClassLoader()).build();
		System.out.println("RPC wire closure: " + closure.classes.size() + " classes, " + closure.scannedCount() + " scanned, "
				+ (System.currentTimeMillis() - t0) + " ms");
		uids = new TreeMap<>();
		fields = new TreeMap<>();
		enums = new TreeMap<>();
		open = new TreeMap<>();
		for (Entry e : closure.classes.values()) {
			uids.put(e.c.getName(), e.kind.label() + "\t" + (e.kind.hasDescriptor() ? Long.toString(RpcWireClosure.streamUid(e.c)) : "-"));
			if (e.kind.hasDescriptor()) {
				fields.put(e.c.getName(), RpcWireClosure.serialFields(e.c) + "\t" + RpcWireClosure.serialMarkers(e.c));
			}
			if (e.kind == Kind.ENUM) enums.put(e.c.getName(), RpcWireClosure.enumConstants(e.c));
		}
		closure.openTypes.forEach((t, impls) -> open.put(t, impls.isEmpty() ? "-" : String.join(",", impls)));
		if (update) {
			Path dir = Paths.get(System.getProperty("basedir", System.getProperty("user.dir")), "src/test/resources", DIR);
			if (!Files.isDirectory(dir)) throw new IllegalStateException("golden directory not found: " + dir);
			write(dir.resolve(UIDS), "class\tkind\tserialVersionUID", uids);
			write(dir.resolve(FIELDS), "class\tserialized fields (name:type, stream order)\tcustom serialization hooks", fields);
			write(dir.resolve(ENUMS), "enum\tconstants in declaration order", enums);
			write(dir.resolve(OPEN), "open type\tconcrete serializable implementors the walk expands it to", open);
			System.out.println("RPC wire golden files rewritten in " + dir + " (" + uids.size() + " classes). Review the diff against"
					+ " docs/rpc-wire-compatibility.md before committing it.");
		}
	}

	// ---------------------------------------------------------------- (a) the configuration

	/** The live methods are real, allowlisted and sent by the proxies; every proxy method is classified. */
	@Test
	public void theLiveMethodsAreAllowlistedAndEveryProxyMethodIsClassified() throws Exception {
		List<String> problems = new ArrayList<>(closure.configProblems);
		if (closure.scannedCount() < 3000) {
			problems.add("only " + closure.scannedCount() + " classes scanned for open-type implementors; check RpcWireConfig.SCAN_ANCHORS");
		}
		Map<String, Set<String>> allowlist = Map.of(RpcWireConfig.DATA_IMPL, RpcMethodAllowlist.DATA,
				RpcWireConfig.DB_IMPL, RpcMethodAllowlist.DB, RpcWireConfig.SIM_IMPL, RpcMethodAllowlist.DISPATCH);
		for (Map.Entry<String, List<String>> e : new TreeMap<>(RpcWireConfig.LIVE_METHODS).entrySet()) {
			String impl = e.getKey();
			String proxy = RpcWireConfig.PROXY_FOR_IMPL.get(impl);
			Set<String> proxyMethods = publicMethods(Class.forName(proxy));
			Set<String> notLive = RpcWireConfig.PROXY_METHODS_NOT_LIVE.get(proxy);
			for (String n : e.getValue()) {
				if (!allowlist.get(impl).contains(n)) problems.add("live method " + n + " is not on RpcMethodAllowlist for " + impl);
				if (!proxyMethods.contains(n)) problems.add("live method " + n + " is not a public method of " + proxy);
				if (notLive.contains(n)) problems.add(n + " is in both LIVE_METHODS and PROXY_METHODS_NOT_LIVE");
			}
			for (String n : proxyMethods) {
				if (!e.getValue().contains(n) && !notLive.contains(n)) {
					problems.add(proxy + "." + n + " is a new proxy method: add it to RpcWireConfig.LIVE_METHODS if a current desktop"
							+ " calls it over RPC (its types then join the gated closure), otherwise to PROXY_METHODS_NOT_LIVE");
				}
			}
			for (String n : notLive) {
				if (!proxyMethods.contains(n)) problems.add("PROXY_METHODS_NOT_LIVE names " + n + ", which " + proxy + " no longer has");
			}
		}
		for (String site : closure.unboundedSites.keySet()) {
			if (!RpcWireConfig.UNBOUNDED_SITES.containsKey(site)) {
				problems.add("unbounded site " + site + " (declared Object, Serializable, Number or a raw collection; reached by "
						+ closure.unboundedSites.get(site) + ") has no entry in RpcWireConfig.UNBOUNDED_SITES: list what a live"
						+ " call actually puts there, or give the field a precise type");
			}
		}
		for (String site : RpcWireConfig.UNBOUNDED_SITES.keySet()) {
			if (!closure.unboundedSites.containsKey(site)) problems.add("RpcWireConfig.UNBOUNDED_SITES entry " + site + " is no longer reached; remove it");
		}
		report("the gate's configuration (RpcWireConfig) is out of date", problems,
				"Fix RpcWireConfig; then, if the closure changes, regenerate the golden files and review the diff.");
	}

	// ---------------------------------------------------------------- (b) pins

	@Test
	public void everyVcellClassOnTheWirePinsItsSerialVersionUID() {
		List<String> problems = new ArrayList<>();
		for (Entry e : closure.classes.values()) {
			if ((e.kind == Kind.CLASS || e.kind == Kind.ABSTRACT) && RpcWireClosure.declaredSuid(e.c) == null) {
				problems.add(e.c.getName() + ": add  private static final long serialVersionUID = " + RpcWireClosure.streamUid(e.c)
						+ "L;  (its current computed value, so the wire stays as it is)   reached by " + e.firstPath);
			}
		}
		report("classes on the RPC wire without an explicit serialVersionUID", problems,
				"Without a pin, almost any edit (a new method, a lambda, a changed modifier) changes the computed UID and every"
						+ " deployed desktop then fails with InvalidClassException. Pin the value shown, which is what the class computes"
						+ " now, never a fresh number. If the class is new on the wire, the new-class check below applies too.");
	}

	// ---------------------------------------------------------------- (c) UIDs

	@Test
	public void serialVersionUIDsMatchTheGoldenFile() throws IOException {
		Map<String, String> golden = golden(UIDS, uids);
		List<String> problems = new ArrayList<>();
		for (String c : uids.keySet()) {
			if (!golden.containsKey(c)) continue; // new classes: see theClosureHasNoNewOrDepartedClasses
			String g = golden.get(c).split("\t")[1];
			String now = uids.get(c).split("\t")[1];
			if (!g.equals(now)) problems.add(c + ": serialVersionUID " + now + ", golden " + g);
		}
		report("serialVersionUIDs changed", problems,
				"A deployed desktop with the golden UID cannot read the new class (InvalidClassException), and the other way round."
						+ " Restore the golden value unless this is a deliberate, forced-update break.");
	}

	// ---------------------------------------------------------------- (d) fields

	@Test
	public void serializedFieldsMatchTheGoldenFile() throws IOException {
		Map<String, String> golden = golden(FIELDS, fields);
		List<String> problems = new ArrayList<>();
		for (String c : fields.keySet()) {
			if (!golden.containsKey(c)) continue;
			String[] g = golden.get(c).split("\t");
			String[] now = fields.get(c).split("\t");
			Set<String> gf = words(g[0]);
			Set<String> nf = words(now[0]);
			Set<String> added = new TreeSet<>(nf);
			added.removeAll(gf);
			Set<String> removed = new TreeSet<>(gf);
			removed.removeAll(nf);
			if (!added.isEmpty() || !removed.isEmpty()) {
				String verdict = removed.isEmpty() ? "ADDED ONLY (safe: old desktops skip it, and read it as its default when it is absent)"
						: "REMOVED/RENAMED/RETYPED (breaking: the value is lost, or the stream cannot be read)";
				problems.add(c + ": " + verdict + (added.isEmpty() ? "" : "  added=" + added) + (removed.isEmpty() ? "" : "  removed=" + removed));
			}
			if (!g[1].equals(now[1])) {
				problems.add(c + ": custom serialization hooks changed from [" + g[1] + "] to [" + now[1]
						+ "] (breaking unless the stream format is byte-compatible)");
			}
		}
		report("serialized fields changed", problems,
				"A pinned UID keeps the class readable, but Java then matches fields by name and type: a renamed field arrives as"
						+ " null/0 on the other side (silent data loss, as 51eb1bba23 would have done to RowColumnResultSet), and a retyped"
						+ " one fails the read. Adding a field is safe if both sides tolerate it being absent.");
	}

	// ---------------------------------------------------------------- (e) new classes

	@Test
	public void theClosureHasNoNewOrDepartedClasses() throws IOException {
		Map<String, String> golden = golden(UIDS, uids);
		List<String> problems = new ArrayList<>();
		for (String c : uids.keySet()) {
			if (!golden.containsKey(c)) {
				problems.add("NEW on the wire: " + c + " (" + uids.get(c).split("\t")[0] + ")   reached by " + closure.classes.get(c).firstPath);
			} else if (!golden.get(c).split("\t")[0].equals(uids.get(c).split("\t")[0])) {
				problems.add("KIND changed: " + c + " " + golden.get(c).split("\t")[0] + " -> " + uids.get(c).split("\t")[0]);
			}
		}
		for (String c : golden.keySet()) {
			if (!uids.containsKey(c)) problems.add("LEFT the wire (renamed, moved, deleted, or no longer reachable): " + c);
		}
		report("the set of classes on the RPC wire changed", problems,
				"A deployed desktop that receives a class it does not have fails with ClassNotFoundException, and a class that was"
						+ " moved or renamed is a new class to it. A class that merely stopped being reachable is harmless, but check that no"
						+ " live call can still send it. New VCell classes must also be pinned.");
	}

	// ---------------------------------------------------------------- (f) enums

	@Test
	public void enumConstantsMatchTheGoldenFile() throws IOException {
		Map<String, String> golden = golden(ENUMS, enums);
		List<String> problems = new ArrayList<>();
		for (String c : enums.keySet()) {
			if (!golden.containsKey(c)) continue;
			List<String> g = Arrays.asList(golden.get(c).split(","));
			List<String> now = Arrays.asList(enums.get(c).split(","));
			if (g.equals(now)) continue;
			Set<String> added = new LinkedHashSet<>(now);
			g.forEach(added::remove);
			Set<String> removed = new LinkedHashSet<>(g);
			now.forEach(removed::remove);
			problems.add(c + ":" + (added.isEmpty() ? "" : " ADDED " + added + " (an old desktop that receives it fails to read the response)")
					+ (removed.isEmpty() ? "" : " REMOVED " + removed + " (the server fails to read a request that sends it)")
					+ (added.isEmpty() && removed.isEmpty() ? " REORDERED " + g + " -> " + now
							+ " (serialization goes by name, but anything keyed on ordinal() changes meaning)" : ""));
		}
		report("enum constants on the RPC wire changed", problems,
				"Enums are serialized by constant name, and their serialVersionUID is ignored, so pinning cannot protect them.");
	}

	// ---------------------------------------------------------------- open types

	@Test
	public void openTypesHaveNoNewImplementors() throws IOException {
		Map<String, String> golden = golden(OPEN, open);
		List<String> problems = new ArrayList<>();
		for (String t : open.keySet()) {
			if (!golden.containsKey(t)) {
				problems.add("NEW open type on the wire: " + t + " expands to " + open.get(t));
				continue;
			}
			Set<String> g = new TreeSet<>(Arrays.asList(golden.get(t).split(",")));
			Set<String> now = new TreeSet<>(Arrays.asList(open.get(t).split(",")));
			Set<String> added = new TreeSet<>(now);
			added.removeAll(g);
			Set<String> removed = new TreeSet<>(g);
			removed.removeAll(now);
			if (!added.isEmpty()) problems.add(t + ": NEW implementor(s) " + added);
			if (!removed.isEmpty()) problems.add(t + ": implementor(s) gone " + removed);
		}
		for (String t : golden.keySet()) {
			if (!open.containsKey(t)) problems.add("open type no longer on the wire: " + t);
		}
		report("implementors of an open type on the RPC wire changed", problems,
				"Where a field or parameter is declared as an interface, an abstract class or a subclassed class, any serializable"
						+ " implementor can be sent. A new one is a new class to deployed desktops (ClassNotFoundException if it is ever"
						+ " sent). If it can never travel in a live call, make the declared type narrower or the class non-Serializable.");
	}

	// ---------------------------------------------------------------- the pins did not move the wire

	/** Each pin added for the 2027-01-05 baseline holds the value the class computed before it was pinned. */
	@Test
	public void thePinsHoldThePrePinComputedValues() throws IOException {
		Map<String, String> prePin = read(PRE_PIN);
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, String> e : prePin.entrySet()) {
			try {
				String declared = RpcWireClosure.declaredSuid(Class.forName(e.getKey(), false, getClass().getClassLoader()));
				if (!e.getValue().equals(declared)) {
					problems.add(e.getKey() + ": declares " + declared + ", but computed " + e.getValue() + " before it was pinned");
				}
			} catch (ClassNotFoundException ex) {
				problems.add(e.getKey() + ": class not found (moved or renamed: a new class to deployed desktops)");
			}
		}
		if (prePin.size() < 220) problems.add("pre-pin-uids.tsv lost entries: " + prePin.size() + " < 220");
		report("a pinned serialVersionUID differs from the value the class had on the wire before the pin", problems,
				"These values are what deployed desktops compute for the classes. pre-pin-uids.tsv is a historical record and is"
						+ " not regenerated; restore the declared value.");
	}

	// ---------------------------------------------------------------- helpers

	private static void report(String what, List<String> problems, String why) {
		if (problems.isEmpty()) return;
		StringBuilder b = new StringBuilder("RPC wire-compatibility gate: ").append(what).append(" (").append(problems.size()).append(")\n");
		problems.forEach(p -> b.append("  - ").append(p).append('\n'));
		b.append('\n').append(why).append(POLICY);
		fail(b.toString());
	}

	private static Set<String> publicMethods(Class<?> proxy) {
		Set<String> s = new TreeSet<>();
		for (Method m : proxy.getDeclaredMethods()) {
			if (Modifier.isPublic(m.getModifiers()) && !Modifier.isStatic(m.getModifiers()) && !m.isSynthetic()) s.add(m.getName());
		}
		return s;
	}

	private static Set<String> words(String s) {
		return s.equals("-") ? new TreeSet<>() : new TreeSet<>(Arrays.asList(s.split(" ")));
	}

	private static Map<String, String> golden(String name, Map<String, String> computed) throws IOException {
		return update ? computed : read(name);
	}

	/** key = first column, value = the rest of the line; '#' lines and the header row are skipped */
	static Map<String, String> read(String name) throws IOException {
		Map<String, String> m = new TreeMap<>();
		try (InputStream in = RpcWireCompatibilityTest.class.getClassLoader().getResourceAsStream(DIR + name)) {
			if (in == null) throw new IllegalStateException("golden file " + DIR + name + " is missing; create it with " + REGENERATE);
			BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			boolean header = true;
			for (String line; (line = r.readLine()) != null; ) {
				if (line.startsWith("#") || line.isBlank()) continue;
				if (header) {
					header = false;
					continue;
				}
				int tab = line.indexOf('\t');
				m.put(line.substring(0, tab), line.substring(tab + 1));
			}
		}
		return m;
	}

	private static void write(Path file, String header, Map<String, String> rows) throws IOException {
		List<String> lines = new ArrayList<>();
		lines.add("# RPC wire-compatibility golden file, generated by RpcWireCompatibilityTest; policy: docs/rpc-wire-compatibility.md");
		lines.add("# Do not edit by hand. Regenerate with: " + REGENERATE);
		lines.add(header);
		rows.forEach((k, v) -> lines.add(k + "\t" + v));
		Files.write(file, lines, StandardCharsets.UTF_8);
	}
}
