package cbit.vcell.simdata;

import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;

/**
 * The payload and server-time baseline of docs/api-v2-field-values-mesh-design.md §1.4, on the repository's fixtures
 * (§7.1 step 1): prints its tables, asserts nothing about the numbers. Not in any CI group ({@code measurement}); run it
 * with
 * <pre>
 *   mvn test -pl vcell-server -am -Dtest=FieldPayloadMeasurementTest -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * The fixtures are small (the largest has 126,025 volume elements); the dev-gated {@code DevFieldDataMeasurementTest}
 * runs the same harness on real datasets.
 */
@Tag("measurement")
@ResourceLock("vcellGlobalConfig")   // the VTU calls read the storage root and pythonVtk from system properties
public class FieldPayloadMeasurementTest {

	static final User OWNER = new User("schaff", new KeyValue("17"));
	static final Path CORE = Paths.get("../vcell-core/src/test/resources");
	static final Path CLIENT = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");

	record Fixture(String name, Path dir, String key, boolean fieldData) {}

	static List<Fixture> fixtures() {
		return List.of(
				new Fixture("fv/597714292 2D 15x15", CORE.resolve("simdata/n5/ezequiel23"), "597714292", false),
				new Fixture("fv/1771409053 2D 101x101", CORE.resolve("simdata/temp"), "1771409053", false),
				new Fixture("fv/956955326 3D 21^3", CORE.resolve("simdata/MembraneFrap3D"), "956955326", false),
				new Fixture("fv/1000 3D 9x9x5 + particles", CLIENT.resolve("fv"), "1000", false),
				new Fixture("fv/1003 3D 71x71x25, 2 membranes", CORE.resolve("cbit/vcell/simdata/fields/fv3d_1003"), "1003", false),
				new Fixture("chombo/104116603 3D 8^3", CORE.resolve("org/vcell/vis/chombo"), "104116603", false),
				new Fixture("mb/1737498523 2D 12x12", CLIENT.resolve("mb"), "1737498523", false),
				new Fixture("fielddata/1004 2D 24x16", CORE.resolve("cbit/vcell/simdata/fields/fielddata_1004"), "1004", true));
	}

	@Test
	public void printThePayloadTables(@TempDir Path root) throws Exception {
		PrintStream out = System.out;
		Path primary = root.resolve("primary"), secondary = root.resolve("secondary");
		Files.createDirectories(secondary.resolve(OWNER.getName()));
		Path userDir = Files.createDirectories(primary.resolve(OWNER.getName()));
		for (Fixture f : fixtures()) {
			try (Stream<Path> files = Files.list(f.dir())) {
				for (Path p : (Iterable<Path>) files::iterator) {
					if (p.getFileName().toString().startsWith("SimID_" + f.key() + "_")) Files.copy(p, userDir.resolve(p.getFileName().toString()));
				}
			}
		}
		String previousRoot = System.getProperty(PropertyLoader.primarySimDataDirInternalProperty);
		String previousPython = System.getProperty(PropertyLoader.vtkPythonDir);
		System.setProperty(PropertyLoader.primarySimDataDirInternalProperty, primary.toString());
		System.setProperty(PropertyLoader.vtkPythonDir, Paths.get("../pythonVtk").toAbsolutePath().normalize().toString());
		try {
			out.println("\n## D5 mesh\n");
			FieldPayloadHarness.printMeshHeader(out);
			for (Fixture f : fixtures()) {
				try { FieldPayloadHarness.print(out, f.name(), FieldPayloadHarness.mesh(primary, secondary, OWNER, id(f))); }
				catch (Exception e) { out.println("| " + f.name() + " | failed: " + e + " |"); }
			}
			out.println("\n## D15 one field at the last time\n");
			FieldPayloadHarness.printFieldHeader(out);
			for (Fixture f : fixtures()) {
				DataServerImpl s = FieldPayloadHarness.newServer(primary, secondary);
				double[] times = s.getDataSetTimes(OWNER, id(f));
				DataIdentifier[] ids = s.getDataIdentifiers(new OutputContext(new AnnotatedFunction[0]), OWNER, id(f));
				for (DataIdentifier d : FieldPayloadHarness.sample(ids)) {
					try { FieldPayloadHarness.print(out, f.name(), FieldPayloadHarness.field(primary, secondary, OWNER, id(f), d.getName(), times[times.length - 1])); }
					catch (Exception e) { out.println("| " + f.name() + " | " + d.getName() + " | failed: " + e.getMessage() + " |"); }
				}
			}
			out.println("\n## D13 particles and D21 VTU\n");
			for (Fixture f : fixtures()) {
				DataServerImpl s = FieldPayloadHarness.newServer(primary, secondary);
				double[] times = s.getDataSetTimes(OWNER, id(f));
				if (s.getParticleDataExists(OWNER, id(f))) {
					FieldPayloadHarness.print(out, f.name(), FieldPayloadHarness.particles(primary, secondary, OWNER, id(f), times[times.length - 1]));
				}
				if (!f.fieldData()) {
					try { FieldPayloadHarness.print(out, f.name(), FieldPayloadHarness.vtu(primary, secondary, OWNER, id(f))); }
					catch (Exception e) { out.println("D21 " + f.name() + " failed: " + e.getMessage()); }
				}
			}
		} finally {
			restore(PropertyLoader.primarySimDataDirInternalProperty, previousRoot);
			restore(PropertyLoader.vtkPythonDir, previousPython);
		}
	}

	static VCDataIdentifier id(Fixture f) {
		KeyValue key = new KeyValue(f.key());
		return f.fieldData() ? new ExternalDataIdentifier(key, OWNER, "fixtureFieldData")
				: new VCSimulationDataIdentifier(new VCSimulationIdentifier(key, OWNER), 0);
	}

	private static void restore(String property, String value) {
		if (value == null) System.clearProperty(property); else System.setProperty(property, value);
	}
}
