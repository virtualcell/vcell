package cbit.vcell.export.server;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Export job ids: random positive 63-bit values (docs/api-v2-exports-postprocessing-design.md, EX-4).
 */
@Tag("Fast")
public class JobRequestTest {

	private static final User USER = new User("someone", new KeyValue("123"));
	private static final int SAMPLES = 200_000;

	@Test
	public void idsArePositiveLongs() {
		for (int i = 0; i < SAMPLES; i++) {
			long id = JobRequest.createExportJobRequest(USER).getExportJobID();
			assertTrue(id > 0, "export job id must be positive: " + id);
		}
	}

	@Test
	public void idsAreDistinct() {
		Set<Long> seen = new HashSet<>();
		for (int i = 0; i < SAMPLES; i++) {
			long id = JobRequest.newExportJobId();
			assertTrue(seen.add(id), "duplicate export job id " + id + " after " + i + " ids");
		}
	}

	/**
	 * The ids use the whole positive 63-bit range: the top bit below the sign is set in about half of them, and almost
	 * none fit in 32 bits. A generator confined to an {@code int}-sized window fails this.
	 */
	@Test
	public void idsSpanTheFull63BitRange() {
		int highBitSet = 0;
		int fitsIn33Bits = 0;
		for (int i = 0; i < SAMPLES; i++) {
			long id = JobRequest.newExportJobId();
			if ((id & (1L << 62)) != 0) {
				highBitSet++;
			}
			if (id < (1L << 33)) {
				fitsIn33Bits++;
			}
		}
		double fraction = highBitSet / (double) SAMPLES;
		assertTrue(fraction > 0.48 && fraction < 0.52, "bit 62 set in " + fraction + " of ids, expected about half");
		// P(id < 2^33) = 2^-30 per id, so even one hit in 200,000 means the range is wrong.
		assertEquals(0, fitsIn33Bits, "ids below 2^33");
	}

	/** Every id is a plain decimal file-name stem: digits only, at most 19 of them. */
	@Test
	public void idsAreDecimalFileNameStems() {
		for (int i = 0; i < 10_000; i++) {
			String stem = Long.toString(JobRequest.newExportJobId());
			assertTrue(stem.matches("[0-9]{1,19}"), stem);
			assertEquals(Long.parseLong(stem), Long.parseUnsignedLong(stem));
		}
	}

	@Test
	public void aGivenIdIsKept() {
		assertEquals(42L, JobRequest.createExportJobRequest(USER, 42L).getExportJobID());
		assertEquals(JobRequest.EXPORT_JOB, JobRequest.createExportJobRequest(USER).getJobType());
	}

	@Test
	public void aUserIsRequired() {
		assertThrows(NullPointerException.class, () -> JobRequest.createExportJobRequest(null));
	}
}
