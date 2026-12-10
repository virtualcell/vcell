package cbit.vcell.message.rpcwire;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Turns a deserialized object graph into a canonical, line-per-value description ({@code path<TAB>value}), so
 * that what one side of the RPC wire reads can be compared with what the other side reads. Strong tier of the
 * RPC wire-compatibility policy (docs/rpc-wire-compatibility.md).
 * <p>
 * <b>This class uses the JDK only, on purpose.</b> The reverse check ({@link RpcWireReverseCheck}) compiles it
 * against the RELEASED baseline jars and runs it in a JVM that has nothing else on its classpath, so it must not
 * import any VCell class; it reaches VCell objects by reflection, by class and method name.
 * <p>
 * The description of a VCell object is its class name, then the values its {@link #SPECS probes} return (zero-arg
 * getters, run first because they inflate the custom stream formats), then its fields, walking the superclass
 * chain: the serialized (non-static, non-transient) fields by default, or as the class's spec says. JDK values are
 * rendered by value; maps and sets are sorted, so hash order does not matter; a repeated reference is written as
 * {@code @<path of first visit>}.
 */
public final class RpcWireDescriber {

	private RpcWireDescriber() { }

	/**
	 * How to describe a class whose serialized fields do not say what a reader sees.
	 *
	 * @param probes         public zero-arg methods whose results are recorded, as {@code name()}. {@code !name} is invoked
	 *                       but not recorded (to inflate a lazily decoded format); {@code name[countProbe]} is invoked with
	 *                       each int from 0 to the value of zero-arg {@code countProbe} minus one.
	 * @param fields         {@code SERIAL} (default serialization's fields), {@code NONE}, or {@code ALL} (transient ones too:
	 *                       for classes whose real state is transient and rebuilt from a custom stream format)
	 * @param skip           fields left out (raw encodings described through a probe instead)
	 */
	record Spec(List<String> probes, FieldMode fields, Set<String> skip) { }

	enum FieldMode { SERIAL, NONE, ALL }

	static final Map<String, Spec> SPECS = new LinkedHashMap<>();

	static {
		// custom writeObject/readObject: the stream holds a compressed serialized Object[]; the getters inflate it
		SPECS.put("cbit.vcell.simdata.SimDataBlock", new Spec(List.of("getPDEDataInfo", "getVariableType", "getData"), FieldMode.NONE, Set.of()));
		SPECS.put("org.vcell.util.BigString", new Spec(List.of("toString"), FieldMode.NONE, Set.of()));
		// CartesianMesh and its subclasses: inflate (polymorphic), then compare the whole decoded state
		SPECS.put("cbit.vcell.solvers.CartesianMesh", new Spec(List.of("!getSizeX"), FieldMode.ALL, Set.of("compressedBytes")));
		SPECS.put("cbit.vcell.solvers.CartesianMeshChombo", new Spec(List.of(), FieldMode.ALL, Set.of()));
		SPECS.put("cbit.vcell.solvers.CartesianMeshMovingBoundary", new Spec(List.of(), FieldMode.ALL, Set.of()));
		// the export's spatial selections travel as Java-serialized byte arrays inside the stream
		SPECS.put("cbit.vcell.export.server.GeometrySpecs", new Spec(List.of("getSelections"), FieldMode.SERIAL, Set.of("serializedSelections")));
		// function columns are not stored: a reader evaluates them from the data columns, so record what it gets
		SPECS.put("cbit.vcell.math.RowColumnResultSet", new Spec(
				List.of("getColumnDescriptions", "getRowCount", "extractColumn[getColumnDescriptionsCount]"), FieldMode.SERIAL, Set.of()));
		// an Expression travels as its parse tree plus its string; record what the reader prints from the tree
		SPECS.put("cbit.vcell.parser.Expression", new Spec(List.of("infix"), FieldMode.SERIAL, Set.of()));
	}

	private static final int MAX_DEPTH = 200;

	/** Containers with more elements than this are described by digests per relative path (see Walk.elements). */
	static final int AGGREGATE_ABOVE = 128;

	private static final Object NULL = new Object();

	private static Object nullable(Object o) {
		return o == null ? NULL : o;
	}

	private static Object unwrap(Object o) {
		return o == NULL ? null : o;
	}

	public static List<String> describe(Object root) {
		List<String> out = new ArrayList<>();
		new Walk(out).value("$", root, 0);
		return out;
	}

	private static final class Walk {
		List<String> out;
		final IdentityHashMap<Object, String> seen = new IdentityHashMap<>();

		Walk(List<String> out) {
			this.out = out;
		}

		void line(String path, String value) {
			out.add(path + "\t" + value);
		}

		void value(String path, Object v, int depth) {
			if (depth > MAX_DEPTH) throw new IllegalStateException("object graph deeper than " + MAX_DEPTH + " at " + path);
			if (v == null) {
				line(path, "null");
				return;
			}
			String scalar = scalar(v);
			if (scalar != null) {
				line(path, scalar);
				return;
			}
			String first = seen.get(v);
			if (first != null) {
				line(path, "@" + first);
				return;
			}
			seen.put(v, path);
			Class<?> c = v.getClass();
			if (c.isArray()) {
				int n = Array.getLength(v);
				line(path, c.getComponentType().getName() + "[" + n + "]");
				List<Map.Entry<String, Object>> elements = new ArrayList<>();
				for (int i = 0; i < n; i++) elements.add(Map.entry("[" + i + "]", nullable(Array.get(v, i))));
				elements(path, elements, "[*]", depth);
			} else if (v instanceof Map<?, ?> m) {
				line(path, c.getName() + " size " + m.size());
				TreeMap<String, Object> sorted = new TreeMap<>();
				for (Map.Entry<?, ?> e : m.entrySet()) sorted.put(key(e.getKey()), nullable(e.getValue()));
				List<Map.Entry<String, Object>> elements = new ArrayList<>();
				sorted.forEach((k, e) -> elements.add(Map.entry("{" + k + "}", e)));
				elements(path, elements, "{*}", depth);
			} else if (v instanceof Set<?> s) {
				line(path, c.getName() + " size " + s.size());
				TreeMap<String, Object> sorted = new TreeMap<>();
				for (Object e : s) sorted.put(key(e), nullable(e));
				List<Map.Entry<String, Object>> elements = new ArrayList<>();
				sorted.forEach((k, e) -> elements.add(Map.entry("{" + k + "}", e)));
				elements(path, elements, "{*}", depth);
			} else if (v instanceof Collection<?> col) {
				line(path, c.getName() + " size " + col.size());
				List<Map.Entry<String, Object>> elements = new ArrayList<>();
				int i = 0;
				for (Object e : col) elements.add(Map.entry("[" + i++ + "]", nullable(e)));
				elements(path, elements, "[*]", depth);
			} else if (v instanceof java.util.Date d) {
				// epoch milliseconds: Date.toString() depends on the JVM's time zone
				line(path, c.getName() + " " + d.getTime());
			} else if (c.getName().startsWith("java.") || c.getName().startsWith("javax.")) {
				line(path, c.getName() + " " + v);
			} else {
				object(path, v, c, depth);
			}
		}

		/**
		 * The elements of a container, each under {@code path + suffix}. Up to {@link #AGGREGATE_ABOVE} elements are
		 * described one by one; beyond that (a 3D mesh has thousands) each relative path ({@code [*].x}) gets one line with
		 * a digest of its values across all elements, in order. That keeps the description small while still catching a
		 * changed value, and keeps the subset rule of {@link #compare}: a field added to the element class is a new path.
		 */
		void elements(String path, List<Map.Entry<String, Object>> elements, String star, int depth) {
			if (elements.size() <= AGGREGATE_ABOVE) {
				for (Map.Entry<String, Object> e : elements) value(path + e.getKey(), unwrap(e.getValue()), depth + 1);
				return;
			}
			List<String> saved = out;
			TreeMap<String, MessageDigest> digests = new TreeMap<>();
			TreeMap<String, Integer> counts = new TreeMap<>();
			try {
				for (Map.Entry<String, Object> e : elements) {
					String prefix = path + e.getKey();
					out = new ArrayList<>();
					value(prefix, unwrap(e.getValue()), depth + 1);
					for (String l : out) {
						int tab = l.indexOf('\t');
						String rel = path + star + l.substring(prefix.length(), tab);
						digests.computeIfAbsent(rel, k -> sha256()).update((e.getKey() + "=" + l.substring(tab + 1) + "\n").getBytes(StandardCharsets.UTF_8));
						counts.merge(rel, 1, Integer::sum);
					}
				}
			} finally {
				out = saved;
			}
			digests.forEach((rel, d) -> line(rel, "digest of " + counts.get(rel) + " values sha256=" + hex(d.digest())));
		}

		void object(String path, Object v, Class<?> c, int depth) {
			line(path, c.getName());
			List<Class<?>> chain = new ArrayList<>();
			for (Class<?> k = c; k != null && k != Object.class && !k.getName().startsWith("java."); k = k.getSuperclass()) chain.add(k);
			// probes first: they inflate lazily decoded state that the fields below then show
			for (Class<?> k : chain) {
				Spec spec = SPECS.get(k.getName());
				if (spec == null) continue;
				for (String p : spec.probes()) probe(path, v, p, depth);
			}
			for (Class<?> k : chain) {
				Spec spec = SPECS.get(k.getName());
				FieldMode mode = spec == null ? FieldMode.SERIAL : spec.fields();
				if (mode == FieldMode.NONE) continue;
				for (Field f : k.getDeclaredFields()) {
					int mod = f.getModifiers();
					if (Modifier.isStatic(mod) || f.isSynthetic()) continue;
					if (Modifier.isTransient(mod) && mode != FieldMode.ALL) continue;
					if (spec != null && spec.skip().contains(f.getName())) continue;
					Object fv;
					try {
						f.setAccessible(true);
						fv = f.get(v);
					} catch (ReflectiveOperationException | RuntimeException e) {
						line(path + "." + f.getName(), "UNREADABLE " + e.getClass().getName());
						continue;
					}
					value(path + "." + f.getName(), fv, depth + 1);
				}
			}
		}

		void probe(String path, Object v, String probe, int depth) {
			boolean record = !probe.startsWith("!");
			String p = record ? probe : probe.substring(1);
			int bracket = p.indexOf('[');
			try {
				if (bracket < 0) {
					Object r = invoke(v, p);
					if (record) value(path + "." + p + "()", r, depth + 1);
				} else {
					String name = p.substring(0, bracket);
					String countProbe = p.substring(bracket + 1, p.length() - 1);
					int n = ((Number) invoke(v, countProbe)).intValue();
					for (int i = 0; i < n; i++) {
						Object r;
						try {
							r = invoke(v, name, i);
						} catch (ProbeFailure e) {
							r = "THREW " + e.getCause().getClass().getName();
						}
						if (record) value(path + "." + name + "(" + i + ")", r, depth + 1);
					}
				}
			} catch (ProbeFailure e) {
				line(path + "." + p + "()", "THREW " + e.getCause().getClass().getName());
			}
		}
	}

	private static final class ProbeFailure extends Exception {
		ProbeFailure(Throwable cause) {
			super(cause);
		}
	}

	private static Object invoke(Object target, String name, Object... args) throws ProbeFailure {
		Method m = null;
		for (Class<?> k = target.getClass(); k != null && m == null; k = k.getSuperclass()) {
			for (Method cand : k.getDeclaredMethods()) {
				if (cand.getName().equals(name) && cand.getParameterCount() == args.length && Modifier.isPublic(cand.getModifiers())
						&& !Modifier.isStatic(cand.getModifiers()) && (args.length == 0 || cand.getParameterTypes()[0] == int.class)) {
					m = cand;
					break;
				}
			}
		}
		if (m == null) {
			throw new IllegalStateException("probe method " + name + "(" + (args.length == 0 ? "" : "int") + ") not found on "
					+ target.getClass().getName() + " (renamed or removed? update RpcWireDescriber.SPECS)");
		}
		try {
			m.setAccessible(true);
			return m.invoke(target, args);
		} catch (java.lang.reflect.InvocationTargetException e) {
			throw new ProbeFailure(e.getCause());
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The rendering of a value with no inner structure worth walking, or null. */
	private static String scalar(Object v) {
		if (v instanceof String s) return "\"" + escape(s) + "\"";
		if (v instanceof Double || v instanceof Float || v instanceof Long || v instanceof Integer || v instanceof Short
				|| v instanceof Byte || v instanceof Boolean || v instanceof Character || v instanceof BigDecimal || v instanceof BigInteger) {
			return v.getClass().getSimpleName() + " " + v;
		}
		if (v instanceof Enum<?> e) return "enum " + e.getDeclaringClass().getName() + "." + e.name();
		if (v instanceof BitSet b) return "BitSet " + b;
		if (v instanceof byte[] b) return "byte[" + b.length + "] sha256=" + sha256(b);
		if (v instanceof double[] a) return "double[" + a.length + "] " + Arrays.toString(a);
		if (v instanceof float[] a) return "float[" + a.length + "] " + Arrays.toString(a);
		if (v instanceof int[] a) return "int[" + a.length + "] " + Arrays.toString(a);
		if (v instanceof long[] a) return "long[" + a.length + "] " + Arrays.toString(a);
		if (v instanceof short[] a) return "short[" + a.length + "] " + Arrays.toString(a);
		if (v instanceof boolean[] a) return "boolean[" + a.length + "] " + Arrays.toString(a);
		if (v instanceof char[] a) return "char[" + a.length + "] \"" + escape(new String(a)) + "\"";
		return null;
	}

	/** A sort key for a map key or set element: its scalar form, or its full description joined. */
	private static String key(Object k) {
		if (k == null) return "null";
		String s = scalar(k);
		if (s != null) return s;
		return String.join(" | ", describe(k)).replace('\t', '=');
	}

	private static String escape(String s) {
		StringBuilder b = new StringBuilder();
		for (char ch : s.toCharArray()) {
			switch (ch) {
				case '\\' -> b.append("\\\\");
				case '\t' -> b.append("\\t");
				case '\n' -> b.append("\\n");
				case '\r' -> b.append("\\r");
				case '"' -> b.append("\\\"");
				default -> {
					if (ch < 0x20 || ch > 0x7e) b.append(String.format("\\u%04x", (int) ch));
					else b.append(ch);
				}
			}
		}
		return b.toString();
	}

	private static String sha256(byte[] b) {
		return hex(sha256().digest(b));
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String hex(byte[] d) {
		StringBuilder s = new StringBuilder();
		for (byte x : d) s.append(String.format("%02x", x));
		return s.toString();
	}

	// ---------------------------------------------------------------- comparison

	/**
	 * Compares what a reader saw ({@code actual}) with the expected description. Every expected path must be present
	 * with the same value; paths only in {@code actual} are ignored, because a field the expected side did not have is an
	 * added field, which the policy allows (the core tier's field-list gate reports additions). Returns the differences,
	 * empty when they agree.
	 */
	public static List<String> compare(List<String> expected, List<String> actual) {
		Map<String, String> act = toMap(actual);
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, String> e : toMap(expected).entrySet()) {
			String a = act.get(e.getKey());
			if (a == null) {
				problems.add(e.getKey() + ": MISSING (expected " + clip(e.getValue()) + ")");
			} else if (!a.equals(e.getValue())) {
				problems.add(e.getKey() + ": expected " + clip(e.getValue()) + " but read " + clip(a));
			}
		}
		return problems;
	}

	private static Map<String, String> toMap(List<String> lines) {
		Map<String, String> m = new LinkedHashMap<>();
		for (String l : lines) {
			if (l.isEmpty() || l.startsWith("#")) continue;
			int tab = l.indexOf('\t');
			m.put(l.substring(0, tab), l.substring(tab + 1));
		}
		return m;
	}

	private static String clip(String s) {
		return s.length() <= 160 ? s : s.substring(0, 157) + "...";
	}

	static byte[] utf8(List<String> lines) {
		return (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8);
	}
}
