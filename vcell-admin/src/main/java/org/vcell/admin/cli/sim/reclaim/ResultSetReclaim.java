package org.vcell.admin.cli.sim.reclaim;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Safe reclaim of orphaned simulation-result files: the replacement for {@code ResultSetCrawler --remove} and
 * {@code DBBackupAndClean delsimsdisk2}. Usage and procedure: {@code docs/ops/result-set-reclaim.md}.
 * <p>
 * Four modes:
 * <ul>
 *   <li>{@link #report()}: classify every entry and write a TSV report and a summary. Writes nothing to storage.</li>
 *   <li>{@link #quarantine}: rename the orphan candidates of a reviewed report into a holding directory on the
 *       same filesystem, after re-checking each one; writes a manifest.</li>
 *   <li>{@link #restore}: move a manifest's entries back.</li>
 *   <li>{@link #purge}: delete a manifest's quarantined entries after the waiting period.</li>
 *   <li>{@link #verify}: reconcile a manifest with the holding directories (read-only).</li>
 * </ul>
 * Classification is {@link ResultSetClassifier}; only {@link EntryClass#ORPHAN_CANDIDATE} is ever acted on.
 */
public final class ResultSetReclaim {

    /** The holding directory, directly under each root. Never scanned as a user directory. */
    public static final String QUARANTINE_DIR_NAME = ".vcell-reclaim-quarantine";

    public static final int EXIT_OK = 0;
    /** an error: something failed, or an entry could not be verified and was skipped */
    public static final int EXIT_ERROR = 1;
    /** a safety gate aborted the run */
    public static final int EXIT_ABORTED = 2;
    /** report only: the report is complete, but at least one user failed a per-user gate (see the summary) */
    public static final int EXIT_GATED = 3;

    static final List<String> REPORT_COLUMNS = List.of(
            "root", "user", "name", "class", "reason", "key", "style", "type", "bytes", "mtime_ms", "mtime_utc", "entries");
    static final List<String> MANIFEST_COLUMNS = List.of(
            "run_id", "state", "root", "user", "name", "type", "bytes", "mtime_ms", "quarantined_at_ms", "quarantine_path");

    private static final DateTimeFormatter UTC = DateTimeFormatter.ISO_INSTANT;

    /** Run settings. Defaults are the documented safe values. */
    public static final class Settings {
        /** labelled roots, e.g. {@code primary -> /simdata}; scanned separately */
        public final Map<String, Path> roots = new LinkedHashMap<>();
        public Path outputDir;
        /** required for every mode but report; empty in report means all users */
        public final Set<String> users = new LinkedHashSet<>();
        /** the operator's statement of the database expected; the run aborts unless it matches */
        public LiveKeySource.DatabaseIdentity expectedDatabase;
        public long minSimulationRows = SIMULATION_ROWS_FLOOR;
        public boolean forceLowKeyCount = false;
        public final Set<String> allowEmptyKeyUsers = new LinkedHashSet<>();
        public double maxOrphanFraction = 0.5;
        public final Set<String> allowHighOrphanFractionUsers = new LinkedHashSet<>();
        public int minAgeDays = 30;
        public long paceMsBetweenUsers = 2000;
        public Clock clock = Clock.systemUTC();
    }

    /** Test-only switches; each safety rule can be disabled to prove that a test depends on it. */
    record Safety(boolean floorGate, boolean identityGate, boolean emptyUserGate, boolean fractionGate,
                  boolean recheckReviewedRow, boolean recheckLiveKey, boolean recheckFinalLstat,
                  boolean purgeWaitingPeriod, boolean userScopeRequired, boolean snapshotSanity) {
        static final Safety ALL = new Safety(true, true, true, true, true, true, true, true, true, true);

        Safety withFloorGate(boolean b) {
            return new Safety(b, identityGate, emptyUserGate, fractionGate, recheckReviewedRow, recheckLiveKey, recheckFinalLstat, purgeWaitingPeriod, userScopeRequired, snapshotSanity);
        }

        Safety withIdentityGate(boolean b) {
            return new Safety(floorGate, b, emptyUserGate, fractionGate, recheckReviewedRow, recheckLiveKey, recheckFinalLstat, purgeWaitingPeriod, userScopeRequired, snapshotSanity);
        }

        Safety withEmptyUserGate(boolean b) {
            return new Safety(floorGate, identityGate, b, fractionGate, recheckReviewedRow, recheckLiveKey, recheckFinalLstat, purgeWaitingPeriod, userScopeRequired, snapshotSanity);
        }

        Safety withFractionGate(boolean b) {
            return new Safety(floorGate, identityGate, emptyUserGate, b, recheckReviewedRow, recheckLiveKey, recheckFinalLstat, purgeWaitingPeriod, userScopeRequired, snapshotSanity);
        }

        Safety withRecheckReviewedRow(boolean b) {
            return new Safety(floorGate, identityGate, emptyUserGate, fractionGate, b, recheckLiveKey, recheckFinalLstat, purgeWaitingPeriod, userScopeRequired, snapshotSanity);
        }

        Safety withRecheckLiveKey(boolean b) {
            return new Safety(floorGate, identityGate, emptyUserGate, fractionGate, recheckReviewedRow, b, recheckFinalLstat, purgeWaitingPeriod, userScopeRequired, snapshotSanity);
        }

        Safety withRecheckFinalLstat(boolean b) {
            return new Safety(floorGate, identityGate, emptyUserGate, fractionGate, recheckReviewedRow, recheckLiveKey, b, purgeWaitingPeriod, userScopeRequired, snapshotSanity);
        }

        Safety withPurgeWaitingPeriod(boolean b) {
            return new Safety(floorGate, identityGate, emptyUserGate, fractionGate, recheckReviewedRow, recheckLiveKey, recheckFinalLstat, b, userScopeRequired, snapshotSanity);
        }

        Safety withUserScopeRequired(boolean b) {
            return new Safety(floorGate, identityGate, emptyUserGate, fractionGate, recheckReviewedRow, recheckLiveKey, recheckFinalLstat, purgeWaitingPeriod, b, snapshotSanity);
        }

        Safety withSnapshotSanity(boolean b) {
            return new Safety(floorGate, identityGate, emptyUserGate, fractionGate, recheckReviewedRow, recheckLiveKey, recheckFinalLstat, purgeWaitingPeriod, userScopeRequired, b);
        }
    }

    /** The smallest age guard the tool accepts, in days. */
    public static final int MIN_AGE_DAYS_FLOOR = 7;
    /** The built-in vc_simulation floor; a smaller --min-simulation-rows needs --force-low-key-count. */
    public static final long SIMULATION_ROWS_FLOOR = 500_000;

    /** A safety gate stopped the run. */
    public static class AbortException extends Exception {
        public AbortException(String message) {
            super(message);
        }
    }

    interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    /** The quarantine rename; a test seam for failures such as a lost NFS reply. */
    interface Mover {
        void move(Path source, Path target) throws IOException;
    }

    private final LiveKeySource source;
    private final Settings settings;
    private final PrintStream out;
    private final String runId;
    Safety safety = Safety.ALL;
    ResultSetClassifier.Rules rules = ResultSetClassifier.Rules.ALL;
    Sleeper sleeper = Thread::sleep;
    Mover mover = ResultSetReclaim::moveNoClobber;

    public ResultSetReclaim(LiveKeySource source, Settings settings, PrintStream out) {
        this.source = source;
        this.settings = settings;
        this.out = out;
        // one spelling of every root, everywhere: reports, manifests, and the restore/purge path checks compare them
        Map<String, Path> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Path> r : settings.roots.entrySet()) {
            normalized.put(r.getKey(), r.getValue().toAbsolutePath().normalize());
        }
        settings.roots.clear();
        settings.roots.putAll(normalized);
        this.runId = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(settings.clock.instant());
    }

    public String runId() {
        return runId;
    }

    // ------------------------------------------------------------------------------------------------ scanning

    /** The classified contents of one user directory under one root. */
    public record UserScan(String rootLabel, Path root, String user, List<ResultSetClassifier.Classified> rows,
                           int ownedKeyCount, Map<String, String> unreadableLogs) {

        long count(EntryClass c) {
            return rows.stream().filter(r -> r.entryClass() == c).count();
        }

        long simIdEntries() {
            return rows.stream().filter(r -> r.entry().name().startsWith("SimID_")).count();
        }

        double orphanFraction() {
            long total = simIdEntries();
            return total == 0 ? 0.0 : (double) count(EntryClass.ORPHAN_CANDIDATE) / total;
        }

        Map<String, ResultSetClassifier.Classified> byName() {
            Map<String, ResultSetClassifier.Classified> byName = new HashMap<>(rows.size() * 2);
            for (ResultSetClassifier.Classified r : rows) {
                byName.put(r.entry().name(), r);
            }
            return byName;
        }
    }

    long ageCutoffMs() {
        return settings.clock.millis() - settings.minAgeDays * 86_400_000L;
    }

    /**
     * Lists the directory (lstat), then classifies it against live keys.
     * <p>
     * With {@code globalKeys == null} (quarantine) a fresh snapshot is taken <b>after</b> the listing, so a key
     * created while the directory was being listed is not missed (catalog W3). With a snapshot passed in (report),
     * the snapshot is older than the listing; report is advisory, and quarantine re-classifies before acting.
     *
     * @param globalKeys a snapshot to reuse (report), or null to take a fresh one after listing (quarantine)
     */
    UserScan scanUser(String rootLabel, Path root, String user, LiveKeys globalKeys) throws Exception {
        Path userDir = root.resolve(user);
        List<DirectoryEntry> entries = DirectoryEntry.list(userDir);
        LiveKeys global = globalKeys != null ? globalKeys : takeSnapshot();
        LiveKeys owned = source.userOwnedKeys(user);
        LiveKeys live = LiveKeys.union(global, owned);
        long cutoff = ageCutoffMs();
        ResultSetClassifier first = new ResultSetClassifier(live, LogClaims.none(), cutoff, rules);
        List<ResultSetClassifier.Classified> rows = first.classify(entries);
        Map<String, String> unreadable = Map.of();
        boolean needLogs = rows.stream().anyMatch(r -> r.entryClass() != EntryClass.CLAIMED
                && r.entryClass() != EntryClass.SYMLINK && !r.key().isEmpty());
        if (needLogs) {
            // only unclaimed SimID_ entries can be changed by a log claim; reading logs otherwise is wasted I/O
            LogClaims logClaims = LogClaims.read(userDir.toFile(), user, entries, live);
            rows = new ResultSetClassifier(live, logClaims, cutoff, rules).classify(entries);
            unreadable = logClaims.unreadableLogs();
        }
        return new UserScan(rootLabel, root, user, rows, owned.size(), unreadable);
    }

    /** The per-user gates; returns the reasons the user fails them (empty if it passes). */
    List<String> userGateFailures(UserScan scan) {
        List<String> failures = new ArrayList<>();
        if (safety.emptyUserGate && scan.ownedKeyCount() == 0 && !settings.allowEmptyKeyUsers.contains(scan.user())) {
            failures.add("user " + scan.user() + " owns no simulation or field-data rows (allow with --allow-empty-user "
                    + scan.user() + " after review)");
        }
        if (safety.fractionGate && scan.orphanFraction() > settings.maxOrphanFraction
                && !settings.allowHighOrphanFractionUsers.contains(scan.user())) {
            failures.add(String.format("user %s: %.1f%% of SimID_ entries under %s are orphan candidates, above %.1f%% "
                            + "(allow with --allow-high-orphan-fraction %s after review)",
                    scan.user(), 100 * scan.orphanFraction(), scan.rootLabel(), 100 * settings.maxOrphanFraction, scan.user()));
        }
        return failures;
    }

    /**
     * A global live-key snapshot, sanity-checked: it must not be empty, and it must hold at least as many keys as
     * {@code vc_simulation} has rows (every row's id is in it). A short snapshot means a partial answer.
     */
    LiveKeys takeSnapshot() throws Exception {
        LiveKeys global = source.globalLiveKeys();
        if (safety.snapshotSanity) {
            long simRows = source.simulationRowCount();
            if (global.isEmpty()) {
                throw new AbortException("live-key snapshot is empty");
            }
            if (global.size() < simRows) {
                throw new AbortException("live-key snapshot has " + global.size() + " keys, fewer than the "
                        + simRows + " vc_simulation rows: a partial answer");
            }
        }
        return global;
    }

    /** Rejects settings that would weaken a gate below its floor. */
    void validateSettings() throws AbortException {
        if (settings.minAgeDays < MIN_AGE_DAYS_FLOOR) {
            throw new AbortException("--min-age-days " + settings.minAgeDays + " is below the minimum of " + MIN_AGE_DAYS_FLOOR);
        }
        if (!(settings.maxOrphanFraction > 0.0 && settings.maxOrphanFraction < 1.0)) {
            throw new AbortException("--max-orphan-fraction " + settings.maxOrphanFraction + " must be above 0 and below 1");
        }
        if (settings.minSimulationRows < SIMULATION_ROWS_FLOOR && !settings.forceLowKeyCount) {
            throw new AbortException("--min-simulation-rows " + settings.minSimulationRows + " is below the floor of "
                    + SIMULATION_ROWS_FLOOR + "; add --force-low-key-count to allow it");
        }
        if (settings.paceMsBetweenUsers < 0) {
            throw new AbortException("--pace-ms must not be negative");
        }
    }

    /** Global gates: database identity and the live-key floor. Throws if any fails. */
    void checkGlobalGates() throws Exception {
        LiveKeySource.DatabaseIdentity actual = source.identity();
        out.println("database: " + actual);
        if (safety.identityGate) {
            if (settings.expectedDatabase == null) {
                throw new AbortException("no expected database given: confirm the database above with --expect-db-url and --expect-db-user");
            }
            if (!Objects.equals(actual.url(), settings.expectedDatabase.url()) || !Objects.equals(actual.user(), settings.expectedDatabase.user())) {
                throw new AbortException("database is " + actual + ", but expected " + settings.expectedDatabase);
            }
        }
        long simRows = source.simulationRowCount();
        long extRows = source.externalDataRowCount();
        out.println("vc_simulation rows: " + simRows + ", vc_externaldata rows: " + extRows);
        if (safety.floorGate && !settings.forceLowKeyCount) {
            if (simRows < settings.minSimulationRows) {
                throw new AbortException("sanity check failed: " + simRows + " vc_simulation rows, expected at least "
                        + settings.minSimulationRows + " (wrong or partial database?)");
            }
            if (extRows <= 0) {
                throw new AbortException("sanity check failed: no vc_externaldata rows (wrong or partial database?)");
            }
        }
    }

    private void checkOutputDirOutsideRoots() throws AbortException, IOException {
        Path output = settings.outputDir.toRealPath();
        for (Path root : settings.roots.values()) {
            Path realRoot = root.toRealPath();
            if (output.startsWith(realRoot)) {
                throw new AbortException("output directory " + output + " is inside root " + realRoot + ": reports must not be written to storage");
            }
        }
    }

    private void pace(boolean first) throws InterruptedException {
        if (!first && settings.paceMsBetweenUsers > 0) {
            sleeper.sleep(settings.paceMsBetweenUsers);
        }
    }

    // ------------------------------------------------------------------------------------------------ report

    private static final class Totals {
        final Map<EntryClass, long[]> byClass = new EnumMap<>(EntryClass.class);

        void add(EntryClass c, long bytes) {
            long[] t = byClass.computeIfAbsent(c, k -> new long[2]);
            t[0]++;
            t[1] += bytes;
        }
    }

    /**
     * Classifies every selected user directory and writes {@code reclaim-report-<run>.tsv} and
     * {@code reclaim-summary-<run>.tsv} to the output directory. Reads storage and the database only.
     */
    public int report() {
        try {
            validateSettings();
            checkGlobalGates();
            checkOutputDirOutsideRoots();
            LiveKeys global = takeSnapshot();
            Set<String> knownUsers = source.knownUserids();
            out.println("live keys (all owners, parents, field data): " + global.size() + ", known users: " + knownUsers.size());
            int errors = 0;
            for (String user : settings.users) {
                if (!knownUsers.contains(user)) {
                    errors++;
                    out.println("ERROR: --user " + user + " is not a known userid; not scanned");
                }
            }
            Path reportPath = settings.outputDir.resolve("reclaim-report-" + runId + ".tsv");
            Path summaryPath = settings.outputDir.resolve("reclaim-summary-" + runId + ".tsv");
            Map<String, Totals> totals = new TreeMap<>();
            List<String> gateFailures = new ArrayList<>();
            try (Tsv.Writer report = new Tsv.Writer(reportPath, header("report"), REPORT_COLUMNS)) {
                boolean first = true;
                for (Map.Entry<String, Path> rootEntry : settings.roots.entrySet()) {
                    String label = rootEntry.getKey();
                    Path root = rootEntry.getValue();
                    List<DirectoryEntry> top = DirectoryEntry.listTop(root);
                    for (DirectoryEntry dirEntry : top) {
                        String name = dirEntry.name();
                        if (name.equals(QUARANTINE_DIR_NAME)) {
                            continue;
                        }
                        boolean selected = settings.users.isEmpty() || settings.users.contains(name);
                        if (!knownUsers.contains(name)) {
                            if (settings.users.isEmpty()) {
                                writeRow(report, label, root, name, "", new ResultSetClassifier.Classified(dirEntry,
                                        EntryClass.UNKNOWN_USER_DIR, "top-level entry whose name is not a known userid; not scanned", "", ""));
                                totals.computeIfAbsent(label + "\t(unknown)", k -> new Totals()).add(EntryClass.UNKNOWN_USER_DIR, dirEntry.bytes());
                            }
                            continue;
                        }
                        if (!selected) {
                            continue;
                        }
                        if (dirEntry.type() != DirectoryEntry.Type.DIRECTORY) {
                            EntryClass c = dirEntry.type() == DirectoryEntry.Type.SYMLINK ? EntryClass.SYMLINK : EntryClass.UNCLASSIFIED;
                            writeRow(report, label, root, name, "", new ResultSetClassifier.Classified(dirEntry, c,
                                    "user directory is a " + dirEntry.type().label() + "; not scanned"
                                            + (dirEntry.linkTarget() != null ? " (-> " + dirEntry.linkTarget() + ")" : ""), "", ""));
                            totals.computeIfAbsent(label + "\t" + name, k -> new Totals()).add(c, dirEntry.bytes());
                            continue;
                        }
                        pace(first);
                        first = false;
                        UserScan scan;
                        try {
                            scan = scanUser(label, root, name, global);
                        } catch (Exception e) {
                            errors++;
                            out.println("ERROR scanning " + root.resolve(name) + ": " + e);
                            continue;
                        }
                        Totals t = totals.computeIfAbsent(label + "\t" + name, k -> new Totals());
                        for (ResultSetClassifier.Classified row : scan.rows()) {
                            writeRow(report, label, root, name, name, row);
                            t.add(row.entryClass(), row.entry().bytes());
                        }
                        for (Map.Entry<String, String> u : scan.unreadableLogs().entrySet()) {
                            out.println("note: " + root.resolve(name).resolve(u.getKey()) + " not read: " + u.getValue());
                        }
                        for (String failure : userGateFailures(scan)) {
                            gateFailures.add(failure);
                            out.println("GATE: " + failure);
                        }
                    }
                }
            }
            writeSummary(summaryPath, totals, gateFailures);
            out.println("report: " + reportPath);
            out.println("summary: " + summaryPath);
            if (errors > 0) {
                return EXIT_ERROR;
            }
            return gateFailures.isEmpty() ? EXIT_OK : EXIT_GATED;
        } catch (AbortException e) {
            out.println("ABORTED: " + e.getMessage());
            return EXIT_ABORTED;
        } catch (Exception e) {
            out.println("ERROR: " + e);
            return EXIT_ERROR;
        }
    }

    private List<String> header(String what) {
        List<String> lines = new ArrayList<>();
        lines.add("vcell-admin result-set-reclaim " + what + ", run " + runId);
        lines.add("roots: " + settings.roots);
        lines.add("users: " + (settings.users.isEmpty() ? "(all known users)" : settings.users));
        lines.add("age guard: " + settings.minAgeDays + " days (cutoff " + UTC.format(Instant.ofEpochMilli(ageCutoffMs())) + ")");
        return lines;
    }

    private static void writeRow(Tsv.Writer report, String label, Path root, String user, String dirUser,
                                 ResultSetClassifier.Classified row) throws IOException {
        DirectoryEntry e = row.entry();
        report.writeRow(List.of(
                label + "=" + root.toString(),
                user,
                dirUser.isEmpty() ? "" : e.name(),
                row.entryClass().label(),
                row.reason(),
                row.key(),
                row.style(),
                e.type().label(),
                Long.toString(e.bytes()),
                Long.toString(e.mtimeMs()),
                UTC.format(Instant.ofEpochMilli(e.mtimeMs())),
                Long.toString(e.entries())));
    }

    private void writeSummary(Path summaryPath, Map<String, Totals> totals, List<String> gateFailures) throws IOException {
        List<String> comments = header("summary");
        for (String failure : gateFailures) {
            comments.add("GATE: " + failure);
        }
        Map<EntryClass, long[]> grand = new EnumMap<>(EntryClass.class);
        try (Tsv.Writer summary = new Tsv.Writer(summaryPath, comments, List.of("root", "user", "class", "count", "bytes"))) {
            for (Map.Entry<String, Totals> t : totals.entrySet()) {
                String[] rootUser = t.getKey().split("\t", 2);
                for (Map.Entry<EntryClass, long[]> c : t.getValue().byClass.entrySet()) {
                    summary.writeRow(List.of(rootUser[0], rootUser[1], c.getKey().label(),
                            Long.toString(c.getValue()[0]), Long.toString(c.getValue()[1])));
                    long[] g = grand.computeIfAbsent(c.getKey(), k -> new long[2]);
                    g[0] += c.getValue()[0];
                    g[1] += c.getValue()[1];
                }
            }
            for (Map.Entry<EntryClass, long[]> g : grand.entrySet()) {
                summary.writeRow(List.of("(all)", "(all)", g.getKey().label(), Long.toString(g.getValue()[0]), Long.toString(g.getValue()[1])));
            }
        }
        out.println("summary (all roots and users):");
        for (Map.Entry<EntryClass, long[]> g : grand.entrySet()) {
            out.printf("  %-17s %10d entries %18d bytes%n", g.getKey().label(), g.getValue()[0], g.getValue()[1]);
        }
    }

    // ------------------------------------------------------------------------------------------------ quarantine

    private void requireUsers(String mode) throws AbortException {
        if (safety.userScopeRequired && settings.users.isEmpty()) {
            throw new AbortException(mode + " requires --user (one or more); there is no all-users mode");
        }
    }

    private static String rootKey(String label, Path root) {
        return label + "=" + root.toString();
    }

    private static Path quarantineRunDir(Path root, String runId) {
        return root.resolve(QUARANTINE_DIR_NAME).resolve(runId);
    }

    private static boolean validName(String name) {
        return !name.isEmpty() && !name.contains("/") && !name.equals(".") && !name.equals("..");
    }

    /** A database check failed while verifying an entry: stop the run without acting. */
    private static final class DatabaseCheckFailed extends AbortException {
        DatabaseCheckFailed(String message) {
            super(message);
        }
    }

    /**
     * Renames the orphan candidates listed in a reviewed report into {@code <root>/.vcell-reclaim-quarantine/<run>/<user>/}.
     * Acts only on rows of class {@code orphan_candidate}, for the given (known) users, that still classify as orphan
     * candidates with the same type, size and mtime. Writes {@code reclaim-manifest-<run>.tsv}: an {@code intent} row
     * before each rename and a {@code done} row after it, so an entry is never in quarantine without a manifest row.
     */
    public int quarantine(Path reviewedReport, boolean confirm) {
        try {
            if (!confirm) {
                throw new AbortException("quarantine renames files: re-run with --confirm");
            }
            requireUsers("quarantine");
            validateSettings();
            checkGlobalGates();
            checkOutputDirOutsideRoots();
            Set<String> knownUsers = source.knownUserids();
            for (String user : settings.users) {
                if (!knownUsers.contains(user)) {
                    throw new AbortException("--user " + user + " is not a known userid");
                }
            }

            // validate the whole list before acting on anything
            List<Map<String, String>> rows = Tsv.read(reviewedReport, REPORT_COLUMNS);
            Map<String, Map<String, Map<String, Map<String, String>>>> byRootUser = new LinkedHashMap<>();
            Map<String, String> rootLabels = new HashMap<>();
            for (Map.Entry<String, Path> r : settings.roots.entrySet()) {
                rootLabels.put(rootKey(r.getKey(), r.getValue()), r.getKey());
            }
            int ignored = 0;
            int duplicates = 0;
            for (Map<String, String> row : rows) {
                if (!EntryClass.ORPHAN_CANDIDATE.label().equals(row.get("class"))) {
                    ignored++;
                    continue;
                }
                String user = row.get("user");
                if (!settings.users.contains(user)) {
                    throw new AbortException("list row for user '" + user + "' (" + row.get("name") + ") is outside --user " + settings.users);
                }
                if (!rootLabels.containsKey(row.get("root"))) {
                    throw new AbortException("list row root '" + row.get("root") + "' is not a configured root " + rootLabels.keySet());
                }
                String name = row.get("name");
                if (!validName(name)) {
                    throw new AbortException("list row has an invalid name '" + name + "'");
                }
                Map<String, Map<String, String>> userRows = byRootUser.computeIfAbsent(row.get("root"), k -> new LinkedHashMap<>())
                        .computeIfAbsent(user, k -> new LinkedHashMap<>());
                if (userRows.putIfAbsent(name, row) != null) {
                    duplicates++;
                    out.println("duplicate list row ignored: " + user + "/" + name);
                }
            }
            out.println("reviewed list: " + rows.size() + " rows, " + (rows.size() - ignored) + " orphan candidates, "
                    + ignored + " other rows ignored, " + duplicates + " duplicates ignored");

            Path manifestPath = settings.outputDir.resolve("reclaim-manifest-" + runId + ".tsv");
            int errors = 0;
            int moved = 0;
            try (Tsv.Writer manifest = new Tsv.Writer(manifestPath, header("quarantine manifest"), MANIFEST_COLUMNS)) {
                boolean first = true;
                for (String user : settings.users) {
                    for (Map.Entry<String, Path> rootEntry : settings.roots.entrySet()) {
                        String label = rootEntry.getKey();
                        Path root = rootEntry.getValue();
                        Map<String, Map<String, String>> userRows = byRootUser.getOrDefault(rootKey(label, root), Map.of()).getOrDefault(user, Map.of());
                        if (userRows.isEmpty()) {
                            continue;
                        }
                        Path userDir = root.resolve(user);
                        BasicFileAttributes dirAttrs = Files.readAttributes(userDir, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                        if (!dirAttrs.isDirectory() || dirAttrs.isSymbolicLink()) {
                            throw new AbortException(userDir + " is not a real directory");
                        }
                        pace(first);
                        first = false;
                        // fresh scan: listing first, then a new (sanity-checked) key snapshot, then classification
                        UserScan scan = scanUser(label, root, user, null);
                        List<String> failures = userGateFailures(scan);
                        if (!failures.isEmpty()) {
                            throw new AbortException(String.join("; ", failures));
                        }
                        Path holding = quarantineRunDir(root, runId).resolve(user);
                        Map<String, ResultSetClassifier.Classified> byName = scan.byName();
                        for (Map<String, String> row : userRows.values()) {
                            String name = row.get("name");
                            Path source = userDir.resolve(name);
                            Path target = holding.resolve(name);
                            DirectoryEntry checked;
                            try {
                                String problem = recheck(scan, byName.get(name), row);
                                if (problem != null) {
                                    errors++;
                                    out.println("SKIPPED " + source + ": " + problem);
                                    continue;
                                }
                                checked = byName.get(name).entry();
                                Files.createDirectories(holding);
                            } catch (DatabaseCheckFailed e) {
                                throw e;
                            } catch (NoSuchFileException e) {
                                errors++;
                                out.println("SKIPPED " + source + ": vanished (" + e.getMessage() + ")");
                                continue;
                            } catch (IOException e) {
                                errors++;
                                out.println("SKIPPED " + source + ": " + e);
                                continue;
                            }
                            // the intent row is on disk before the rename; a failure to write it stops the run
                            manifest.writeRow(manifestRow(STATE_INTENT, label, root, user, checked, target));
                            try {
                                mover.move(source, target);
                            } catch (IOException e) {
                                if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS) && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                                    // e.g. a lost NFS rename reply: the retry reports ENOENT, but the rename happened
                                    out.println("note: " + source + ": " + e + ", but the entry is in quarantine; recorded as done");
                                } else {
                                    errors++;
                                    out.println("FAILED to quarantine " + source + ": " + e);
                                    continue;
                                }
                            }
                            manifest.writeRow(manifestRow(STATE_DONE, label, root, user, checked, target));
                            moved++;
                            out.println("quarantined " + source + " -> " + target);
                        }
                    }
                }
            }
            out.println("quarantined " + moved + " entries; manifest: " + manifestPath);
            return errors > 0 ? EXIT_ERROR : EXIT_OK;
        } catch (AbortException e) {
            out.println("ABORTED: " + e.getMessage());
            return EXIT_ABORTED;
        } catch (Exception e) {
            out.println("ERROR: " + e);
            return EXIT_ERROR;
        }
    }

    private List<String> manifestRow(String state, String label, Path root, String user, DirectoryEntry e, Path target) {
        return List.of(runId, state, rootKey(label, root), user, e.name(), e.type().label(),
                Long.toString(e.bytes()), Long.toString(e.mtimeMs()), Long.toString(settings.clock.millis()), target.toString());
    }

    /**
     * Why a reviewed row may not be acted on now, or null if it may. Throws {@link NoSuchFileException} if the entry
     * vanished, and {@link DatabaseCheckFailed} if the per-key database check could not be made.
     */
    private String recheck(UserScan scan, ResultSetClassifier.Classified now, Map<String, String> row) throws IOException, DatabaseCheckFailed {
        String name = row.get("name");
        if (now == null) {
            return "no longer exists";
        }
        if (now.entryClass() != EntryClass.ORPHAN_CANDIDATE) {
            return "now classifies as " + now.entryClass().label() + " (" + now.reason() + ")";
        }
        DirectoryEntry e = now.entry();
        if (safety.recheckReviewedRow) {
            if (!e.type().label().equals(row.get("type"))) {
                return "type changed: reviewed " + row.get("type") + ", now " + e.type().label();
            }
            if (!Long.toString(e.bytes()).equals(row.get("bytes"))) {
                return "size changed: reviewed " + row.get("bytes") + ", now " + e.bytes();
            }
            if (!Long.toString(e.mtimeMs()).equals(row.get("mtime_ms"))) {
                return "mtime changed: reviewed " + row.get("mtime_ms") + ", now " + e.mtimeMs();
            }
        }
        if (safety.recheckLiveKey) {
            // a targeted, per-key database check just before acting; a failed query stops the run
            String key = now.key();
            if (!key.isEmpty() && key.length() <= 18) {
                boolean live;
                try {
                    live = source.isLiveKey(Long.parseLong(key));
                } catch (Exception ex) {
                    throw new DatabaseCheckFailed("database check of key " + key + " failed (" + ex + "); stopping without acting");
                }
                if (live) {
                    return "key " + key + " is live in the database now";
                }
            }
        }
        if (safety.recheckFinalLstat) {
            // a last lstat, right before the rename
            DirectoryEntry current = DirectoryEntry.read(scan.root().resolve(scan.user()).resolve(name));
            if (current.type() != e.type() || current.bytes() != e.bytes() || current.mtimeMs() != e.mtimeMs()) {
                return "changed during the run";
            }
        }
        return null;
    }

    /**
     * Moves one entry without ever replacing an existing target. A file is hard-linked to the target, which fails if
     * the target exists in any form or is on another filesystem, and the source name is then removed: the data is
     * never copied and at every instant reachable under at least one name. A directory is renamed with
     * {@code ATOMIC_MOVE} after checking that the target does not exist; rename(2) itself refuses a non-empty
     * directory or a file as target, and the only residual race (an <i>empty</i> directory created at the target
     * between the check and the rename) loses nothing but that empty directory.
     */
    static void moveNoClobber(Path source, Path target) throws IOException {
        BasicFileAttributes a = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (a.isSymbolicLink()) {
            throw new IOException("refusing to move a symbolic link: " + source);
        }
        if (a.isRegularFile()) {
            Files.createLink(target, source);
            Files.delete(source);
            return;
        }
        if (a.isDirectory()) {
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new FileAlreadyExistsException(target.toString());
            }
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            return;
        }
        throw new IOException("refusing to move something that is neither a file nor a directory: " + source);
    }

    // ------------------------------------------------------------------------------------------------ manifests

    static final String STATE_INTENT = "intent";
    static final String STATE_DONE = "done";

    /** One quarantined (or attempted) entry; {@code done} is false when only the intent row was written. */
    private record ManifestEntry(String runId, String root, String user, String name, String type, long bytes,
                                 long quarantinedAtMs, Path quarantinePath, boolean done) {
    }

    private List<ManifestEntry> readManifest(Path manifest) throws IOException, AbortException {
        Map<String, ManifestEntry> entries = new LinkedHashMap<>();
        for (Map<String, String> row : Tsv.read(manifest, MANIFEST_COLUMNS)) {
            String name = row.get("name");
            if (!validName(name) || !validName(row.get("user")) || !validName(row.get("run_id"))) {
                throw new AbortException("manifest row has an invalid run, user or name: " + row);
            }
            String state = row.get("state");
            if (!STATE_INTENT.equals(state) && !STATE_DONE.equals(state)) {
                throw new AbortException("manifest row has an unknown state '" + state + "'");
            }
            Path rootPath = configuredRoot(row.get("root"));
            Path qpath = Path.of(row.get("quarantine_path")).toAbsolutePath().normalize();
            Path expected = quarantineRunDir(rootPath, row.get("run_id")).resolve(row.get("user")).resolve(name);
            if (!qpath.equals(expected) || !qpath.startsWith(rootPath.resolve(QUARANTINE_DIR_NAME))) {
                throw new AbortException("manifest quarantine path " + qpath + " is not where this tool puts it (" + expected + ")");
            }
            String id = row.get("root") + "\t" + row.get("user") + "\t" + name + "\t" + qpath;
            ManifestEntry previous = entries.get(id);
            boolean done = STATE_DONE.equals(state) || (previous != null && previous.done());
            long at = previous != null ? previous.quarantinedAtMs() : Long.parseLong(row.get("quarantined_at_ms"));
            entries.put(id, new ManifestEntry(row.get("run_id"), row.get("root"), row.get("user"), name, row.get("type"),
                    Long.parseLong(row.get("bytes")), at, qpath, done));
        }
        return new ArrayList<>(entries.values());
    }

    private Path configuredRoot(String rootKey) throws AbortException {
        for (Map.Entry<String, Path> r : settings.roots.entrySet()) {
            if (rootKey(r.getKey(), r.getValue()).equals(rootKey)) {
                return r.getValue();
            }
        }
        throw new AbortException("manifest root '" + rootKey + "' is not a configured root " + settings.roots
                + " (roots are compared after toAbsolutePath().normalize())");
    }

    private static boolean sameFile(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Moves every manifest entry of the given users back. Entries with only an intent row are reconciled against the
     * holding directory: present there means the rename happened, so it is restored too.
     */
    public int restore(Path manifest) {
        try {
            requireUsers("restore");
            List<ManifestEntry> rows = readManifest(manifest);
            int errors = 0;
            int restored = 0;
            for (ManifestEntry row : rows) {
                if (!settings.users.contains(row.user())) {
                    continue;
                }
                Path original = configuredRoot(row.root()).resolve(row.user()).resolve(row.name());
                Path q = row.quarantinePath();
                try {
                    if (!Files.exists(q, LinkOption.NOFOLLOW_LINKS)) {
                        if (Files.exists(original, LinkOption.NOFOLLOW_LINKS)) {
                            out.println("already in place, skipped: " + original + (row.done() ? "" : " (never moved)"));
                        } else if (row.done()) {
                            errors++;
                            out.println("FAILED to restore " + q + ": not in quarantine and not at " + original);
                        } else {
                            out.println("never moved and absent, skipped: " + original);
                        }
                        continue;
                    }
                    BasicFileAttributes attrs = Files.readAttributes(q, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attrs.isSymbolicLink()) {
                        throw new IOException("quarantined entry is now a symbolic link; not touched");
                    }
                    if (Files.exists(original, LinkOption.NOFOLLOW_LINKS)) {
                        if (attrs.isRegularFile() && sameFile(q, original)) {
                            // an interrupted hard-link move: both names are the same file; drop the quarantine name
                            Files.delete(q);
                            restored++;
                            out.println("restored " + original + " (removed the second name " + q + ")");
                            continue;
                        }
                        throw new IOException("original path is occupied: " + original);
                    }
                    moveNoClobber(q, original);
                } catch (IOException e) {
                    errors++;
                    out.println("FAILED to restore " + q + ": " + e);
                    continue;
                }
                restored++;
                out.println("restored " + q + " -> " + original);
            }
            out.println("restored " + restored + " entries");
            return errors > 0 ? EXIT_ERROR : EXIT_OK;
        } catch (AbortException e) {
            out.println("ABORTED: " + e.getMessage());
            return EXIT_ABORTED;
        } catch (Exception e) {
            out.println("ERROR: " + e);
            return EXIT_ERROR;
        }
    }

    /**
     * Deletes manifest entries of the given users that were quarantined more than {@code olderThanDays} ago.
     * Only paths the manifest lists are touched. An entry no longer in quarantine (restored, or never moved) is
     * skipped, and so is one whose quarantine name is a second name of the file still in the user directory.
     */
    public int purge(Path manifest, int olderThanDays, boolean confirm) {
        try {
            if (!confirm) {
                throw new AbortException("purge deletes files: re-run with --confirm");
            }
            requireUsers("purge");
            if (olderThanDays < 1) {
                throw new AbortException("--older-than must be at least 1 day");
            }
            List<ManifestEntry> rows = readManifest(manifest);
            long cutoff = settings.clock.millis() - olderThanDays * 86_400_000L;
            int errors = 0;
            int purged = 0;
            int waiting = 0;
            for (ManifestEntry row : rows) {
                if (!settings.users.contains(row.user())) {
                    continue;
                }
                if (safety.purgeWaitingPeriod && row.quarantinedAtMs() > cutoff) {
                    waiting++;
                    continue;
                }
                Path q = row.quarantinePath();
                Path original = configuredRoot(row.root()).resolve(row.user()).resolve(row.name());
                if (!Files.exists(q, LinkOption.NOFOLLOW_LINKS)) {
                    out.println("absent (restored, or never moved), skipped: " + q);
                    continue;
                }
                if (Files.exists(original, LinkOption.NOFOLLOW_LINKS) && sameFile(q, original)) {
                    out.println("still in the user directory (interrupted move), skipped: " + q);
                    continue;
                }
                try {
                    DirectoryEntry now = DirectoryEntry.read(q);
                    if (!now.type().label().equals(row.type())) {
                        throw new IOException("type is now " + now.type().label() + ", manifest says " + row.type());
                    }
                    if (now.bytes() != row.bytes()) {
                        throw new IOException("size is now " + now.bytes() + ", manifest says " + row.bytes());
                    }
                    deleteUnit(q);
                } catch (IOException e) {
                    errors++;
                    out.println("FAILED to purge " + q + ": " + e);
                    continue;
                }
                purged++;
                out.println("deleted " + q);
            }
            out.println("purged " + purged + " entries; " + waiting + " still inside the waiting period");
            return errors > 0 ? EXIT_ERROR : EXIT_OK;
        } catch (AbortException e) {
            out.println("ABORTED: " + e.getMessage());
            return EXIT_ABORTED;
        } catch (Exception e) {
            out.println("ERROR: " + e);
            return EXIT_ERROR;
        }
    }

    /**
     * Read-only reconciliation of a manifest against the holding directories of its runs, for the given users.
     * Reports entries in quarantine with no manifest row ({@code UNRECORDED}), entries renamed whose done row is
     * missing, and done entries that are in neither place. Exit 1 if anything needs attention.
     */
    public int verify(Path manifest) {
        try {
            requireUsers("verify");
            List<ManifestEntry> rows = readManifest(manifest);
            Set<Path> recorded = new LinkedHashSet<>();
            Set<Path> holdingDirs = new LinkedHashSet<>();
            int problems = 0;
            for (ManifestEntry row : rows) {
                if (!settings.users.contains(row.user())) {
                    continue;
                }
                recorded.add(row.quarantinePath());
                holdingDirs.add(row.quarantinePath().getParent());
                Path original = configuredRoot(row.root()).resolve(row.user()).resolve(row.name());
                boolean inQuarantine = Files.exists(row.quarantinePath(), LinkOption.NOFOLLOW_LINKS);
                boolean inPlace = Files.exists(original, LinkOption.NOFOLLOW_LINKS);
                if (inQuarantine && !row.done()) {
                    problems++;
                    out.println("RENAMED, done row missing (restore and purge treat it as quarantined): " + row.quarantinePath());
                } else if (!inQuarantine && !inPlace && row.done()) {
                    problems++;
                    out.println("MISSING: in neither quarantine nor " + original);
                }
            }
            // every run directory of these users, also ones whose manifest rows were all lost
            for (String user : settings.users) {
                for (Path root : settings.roots.values()) {
                    Path area = root.resolve(QUARANTINE_DIR_NAME);
                    if (!Files.isDirectory(area, LinkOption.NOFOLLOW_LINKS)) {
                        continue;
                    }
                    for (DirectoryEntry run : DirectoryEntry.listTop(area)) {
                        Path dir = area.resolve(run.name()).resolve(user);
                        if (run.type() == DirectoryEntry.Type.DIRECTORY && Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                            holdingDirs.add(dir);
                        }
                    }
                }
            }
            for (Path dir : holdingDirs) {
                if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                for (DirectoryEntry e : DirectoryEntry.listTop(dir)) {
                    Path p = dir.resolve(e.name());
                    if (!recorded.contains(p)) {
                        problems++;
                        out.println("UNRECORDED: " + p + " is in quarantine with no row in this manifest");
                    }
                }
            }
            out.println("verify: " + problems + " problem(s)");
            return problems > 0 ? EXIT_ERROR : EXIT_OK;
        } catch (AbortException e) {
            out.println("ABORTED: " + e.getMessage());
            return EXIT_ABORTED;
        } catch (Exception e) {
            out.println("ERROR: " + e);
            return EXIT_ERROR;
        }
    }

    /** Deletes a file, or a directory tree without ever following a link (a link inside is deleted as a link). */
    static void deleteUnit(Path path) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.isSymbolicLink()) {
            throw new IOException("refusing to delete a symbolic link: " + path);
        }
        if (!attrs.isDirectory()) {
            Files.delete(path);
            return;
        }
        Files.walkFileTree(path, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
