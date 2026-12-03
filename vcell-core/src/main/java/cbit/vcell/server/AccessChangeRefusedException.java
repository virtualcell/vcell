package cbit.vcell.server;

import org.vcell.util.DataAccessException;

/**
 * The server refused a change of a document version's access (docs/api-v2-database-families-design.md §2.4, §2.6,
 * §7.2). The message is meant for the user; {@link #reason()} tells the permissions dialog what to do next.
 */
@SuppressWarnings("serial")
public class AccessChangeRefusedException extends DataAccessException {

    /** Why the change was refused. */
    public enum Reason {
        /**
         * {@code 412}: the access changed elsewhere since the dialog read it. The dialog reads it again, shows it, and
         * the user makes the change again.
         */
        CHANGED_ELSEWHERE,
        /** {@code 409 document-published}: the version is published, and published versions stay public. */
        PUBLISHED,
        /** {@code 503}: another change of this version held it too long; nothing was written, the user tries again later. */
        BUSY,
        /**
         * {@code 400} or {@code 413}: the request was not valid (an unknown user name, the owner in the list, ...);
         * nothing was changed. On a server without {@code documents.access}, the users the RPC calls refused one at a
         * time, while the others were changed, as the dialog always did.
         */
        INVALID,
        /**
         * On a server without {@code documents.access}: a call of the one-user-at-a-time loop was refused for lack of
         * permission after earlier calls had changed the access, so some changes may have been made. The summary is
         * read again; the dialog does not reopen on its own.
         */
        PARTIAL
    }

    private final Reason reason;

    public AccessChangeRefusedException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
