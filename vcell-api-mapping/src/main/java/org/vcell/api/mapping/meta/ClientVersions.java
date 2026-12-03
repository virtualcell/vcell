package org.vcell.api.mapping.meta;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Pattern;

import org.vcell.util.document.VCellSoftwareVersion;

/**
 * VCell version comparison for the version check of migration plan D-16 (decision C), shared by the server's
 * {@code 426 client-too-old} filter and the desktop's check at connect, so the two cannot disagree.
 *
 * <p>A version is parsed with VCell's own {@link VCellSoftwareVersion} ({@code Rel_Version_8.3.7_build_07}; the site
 * or edition prefix does not count), or given as four dotted numbers ({@code 8.3.7.07}), which is read as the same
 * thing. Anything else (null, blank, {@code unknown}, a developer build, a version without a PATCH or BUILD number) is
 * <em>not known</em>, and a version that is not known is never below anything: a client is never refused, and no
 * decision is taken, on a version that cannot be read.
 */
public final class ClientVersions {

    /** Longest version string read; anything longer is not a VCell version. */
    static final int MAX_LENGTH = 64;

    private static final Pattern DOTTED = Pattern.compile("\\d{1,9}\\.\\d{1,9}\\.\\d{1,9}\\.\\d{1,9}");

    private ClientVersions() {
    }

    /** MAJOR.MINOR.PATCH.BUILD of a known version. */
    public record Version(int major, int minor, int patch, int build) implements Comparable<Version> {

        private static final Comparator<Version> ORDER = Comparator.comparingInt(Version::major)
                .thenComparingInt(Version::minor).thenComparingInt(Version::patch).thenComparingInt(Version::build);

        /** Compares MAJOR, MINOR, PATCH and BUILD. */
        @Override
        public int compareTo(Version other) {
            return ORDER.compare(this, other);
        }

        /** Compares MAJOR, MINOR and PATCH only: the release, whatever its build. */
        public int compareRelease(Version other) {
            return ORDER.compare(new Version(major, minor, patch, 0), new Version(other.major, other.minor, other.patch, 0));
        }

        @Override
        public String toString() {
            return major + "." + minor + "." + patch + "." + build;
        }
    }

    /** The version, if {@code text} is a known VCell version; empty otherwise (never an exception). */
    public static Optional<Version> parse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String s = text.trim();
        if (s.isEmpty() || s.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        s = softwareVersionString(s);
        try {
            VCellSoftwareVersion v = VCellSoftwareVersion.fromString(s);
            if (v.getSite() == VCellSoftwareVersion.VCellSite.unknown || v.getMajorVersion() < 0 || v.getMinorVersion() < 0
                    || v.getPatchVersion() < 0 || v.getBuildInt() < 0 || v.getVersionNumber().split("\\.").length != 3) {
                return Optional.empty();
            }
            return Optional.of(new Version(v.getMajorVersion(), v.getMinorVersion(), v.getPatchVersion(), v.getBuildInt()));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /**
     * {@code text} as a VCell software version string, for {@link VCellSoftwareVersion#fromString}: the dotted form
     * {@code 8.3.7.07} becomes {@code Rel_Version_8.3.7_build_07}; anything else is returned trimmed, as it is.
     */
    public static String softwareVersionString(String text) {
        if (text == null) {
            return null;
        }
        String s = text.trim();
        if (DOTTED.matcher(s).matches()) {
            String[] parts = s.split("\\.");
            return "Rel_Version_" + parts[0] + "." + parts[1] + "." + parts[2] + "_build_" + parts[3];
        }
        return s;
    }

    /** True if {@code text} is a known VCell version. */
    public static boolean isKnown(String text) {
        return parse(text).isPresent();
    }

    /**
     * True if {@code version} is below {@code minimum} (MAJOR.MINOR.PATCH.BUILD). False if either is not known: an
     * unreadable client version, or no minimum, is never below.
     */
    public static boolean isBelow(String version, String minimum) {
        Optional<Version> v = parse(version);
        Optional<Version> m = parse(minimum);
        return v.isPresent() && m.isPresent() && v.get().compareTo(m.get()) < 0;
    }

    /**
     * True if {@code version}'s release (MAJOR.MINOR.PATCH, BUILD ignored) is older than {@code other}'s. False if
     * either is not known.
     */
    public static boolean isOlderRelease(String version, String other) {
        Optional<Version> v = parse(version);
        Optional<Version> o = parse(other);
        return v.isPresent() && o.isPresent() && v.get().compareRelease(o.get()) < 0;
    }
}
