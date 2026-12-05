package org.vcell.admin.cli.sim.reclaim;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.vcell.admin.cli.sim.reclaim.EntryClass.*;

/**
 * Report, quarantine, restore and purge over temporary directories and a fake key source, with a negative control
 * for every safety gate: disable the gate and the harmful outcome happens.
 */
@Tag("Fast")
public class ResultSetReclaimTest {

    @TempDir
    Path tmp;

    private ReclaimFixture fixture;
    private FakeLiveKeySource keys;
    private Path out;
    private ByteArrayOutputStream console;

    @BeforeEach
    public void setUp() throws Exception {
        fixture = new ReclaimFixture(tmp).buildTruthTable();
        keys = ReclaimFixture.liveKeys();
        out = Files.createDirectories(tmp.resolve("reports"));
    }

    private ResultSetReclaim.Settings settings(Clock clock, String... users) {
        ResultSetReclaim.Settings s = new ResultSetReclaim.Settings();
        s.clock = clock;
        s.roots.put("primary", fixture.root);
        s.outputDir = out;
        s.expectedDatabase = keys.identity;
        s.paceMsBetweenUsers = 0;
        s.users.addAll(List.of(users));
        // the truth table is mostly orphans by design; approve alice explicitly, as an operator would after review
        s.allowHighOrphanFractionUsers.add(ReclaimFixture.USER);
        return s;
    }

    private ResultSetReclaim reclaim(ResultSetReclaim.Settings s) {
        console = new ByteArrayOutputStream();
        return new ResultSetReclaim(keys, s, new PrintStream(console, true, StandardCharsets.UTF_8));
    }

    private String console() {
        return console.toString(StandardCharsets.UTF_8);
    }

    private static Path only(Path dir, String prefix) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> matches = s.filter(p -> p.getFileName().toString().startsWith(prefix)).collect(Collectors.toList());
            Assertions.assertEquals(1, matches.size(), "one " + prefix + " file in " + dir + ": " + matches);
            return matches.get(0);
        }
    }

    private static List<String> lines(Path p) throws IOException {
        return Files.readAllLines(p, StandardCharsets.UTF_8);
    }

    /** A report run; returns the report path. */
    private Path report() throws IOException {
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.CLOCK));
        int exit = r.report();
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, exit, console());
        return only(out, "reclaim-report-");
    }

    /** Keeps only the report's orphan-candidate rows, as a reviewer would. */
    private Path reviewed(Path report, java.util.function.Predicate<String> keepName) throws IOException {
        List<String> kept = new ArrayList<>();
        for (String line : lines(report)) {
            if (line.startsWith("#") || line.startsWith("root\t")) {
                kept.add(line);
                continue;
            }
            String[] cells = line.split("\t", -1);
            if (cells[3].equals(ORPHAN_CANDIDATE.label()) && keepName.test(cells[2])) {
                kept.add(line);
            }
        }
        Path reviewed = tmp.resolve("reviewed-" + System.nanoTime() + ".tsv");
        Files.write(reviewed, kept, StandardCharsets.UTF_8);
        return reviewed;
    }

    private Path reviewedAll(Path report) throws IOException {
        return reviewed(report, n -> true);
    }

    private static int rowsInState(Path manifest, String state) throws IOException {
        return (int) lines(manifest).stream().filter(l -> !l.startsWith("#") && l.split("\t", -1)[1].equals(state)).count();
    }

    private static int dataRows(Path tsv) throws IOException {
        return (int) lines(tsv).stream().filter(l -> !l.startsWith("#")).count() - 1;
    }

    // ------------------------------------------------------------------------------------------------- report

    @Test
    public void report_writesNothingToStorage_andCountsEveryClass() throws Exception {
        Map<String, String> before = ReclaimFixture.snapshot(tmp.resolve("simdata"));
        Map<String, String> outsideBefore = ReclaimFixture.snapshot(fixture.outside);
        Path report = report();
        Assertions.assertEquals(before, ReclaimFixture.snapshot(tmp.resolve("simdata")), "report must not change storage");
        Assertions.assertEquals(outsideBefore, ReclaimFixture.snapshot(fixture.outside), "symlink targets untouched");
        Assertions.assertEquals(fixture.expected.size(), dataRows(report));
        for (String line : lines(report)) {
            if (line.startsWith("#") || line.startsWith("root\t")) {
                continue;
            }
            String[] c = line.split("\t", -1);
            Assertions.assertEquals(fixture.expected.get(c[2]).label(), c[3], c[2]);
        }
        Path summary = only(out, "reclaim-summary-");
        String text = String.join("\n", lines(summary));
        Assertions.assertTrue(text.contains("primary\talice\torphan_candidate\t"), text);
        Assertions.assertTrue(text.contains("(all)\t(all)\tclaimed\t"), text);
    }

    @Test
    public void report_unknownUserDirectoryAndSymlinkedUserDirectory_notScanned() throws Exception {
        Path stranger = Files.createDirectories(fixture.root.resolve("not-a-user"));
        Files.writeString(stranger.resolve("SimID_66666_0_.log"), "x");
        keys.users.add("bob");
        Files.createSymbolicLink(fixture.root.resolve("bob"), fixture.outside);
        Path report = report();
        String text = String.join("\n", lines(report));
        Assertions.assertTrue(text.contains("not-a-user\t\tunknown_user_dir"), text);
        Assertions.assertTrue(text.contains("bob\t\tsymlink"), text);
        Assertions.assertFalse(text.contains("not-a-user\tSimID_"), "an unknown user's directory is never scanned");
        Assertions.assertFalse(text.contains("\tbob\tarchived.log"), "the symlinked user directory must not be listed");
    }

    @Test
    public void report_unknownRequestedUser_isAnError() throws Exception {
        Files.createDirectories(fixture.root.resolve("ghost"));
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.CLOCK, "ghost")).report(), console());
        Assertions.assertTrue(console().contains("--user ghost is not a known userid"), console());
    }

    @Test
    public void report_refusesAnOutputDirectoryInsideStorage() throws Exception {
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK);
        s.outputDir = fixture.root;
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(s).report(), console());
    }

    @Test
    public void report_perUserGate_flagsTheUser_withExitCode3() throws Exception {
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK);
        s.allowHighOrphanFractionUsers.clear();
        s.maxOrphanFraction = 0.05;
        Assertions.assertEquals(ResultSetReclaim.EXIT_GATED, reclaim(s).report(), console());
        Assertions.assertTrue(console().contains("GATE: user alice"), console());
    }

    // ------------------------------------------------------------------------------------------------- global gates

    @Test
    public void gate_shortKeyList_aborts() throws Exception {
        keys.simulationRows = 1000;
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.CLOCK)).report(), console());
        Assertions.assertTrue(console().contains("sanity check failed"), console());
        try (Stream<Path> s = Files.list(out)) {
            Assertions.assertEquals(0, s.count(), "an aborted run writes no report");
        }
    }

    @Test
    public void gate_noFieldData_aborts() throws Exception {
        keys.externalDataRows = 0;
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.CLOCK)).report(), console());
    }

    @Test
    public void gate_shortKeyList_forcedByOperator() throws Exception {
        keys.simulationRows = 1000;
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK);
        s.forceLowKeyCount = true;
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(s).report(), console());
    }

    /**
     * The failure the floor exists for: a partial database (alice's 55555 missing) answers without error. With the
     * floor the run aborts; without it, quarantine moves live data.
     */
    @Test
    public void negativeControl_floorGate_partialDatabaseQuarantinesLiveData() throws Exception {
        Path reviewedList = partialDatabaseReviewedList();
        keys.simulationRows = 1000;
        ResultSetReclaim guarded = reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER));
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, guarded.quarantine(reviewedList, true), console());
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_55555_0_.mesh")));

        ResultSetReclaim unguarded = reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER));
        unguarded.safety = ResultSetReclaim.Safety.ALL.withFloorGate(false);
        unguarded.quarantine(reviewedList, true);
        Assertions.assertFalse(Files.exists(fixture.userDir.resolve("SimID_55555_0_.mesh")), "without the floor, live data is moved");
    }

    /** A report taken against a database that has lost key 55555 (and its log's claims). */
    private Path partialDatabaseReviewedList() throws Exception {
        keys.globalKeys.remove(55555L);
        keys.owned.get(ReclaimFixture.USER).remove(55555L);
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK);
        s.forceLowKeyCount = true;
        Assertions.assertNotEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(s).report(), console());
        Path list = reviewed(only(out, "reclaim-report-"), n -> n.startsWith("SimID_55555_"));
        Assertions.assertTrue(dataRows(list) > 10, "the partial database makes 55555's files look orphaned");
        return list;
    }

    @Test
    public void gate_unexpectedDatabase_aborts_andPrintsIdentity() throws Exception {
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK);
        s.expectedDatabase = new LiveKeySource.DatabaseIdentity("jdbc:oracle:thin:@//prod/ORCL", "vcell");
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(s).report(), console());
        Assertions.assertTrue(console().contains("database: jdbc:fake://test (user fake)"), console());

        ResultSetReclaim.Settings none = settings(ReclaimFixture.CLOCK);
        none.expectedDatabase = null;
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(none).report(), "no confirmation given");
    }

    @Test
    public void negativeControl_identityGate() throws Exception {
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK);
        s.expectedDatabase = new LiveKeySource.DatabaseIdentity("jdbc:oracle:thin:@//prod/ORCL", "vcell");
        ResultSetReclaim r = reclaim(s);
        r.safety = ResultSetReclaim.Safety.ALL.withIdentityGate(false);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, r.report(), "without the gate the wrong database is used");
    }

    // ------------------------------------------------------------------------------------------------- per-user gates

    @Test
    public void gate_emptyUserKeyList_abortsQuarantine() throws Exception {
        Path list = reviewedAll(report());
        keys.owned.get(ReclaimFixture.USER).clear();
        Map<String, String> before = ReclaimFixture.snapshot(fixture.userDir);
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list, true), console());
        Assertions.assertTrue(console().contains("owns no simulation"), console());
        Assertions.assertEquals(before, ReclaimFixture.snapshot(fixture.userDir));
    }

    @Test
    public void negativeControl_emptyUserGate() throws Exception {
        Path list = reviewedAll(report());
        keys.owned.get(ReclaimFixture.USER).clear();
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER));
        r.safety = ResultSetReclaim.Safety.ALL.withEmptyUserGate(false);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, r.quarantine(list, true), console());
        Assertions.assertFalse(Files.exists(fixture.userDir.resolve("SimID_66666_0_.log")), "without the gate the user is acted on");
    }

    @Test
    public void gate_orphanFraction_abortsQuarantine_unlessUserAllowed() throws Exception {
        Path list = reviewedAll(report());
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK, ReclaimFixture.USER);
        s.allowHighOrphanFractionUsers.clear();
        s.maxOrphanFraction = 0.2;
        Map<String, String> before = ReclaimFixture.snapshot(fixture.userDir);
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(s).quarantine(list, true), console());
        Assertions.assertTrue(console().contains("orphan candidates, above 20.0%"), console());
        Assertions.assertEquals(before, ReclaimFixture.snapshot(fixture.userDir));
    }

    @Test
    public void negativeControl_orphanFractionGate() throws Exception {
        Path list = reviewedAll(report());
        ResultSetReclaim.Settings s = settings(ReclaimFixture.CLOCK, ReclaimFixture.USER);
        s.allowHighOrphanFractionUsers.clear();
        s.maxOrphanFraction = 0.2;
        ResultSetReclaim r = reclaim(s);
        r.safety = ResultSetReclaim.Safety.ALL.withFractionGate(false);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, r.quarantine(list, true), console());
        Assertions.assertFalse(Files.exists(fixture.userDir.resolve("SimID_66666_0_.log")));
    }

    // ------------------------------------------------------------------------------------------------- quarantine

    @Test
    public void quarantine_requiresConfirm_andUser() throws Exception {
        Path list = reviewedAll(report());
        Map<String, String> before = ReclaimFixture.snapshot(fixture.userDir);
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list, false));
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.CLOCK)).quarantine(list, true));
        Assertions.assertTrue(console().contains("requires --user"), console());
        Assertions.assertEquals(before, ReclaimFixture.snapshot(fixture.userDir));
    }

    @Test
    public void negativeControl_userScope_listCheckStillRefuses() throws Exception {
        // with the --user requirement off, the list check is the second line: a row outside --user is refused
        Path list = reviewedAll(report());
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.CLOCK));
        r.safety = ResultSetReclaim.Safety.ALL.withUserScopeRequired(false);
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, r.quarantine(list, true));
        Assertions.assertFalse(console().contains("requires --user"), "the first check is disabled");
        Assertions.assertTrue(console().contains("outside --user"), console());
    }

    @Test
    public void quarantine_movesOnlyReviewedOrphans_thenRestore_isIdentical() throws Exception {
        Map<String, String> before = ReclaimFixture.snapshot(tmp.resolve("simdata"));
        Map<String, String> outsideBefore = ReclaimFixture.snapshot(fixture.outside);
        Path list = reviewedAll(report());
        int candidates = dataRows(list);
        Assertions.assertTrue(candidates > 60);

        // hostile reviewed list: rows a reviewer must never be able to act on, forged as orphan candidates
        List<String> forged = new ArrayList<>(lines(list));
        String template = forged.get(forged.size() - 1);
        for (String name : List.of("SimID_55555_0_.mesh", "SimID_123451234.sim", "SimID_44444_0_.fenics", "MovingBoundary SimID_12345.txt", "SimID_66666_2_.log")) {
            String[] c = template.split("\t", -1);
            c[2] = name;
            forged.add(String.join("\t", c));
        }
        Files.write(list, forged, StandardCharsets.UTF_8);

        ResultSetReclaim q = reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER));
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, q.quarantine(list, true), "forged rows are skipped and reported");
        String log = console();
        for (Map.Entry<String, EntryClass> e : fixture.expected.entrySet()) {
            boolean present = Files.exists(fixture.userDir.resolve(e.getKey()), LinkOption.NOFOLLOW_LINKS);
            Assertions.assertEquals(e.getValue() != ORPHAN_CANDIDATE, present, e.getKey() + " (" + e.getValue() + ")");
        }
        Assertions.assertTrue(log.contains("SKIPPED " + fixture.userDir.resolve("SimID_55555_0_.mesh") + ": now classifies as claimed"), log);
        Assertions.assertTrue(log.contains("now classifies as ambiguous"), log);
        Assertions.assertTrue(log.contains("now classifies as symlink"), log);
        Assertions.assertTrue(log.contains("now classifies as unclassified"), log);
        Assertions.assertTrue(log.contains("now classifies as recent"), log);
        Assertions.assertEquals(outsideBefore, ReclaimFixture.snapshot(fixture.outside), "symlink targets untouched");

        Path manifest = only(out, "reclaim-manifest-");
        Assertions.assertEquals(candidates, rowsInState(manifest, "done"));
        Assertions.assertEquals(candidates, rowsInState(manifest, "intent"), "an intent row before every rename");
        Path holding = fixture.root.resolve(ResultSetReclaim.QUARANTINE_DIR_NAME).resolve(q.runId()).resolve(ReclaimFixture.USER);
        Assertions.assertTrue(Files.isDirectory(holding.resolve("SimID_66666_0_.fenics").resolve("data")), "directory units move whole");
        Assertions.assertTrue(Files.isRegularFile(holding.resolve("SimID_98765430000.sim")));

        ResultSetReclaim r = reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER));
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, r.restore(manifest), console());
        Map<String, String> after = ReclaimFixture.snapshot(tmp.resolve("simdata"));
        after.keySet().removeIf(k -> k.startsWith(ResultSetReclaim.QUARANTINE_DIR_NAME));
        Assertions.assertEquals(before, after, "quarantine then restore leaves storage identical");
    }

    @Test
    public void quarantine_skipsAnEntryThatChangedSinceReview() throws Exception {
        Path list = reviewed(report(), n -> n.equals("SimID_66666_0_.mesh"));
        Path f = fixture.userDir.resolve("SimID_66666_0_.mesh");
        Files.writeString(f, "grew");
        Files.setLastModifiedTime(f, FileTime.fromMillis(ReclaimFixture.OLD_MS));   // same mtime, new size
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list, true));
        Assertions.assertTrue(console().contains("size changed"), console());
        Assertions.assertTrue(Files.exists(f));
    }

    @Test
    public void negativeControl_recheckReviewedRow() throws Exception {
        Path list = reviewed(report(), n -> n.equals("SimID_66666_0_.mesh"));
        Path f = fixture.userDir.resolve("SimID_66666_0_.mesh");
        Files.writeString(f, "grew");
        Files.setLastModifiedTime(f, FileTime.fromMillis(ReclaimFixture.OLD_MS));
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER));
        r.safety = ResultSetReclaim.Safety.ALL.withRecheckReviewedRow(false);
        r.quarantine(list, true);
        Assertions.assertFalse(Files.exists(f), "without the re-check a changed file is moved");
    }

    @Test
    public void quarantine_skipsAKeyThatBecameLive_afterTheReport() throws Exception {
        Path list = reviewed(report(), n -> n.startsWith("SimID_66666_0_"));
        keys.own(ReclaimFixture.USER, 66666);   // saved since the report
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list, true));
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_66666_0_.log")));
        Assertions.assertTrue(console().contains("now classifies as claimed"), console());
    }

    @Test
    public void quarantine_takesAFreshKeySnapshotAfterListing() throws Exception {
        Path list = reviewed(report(), n -> n.equals("SimID_66666_0_.mesh"));
        int snapshots = keys.globalSnapshots;
        reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list, true);
        Assertions.assertEquals(snapshots + 1, keys.globalSnapshots, "one fresh snapshot per user directory");
    }

    @Test
    public void quarantine_logsOnlyAfterSuccess_andFailsNonZero() throws Exception {
        Path list = reviewed(report(), n -> n.equals("SimID_66666_0_.mesh") || n.equals("SimID_66666_0_.functions"));
        // occupy one quarantine target so its rename fails
        ResultSetReclaim q = reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER));
        Path holding = fixture.root.resolve(ResultSetReclaim.QUARANTINE_DIR_NAME).resolve(q.runId()).resolve(ReclaimFixture.USER);
        Files.createDirectories(holding);
        Files.writeString(holding.resolve("SimID_66666_0_.mesh"), "occupied");
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, q.quarantine(list, true));
        String log = console();
        Assertions.assertTrue(log.contains("FAILED to quarantine " + fixture.userDir.resolve("SimID_66666_0_.mesh")), log);
        Assertions.assertFalse(log.contains("quarantined " + fixture.userDir.resolve("SimID_66666_0_.mesh")), log);
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_66666_0_.mesh")));
        Path manifest = only(out, "reclaim-manifest-");
        Assertions.assertEquals(1, rowsInState(manifest, "done"), "only the completed rename is done");
        Assertions.assertEquals(2, rowsInState(manifest, "intent"));
        Assertions.assertTrue(String.join("\n", lines(manifest)).contains("SimID_66666_0_.functions"));
    }

    // ------------------------------------------------------------------------------------------------- purge

    private Path quarantineAll() throws Exception {
        Path list = reviewedAll(report());
        reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list, true);
        return only(out, "reclaim-manifest-");
    }

    private static Clock later(Duration d) {
        return Clock.fixed(ReclaimFixture.NOW.plus(d), ZoneOffset.UTC);
    }

    @Test
    public void purge_onlyAfterTheWaitingPeriod() throws Exception {
        Path manifest = quarantineAll();
        Path q = Path.of(lines(manifest).get(lines(manifest).size() - 1).split("\t", -1)[9]);
        Assertions.assertTrue(Files.exists(q, LinkOption.NOFOLLOW_LINKS));

        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(later(Duration.ofDays(10)), ReclaimFixture.USER)).purge(manifest, 30, true), console());
        Assertions.assertTrue(Files.exists(q, LinkOption.NOFOLLOW_LINKS), "inside the waiting period nothing is deleted");
        Assertions.assertFalse(console().contains("deleted "), console());

        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(manifest, 30, false));
        Assertions.assertTrue(Files.exists(q, LinkOption.NOFOLLOW_LINKS), "purge requires --confirm");

        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(manifest, 30, true), console());
        Assertions.assertFalse(Files.exists(q, LinkOption.NOFOLLOW_LINKS));
        Assertions.assertTrue(console().contains("deleted " + q), console());
        for (Map.Entry<String, EntryClass> e : fixture.expected.entrySet()) {
            if (e.getValue() != ORPHAN_CANDIDATE) {
                Assertions.assertTrue(Files.exists(fixture.userDir.resolve(e.getKey()), LinkOption.NOFOLLOW_LINKS), e.getKey());
            }
        }
    }

    @Test
    public void negativeControl_purgeWaitingPeriod() throws Exception {
        Path manifest = quarantineAll();
        Path q = Path.of(lines(manifest).get(lines(manifest).size() - 1).split("\t", -1)[9]);
        ResultSetReclaim r = reclaim(settings(later(Duration.ofDays(10)), ReclaimFixture.USER));
        r.safety = ResultSetReclaim.Safety.ALL.withPurgeWaitingPeriod(false);
        r.purge(manifest, 30, true);
        Assertions.assertFalse(Files.exists(q, LinkOption.NOFOLLOW_LINKS), "without the waiting period it is deleted early");
    }

    @Test
    public void purge_onlyFromTheManifest() throws Exception {
        Path manifest = quarantineAll();
        Path runDir = Path.of(lines(manifest).get(lines(manifest).size() - 1).split("\t", -1)[9]).getParent();
        Path stray = Files.writeString(runDir.resolve("SimID_11111_0_.log"), "not in the manifest");
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(manifest, 30, true), console());
        Assertions.assertTrue(Files.exists(stray), "an entry the manifest does not list is never deleted");

        // a manifest row pointing outside the quarantine area is refused before anything is deleted
        List<String> tampered = new ArrayList<>(lines(manifest));
        String[] c = tampered.get(tampered.size() - 1).split("\t", -1);
        c[9] = fixture.userDir.resolve("SimID_55555_0_.mesh").toString();
        tampered.add(String.join("\t", c));
        Path bad = tmp.resolve("tampered.tsv");
        Files.write(bad, tampered, StandardCharsets.UTF_8);
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(bad, 30, true));
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_55555_0_.mesh")));
    }

    @Test
    public void purge_afterRestore_deletesNothing() throws Exception {
        Path manifest = quarantineAll();
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(ReclaimFixture.CLOCK, ReclaimFixture.USER)).restore(manifest));
        Map<String, String> before = ReclaimFixture.snapshot(fixture.userDir);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(manifest, 30, true), console());
        Assertions.assertEquals(before, ReclaimFixture.snapshot(fixture.userDir));
        Assertions.assertFalse(console().contains("deleted "), console());
    }

    @Test
    public void purge_failureIsReported_neverLoggedAsDeleted() throws Exception {
        Path manifest = quarantineAll();
        Path q = Path.of(lines(manifest).get(lines(manifest).size() - 1).split("\t", -1)[9]);
        Path holding = q.getParent();
        Files.setPosixFilePermissions(holding, PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(manifest, 30, true));
            Assertions.assertTrue(console().contains("FAILED to purge"), console());
            Assertions.assertFalse(console().contains("deleted " + q), console());
            Assertions.assertTrue(Files.exists(q, LinkOption.NOFOLLOW_LINKS));
        } finally {
            Files.setPosixFilePermissions(holding, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }

    @Test
    public void deleteUnit_neverFollowsALinkInsideADirectory() throws Exception {
        Path unit = Files.createDirectories(tmp.resolve("unit.fenics"));
        Files.writeString(unit.resolve("a"), "a");
        Path target = Files.createDirectories(tmp.resolve("precious"));
        Files.writeString(target.resolve("keep"), "keep");
        Files.createSymbolicLink(unit.resolve("link"), target);
        ResultSetReclaim.deleteUnit(unit);
        Assertions.assertFalse(Files.exists(unit, LinkOption.NOFOLLOW_LINKS));
        Assertions.assertTrue(Files.exists(target.resolve("keep")));
        Path link = Files.createSymbolicLink(tmp.resolve("toplink"), target);
        Assertions.assertThrows(IOException.class, () -> ResultSetReclaim.deleteUnit(link));
        Assertions.assertTrue(Files.exists(target.resolve("keep")));
    }
}
