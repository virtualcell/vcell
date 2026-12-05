package org.vcell.admin.cli.sim.reclaim;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.vcell.admin.cli.sim.reclaim.EntryClass.*;

/**
 * Tests for the findings of the independent review of #2464: root normalization, intent/done manifests and
 * reconciliation, no-clobber moves, per-row error handling, log probes through links, gate bounds, quarantine
 * user and snapshot checks, and an independent negative control for each action-time re-check.
 */
@Tag("Fast")
public class ReclaimReviewFindingsTest {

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

    private ResultSetReclaim.Settings settings(Path root, Clock clock, String... users) {
        ResultSetReclaim.Settings s = new ResultSetReclaim.Settings();
        s.clock = clock;
        s.roots.put("primary", root);
        s.outputDir = out;
        s.expectedDatabase = keys.identity;
        s.paceMsBetweenUsers = 0;
        s.users.addAll(List.of(users));
        s.allowHighOrphanFractionUsers.add(ReclaimFixture.USER);
        return s;
    }

    private ResultSetReclaim.Settings settings(String... users) {
        return settings(fixture.root, ReclaimFixture.CLOCK, users);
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
            List<Path> m = s.filter(p -> p.getFileName().toString().startsWith(prefix)).collect(Collectors.toList());
            Assertions.assertEquals(1, m.size(), prefix + ": " + m);
            return m.get(0);
        }
    }

    private static List<String> lines(Path p) throws IOException {
        return Files.readAllLines(p, StandardCharsets.UTF_8);
    }

    private Path report(ResultSetReclaim.Settings s) throws IOException {
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(s).report(), console());
        return only(out, "reclaim-report-");
    }

    private Path reviewed(Path report, Predicate<String> keepName) throws IOException {
        List<String> kept = new ArrayList<>();
        for (String line : lines(report)) {
            if (line.startsWith("#") || line.startsWith("root\t")) {
                kept.add(line);
                continue;
            }
            String[] c = line.split("\t", -1);
            if (c[3].equals(ORPHAN_CANDIDATE.label()) && keepName.test(c[2])) {
                kept.add(line);
            }
        }
        Path p = tmp.resolve("reviewed-" + System.nanoTime() + ".tsv");
        Files.write(p, kept, StandardCharsets.UTF_8);
        return p;
    }

    private Path one(String name) throws IOException {
        return reviewed(report(settings()), n -> n.equals(name));
    }

    private static Clock later(Duration d) {
        return Clock.fixed(ReclaimFixture.NOW.plus(d), ZoneOffset.UTC);
    }

    // ------------------------------------------------------------------- 1. non-normalized roots

    @Test
    public void nonNormalizedRoots_quarantineRestoreAndPurgeAgree() throws Exception {
        Map<String, String> before = ReclaimFixture.snapshot(fixture.root);
        Path dotted = fixture.root.resolve(".");                                         // .../simdata/.
        Path dotdot = fixture.root.getParent().resolve("elsewhere").resolve("..").resolve("simdata"); // .../elsewhere/../simdata
        Path list = reviewed(report(settings(dotted, ReclaimFixture.CLOCK)), n -> true);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(dotdot, ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list, true), console());
        Path manifest = only(out, "reclaim-manifest-");
        Assertions.assertFalse(String.join("\n", lines(manifest)).contains("/./") || String.join("\n", lines(manifest)).contains("/../"),
                "the manifest stores normalized paths");
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(dotted, ReclaimFixture.CLOCK, ReclaimFixture.USER)).verify(manifest), console());
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(dotted, ReclaimFixture.CLOCK, ReclaimFixture.USER)).restore(manifest), console());
        Map<String, String> after = ReclaimFixture.snapshot(fixture.root);
        after.keySet().removeIf(k -> k.startsWith(ResultSetReclaim.QUARANTINE_DIR_NAME));
        Assertions.assertEquals(before, after);

        // and purge, with yet another spelling of the root
        Path list2 = reviewed(only(out, "reclaim-report-"), n -> n.equals("SimID_66666_0_.mesh"));
        Files.delete(manifest);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(dotted, ReclaimFixture.CLOCK, ReclaimFixture.USER)).quarantine(list2, true), console());
        Path manifest2 = only(out, "reclaim-manifest-");
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK,
                reclaim(settings(fixture.root.resolve("alice").resolve(".."), later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(manifest2, 30, true), console());
        Assertions.assertTrue(console().contains("deleted "), console());
    }

    // ------------------------------------------------------------------- 2. intent/done, reconcile, verify

    private Path quarantineAll() throws Exception {
        Path list = reviewed(report(settings()), n -> true);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(ReclaimFixture.USER)).quarantine(list, true), console());
        return only(out, "reclaim-manifest-");
    }

    /** The manifest as it would be if every done row had been lost (a crash, or a failed write after the rename). */
    private Path withoutDoneRows(Path manifest) throws IOException {
        List<String> kept = lines(manifest).stream().filter(l -> l.startsWith("#") || !l.split("\t", -1)[1].equals("done"))
                .collect(Collectors.toList());
        Path p = tmp.resolve("intent-only.tsv");
        Files.write(p, kept, StandardCharsets.UTF_8);
        return p;
    }

    @Test
    public void intentOnlyRows_reconciledByVerifyRestoreAndPurge() throws Exception {
        Map<String, String> before = ReclaimFixture.snapshot(fixture.userDir);
        Path intentOnly = withoutDoneRows(quarantineAll());
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.USER)).verify(intentOnly));
        Assertions.assertTrue(console().contains("RENAMED, done row missing"), console());
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(ReclaimFixture.USER)).restore(intentOnly), console());
        Assertions.assertEquals(before, ReclaimFixture.snapshot(fixture.userDir), "intent-only entries are restored too");
    }

    @Test
    public void intentOnlyRows_purgedAfterTheWait() throws Exception {
        Path manifest = quarantineAll();
        Path intentOnly = withoutDoneRows(manifest);
        Path q = Path.of(lines(manifest).get(lines(manifest).size() - 1).split("\t", -1)[9]);
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(fixture.root, later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(intentOnly, 30, true), console());
        Assertions.assertFalse(Files.exists(q, LinkOption.NOFOLLOW_LINKS));
    }

    @Test
    public void verify_reportsUnrecordedHoldingEntries() throws Exception {
        Path manifest = quarantineAll();
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(ReclaimFixture.USER)).verify(manifest), console());
        Path holding = Path.of(lines(manifest).get(lines(manifest).size() - 1).split("\t", -1)[9]).getParent();
        Files.writeString(holding.resolve("SimID_11111_0_.log"), "moved, but its manifest row was lost");
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.USER)).verify(manifest));
        Assertions.assertTrue(console().contains("UNRECORDED: " + holding.resolve("SimID_11111_0_.log")), console());
    }

    @Test
    public void lostRenameReply_isRecordedAsDone() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.USER));
        r.mover = (source, target) -> {
            ResultSetReclaim.moveNoClobber(source, target);
            throw new NoSuchFileException(source.toString(), null, "retry after a lost NFS reply");
        };
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, r.quarantine(list, true), console());
        Path manifest = only(out, "reclaim-manifest-");
        Assertions.assertTrue(String.join("\n", lines(manifest)).contains("\tdone\t"), "recorded as done");
        Assertions.assertTrue(console().contains("but the entry is in quarantine"), console());
    }

    @Test
    public void failedRename_leavesOnlyAnIntentRow_andTheFileInPlace() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.USER));
        r.mover = (source, target) -> {
            throw new IOException("Isilon said no");
        };
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, r.quarantine(list, true));
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_66666_0_.mesh")));
        Path manifest = only(out, "reclaim-manifest-");
        Assertions.assertFalse(String.join("\n", lines(manifest)).contains("\tdone\t"));
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(ReclaimFixture.USER)).verify(manifest), console());
    }

    // ------------------------------------------------------------------- 3. no-clobber moves

    @Test
    public void moveNoClobber_neverReplacesAnything() throws Exception {
        Path d = Files.createDirectories(tmp.resolve("moves"));
        Path file = Files.writeString(d.resolve("file"), "data");
        Path existingFile = Files.writeString(d.resolve("existing"), "keep me");
        Path emptyDir = Files.createDirectories(d.resolve("emptyDir"));
        Path fullDir = Files.createDirectories(d.resolve("fullDir"));
        Files.writeString(fullDir.resolve("x"), "keep me too");
        Path unit = Files.createDirectories(d.resolve("unit"));
        Files.writeString(unit.resolve("chunk"), "chunk");

        Assertions.assertThrows(FileAlreadyExistsException.class, () -> ResultSetReclaim.moveNoClobber(file, existingFile));
        Assertions.assertThrows(IOException.class, () -> ResultSetReclaim.moveNoClobber(file, emptyDir));
        Assertions.assertThrows(IOException.class, () -> ResultSetReclaim.moveNoClobber(file, fullDir));
        Assertions.assertThrows(IOException.class, () -> ResultSetReclaim.moveNoClobber(unit, emptyDir));
        Assertions.assertThrows(IOException.class, () -> ResultSetReclaim.moveNoClobber(unit, fullDir));
        Assertions.assertThrows(IOException.class, () -> ResultSetReclaim.moveNoClobber(unit, existingFile));
        Assertions.assertEquals("data", Files.readString(file));
        Assertions.assertEquals("keep me", Files.readString(existingFile));
        Assertions.assertTrue(Files.isDirectory(emptyDir));
        Assertions.assertEquals("keep me too", Files.readString(fullDir.resolve("x")));
        Assertions.assertEquals("chunk", Files.readString(unit.resolve("chunk")));

        // and when the target is free, a file keeps its mtime and content, and the source name is gone
        long mtime = Files.getLastModifiedTime(file).toMillis();
        ResultSetReclaim.moveNoClobber(file, d.resolve("moved"));
        Assertions.assertFalse(Files.exists(file));
        Assertions.assertEquals("data", Files.readString(d.resolve("moved")));
        Assertions.assertEquals(mtime, Files.getLastModifiedTime(d.resolve("moved")).toMillis());
    }

    /** Why moveNoClobber exists: the JDK's ATOMIC_MOVE rename silently replaces an existing file. */
    @Test
    public void negativeControl_atomicMoveClobbers() throws Exception {
        Path a = Files.writeString(tmp.resolve("a"), "quarantined");
        Path b = Files.writeString(tmp.resolve("b"), "a new file at the original path");
        Files.move(a, b, StandardCopyOption.ATOMIC_MOVE);
        Assertions.assertEquals("quarantined", Files.readString(b), "the other file is gone");
    }

    @Test
    public void restore_ontoAnOccupiedPath_fails_bothKept() throws Exception {
        Path manifest = quarantineAll();
        Path original = fixture.userDir.resolve("SimID_66666_0_.mesh");
        Files.writeString(original, "a new file with the same name");
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.USER)).restore(manifest));
        Assertions.assertEquals("a new file with the same name", Files.readString(original));
        Assertions.assertTrue(console().contains("original path is occupied"), console());
    }

    @Test
    public void interruptedHardLinkMove_restoreDropsTheSecondName_purgeSkips() throws Exception {
        Path manifest = quarantineAll();
        Path q = Path.of(lines(manifest).get(lines(manifest).size() - 1).split("\t", -1)[9]);
        Assertions.assertTrue(Files.isRegularFile(q, LinkOption.NOFOLLOW_LINKS), q.toString());
        Path original = fixture.userDir.resolve(q.getFileName().toString());
        Files.createLink(original, q);                         // as if the source unlink never happened
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(settings(fixture.root, later(Duration.ofDays(31)), ReclaimFixture.USER)).purge(manifest, 30, true), console());
        Assertions.assertTrue(console().contains("still in the user directory (interrupted move), skipped: " + q), console());
        Assertions.assertTrue(Files.exists(q) && Files.exists(original));
    }

    // ------------------------------------------------------------------- 4. per-row handling

    @Test
    public void duplicateRow_andAVanishedEntry_areSkipped_restContinues() throws Exception {
        Path list = reviewed(report(settings()), n -> n.equals("SimID_66666_0_.mesh") || n.equals("SimID_66666_0_.functions"));
        List<String> l = new ArrayList<>(lines(list));
        l.add(l.get(l.size() - 1));                            // a duplicate row
        Files.write(list, l, StandardCharsets.UTF_8);
        Path vanishing = fixture.userDir.resolve("SimID_66666_0_.functions");
        keys.onIsLiveKey = () -> {
            try {
                Files.deleteIfExists(vanishing);               // vanishes between the scan and the final lstat
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.USER)).quarantine(list, true));
        Assertions.assertTrue(console().contains("duplicate list row ignored"), console());
        Assertions.assertTrue(console().contains("SKIPPED " + vanishing + ": vanished"), console());
        Assertions.assertFalse(Files.exists(fixture.userDir.resolve("SimID_66666_0_.mesh")), "the other row was still acted on");
    }

    @Test
    public void transientDatabaseError_stopsWithoutActing() throws Exception {
        Path list = reviewed(report(settings()), n -> n.startsWith("SimID_66666_0_"));
        Map<String, String> before = ReclaimFixture.snapshot(fixture.userDir);
        keys.isLiveKeyFailure = new IllegalStateException("ORA-03113: end-of-file on communication channel");
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.USER)).quarantine(list, true), console());
        Assertions.assertTrue(console().contains("stopping without acting"), console());
        Assertions.assertEquals(before, ReclaimFixture.snapshot(fixture.userDir));
    }

    // ------------------------------------------------------------------- 5. log probes and links

    @Test
    public void aProbedNameIsALink_logNotRead_indexedFilesStayAmbiguous() throws Exception {
        Path mesh = fixture.userDir.resolve("SimID_12345.mesh");
        Files.delete(mesh);
        Files.createSymbolicLink(mesh, Files.writeString(fixture.outside.resolve("mesh-on-archive"), "x"));
        ResultSetReclaim r = reclaim(settings());
        ResultSetReclaim.UserScan scan = r.scanUser("primary", fixture.root, ReclaimFixture.USER, null);
        Map<String, ResultSetClassifier.Classified> byName = scan.byName();
        Assertions.assertEquals(AMBIGUOUS, byName.get("SimID_1234500.zip").entryClass(), "no longer claimed by the unread log, still kept");
        Assertions.assertEquals(AMBIGUOUS, byName.get("SimID_123450003.sim").entryClass());
        Assertions.assertTrue(scan.unreadableLogs().get("SimID_12345.log").contains("SimID_12345.mesh"), scan.unreadableLogs().toString());
    }

    // ------------------------------------------------------------------- 6. gate bounds

    @Test
    public void unboundedGateSettings_areRefused() throws Exception {
        ResultSetReclaim.Settings young = settings();
        young.minAgeDays = 1;
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(young).report(), console());
        for (double f : new double[] {0.0, 1.0, 1.5, -0.1}) {
            ResultSetReclaim.Settings s = settings();
            s.maxOrphanFraction = f;
            Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(s).report(), "fraction " + f);
        }
        ResultSetReclaim.Settings lowFloor = settings();
        lowFloor.minSimulationRows = 1000;
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(lowFloor).report(), console());
        lowFloor.forceLowKeyCount = true;
        Assertions.assertEquals(ResultSetReclaim.EXIT_OK, reclaim(lowFloor).report(), console());
    }

    @Test
    public void unboundedGateSettings_refusedByTheCommand_beforeAnyDatabase() {
        for (String[] bad : new String[][] {{"--min-age-days", "0"}, {"--max-orphan-fraction", "1"}, {"--min-simulation-rows", "10"}}) {
            List<String> args = new ArrayList<>(List.of("report", "--primary-root", fixture.root.toString(),
                    "--secondary-root", fixture.root.toString(), "-o", out.toString()));
            args.addAll(List.of(bad));
            PrintStream err = System.err;
            System.setErr(new PrintStream(new ByteArrayOutputStream()));
            try {
                Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED,
                        new CommandLine(new ResultSetReclaimCommand()).execute(args.toArray(new String[0])), String.join(" ", bad));
            } finally {
                System.setErr(err);
            }
        }
    }

    // ------------------------------------------------------------------- 7. quarantine user and snapshot checks

    @Test
    public void quarantine_unknownUser_refused() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.USER, "ghost")).quarantine(list, true));
        Assertions.assertTrue(console().contains("--user ghost is not a known userid"), console());
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_66666_0_.mesh")));
    }

    @Test
    public void shortSnapshot_abortsQuarantine() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        keys.fillerKeys = 0L;                                  // the snapshot answers far fewer keys than rows
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.USER)).quarantine(list, true), console());
        Assertions.assertTrue(console().contains("a partial answer"), console());
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_66666_0_.mesh")));
    }

    @Test
    public void negativeControl_snapshotSanity() throws Exception {
        // a snapshot that lost 55555 and most of its rows; only the sanity check notices
        Path list = reviewed(report(settings()), n -> n.equals("SimID_66666_0_.mesh"));
        keys.globalKeys.remove(55555L);
        keys.owned.get(ReclaimFixture.USER).remove(55555L);
        keys.fillerKeys = 0L;
        List<String> l = new ArrayList<>(lines(list));
        String[] c = l.get(l.size() - 1).split("\t", -1);
        c[2] = "SimID_55555_0_.mesh";
        l.add(String.join("\t", c));
        Files.write(list, l, StandardCharsets.UTF_8);
        Assertions.assertEquals(ResultSetReclaim.EXIT_ABORTED, reclaim(settings(ReclaimFixture.USER)).quarantine(list, true));
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_55555_0_.mesh")));
        Files.delete(only(out, "reclaim-manifest-"));       // the aborted run's (empty) manifest; same fixed-clock run id
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.USER));
        r.safety = ResultSetReclaim.Safety.ALL.withSnapshotSanity(false);
        r.quarantine(list, true);
        Assertions.assertFalse(Files.exists(fixture.userDir.resolve("SimID_55555_0_.mesh")), "without the check, live data is moved: " + console());
    }

    // ------------------------------------------------------------------- 9. each action-time re-check alone

    @Test
    public void recheckLiveKey_keySavedAfterTheSnapshot_isSkipped() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        keys.isLiveOverride = k -> k == 66666L;                // not in the snapshot, live by the time of the action
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.USER)).quarantine(list, true));
        Assertions.assertTrue(console().contains("key 66666 is live in the database now"), console());
        Assertions.assertTrue(Files.exists(fixture.userDir.resolve("SimID_66666_0_.mesh")));
    }

    @Test
    public void negativeControl_recheckLiveKey() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        keys.isLiveOverride = k -> k == 66666L;
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.USER));
        r.safety = ResultSetReclaim.Safety.ALL.withRecheckLiveKey(false);
        r.quarantine(list, true);
        Assertions.assertFalse(Files.exists(fixture.userDir.resolve("SimID_66666_0_.mesh")), "without the check it is moved");
    }

    private void growDuringTheRun(Path f) {
        keys.onIsLiveKey = () -> {
            try {
                Files.writeString(f, "written by a solver mid-run");
                Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(ReclaimFixture.OLD_MS));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
    }

    @Test
    public void recheckFinalLstat_entryChangedDuringTheRun_isSkipped() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        Path f = fixture.userDir.resolve("SimID_66666_0_.mesh");
        growDuringTheRun(f);
        Assertions.assertEquals(ResultSetReclaim.EXIT_ERROR, reclaim(settings(ReclaimFixture.USER)).quarantine(list, true));
        Assertions.assertTrue(console().contains("changed during the run"), console());
        Assertions.assertTrue(Files.exists(f));
    }

    @Test
    public void negativeControl_recheckFinalLstat() throws Exception {
        Path list = one("SimID_66666_0_.mesh");
        Path f = fixture.userDir.resolve("SimID_66666_0_.mesh");
        growDuringTheRun(f);
        ResultSetReclaim r = reclaim(settings(ReclaimFixture.USER));
        r.safety = ResultSetReclaim.Safety.ALL.withRecheckFinalLstat(false);
        r.quarantine(list, true);
        Assertions.assertFalse(Files.exists(f), "without the final lstat a file changed mid-run is moved");
    }
}
