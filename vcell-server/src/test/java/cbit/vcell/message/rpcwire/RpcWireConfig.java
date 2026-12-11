package cbit.vcell.message.rpcwire;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The hand-maintained inputs of the RPC wire-compatibility gate ({@link RpcWireCompatibilityTest}). Everything
 * here is a decision a reviewer should be able to read; everything the gate derives from it is in the golden files
 * under {@code src/test/resources/rpc-wire/}. Policy: docs/rpc-wire-compatibility.md.
 */
final class RpcWireConfig {

	private RpcWireConfig() { }

	static final String DATA_IMPL = "cbit.vcell.simdata.DataServerImpl";
	static final String DB_IMPL = "cbit.vcell.modeldb.DatabaseServerImpl";
	static final String DATA_PROXY = "cbit.vcell.message.server.bootstrap.client.RpcDataServerProxy";
	static final String DB_PROXY = "cbit.vcell.message.server.bootstrap.client.RpcDbServerProxy";
	/** sched's handler for the SimReqQueue (an inner class of SimulationDispatcher) and the desktop's proxy for it */
	static final String SIM_IMPL = "cbit.vcell.message.server.dispatcher.SimulationDispatcher$SimulationServiceImpl";
	static final String SIM_PROXY = "cbit.vcell.message.server.bootstrap.client.RpcSimServerProxy";

	/**
	 * The RPC methods a current desktop still calls, by service implementation. This is the "live" scope of the
	 * 2026-12-06 call-path analysis: the methods of the client proxies that a current master desktop reaches. Each
	 * must be on {@link cbit.vcell.message.RpcMethodAllowlist} and be a public method of the proxy and of the service
	 * implementation; the test checks all three.
	 *
	 * When a desktop code path starts (or stops) calling a proxy method, move the name between this map and
	 * {@link #PROXY_METHODS_NOT_LIVE} and regenerate the golden files: the closure follows from this list.
	 */
	static final Map<String, List<String>> LIVE_METHODS = Map.of(
			DATA_IMPL, List.of(
					// simulation results, export and the field viewer
					"doDataOperation",
					"getEmptyVtuMeshFiles",
					"getFenicsBundleFile",
					"getFenicsBundleFiles",
					"getFenicsBundleLocatedSamples",
					"getFenicsBundleSamples",
					"getLangevinBatchResultSet",
					"getLangevinTrajectory",
					"getLineScan",
					"getMesh",
					"getNFSimMolecularConfigurations",
					"getODEData",
					"getParticleDataBlock",
					"getSimDataBlock",
					"getTimeSeriesValues",
					"getVtuMeshData",
					"getVtuVarInfos",
					"makeRemoteFile"),
			DB_IMPL, List.of(
					"getSpecialUsers",
					// shelved: the reaction database. Still live on 2027-01-05; drop these when the feature is hidden
					"getDatabaseSpecies",
					"getReactionStepAsModel",
					"getReactionStepInfos",
					"getUserReactionDescriptions"),
			// nothing since 2026-12-10 (G12): the jobs dialog's queries all go over /api/v2 #7, and
			// SimulationControllerV2Facade refuses the rest (signed out, another user's jobs ...) without RPC
			SIM_IMPL, List.of());

	/** The proxy that sends each service's calls; its public methods are named after the remote methods. */
	static final Map<String, String> PROXY_FOR_IMPL = Map.of(DATA_IMPL, DATA_PROXY, DB_IMPL, DB_PROXY, SIM_IMPL, SIM_PROXY);

	/**
	 * Public proxy methods a current desktop does not call over RPC (no reachable caller, or the desktop goes
	 * through /api/v1 or /api/v2 instead), per the same analysis. Older desktops may still send them (the allowlist
	 * keeps them answering), but this policy protects desktops from the 2027-01-05 baseline on, so their types are
	 * not gated. A proxy method in neither list fails the test until it is classified.
	 */
	static final Map<String, Set<String>> PROXY_METHODS_NOT_LIVE = Map.of(
			DATA_PROXY, Set.of(
					"getDataIdentifiers",
					"getDataSetMetadata",
					"getDataSetTimeSeries",
					"getDataSetTimes",
					"getFunctions",
					"getParticleDataExists",
					"getVtuTimes"),
			DB_PROXY, Set.of(
					"curate",
					// the numerics testing framework: its desktop UI was removed (D-21, amended 2026-12-10); the
					// ModelGeometryOP that doTestSuiteOP also carries goes over /api/v2 (#15/#16)
					"doTestSuiteOP",
					"findReferences",
					"getBoundSpecies",
					"getDictionaryReactions",
					"getPreferences",
					"getSimulationStatus",
					"getSimulationXML",
					"getTestSuite",
					"getTestSuiteInfos",
					"groupAddUser",
					"groupRemoveUser",
					"groupSetPrivate",
					"groupSetPublic",
					"replacePreferences"),
			// start, stop and status reads go over /api/v2 (SimulationControllerV2Facade: always v2, never a fallback)
			SIM_PROXY, Set.of(
					// the jobs dialog (G12, 2026-12-10): v2 #7, or a local refusal
					"getSimpleJobStatus",
					"getSimulationStatus",
					"startSimulation",
					"stopSimulation"));

	/**
	 * Classes on the wire regardless of method: the request envelope the desktop posts, and RuntimeException, the
	 * generic failure the services reply with (JDK, so only recorded; vcell-api passes failures to the desktop as text).
	 */
	static final List<String> ENVELOPE_ROOTS = List.of(
			"org.vcell.api.types.rpc.VCellApiRpcBody",
			"java.lang.RuntimeException");

	/**
	 * Fields the walk does not follow although Java serialization would, because no live call can put a value
	 * there. Each needs a reason; without these the static closure balloons to every model class. A cut need not be
	 * reached in the live scope: fieldSimulation was reached through getSimpleJobStatus (SimpleJobStatus.simulationMetadata),
	 * which left the live scope on 2026-12-10 (G12); kept so the walk stays the same if it returns.
	 */
	static final Map<String, String> CUT_FIELDS = new TreeMap<>(Map.of(
			// Was a cut; made transient in this change (a binding, like ASTIdNode.symbolTableEntry). Kept so the walk
			// stays the same if someone removes the modifier: parsed expressions never contain a DerivativeNode,
			// only Expression.derivative() builds one.
			"cbit.vcell.parser.DerivativeNode.symbolTableEntryVariable",
			"only set by bind(); DerivativeNode only comes from Expression.derivative(), never from a parsed expression",
			// SimpleJobStatus builds its SolverTaskDescription from a database tokenizer, with no Simulation attached.
			"cbit.vcell.solver.SolverTaskDescription.fieldSimulation",
			"SimpleJobStatus's SolverTaskDescription is built from a tokenizer; no Simulation is attached"));

	/**
	 * Fields (or generic arguments) whose declared type says nothing about what is sent: Object, Serializable,
	 * Number, raw collections. Each one met by the walk must be listed here with the classes a live call actually
	 * puts there; an unlisted one fails the test.
	 */
	static final Map<String, List<String>> UNBOUNDED_SITES = new TreeMap<>(Map.of(
			// The arguments of the live methods themselves, which the walk visits as method parameters.
			"org.vcell.api.types.rpc.VCellApiRpcRequest.args", List.of(),
			// ExportEvent (makeRemoteFile's return) is the only MessageEvent a live method sends; it carries its
			// progress as a Double.
			"cbit.rmi.event.MessageData.data", List.of("java.lang.Double"),
			// raw Vector of the curves making up the composite
			"cbit.vcell.geometry.CompositeCurve.fieldCurves", List.of("cbit.vcell.geometry.Curve"),
			// ReactionDescription's raw Vectors (getUserReactionDescriptions, shelved reaction database); the server
			// fills them in ReactStepTable, the element types are in the field comments
			"cbit.vcell.model.ReactionDescription.reactionElements", List.of("cbit.vcell.model.SpeciesDescription"),
			"cbit.vcell.model.ReactionDescription.reSpeciesContextNames", List.of("java.lang.String"),
			"cbit.vcell.model.ReactionDescription.reStructNames", List.of("java.lang.String"),
			"cbit.vcell.model.ReactionDescription.stoich", List.of("java.lang.Integer"),
			"cbit.vcell.model.ReactionDescription.type", List.of("java.lang.Character"),
			// SpeciesContexts, but every entry the server sends is null: only the desktop's resolve() fills them, and
			// no live call sends a ReactionDescription to the server
			"cbit.vcell.model.ReactionDescription.resolvedSC", List.of()));

	/** Roots scanned for implementors of open types: the main code of every module that defines wire classes. */
	static final List<String> SCAN_ANCHORS = List.of(
			"org.vcell.util.BigString",                 // vcell-util
			"cbit.vcell.parser.Expression",             // vcell-math
			"cbit.vcell.simdata.DataServerImpl",        // vcell-core
			"cbit.vcell.modeldb.DatabaseServerImpl",    // vcell-server
			"org.vcell.api.types.rpc.VCellApiRpcBody"   // vcell-api-types
	);

	/** Package prefixes of VCell's own classes: these must pin serialVersionUID. */
	static final List<String> VCELL_PREFIXES = List.of("cbit.", "org.vcell.", "edu.uchc.", "ncsa.");

	static Set<String> liveMethodsFlat() {
		Set<String> s = new TreeSet<>();
		LIVE_METHODS.forEach((impl, names) -> names.forEach(n -> s.add(impl + "." + n)));
		return s;
	}
}
