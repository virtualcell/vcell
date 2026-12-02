package cbit.vcell.simdata;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Today's data-service answers for the mesh and field values of every fixture (docs/api-v2-field-values-mesh-design.md
 * §7.1, §9 step 1), compared with the recordings in {@code src/test/resources/cbit/vcell/simdata/field-answers/}. A
 * change in what the legacy RPC answers fails here; the v2 equivalence tests (§7.3) compare with the same recordings.
 * <p>
 * To re-record after a deliberate change, run with {@code -Dvcell.dataServerAnswers.record=true} and review the diff:
 * <pre>
 *   mvn test -pl vcell-core -am -Dtest=FieldAnswersTest -Dsurefire.failIfNoSpecifiedTests=false \
 *       -Dvcell.dataServerAnswers.record=true
 * </pre>
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")   // sets the storage-root and pythonVtk system properties for the VTU calls
public class FieldAnswersTest {

	static final Path RECORDINGS = Paths.get("src/test/resources/cbit/vcell/simdata/field-answers");

	static List<Arguments> jobs() throws Exception {
		return FieldAnswers.jobs().stream().map(Arguments::of).collect(Collectors.toList());
	}

	@ParameterizedTest(name = "{0} job {1}")
	@MethodSource("jobs")
	public void answersAreTheRecordedOnes(FieldAnswers.Fixture fixture, int job, @TempDir Path root) throws Exception {
		FieldAnswers.install(fixture, root);
		String answers = FieldAnswers.record(fixture, job, root);
		Path recording = RECORDINGS.resolve(fixture.name() + "_job" + job + ".txt");
		if (Boolean.getBoolean("vcell.dataServerAnswers.record")) {
			Files.createDirectories(RECORDINGS);
			Files.writeString(recording, answers);
		}
		assertTrue(Files.exists(recording), "no recording " + recording + "; record with -Dvcell.dataServerAnswers.record=true");
		assertEquals(Files.readString(recording), answers, fixture + " job " + job);
	}

	@Test
	public void oneChangedValueChangesTheRecording(@TempDir Path a, @TempDir Path b) throws Exception {
		FieldAnswers.Fixture fd = fixture("fielddata_1004");
		FieldAnswers.install(fd, a);
		FieldAnswers.install(fd, b);
		// rewrite b's field data with an interior value of ch0 at t=0 one ulp away
		Path userDir = b.resolve("primary").resolve(DataServerAnswers.OWNER.getName());
		DataServerImpl server = FieldAnswers.newServer(b);
		var id = FieldAnswers.identifier(fd, 0);
		double[] v = server.getSimDataBlock(new OutputContext(new cbit.vcell.solver.AnnotatedFunction[0]), DataServerAnswers.OWNER, id, "ch0", 0.0).getData();
		assertTrue(v.length > 10);
		byte[] zip = Files.readAllBytes(userDir.resolve("SimID_1004_0_00.zip"));
		Files.write(userDir.resolve("SimID_1004_0_00.zip"), nudge(zip, "SimID_1004_0_0000.sim", v[v.length / 2]));
		assertNotEquals(FieldAnswers.record(fd, 0, a), FieldAnswers.record(fd, 0, b));
	}

	/** The zip with the first big-endian occurrence of {@code value} in {@code entry} replaced by the next double up. */
	private static byte[] nudge(byte[] zip, String entry, double value) throws Exception {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		byte[] target = java.nio.ByteBuffer.allocate(8).putDouble(value).array();
		byte[] replacement = java.nio.ByteBuffer.allocate(8).putDouble(Math.nextUp(value)).array();
		boolean replaced = false;
		try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip));
			 java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(out)) {
			for (java.util.zip.ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
				byte[] bytes = in.readAllBytes();
				if (e.getName().equals(entry)) {
					for (int i = 0; i + 8 <= bytes.length && !replaced; i++) {
						if (java.util.Arrays.equals(bytes, i, i + 8, target, 0, 8)) {
							System.arraycopy(replacement, 0, bytes, i, 8);
							replaced = true;
						}
					}
				}
				z.putNextEntry(new java.util.zip.ZipEntry(e.getName()));
				z.write(bytes);
				z.closeEntry();
			}
		}
		assertTrue(replaced, "value not found in " + entry);
		return out.toByteArray();
	}

	@Test
	public void valuesHashIsByteOrderSensitive() throws Exception {
		double[] v = { 1.0, 2.0, Double.NaN };
		String le = FieldAnswers.values(v);
		java.nio.ByteBuffer be = java.nio.ByteBuffer.allocate(24);
		for (double x : v) be.putDouble(x);
		assertTrue(le.endsWith("sha256=" + FieldAnswers.sha256(FieldAnswers.float64(v))));
		assertNotEquals(FieldAnswers.sha256(be.array()), FieldAnswers.sha256(FieldAnswers.float64(v)));
		assertTrue(le.contains("n=3 nan=1 inf=0 first=1.0 last=NaN"));
	}

	private static FieldAnswers.Fixture fixture(String name) throws Exception {
		return FieldAnswers.fixtures().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
	}
}
