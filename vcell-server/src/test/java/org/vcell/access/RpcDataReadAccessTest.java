package org.vcell.access;

import cbit.vcell.export.server.ASCIISpecs;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportParamScanInfo;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.SimNameSimDataID;
import cbit.vcell.message.RpcMethodAllowlist;
import cbit.vcell.message.VCRpcRequest;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.server.bootstrap.client.RpcDataServerProxy;
import cbit.vcell.message.server.bootstrap.client.RpcSender;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.MergedDataInfo;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationDataIdentifierOldStyle;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.rmi.event.MessageEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.db.ConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;
import org.vcell.util.document.VCDataIdentifier;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RpcDataReadAccess}: every data service RPC method, called as the desktop's own proxy
 * ({@link RpcDataServerProxy}) builds the call, is allowed or refused by the same decisions as {@code /api/v2}. The
 * database decisions ({@link AccessPolicy#canReadResults}, {@link AccessPolicy#canReadFieldData},
 * {@link AccessPolicy#isAdmin}) are stood in for here; {@code RpcDataReadAccessSqlTest} runs them on the database.
 */
@Tag("Fast")
public class RpcDataReadAccessTest {

	static final User OWNER = new User("owner1", new KeyValue("20"));
	static final User MEMBER = new User("member1", new KeyValue("30"));
	static final User OTHER = new User("other1", new KeyValue("40"));
	static final User ADMIN = new User("admin1", new KeyValue("10"));
	static final User SUPPORT = new User("support1", new KeyValue("50"));   // vcellSupport claim in the database

	static final KeyValue PRIVATE_SIM = new KeyValue("1001");     // OWNER's, linked by a private document
	static final KeyValue SHARED_SIM = new KeyValue("1002");      // linked by a document shared with MEMBER
	static final KeyValue PUBLIC_SIM = new KeyValue("1003");      // linked by a public document
	static final KeyValue SUPPORT_SIM = new KeyValue("1004");     // linked by a document shared with the support account
	static final KeyValue OTHERS_PRIVATE_SIM = new KeyValue("1005"); // OTHER's, private
	static final KeyValue MISSING_SIM = new KeyValue("9999");
	static final KeyValue FIELD_DATA = new KeyValue("5001");      // OWNER's field data
	static final KeyValue PUBLIC = new KeyValue("0");

	static final Map<KeyValue, User> SIM_OWNERS = Map.of(PRIVATE_SIM, OWNER, SHARED_SIM, OWNER, PUBLIC_SIM, OWNER,
			SUPPORT_SIM, OWNER, OTHERS_PRIVATE_SIM, OTHER);

	/** The decisions the database would make for the fixture above. */
	static final class StandInPolicy extends AccessPolicy {
		final Map<KeyValue, Set<KeyValue>> readersBySim = Map.of(
				PRIVATE_SIM, Set.of(OWNER.getID()),
				SHARED_SIM, Set.of(OWNER.getID(), MEMBER.getID()),
				PUBLIC_SIM, Set.of(OWNER.getID(), PUBLIC),
				// a stand-in: whatever the policy's results rule reaches (Q-12 reach, #2510) is what RPC allows;
				// RpcDataReadAccessSqlTest runs the real rule
				SUPPORT_SIM, Set.of(OWNER.getID(), SUPPORT.getID()),
				OTHERS_PRIVATE_SIM, Set.of(OTHER.getID()));
		final AtomicInteger calls = new AtomicInteger();

		StandInPolicy() {
			super(noConnections());
		}

		@Override
		public boolean isAdmin(User caller) {
			return caller != null && ADMIN.getID().equals(caller.getID());
		}

		@Override
		public boolean canReadResults(User caller, KeyValue simulationKey) {
			calls.incrementAndGet();
			Set<KeyValue> readers = readersBySim.get(simulationKey);
			if (readers == null) return false;
			if (isAdmin(caller)) return true;
			return readers.contains(PUBLIC) || (caller != null && readers.contains(caller.getID()));
		}

		@Override
		public boolean canReadFieldData(User caller, KeyValue fieldDataKey) {
			calls.incrementAndGet();
			if (!FIELD_DATA.equals(fieldDataKey) || caller == null) return false;
			return isAdmin(caller) || OWNER.getID().equals(caller.getID());
		}
	}

	static final class StandInOwners implements RpcDataReadAccess.Owners {
		final AtomicInteger lookups = new AtomicInteger();

		@Override
		public User simulationOwner(KeyValue simulationKey) {
			lookups.incrementAndGet();
			return SIM_OWNERS.get(simulationKey);
		}

		@Override
		public User fieldDataOwner(KeyValue fieldDataKey) {
			lookups.incrementAndGet();
			return FIELD_DATA.equals(fieldDataKey) ? OWNER : null;
		}
	}

	static ConnectionFactory noConnections() {
		return (ConnectionFactory) Proxy.newProxyInstance(ConnectionFactory.class.getClassLoader(),
				new Class<?>[]{ConnectionFactory.class}, (proxy, method, args) -> {
					throw new UnsupportedOperationException("no database in this test");
				});
	}

	final StandInPolicy policy = new StandInPolicy();
	final StandInOwners owners = new StandInOwners();
	final RpcDataReadAccess access = new RpcDataReadAccess(policy, owners);

	static VCSimulationDataIdentifier results(KeyValue sim, int job) {
		return new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, SIM_OWNERS.getOrDefault(sim, OWNER)), job);
	}

	static ExternalDataIdentifier fieldData() {
		return new ExternalDataIdentifier(FIELD_DATA, OWNER, "fd");
	}

	// ------------------------------------------------------------------ desktop-shaped calls

	/** One RPC call as the desktop's proxy sends it: the method and its arguments. */
	record Call(String method, Object[] args) { }

	@FunctionalInterface
	interface ProxyCall {
		void call(RpcDataServerProxy proxy) throws Exception;
	}

	/** The call {@code proxyCall} makes, captured instead of sent (answered with null, or false where a boolean is due). */
	static Call capture(User desktopUser, ProxyCall proxyCall) {
		UserLoginInfo login = new UserLoginInfo(desktopUser.getName());
		login.setUser(desktopUser);
		List<Call> sent = new ArrayList<>();
		RpcSender sender = new RpcSender() {
			@Override
			public Object sendRpcMessage(VCellQueue queue, VCRpcRequest request, boolean returnRequired, int timeoutMS,
					String[] specialProperties, Object[] specialValues, UserLoginInfo userLoginInfo) {
				assertEquals(VCellQueue.DataRequestQueue, queue);
				sent.add(new Call(request.getMethodName(), request.getArguments()));
				return "getParticleDataExists".equals(request.getMethodName()) ? Boolean.FALSE : null;
			}

			@Override
			public MessageEvent[] getMessageEvents() {
				return new MessageEvent[0];
			}
		};
		try {
			proxyCall.call(new RpcDataServerProxy(login, sender));
		} catch (Exception e) {
			throw new AssertionError(e);
		}
		assertEquals(1, sent.size());
		return sent.get(0);
	}

	static final OutputContext NO_FUNCTIONS = new OutputContext(new AnnotatedFunction[0]);

	/** Every data service method the desktop calls, naming {@code id}, as the desktop sends it. */
	static List<Call> desktopCalls(User desktopUser, VCDataIdentifier id) {
		List<ProxyCall> calls = List.of(
				p -> p.getDataIdentifiers(NO_FUNCTIONS, id),
				p -> p.getDataSetTimes(id),
				p -> p.getFunctions(NO_FUNCTIONS, id),
				p -> p.getLineScan(NO_FUNCTIONS, id, "v", 0.0, null),
				p -> p.getMesh(id),
				p -> p.getODEData(id),
				p -> p.getLangevinBatchResultSet(id),
				p -> p.getLangevinTrajectory(id),
				p -> p.getFenicsBundleFile(id, "bundle.json"),
				p -> p.getFenicsBundleLocatedSamples(id, "m", "c", new String[]{"a"}, new double[]{0}, true, new int[]{0}),
				p -> p.getFenicsBundleSamples(id, new String[]{"a"}, new int[]{0}, new int[]{0}),
				p -> p.getFenicsBundleFiles(id, new String[]{"a"}),
				p -> p.getParticleDataBlock(id, 0.0),
				p -> p.getParticleDataExists(id),
				p -> p.getSimDataBlock(NO_FUNCTIONS, id, "v", 0.0),
				p -> p.getTimeSeriesValues(NO_FUNCTIONS, id, new TimeSeriesJobSpec(new String[]{"v"}, new int[][]{{0}}, null, 0, 1, 1, null)),
				p -> p.getDataSetMetadata(id),
				p -> p.getDataSetTimeSeries(id, new String[]{"v"}),
				p -> p.getEmptyVtuMeshFiles(id, 0),
				p -> p.getVtuMeshData(NO_FUNCTIONS, id, null, 0.0),
				p -> p.getVtuVarInfos(NO_FUNCTIONS, id),
				p -> p.getVtuTimes(id),
				p -> p.getNFSimMolecularConfigurations(id),
				p -> p.doDataOperation(new DataOperation.DataProcessingOutputInfoOP(id, false, NO_FUNCTIONS)),
				p -> p.doDataOperation(new DataOperation.DataProcessingOutputDataValuesOP(id, "v",
						DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper.createAllTimeTimePointHelper(),
						DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper.createAllDataIndexesDataIndexHelper(),
						NO_FUNCTIONS, null)),
				p -> p.doDataOperation(new DataOperation.DataProcessingOutputTimeSeriesOP(id, null, NO_FUNCTIONS, new double[]{0})),
				p -> p.makeRemoteFile(NO_FUNCTIONS, export(id, ExportFormat.N5, null)),
				p -> p.makeRemoteFile(NO_FUNCTIONS, export(id, ExportFormat.CSV, new SimNameSimDataID[0])));
		List<Call> captured = new ArrayList<>();
		for (ProxyCall c : calls) {
			captured.add(capture(desktopUser, c));
		}
		return captured;
	}

	static ExportSpecs export(VCDataIdentifier id, ExportFormat format, SimNameSimDataID[] extras) {
		ASCIISpecs ascii = extras == null ? null
				: new ASCIISpecs(extras, ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, format,
						ASCIISpecs.CsvRoiLayout.var_time_val, false, false);
		return new ExportSpecs(id, format, null, null, null, ascii, "sim", "app");
	}

	private void assertAllowed(User caller, VCDataIdentifier id) {
		for (Call c : desktopCalls(caller, id)) {
			assertDoesNotThrow(() -> access.requireReadable(caller, c.method(), c.args()),
					caller.getName() + " " + c.method() + " " + id);
		}
	}

	private void assertRefused(User caller, VCDataIdentifier id) {
		for (Call c : desktopCalls(caller, id)) {
			ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class,
					() -> access.requireReadable(caller, c.method(), c.args()), caller.getName() + " " + c.method() + " " + id);
			assertTrue(e.getMessage().endsWith(" not found"), e.getMessage());
		}
	}

	// ------------------------------------------------------------------ coverage

	@Test
	public void checkedMethodsAreTheDataServiceMethodsOnTheAllowlist() {
		Set<String> implemented = new TreeSet<>();
		for (Method m : DataServerImpl.class.getMethods()) {
			if (Modifier.isPublic(m.getModifiers()) && RpcMethodAllowlist.DATA.contains(m.getName())) {
				implemented.add(m.getName());
			}
		}
		assertEquals(implemented, new TreeSet<>(RpcDataReadAccess.CHECKED_METHODS));
	}

	@Test
	public void theDesktopCallsEveryCheckedMethod() {
		Set<String> called = new TreeSet<>();
		for (Call c : desktopCalls(OWNER, results(PRIVATE_SIM, 0))) called.add(c.method());
		assertEquals(new TreeSet<>(RpcDataReadAccess.CHECKED_METHODS), called);
	}

	@Test
	public void aMethodTheDataServiceDoesNotImplementIsRefused() {
		for (String method : RpcMethodAllowlist.DATA) {
			if (RpcDataReadAccess.CHECKED_METHODS.contains(method)) continue;
			assertThrows(ObjectNotFoundException.class,
					() -> access.requireReadable(OWNER, method, new Object[]{OWNER, results(PRIVATE_SIM, 0)}), method);
		}
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OWNER, null, new Object[]{results(PRIVATE_SIM, 0)}));
	}

	@Test
	public void aCallNamingNoDataSetIsRefused() {
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OWNER, "getMesh", new Object[]{OWNER}));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OWNER, "getMesh", new Object[]{OWNER, null}));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OWNER, "getMesh", null));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OWNER, "makeRemoteFile",
				new Object[]{NO_FUNCTIONS, OWNER, export(null, ExportFormat.N5, null)}));
	}

	@Test
	public void noCallerIsRefused() {
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(null, "getMesh", new Object[]{results(PUBLIC_SIM, 0)}));
		assertThrows(ObjectNotFoundException.class,
				() -> access.requireReadable(new User("owner1", null), "getMesh", new Object[]{results(PUBLIC_SIM, 0)}));
	}

	// ------------------------------------------------------------------ simulation results

	@Test
	public void ownerReadsOwnResults() {
		assertAllowed(OWNER, results(PRIVATE_SIM, 0));
		assertAllowed(OWNER, results(PRIVATE_SIM, 3));   // a parameter scan's job: the simulation is what is checked
	}

	@Test
	public void sharedAndPublicResultsAreReadable() {
		assertAllowed(MEMBER, results(SHARED_SIM, 0));
		assertAllowed(MEMBER, results(PUBLIC_SIM, 0));
		assertAllowed(OTHER, results(PUBLIC_SIM, 0));
	}

	@Test
	public void anUnrelatedUserIsRefused() {
		assertRefused(OTHER, results(PRIVATE_SIM, 0));
		assertRefused(OTHER, results(SHARED_SIM, 0));
		assertRefused(MEMBER, results(PRIVATE_SIM, 0));
		assertRefused(OWNER, results(OTHERS_PRIVATE_SIM, 0));
	}

	@Test
	public void adminReadsEveryExistingSimulation() {
		for (KeyValue sim : SIM_OWNERS.keySet()) {
			assertAllowed(ADMIN, results(sim, 0));
		}
		assertRefused(ADMIN, results(MISSING_SIM, 0));
	}

	@Test
	public void supportReadsOnlyWhatThePolicyReaches() {
		assertAllowed(SUPPORT, results(SUPPORT_SIM, 0));
		assertAllowed(SUPPORT, results(PUBLIC_SIM, 0));
		assertRefused(SUPPORT, results(PRIVATE_SIM, 0));
		assertRefused(SUPPORT, results(SHARED_SIM, 0));
	}

	@Test
	public void claimsOnTheCallerObjectAreNotUsed() {
		SpecialUser claims = new SpecialUser(OTHER.getName(), OTHER.getID(),
				new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.admins, SpecialUser.SPECIAL_CLAIM.vcellSupport});
		assertRefused(claims, results(PRIVATE_SIM, 0));
		assertRefused(claims, results(SUPPORT_SIM, 0));
	}

	@Test
	public void aMissingSimulationIsRefusedLikeAnUnreadableOne() throws Exception {
		ObjectNotFoundException missing = assertThrows(ObjectNotFoundException.class,
				() -> access.requireReadable(OTHER, "getMesh", new Object[]{OTHER, results(MISSING_SIM, 0)}));
		ObjectNotFoundException unreadable = assertThrows(ObjectNotFoundException.class,
				() -> access.requireReadable(OTHER, "getMesh", new Object[]{OTHER, results(PRIVATE_SIM, 0)}));
		assertEquals(missing.getMessage().replace("9999", "#"), unreadable.getMessage().replace("1001", "#"));
	}

	@Test
	public void oldStyleIdentifiersAreChecked() {
		assertAllowed(OWNER, VCSimulationDataIdentifierOldStyle.createVCSimulationDataIdentifierOldStyle(results(PRIVATE_SIM, 0)));
		assertRefused(OTHER, VCSimulationDataIdentifierOldStyle.createVCSimulationDataIdentifierOldStyle(results(PRIVATE_SIM, 0)));
	}

	@Test
	public void anOwnerOtherThanTheDatabasesIsRefused() {
		// a readable simulation, named under another user's directory
		VCSimulationDataIdentifier underOther = new VCSimulationDataIdentifier(new VCSimulationIdentifier(PUBLIC_SIM, OTHER), 0);
		assertRefused(OTHER, underOther);
		VCSimulationDataIdentifier wrongKey = new VCSimulationDataIdentifier(
				new VCSimulationIdentifier(PUBLIC_SIM, new User(OWNER.getName(), new KeyValue("77"))), 0);
		assertRefused(OTHER, wrongKey);
		VCSimulationDataIdentifier noOwner = new VCSimulationDataIdentifier(new VCSimulationIdentifier(PUBLIC_SIM, null), 0);
		assertRefused(OTHER, noOwner);
	}

	// ------------------------------------------------------------------ field data

	@Test
	public void fieldDataIsReadByItsOwnerAndAdminsOnly() {
		assertAllowed(OWNER, fieldData());
		assertAllowed(ADMIN, fieldData());
		assertRefused(MEMBER, fieldData());
		assertRefused(OTHER, fieldData());
		assertRefused(SUPPORT, fieldData());
		assertRefused(OTHER, new ExternalDataIdentifier(FIELD_DATA, OTHER, "fd"));   // under another directory
		assertRefused(ADMIN, new ExternalDataIdentifier(new KeyValue("5999"), OWNER, "none"));
	}

	// ------------------------------------------------------------------ merged data

	@Test
	public void mergedDataIsTheCallersOwnOverReadableParts() {
		MergedDataInfo mine = new MergedDataInfo(MEMBER, new VCDataIdentifier[]{results(SHARED_SIM, 0), results(PUBLIC_SIM, 0)},
				MergedDataInfo.createDefaultPrefixNames(2));
		assertAllowed(MEMBER, mine);
		MergedDataInfo withPrivate = new MergedDataInfo(MEMBER, new VCDataIdentifier[]{results(SHARED_SIM, 0), results(PRIVATE_SIM, 0)},
				MergedDataInfo.createDefaultPrefixNames(2));
		assertRefused(MEMBER, withPrivate);
		MergedDataInfo someoneElses = new MergedDataInfo(OWNER, new VCDataIdentifier[]{results(PUBLIC_SIM, 0)},
				MergedDataInfo.createDefaultPrefixNames(1));
		assertRefused(MEMBER, someoneElses);
		MergedDataInfo nested = new MergedDataInfo(MEMBER, new VCDataIdentifier[]{mine}, MergedDataInfo.createDefaultPrefixNames(1));
		assertRefused(MEMBER, nested);
		MergedDataInfo empty = new MergedDataInfo(MEMBER, new VCDataIdentifier[0], new String[0]);
		assertRefused(MEMBER, empty);
	}

	// ------------------------------------------------------------------ exports

	static SimNameSimDataID extra(KeyValue sim, boolean scan) {
		ExportParamScanInfo scanInfo = scan
				? new ExportParamScanInfo(new int[]{0, 1, 2}, 0, new String[]{"k"}, new String[][]{{"1"}, {"2"}, {"3"}})
				: null;
		return new SimNameSimDataID("extra " + sim, new VCSimulationIdentifier(sim, SIM_OWNERS.getOrDefault(sim, OWNER)), scanInfo);
	}

	private Call csvExport(User caller, KeyValue main, SimNameSimDataID... extras) {
		return capture(caller, p -> p.makeRemoteFile(NO_FUNCTIONS, export(results(main, 0), ExportFormat.CSV, extras)));
	}

	@Test
	public void aCsvExportNamingAnotherUsersPrivateSimulationIsRefused() {
		Call call = csvExport(MEMBER, SHARED_SIM, extra(PUBLIC_SIM, false), extra(OTHERS_PRIVATE_SIM, false));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(MEMBER, call.method(), call.args()));
		Call scan = csvExport(MEMBER, SHARED_SIM, extra(PRIVATE_SIM, true));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(MEMBER, scan.method(), scan.args()));
	}

	@Test
	public void aCsvExportOfReadableSimulationsIsAllowed() {
		Call call = csvExport(MEMBER, SHARED_SIM, extra(SHARED_SIM, false), extra(PUBLIC_SIM, true));
		assertDoesNotThrow(() -> access.requireReadable(MEMBER, call.method(), call.args()));
		Call admin = csvExport(ADMIN, PRIVATE_SIM, extra(OTHERS_PRIVATE_SIM, true));
		assertDoesNotThrow(() -> access.requireReadable(ADMIN, admin.method(), admin.args()));
	}

	@Test
	public void aCsvExportWithAnUnreadableMainDataSetIsRefusedWhateverItsExtras() {
		Call call = csvExport(OTHER, PRIVATE_SIM, extra(PUBLIC_SIM, false));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OTHER, call.method(), call.args()));
	}

	@Test
	public void aCsvExportWithAnExtraNamingNoSimulationIsRefused() {
		Call call = csvExport(OWNER, PRIVATE_SIM, new SimNameSimDataID("none", null, null));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OWNER, call.method(), call.args()));
	}

	@Test
	public void theFieldDataViewersCsvExportIsCheckedAsFieldData() {
		// FieldDataWindowManager names the field data set as the export's one simulation, by its key and owner
		SimNameSimDataID self = new SimNameSimDataID("temp", new VCSimulationIdentifier(FIELD_DATA, OWNER), null);
		Call own = capture(OWNER, p -> p.makeRemoteFile(NO_FUNCTIONS, export(fieldData(), ExportFormat.CSV, new SimNameSimDataID[]{self})));
		assertDoesNotThrow(() -> access.requireReadable(OWNER, own.method(), own.args()));
		assertDoesNotThrow(() -> access.requireReadable(ADMIN, own.method(), own.args()));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OTHER, own.method(), own.args()));
		// a field data key named beside another data set is a simulation key, as before
		Call beside = capture(OWNER, p -> p.makeRemoteFile(NO_FUNCTIONS, export(results(PRIVATE_SIM, 0), ExportFormat.CSV, new SimNameSimDataID[]{self})));
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OWNER, beside.method(), beside.args()));
	}

	@Test
	public void anExtraUnderAnotherDirectoryIsRefused() {
		SimNameSimDataID underOther = new SimNameSimDataID("x", new VCSimulationIdentifier(PUBLIC_SIM, OTHER), null);
		Call call = csvExport(OTHER, PUBLIC_SIM, underOther);
		assertThrows(ObjectNotFoundException.class, () -> access.requireReadable(OTHER, call.method(), call.args()));
	}

	// ------------------------------------------------------------------ cost

	@Test
	public void ownersAreLookedUpOncePerDataSet() throws DataAccessException {
		Object[] args = capture(MEMBER, p -> p.getSimDataBlock(NO_FUNCTIONS, results(SHARED_SIM, 0), "v", 0.0)).args();
		for (int i = 0; i < 100; i++) {
			access.requireReadable(MEMBER, "getSimDataBlock", args);
		}
		assertEquals(1, owners.lookups.get());
		assertEquals(100, policy.calls.get(), "access is the policy's (which caches its decisions), once per call");
	}

	@Test
	public void ownersAreNotLookedUpForAnUnreadableDataSet() {
		Map<String, Integer> before = new HashMap<>(Map.of("lookups", owners.lookups.get()));
		assertRefused(OTHER, results(PRIVATE_SIM, 0));
		assertEquals(before.get("lookups"), owners.lookups.get());
	}
}
