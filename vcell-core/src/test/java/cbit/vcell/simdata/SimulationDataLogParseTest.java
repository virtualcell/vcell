package cbit.vcell.simdata;

import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationDataIdentifierOldStyle;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

/**
 * {@link SimulationData#parseLogFileContent} is the one parser of {@code .log} files, shared by the reader and the
 * admin result-set reclaim tool; {@link SimulationData#readLogListedFileNames} is the reclaim tool's entry point.
 */
@Tag("Fast")
public class SimulationDataLogParseTest {

	@TempDir
	File dir;

	private static final File LOG = new File("/simdata/alice/SimID_12345_0_.log");

	@Test
	public void ode_withKeepMost() throws Exception {
		SimulationData.LogFileContents c = SimulationData.parseLogFileContent(
				"IDAData logfile\nIDA binary format\nSimID_12345_0_.ida\nKeepMost 500\n", LOG, false);
		Assertions.assertEquals(SimulationData.LogFileKind.ODE, c.kind);
		Assertions.assertEquals("IDAData logfile", c.odeIdentifier);
		Assertions.assertArrayEquals(new String[] {"SimID_12345_0_.ida"}, c.dataFilenames);
		Assertions.assertEquals(500, c.odeKeepMost);
	}

	@Test
	public void nfsim_absolutePathReducedToName() throws Exception {
		SimulationData.LogFileContents c = SimulationData.parseLogFileContent(
				"NFSimData logfile\n/simdata/alice/SimID_12345_0_.gdat\n", LOG, false);
		Assertions.assertEquals(SimulationData.LogFileKind.NFSIM, c.kind);
		Assertions.assertArrayEquals(new String[] {"SimID_12345_0_.gdat"}, c.dataFilenames);
	}

	@Test
	public void movingBoundary_andComsol() throws Exception {
		SimulationData.LogFileContents mb = SimulationData.parseLogFileContent(
				"MBSData\n0 /abs/SimID_12345_0_.h5 0.0\n1 SimID_12345_0_.h5 0.5\n", LOG, false);
		Assertions.assertArrayEquals(new String[] {"SimID_12345_0_.h5", "SimID_12345_0_.h5"}, mb.dataFilenames);
		Assertions.assertArrayEquals(new double[] {0.0, 0.5}, mb.dataTimes);
		SimulationData.LogFileContents comsol = SimulationData.parseLogFileContent("COMSOL\n", LOG, false);
		Assertions.assertEquals(new File("/simdata/alice/SimID_12345_0_.comsoldat").getAbsolutePath(), comsol.dataFilenames[0]);
	}

	@Test
	public void pde_format2_and_format1_and_badParse() throws Exception {
		SimulationData.LogFileContents z = SimulationData.parseLogFileContent(
				"   0 SimID_12345_0_0000.sim SimID_12345_0_00.zip 0.0\n  10 SimID_12345_0_0001.sim SimID_12345_0_01.zip 1.5\n", LOG, true);
		Assertions.assertArrayEquals(new String[] {"SimID_12345_0_0000.sim", "SimID_12345_0_0001.sim"}, z.dataFilenames);
		Assertions.assertArrayEquals(new String[] {"SimID_12345_0_00.zip", "SimID_12345_0_01.zip"}, z.zipFilenames);
		Assertions.assertArrayEquals(new int[] {0, 10}, z.chomboFileIterationIndices);
		SimulationData.LogFileContents loose = SimulationData.parseLogFileContent("   0 SimID_12345_0_0000.sim 0.0\n", LOG, false);
		Assertions.assertNull(loose.zipFilenames);
		Assertions.assertThrows(DataAccessException.class, () -> SimulationData.parseLogFileContent("0 a.sim b.zip 0.0\n", LOG, false));
	}

	@Test
	public void readLogListedFileNames_oldStyleFormat2() throws Exception {
		User owner = new User("alice", new KeyValue("1"));
		VCSimulationDataIdentifier job0 = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("12345"), owner), 0);
		Files.writeString(new File(dir, "SimID_12345.log").toPath(),
				"   0 SimID_123450000.sim SimID_1234500.zip 0.0\n   3 SimID_123450003.sim SimID_1234501.zip 0.3\n");
		Files.writeString(new File(dir, "SimID_12345.mesh").toPath(), "");
		Files.writeString(new File(dir, "SimID_1234500.zip").toPath(), "");
		SimulationData.SimDataFileLocator locator = new SimulationData.SimDataFileLocator(
				VCSimulationDataIdentifierOldStyle.createVCSimulationDataIdentifierOldStyle(job0), dir, null);
		Assertions.assertEquals(SimulationData.ZipFormat.FORMAT2, SimulationData.decideZipFormat(locator));
		Set<String> names = SimulationData.readLogListedFileNames(locator);
		Assertions.assertEquals(Set.copyOf(List.of("SimID_123450000.sim", "SimID_123450003.sim", "SimID_1234500.zip", "SimID_1234501.zip")), names);
	}

	@Test
	public void readLogListedFileNames_format1IncludesTheUnindexedZip() throws Exception {
		User owner = new User("alice", new KeyValue("1"));
		VCSimulationDataIdentifier job2 = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("12345"), owner), 2);
		Files.writeString(new File(dir, "SimID_12345_2_.log").toPath(), "   0 SimID_12345_2_0000.sim 0.0\n");
		Files.writeString(new File(dir, "SimID_12345_2_.zip").toPath(), "");
		SimulationData.SimDataFileLocator locator = new SimulationData.SimDataFileLocator(job2, dir, null);
		Assertions.assertEquals(SimulationData.ZipFormat.FORMAT1, SimulationData.decideZipFormat(locator));
		Assertions.assertEquals(Set.of("SimID_12345_2_0000.sim", "SimID_12345_2_.zip"), SimulationData.readLogListedFileNames(locator));
	}

	/**
	 * A log that does not parse throws on every read, and leaves no half-filled arrays behind. Before the parser moved
	 * into parseLogFileContent, the first read threw and the second returned early (same length and mtime) with
	 * whatever the first had half-filled.
	 */
	@Test
	public void corruptLog_throwsOnEveryRead_andLeavesArraysNull() throws Exception {
		File log = new File(dir, "SimID_12345_0_.log");
		Files.writeString(log.toPath(), "   0 SimID_12345_0_0000.sim 0.0\n   1 SimID_12345_0_0001.sim not-a-time\n");
		java.lang.reflect.Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
		unsafeField.setAccessible(true);
		sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
		// an instance without running the constructor (which would read the mesh and data); readLog needs neither
		SimulationData data = (SimulationData) unsafe.allocateInstance(SimulationData.class);
		java.lang.reflect.Method readLog = SimulationData.class.getDeclaredMethod("readLog", File.class);
		readLog.setAccessible(true);
		for (int attempt = 0; attempt < 2; attempt++) {
			java.lang.reflect.InvocationTargetException e = Assertions.assertThrows(
					java.lang.reflect.InvocationTargetException.class, () -> readLog.invoke(data, log));
			Assertions.assertInstanceOf(NumberFormatException.class, e.getCause(), "attempt " + attempt);
		}
		for (String field : new String[] {"dataFilenames", "dataTimes", "zipFilenames", "chomboFileIterationIndices"}) {
			java.lang.reflect.Field f = SimulationData.class.getDeclaredField(field);
			f.setAccessible(true);
			Assertions.assertNull(f.get(data), field);
		}
	}
}
