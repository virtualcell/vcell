package org.vcell.admin.cli.sim.reclaim;

import cbit.vcell.simdata.SimulationData;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationDataIdentifierOldStyle;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The names claimed by the {@code .log} files of live datasets in one directory (claimed-set rule, step 4).
 * <p>
 * Logs are parsed by {@link SimulationData#readLogListedFileNames}, the same code the reader uses, through a
 * {@link SimulationData.SimDataFileLocator} built for exactly one style:
 * <ul>
 *   <li>{@code SimID_<key>.log}: a {@link VCSimulationDataIdentifierOldStyle} (old style, job 0);</li>
 *   <li>{@code SimID_<key>_<job>_.log}: a {@link VCSimulationDataIdentifier} (new style).</li>
 * </ul>
 * A log that is a symbolic link is not read (links are never followed); its key is live, so new-style files are
 * claimed by prefix anyway and old-style indexed files fall to the ambiguity guard.
 */
public final class LogClaims {

    private static final Pattern OLD_LOG = Pattern.compile("^SimID_(\\d+)\\.log$");
    private static final Pattern NEW_LOG = Pattern.compile("^SimID_(\\d+)_(\\d+)_\\.log$");

    /** claimed name → the log that lists it */
    private final Map<String, String> claimedBy;
    /** log name → why it could not be read */
    private final Map<String, String> unreadableLogs;

    private LogClaims(Map<String, String> claimedBy, Map<String, String> unreadableLogs) {
        this.claimedBy = claimedBy;
        this.unreadableLogs = unreadableLogs;
    }

    public static LogClaims none() {
        return new LogClaims(Map.of(), Map.of());
    }

    /**
     * Reads every live log in {@code userDir}.
     *
     * @param entries the directory listing (lstat)
     * @param liveKeys keys whose logs count; a log of a non-live key claims nothing
     */
    public static LogClaims read(File userDir, String userid, Collection<DirectoryEntry> entries, LiveKeys liveKeys) {
        Map<String, String> claimedBy = new HashMap<>();
        Map<String, String> unreadable = new LinkedHashMap<>();
        User owner = new User(userid, null);
        for (DirectoryEntry entry : entries) {
            String name = entry.name();
            VCDataIdentifier id;
            Matcher oldLog = OLD_LOG.matcher(name);
            Matcher newLog = NEW_LOG.matcher(name);
            if (oldLog.matches() && liveKeys.containsDigits(oldLog.group(1))) {
                VCSimulationDataIdentifier job0 = new VCSimulationDataIdentifier(
                        new VCSimulationIdentifier(new KeyValue(oldLog.group(1)), owner), 0);
                id = VCSimulationDataIdentifierOldStyle.createVCSimulationDataIdentifierOldStyle(job0);
            } else if (newLog.matches() && liveKeys.containsDigits(newLog.group(1))) {
                id = new VCSimulationDataIdentifier(
                        new VCSimulationIdentifier(new KeyValue(newLog.group(1)), owner), Integer.parseInt(newLog.group(2)));
            } else {
                continue;
            }
            if (entry.type() != DirectoryEntry.Type.FILE) {
                unreadable.put(name, "not a regular file (" + entry.type().label() + "), not read");
                continue;
            }
            try {
                SimulationData.SimDataFileLocator locator = new SimulationData.SimDataFileLocator(id, userDir, null);
                if (!locator.getLogFile().getName().equals(name)) {
                    // the locator resolved a different log than the one listed (should not happen)
                    unreadable.put(name, "locator resolved " + locator.getLogFile().getName());
                    continue;
                }
                for (String listed : SimulationData.readLogListedFileNames(locator)) {
                    claimedBy.putIfAbsent(listed, name);
                }
            } catch (Exception e) {
                unreadable.put(name, e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
        return new LogClaims(claimedBy, unreadable);
    }

    /** The log that lists {@code name}, or {@code name} without a trailing {@code .Z}; null if none. */
    public String claimingLog(String name) {
        String log = claimedBy.get(name);
        if (log == null && name.endsWith(".Z")) {
            log = claimedBy.get(name.substring(0, name.length() - 2));
        }
        return log;
    }

    public Map<String, String> unreadableLogs() {
        return unreadableLogs;
    }

    public List<String> claimedNames() {
        return new ArrayList<>(claimedBy.keySet());
    }
}
