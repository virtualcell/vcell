package cbit.vcell.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.commons.configuration2.PropertiesConfiguration;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A server running as a user with no writable home (vcell-rest on Kubernetes runs as uid 10001) still gets a working
 * configuration. Before, the first call failed to create ~/.vcell/vcellconfig.properties and every later call got
 * null, so BioNetGen's executable lookup failed with a NullPointerException.
 */
@Tag("Fast")
public class VCellConfigurationTest {

	@Test
	public void aWritableFileIsUsedAndKeepsWhatIsSet(@TempDir Path dir) throws Exception {
		File file = dir.resolve("vcell").resolve("vcellconfig.properties").toFile();
		PropertiesConfiguration configuration = VCellConfiguration.createConfiguration(file);
		configuration.setProperty("perl", "/usr/bin/perl");
		assertTrue(file.exists());
		assertTrue(Files.readString(file.toPath()).contains("/usr/bin/perl"), "saved to the file");
	}

	@Test
	public void anUnwritableHomeGivesAnInMemoryConfiguration(@TempDir Path dir) throws Exception {
		File readOnly = dir.resolve("home").toFile();
		assertTrue(readOnly.mkdir());
		Assumptions.assumeTrue(readOnly.setWritable(false, false));
		try {
			Assumptions.assumeFalse(readOnly.canWrite(), "running as root: every directory is writable");
			File file = new File(new File(readOnly, ".vcell"), "vcellconfig.properties");

			PropertiesConfiguration configuration = VCellConfiguration.createConfiguration(file);

			assertNotNull(configuration);
			configuration.setProperty("perl", "/usr/bin/perl");
			assertEquals("/usr/bin/perl", configuration.getString("perl"));
			assertTrue(!file.exists());
		} finally {
			readOnly.setWritable(true, false);
		}
	}
}
