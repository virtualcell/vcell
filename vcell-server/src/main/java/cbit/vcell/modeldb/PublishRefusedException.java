package cbit.vcell.modeldb;

import org.vcell.util.DataAccessException;

/**
 * A curator's publish refused by its precondition ({@link DbDriver#publishDirectly}; docs/api-v2-database-families-design.md
 * §2.7): a key not linked to the publication, a version not archived and public, or a version changed while the publish
 * ran. An expected outcome, not a fault: nothing was published, and the message names each refused version and what it
 * lacks. v1 answers it with 409.
 */
public class PublishRefusedException extends DataAccessException {

	public PublishRefusedException(String message) {
		super(message);
	}
}
