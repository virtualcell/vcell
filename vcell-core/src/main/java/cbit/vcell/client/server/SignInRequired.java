package cbit.vcell.client.server;

/**
 * What a session that is not signed in is told when it asks for a feature that needs a login
 * (docs/api-v2-anonymous-access-design.md §4.4). The desktop gates these features on the session's
 * {@link cbit.vcell.server.SessionManager#isSignedIn() signed-in state}, never on a user name, before any request.
 */
public final class SignInRequired {

	/** Save, Save As, and saving a new model (replaces the guest message for {@code saveDocument}). */
	public static final String SAVE = "Sign in to save models to the VCell database.";

	/** Running a simulation on the VCell servers (replaces the guest message for {@code runVCellServerSimulations}). */
	public static final String RUN_ON_SERVER = "Sign in to run simulations on the VCell servers.";

	/** Results the server does not serve to a session that is not signed in. */
	public static final String VIEW_RESULTS = "Sign in to view these results.";

	/** Exporting simulation results (the export endpoints need a login, whoever owns the results). */
	public static final String EXPORT = "Sign in to export simulation results.";

	/** Searching the VCell database's species and reactions (the reaction search, the species dictionary). */
	public static final String SEARCH_DATABASE = "Sign in to search the VCell database for species and reactions.";

	/** Any other feature of the VCell server that needs a login. */
	public static final String USE_FEATURE = "Sign in to use this feature of the VCell server.";

	private SignInRequired() {
	}
}
