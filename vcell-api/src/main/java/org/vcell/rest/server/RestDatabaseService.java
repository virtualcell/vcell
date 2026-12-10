package org.vcell.rest.server;

import cbit.sql.QueryHashtable;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.MappingException;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.math.MathException;
import cbit.vcell.matrix.MatrixException;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCMessagingService;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.model.ModelException;
import cbit.vcell.modeldb.*;
import cbit.vcell.modeldb.DatabaseServerImpl.OrderBy;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationDocumentLink;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.DataSetMetadata;
import cbit.vcell.simdata.DataSetTimeSeries;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.restlet.representation.ByteArrayRepresentation;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.common.BiomodelOMEXResource;
import org.vcell.rest.common.OverrideRepresentation;
import org.vcell.rest.common.SimulationRepresentation;
import org.vcell.rest.common.SimulationStatusRepresentation;
import org.vcell.rest.rpc.RpcDataServerProxy;
import org.vcell.rest.rpc.RpcSimServerProxy;
import org.vcell.sbml.OmexPythonUtils;
import org.vcell.sedml.ModelFormat;
import org.vcell.sedml.PublicationMetadata;
import org.vcell.sedml.SEDMLExporter;
import org.vcell.util.*;
import org.vcell.util.document.*;

import java.beans.PropertyVetoException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

public class RestDatabaseService {
	private final static Logger lg = LogManager.getLogger(RestDatabaseService.class);

	private DatabaseServerImpl databaseServerImpl = null;
	private LocalAdminDbServer localAdminDbServer = null;
	ConcurrentHashMap<KeyValue, SimContextRep> scMap = new ConcurrentHashMap<KeyValue, SimContextRep>();
	ConcurrentHashMap<KeyValue, SimulationRep> simMap = new ConcurrentHashMap<KeyValue, SimulationRep>();
	VCMessagingService vcMessagingService = null;
	SimulationDatabaseDirect simulationDatabaseDirect;

	public RestDatabaseService(DatabaseServerImpl databaseServerImpl, LocalAdminDbServer localAdminDbServer, VCMessagingService vcMessagingService) {
		this.databaseServerImpl = databaseServerImpl;
		this.localAdminDbServer = localAdminDbServer;
		this.vcMessagingService = vcMessagingService;
		this.simulationDatabaseDirect = new SimulationDatabaseDirect(databaseServerImpl.getAdminDBTopLevel(), databaseServerImpl, false);

	}

	/** A service with no database or messaging behind it, for a test double that overrides what a test calls. */
	protected RestDatabaseService() {
	}

	private record CachedRpcCaller(SpecialUser user, long expiresAtMS) {}
	private static final long RPC_CALLER_CACHE_MS = 60_000;
	private final ConcurrentHashMap<KeyValue, CachedRpcCaller> rpcCallerCache = new ConcurrentHashMap<>();

	/**
	 * The user an RPC acts as, read from the database (with its real special claims) rather than taken from
	 * the client's serialized arguments, which could carry forged claims. Cached briefly per user.
	 */
	public SpecialUser getRpcCaller(User authenticatedUser) throws DataAccessException {
		long nowMS = System.currentTimeMillis();
		CachedRpcCaller cachedCaller = this.rpcCallerCache.get(authenticatedUser.getID());
		if (cachedCaller != null && cachedCaller.expiresAtMS() > nowMS) return cachedCaller.user();

		SpecialUser databaseUser = this.localAdminDbServer.getUser(authenticatedUser.getName());
		if (databaseUser == null || !authenticatedUser.getID().equals(databaseUser.getID())) {
			throw new PermissionException("authenticated user '" + authenticatedUser.getName() + "' not found");
		}
		this.rpcCallerCache.put(authenticatedUser.getID(), new CachedRpcCaller(databaseUser, nowMS + RestDatabaseService.RPC_CALLER_CACHE_MS));
		return databaseUser;
	}

	/**
	 * Refuses an RPC call to the data service unless {@code rpcCaller} may read every data set it names
	 * ({@link org.vcell.access.RpcDataReadAccess}).
	 *
	 * @param rpcCaller the user the call acts as, from {@link #getRpcCaller}
	 */
	public void requireRpcDataReadable(User rpcCaller, String method, Object[] args) throws DataAccessException {
		this.databaseServerImpl.getRpcDataReadAccess().requireReadable(rpcCaller, method, args);
	}

	public SpecialUser.SPECIAL_CLAIM[] getSpecialClaims(User user) throws DataAccessException {
		SpecialUser userWithClaims = localAdminDbServer.getUser(user.getName());
		return userWithClaims.getMySpecials();
	}

	public static class SimulationSaveResponse {
		public final BioModel newBioModel;
		public final Simulation newSimulation;

		public SimulationSaveResponse(BioModel newBioModel, Simulation newSimulation){
			this.newBioModel = newBioModel;
			this.newSimulation = newSimulation;
		}
	}

	public VCInfoContainer getVCInfoContainer(User vcellUser) throws DataAccessException{
		return databaseServerImpl.getVCInfoContainer(vcellUser);
	}

	public BigString getBioModelXML(KeyValue bmKey,User vcellUser) throws DataAccessException{
		return databaseServerImpl.getBioModelXML(vcellUser, bmKey);
	}

	public BigString getMathModelXML(KeyValue mmKey,User vcellUser) throws DataAccessException{
		return databaseServerImpl.getMathModelXML(vcellUser, mmKey);
	}

	public SimulationStatus[] getSimulationStatus(KeyValue[] simulationKeys,User vcellUser) throws DataAccessException{
		return simulationDatabaseDirect.getSimulationStatus(simulationKeys);
	}

	public SimulationStatus getSimulationStatus(KeyValue simulationKey,User vcellUser) throws DataAccessException{
		return simulationDatabaseDirect.getSimulationStatus(simulationKey);
	}

	public String getBasicStatistics() throws SQLException, DataAccessException{
		return databaseServerImpl.getAdminDBTopLevel().getBasicStatistics();
	}

	/**
	 * RPC B1 {@code getSpecialUsers}, as {@code RpcRestlet} answers it for the signed-in caller: the caller's own
	 * entries only, for each claim they hold a map holding them and the row's detail text
	 * (docs/api-v2-identity-events-design.md ID-3). The same type as before, so released desktops read it unchanged;
	 * their two callers only ask whether the signed-in user holds {@code powerUsers}. In-process readers of the whole
	 * table (sched, vcell-admin) call {@code DatabaseServerImpl} directly and are not affected.
	 *
	 * @param user the signed-in caller; null answers an empty map
	 */
	public TreeMap<SpecialUser.SPECIAL_CLAIM,TreeMap<User,String>> getSpecialUsers(User user) throws DataAccessException{
		if (user == null) {
			return new TreeMap<>();
		}
		return DbDriver.onlyEntriesOf(allSpecialUsers(user), user);
	}

	/** The whole special-users table; a seam for tests. */
	protected TreeMap<SpecialUser.SPECIAL_CLAIM,TreeMap<User,String>> allSpecialUsers(User user) throws DataAccessException{
		return databaseServerImpl.getSpecialUsers(user);
	}

	public SimulationSaveResponse saveSimulation(BiomodelSimulationSaveServerResource resource, User vcellUser, List<OverrideRepresentation> overrideRepresentations) throws PermissionException, ObjectNotFoundException, DataAccessException, SQLException, XmlParseException, PropertyVetoException, MappingException, ExpressionException{
		String simId = resource.getAttribute(VCellApiApplication.SIMULATIONID);
		KeyValue simKey = new KeyValue(simId);
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null){
			throw new ObjectNotFoundException("Simulation with key "+simKey+" not found");
		}
		boolean myModel = simRep.getOwner().compareEqual(vcellUser);
		// get the bioModel
		String biomodelId = resource.getAttribute(VCellApiApplication.BIOMODELID);
		KeyValue biomodelKey = new KeyValue(biomodelId);
		BigString bioModelXML = this.databaseServerImpl.getBioModelXML(vcellUser, biomodelKey);
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(bioModelXML.toString()));
		// copy the simulation as new
		Simulation origSimulation = null;
		for (Simulation sim : bioModel.getSimulations()){
			if (sim.getKey().equals(simKey)){
				origSimulation = sim;
			}
		}
		if (origSimulation==null){
			throw new RuntimeException("cannot find original Simulation");
		}

		SimulationContext simContext = bioModel.getSimulationContext(origSimulation);
		Simulation newUnsavedSimulation = simContext.copySimulation(origSimulation);

		// make appropriate changes
		// MATH OVERRIDES
		MathOverrides mathOverrides = new MathOverrides(newUnsavedSimulation);
		for (OverrideRepresentation overrideRep : overrideRepresentations){
			overrideRep.applyMathOverrides(mathOverrides);
		}
		newUnsavedSimulation.setMathOverrides(mathOverrides);

		// save bioModel
		String editedBioModelXML = XmlHelper.bioModelToXML(bioModel);
		ServerDocumentManager serverDocumentManager = new ServerDocumentManager(this.databaseServerImpl);
		String modelName = bioModel.getName();
		if (!myModel){
			modelName = modelName+"_"+Math.abs(new Random().nextInt());
		}
		String newBioModelXML = serverDocumentManager.saveBioModel(new QueryHashtable(), vcellUser, editedBioModelXML, modelName, null);
		BioModel savedBioModel = XmlHelper.XMLToBioModel(new XMLSource(newBioModelXML));
		Simulation savedSimulation = null;
		for (Simulation sim : savedBioModel.getSimulations()){
			if (sim.getName().equals(newUnsavedSimulation.getName())){
				savedSimulation = sim;
			}
		}
		if (savedSimulation==null){
			throw new RuntimeException("cannot find new Simulation");
		}
		return new SimulationSaveResponse(savedBioModel, savedSimulation);
	}

	public SimulationRep startSimulation(BiomodelSimulationStartServerResource resource, User vcellUser) throws PermissionException, ObjectNotFoundException, DataAccessException, SQLException{
		String simId = resource.getAttribute(VCellApiApplication.SIMULATIONID);  // resource.getRequestAttributes().get(VCellApiApplication.SIMDATAID);
		KeyValue simKey = new KeyValue(simId);
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null){
			throw new ObjectNotFoundException("Simulation with key "+simKey+" not found");
		}
		User owner = simRep.getOwner();
		if (!owner.compareEqual(vcellUser)){
			throw new PermissionException("not authorized to start simulation");
		}
		int scanCount = simRep.getScanCount();

		callStartSimulation(vcMessagingService, vcellUser, simKey, owner, scanCount);
		return simRep;
	}

	public static void callStartSimulation(VCMessagingService vcMessagingService, User vcellUser, KeyValue simKey, User owner, int scanCount) throws DataAccessException {
		try (VCMessageSession rpcSession = vcMessagingService.createProducerSession()) {
			UserLoginInfo userLoginInfo = new UserLoginInfo(vcellUser.getName());
			try {
				userLoginInfo.setUser(vcellUser);
			} catch (Exception e) {
				lg.error(e.getMessage(), e);
				throw new DataAccessException(e.getMessage());
			}
			RpcSimServerProxy rpcSimServerProxy = new RpcSimServerProxy(userLoginInfo, rpcSession);
			VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
			rpcSimServerProxy.startSimulation(vcellUser, vcSimID, scanCount);
		}
	}

	public SimulationRep stopSimulation(BiomodelSimulationStopServerResource resource, User vcellUser) throws PermissionException, ObjectNotFoundException, DataAccessException, SQLException{
		String simId = resource.getAttribute(VCellApiApplication.SIMULATIONID);  // resource.getRequestAttributes().get(VCellApiApplication.SIMDATAID);
		KeyValue simKey = new KeyValue(simId);
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null){
			throw new ObjectNotFoundException("Simulation with key "+simKey+" not found");
		}
		User owner = simRep.getOwner();
		if (!owner.compareEqual(vcellUser)){
			throw new PermissionException("not authorized to stop simulation");
		}

		callStopSimulation(vcMessagingService, vcellUser, simKey, owner);
		return simRep;
	}

	public static void callStopSimulation(VCMessagingService vcMessagingService, User vcellUser, KeyValue simKey, User owner) throws DataAccessException {
		try (VCMessageSession rpcSession = vcMessagingService.createProducerSession()) {
			UserLoginInfo userLoginInfo = new UserLoginInfo(vcellUser.getName());
			try {
				userLoginInfo.setUser(vcellUser);
			} catch (Exception e) {
				lg.error(e.getMessage(), e);
				throw new DataAccessException(e.getMessage());
			}
			RpcSimServerProxy rpcSimServerProxy = new RpcSimServerProxy(userLoginInfo, rpcSession);
			VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
			rpcSimServerProxy.stopSimulation(vcellUser, vcSimID);
		}
	}

	/**
	 * May {@code caller} read the results of simulation {@code simKey}? {@link org.vcell.access.AccessPolicy#canReadResults},
	 * the rule the RPC data reads and {@code /api/v2} use: the owner, a reader of a document that links the simulation
	 * (public, or shared through a group), support staff as that policy allows them, administrators.
	 *
	 * @param caller the signed-in user, or null for an anonymous caller (public results only)
	 */
	protected boolean canReadResults(User caller, KeyValue simKey) throws DataAccessException {
		return this.databaseServerImpl.canReadResults(caller, simKey);
	}

	/**
	 * Refuses unless {@code caller} may read the results of {@code simKey}, with the same not-found as a simulation that
	 * does not exist.
	 *
	 * @param caller the signed-in user, or null for an anonymous caller
	 */
	private void requireResultsReadable(User caller, KeyValue simKey) throws ObjectNotFoundException, DataAccessException {
		if (!canReadResults(caller, simKey)) {
			// debug only: crawlers request many simulations that do not exist, and those are answered here too
			if (lg.isDebugEnabled()) lg.debug("v0 simdata not readable or missing: caller=" + (caller == null ? null : caller.getName()) + ", simKey=" + simKey);
			throw simulationNotFound(simKey);
		}
	}

	private static ObjectNotFoundException simulationNotFound(KeyValue simKey) {
		return new ObjectNotFoundException("Simulation with key "+simKey+" not found");
	}

	/** The data service's metadata for a data set (an RPC); separate so a test can stand in for the data service. */
	protected DataSetMetadata fetchDataSetMetadata(UserLoginInfo userLoginInfo, VCDataIdentifier vcdID) throws DataAccessException {
		try (VCMessageSession rpcSession = vcMessagingService.createProducerSession()) {
			RpcDataServerProxy rpcDataServerProxy = new RpcDataServerProxy(userLoginInfo, rpcSession);
			return rpcDataServerProxy.getDataSetMetadata(vcdID);
		}
	}

	/** The data service's time series for a data set (an RPC); separate so a test can stand in for the data service. */
	protected DataSetTimeSeries fetchDataSetTimeSeries(UserLoginInfo userLoginInfo, KeyValue simKey, User owner, int jobIndex, String[] variableNames) throws DataAccessException {
		return callGetDataSetTimeSeries(vcMessagingService, userLoginInfo, simKey, owner, jobIndex, variableNames);
	}

	/**
	 * @param vcellUser the signed-in user, or null for an anonymous caller
	 */
	public DataSetMetadata getDataSetMetadata(SimDataServerResource resource, User vcellUser) throws ObjectNotFoundException, DataAccessException, SQLException{
		String simId = resource.getAttribute(VCellApiApplication.SIMDATAID);  // resource.getRequestAttributes().get(VCellApiApplication.SIMDATAID);
		KeyValue simKey = new KeyValue(simId);
		requireResultsReadable(vcellUser, simKey);
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		UserLoginInfo userLoginInfo = new UserLoginInfo(vcellUser.getName());
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null){
			throw new ObjectNotFoundException("Simulation with key "+simKey+" not found");
		}
		//
		// Ask the database whether this simulation ever produced results, before asking the data
		// service for them. Most simulations that reach here never ran: /api/v0/simdata/<simKey> is
		// public and crawlers walk it for every simulation of every published BioModel. Measured over
		// 30 days on production, 907 distinct simulations were requested this way and 904 of them had
		// no data to return - 878 with no vc_simulationjob row at all, 26 with rows where hasData was
		// not set. Each one cost a JMS session, a temporary queue and an RPC to the data service, and
		// came back as a DataAccessException reported as a 500 (see issue #1967).
		//
		// This is "not found", not a server error, and it is answerable from a row the database
		// already has.
		//
		SimulationStatus simStatus = null;
		try {
			simStatus = getSimulationStatus(simKey, vcellUser);
		} catch (ObjectNotFoundException e) {
			throw new ObjectNotFoundException("Simulation with key "+simKey+" has no simulation status (never submitted)");
		}
		if (simStatus != null && !simStatus.getHasData()){
			throw new ObjectNotFoundException("Simulation with key "+simKey+" has no results");
		}
		User owner = simRep.getOwner();
		int jobIndex = 0;
		VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
		VCDataIdentifier vcdID = new VCSimulationDataIdentifier(vcSimID, jobIndex);
		return fetchDataSetMetadata(userLoginInfo, vcdID);
	}

	/**
	 * @param vcellUser the signed-in user, or null for an anonymous caller
	 */
	public DataSetTimeSeries getDataSetTimeSeries(SimDataValuesServerResource resource, User vcellUser) throws DataAccessException, ObjectNotFoundException, SQLException{
		String simId = resource.getAttribute(VCellApiApplication.SIMDATAID);  // resource.getRequestAttributes().get(VCellApiApplication.SIMDATAID);
		String jobIndexString = resource.getAttribute(VCellApiApplication.JOBINDEX);  // resource.getRequestAttributes().get(VCellApiApplication.SIMDATAID);
		KeyValue simKey = new KeyValue(simId);
		int jobIndex = Integer.parseInt(jobIndexString);   // a malformed request fails alike for every simulation
		requireResultsReadable(vcellUser, simKey);
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		UserLoginInfo userLoginInfo = new UserLoginInfo(vcellUser.getName());
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null){
			throw simulationNotFound(simKey);
		}
		String variableNames[] = null; // TODO: pass in variables names from the query parameters.
		User owner = simRep.getOwner();
		return fetchDataSetTimeSeries(userLoginInfo, simKey, owner, jobIndex, variableNames);
	}

	public static DataSetTimeSeries callGetDataSetTimeSeries(
			VCMessagingService vcMessagingService, UserLoginInfo userLoginInfo,
			KeyValue simKey, User owner, int jobIndex, String[] variableNames) throws DataAccessException {
		try (VCMessageSession rpcSession = vcMessagingService.createProducerSession()) {
			RpcDataServerProxy rpcDataServerProxy = new RpcDataServerProxy(userLoginInfo, rpcSession);
			VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
			VCDataIdentifier vcdID = new VCSimulationDataIdentifier(vcSimID, jobIndex);
			return rpcDataServerProxy.getDataSetTimeSeries(vcdID, variableNames);
		}
	}

	public BioModelRep[] query(BiomodelsServerResource resource, User vcellUser) throws SQLException, DataAccessException, ParseException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		String bioModelName = resource.getQueryValue(BiomodelsServerResource.PARAM_BM_NAME);
		Long bioModelID = resource.getLongQueryValue(BiomodelsServerResource.PARAM_BM_ID);
		String savedLow = resource.getQueryValue(BiomodelsServerResource.PARAM_SAVED_LOW);
		String savedHigh = resource.getQueryValue(BiomodelsServerResource.PARAM_SAVED_HIGH);
		Long startRowParam = resource.getLongQueryValue(BiomodelsServerResource.PARAM_START_ROW);
		Long maxRowsParam = resource.getLongQueryValue(BiomodelsServerResource.PARAM_MAX_ROWS);
		String categoryParam = resource.getQueryValue(BiomodelsServerResource.PARAM_CATEGORY); // it is ok if the category is null;
		String ownerParam = resource.getQueryValue(BiomodelsServerResource.PARAM_BM_OWNER); // it is ok if the ownerName is null;
		String orderByParam = resource.getQueryValue(BiomodelsServerResource.PARAM_ORDERBY); // it is ok if the orderBy is null;
		int startRow = 1; // default
		if (startRowParam!=null){
			startRow = startRowParam.intValue();
		}
		int maxRows = 10; // default
		if (maxRowsParam!=null){
			maxRows = maxRowsParam.intValue();
		}
		ArrayList<String> conditions = new ArrayList<String>();
		// caller-supplied values for the conditions' ? placeholders, in the order the conditions are added
		ArrayList<Object> conditionValues = new ArrayList<Object>();

		//java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("MM/dd/yyyy HH:mm:ss", java.util.Locale.US);
		SimpleDateFormat df = new SimpleDateFormat("yyyy/MM/dd",Locale.US);
		df.setLenient(false);

		if (savedLow != null && savedLow.length()>0){
			conditions.add("(" + BioModelTable.table.versionDate.getQualifiedColName() + " >= to_date(?, 'yyyy/mm/dd'))");
			conditionValues.add(df.format(parseWholeDate(df, savedLow)));
		}
		if (savedHigh != null && savedHigh.length()>0){
			conditions.add("(" + BioModelTable.table.versionDate.getQualifiedColName() + " <= to_date(?, 'yyyy/mm/dd'))");
			conditionValues.add(df.format(parseWholeDate(df, savedHigh)));
		}
		if (bioModelName != null && bioModelName.trim().length()>0){
			String pattern = bioModelName.trim();
			pattern = pattern.replace("  ", " ");
			pattern = pattern.replace("(", " ");
			pattern = pattern.replace(")", " ");
			pattern = pattern.replace("'", " ");
			pattern = pattern.replace("\"", " ");
			pattern = pattern.replace("*","%");
			pattern = "%"+pattern+"%";
			pattern = pattern.replace("%%","%");
			conditions.add("(" + "lower("+BioModelTable.table.name.getQualifiedColName()+")" + " like " + "lower(?)" + ")");
			conditionValues.add(pattern);
		}
		if (bioModelID != null){
			conditions.add("(" + BioModelTable.table.id.getQualifiedColName() + " = " + bioModelID + ")");
		}
		//
		// if ownerParam and categoryParam are both not specified, then return all models that we have permission for.
		//
		if (categoryParam==null && ownerParam!=null){
			if (ownerParam.equals(VCellApiApplication.PSEUDOOWNER_PUBLIC)){
				categoryParam = VCellApiApplication.CATEGORY_PUBLIC;
				ownerParam = null;
			}else if (ownerParam.equals(VCellApiApplication.PSEUDOOWNER_EDUCATION)){
				categoryParam = VCellApiApplication.CATEGORY_EDUCATION;
				ownerParam = null;
			}else if (ownerParam.equals(VCellApiApplication.PSEUDOOWNER_SHARED)){
				categoryParam = VCellApiApplication.CATEGORY_SHARED;
				ownerParam = null;
			}else if (ownerParam.equals(VCellApiApplication.PSEUDOOWNER_TUTORIAL)){
				categoryParam = VCellApiApplication.CATEGORY_TUTORIAL;
				ownerParam = null;
			}else{
				categoryParam = VCellApiApplication.CATEGORY_ALL;
			}
		}else if (categoryParam==null && ownerParam==null){
			categoryParam = VCellApiApplication.CATEGORY_ALL;
		}

		if (categoryParam.equals(VCellApiApplication.CATEGORY_MINE)){
			//
			// return all models owned by me (none if not authenticated).
			//
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
			conditionValues.add(vcellUser.getName());

		}else if (categoryParam.equals(VCellApiApplication.CATEGORY_PUBLIC)){
			//
			// public models that aren't "Tutorial" or "Education"
			//
			// we will display all public models (even if owned by this user)
			//
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " = " + GroupAccess.GROUPACCESS_ALL + ")");
			if (ownerParam!=null && ownerParam.trim().length()>0){
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
				conditionValues.add(ownerParam);
			}
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " != '" + VCellApiApplication.USERNAME_TUTORIAL + "')");
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " != '" + VCellApiApplication.USERNAME_EDUCATION + "')");
		}else if (categoryParam.equals(VCellApiApplication.CATEGORY_EDUCATION)){
			//
			// public models from "Education"
			//
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = '" + VCellApiApplication.USERNAME_EDUCATION + "')");
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " = " + GroupAccess.GROUPACCESS_ALL + ")");
		}else if (categoryParam.equals(VCellApiApplication.CATEGORY_TUTORIAL)){
			//
			// public models from "tutorial"
			//
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = '" + VCellApiApplication.USERNAME_TUTORIAL + "')");
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " = " + GroupAccess.GROUPACCESS_ALL + ")");
		}else if (categoryParam.equals(VCellApiApplication.CATEGORY_SHARED)){
			//
			// only authenticated users can have shared models
			//
			// we will display all shared models (even if owned by this user)
			//
			if (!vcellUser.compareEqual(VCellApiApplication.DUMMY_USER)){
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " != ?)");
				conditionValues.add(vcellUser.getName());
			}
			if (ownerParam!=null && ownerParam.trim().length()>0){
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
				conditionValues.add(ownerParam);
			}
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " != " + GroupAccess.GROUPACCESS_ALL + ")");
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " != " + GroupAccess.GROUPACCESS_NONE + ")");
		}else if (categoryParam.equals(VCellApiApplication.CATEGORY_ALL)){
			//
			// not a pseudo-owner (like shared, public, education, tutorial) return all from this user that we have permission for
			//
			if (ownerParam!=null && ownerParam.length()>0){
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
				conditionValues.add(ownerParam);
			}
		}

		StringBuffer conditionsBuffer = new StringBuffer();
		for (String condition : conditions) {
			if (conditionsBuffer.length() > 0) {
				conditionsBuffer.append(" AND ");
			}
			conditionsBuffer.append(condition);
		}
		OrderBy orderBy = OrderBy.date_desc; // default
		if (orderByParam!=null){
			if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_DATE_ASC)){
				orderBy = OrderBy.date_asc;
			}else if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_DATE_DESC)){
				orderBy = OrderBy.date_desc;
			}else if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_NAME_ASC)){
				orderBy = OrderBy.name_asc;
			}else if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_NAME_DESC)){
				orderBy = OrderBy.name_desc;
			}
		}
		BioModelRep[] bioModelReps = databaseServerImpl.getBioModelReps(vcellUser, conditionsBuffer.toString(), conditionValues.toArray(), orderBy, startRow, maxRows);
		for (BioModelRep bioModelRep : bioModelReps) {
			KeyValue[] simContextKeys = bioModelRep.getSimContextKeyList();
			for (KeyValue scKey : simContextKeys) {
				SimContextRep scRep = getSimContextRep(scKey);
				if (scRep != null){
					bioModelRep.addSimContextRep(scRep);
				}
			}
			KeyValue[] simulationKeys = bioModelRep.getSimKeyList();
			for (KeyValue simKey : simulationKeys) {
				SimulationRep simulationRep = getSimulationRep(simKey);
				if (simulationRep != null){
					bioModelRep.addSimulationRep(simulationRep);
				}
			}

		}
		return bioModelReps;
	}

	public String query(BiomodelVCMLServerResource resource, User vcellUser) throws SQLException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		String bioModelID = (String)resource.getRequestAttributes().get(VCellApiApplication.BIOMODELID);
		KeyValue bioModelKey = new KeyValue(bioModelID);
		BigString vcmlBigString = databaseServerImpl.getBioModelXML(vcellUser, bioModelKey);
		return vcmlBigString.toString();
	}

	public ByteArrayRepresentation query(BiomodelOMEXServerResource resource, User vcellUser, boolean bSkipUnsupported, StringBuffer suggestedProjectName) throws SQLException, DataAccessException, XmlParseException, IOException, SEDMLExporter.SEDMLExportException, OmexPythonUtils.OmexValidationException {
		if (vcellUser == null) {
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		String bioModelID = (String) resource.getRequestAttributes().get(VCellApiApplication.BIOMODELID);
		KeyValue bioModelKey = new KeyValue(bioModelID);
		BigString vcmlBigString = databaseServerImpl.getBioModelXML(vcellUser, bioModelKey);
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(vcmlBigString.toString()));
		BioModelInfo bioModelInfo = databaseServerImpl.getBioModelInfo(vcellUser, bioModelKey);

		boolean bRoundTripSBMLValidation = true;
		boolean bHasPython = true;
		ModelFormat modelFormat = ModelFormat.SBML;

		Optional<PublicationMetadata> publicationMetadata = Optional.empty();
		if (bioModelInfo.getPublicationInfos() != null && bioModelInfo.getPublicationInfos().length > 0) {
			publicationMetadata = Optional.of(PublicationMetadata.fromPublicationInfoAndWeb(bioModelInfo.getPublicationInfos()[0]));
		}

		Predicate<SimulationContext> simContextFilter = (SimulationContext sc) -> true;
		if (bSkipUnsupported) {
			Map<String, String> unsupportedApplications = SEDMLExporter.getUnsupportedApplicationMap(bioModel, modelFormat);
			simContextFilter = (SimulationContext sc) -> !unsupportedApplications.containsKey(sc.getName());
		}
		String filenamePrefix = "VCDB_"+bioModelKey;
		if (publicationMetadata.isPresent()){
			filenamePrefix = publicationMetadata.get().getSuggestedProjectName(bioModelKey);
		}
		File exportOmexFile = Files.createTempFile(filenamePrefix, ".omex").toFile();
		suggestedProjectName.append(filenamePrefix);
		try {
			boolean bCreateOmexArchive = true;
			SEDMLExporter.writeBioModel(bioModel, publicationMetadata, exportOmexFile, modelFormat, simContextFilter,
					bHasPython, bRoundTripSBMLValidation, bCreateOmexArchive);
			byte[] omexFileBytes = Files.readAllBytes(exportOmexFile.toPath());
			return new ByteArrayRepresentation(omexFileBytes, BiomodelOMEXResource.OMEX_MEDIATYPE);
		} finally {
			try {
				exportOmexFile.delete();
			} catch (Exception e) {
				//ignore
			}
		}
	}

	public String query(BiomodelDiagramServerResource resource, User vcellUser) throws SQLException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		String bioModelID = (String)resource.getRequestAttributes().get(VCellApiApplication.BIOMODELID);
		KeyValue bioModelKey = new KeyValue(bioModelID);
		BigString vcmlBigString = databaseServerImpl.getBioModelXML(vcellUser, bioModelKey);
		return vcmlBigString.toString();
	}

	public BioModelRep query(BiomodelServerResource resource, User vcellUser) throws SQLException, ObjectNotFoundException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		String bioModelID = (String)resource.getRequestAttributes().get(VCellApiApplication.BIOMODELID);
		return getBioModelRep(new KeyValue(bioModelID), vcellUser);
	}

//	public PublicationRep query(PublicationServerResource resource, User vcellUser) throws NumberFormatException, ObjectNotFoundException, SQLException, DataAccessException {
//		if (vcellUser==null){
//			vcellUser = VCellApiApplication.DUMMY_USER;
//		}
//		String pubID = (String)resource.getRequestAttributes().get(VCellApiApplication.PUBLICATIONID);
//		return getPublicationRep(new KeyValue(pubID), vcellUser);
//	}


	/**
	 * A date in {@code df}'s format, strictly: the whole text must be a valid date (no trailing text, no rollover).
	 */
	static java.util.Date parseWholeDate(SimpleDateFormat df, String text) throws ParseException {
		java.text.ParsePosition position = new java.text.ParsePosition(0);
		java.util.Date date = df.parse(text, position);
		if (date == null || position.getIndex() != text.length()){
			throw new ParseException("invalid date '" + text + "', expecting " + df.toPattern(), position.getErrorIndex() >= 0 ? position.getErrorIndex() : position.getIndex());
		}
		return date;
	}

	public BioModelRep getBioModelRep(KeyValue bmKey, User vcellUser) throws SQLException, ObjectNotFoundException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		ArrayList<String> conditions = new ArrayList<String>();
		if (bmKey != null){
			conditions.add("(" + BioModelTable.table.id.getQualifiedColName() + " = " + bmKey.toString() + ")");
		}else{
			throw new RuntimeException("bioModelID not specified");
		}

		StringBuffer conditionsBuffer = new StringBuffer();
		for (String condition : conditions) {
			if (conditionsBuffer.length() > 0) {
				conditionsBuffer.append(" AND ");
			}
			conditionsBuffer.append(condition);
		}
		int startRow = 1;
		int maxRows = 1;
		BioModelRep[] bioModelReps = databaseServerImpl.getBioModelReps(vcellUser, conditionsBuffer.toString(), null, startRow, maxRows);
		for (BioModelRep bioModelRep : bioModelReps) {
			KeyValue[] simContextKeys = bioModelRep.getSimContextKeyList();
			for (KeyValue scKey : simContextKeys) {
				SimContextRep scRep = getSimContextRep(scKey);
				if (scRep != null){
					bioModelRep.addSimContextRep(scRep);
				}
			}
			KeyValue[] simulationKeys = bioModelRep.getSimKeyList();
			for (KeyValue simKey : simulationKeys) {
				SimulationRep simulationRep = getSimulationRep(simKey);
				if (simulationRep != null){
					bioModelRep.addSimulationRep(simulationRep);
				}
			}

		}
		if (bioModelReps==null || bioModelReps.length!=1){
			throw new ObjectNotFoundException("failed to get biomodel");
		}
		return bioModelReps[0];
	}

	public void publishDirectly(KeyValue publicationKey, KeyValue[] publishTheseBiomodels,KeyValue[] publishTheseMathmodels, User user) throws SQLException, DataAccessException {
		databaseServerImpl.publishDirectly(publicationKey, publishTheseBiomodels, publishTheseMathmodels, user);
	}

	public KeyValue savePublicationRep(PublicationRep publicationRep,User vcellUser) throws SQLException, DataAccessException{
		return databaseServerImpl.savePublicationRep(publicationRep,vcellUser);
	}

	public PublicationRep getPublicationRep(KeyValue pubKey, User vcellUser) throws SQLException, ObjectNotFoundException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		ArrayList<String> conditions = new ArrayList<String>();
		if (pubKey != null){
			conditions.add("(" + PublicationTable.table.id.getQualifiedColName() + " = " + pubKey.toString() + ")");
		}else{
			throw new RuntimeException("bioModelID not specified");
		}

		StringBuffer conditionsBuffer = new StringBuffer();
		for (String condition : conditions) {
			if (conditionsBuffer.length() > 0) {
				conditionsBuffer.append(" AND ");
			}
			conditionsBuffer.append(condition);
		}
		PublicationRep[] publicationReps = databaseServerImpl.getPublicationReps(vcellUser, conditionsBuffer.toString(), null);
		if (publicationReps==null || publicationReps.length!=1){
			throw new ObjectNotFoundException("failed to get publication");
		}
		return publicationReps[0];
	}

	public SimulationRepresentation query(BiomodelSimulationServerResource resource, User vcellUser) throws SQLException, DataAccessException, ExpressionException, XmlParseException, MappingException, MathException, MatrixException, ModelException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		ArrayList<String> conditions = new ArrayList<String>();
		String bioModelID = (String)resource.getRequestAttributes().get(VCellApiApplication.BIOMODELID);
		if (bioModelID != null){
			conditions.add("(" + BioModelTable.table.id.getQualifiedColName() + " = " + new KeyValue(bioModelID) + ")");
		}else{
			throw new RuntimeException(VCellApiApplication.BIOMODELID+" not specified");
		}

		StringBuffer conditionsBuffer = new StringBuffer();
		for (String condition : conditions) {
			if (conditionsBuffer.length() > 0) {
				conditionsBuffer.append(" AND ");
			}
			conditionsBuffer.append(condition);
		}
		int startRow = 1;
		int maxRows = 1;
		BioModelRep[] bioModelReps = databaseServerImpl.getBioModelReps(vcellUser, conditionsBuffer.toString(), null, startRow, maxRows);
		for (BioModelRep bioModelRep : bioModelReps) {
			KeyValue[] simContextKeys = bioModelRep.getSimContextKeyList();
			for (KeyValue scKey : simContextKeys) {
				SimContextRep scRep = getSimContextRep(scKey);
				if (scRep != null){
					bioModelRep.addSimContextRep(scRep);
				}
			}
			KeyValue[] simulationKeys = bioModelRep.getSimKeyList();
			for (KeyValue simKey : simulationKeys) {
				SimulationRep simulationRep = getSimulationRep(simKey);
				if (simulationRep != null){
					bioModelRep.addSimulationRep(simulationRep);
				}
			}

		}
		if (bioModelReps==null || bioModelReps.length!=1){
			//
			// try to determine if the current credentials are insufficient, try to fetch BioModel again with administrator privilege.
			//
			User adminUser = new User(PropertyLoader.ADMINISTRATOR_USERID,new KeyValue(PropertyLoader.ADMINISTRATOR_ID));
			BioModelRep[] allBioModelReps = databaseServerImpl.getBioModelReps(adminUser, conditionsBuffer.toString(), null, startRow, 1);
			if (allBioModelReps!=null && allBioModelReps.length>=0){
				throw new PermissionException("insufficient privilege to retrive BioModel "+bioModelID);
			}else{
				throw new RuntimeException("failed to get biomodel");
			}
		}

		String simulationId = (String)resource.getRequestAttributes().get(VCellApiApplication.SIMULATIONID);
		if (simulationId == null){
			throw new RuntimeException(VCellApiApplication.SIMULATIONID+" not specified");
		}
		SimulationRep simRep = getSimulationRep(new KeyValue(simulationId));
		BigString bioModelXML = databaseServerImpl.getBioModelXML(vcellUser, bioModelReps[0].getBmKey());
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(bioModelXML.toString()));
		return new SimulationRepresentation(simRep, bioModel);
	}

	public SimContextRep getSimContextRep(KeyValue key) throws DataAccessException, SQLException{
		SimContextRep simContextRep = scMap.get(key);
		if (simContextRep!=null){
			return simContextRep;
		}else{
			lg.info("getting simulation context rep for scKey = "+key);
			simContextRep = databaseServerImpl.getSimContextRep(key);
			if (simContextRep!=null){
				lg.info("found simulation context key = " + key + " number of cached simContexts is " + simMap.size());
				scMap.put(key, simContextRep);
			}else{
				lg.info("couldn't find simulation key = " + key);
			}
			return simContextRep;
		}
	}


	public SimulationRep getSimulationRep(KeyValue key) throws DataAccessException, SQLException{
		SimulationRep simulationRep = simMap.get(key);
		if (simulationRep!=null){
			return simulationRep;
		}else{
			lg.info("getting simulation rep for simKey = "+key);
			simulationRep = databaseServerImpl.getSimulationRep(key);
			if (simulationRep!=null){
				lg.info("found simulation key = " + key + " number of cached simulations is " + simMap.size());
				simMap.put(key, simulationRep);
			}else{
				lg.info("couldn't find simulation key = " + key);
			}
			return simulationRep;
		}
	}

    public SimpleJobStatus[] query(SimulationTasksServerResource resource, User vcellUser) throws SQLException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		String userID = vcellUser.getName();
		SimpleJobStatusQuerySpec simQuerySpec = new SimpleJobStatusQuerySpec();
		simQuerySpec.userid = userID;
		simQuerySpec.simId = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_SIM_ID);
		simQuerySpec.jobId = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_JOB_ID);
		simQuerySpec.taskId = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_TASK_ID);
		simQuerySpec.computeHost = resource.getQueryValue(SimulationTasksServerResource.PARAM_COMPUTE_HOST);
		simQuerySpec.serverId = resource.getQueryValue(SimulationTasksServerResource.PARAM_SERVER_ID);
		String hasData = resource.getQueryValue(SimulationTasksServerResource.PARAM_HAS_DATA);
		if (hasData!=null && hasData.equals("yes")){
			simQuerySpec.hasData = true;
		}else if (hasData!=null && hasData.equals("no")){
			simQuerySpec.hasData = false;
		}else{
			simQuerySpec.hasData = null;
		}
		simQuerySpec.waiting = resource.getBooleanQueryValue(SimulationTasksServerResource.PARAM_STATUS_WAITING,false);
		simQuerySpec.queued = resource.getBooleanQueryValue(SimulationTasksServerResource.PARAM_STATUS_QUEUED,false);
		simQuerySpec.dispatched = resource.getBooleanQueryValue(SimulationTasksServerResource.PARAM_STATUS_DISPATCHED,false);
		simQuerySpec.running = resource.getBooleanQueryValue(SimulationTasksServerResource.PARAM_STATUS_RUNNING,false);
		simQuerySpec.completed = resource.getBooleanQueryValue(SimulationTasksServerResource.PARAM_STATUS_COMPLETED,false);
		simQuerySpec.failed = resource.getBooleanQueryValue(SimulationTasksServerResource.PARAM_STATUS_FAILED,false);
		simQuerySpec.stopped = resource.getBooleanQueryValue(SimulationTasksServerResource.PARAM_STATUS_STOPPED,false);
		simQuerySpec.submitLowMS = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_SUBMIT_LOW);
		simQuerySpec.submitHighMS = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_SUBMIT_HIGH);
		simQuerySpec.startLowMS = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_START_LOW);
		simQuerySpec.startHighMS = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_START_HIGH);
		simQuerySpec.endLowMS = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_END_LOW);
		simQuerySpec.endHighMS = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_END_HIGH);
		Long startRowParam = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_START_ROW);
		simQuerySpec.startRow = 1; // default
		if (startRowParam!=null){
			simQuerySpec.startRow = startRowParam.intValue();
		}
		Long maxRowsParam = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_MAX_ROWS);
		simQuerySpec.maxRows = 10; // default
		if (maxRowsParam!=null){
			simQuerySpec.maxRows = maxRowsParam.intValue();
		}
		VCMessageSession rpcSession = vcMessagingService.createProducerSession();
		try {
			UserLoginInfo userLoginInfo = new UserLoginInfo(vcellUser.getName());
			try {
				userLoginInfo.setUser(vcellUser);
			} catch (Exception e) {
				lg.error(e.getMessage(), e);
				throw new DataAccessException(e.getMessage());
			}
			RpcSimServerProxy rpcSimServerProxy = new RpcSimServerProxy(userLoginInfo, rpcSession);
			SimpleJobStatus[] simpleJobStatusArray = rpcSimServerProxy.getSimpleJobStatus(vcellUser, simQuerySpec);
			return simpleJobStatusArray;
		}finally{
			rpcSession.close();
		}
    }

    public SimulationStatusRepresentation[] query(SimulationStatusServerResource resource, User vcellUser) throws SQLException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		String userID = vcellUser.getName();
		SimpleJobStatusQuerySpec simQuerySpec = new SimpleJobStatusQuerySpec();
		simQuerySpec.userid = userID;
		simQuerySpec.simId = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_SIM_ID);
		String hasData = resource.getQueryValue(SimulationStatusServerResource.PARAM_HAS_DATA);
		if (hasData!=null && hasData.equals("yes")){
			simQuerySpec.hasData = true;
		}else if (hasData!=null && hasData.equals("no")){
			simQuerySpec.hasData = false;
		}else{
			simQuerySpec.hasData = null;
		}
		simQuerySpec.waiting = resource.getBooleanQueryValue(SimulationStatusServerResource.PARAM_STATUS_ACTIVE,false);
		simQuerySpec.queued = resource.getBooleanQueryValue(SimulationStatusServerResource.PARAM_STATUS_ACTIVE,false);
		simQuerySpec.dispatched = resource.getBooleanQueryValue(SimulationStatusServerResource.PARAM_STATUS_ACTIVE,false);
		simQuerySpec.running = resource.getBooleanQueryValue(SimulationStatusServerResource.PARAM_STATUS_ACTIVE,false);
		simQuerySpec.completed = resource.getBooleanQueryValue(SimulationStatusServerResource.PARAM_STATUS_COMPLETED,false);
		simQuerySpec.failed = resource.getBooleanQueryValue(SimulationStatusServerResource.PARAM_STATUS_FAILED,false);
		simQuerySpec.stopped = resource.getBooleanQueryValue(SimulationStatusServerResource.PARAM_STATUS_STOPPED,false);
		simQuerySpec.submitLowMS = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_SUBMIT_LOW);
		simQuerySpec.submitHighMS = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_SUBMIT_HIGH);
		simQuerySpec.startLowMS = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_START_LOW);
		simQuerySpec.startHighMS = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_START_HIGH);
		simQuerySpec.endLowMS = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_END_LOW);
		simQuerySpec.endHighMS = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_END_HIGH);
		Long startRowParam = resource.getLongQueryValue(SimulationStatusServerResource.PARAM_START_ROW);
		simQuerySpec.startRow = 1; // default
		if (startRowParam!=null){
			simQuerySpec.startRow = startRowParam.intValue();
		}
		Long maxRowsParam = resource.getLongQueryValue(SimulationTasksServerResource.PARAM_MAX_ROWS);
		simQuerySpec.maxRows = 10; // default
		if (maxRowsParam!=null){
			simQuerySpec.maxRows = maxRowsParam.intValue();
		}

		SimulationStatus[] simStatuses = null;
		HashMap<KeyValue,SimulationDocumentLink> simDocLinks = new HashMap<KeyValue,SimulationDocumentLink>();

		//
		// ask server for simJobStatuses with above query spec.
		// find set of simulation IDs from the result set of simJobStatus
		// ask server for simulationStatuses from list of sim IDs.
		//
		VCMessageSession rpcSession = vcMessagingService.createProducerSession();
		try {
			UserLoginInfo userLoginInfo = new UserLoginInfo(vcellUser.getName());
			try {
				userLoginInfo.setUser(vcellUser);
			} catch (Exception e) {
				lg.error(e.getMessage(), e);
				throw new DataAccessException(e.getMessage());
			}
			RpcSimServerProxy rpcSimServerProxy = new RpcSimServerProxy(userLoginInfo, rpcSession);
			SimpleJobStatus[] simpleJobStatusArray = rpcSimServerProxy.getSimpleJobStatus(vcellUser, simQuerySpec);
			// gather unique simIDs and go back and ask server for SimulationStatuses
			for (SimpleJobStatus simpleJobStatus : simpleJobStatusArray){
				KeyValue simulationKey = simpleJobStatus.jobStatus.getVCSimulationIdentifier().getSimulationKey();
				SimulationDocumentLink simulationDocumentLink = simpleJobStatus.simulationDocumentLink;
				simDocLinks.put(simulationKey,simulationDocumentLink);
			}
			KeyValue[] simKeys = simDocLinks.keySet().toArray(new KeyValue[0]);
			if (simKeys.length>0){
				simStatuses = rpcSimServerProxy.getSimulationStatus(vcellUser, simKeys);
			}
		}finally{
			rpcSession.close();
		}

		ArrayList<SimulationStatusRepresentation> simStatusReps = new ArrayList<SimulationStatusRepresentation>();
		for (int i=0; simStatuses!=null && i<simStatuses.length; i++){
			KeyValue simulationKey = simStatuses[i].getVCSimulationIdentifier().getSimulationKey();
			SimulationRep simRep = getSimulationRep(simulationKey);
			try {
				SimulationRepresentation simRepresentation = new SimulationRepresentation(simRep, simDocLinks.get(simulationKey));
				simStatusReps.add(new SimulationStatusRepresentation(simRepresentation,simStatuses[i]));
			}catch (ExpressionException e){
				lg.error(e);
			}
		}
		return simStatusReps.toArray(new SimulationStatusRepresentation[0]);
    }

	public UserInfo addUser(UserInfo newUserInfo) throws SQLException, ObjectNotFoundException, DataAccessException, UseridIDExistsException {
		return localAdminDbServer.insertUserInfo(newUserInfo);
	}

	public PublicationRep[] query(PublicationsServerResource resource, User vcellUser) throws SQLException, DataAccessException {
		if (vcellUser==null){
			vcellUser = VCellApiApplication.DUMMY_USER;
		}
		Long pubID = resource.getLongQueryValue(PublicationsServerResource.PARAM_PUB_ID);
		String orderByParam = resource.getQueryValue(PublicationsServerResource.PARAM_ORDERBY); // it is ok if the orderBy is null;
		ArrayList<String> conditions = new ArrayList<String>();

		java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("MM/dd/yyyy HH:mm:ss", java.util.Locale.US);

		if (pubID != null){
			conditions.add("(" + PublicationTable.table.id.getQualifiedColName() + " = " + pubID + ")");
		}


		StringBuffer conditionsBuffer = new StringBuffer();
		for (String condition : conditions) {
			if (conditionsBuffer.length() > 0) {
				conditionsBuffer.append(" AND ");
			}
			conditionsBuffer.append(condition);
		}
		OrderBy orderBy = OrderBy.year_desc; // default
		if (orderByParam!=null){
			if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_YEAR_ASC)){
				orderBy = OrderBy.year_asc;
			}else if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_YEAR_DESC)){
				orderBy = OrderBy.year_desc;
			}else if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_NAME_ASC)){
				orderBy = OrderBy.name_asc;
			}else if (orderByParam.equals(BiomodelsServerResource.PARAM_ORDERBY_NAME_DESC)){
				orderBy = OrderBy.name_desc;
			}
		}
		PublicationRep[] publicationReps = databaseServerImpl.getPublicationReps(vcellUser, conditionsBuffer.toString(), orderBy);
		return publicationReps;
	}

	public void sendLostPassword(String userid) throws DataAccessException {
		localAdminDbServer.sendLostPassword(userid);
	}

}
