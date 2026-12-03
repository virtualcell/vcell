package cbit.vcell.server;

import org.vcell.util.DataAccessException;

/**
 * A change of a document version (its access, or archiving it) was made on the server, but the version's summary
 * could not be read again afterwards (docs/api-v2-database-families-design.md §4.1). Not a failure: the message tells
 * the user the change was made and suggests refreshing; the document manager drops what it had cached for the
 * version, so the next read fetches it again.
 */
@SuppressWarnings("serial")
public class ChangedButNotRefreshedException extends DataAccessException {

    public ChangedButNotRefreshedException(String message, Throwable cause) {
        super(message, cause);
    }
}
