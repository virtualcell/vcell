package org.vcell.admin.cli.sim.reclaim;

import cbit.vcell.simdata.SimDataConstants;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The result-file name patterns of {@code docs/ops/result-file-naming-catalog.md} (§1.2, §1.3, §6).
 * <p>
 * The grammar <b>never decides that a file is live</b>: that is the claimed set's job ({@link ResultSetClassifier}).
 * It only answers "is this a name a VCell writer produces?", so that an unclaimed name the catalog does not know is
 * reported as {@link EntryClass#UNCLASSIFIED} rather than as an orphan.
 */
public final class ResultNameGrammar {

    private ResultNameGrammar() {
    }

    public enum Style {
        /** {@code SimID_<key>_<job>_<suffix>} */
        NEW,
        /** {@code SimID_<digits><suffix>}, the suffix starting with neither a digit nor {@code _} */
        OLD,
        /** {@code SimID_<key>_<job>.simtask.xml}: the name {@code createCanonicalSimTaskXMLFilePathName} reads for old style */
        OLD_SIMTASK
    }

    /** What kind of filesystem object a pattern names. */
    public enum Shape { FILE, DIRECTORY }

    /**
     * A recognised name. {@code digits} is the digit run after {@code SimID_}: the key for {@link Style#NEW} and
     * {@link Style#OLD_SIMTASK}, but for {@link Style#OLD} possibly a key followed by an index (catalog §2.4).
     */
    public record Match(Style style, String digits, String job, String pattern, Shape shape) {
    }

    private record SuffixPattern(String name, Pattern regex, Shape shape) {
        static SuffixPattern literal(String name, String suffix, Shape shape) {
            return new SuffixPattern(name, Pattern.compile(Pattern.quote(suffix)), shape);
        }

        static SuffixPattern regex(String name, String regex) {
            return new SuffixPattern(name, Pattern.compile(regex), Shape.FILE);
        }
    }

    private static final Pattern NEW_STYLE = Pattern.compile("^SimID_(\\d+)_(\\d+)_(.*)$", Pattern.DOTALL);
    private static final Pattern OLD_SIMTASK = Pattern.compile("^SimID_(\\d+)_(\\d+)" + Pattern.quote(SimDataConstants.SIMTASKXML_EXTENSION) + "$");
    private static final Pattern LEADING_DIGITS = Pattern.compile("^SimID_(\\d+)(.*)$", Pattern.DOTALL);

    private static final String ID = "[A-Za-z0-9_]+";

    /** Suffixes after {@code SimID_<key>_<job>_}. Writers are cited in the catalog, §1.2. */
    private static final List<SuffixPattern> NEW_SUFFIXES = List.of(
            // generated with no index (SimulationData.createCanonical*FileName, solver wrappers)
            literal(SimDataConstants.LOGFILE_EXTENSION),
            literal(SimDataConstants.MESHFILE_EXTENSION),
            literal(SimDataConstants.MESHMETRICSFILE_EXTENSION),
            literal(SimDataConstants.SUBDOMAINS_FILE_SUFFIX),
            literal(SimDataConstants.FUNCTIONFILE_EXTENSION),
            literal(SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5),
            literal(SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5 + "tmp"),
            literal(SimDataConstants.MOVINGBOUNDARY_OUTPUT_EXTENSION),
            literal(SimDataConstants.COMSOL_OUTPUT_EXTENSION),
            literal(SimDataConstants.MESHFILE_EXTENSION + SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5),
            literal(".tid"),
            literal(SimDataConstants.NFSIM_OUT_FILE_EXTENSION),
            literal(SimDataConstants.NFSIM_OUTPUT_FILE_EXTENSION),
            literal(SimDataConstants.IDA_DATA_EXTENSION),
            literal(SimDataConstants.ODE_DATA_EXTENSION),
            literal(SimDataConstants.NETCDF_DATA_EXTENSION),
            literal(".fvinput"),
            literal(SimDataConstants.VCG_FILE_EXTENSION),
            literal(".rv"),
            literal(SimDataConstants.IDAINPUT_DATA_EXTENSION),
            literal(SimDataConstants.CVODEINPUT_DATA_EXTENSION),
            literal(SimDataConstants.STOCHINPUT_DATA_EXTENSION),
            literal(SimDataConstants.NFSIM_INPUT_FILE_EXTENSION),
            literal(SimDataConstants.LANGEVIN_INPUT_FILE_EXTENSION),
            literal(SimDataConstants.SMOLDYN_INPUT_FILE_EXTENSION),
            literal(SimDataConstants.JAVA_INPUT_EXTENSION),
            literal(SimDataConstants.LANGEVIN_MESSAGINGCONFIG_FILE_EXTENSION),
            literal(SimDataConstants.FENICS_MESSAGINGCONFIG_FILE_EXTENSION),
            literal(SimDataConstants.MOVINGBOUNDARYINDEX_FILE_EXTENSION),
            literal(SimDataConstants.STOCH_DATA_EXTENSION),
            literal(SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION),
            literal(SimDataConstants.SMOLDYN_HIGH_RES_VOLUME_SAMPLES_EXTENSION),
            literal(".java"),
            literal(".mph"),
            // format-1 (unindexed) zip
            literal(SimDataConstants.ZIPFILE_EXTENSION),
            // Gibson multi-trial statistics: <outputfile>_hdf5
            literal(SimDataConstants.IDA_DATA_EXTENSION + "_hdf5"),
            literal(SimDataConstants.ODE_DATA_EXTENSION + "_hdf5"),
            // MovingBoundary solver input: SimID_K_j_mb.xml
            SuffixPattern.literal("mb.xml", "mb.xml", Shape.FILE),
            // directory units
            SuffixPattern.literal("fenics-bundle", SimDataConstants.FENICS_BUNDLE_EXTENSION, Shape.DIRECTORY),
            SuffixPattern.literal("langevin-folder", "_FOLDER", Shape.DIRECTORY),
            // time-indexed data (minimum 4 digits), legacy compressed, Chombo zip entries left loose
            SuffixPattern.regex("NNNN.sim", "\\d{4,}" + Pattern.quote(SimDataConstants.PDE_DATA_EXTENSION)),
            SuffixPattern.regex("NNNN.sim.Z", "\\d{4,}" + Pattern.quote(SimDataConstants.PDE_DATA_EXTENSION) + "\\.Z"),
            SuffixPattern.regex("NNNN.sim.hdf5", "\\d{4,}" + Pattern.quote(SimDataConstants.PDE_DATA_EXTENSION + SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5)),
            // indexed zips (minimum 2 digits), Chombo zips, and the libzip temp file <zip>.XXXXXX
            SuffixPattern.regex("NN.zip", "\\d{2,}" + Pattern.quote(SimDataConstants.ZIPFILE_EXTENSION)),
            SuffixPattern.regex("NN.hdf5.zip", "\\d{2,}" + Pattern.quote(SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5 + SimDataConstants.ZIPFILE_EXTENSION)),
            SuffixPattern.regex("NN.zip.tmp", "\\d{2,}(\\.hdf5)?\\.zip\\.[A-Za-z0-9]{6}"),
            // Smoldyn output, %03d minimum width
            SuffixPattern.regex("_NNN.smoldynOutput", "_\\d{3,}" + Pattern.quote(SimDataConstants.SMOLDYN_OUTPUT_FILE_EXTENSION)),
            // simtask as written (_<taskID>) and as read (_<jobIndex>)
            SuffixPattern.regex("_N.simtask.xml", "_\\d+" + Pattern.quote(SimDataConstants.SIMTASKXML_EXTENSION)),
            // resampled field data: FieldFunctionArguments.getUniqueID() starts with a letter or _
            SuffixPattern.regex("<uid>.fdat", "[A-Za-z_][A-Za-z0-9_]*" + Pattern.quote(SimDataConstants.FIELDDATARESAMP_EXTENSION)),
            // FV region files
            SuffixPattern.regex("_<subvol>.dmf", "_?" + ID + "\\.dmf"),
            // VTK / vis outputs beside the mesh
            SuffixPattern.regex("<dom>.vtu", "[A-Za-z0-9_]*\\.vtu"),
            SuffixPattern.regex("<dom>.visindex", ID + "\\.(fvindex|visMesh|chomboindex|comsolindex|movingboundaryindex)"),
            SuffixPattern.regex(".visindex", "\\.(fvindex|visMesh|chomboindex|comsolindex|vtu)"),
            // Chombo per-feature volume files, current and before vcell-solvers 95f120fbe
            SuffixPattern.regex("NNNNNN_<f>_vol<i>.hdf5", "\\d{6}_" + ID + "_vol\\d+\\.hdf5"),
            SuffixPattern.regex("NNNNNN.feature_<f>.vol<i>.hdf5", "\\d{6}\\.feature_" + ID + "\\.vol\\d+\\.hdf5"),
            // Langevin (SpringSaLaD) batch outputs
            SuffixPattern.regex("_{Avg,Std,Min,Max}.ida", "_(Avg|Std|Min|Max)\\.ida"),
            SuffixPattern.regex("_<n>.ida", "_\\d+\\.ida"),
            SuffixPattern.regex("_<n>.json", "_\\d+\\.json"),
            SuffixPattern.regex("<i>.log", "(\\d+|P)\\.log"),
            SuffixPattern.regex("_clusters_*.csv", "_clusters_[A-Za-z0-9_.\\-]*\\.csv"),
            SuffixPattern.regex("_VIEW_Run<n>.txt", "_VIEW_Run\\d+\\.txt"),
            SuffixPattern.regex("_SiteIDs_Run<n>.csv", "_SiteIDs_Run\\d+\\.csv")
    );

    /**
     * Suffixes after {@code SimID_<digits>} for old style (catalog §1.3, §2.4, §6). Only the families the catalog
     * shows for old-style data; any other old-style name is unclassified.
     */
    private static final List<SuffixPattern> OLD_SUFFIXES = List.of(
            literal(SimDataConstants.LOGFILE_EXTENSION),
            literal(SimDataConstants.MESHFILE_EXTENSION),
            literal(SimDataConstants.MESHMETRICSFILE_EXTENSION),
            literal(SimDataConstants.FUNCTIONFILE_EXTENSION),
            literal(SimDataConstants.SUBDOMAINS_FILE_SUFFIX),
            literal(SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5),
            literal(SimDataConstants.MOVINGBOUNDARY_OUTPUT_EXTENSION),
            literal(SimDataConstants.COMSOL_OUTPUT_EXTENSION),
            // the digits before these may be <key><index> (ambiguous; see the classifier)
            literal(SimDataConstants.PDE_DATA_EXTENSION),
            SuffixPattern.literal(".sim.Z", SimDataConstants.PDE_DATA_EXTENSION + ".Z", Shape.FILE),
            literal(SimDataConstants.ZIPFILE_EXTENSION),
            literal(SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5 + SimDataConstants.ZIPFILE_EXTENSION),
            // old-style resample: SimID_<key><uid>.fdat, uid starting with a letter or _ (but not _: see OLD rule)
            SuffixPattern.regex("<uid>.fdat", "[A-Za-z][A-Za-z0-9_]*" + Pattern.quote(SimDataConstants.FIELDDATARESAMP_EXTENSION))
    );

    private static SuffixPattern literal(String suffix) {
        return SuffixPattern.literal(suffix, suffix, Shape.FILE);
    }

    /** The digit run right after {@code SimID_}, or null if the name has none. */
    public static String leadingDigits(String name) {
        Matcher m = LEADING_DIGITS.matcher(name);
        return m.matches() ? m.group(1) : null;
    }

    /**
     * Whether the name is old style: {@code SimID_<digits>} followed by something that is not {@code _}.
     * Only old-style names carry the key/index ambiguity.
     */
    public static boolean isOldStyleShaped(String name) {
        Matcher m = LEADING_DIGITS.matcher(name);
        return m.matches() && !m.group(2).startsWith("_");
    }

    /** The catalog pattern the name matches, or null if it matches none (unclassified). */
    public static Match match(String name) {
        String digits = leadingDigits(name);
        if (digits == null || digits.startsWith("0")) {
            // KeyValue.toString() never writes a leading zero, so no writer generates such a name
            return null;
        }
        Matcher m = NEW_STYLE.matcher(name);
        if (m.matches()) {
            String suffix = m.group(3);
            for (SuffixPattern p : NEW_SUFFIXES) {
                if (p.regex.matcher(suffix).matches()) {
                    return new Match(Style.NEW, m.group(1), m.group(2), p.name, p.shape);
                }
            }
            return null;
        }
        m = OLD_SIMTASK.matcher(name);
        if (m.matches()) {
            return new Match(Style.OLD_SIMTASK, m.group(1), m.group(2), "_N.simtask.xml (as read)", Shape.FILE);
        }
        m = LEADING_DIGITS.matcher(name);
        if (m.matches() && !m.group(2).isEmpty() && m.group(2).charAt(0) != '_') {
            String suffix = m.group(2);
            for (SuffixPattern p : OLD_SUFFIXES) {
                if (p.regex.matcher(suffix).matches()) {
                    return new Match(Style.OLD, m.group(1), null, p.name, p.shape);
                }
            }
        }
        return null;
    }
}
