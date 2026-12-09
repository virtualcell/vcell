package cbit.vcell.message.server.data;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("Fast")
public class LegacyExportRetentionTest {

	private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
	private static final Instant CUTOFF = NOW.minus(Duration.ofDays(30));
	private static final Instant OLD = NOW.minus(Duration.ofDays(31));
	private static final Instant NEW = NOW.minus(Duration.ofDays(29));

	@TempDir
	Path dir;

	private Path file(String name, Instant mtime, int bytes) throws IOException {
		Path p = dir.resolve(name);
		Files.write(p, new byte[bytes]);
		Files.setLastModifiedTime(p, FileTime.from(mtime));
		return p;
	}

	private Set<String> names() throws IOException {
		try (Stream<Path> s = Files.list(dir)) {
			return s.map(p -> p.getFileName().toString()).collect(Collectors.toCollection(TreeSet::new));
		}
	}

	// ------------------------------------------------------------------ names

	@Test
	public void exportFileNames() {
		for (String name : List.of("5123456789.zip", "7147483647.hdf5", "4611686018427387904.zip", "9223372036854775807.gif",
				"1.zip", "5123456789.MOV", "5123456789_1.MOV", "5123456789_12.mov", "5123456789.GIF", "5123456789.JPEG")) {
			assertTrue(LegacyExportRetention.isLegacyExportFileName(name), name);
		}
	}

	@Test
	public void otherNamesAreNotExportFiles() {
		for (String name : List.of(
				"5123456789", "5123456789.", ".zip", "5123456789.n5", "5123456789.jpg", "5123456789.txt", "5123456789.sh",
				"5123456789.zip.part", "5123456789.zip~", "a5123456789.zip", "5123456789a.zip", "-5123456789.zip",
				"5123456789_.zip", "5123456789__1.zip", "5123456789_1_2.zip", "12345678901234567890.zip",
				"5123456789 .zip", "5123456789.z ip", "README.md", "index.html", ".htaccess", "n5", "export",
				"SimID_1000_0_.log", "5123456789.zip/x", "../5123456789.zip")) {
			assertFalse(LegacyExportRetention.isLegacyExportFileName(name), name);
		}
	}

	// ------------------------------------------------------------------ age cut-off and pattern

	@Test
	public void deletesOnlyExpiredExportFiles() throws IOException {
		file("5000000001.zip", OLD, 10);
		file("5000000002_1.mov", OLD, 20);
		file("4611686018427387904.hdf5", OLD, 30);
		file("5000000003.zip", NEW, 40);                  // too recent
		file("notes.txt", OLD, 50);                       // other name
		file("5000000004.n5", OLD, 60);                   // N5 is not a legacy export file
		Files.createDirectory(dir.resolve("5000000005.zip"));  // a directory with an export file's name
		Files.setLastModifiedTime(dir.resolve("5000000005.zip"), FileTime.from(OLD));

		LegacyExportRetention.Result r = LegacyExportRetention.sweep(dir, CUTOFF, false);

		assertEquals(new TreeSet<>(List.of("5000000003.zip", "notes.txt", "5000000004.n5", "5000000005.zip")), names());
		assertEquals(3, r.expired());
		assertEquals(60, r.expiredBytes());
		assertEquals(3, r.deleted());
		assertEquals(60, r.deletedBytes());
		assertEquals(1, r.recent());
		assertEquals(2, r.otherNames());
		assertEquals(1, r.notRegularFiles());
		assertEquals(0, r.failed());
		assertEquals(7, r.entries());
	}

	@Test
	public void theCutoffIsExclusive() throws IOException {
		file("5000000001.zip", CUTOFF, 1);
		file("5000000002.zip", CUTOFF.minusMillis(1000), 1);

		LegacyExportRetention.sweep(dir, CUTOFF, false);

		assertEquals(Set.of("5000000001.zip"), names());
	}

	@Test
	public void dryRunDeletesNothing() throws IOException {
		file("5000000001.zip", OLD, 100);
		file("5000000002.hdf5", OLD, 200);
		file("5000000003.zip", NEW, 300);
		Set<String> before = names();

		LegacyExportRetention.Result r = LegacyExportRetention.sweep(dir, CUTOFF, true);

		assertEquals(before, names());
		assertTrue(r.dryRun());
		assertEquals(2, r.expired());
		assertEquals(300, r.expiredBytes());
		assertEquals(0, r.deleted());
		assertEquals(0, r.deletedBytes());
		assertTrue(r.toString().contains("DRY RUN"), r.toString());
	}

	/** Negative control: the same expired files are removed when the dry run is off, so the dry-run test means something. */
	@Test
	public void negativeControl_withoutDryRunTheSameFilesGo() throws IOException {
		file("5000000001.zip", OLD, 100);
		file("5000000002.hdf5", OLD, 200);

		LegacyExportRetention.sweep(dir, CUTOFF, false);

		assertEquals(Set.of(), names());
	}

	@Test
	public void doesNotRecurse() throws IOException {
		Path sub = Files.createDirectory(dir.resolve("sub"));
		Path nested = sub.resolve("5000000001.zip");
		Files.write(nested, new byte[1]);
		Files.setLastModifiedTime(nested, FileTime.from(OLD));
		Path n5 = Files.createDirectories(dir.resolve("user").resolve("abc.n5").resolve("5000000002"));
		Path block = n5.resolve("0.zip");
		Files.write(block, new byte[1]);
		Files.setLastModifiedTime(block, FileTime.from(OLD));

		LegacyExportRetention.sweep(dir, CUTOFF, false);

		assertTrue(Files.exists(nested));
		assertTrue(Files.exists(block));
	}

	@Test
	public void neverFollowsOrRemovesSymbolicLinks() throws IOException {
		Path outside = Files.createTempDirectory("legacy-export-retention-outside");
		try {
			Path target = outside.resolve("precious.zip");
			Files.write(target, new byte[1]);
			Files.setLastModifiedTime(target, FileTime.from(OLD));
			Path link = dir.resolve("5000000001.zip");
			try {
				Files.createSymbolicLink(link, target);
			} catch (UnsupportedOperationException | IOException e) {
				Assumptions.abort("no symbolic links on this file system");
			}

			LegacyExportRetention.Result r = LegacyExportRetention.sweep(dir, CUTOFF, false);

			assertTrue(Files.exists(target));
			assertTrue(Files.isSymbolicLink(link));
			assertEquals(1, r.notRegularFiles());
			assertEquals(0, r.deleted());
		} finally {
			try (Stream<Path> s = Files.walk(outside)) {
				s.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(p -> p.toFile().delete());
			}
		}
	}

	@Test
	public void refusesARelativeOrMissingDirectory() {
		assertThrows(IOException.class, () -> LegacyExportRetention.sweep(Path.of("exportdir"), CUTOFF, true));
		assertThrows(IOException.class, () -> LegacyExportRetention.sweep(dir.resolve("missing"), CUTOFF, true));
		assertThrows(IOException.class, () -> LegacyExportRetention.sweep(dir.getRoot(), CUTOFF, true));
	}

	// ------------------------------------------------------------------ settings

	@Test
	public void offAndDryRunByDefault() {
		LegacyExportRetention.Settings s = LegacyExportRetention.Settings.read(null, null, null);
		assertFalse(s.enabled());
		assertTrue(s.dryRun());
		assertEquals(30, s.days());
	}

	@Test
	public void onlyExactValuesEnableOrDelete() {
		assertTrue(LegacyExportRetention.Settings.read("true", null, null).enabled());
		assertTrue(LegacyExportRetention.Settings.read(" TRUE ", null, null).enabled());
		for (String v : List.of("", "yes", "1", "on", "ture")) {
			assertFalse(LegacyExportRetention.Settings.read(v, null, null).enabled(), v);
		}
		assertTrue(LegacyExportRetention.Settings.read("true", null, null).dryRun(), "dry run when first enabled");
		assertFalse(LegacyExportRetention.Settings.read("true", null, "false").dryRun());
		assertFalse(LegacyExportRetention.Settings.read("true", null, " False ").dryRun());
		for (String v : List.of("", "no", "0", "off", "flase", "true")) {
			assertTrue(LegacyExportRetention.Settings.read("true", null, v).dryRun(), v);
		}
	}

	@Test
	public void daysMustBeAWholeNumberOfAtLeastOne() {
		assertEquals(7, LegacyExportRetention.Settings.read("true", "7", null).days());
		assertEquals(30, LegacyExportRetention.Settings.read("true", " ", null).days());
		for (String v : List.of("0", "-1", "30d", "1.5", "x")) {
			assertThrows(IllegalArgumentException.class, () -> LegacyExportRetention.Settings.read("true", v, null), v);
		}
	}

	// ------------------------------------------------------------------ schedule

	@Test
	public void runsAtTheNextThreeOClock() {
		ZoneId zone = ZoneId.of("America/New_York");
		assertEquals(Duration.ofHours(1),
				LegacyExportRetention.delayToNextRun(ZonedDateTime.of(LocalDateTime.of(2026, 12, 9, 2, 0), zone)));
		assertEquals(Duration.ofHours(24),
				LegacyExportRetention.delayToNextRun(ZonedDateTime.of(LocalDateTime.of(2026, 12, 9, 3, 0), zone)));
		assertEquals(Duration.ofHours(23),
				LegacyExportRetention.delayToNextRun(ZonedDateTime.of(LocalDateTime.of(2026, 12, 9, 4, 0), zone)));
	}
}
