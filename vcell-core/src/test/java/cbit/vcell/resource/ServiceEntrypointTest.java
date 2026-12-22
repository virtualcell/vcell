package cbit.vcell.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The server services (five once, three now: data went with RPC, D-26, and api with vcell-api, D-27)
 * run from one image, and the shared entrypoint names the main
 * class for each. Those names are strings in a shell script: nothing in the Java build refers to
 * them, so renaming or moving a main class compiles cleanly, passes every test, builds a
 * healthy-looking image, and fails at deploy time with NoClassDefFoundError.
 *
 * That was survivable when each name sat in its own Dockerfile beside the service it launched.
 * With one script launching five services it is worth a test, which is what this is: every main
 * class the entrypoint dispatches to must exist in the source tree, and every service must have
 * a matching log4j configuration to be copied into the image.
 */
@Tag("Fast")
public class ServiceEntrypointTest {

	private static final Path ENTRYPOINT = Path.of("..", "docker", "build", "service", "entrypoint.sh");

	/** {@code main_class=cbit.vcell.message.server.db.DatabaseServer} within a {@code case} arm. */
	private static final Pattern SERVICE_ARM = Pattern.compile(
			"^\\s*(\\w+)\\)\\s*$\\s*main_class=([A-Za-z0-9_.]+)", Pattern.MULTILINE);

	private static Map<String, String> mainClassByService() throws IOException {
		Assumptions.assumeTrue(Files.isRegularFile(ENTRYPOINT),
				ENTRYPOINT + " not reachable from " + Path.of("").toAbsolutePath());
		Map<String, String> found = new LinkedHashMap<>();
		Matcher m = SERVICE_ARM.matcher(Files.readString(ENTRYPOINT));
		while (m.find()) {
			found.put(m.group(1), m.group(2));
		}
		return found;
	}

	/** The image is only useful if it can launch every service the deployment asks it for. */
	@Test
	public void theEntrypointDispatchesToAllFourServices() throws IOException {
		// the data service went with RPC (plan §5.1.2 item 3, D-26); api, vcell-api, before the RC (D-27);
		// workerevent, the worker-event proxy, came with activemqsim's replacement (docs/MESSAGING.md 2b)
		assertEquals(List.of("db", "sched", "submit", "workerevent"),
				new ArrayList<>(mainClassByService().keySet()),
				"these are the four services the Kubernetes Deployments pass as args");
	}

	/**
	 * A site that still asks for api (a Deployment left behind) must fail at once with a message naming its
	 * replacement, not start something else (D-27: /api/v0 is served by vcell-rest's rest-v0 deployment).
	 */
	@Test
	public void apiIsRefusedWithAPointerToRestV0() throws IOException {
		Assumptions.assumeTrue(Files.isRegularFile(ENTRYPOINT), ENTRYPOINT + " not found");
		Matcher m = Pattern.compile("^\\s*api\\)\\s*$(.*?);;", Pattern.MULTILINE | Pattern.DOTALL)
				.matcher(Files.readString(ENTRYPOINT));
		assertTrue(m.find(), "the entrypoint has no api arm, so api would be reported as an unknown service");
		String arm = m.group(1);
		assertTrue(arm.contains("rest-v0") && arm.contains("exit 64") && !arm.contains("main_class"),
				"the api arm must refuse (exit 64) and name rest-v0:\n" + arm);
	}

	/**
	 * The point of the test. A main class that no longer exists is invisible until a pod starts.
	 */
	@Test
	public void everyMainClassExistsInTheSourceTree() throws IOException {
		Path repo = Path.of("..");
		List<String> missing = new ArrayList<>();
		for (Map.Entry<String, String> entry : mainClassByService().entrySet()) {
			String relative = entry.getValue().replace('.', '/') + ".java";
			boolean exists;
			try (Stream<Path> modules = Files.list(repo)) {
				exists = modules.filter(Files::isDirectory)
						.map(module -> module.resolve("src/main/java").resolve(relative))
						.anyMatch(Files::isRegularFile);
			}
			if (!exists) {
				missing.add(entry.getKey() + " -> " + entry.getValue());
			}
		}
		assertEquals(List.of(), missing,
				"the entrypoint names main classes that no longer exist; a pod would start and"
						+ " immediately fail with NoClassDefFoundError");
	}

	/**
	 * Every service is configured by VCELL_* environment variables, which PropertyLoader reads only once its main
	 * installs EnvironmentConfigProvider. The worker-event proxy first shipped without it and crash-looped on dev
	 * ("required System property ... not defined") although its ConfigMap had every value.
	 */
	@Test
	public void everyMainClassReadsTheEnvironment() throws IOException {
		Path repo = Path.of("..");
		List<String> missing = new ArrayList<>();
		for (Map.Entry<String, String> entry : mainClassByService().entrySet()) {
			String relative = entry.getValue().replace('.', '/') + ".java";
			Path source;
			try (Stream<Path> modules = Files.list(repo)) {
				source = modules.filter(Files::isDirectory)
						.map(module -> module.resolve("src/main/java").resolve(relative))
						.filter(Files::isRegularFile).findFirst().orElse(null);
			}
			if (source != null && !Files.readString(source).contains("setConfigProvider(new EnvironmentConfigProvider())")) {
				missing.add(entry.getKey() + " -> " + entry.getValue());
			}
		}
		assertEquals(List.of(), missing, "these services' main classes never install EnvironmentConfigProvider, so a"
				+ " deployment's VCELL_* environment variables are ignored and the pod fails at startup");
	}

	/** Each service loads its own log4j file by name, so each must actually be there. */
	@Test
	public void everyServiceHasALog4jConfiguration() throws IOException {
		Path dockerBuild = Path.of("..", "docker", "build");
		List<String> missing = new ArrayList<>();
		for (String service : mainClassByService().keySet()) {
			if (!Files.isRegularFile(dockerBuild.resolve("vcell-" + service + ".log4j.xml"))) {
				missing.add("vcell-" + service + ".log4j.xml");
			}
		}
		assertEquals(List.of(), missing, "the entrypoint would start the JVM with a missing"
				+ " log4j.configurationFile, silently losing the service's logging");
	}

	/** And the consolidated Dockerfile has to copy each of those in. */
	@Test
	public void theImageCopiesEveryLog4jConfiguration() throws IOException {
		Path dockerfile = Path.of("..", "docker", "build", "Dockerfile-service-dev");
		Assumptions.assumeTrue(Files.isRegularFile(dockerfile), dockerfile + " not found");
		String text = Files.readString(dockerfile);
		for (String service : mainClassByService().keySet()) {
			assertTrue(text.contains("vcell-" + service + ".log4j.xml"),
					"Dockerfile-service-dev does not copy vcell-" + service + ".log4j.xml");
		}
	}

	/**
	 * The consolidated image must configure itself only under the modern names.
	 *
	 * This began as a check that the image carried a modern twin for every legacy name, because
	 * it carried none -- the migration had twinned the ConfigMaps, the deployment manifests and
	 * the five per-service images and missed the one the services actually run. Every check that
	 * said otherwise had iterated the per-service files. Now that the legacy names and the
	 * fallback that resolved them are gone, the invariant is the stronger one: a lower-case
	 * configuration name in this image would resolve to nothing at all.
	 *
	 * Deliberately allowed: names the entrypoint reads as shell variables rather than resolving
	 * as properties.
	 */
	@Test
	public void theConsolidatedImageConfiguresItselfWithModernNamesOnly() throws IOException {
		Path consolidated = Path.of("..", "docker", "build", "Dockerfile-service-dev");
		Assumptions.assumeTrue(Files.isRegularFile(consolidated), consolidated + " not found");

		// read by entrypoint.sh as shell variables, not resolved through PropertyLoader
		List<String> shellRead = List.of("servertype", "softwareVersion", "VCELL_DEBUG_OPTS");

		List<String> legacy = new ArrayList<>();
		Matcher m = Pattern.compile("^\\s+([A-Za-z_][A-Za-z0-9_]*)=", Pattern.MULTILINE)
				.matcher(Files.readString(consolidated));
		while (m.find()) {
			String name = m.group(1);
			if (!name.matches("[A-Z0-9_]+") && !shellRead.contains(name)) {
				legacy.add(name);
			}
		}
		assertEquals(List.of(), legacy,
				"these are configured under names PropertyLoader no longer resolves; the legacy"
						+ " fallback that used to map them has been removed");
	}
}
