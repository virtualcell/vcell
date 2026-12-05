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
 * <b>Links.</b> The reader opens the log and probes other names with {@code File.exists()}, both of which follow
 * links. So a log is read only if, in the {@code lstat} listing, the log is a regular file and <i>every</i> name the
 * reader will probe for that dataset ({@link #probedNames}) is absent, a regular file, or a directory. Otherwise the
 * log is skipped: its key is live, so its new-style files are claimed by prefix anyway and its old-style indexed
 * files fall to the ambiguity guard. The residual exposure is a name replaced by a link between the listing and
 * the read; the reader would then stat (never write) through it.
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
        Map<String, DirectoryEntry.Type> types = new HashMap<>();
        for (DirectoryEntry entry : entries) {
            types.put(entry.name(), entry.type());
        }
        for (DirectoryEntry entry : entries) {
            String name = entry.name();
            VCDataIdentifier id;
            KeyValue key;
            int job;
            boolean oldStyle;
            Matcher oldLog = OLD_LOG.matcher(name);
            Matcher newLog = NEW_LOG.matcher(name);
            if (oldLog.matches() && liveKeys.containsDigits(oldLog.group(1))) {
                key = new KeyValue(oldLog.group(1));
                job = 0;
                oldStyle = true;
                VCSimulationDataIdentifier job0 = new VCSimulationDataIdentifier(new VCSimulationIdentifier(key, owner), 0);
                id = VCSimulationDataIdentifierOldStyle.createVCSimulationDataIdentifierOldStyle(job0);
            } else if (newLog.matches() && liveKeys.containsDigits(newLog.group(1))) {
                key = new KeyValue(newLog.group(1));
                job = Integer.parseInt(newLog.group(2));
                oldStyle = false;
                id = new VCSimulationDataIdentifier(new VCSimulationIdentifier(key, owner), job);
            } else {
                continue;
            }
            if (entry.type() != DirectoryEntry.Type.FILE) {
                unreadable.put(name, "not a regular file (" + entry.type().label() + "), not read");
                continue;
            }
            // the reader's probes use File.exists(), which follows links: if any name it will probe for this
            // dataset is a link (or not a plain file or directory), the log is not read at all
            String linked = null;
            for (String probe : probedNames(key, job, oldStyle)) {
                DirectoryEntry.Type t = types.get(probe);
                if (t == DirectoryEntry.Type.SYMLINK || t == DirectoryEntry.Type.OTHER) {
                    linked = probe;
                    break;
                }
            }
            if (linked != null) {
                unreadable.put(name, "not read: the reader would probe " + linked + ", which is a " + types.get(linked).label());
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

    /**
     * Every name {@link SimulationData.SimDataFileLocator} and {@link SimulationData#readLogListedFileNames} probe
     * for one dataset in its directory: both log styles, the mesh and Chombo mesh, and the unindexed and zip-0 names,
     * plain and HDF5.
     */
    static List<String> probedNames(KeyValue key, int job, boolean oldStyle) {
        List<String> names = new ArrayList<>();
        names.add(SimulationData.createCanonicalSimLogFileName(key, oldStyle ? 0 : job, false));
        names.add(SimulationData.createCanonicalSimLogFileName(key, 0, true));
        names.add(SimulationData.createCanonicalMeshFileName(key, job, oldStyle));
        names.add(SimulationData.createCanonicalMeshFileName(key, job, oldStyle) + ".hdf5");
        // getMeshFile substitutes these for MovingBoundary and COMSOL logs
        names.add(SimulationData.createCanonicalMovingBoundaryOutputFileName(key, job, oldStyle));
        names.add(SimulationData.createCanonicalComsolOutputFileName(key, job, oldStyle));
        for (boolean hdf5 : new boolean[] {false, true}) {
            names.add(SimulationData.createCanonicalSimZipFileName(key, null, job, oldStyle, hdf5));
            names.add(SimulationData.createCanonicalSimZipFileName(key, 0, job, oldStyle, hdf5));
        }
        return names;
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
