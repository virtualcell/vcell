package org.vcell.admin.cli.sim.reclaim;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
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
            "run_id", "root", "user", "name", "type", "bytes", "mtime_ms", "quarantined_at_ms", "quarantine_path");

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
        public long minSimulationRows = 500_000;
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
                  boolean recheckAtAction, boolean purgeWaitingPeriod, boolean userScopeRequired) {
        static final Safety ALL = new Safety(true, true, true, true, true, true, true);
    }

    /** A safety gate stopped the run. */
    public static final class AbortException extends Exception {
        public AbortException(String message) {
            super(message);
        }
    }

    interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    private final LiveKeySource source;
    private final Settings settings;
    private final PrintStream out;
    private final String runId;
    Safety safety = Safety.ALL;
    ResultSetClassifier.Rules rules = ResultSetClassifier.Rules.ALL;
    Sleeper sleeper = Thread::sleep;

    public ResultSetReclaim(LiveKeySource source, Settings settings, PrintStream out) {
        this.source = source;
        this.settings = settings;
        this.out = out;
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
     * Lists the directory (lstat), then takes the key snapshot, then classifies: the snapshot is newer than the
     * listing, so a key created during the listing is never missed (catalog W3).
     *
     * @param globalKeys a snapshot to reuse (report), or null to take a fresh one after listing (quarantine)
     */
    UserScan scanUser(String rootLabel, Path root, String user, LiveKeys globalKeys) throws Exception {
        Path userDir = root.resolve(user);
        List<DirectoryEntry> entries = DirectoryEntry.list(userDir);
        LiveKeys global = globalKeys != null ? globalKeys : source.globalLiveKeys();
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
            checkGlobalGates();
            checkOutputDirOutsideRoots();
            LiveKeys global = source.globalLiveKeys();
            Set<String> knownUsers = source.knownUserids();
            out.println("live keys (all owners, parents, field data): " + global.size() + ", known users: " + knownUsers.size());
            if (global.isEmpty() && safety.floorGate && !settings.forceLowKeyCount) {
                throw new AbortException("global live-key list is empty");
            }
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

    private String rootKey(String label, Path root) {
        return label + "=" + root.toString();
    }

    private static Path quarantineRunDir(Path root, String runId) {
        return root.resolve(QUARANTINE_DIR_NAME).resolve(runId);
    }

    /**
     * Renames the orphan candidates listed in a reviewed report into {@code <root>/.vcell-reclaim-quarantine/<run>/<user>/}.
     * Acts only on rows of class {@code orphan_candidate}, for the given users, that still classify as orphan candidates
     * with the same type, size and mtime. Writes {@code reclaim-manifest-<run>.tsv}, one row per completed rename.
     */
    public int quarantine(Path reviewedReport, boolean confirm) {
        try {
            if (!confirm) {
                throw new AbortException("quarantine renames files: re-run with --confirm");
            }
            requireUsers("quarantine");
            checkGlobalGates();
            checkOutputDirOutsideRoots();

            // validate the whole list before acting on anything
            List<Map<String, String>> rows = Tsv.read(reviewedReport, REPORT_COLUMNS);
            Map<String, Map<String, List<Map<String, String>>>> byRootUser = new LinkedHashMap<>();
            Map<String, String> rootLabels = new HashMap<>();
            for (Map.Entry<String, Path> r : settings.roots.entrySet()) {
                rootLabels.put(rootKey(r.getKey(), r.getValue()), r.getKey());
            }
            int ignored = 0;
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
                if (name.isEmpty() || name.contains("/") || name.equals(".") || name.equals("..")) {
                    throw new AbortException("list row has an invalid name '" + name + "'");
                }
                byRootUser.computeIfAbsent(row.get("root"), k -> new LinkedHashMap<>())
                        .computeIfAbsent(user, k -> new ArrayList<>()).add(row);
            }
            out.println("reviewed list: " + rows.size() + " rows, " + (rows.size() - ignored) + " orphan candidates, " + ignored + " other rows ignored");

            Path manifestPath = settings.outputDir.resolve("reclaim-manifest-" + runId + ".tsv");
            int errors = 0;
            int moved = 0;
            try (Tsv.Writer manifest = new Tsv.Writer(manifestPath, header("quarantine manifest"), MANIFEST_COLUMNS)) {
                boolean first = true;
                for (String user : settings.users) {
                    for (Map.Entry<String, Path> rootEntry : settings.roots.entrySet()) {
                        String label = rootEntry.getKey();
                        Path root = rootEntry.getValue();
                        List<Map<String, String>> userRows = byRootUser.getOrDefault(rootKey(label, root), Map.of()).getOrDefault(user, List.of());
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
                        // fresh scan: listing first, then a new key snapshot, then classification
                        UserScan scan = scanUser(label, root, user, null);
                        List<String> failures = userGateFailures(scan);
                        if (!failures.isEmpty()) {
                            throw new AbortException(String.join("; ", failures));
                        }
                        Path holding = quarantineRunDir(root, runId).resolve(user);
                        Map<String, ResultSetClassifier.Classified> byName = scan.byName();
                        for (Map<String, String> row : userRows) {
                            String name = row.get("name");
                            String problem = recheck(scan, byName.get(name), row);
                            if (problem != null) {
                                errors++;
                                out.println("SKIPPED " + userDir.resolve(name) + ": " + problem);
                                continue;
                            }
                            Path source = userDir.resolve(name);
                            Path target = holding.resolve(name);
                            try {
                                Files.createDirectories(holding);
                                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                                    throw new IOException("quarantine target already exists: " + target);
                                }
                                // a rename on the same filesystem; ATOMIC_MOVE fails rather than copying across filesystems
                                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
                            } catch (IOException e) {
                                errors++;
                                out.println("FAILED to quarantine " + source + ": " + e);
                                continue;
                            }
                            DirectoryEntry e = byName.get(name).entry();
                            manifest.writeRow(List.of(runId, rootKey(label, root), user, name, e.type().label(),
                                    Long.toString(e.bytes()), Long.toString(e.mtimeMs()),
                                    Long.toString(settings.clock.millis()), target.toString()));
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

    /** Why a reviewed row may not be acted on now, or null if it may. */
    private String recheck(UserScan scan, ResultSetClassifier.Classified now, Map<String, String> row) throws Exception {
        String name = row.get("name");
        if (now == null) {
            return "no longer exists";
        }
        if (now.entryClass() != EntryClass.ORPHAN_CANDIDATE) {
            return "now classifies as " + now.entryClass().label() + " (" + now.reason() + ")";
        }
        if (!safety.recheckAtAction) {
            return null;
        }
        DirectoryEntry e = now.entry();
        if (!e.type().label().equals(row.get("type"))) {
            return "type changed: reviewed " + row.get("type") + ", now " + e.type().label();
        }
        if (!Long.toString(e.bytes()).equals(row.get("bytes"))) {
            return "size changed: reviewed " + row.get("bytes") + ", now " + e.bytes();
        }
        if (!Long.toString(e.mtimeMs()).equals(row.get("mtime_ms"))) {
            return "mtime changed: reviewed " + row.get("mtime_ms") + ", now " + e.mtimeMs();
        }
        // a targeted, per-key database check just before acting
        String key = now.key();
        if (!key.isEmpty() && key.length() <= 18 && source.isLiveKey(Long.parseLong(key))) {
            return "key " + key + " is live in the database now";
        }
        // and a last lstat, right before the rename
        DirectoryEntry current = DirectoryEntry.read(scan.root().resolve(scan.user()).resolve(name));
        if (current.type() != e.type() || current.bytes() != e.bytes() || current.mtimeMs() != e.mtimeMs()) {
            return "changed during the run";
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------ restore / purge

    private record ManifestRow(String root, String user, String name, String type, long bytes, long quarantinedAtMs, Path quarantinePath) {
    }

    private List<ManifestRow> readManifest(Path manifest) throws IOException, AbortException {
        List<ManifestRow> out = new ArrayList<>();
        for (Map<String, String> row : Tsv.read(manifest, MANIFEST_COLUMNS)) {
            String root = row.get("root");
            String name = row.get("name");
            if (name.isEmpty() || name.contains("/") || name.equals(".") || name.equals("..")) {
                throw new AbortException("manifest row has an invalid name '" + name + "'");
            }
            Path rootPath = configuredRoot(root);
            Path qpath = Path.of(row.get("quarantine_path")).normalize();
            Path expected = rootPath.resolve(QUARANTINE_DIR_NAME).resolve(row.get("run_id")).resolve(row.get("user")).resolve(name).normalize();
            if (!qpath.equals(expected) || !qpath.startsWith(rootPath.resolve(QUARANTINE_DIR_NAME))) {
                throw new AbortException("manifest quarantine path " + qpath + " is not where this tool puts it (" + expected + ")");
            }
            out.add(new ManifestRow(root, row.get("user"), name, row.get("type"), Long.parseLong(row.get("bytes")),
                    Long.parseLong(row.get("quarantined_at_ms")), qpath));
        }
        return out;
    }

    private Path configuredRoot(String rootKey) throws AbortException {
        for (Map.Entry<String, Path> r : settings.roots.entrySet()) {
            if (rootKey(r.getKey(), r.getValue()).equals(rootKey)) {
                return r.getValue();
            }
        }
        throw new AbortException("manifest root '" + rootKey + "' is not a configured root");
    }

    /** Moves every manifest entry of the given users back to where it was quarantined from. */
    public int restore(Path manifest) {
        try {
            requireUsers("restore");
            List<ManifestRow> rows = readManifest(manifest);
            int errors = 0;
            int restored = 0;
            for (ManifestRow row : rows) {
                if (!settings.users.contains(row.user())) {
                    continue;
                }
                Path original = configuredRoot(row.root()).resolve(row.user()).resolve(row.name());
                try {
                    BasicFileAttributes attrs = Files.readAttributes(row.quarantinePath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attrs.isSymbolicLink()) {
                        throw new IOException("quarantined entry is now a symbolic link; not touched");
                    }
                    if (Files.exists(original, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("original path is occupied: " + original);
                    }
                    Files.move(row.quarantinePath(), original, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException e) {
                    errors++;
                    out.println("FAILED to restore " + row.quarantinePath() + ": " + e);
                    continue;
                }
                restored++;
                out.println("restored " + row.quarantinePath() + " -> " + original);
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
     * Only paths the manifest lists are touched; entries no longer in quarantine (restored) are skipped.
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
            List<ManifestRow> rows = readManifest(manifest);
            long cutoff = settings.clock.millis() - olderThanDays * 86_400_000L;
            int errors = 0;
            int purged = 0;
            int waiting = 0;
            for (ManifestRow row : rows) {
                if (!settings.users.contains(row.user())) {
                    continue;
                }
                if (safety.purgeWaitingPeriod && row.quarantinedAtMs() > cutoff) {
                    waiting++;
                    continue;
                }
                Path q = row.quarantinePath();
                if (!Files.exists(q, LinkOption.NOFOLLOW_LINKS)) {
                    out.println("absent (restored?), skipped: " + q);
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
