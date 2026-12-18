package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.solver.AnnotatedFunction;

/**
 * What a time series and a field read take from a finite-volume results zip (docs/api-v2-time-series-design.md §7.3,
 * the dev measurement of 2026-12-17): only the zips of the saved times asked for are opened, a stored entry is read
 * from the element asked for (a skip seeks) rather than from the entry's start, and the values are those of the
 * saved files, read without the zip.
 *
 * <p>The fixture is {@code fv_1771409053} (101 x 101, three saved times, 329 KB a time), its zip split in two: times 0
 * and 1 in {@code _00.zip}, time 2 in {@code _01.zip}, as the solver splits long runs.
 */
@Tag("Fast")
public class SimDataReadCostTest {

	static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);

	/**
	 * Negative control for "every zip opened": a time series of times 0 and 1 is answered with {@code _01.zip}
	 * unreadable. Before 2026-12-17 the reader walked every saved time of the results and opened every zip on the way
	 * (twenty attempts at a zip that does not open, then a failure); a desktop time plot of a window paid for the whole
	 * run's zips, and on dev a cold run of 3,001 saved times outlasted the 30 s storage timeout.
	 */
	@Test
	public void aWindowOpensOnlyItsOwnZips(@TempDir Path root) throws Exception {
		Installed fx = install(root);
		Files.write(fx.dir.resolve("SimID_1771409053_0_01.zip"), new byte[]{'n', 'o', 't', ' ', 'a', ' ', 'z', 'i', 'p'});
		String variable = fx.variables.get(fx.variables.size() - 1);
		double[][] values = timeSeries(fx, variable, new int[]{0, 5050}, 0.0, 0.5);
		assertEquals(2, values[0].length, "times 0 and 0.5");
		for (int t = 0; t < 2; t++) {
			double[] field = fx.reference(t, variable);
			assertEquals(Double.doubleToRawLongBits(field[0]), Double.doubleToRawLongBits(values[1][t]));
			assertEquals(Double.doubleToRawLongBits(field[5050]), Double.doubleToRawLongBits(values[2][t]));
		}
	}

	/**
	 * A point of the last variable in the file reads a few pages per saved time, not the file up to it: before
	 * 2026-12-17 a stored entry's skip read every byte it passed (commons-compress's stream does not seek), so the
	 * read grew with the variable's place in the file and the element's place in the block, whatever was asked for.
	 * The read is the reader's own measure, {@link SimDataReader#valuesRead}.
	 */
	@Test
	public void aPointReadsPagesNotTheFileBeforeIt(@TempDir Path root) throws Exception {
		Installed fx = install(root);
		String last = fx.variables.get(fx.variables.size() - 1);
		long entry = fx.entrySize(0);
		assertTrue(entry > 300_000, "a file large enough to tell: " + entry);
		timeSeries(fx, last, new int[]{0}, 0.5, 0.5);   // the results' description read first, as any request does
		long before = SimDataZip.BYTES_READ.sum();
		timeSeries(fx, last, new int[]{10_000}, 0.0, 0.0);
		long read = SimDataZip.BYTES_READ.sum() - before;
		long pages = 8 * SimDataReader.valuesRead(new int[]{10_000});
		assertTrue(read <= pages, "read " + read + " bytes of a " + entry + "-byte file; the measure is " + pages);
		assertTrue(read > 0);
		// the field read (getSimDataBlock, the special path) reads its block and the headers, not the file before it
		before = SimDataZip.BYTES_READ.sum();
		DataSetControllerImpl controller = fx.controller();
		double[] block = controller.getSimDataBlock(NONE, fx.id, last, 1.0).getData();
		read = SimDataZip.BYTES_READ.sum() - before;
		assertTrue(read <= 8L * block.length + 3 * 8 * SimDataReader.PAGE_VALUES,
				"read " + read + " bytes for a block of " + 8L * block.length + " bytes");
		assertArrayEquals(fx.reference(2, last), block);
	}

	/**
	 * Every stored variable at points spread over the block, every saved time, equal bit for bit to the saved file read
	 * without the zip ({@code DataSet} over a plain file, whose skip has always seeked): the seeking skip and the
	 * windowed walk change what is read, not the values.
	 */
	@Test
	public void valuesAreTheSavedFilesOwn(@TempDir Path root) throws Exception {
		Installed fx = install(root);
		int[] points = {10_200, 0, 1, 1023, 1024, 5050, 5050, 9999};
		for (String variable : fx.variables) {
			double[][] values = timeSeries(fx, variable, points, 0.0, 1.0);
			for (int t = 0; t < 3; t++) {
				double[] field = fx.reference(t, variable);
				for (int p = 0; p < points.length; p++) {
					assertEquals(Double.doubleToRawLongBits(field[points[p]]), Double.doubleToRawLongBits(values[p + 1][t]),
							variable + " at " + points[p] + ", time " + t);
				}
			}
			for (int t = 0; t < 3; t++) {
				assertArrayEquals(fx.reference(t, variable),
						fx.controller().getSimDataBlock(NONE, fx.id, variable, 0.5 * t).getData());
			}
		}
	}

	@Test
	public void theMeasureCountsAPagePerSpreadPoint() {
		int page = SimDataReader.PAGE_VALUES;
		assertEquals(2L * page, SimDataReader.valuesRead(new int[]{0, 10, 50}), "the headers' page and one page");
		assertEquals(2L * page, SimDataReader.valuesRead(new int[]{50, 10, 0, 10}), "in any order, with repeats");
		assertEquals(3L * page, SimDataReader.valuesRead(new int[]{0, page}), "a page from each index not held");
		assertEquals(4L * page, SimDataReader.valuesRead(new int[]{0, 132_000, 66_000}));
		assertEquals((long) page, SimDataReader.valuesRead(new int[0]));
	}

	// ------------------------------------------------------------------ fixture

	private static double[][] timeSeries(Installed fx, String variable, int[] points, double from, double to)
			throws Exception {
		TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{variable}, new int[][]{points}, null, from, 1, to, null);
		TSJobResultsNoStats r = (TSJobResultsNoStats) fx.controller().getTimeSeriesValues(NONE, fx.id, spec);
		return r.getTimesAndValuesForVariable(variable);
	}

	private static void assertArrayEquals(double[] expected, double[] actual) {
		assertEquals(expected.length, actual.length);
		for (int i = 0; i < expected.length; i++) {
			assertEquals(Double.doubleToRawLongBits(expected[i]), Double.doubleToRawLongBits(actual[i]), "element " + i);
		}
	}

	static final class Installed {
		Path root;
		Path dir;
		VCDataIdentifier id;
		List<String> variables = new ArrayList<>();
		List<Path> plainFiles = new ArrayList<>();
		private DataSetControllerImpl controller;

		DataSetControllerImpl controller() throws IOException {
			if (controller == null) {
				controller = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
						root.resolve("primary").toFile(), root.resolve("secondary").toFile());
			}
			return controller;
		}

		long entrySize(int time) throws IOException {
			return Files.size(plainFiles.get(time));
		}

		/** The saved file of {@code time}, read without the zip. */
		double[] reference(int time, String variable) throws Exception {
			return DataSet.fetchSimData(variable, plainFiles.get(time).toFile());
		}
	}

	/** {@code fv_1771409053} under {@code root}, its zip split in two (times 0-1, time 2), each entry stored. */
	static Installed install(Path root) throws Exception {
		FieldAnswers.Fixture fixture = FieldAnswers.fixtures().stream().filter(f -> f.name().equals("fv_1771409053"))
				.findFirst().orElseThrow();
		FieldAnswers.install(fixture, root);
		Installed fx = new Installed();
		fx.root = root;
		fx.dir = root.resolve("primary").resolve(DataServerAnswers.OWNER.getName());
		fx.id = FieldAnswers.identifier(fixture, 0);
		Path zip = fx.dir.resolve("SimID_1771409053_0_00.zip");
		Path plain = Files.createDirectories(root.resolve("plain"));
		List<String> names = new ArrayList<>();
		try (ZipFile z = new ZipFile(zip.toFile())) {
			for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
				ZipEntry entry = e.nextElement();
				names.add(entry.getName());
				try (InputStream in = z.getInputStream(entry)) {
					Files.copy(in, plain.resolve(entry.getName()));
				}
			}
		}
		names.sort(null);
		assertEquals(3, names.size(), "three saved times");
		for (String n : names) {
			fx.plainFiles.add(plain.resolve(n));
		}
		Files.delete(zip);
		writeStored(zip, fx.plainFiles.subList(0, 2));
		writeStored(fx.dir.resolve("SimID_1771409053_0_01.zip"), fx.plainFiles.subList(2, 3));
		Path log = fx.dir.resolve("SimID_1771409053_0_.log");
		String text = Files.readString(log);
		String split = text.replace("SimID_1771409053_0_0002.sim SimID_1771409053_0_00.zip",
				"SimID_1771409053_0_0002.sim SimID_1771409053_0_01.zip");
		assertTrue(!split.equals(text), "the log names the zip of time 2");
		Files.writeString(log, split);
		DataSet header = new DataSet();
		header.read(fx.plainFiles.get(0).toFile(), null);
		for (int i = 0; i < header.getDataNames().length; i++) {
			// the stored volume variables (the region sizes are arrays of a few values)
			if (header.getDataLength(header.getDataNames()[i]) == 10_201) {
				fx.variables.add(header.getDataNames()[i]);
			}
		}
		assertTrue(fx.variables.size() >= 2, "variables " + fx.variables);
		return fx;
	}

	private static void writeStored(Path zip, List<Path> files) throws IOException {
		try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
			for (Path f : files) {
				byte[] bytes = Files.readAllBytes(f);
				CRC32 crc = new CRC32();
				crc.update(bytes);
				ZipEntry entry = new ZipEntry(f.getFileName().toString());
				entry.setMethod(ZipEntry.STORED);
				entry.setSize(bytes.length);
				entry.setCompressedSize(bytes.length);
				entry.setCrc(crc.getValue());
				z.putNextEntry(entry);
				z.write(bytes);
				z.closeEntry();
			}
		}
	}
}
