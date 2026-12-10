package cbit.vcell.message.server.data;

import cbit.vcell.resource.PropertyLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Retention for the legacy export directory ({@code vcell.export.baseDir.internal}): a daily sweep that removes
 * export files older than a set age.
 * <p>
 * <b>What it may remove</b>, and nothing else: a <em>regular file</em> (not a directory, not a symbolic link, not a
 * device or pipe) directly in the export directory (no recursion), whose name is an export job id with an export
 * file extension: {@code <id>.<ext>} or {@code <id>_<n>.<ext>}, where {@code <id>} is 1 to 19 decimal digits,
 * {@code <n>} 1 to 9 digits and {@code <ext>} one of {@link #EXTENSIONS} (any case), as {@code ExportServiceImpl}
 * names its outputs. Its modification time must be older than the cut-off. Everything else is counted and left.
 * <p>
 * <b>Off by default</b> ({@link PropertyLoader#exportLegacyRetentionEnabled}), and a <b>dry run by default</b> when on
 * ({@link PropertyLoader#exportLegacyRetentionDryRun}): only an explicit {@code false} lets it delete. A dry run
 * reports counts and bytes and touches nothing.
 * <p>
 * <b>One site per export volume.</b> The sweep judges files by age only, so it does not matter which site wrote a
 * file. Sites that mount the same export volume must not all enable it: one does, for all of them. It runs in the
 * data service, the writer of these files, which has one replica per site.
 * <p>
 * It runs once a day at {@link #DAILY_AT} (the JVM's time zone); a restart does not add a run, because the next run
 * is always the next {@link #DAILY_AT}.
 */
public final class LegacyExportRetention {

	private static final Logger lg = LogManager.getLogger(LegacyExportRetention.class);

	public static final int DEFAULT_DAYS = 30;
	public static final LocalTime DAILY_AT = LocalTime.of(3, 0);

	/** The extensions {@code ExportServiceImpl} gives the files it writes to the export directory. */
	static final Set<String> EXTENSIONS = Set.of("zip", "hdf5", "mov", "gif", "jpeg");

	/** {@code <id>.<ext>} or {@code <id>_<n>.<ext>}; the extension is checked against {@link #EXTENSIONS}. */
	static final Pattern LEGACY_EXPORT_FILE_NAME = Pattern.compile("[0-9]{1,19}(?:_[0-9]{1,9})?\\.([A-Za-z0-9]{1,8})");

	private LegacyExportRetention() {
	}

	// ------------------------------------------------------------------ settings

	/**
	 * @param enabled whether the sweep runs at all
	 * @param days    the age past which a file is removed; at least 1
	 * @param dryRun  whether the sweep only reports
	 */
	public record Settings(boolean enabled, int days, boolean dryRun) {
		public Settings {
			if (days < 1) {
				throw new IllegalArgumentException("legacy export retention must be at least 1 day, was " + days);
			}
		}

		/**
		 * Reads the settings. Only an exact {@code true} enables the sweep, and only an exact {@code false} turns its
		 * dry run off (both case-insensitive), so a misspelt value never deletes. A days value that is not a whole
		 * number of at least 1 is an error: the caller does not start the sweep.
		 */
		public static Settings read(String enabledValue, String daysValue, String dryRunValue) {
			boolean enabled = enabledValue != null && enabledValue.trim().equalsIgnoreCase("true");
			boolean dryRun = dryRunValue == null || !dryRunValue.trim().equalsIgnoreCase("false");
			int days = DEFAULT_DAYS;
			if (daysValue != null && !daysValue.isBlank()) {
				try {
					days = Integer.parseInt(daysValue.trim());
				} catch (NumberFormatException e) {
					throw new IllegalArgumentException("legacy export retention days is not a whole number: '" + daysValue + "'");
				}
			}
			return new Settings(enabled, days, dryRun);
		}

		static Settings fromProperties() {
			return read(PropertyLoader.getProperty(PropertyLoader.exportLegacyRetentionEnabled, null),
					PropertyLoader.getProperty(PropertyLoader.exportLegacyRetentionDays, null),
					PropertyLoader.getProperty(PropertyLoader.exportLegacyRetentionDryRun, null));
		}
	}

	// ------------------------------------------------------------------ one run

	/** A run's totals. Names of files are never part of it. */
	public record Result(boolean dryRun, Instant cutoff,
						 int entries, int otherNames, int notRegularFiles, int recent,
						 int expired, long expiredBytes,
						 int deleted, long deletedBytes, int failed) {
		@Override
		public String toString() {
			return (dryRun ? "DRY RUN (nothing deleted)" : "DELETE")
					+ ", cutoff " + cutoff
					+ ": " + entries + " entries; "
					+ "expired export files " + expired + " (" + expiredBytes + " bytes); "
					+ "deleted " + deleted + " (" + deletedBytes + " bytes); failed " + failed + "; "
					+ "left: recent export files " + recent + ", other names " + otherNames
					+ ", matching names that are not regular files " + notRegularFiles;
		}
	}

	/** Whether {@code fileName} is a legacy export file's name. */
	static boolean isLegacyExportFileName(String fileName) {
		Matcher m = LEGACY_EXPORT_FILE_NAME.matcher(fileName);
		return m.matches() && EXTENSIONS.contains(m.group(1).toLowerCase(Locale.ROOT));
	}

	/**
	 * One sweep of {@code exportDir}: removes (or, in a dry run, counts) the legacy export files modified before
	 * {@code cutoff}. Non-recursive; never follows a symbolic link.
	 *
	 * @throws IOException when the directory cannot be listed; nothing is removed then
	 */
	public static Result sweep(Path exportDir, Instant cutoff, boolean dryRun) throws IOException {
		if (!exportDir.isAbsolute() || exportDir.getNameCount() == 0) {
			throw new IOException("refusing to sweep '" + exportDir + "': not an absolute path below the root");
		}
		if (!Files.isDirectory(exportDir)) {
			throw new IOException("refusing to sweep '" + exportDir + "': not a directory");
		}
		int entries = 0, otherNames = 0, notRegular = 0, recent = 0, expired = 0, deleted = 0, failed = 0;
		long expiredBytes = 0, deletedBytes = 0;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(exportDir)) {
			for (Path entry : stream) {
				entries++;
				if (!isLegacyExportFileName(entry.getFileName().toString())) {
					otherNames++;
					continue;
				}
				BasicFileAttributes attrs;
				try {
					attrs = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
				} catch (NoSuchFileException e) {
					continue;  // gone since the listing
				} catch (IOException e) {
					failed++;
					// the exception message holds the path, i.e. a file name; log only its type
					lg.warn("legacy export retention: cannot read attributes of an entry: " + e.getClass().getSimpleName());
					continue;
				}
				if (!attrs.isRegularFile()) {
					notRegular++;
					continue;
				}
				if (!attrs.lastModifiedTime().toInstant().isBefore(cutoff)) {
					recent++;
					continue;
				}
				expired++;
				expiredBytes += attrs.size();
				if (dryRun) {
					continue;
				}
				try {
					if (Files.deleteIfExists(entry)) {
						deleted++;
						deletedBytes += attrs.size();
					}
				} catch (IOException e) {
					failed++;
					lg.warn("legacy export retention: cannot delete an expired file: " + e.getClass().getSimpleName());
				}
			}
		}
		return new Result(dryRun, cutoff, entries, otherNames, notRegular, recent, expired, expiredBytes,
				deleted, deletedBytes, failed);
	}

	// ------------------------------------------------------------------ schedule

	/** Time from {@code now} to the next {@link #DAILY_AT}; never zero, so a run never repeats in the same minute. */
	static Duration delayToNextRun(ZonedDateTime now) {
		ZonedDateTime next = now.toLocalDate().atTime(DAILY_AT).atZone(now.getZone());
		if (!next.isAfter(now)) {
			next = now.toLocalDate().plusDays(1).atTime(DAILY_AT).atZone(now.getZone());
		}
		return Duration.between(now, next);
	}

	/**
	 * Starts the daily sweep if the settings enable it, and logs either way.
	 *
	 * @return the scheduler, or {@code null} when the sweep is off or misconfigured
	 */
	static ScheduledExecutorService startIfEnabled(Path exportDir) {
		Settings settings;
		try {
			settings = Settings.fromProperties();
		} catch (IllegalArgumentException e) {
			lg.error("legacy export retention NOT started: " + e.getMessage());
			return null;
		}
		if (!settings.enabled()) {
			lg.info("legacy export retention DISABLED on this site (" + PropertyLoader.exportLegacyRetentionEnabled
					+ "!=true); export files in " + exportDir + " are kept");
			return null;
		}
		lg.info("legacy export retention ENABLED on this site: export files in " + exportDir + " older than "
				+ settings.days() + " days, daily at " + DAILY_AT + ", "
				+ (settings.dryRun() ? "DRY RUN (reports only)" : "DELETING")
				+ "; at most one site sharing this export volume may enable it");
		ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "legacy-export-retention");
			t.setDaemon(true);
			return t;
		});
		scheduleNext(scheduler, exportDir, settings, new AtomicReference<>());
		return scheduler;
	}

	/**
	 * The executor fires on a monotonic clock, the delay comes from the wall clock; if they disagree a wake-up can come
	 * just before {@link #DAILY_AT} and the next one just after it. {@code lastRunDate} keeps that to one run a day.
	 */
	private static void scheduleNext(ScheduledExecutorService scheduler, Path exportDir, Settings settings,
									 AtomicReference<LocalDate> lastRunDate) {
		Duration delay = delayToNextRun(ZonedDateTime.now(ZoneId.systemDefault()));
		scheduler.schedule(() -> {
			try {
				LocalDate today = LocalDate.now(ZoneId.systemDefault());
				if (!today.equals(lastRunDate.get())) {
					lastRunDate.set(today);
					runOnce(exportDir, settings);
				}
			} finally {
				scheduleNext(scheduler, exportDir, settings, lastRunDate);
			}
		}, delay.toMillis(), TimeUnit.MILLISECONDS);
	}

	static void runOnce(Path exportDir, Settings settings) {
		long start = System.nanoTime();
		Instant cutoff = Instant.now().minus(Duration.ofDays(settings.days()));
		try {
			Result result = sweep(exportDir, cutoff, settings.dryRun());
			lg.info("legacy export retention run, " + settings.days() + " days, " + exportDir + ": " + result
					+ "; took " + Duration.ofNanos(System.nanoTime() - start).toSeconds() + " s");
		} catch (Throwable e) {
			lg.error("legacy export retention run failed for " + exportDir + ": " + e.getMessage(), e);
		}
	}
}
