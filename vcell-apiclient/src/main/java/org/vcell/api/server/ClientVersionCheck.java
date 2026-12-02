package org.vcell.api.server;

import org.vcell.api.dto.meta.VersionInfo;
import org.vcell.api.mapping.meta.ClientVersions;

/**
 * The desktop's version check at connect (migration plan D-16, decision C, and decision B), from the server's
 * {@code GET /api/v2/version} answer. Versions compare with {@link ClientVersions}, as the server's {@code 426} filter
 * does; a version that cannot be read (a developer build, an unset server version) never blocks.
 */
public final class ClientVersionCheck {

    /** What the desktop does. */
    public enum Outcome {
        /** Connect. */
        CONNECT,
        /** Connect, with the non-blocking notice that a newer version is available (the welcome window's badge). */
        UPDATE_AVAILABLE,
        /** Don't connect: this desktop is below the site's minimum and must be updated. Offline still works. */
        MUST_UPDATE,
        /** Don't connect: the server is an older release than this desktop (decision B). Offline still works. */
        SERVER_TOO_OLD
    }

    /** The blocking dialog when this desktop is below the site's minimum; the download URL is shown below it. */
    public static final String MUST_UPDATE_MESSAGE = "You must update VCell to continue.\n\n"
            + "This version is no longer supported by the server. You can still work offline.\n\n"
            + "Download the current version from:";

    /** The blocking dialog when the server is older than this desktop. */
    public static final String SERVER_TOO_OLD_MESSAGE = "The VCell server hasn't been updated to this version yet, "
            + "so VCell can't connect.\n\nYou can still work offline. Please try again later.";

    private ClientVersionCheck() {
    }

    /**
     * The outcome for this desktop's version against the server's answer, in this order: below the minimum (MAJOR,
     * MINOR, PATCH and BUILD) must update; a server of an older release (MAJOR.MINOR.PATCH) is refused; a release below
     * the current one (BUILD ignored, as the version notice always has) gets the notice.
     */
    public static Outcome evaluate(String clientVersion, VersionInfo info) {
        if (info == null) {
            return Outcome.CONNECT;
        }
        if (ClientVersions.isBelow(clientVersion, info.minimumClientVersion())) {
            return Outcome.MUST_UPDATE;
        }
        if (ClientVersions.isOlderRelease(info.serverVersion(), clientVersion)) {
            return Outcome.SERVER_TOO_OLD;
        }
        if (ClientVersions.isOlderRelease(clientVersion, info.currentClientVersion())) {
            return Outcome.UPDATE_AVAILABLE;
        }
        return Outcome.CONNECT;
    }
}
