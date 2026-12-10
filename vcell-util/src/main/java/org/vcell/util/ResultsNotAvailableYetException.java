package org.vcell.util;

/**
 * Results that cannot be read <em>yet</em>: the simulation job has written none, or the running solver is still writing
 * its results file. Not a fault: reading again later is the remedy, so the desktop tells the user to try again rather
 * than showing an error. A {@link DataAccessException}, so code that handles those handles this one as before.
 */
public class ResultsNotAvailableYetException extends DataAccessException {
	private static final long serialVersionUID = 1L;

	public ResultsNotAvailableYetException(String message, Throwable cause) {
		super(message, cause);
	}

	/** True when {@code t}, or an exception in its cause chain, is one of these. */
	public static boolean isCause(Throwable t) {
		java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (Throwable c = t; c != null && seen.add(c); c = c.getCause()) {
			if (c instanceof ResultsNotAvailableYetException) {
				return true;
			}
		}
		return false;
	}
}
