package cbit.vcell.simdata;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Today's data-service answers for every fixture (docs/api-v2-dataset-metadata-design.md §6.2, §8 step 1), compared
 * with the recordings in {@code src/test/resources/cbit/vcell/simdata/answers/}. A change in what the legacy RPC
 * answers fails here; the v2 {@code info} equivalence test (§8 step 6) is compared with the same recordings.
 * <p>
 * To re-record after a deliberate change, run with {@code -Dvcell.dataServerAnswers.record=true} and review the diff:
 * <pre>
 *   mvn test -pl vcell-core -am -Dtest=DataServerAnswersTest -Dsurefire.failIfNoSpecifiedTests=false \
 *       -Dvcell.dataServerAnswers.record=true
 * </pre>
 */
@Tag("Fast")
public class DataServerAnswersTest {

	static final Path RECORDINGS = Paths.get("src/test/resources/cbit/vcell/simdata/answers");

	static List<Arguments> jobs() throws Exception {
		List<Arguments> jobs = new ArrayList<>();
		for (DataServerAnswers.Fixture f : DataServerAnswers.fixtures()) {
			for (int job = 0; job < f.jobCount(); job++) jobs.add(Arguments.of(f, job));
		}
		return jobs;
	}

	@ParameterizedTest(name = "{0} job {1}")
	@MethodSource("jobs")
	public void answersAreTheRecordedOnes(DataServerAnswers.Fixture fixture, int job, @TempDir Path root) throws Exception {
		DataServerAnswers.install(fixture, root);
		String answers = DataServerAnswers.record(fixture, job, root);
		Path recording = RECORDINGS.resolve(fixture.name() + "_job" + job + ".txt");
		if (Boolean.getBoolean("vcell.dataServerAnswers.record")) {
			Files.createDirectories(RECORDINGS);
			Files.writeString(recording, answers);
		}
		assertTrue(Files.exists(recording), "no recording " + recording + "; record with -Dvcell.dataServerAnswers.record=true");
		assertEquals(Files.readString(recording), answers, fixture + " job " + job);
	}

	@Test
	public void recordingIsRepeatable(@TempDir Path a, @TempDir Path b) throws Exception {
		DataServerAnswers.Fixture fv = fixture("fv_597714292");
		DataServerAnswers.install(fv, a);
		DataServerAnswers.install(fv, b);
		assertEquals(DataServerAnswers.record(fv, 0, a), DataServerAnswers.record(fv, 0, b),
				"two roots give the same text: paths are replaced by <root>");
	}

	@Test
	public void aTimeOneBitAwayChangesTheRecording(@TempDir Path a, @TempDir Path b) throws Exception {
		DataServerAnswers.Fixture scan = fixture("scan_284673710");
		DataServerAnswers.install(scan, a);
		DataServerAnswers.install(scan, b);
		Path ida = b.resolve("primary").resolve(DataServerAnswers.OWNER.getName()).resolve("SimID_284673710_0_.ida");
		double t = 1.00009999999987E-4;
		String original = Files.readString(ida);
		assertTrue(original.contains("\n" + t + " "));
		Files.writeString(ida, original.replace("\n" + t + " ", "\n" + Math.nextUp(t) + " "));
		assertNotEquals(DataServerAnswers.record(scan, 0, a), DataServerAnswers.record(scan, 0, b));
	}

	@Test
	public void timesRoundTripBitForBit() {
		double[] times = { 0.0, -0.0, 0.30000000000000004, Math.nextUp(0.1), Double.MIN_VALUE };
		String[] lines = DataServerAnswers.times(times).split("\n");
		assertEquals(times.length + " times", lines[0]);
		for (int i = 0; i < times.length; i++) {
			assertEquals(Double.doubleToRawLongBits(times[i]), Double.doubleToRawLongBits(Double.parseDouble(lines[i + 1])));
		}
	}

	private static DataServerAnswers.Fixture fixture(String name) throws Exception {
		return DataServerAnswers.fixtures().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
	}
}
