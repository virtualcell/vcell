package cbit.vcell.simdata;

import java.util.HashMap;
import java.util.Vector;

import org.vcell.util.DataAccessException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.User;

/**
 * The field data identifiers {@code DataSetControllerImpl} resolves a {@code vcField(...)} call's name against (the
 * results' owner's field data), installed into its static field by Guice static injection
 * ({@code requestStaticInjection(DataSetControllerImpl.class)}): vcell-rest's {@code FieldDataLookup} at startup.
 * {@code VCellServerModule} binds the server services' implementation but requests no static injection, so in those
 * processes the field stays unset and a function using field data fails with a {@code DataAccessException}.
 */
public interface ExternalDataIdentifierService {
	HashMap<User, Vector<ExternalDataIdentifier>> getAllExternalDataIdentifiers() throws DataAccessException;

	/**
	 * The field data identifiers {@code owner} owns (null or empty when none), which is all {@code DataSetControllerImpl}
	 * needs. By default from {@link #getAllExternalDataIdentifiers()}; an implementation may read only the owner's.
	 */
	default Vector<ExternalDataIdentifier> getExternalDataIdentifiers(User owner) throws DataAccessException {
		return getAllExternalDataIdentifiers().get(owner);
	}
}
