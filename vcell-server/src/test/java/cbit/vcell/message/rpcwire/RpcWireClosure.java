package cbit.vcell.message.rpcwire;

import java.io.Externalizable;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The Java-serialization closure of the live RPC methods: every class whose stream descriptor a live call can put
 * on the wire, found by walking parameter, return and serializable field types from {@link RpcWireConfig}'s roots.
 *
 * Open types (interfaces, abstract classes, and VCell classes with serializable subclasses) are expanded to every
 * concrete serializable implementor found in the scanned modules; the expansions are reported so the test can hold
 * them to a golden list. Unbounded sites (Object, Serializable, raw collections, ...) are expanded only as
 * {@link RpcWireConfig#UNBOUNDED_SITES} says. Declared exceptions are not walked: vcell-api's RpcRestlet answers a
 * failed call to the desktop with text, except ServerRejectedSaveException from the save calls, which are not live.
 * Deterministic: everything is visited in sorted order.
 */
final class RpcWireClosure {

	enum Kind {
		CLASS, ABSTRACT, ENUM, INTERFACE, NOT_SERIALIZABLE, JDK, THIRD_PARTY;

		String label() { return name().toLowerCase().replace('_', '-'); }

		boolean hasDescriptor() { return this == CLASS || this == ABSTRACT || this == THIRD_PARTY; }
	}

	static final class Entry {
		final Class<?> c;
		final Kind kind;
		final String firstPath;

		Entry(Class<?> c, Kind kind, String firstPath) {
			this.c = c;
			this.kind = kind;
			this.firstPath = firstPath;
		}
	}

	private static final Set<String> UNBOUNDED = Set.of("java.lang.Object", "java.io.Serializable", "java.lang.Comparable",
			"java.lang.Cloneable", "java.lang.Number", "java.lang.CharSequence", "java.lang.Iterable");

	private final ClassLoader loader;
	private final List<Class<?>> scanned = new ArrayList<>();
	private final Map<Class<?>, List<Class<?>>> subtypeCache = new HashMap<>();
	private final Set<String> walked = new HashSet<>();

	/** every class in the closure, by name */
	final Map<String, Entry> classes = new TreeMap<>();
	/** open type -> the implementors the walk expanded it to */
	final Map<String, Set<String>> openTypes = new TreeMap<>();
	/** unbounded site -> path where first met; configured sites are in here too */
	final Map<String, String> unboundedSites = new TreeMap<>();
	/** configured cuts the walk actually hit */
	final Set<String> cutsHit = new TreeSet<>();
	/** problems with the configuration itself (missing methods, ...) */
	final List<String> configProblems = new ArrayList<>();

	RpcWireClosure(ClassLoader loader) {
		this.loader = loader;
	}

	RpcWireClosure build() throws Exception {
		scan();
		for (String root : RpcWireConfig.ENVELOPE_ROOTS) {
			visit(load(root), Collections.emptyMap(), root, root);
		}
		for (String impl : new TreeSet<>(RpcWireConfig.LIVE_METHODS.keySet())) {
			Class<?> target = load(impl);
			for (String name : new TreeSet<>(RpcWireConfig.LIVE_METHODS.get(impl))) {
				List<Method> methods = new ArrayList<>();
				for (Method m : target.getMethods()) {
					if (m.getName().equals(name) && !m.isBridge() && !m.isSynthetic()) methods.add(m);
				}
				if (methods.isEmpty()) {
					configProblems.add("live method " + impl + "." + name + " is not a public method of " + target.getSimpleName());
				}
				methods.sort(Comparator.comparing(Method::toGenericString));
				for (Method m : methods) {
					String p = target.getSimpleName() + "." + name + "(";
					Type[] gp = m.getGenericParameterTypes();
					for (int k = 0; k < gp.length; k++) {
						visit(gp[k], Collections.emptyMap(), p + "arg" + k + ")", impl + "." + name + "(arg" + k + ")");
					}
					visit(m.getGenericReturnType(), Collections.emptyMap(), p + ")->ret", impl + "." + name + "()->ret");
				}
			}
		}
		return this;
	}

	// ---------------------------------------------------------------- classification

	static boolean isJdk(Class<?> c) {
		String n = c.getName();
		return c.isPrimitive() || n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("jdk.") || n.startsWith("sun.")
				|| n.startsWith("com.sun.");
	}

	static boolean isVcell(Class<?> c) {
		String n = c.getName();
		return RpcWireConfig.VCELL_PREFIXES.stream().anyMatch(n::startsWith);
	}

	static boolean isEnum(Class<?> c) {
		return c.isEnum() || (c.getSuperclass() != null && c.getSuperclass().isEnum());
	}

	static Kind kindOf(Class<?> c) {
		if (isJdk(c)) return Kind.JDK;
		if (isEnum(c)) return Kind.ENUM;
		if (c.isInterface()) return Kind.INTERFACE;
		if (!Serializable.class.isAssignableFrom(c)) return Kind.NOT_SERIALIZABLE;
		if (!isVcell(c)) return Kind.THIRD_PARTY;
		return Modifier.isAbstract(c.getModifiers()) ? Kind.ABSTRACT : Kind.CLASS;
	}

	// ---------------------------------------------------------------- walk

	private void record(Class<?> c, String path) {
		if (isEnum(c) && !c.isEnum()) c = c.getSuperclass(); // constant-specific body: the enum is what is named
		final Class<?> cc = c;
		classes.computeIfAbsent(c.getName(), k -> new Entry(cc, kindOf(cc), path));
	}

	private void unbounded(String site, String path) {
		unboundedSites.putIfAbsent(site, path);
		List<String> expansion = RpcWireConfig.UNBOUNDED_SITES.get(site);
		if (expansion == null) return; // reported by the test
		for (String n : expansion) {
			try {
				visit(load(n), Collections.emptyMap(), path + "=>" + n.substring(n.lastIndexOf('.') + 1), site);
			} catch (ClassNotFoundException e) {
				configProblems.add("UNBOUNDED_SITES expansion " + n + " of " + site + " does not exist");
			}
		}
	}

	private void visit(Type t, Map<TypeVariable<?>, Type> env, String path, String site) {
		if (t == null) return;
		if (t instanceof Class) {
			Class<?> c = (Class<?>) t;
			if (c.isArray()) {
				visit(c.getComponentType(), env, path + "[]", site);
				return;
			}
			if (c.isPrimitive()) return;
			if (c.getTypeParameters().length > 0 && isJdk(c) && !UNBOUNDED.contains(c.getName())) {
				// a raw JDK container (Vector, Hashtable, ...): its contents are not declared
				unbounded(site, path);
			}
			visitClass(c, Collections.emptyMap(), path, site);
		} else if (t instanceof ParameterizedType) {
			ParameterizedType p = (ParameterizedType) t;
			Class<?> raw = (Class<?>) p.getRawType();
			Type[] args = p.getActualTypeArguments();
			Map<TypeVariable<?>, Type> newEnv = new HashMap<>();
			TypeVariable<?>[] tps = raw.getTypeParameters();
			for (int k = 0; k < args.length && k < tps.length; k++) newEnv.put(tps[k], resolve(args[k], env));
			visitClass(raw, newEnv, path, site);
			for (int k = 0; k < args.length; k++) visit(resolve(args[k], env), env, path + "<" + k + ">", site);
		} else if (t instanceof GenericArrayType) {
			visit(resolve(((GenericArrayType) t).getGenericComponentType(), env), env, path + "[]", site);
		} else if (t instanceof WildcardType) {
			for (Type u : ((WildcardType) t).getUpperBounds()) visit(resolve(u, env), env, path, site);
			for (Type u : ((WildcardType) t).getLowerBounds()) visit(resolve(u, env), env, path, site);
		} else if (t instanceof TypeVariable) {
			Type r = env.get(t);
			if (r != null && r != t) {
				visit(r, env, path, site);
				return;
			}
			for (Type u : ((TypeVariable<?>) t).getBounds()) visit(u, env, path, site);
		}
	}

	private static Type resolve(Type t, Map<TypeVariable<?>, Type> env) {
		int guard = 0;
		while (t instanceof TypeVariable && env.containsKey(t) && guard++ < 10) {
			Type n = env.get(t);
			if (n == t) break;
			t = n;
		}
		return t;
	}

	private void visitClass(Class<?> c, Map<TypeVariable<?>, Type> env, String path, String site) {
		String envKey = c.getName() + env.entrySet().stream()
				.map(e -> e.getKey().getName() + "=" + e.getValue().getTypeName()).sorted().collect(Collectors.joining(",", "{", "}"));
		if (!walked.add(envKey)) return;
		record(c, path);
		if (isJdk(c)) {
			if (UNBOUNDED.contains(c.getName())) unbounded(site, path);
			return; // JDK internals are not walked; generic arguments are handled by the caller
		}
		if (isEnum(c)) return; // serialized by name
		boolean abstractOrInterface = c.isInterface() || Modifier.isAbstract(c.getModifiers());
		boolean concreteOpen = !abstractOrInterface && !Modifier.isFinal(c.getModifiers()) && isVcell(c) && !subtypes(c).isEmpty();
		if (abstractOrInterface || concreteOpen) {
			List<Class<?>> subs = subtypes(c);
			Set<String> names = openTypes.computeIfAbsent(c.getName(), k -> new TreeSet<>());
			for (Class<?> s : subs) names.add(s.getName());
			for (Class<?> s : subs) visitClass(s, Collections.emptyMap(), path + "=>" + s.getSimpleName(), site);
		}
		if (c.isInterface()) return;
		walkFields(c, env, path);
	}

	private void walkFields(Class<?> c, Map<TypeVariable<?>, Type> env, String path) {
		if (c == null || isJdk(c) || !Serializable.class.isAssignableFrom(c)) return;
		Field[] fields = c.getDeclaredFields();
		java.util.Arrays.sort(fields, Comparator.comparing(Field::getName));
		for (Field f : fields) {
			int m = f.getModifiers();
			if (Modifier.isStatic(m) || Modifier.isTransient(m)) continue;
			String key = c.getName() + "." + f.getName();
			if (RpcWireConfig.CUT_FIELDS.containsKey(key)) {
				cutsHit.add(key);
				continue;
			}
			Type gt;
			try {
				gt = f.getGenericType();
			} catch (Throwable e) {
				gt = f.getType();
			}
			visit(resolve(gt, env), env, path + "." + f.getName(), key);
		}
		Class<?> sup = c.getSuperclass();
		if (sup != null && !isJdk(sup) && Serializable.class.isAssignableFrom(sup)) {
			Map<TypeVariable<?>, Type> senv = new HashMap<>();
			Type gs = c.getGenericSuperclass();
			if (gs instanceof ParameterizedType) {
				Type[] a = ((ParameterizedType) gs).getActualTypeArguments();
				TypeVariable<?>[] tps = sup.getTypeParameters();
				for (int k = 0; k < a.length && k < tps.length; k++) senv.put(tps[k], resolve(a[k], env));
			}
			record(sup, path + "^" + sup.getSimpleName());
			walkFields(sup, senv, path + "^" + sup.getSimpleName());
		} else if (sup != null && isJdk(sup) && sup != Object.class) {
			record(sup, path + "^" + sup.getSimpleName());
		}
	}

	List<Class<?>> subtypes(Class<?> c) {
		return subtypeCache.computeIfAbsent(c, k -> {
			List<Class<?>> r = new ArrayList<>();
			for (Class<?> s : scanned) {
				if (s == k) continue;
				try {
					if (!k.isAssignableFrom(s) || s.isInterface() || Modifier.isAbstract(s.getModifiers())
							|| !Serializable.class.isAssignableFrom(s)) continue;
					r.add(s);
				} catch (Throwable e) {
					// unloadable optional dependency: cannot be on the wire either
				}
			}
			r.sort(Comparator.comparing(Class::getName));
			return r;
		});
	}

	// ---------------------------------------------------------------- scanning

	private Class<?> load(String n) throws ClassNotFoundException {
		return Class.forName(n, false, loader);
	}

	private void scan() throws Exception {
		Set<Path> roots = new TreeSet<>();
		for (String anchor : RpcWireConfig.SCAN_ANCHORS) {
			roots.add(codeSource(load(anchor)));
		}
		List<String> names = new ArrayList<>();
		for (Path root : roots) {
			if (Files.isDirectory(root)) {
				try (Stream<Path> s = Files.walk(root)) {
					s.filter(p -> p.toString().endsWith(".class"))
							.forEach(p -> names.add(root.relativize(p).toString().replace('\\', '/')));
				}
			} else {
				try (JarFile jar = new JarFile(root.toFile())) {
					for (Enumeration<JarEntry> e = jar.entries(); e.hasMoreElements(); ) {
						String n = e.nextElement().getName();
						if (n.endsWith(".class")) names.add(n);
					}
				}
			}
		}
		Collections.sort(names);
		for (String n : names) {
			if (n.endsWith("module-info.class") || n.endsWith("package-info.class")) continue;
			String cn = n.substring(0, n.length() - ".class".length()).replace('/', '.');
			try {
				scanned.add(load(cn));
			} catch (Throwable e) {
				// a class whose optional dependency is absent from the test classpath
			}
		}
	}

	private static Path codeSource(Class<?> c) throws URISyntaxException {
		return Paths.get(c.getProtectionDomain().getCodeSource().getLocation().toURI());
	}

	int scannedCount() {
		return scanned.size();
	}

	// ---------------------------------------------------------------- descriptors

	static String declaredSuid(Class<?> c) {
		try {
			Field f = c.getDeclaredField("serialVersionUID");
			int m = f.getModifiers();
			if (Modifier.isStatic(m) && Modifier.isFinal(m) && f.getType() == long.class) {
				f.setAccessible(true);
				return Long.toString(f.getLong(null));
			}
			return null;
		} catch (NoSuchFieldException e) {
			return null;
		} catch (IllegalAccessException e) {
			throw new IllegalStateException(e);
		}
	}

	static long streamUid(Class<?> c) {
		return ObjectStreamClass.lookup(c).getSerialVersionUID();
	}

	/** names and types of the serialized fields, in stream order (ObjectStreamClass sorts them) */
	static String serialFields(Class<?> c) {
		ObjectStreamClass o = ObjectStreamClass.lookup(c);
		List<String> l = new ArrayList<>();
		for (ObjectStreamField f : o.getFields()) {
			l.add(f.getName() + ":" + (f.getTypeString() == null ? String.valueOf(f.getTypeCode()) : f.getTypeString()));
		}
		return l.isEmpty() ? "-" : String.join(" ", l);
	}

	/** custom-serialization hooks declared by the class itself */
	static String serialMarkers(Class<?> c) {
		List<String> k = new ArrayList<>();
		if (Externalizable.class.isAssignableFrom(c)) k.add("Externalizable");
		if (declares(c, "writeObject", ObjectOutputStream.class)) k.add("writeObject");
		if (declares(c, "readObject", ObjectInputStream.class)) k.add("readObject");
		if (declares(c, "readObjectNoData")) k.add("readObjectNoData");
		if (declares(c, "writeReplace")) k.add("writeReplace");
		if (declares(c, "readResolve")) k.add("readResolve");
		try {
			c.getDeclaredField("serialPersistentFields");
			k.add("serialPersistentFields");
		} catch (NoSuchFieldException e) {
			// none
		}
		return k.isEmpty() ? "-" : String.join(",", k);
	}

	private static boolean declares(Class<?> c, String name, Class<?>... params) {
		try {
			c.getDeclaredMethod(name, params);
			return true;
		} catch (NoSuchMethodException e) {
			return false;
		}
	}

	/** the constants in declaration order (values() order); initializes the enum class */
	static String enumConstants(Class<?> c) {
		return java.util.Arrays.stream(c.getEnumConstants()).map(e -> ((Enum<?>) e).name()).collect(Collectors.joining(","));
	}
}
