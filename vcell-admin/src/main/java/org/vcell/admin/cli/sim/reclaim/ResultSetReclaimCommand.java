package org.vcell.admin.cli.sim.reclaim;

import cbit.vcell.resource.PropertyLoader;
import org.vcell.admin.cli.CLIDatabaseService;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * {@code vcell-su result-set-reclaim}: see {@link ResultSetReclaim} and {@code docs/ops/result-set-reclaim.md}.
 * <p>
 * Exit codes: 0 success; 1 an error, an entry skipped because it changed, or (verify) a discrepancy; 2 a safety
 * gate or an invalid setting aborted the run; 3 (report only) the report is complete but a user failed a per-user gate.
 */
@Command(name = "result-set-reclaim",
        description = "Classify simulation-result files with the claimed-set rule and reclaim orphans safely: "
                + "report (default), quarantine --list, restore --manifest, purge --manifest --older-than, verify --manifest.")
public class ResultSetReclaimCommand implements Callable<Integer> {

    enum Mode { report, quarantine, restore, purge, verify }

    @Parameters(index = "0", arity = "0..1", defaultValue = "report", description = "report | quarantine | restore | purge | verify (default: report)")
    Mode mode = Mode.report;

    @Option(names = {"-o", "--output-dir"}, description = "where reports and manifests are written; must be outside the storage roots (default: current directory)")
    File outputDir = new File(".");

    @Option(names = {"-u", "--user"}, description = "user to process (repeatable). Required for every mode but report.")
    List<String> users = new ArrayList<>();

    @Option(names = "--primary-root", description = "primary root (default: property " + "vcell.primarySimdatadir.internal" + ")")
    File primaryRoot;

    @Option(names = "--secondary-root", description = "secondary root (default: property " + "vcell.secondarySimdatadir.internal" + ")")
    File secondaryRoot;

    @Option(names = "--expect-db-url", description = "the JDBC URL the operator expects; the run aborts unless it matches")
    String expectDbUrl;

    @Option(names = "--expect-db-user", description = "the database user the operator expects; the run aborts unless it matches")
    String expectDbUser;

    @Option(names = "--min-simulation-rows", description = "abort below this many vc_simulation rows (default: ${DEFAULT-VALUE})")
    long minSimulationRows = 500_000;

    @Option(names = "--force-low-key-count", description = "run even when the vc_simulation / vc_externaldata counts fail the floor")
    boolean forceLowKeyCount;

    @Option(names = "--allow-empty-user", description = "a user who owns no rows, allowed after review (repeatable)")
    List<String> allowEmptyUsers = new ArrayList<>();

    @Option(names = "--max-orphan-fraction", description = "per-user gate: largest allowed fraction of SimID_ entries that are orphan candidates (default: ${DEFAULT-VALUE})")
    double maxOrphanFraction = 0.5;

    @Option(names = "--allow-high-orphan-fraction", description = "a user allowed above --max-orphan-fraction after review (repeatable)")
    List<String> allowHighFractionUsers = new ArrayList<>();

    @Option(names = "--min-age-days", description = "never act on entries modified within this many days; at least 7 (default: ${DEFAULT-VALUE})")
    int minAgeDays = 30;

    @Option(names = "--pace-ms", description = "pause between users, in milliseconds (default: ${DEFAULT-VALUE})")
    long paceMs = 2000;

    @Option(names = "--list", description = "quarantine: the reviewed report (only its orphan_candidate rows are used)")
    File list;

    @Option(names = "--manifest", description = "restore / purge / verify: the manifest a quarantine run wrote")
    File manifest;

    @Option(names = "--older-than", description = "purge: only entries quarantined more than this many days ago")
    Integer olderThanDays;

    @Option(names = "--confirm", description = "required by quarantine and purge")
    boolean confirm;

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "show this help message and exit")
    boolean help;

    @Override
    public Integer call() {
        ResultSetReclaim.Settings settings = new ResultSetReclaim.Settings();
        settings.outputDir = outputDir.toPath();
        settings.users.addAll(users);
        Path primary = (primaryRoot != null ? primaryRoot
                : new File(PropertyLoader.getRequiredProperty(PropertyLoader.primarySimDataDirInternalProperty))).toPath();
        Path secondary = (secondaryRoot != null ? secondaryRoot
                : new File(PropertyLoader.getRequiredProperty(PropertyLoader.secondarySimDataDirInternalProperty))).toPath();
        settings.roots.put("primary", primary);
        if (!secondary.toAbsolutePath().normalize().equals(primary.toAbsolutePath().normalize())) {
            settings.roots.put("secondary", secondary);
        }
        if (expectDbUrl != null || expectDbUser != null) {
            settings.expectedDatabase = new LiveKeySource.DatabaseIdentity(expectDbUrl, expectDbUser);
        }
        settings.minSimulationRows = minSimulationRows;
        settings.forceLowKeyCount = forceLowKeyCount;
        settings.allowEmptyKeyUsers.addAll(allowEmptyUsers);
        settings.maxOrphanFraction = maxOrphanFraction;
        settings.allowHighOrphanFractionUsers.addAll(allowHighFractionUsers);
        settings.minAgeDays = minAgeDays;
        settings.paceMsBetweenUsers = paceMs;

        try {
            ResultSetReclaim.AbortException invalid = null;
            try {
                // settings that weaken a gate are refused before anything is opened
                new ResultSetReclaim(null, settings, System.out).validateSettings();
            } catch (ResultSetReclaim.AbortException e) {
                invalid = e;
            }
            if (invalid != null) {
                System.err.println("ABORTED: " + invalid.getMessage());
                return ResultSetReclaim.EXIT_ABORTED;
            }
            switch (mode) {
                case restore:
                case purge:
                case verify: {
                    // no database needed: these act only on the manifest's quarantine paths
                    if (manifest == null) {
                        System.err.println(mode + " requires --manifest");
                        return ResultSetReclaim.EXIT_ABORTED;
                    }
                    ResultSetReclaim reclaim = new ResultSetReclaim(null, settings, System.out);
                    if (mode == Mode.restore) {
                        return reclaim.restore(manifest.toPath());
                    }
                    if (mode == Mode.verify) {
                        return reclaim.verify(manifest.toPath());
                    }
                    if (olderThanDays == null) {
                        System.err.println("purge requires --older-than <days>");
                        return ResultSetReclaim.EXIT_ABORTED;
                    }
                    return reclaim.purge(manifest.toPath(), olderThanDays, confirm);
                }
                case quarantine:
                    if (list == null) {
                        System.err.println("quarantine requires --list <reviewed report>");
                        return ResultSetReclaim.EXIT_ABORTED;
                    }
                    // fall through to open the database
                default:
                    try (CLIDatabaseService db = new CLIDatabaseService()) {
                        ResultSetReclaim reclaim = new ResultSetReclaim(new JdbcLiveKeySource(db.getConnectionFactory()), settings, System.out);
                        return mode == Mode.quarantine ? reclaim.quarantine(list.toPath(), confirm) : reclaim.report();
                    }
            }
        } catch (Exception e) {
            e.printStackTrace(System.err);
            return ResultSetReclaim.EXIT_ERROR;
        }
    }
}
