package org.vcell.admin.cli.sim.reclaim;

import java.util.ArrayList;
import java.util.List;

/**
 * The claimed-set rule of {@code docs/ops/result-file-naming-catalog.md} §7, applied to one user directory.
 * <p>
 * <b>Generate, don't parse.</b> A file is kept if a live key claims it: its name starts with
 * {@code SimID_<liveKey>_}, or it is {@code SimID_<liveKey>} followed by a non-digit, or a live dataset's
 * {@code .log} lists it (or it with {@code .Z}). Because the digit run after {@code SimID_} is greedy and a key is
 * always followed by a non-digit in every name VCell generates for it, "the digit run is a live key" is exactly
 * "some live key's generated prefix matches". The only names whose digit run is not their key are old-style indexed
 * names ({@code SimID_123450003.sim}, {@code SimID_1234500.zip}); those are claimed only by a log, and protected by
 * the ambiguity guard otherwise.
 * <p>
 * Order of decision, first match wins:
 * <ol>
 *   <li>symbolic link → {@link EntryClass#SYMLINK}</li>
 *   <li>no {@code SimID_<digits>} → {@link EntryClass#UNCLASSIFIED}</li>
 *   <li>digit run is a live key → {@link EntryClass#CLAIMED}</li>
 *   <li>listed by a live log (or listed + {@code .Z}) → {@link EntryClass#CLAIMED}</li>
 *   <li>old style, with a live key as a proper prefix of the digit run → {@link EntryClass#AMBIGUOUS}</li>
 *   <li>no catalog pattern, or the wrong shape → {@link EntryClass#UNCLASSIFIED}</li>
 *   <li>modified within the age guard → {@link EntryClass#RECENT}</li>
 *   <li>otherwise → {@link EntryClass#ORPHAN_CANDIDATE}</li>
 * </ol>
 */
public final class ResultSetClassifier {

    /** One classified entry. {@code key} is the digit run after {@code SimID_} (empty if none). */
    public record Classified(DirectoryEntry entry, EntryClass entryClass, String reason, String key, String style) {
    }

    /** Switches used only by the negative-control tests, to prove each rule is load-bearing. */
    record Rules(boolean liveKeyClaim, boolean logClaim, boolean ambiguityGuard, boolean symlinkRule,
                 boolean ageGuard, boolean unclassifiedRule) {
        static final Rules ALL = new Rules(true, true, true, true, true, true);
    }

    private final LiveKeys liveKeys;
    private final LogClaims logClaims;
    private final long minAgeCutoffMs;
    private final Rules rules;

    /**
     * @param minAgeCutoffMs entries whose (newest) mtime is after this instant are {@link EntryClass#RECENT}
     */
    public ResultSetClassifier(LiveKeys liveKeys, LogClaims logClaims, long minAgeCutoffMs) {
        this(liveKeys, logClaims, minAgeCutoffMs, Rules.ALL);
    }

    ResultSetClassifier(LiveKeys liveKeys, LogClaims logClaims, long minAgeCutoffMs, Rules rules) {
        this.liveKeys = liveKeys;
        this.logClaims = logClaims;
        this.minAgeCutoffMs = minAgeCutoffMs;
        this.rules = rules;
    }

    public List<Classified> classify(List<DirectoryEntry> entries) {
        List<Classified> out = new ArrayList<>(entries.size());
        for (DirectoryEntry entry : entries) {
            out.add(classify(entry));
        }
        return out;
    }

    public Classified classify(DirectoryEntry entry) {
        String name = entry.name();
        String digits = ResultNameGrammar.leadingDigits(name);
        String key = digits == null ? "" : digits;
        ResultNameGrammar.Match match = ResultNameGrammar.match(name);
        String style = match != null ? match.style().name().toLowerCase()
                : (digits != null && ResultNameGrammar.isOldStyleShaped(name) ? "old?" : (digits != null ? "new?" : ""));

        if (rules.symlinkRule && entry.type() == DirectoryEntry.Type.SYMLINK) {
            return new Classified(entry, EntryClass.SYMLINK, "symbolic link -> " + entry.linkTarget(), key, style);
        }
        if (digits == null) {
            return new Classified(entry, EntryClass.UNCLASSIFIED, "no SimID_<digits> prefix", key, style);
        }
        if (rules.liveKeyClaim && liveKeys.containsDigits(digits)) {
            String how = ResultNameGrammar.isOldStyleShaped(name)
                    ? "old-style generated name SimID_" + digits + " + non-digit"
                    : "prefix SimID_" + digits + "_";
            return new Classified(entry, EntryClass.CLAIMED, "live key " + digits + ": " + how, key, style);
        }
        String log = rules.logClaim ? logClaims.claimingLog(name) : null;
        if (log != null) {
            return new Classified(entry, EntryClass.CLAIMED, "listed in live log " + log, key, style);
        }
        if (rules.ambiguityGuard && ResultNameGrammar.isOldStyleShaped(name)) {
            String prefix = liveKeys.longestLiveProperPrefix(digits);
            if (prefix != null) {
                return new Classified(entry, EntryClass.AMBIGUOUS,
                        "old-style digit run " + digits + " has live key " + prefix + " as a prefix and no live log lists it", key, style);
            }
        }
        if (rules.unclassifiedRule) {
            if (match == null) {
                return new Classified(entry, EntryClass.UNCLASSIFIED, "matches no catalog pattern", key, style);
            }
            boolean shapeOk = switch (match.shape()) {
                case FILE -> entry.type() == DirectoryEntry.Type.FILE;
                case DIRECTORY -> entry.type() == DirectoryEntry.Type.DIRECTORY;
            };
            if (!shapeOk) {
                return new Classified(entry, EntryClass.UNCLASSIFIED,
                        "pattern " + match.pattern() + " expects a " + match.shape().name().toLowerCase() + ", found " + entry.type().label(), key, style);
            }
        }
        if (rules.ageGuard && entry.mtimeMs() > minAgeCutoffMs) {
            return new Classified(entry, EntryClass.RECENT, "modified within the age guard", key, style);
        }
        return new Classified(entry, EntryClass.ORPHAN_CANDIDATE,
                "no live key, log or prefix claims it; pattern " + (match == null ? "?" : match.pattern()), key, style);
    }
}
