package org.vcell.restq.v0;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.MappingException;
import cbit.vcell.math.MathException;
import cbit.vcell.matrix.MatrixException;
import cbit.vcell.message.server.dispatcher.SimulationDatabaseDirect;
import cbit.vcell.model.ModelException;
import cbit.vcell.modeldb.BioModelRep;
import cbit.vcell.modeldb.BioModelTable;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.DatabaseServerImpl.OrderBy;
import cbit.vcell.modeldb.PublicationRep;
import cbit.vcell.modeldb.PublicationTable;
import cbit.vcell.modeldb.SimContextRep;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.modeldb.UserTable;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimpleJobStatusQuerySpec;
import cbit.vcell.server.SimulationDocumentLink;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.simdata.DataSetMetadata;
import cbit.vcell.simdata.DataSetTimeSeries;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.Main;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.v0.rep.SimulationRepresentation;
import org.vcell.restq.v0.rep.SimulationStatusRepresentation;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.util.document.VCInfoContainer;

import java.io.FileNotFoundException;
import java.sql.SQLException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;

/**
 * The reads behind the ported {@code /api/v0} routes (#2658): vcell-api's {@code RestDatabaseService}, its read methods
 * ported unchanged except that each takes the route's parameters ({@link V0Query}, path ids) instead of the Restlet
 * resource it used to read them from. Writes (simulation save, publication edits, new users, lost passwords) are not
 * ported: their routes answer {@code 410}.
 *
 * <p>A {@code null} caller is anonymous; as in vcell-api it reads as {@link Main#DUMMY_USER}, which sees public
 * documents only.
 */
@ApplicationScoped
public class V0DatabaseService {

	private static final Logger lg = LogManager.getLogger(V0DatabaseService.class);

	/** vcell-api's {@code VCellApiApplication} constants for the BioModel list's categories and pseudo-owners. */
	static final String USERNAME_EDUCATION = "Education";
	static final String USERNAME_TUTORIAL = "tutorial";
	static final String PSEUDOOWNER_PUBLIC = "all_public";
	static final String PSEUDOOWNER_SHARED = "shared";
	static final String PSEUDOOWNER_EDUCATION = "Education";
	static final String PSEUDOOWNER_TUTORIAL = "tutorial";
	static final String CATEGORY_PUBLIC = "public";
	static final String CATEGORY_SHARED = "shared";
	static final String CATEGORY_EDUCATION = "education";
	static final String CATEGORY_TUTORIAL = "tutorial";
	static final String CATEGORY_MINE = "mine";
	static final String CATEGORY_ALL = "all";

	/** The BioModel and publication lists' query parameters ({@code BiomodelsServerResource}, {@code PublicationsServerResource}). */
	public static final String PARAM_BM_NAME = "bmName";
	public static final String PARAM_BM_ID = "bmId";
	public static final String PARAM_SAVED_HIGH = "savedHigh";
	public static final String PARAM_SAVED_LOW = "savedLow";
	public static final String PARAM_START_ROW = "startRow";
	public static final String PARAM_MAX_ROWS = "maxRows";
	public static final String PARAM_BM_OWNER = "owner";
	public static final String PARAM_ORDERBY = "orderBy";
	public static final String PARAM_ORDERBY_DATE_ASC = "date_asc";
	public static final String PARAM_ORDERBY_DATE_DESC = "date_desc";
	public static final String PARAM_ORDERBY_YEAR_ASC = "year_asc";
	public static final String PARAM_ORDERBY_YEAR_DESC = "year_desc";
	public static final String PARAM_ORDERBY_NAME_ASC = "name_asc";
	public static final String PARAM_ORDERBY_NAME_DESC = "name_desc";
	public static final String PARAM_CATEGORY = "category";
	public static final String PARAM_PUB_ID = "pubId";

	/** The job lists' query parameters ({@code SimulationTasksServerResource}, {@code SimulationStatusServerResource}). */
	public static final String PARAM_SIM_ID = "simId";
	public static final String PARAM_JOB_ID = "jobId";
	public static final String PARAM_TASK_ID = "taskId";
	public static final String PARAM_COMPUTE_HOST = "computeHost";
	public static final String PARAM_SERVER_ID = "serverId";
	public static final String PARAM_STATUS_WAITING = "waiting";
	public static final String PARAM_STATUS_QUEUED = "queued";
	public static final String PARAM_STATUS_DISPATCHED = "dispatched";
	public static final String PARAM_STATUS_RUNNING = "running";
	public static final String PARAM_STATUS_ACTIVE = "active";
	public static final String PARAM_STATUS_COMPLETED = "completed";
	public static final String PARAM_STATUS_FAILED = "failed";
	public static final String PARAM_STATUS_STOPPED = "stopped";
	public static final String PARAM_END_HIGH = "endHigh";
	public static final String PARAM_END_LOW = "endLow";
	public static final String PARAM_START_HIGH = "startHigh";
	public static final String PARAM_START_LOW = "startLow";
	public static final String PARAM_SUBMIT_HIGH = "submitHigh";
	public static final String PARAM_SUBMIT_LOW = "submitLow";
	public static final String PARAM_HAS_DATA = "hasData";

	private final DatabaseServerImpl databaseServerImpl;
	private final SimulationDatabaseDirect simulationDatabaseDirect;
	/** Rows the lists attach to every BioModel, bounded (see {@link V0Lru}); about a kilobyte each. */
	static final int CACHE_ENTRIES = 5_000;
	private final V0Lru<KeyValue, SimContextRep> scMap = new V0Lru<>(CACHE_ENTRIES);
	private final V0Lru<KeyValue, SimulationRep> simMap = new V0Lru<>(CACHE_ENTRIES);
	private volatile V0SimResultsReader simResultsReader;

	@Inject
	public V0DatabaseService(AgroalConnectionFactory connectionFactory) throws DataAccessException {
		this.databaseServerImpl = new DatabaseServerImpl(connectionFactory, connectionFactory.getKeyFactory());
		this.simulationDatabaseDirect = new SimulationDatabaseDirect(databaseServerImpl.getAdminDBTopLevel(), databaseServerImpl, false);
	}

	/** The default page of the lists, as in vcell-api. */
	static final int DEFAULT_MAX_ROWS = 10;
	/** The most rows a list answers: what vcell-ai asks for. vcell-api had no limit. */
	static final int MAX_ROWS = 1000;

	/** {@code maxRows}: absent, zero or negative is the default (not unlimited); more than {@link #MAX_ROWS} is that. */
	static int maxRows(Long maxRowsParam) {
		if (maxRowsParam == null || maxRowsParam <= 0) {
			return DEFAULT_MAX_ROWS;
		}
		return (int) Math.min(maxRowsParam, MAX_ROWS);
	}

	private static User orDummy(User caller) {
		return caller == null ? Main.DUMMY_USER : caller;
	}

	/** Made on first use: a pod with no results read never needs the simulation data directories. */
	private V0SimResultsReader simResultsReader() throws DataAccessException {
		V0SimResultsReader reader = simResultsReader;
		if (reader == null) {
			synchronized (this) {
				reader = simResultsReader;
				if (reader == null) {
					try {
						reader = V0SimResultsReader.fromProperties();
					} catch (FileNotFoundException e) {
						throw new DataAccessException("simulation data directories not found: " + e.getMessage(), e);
					}
					simResultsReader = reader;
				}
			}
		}
		return reader;
	}

	public VCInfoContainer getVCInfoContainer(User vcellUser) throws DataAccessException {
		return databaseServerImpl.getVCInfoContainer(vcellUser);
	}

	/** The stored VCML; anonymous reads as {@link Main#DUMMY_USER}, as each of vcell-api's download queries did. */
	public BigString getBioModelXML(KeyValue bmKey, User caller) throws DataAccessException {
		return databaseServerImpl.getBioModelXML(orDummy(caller), bmKey);
	}

	SimulationStatus[] getSimulationStatus(KeyValue[] simulationKeys) throws DataAccessException {
		return simulationDatabaseDirect.getSimulationStatus(simulationKeys);
	}

	SimulationStatus getSimulationStatus(KeyValue simulationKey) throws DataAccessException {
		return simulationDatabaseDirect.getSimulationStatus(simulationKey);
	}

	/**
	 * May {@code caller} read the results of simulation {@code simKey}? {@link org.vcell.access.AccessPolicy#canReadResults},
	 * as vcell-api and {@code /api/v2} decide it.
	 */
	protected boolean canReadResults(User caller, KeyValue simKey) throws DataAccessException {
		return databaseServerImpl.canReadResults(caller, simKey);
	}

	private void requireResultsReadable(User caller, KeyValue simKey) throws ObjectNotFoundException, DataAccessException {
		if (!canReadResults(caller, simKey)) {
			// debug only: crawlers request many simulations that do not exist, and those are answered here too
			if (lg.isDebugEnabled()) lg.debug("v0 simdata not readable or missing: caller=" + (caller == null ? null : caller.getName()) + ", simKey=" + simKey);
			throw simulationNotFound(simKey);
		}
	}

	private static ObjectNotFoundException simulationNotFound(KeyValue simKey) {
		return new ObjectNotFoundException("Simulation with key " + simKey + " not found");
	}

	/** {@code GET /api/v0/simdata/{simId}}. */
	public DataSetMetadata getDataSetMetadata(String simId, User vcellUser) throws ObjectNotFoundException, DataAccessException, SQLException {
		KeyValue simKey = new KeyValue(simId);
		requireResultsReadable(vcellUser, simKey);
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null) {
			throw new ObjectNotFoundException("Simulation with key " + simKey + " not found");
		}
		//
		// Ask the database whether this simulation ever produced results before reading them. Most simulations that
		// reach here never ran: /api/v0/simdata/<simKey> is public and crawlers walk it for every simulation of every
		// published BioModel (#1967). This is "not found", not a server error.
		//
		SimulationStatus simStatus;
		try {
			simStatus = getSimulationStatus(simKey);
		} catch (ObjectNotFoundException e) {
			throw new ObjectNotFoundException("Simulation with key " + simKey + " has no simulation status (never submitted)");
		}
		if (simStatus != null && !simStatus.getHasData()) {
			throw new ObjectNotFoundException("Simulation with key " + simKey + " has no results");
		}
		User owner = simRep.getOwner();
		VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
		VCDataIdentifier vcdID = new VCSimulationDataIdentifier(vcSimID, 0);
		return fetchDataSetMetadata(vcdID);
	}

	/** {@code GET /api/v0/simdata/{simId}/jobindex/{jobIndex}}. */
	public DataSetTimeSeries getDataSetTimeSeries(String simId, String jobIndexString, User vcellUser) throws DataAccessException, ObjectNotFoundException, SQLException {
		KeyValue simKey = new KeyValue(simId);
		int jobIndex = Integer.parseInt(jobIndexString);   // a malformed request fails alike for every simulation
		requireResultsReadable(vcellUser, simKey);
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null) {
			throw simulationNotFound(simKey);
		}
		String[] variableNames = null; // as vcell-api: every variable
		return fetchDataSetTimeSeries(simKey, simRep.getOwner(), jobIndex, variableNames);
	}

	/** The metadata of a data set, read in-process; separate so a test can stand in for storage. */
	protected DataSetMetadata fetchDataSetMetadata(VCDataIdentifier vcdID) throws DataAccessException {
		return simResultsReader().getDataSetMetadata(vcdID);
	}

	/** The time series of a data set, read in-process; separate so a test can stand in for storage. */
	protected DataSetTimeSeries fetchDataSetTimeSeries(KeyValue simKey, User owner, int jobIndex, String[] variableNames) throws DataAccessException {
		VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, owner);
		VCDataIdentifier vcdID = new VCSimulationDataIdentifier(vcSimID, jobIndex);
		return simResultsReader().getDataSetTimeSeries(vcdID, variableNames);
	}

	/** {@code GET /api/v0/biomodel}: the BioModel list. */
	public BioModelRep[] queryBioModels(V0Query query, User caller) throws SQLException, DataAccessException, ParseException {
		User vcellUser = orDummy(caller);
		String bioModelName = query.value(PARAM_BM_NAME);
		Long bioModelID = query.longValue(PARAM_BM_ID);
		String savedLow = query.value(PARAM_SAVED_LOW);
		String savedHigh = query.value(PARAM_SAVED_HIGH);
		Long startRowParam = query.longValue(PARAM_START_ROW);
		Long maxRowsParam = query.longValue(PARAM_MAX_ROWS);
		String categoryParam = query.value(PARAM_CATEGORY); // it is ok if the category is null;
		String ownerParam = query.value(PARAM_BM_OWNER); // it is ok if the ownerName is null;
		String orderByParam = query.value(PARAM_ORDERBY); // it is ok if the orderBy is null;
		int startRow = 1; // default
		if (startRowParam != null) {
			startRow = startRowParam.intValue();
		}
		int maxRows = maxRows(maxRowsParam);
		ArrayList<String> conditions = new ArrayList<>();
		// caller-supplied values for the conditions' ? placeholders, in the order the conditions are added
		ArrayList<Object> conditionValues = new ArrayList<>();

		SimpleDateFormat df = new SimpleDateFormat("yyyy/MM/dd", Locale.US);
		df.setLenient(false);

		if (savedLow != null && savedLow.length() > 0) {
			conditions.add("(" + BioModelTable.table.versionDate.getQualifiedColName() + " >= to_date(?, 'yyyy/mm/dd'))");
			conditionValues.add(df.format(parseWholeDate(df, savedLow)));
		}
		if (savedHigh != null && savedHigh.length() > 0) {
			conditions.add("(" + BioModelTable.table.versionDate.getQualifiedColName() + " <= to_date(?, 'yyyy/mm/dd'))");
			conditionValues.add(df.format(parseWholeDate(df, savedHigh)));
		}
		if (bioModelName != null && bioModelName.trim().length() > 0) {
			String pattern = bioModelName.trim();
			pattern = pattern.replace("  ", " ");
			pattern = pattern.replace("(", " ");
			pattern = pattern.replace(")", " ");
			pattern = pattern.replace("'", " ");
			pattern = pattern.replace("\"", " ");
			pattern = pattern.replace("*", "%");
			pattern = "%" + pattern + "%";
			pattern = pattern.replace("%%", "%");
			conditions.add("(" + "lower(" + BioModelTable.table.name.getQualifiedColName() + ")" + " like " + "lower(?)" + ")");
			conditionValues.add(pattern);
		}
		if (bioModelID != null) {
			conditions.add("(" + BioModelTable.table.id.getQualifiedColName() + " = " + bioModelID + ")");
		}
		//
		// if ownerParam and categoryParam are both not specified, then return all models that we have permission for.
		//
		if (categoryParam == null && ownerParam != null) {
			if (ownerParam.equals(PSEUDOOWNER_PUBLIC)) {
				categoryParam = CATEGORY_PUBLIC;
				ownerParam = null;
			} else if (ownerParam.equals(PSEUDOOWNER_EDUCATION)) {
				categoryParam = CATEGORY_EDUCATION;
				ownerParam = null;
			} else if (ownerParam.equals(PSEUDOOWNER_SHARED)) {
				categoryParam = CATEGORY_SHARED;
				ownerParam = null;
			} else if (ownerParam.equals(PSEUDOOWNER_TUTORIAL)) {
				categoryParam = CATEGORY_TUTORIAL;
				ownerParam = null;
			} else {
				categoryParam = CATEGORY_ALL;
			}
		} else if (categoryParam == null) {
			categoryParam = CATEGORY_ALL;
		}

		if (categoryParam.equals(CATEGORY_MINE)) {
			// return all models owned by me (none if not authenticated).
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
			conditionValues.add(vcellUser.getName());
		} else if (categoryParam.equals(CATEGORY_PUBLIC)) {
			// public models that aren't "Tutorial" or "Education", even if owned by this user
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " = " + GroupAccess.GROUPACCESS_ALL + ")");
			if (ownerParam != null && ownerParam.trim().length() > 0) {
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
				conditionValues.add(ownerParam);
			}
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " != '" + USERNAME_TUTORIAL + "')");
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " != '" + USERNAME_EDUCATION + "')");
		} else if (categoryParam.equals(CATEGORY_EDUCATION)) {
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = '" + USERNAME_EDUCATION + "')");
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " = " + GroupAccess.GROUPACCESS_ALL + ")");
		} else if (categoryParam.equals(CATEGORY_TUTORIAL)) {
			conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = '" + USERNAME_TUTORIAL + "')");
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " = " + GroupAccess.GROUPACCESS_ALL + ")");
		} else if (categoryParam.equals(CATEGORY_SHARED)) {
			// only signed-in users can have shared models; shown even if owned by this user
			if (!vcellUser.compareEqual(Main.DUMMY_USER)) {
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " != ?)");
				conditionValues.add(vcellUser.getName());
			}
			if (ownerParam != null && ownerParam.trim().length() > 0) {
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
				conditionValues.add(ownerParam);
			}
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " != " + GroupAccess.GROUPACCESS_ALL + ")");
			conditions.add("(" + BioModelTable.table.privacy.getQualifiedColName() + " != " + GroupAccess.GROUPACCESS_NONE + ")");
		} else if (categoryParam.equals(CATEGORY_ALL)) {
			// not a pseudo-owner: all from this owner that we have permission for
			if (ownerParam != null && ownerParam.length() > 0) {
				conditions.add("(" + UserTable.table.userid.getQualifiedColName() + " = ?)");
				conditionValues.add(ownerParam);
			}
		}

		OrderBy orderBy = OrderBy.date_desc; // default
		if (orderByParam != null) {
			if (orderByParam.equals(PARAM_ORDERBY_DATE_ASC)) {
				orderBy = OrderBy.date_asc;
			} else if (orderByParam.equals(PARAM_ORDERBY_DATE_DESC)) {
				orderBy = OrderBy.date_desc;
			} else if (orderByParam.equals(PARAM_ORDERBY_NAME_ASC)) {
				orderBy = OrderBy.name_asc;
			} else if (orderByParam.equals(PARAM_ORDERBY_NAME_DESC)) {
				orderBy = OrderBy.name_desc;
			}
		}
		BioModelRep[] bioModelReps = databaseServerImpl.getBioModelReps(vcellUser, String.join(" AND ", conditions),
				conditionValues.toArray(), orderBy, startRow, maxRows);
		for (BioModelRep bioModelRep : bioModelReps) {
			addChildren(bioModelRep);
		}
		return bioModelReps;
	}

	private void addChildren(BioModelRep bioModelRep) throws DataAccessException, SQLException {
		for (KeyValue scKey : bioModelRep.getSimContextKeyList()) {
			SimContextRep scRep = getSimContextRep(scKey);
			if (scRep != null) {
				bioModelRep.addSimContextRep(scRep);
			}
		}
		for (KeyValue simKey : bioModelRep.getSimKeyList()) {
			SimulationRep simulationRep = getSimulationRep(simKey);
			if (simulationRep != null) {
				bioModelRep.addSimulationRep(simulationRep);
			}
		}
	}

	/** A date in {@code df}'s format, strictly: the whole text must be a valid date (no trailing text, no rollover). */
	static java.util.Date parseWholeDate(SimpleDateFormat df, String text) throws ParseException {
		java.text.ParsePosition position = new java.text.ParsePosition(0);
		java.util.Date date = df.parse(text, position);
		if (date == null || position.getIndex() != text.length()) {
			throw new ParseException("invalid date '" + text + "', expecting " + df.toPattern(), position.getErrorIndex() >= 0 ? position.getErrorIndex() : position.getIndex());
		}
		return date;
	}

	/** {@code GET /api/v0/biomodel/{id}}. */
	public BioModelRep getBioModelRep(KeyValue bmKey, User caller) throws SQLException, ObjectNotFoundException, DataAccessException {
		User vcellUser = orDummy(caller);
		String conditions = "(" + BioModelTable.table.id.getQualifiedColName() + " = " + bmKey.toString() + ")";
		BioModelRep[] bioModelReps = databaseServerImpl.getBioModelReps(vcellUser, conditions, null, 1, 1);
		for (BioModelRep bioModelRep : bioModelReps) {
			addChildren(bioModelRep);
		}
		if (bioModelReps == null || bioModelReps.length != 1) {
			throw new ObjectNotFoundException("failed to get biomodel");
		}
		return bioModelReps[0];
	}

	/** {@code GET /api/v0/publication/{id}}. */
	public PublicationRep getPublicationRep(KeyValue pubKey, User caller) throws SQLException, ObjectNotFoundException, DataAccessException {
		User vcellUser = orDummy(caller);
		String conditions = "(" + PublicationTable.table.id.getQualifiedColName() + " = " + pubKey.toString() + ")";
		PublicationRep[] publicationReps = databaseServerImpl.getPublicationReps(vcellUser, conditions, null);
		if (publicationReps == null || publicationReps.length != 1) {
			throw new ObjectNotFoundException("failed to get publication");
		}
		return publicationReps[0];
	}

	/** {@code GET /api/v0/biomodel/{id}/simulation/{simId}}. */
	public SimulationRepresentation getSimulation(String bioModelID, String simulationId, User caller) throws SQLException, DataAccessException, ExpressionException, XmlParseException, MappingException, MathException, MatrixException, ModelException {
		User vcellUser = orDummy(caller);
		String conditions = "(" + BioModelTable.table.id.getQualifiedColName() + " = " + new KeyValue(bioModelID) + ")";
		BioModelRep[] bioModelReps = databaseServerImpl.getBioModelReps(vcellUser, conditions, null, 1, 1);
		for (BioModelRep bioModelRep : bioModelReps) {
			addChildren(bioModelRep);
		}
		if (bioModelReps == null || bioModelReps.length != 1) {
			//
			// as vcell-api: try the BioModel again with administrator privilege. It answered "insufficient privilege"
			// whether or not the BioModel exists (its check, allBioModelReps.length >= 0, is always true).
			//
			User adminUser = new User(PropertyLoader.ADMINISTRATOR_USERID, new KeyValue(PropertyLoader.ADMINISTRATOR_ID));
			BioModelRep[] allBioModelReps = databaseServerImpl.getBioModelReps(adminUser, conditions, null, 1, 1);
			if (allBioModelReps != null) {
				throw new PermissionException("insufficient privilege to retrive BioModel " + bioModelID);
			} else {
				throw new RuntimeException("failed to get biomodel");
			}
		}
		KeyValue simKey = new KeyValue(simulationId);
		if (!isSimulationOf(bioModelReps[0], simKey)) {
			throw new ObjectNotFoundException("simulation not found");
		}
		SimulationRep simRep = getSimulationRep(simKey);
		if (simRep == null) {
			throw new ObjectNotFoundException("simulation not found");
		}
		BigString bioModelXML = databaseServerImpl.getBioModelXML(vcellUser, bioModelReps[0].getBmKey());
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(bioModelXML.toString()));
		return new SimulationRepresentation(simRep, bioModel);
	}

	/** Is {@code simKey} one of the BioModel's simulations? Only those are read through the BioModel's route. */
	static boolean isSimulationOf(BioModelRep bioModelRep, KeyValue simKey) {
		KeyValue[] simKeys = bioModelRep.getSimKeyList();
		if (simKeys != null) {
			for (KeyValue key : simKeys) {
				if (key != null && key.equals(simKey)) {
					return true;
				}
			}
		}
		return false;
	}

	public SimContextRep getSimContextRep(KeyValue key) throws DataAccessException, SQLException {
		SimContextRep simContextRep = scMap.get(key);
		if (simContextRep != null) {
			return simContextRep;
		}
		simContextRep = databaseServerImpl.getSimContextRep(key);
		if (simContextRep != null) {
			scMap.put(key, simContextRep);
		}
		return simContextRep;
	}

	public SimulationRep getSimulationRep(KeyValue key) throws DataAccessException, SQLException {
		SimulationRep simulationRep = simMap.get(key);
		if (simulationRep != null) {
			return simulationRep;
		}
		simulationRep = databaseServerImpl.getSimulationRep(key);
		if (simulationRep != null) {
			simMap.put(key, simulationRep);
		}
		return simulationRep;
	}

	/** {@code GET /api/v0/simtask}: the caller's jobs (anonymous: those of {@link Main#DUMMY_USER}, none). */
	public SimpleJobStatus[] querySimulationTasks(V0Query query, User caller) throws DataAccessException {
		User vcellUser = orDummy(caller);
		SimpleJobStatusQuerySpec simQuerySpec = new SimpleJobStatusQuerySpec();
		simQuerySpec.userid = vcellUser.getName();
		simQuerySpec.simId = query.longValue(PARAM_SIM_ID);
		simQuerySpec.jobId = query.longValue(PARAM_JOB_ID);
		simQuerySpec.taskId = query.longValue(PARAM_TASK_ID);
		simQuerySpec.computeHost = query.value(PARAM_COMPUTE_HOST);
		simQuerySpec.serverId = query.value(PARAM_SERVER_ID);
		simQuerySpec.hasData = hasData(query);
		simQuerySpec.waiting = query.booleanValue(PARAM_STATUS_WAITING, false);
		simQuerySpec.queued = query.booleanValue(PARAM_STATUS_QUEUED, false);
		simQuerySpec.dispatched = query.booleanValue(PARAM_STATUS_DISPATCHED, false);
		simQuerySpec.running = query.booleanValue(PARAM_STATUS_RUNNING, false);
		simQuerySpec.completed = query.booleanValue(PARAM_STATUS_COMPLETED, false);
		simQuerySpec.failed = query.booleanValue(PARAM_STATUS_FAILED, false);
		simQuerySpec.stopped = query.booleanValue(PARAM_STATUS_STOPPED, false);
		submitStartEnd(query, simQuerySpec);
		return getSimpleJobStatus(vcellUser, simQuerySpec);
	}

	private static Boolean hasData(V0Query query) {
		String hasData = query.value(PARAM_HAS_DATA);
		if ("yes".equals(hasData)) {
			return true;
		} else if ("no".equals(hasData)) {
			return false;
		}
		return null;
	}

	private static void submitStartEnd(V0Query query, SimpleJobStatusQuerySpec simQuerySpec) {
		simQuerySpec.submitLowMS = query.longValue(PARAM_SUBMIT_LOW);
		simQuerySpec.submitHighMS = query.longValue(PARAM_SUBMIT_HIGH);
		simQuerySpec.startLowMS = query.longValue(PARAM_START_LOW);
		simQuerySpec.startHighMS = query.longValue(PARAM_START_HIGH);
		simQuerySpec.endLowMS = query.longValue(PARAM_END_LOW);
		simQuerySpec.endHighMS = query.longValue(PARAM_END_HIGH);
		Long startRowParam = query.longValue(PARAM_START_ROW);
		simQuerySpec.startRow = startRowParam != null ? startRowParam.intValue() : 1;
		Long maxRowsParam = query.longValue(PARAM_MAX_ROWS);
		simQuerySpec.maxRows = maxRows(maxRowsParam);
	}

	/** The jobs {@code simQuerySpec} selects, from the database (limited to the caller's own by its {@code userid}). */
	protected SimpleJobStatus[] getSimpleJobStatus(User vcellUser, SimpleJobStatusQuerySpec simQuerySpec) throws DataAccessException {
		return simulationDatabaseDirect.getSimpleJobStatus(vcellUser, simQuerySpec);
	}

	/** {@code GET /api/v0/simstatus}: the statuses of the caller's simulations. */
	public SimulationStatusRepresentation[] querySimulationStatuses(V0Query query, User caller) throws DataAccessException, SQLException {
		User vcellUser = orDummy(caller);
		SimpleJobStatusQuerySpec simQuerySpec = new SimpleJobStatusQuerySpec();
		simQuerySpec.userid = vcellUser.getName();
		simQuerySpec.simId = query.longValue(PARAM_SIM_ID);
		simQuerySpec.hasData = hasData(query);
		simQuerySpec.waiting = query.booleanValue(PARAM_STATUS_ACTIVE, false);
		simQuerySpec.queued = query.booleanValue(PARAM_STATUS_ACTIVE, false);
		simQuerySpec.dispatched = query.booleanValue(PARAM_STATUS_ACTIVE, false);
		simQuerySpec.running = query.booleanValue(PARAM_STATUS_ACTIVE, false);
		simQuerySpec.completed = query.booleanValue(PARAM_STATUS_COMPLETED, false);
		simQuerySpec.failed = query.booleanValue(PARAM_STATUS_FAILED, false);
		simQuerySpec.stopped = query.booleanValue(PARAM_STATUS_STOPPED, false);
		submitStartEnd(query, simQuerySpec);

		// the jobs matching the query, then the status of each of their simulations
		SimpleJobStatus[] simpleJobStatusArray = getSimpleJobStatus(vcellUser, simQuerySpec);
		HashMap<KeyValue, SimulationDocumentLink> simDocLinks = new HashMap<>();
		for (SimpleJobStatus simpleJobStatus : simpleJobStatusArray) {
			KeyValue simulationKey = simpleJobStatus.jobStatus.getVCSimulationIdentifier().getSimulationKey();
			simDocLinks.put(simulationKey, simpleJobStatus.simulationDocumentLink);
		}
		SimulationStatus[] simStatuses = null;
		KeyValue[] simKeys = simDocLinks.keySet().toArray(new KeyValue[0]);
		if (simKeys.length > 0) {
			simStatuses = getSimulationStatus(simKeys);
		}
		ArrayList<SimulationStatusRepresentation> simStatusReps = new ArrayList<>();
		for (int i = 0; simStatuses != null && i < simStatuses.length; i++) {
			KeyValue simulationKey = simStatuses[i].getVCSimulationIdentifier().getSimulationKey();
			SimulationRep simRep = getSimulationRep(simulationKey);
			try {
				SimulationRepresentation simRepresentation = new SimulationRepresentation(simRep, simDocLinks.get(simulationKey));
				simStatusReps.add(new SimulationStatusRepresentation(simRepresentation, simStatuses[i]));
			} catch (ExpressionException e) {
				lg.error(e);
			}
		}
		return simStatusReps.toArray(new SimulationStatusRepresentation[0]);
	}

	/** {@code GET /api/v0/publication}: every publication ({@code pubId} picks one), in the order asked for. */
	public PublicationRep[] queryPublications(V0Query query, User caller) throws SQLException, DataAccessException {
		User vcellUser = orDummy(caller);
		Long pubID = query.longValue(PARAM_PUB_ID);
		String orderByParam = query.value(PARAM_ORDERBY); // it is ok if the orderBy is null;
		String conditions = pubID != null ? "(" + PublicationTable.table.id.getQualifiedColName() + " = " + pubID + ")" : "";
		OrderBy orderBy = OrderBy.year_desc; // default
		if (orderByParam != null) {
			if (orderByParam.equals(PARAM_ORDERBY_YEAR_ASC)) {
				orderBy = OrderBy.year_asc;
			} else if (orderByParam.equals(PARAM_ORDERBY_YEAR_DESC)) {
				orderBy = OrderBy.year_desc;
			} else if (orderByParam.equals(PARAM_ORDERBY_NAME_ASC)) {
				orderBy = OrderBy.name_asc;
			} else if (orderByParam.equals(PARAM_ORDERBY_NAME_DESC)) {
				orderBy = OrderBy.name_desc;
			}
		}
		return databaseServerImpl.getPublicationReps(vcellUser, conditions, orderBy);
	}
}
