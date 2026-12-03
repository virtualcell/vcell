package org.vcell.restq.v2.simulations;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.modeldb.DocumentSimulationsDbDriver;
import cbit.vcell.modeldb.DocumentSimulationsDbDriver.LinkedSimulation;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.SimulationJobStatusPersistent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.access.AccessPolicy;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.dto.simulations.SimulationRun;
import org.vcell.api.dto.simulations.SimulationRunStatus;
import org.vcell.api.dto.simulations.SimulationRunStatuses;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.api.mapping.simulations.SimulationStatusMapper;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * Run status reads of {@code /api/v2} (docs/api-v2-run-control-design.md §2.1 #2, #4, #5, #6): one run, a simulation's
 * run status, and the run status of every simulation a BioModel or MathModel version links. Read-only; the rows are
 * read through the same store as run control ({@link SimulationRestService}), and the run is job 0's (P5-1a,
 * {@link RunTasks}).
 *
 * <p><b>Access</b> (design §2.4 rows 2, 4, 5, 6; style §10.4). Status is metadata of results, so it follows them:
 * <ul>
 *   <li>#2 and #4: whoever can read the simulation's results ({@link AccessPolicy#canReadResults}): its owner, an
 *       admin, a group member of a document version that links it, and anyone, anonymous included, when such a
 *       version is public;</li>
 *   <li>#5 and #6: whoever can read the document version ({@link AccessPolicy#canReadBioModel},
 *       {@link AccessPolicy#canReadMathModel}); reading it grants reach to every simulation it links, so the
 *       simulations are not checked one by one;</li>
 *   <li>anyone else gets 404 {@code not-found}, exactly as for an id that does not exist, so existence is not
 *       revealed. There is no 403: every caller who can see the object may read its status.</li>
 * </ul>
 * A login with no linked VCell account is anonymous here. Compute host and batch job id are filled only for the
 * simulation's owner (from the database) and admins ({@link Callers#isAdmin}).
 *
 * <p><b>Pending requests.</b> A run carries {@code stopRequested} while a stop of it is pending (on any site, as v1's
 * status reads pending requests). A pending start is not shown in the status: it has no run yet, so the status stays
 * the latest run's (or {@code never-ran}); a client that started a run follows its request
 * ({@code getSimulationRunRequest}) to the run id and then that run (design §4.2). Pending requests are read before the
 * job rows, as v1's status does, so a stop carried out between the two reads shows as ended with
 * {@code stopRequested}, never as active without it.
 *
 * <p><b>Child simulations</b> (design §2.9). Access is decided on the simulation the caller names (#2, #4) or the document
 * (#5, #6), as above. The runs, pending requests and status are then read from its <b>data simulation</b>
 * ({@link SimulationRestService#dataSimulationKey}; for #5/#6 from the document query), where they are. Responses name
 * the simulation as asked ({@code simulationId}) and the key that holds its runs and results ({@code dataSimulationId}).
 * A caller who may read the child may read the parent's results (style §10.4, DM-3), so nothing is revealed.
 */
@ApplicationScoped
public class SimulationRunStatusService {

    private static final Logger lg = LogManager.getLogger(SimulationRunStatusService.class);

    @Inject
    SimulationRestService store;

    @Inject
    Callers callers;

    @Inject
    AccessPolicy accessPolicy;

    @Inject
    AgroalConnectionFactory connectionFactory;

    /** #2: run {@code runId} of the simulation. */
    public SimulationRun getRun(User caller, String simulationId, String runId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId, SimulationIds.RUN_ID, runId);
        KeyValue simKey = new KeyValue(simulationId);
        int run = Integer.parseInt(runId);
        SimulationRep simRep = requireReadableSimulation(caller, simKey);
        KeyValue dataKey = store.dataSimulationKey(simKey);
        List<SimRunRequest> pending = store.getPendingRunRequests(dataKey);
        List<SimulationJobStatusPersistent> members = RunTasks.membersOfRun(store.readAllJobTasks(dataKey), run);
        if (members.isEmpty()) {
            throw new ProblemException(ProblemType.NOT_FOUND, "Simulation " + simulationId + " has no run " + runId + ".");
        }
        // a same-owner parent's owner is the named simulation's
        User owner = simRep.getOwner();
        return SimulationStatusMapper.toRunDto(simulationId, RunTasks.toDomain(members), owner, stopPending(pending, run),
                includeInternalDetails(caller, owner));
    }

    /** #4: the simulation's run status: its latest run, or never ran. */
    public SimulationRunStatus getRunStatus(User caller, String simulationId) throws DataAccessException, SQLException {
        validate("simulationId", simulationId);
        KeyValue simKey = new KeyValue(simulationId);
        SimulationRep simRep = requireReadableSimulation(caller, simKey);
        return statusOf(simKey, store.dataSimulationKey(simKey), simRep.getOwner(), includeInternalDetails(caller, simRep.getOwner()));
    }

    /** #5: the run status of every simulation BioModel version {@code bioModelId} links. */
    public SimulationRunStatuses listBioModelRunStatuses(User caller, String bioModelId) throws DataAccessException, SQLException {
        validate("bioModelId", bioModelId);
        KeyValue bioModelKey = new KeyValue(bioModelId);
        ProblemException notFound = new ProblemException(ProblemType.NOT_FOUND, "No BioModel " + bioModelId + " that you can read.");
        if (!accessPolicy.canReadBioModel(caller, bioModelKey)) {
            throw notFound;
        }
        return statusesOf(caller, linkedSimulations(bioModelKey, true, notFound));
    }

    /** #6: the run status of every simulation MathModel version {@code mathModelId} links. */
    public SimulationRunStatuses listMathModelRunStatuses(User caller, String mathModelId) throws DataAccessException, SQLException {
        validate("mathModelId", mathModelId);
        KeyValue mathModelKey = new KeyValue(mathModelId);
        ProblemException notFound = new ProblemException(ProblemType.NOT_FOUND, "No MathModel " + mathModelId + " that you can read.");
        if (!accessPolicy.canReadMathModel(caller, mathModelKey)) {
            throw notFound;
        }
        return statusesOf(caller, linkedSimulations(mathModelKey, false, notFound));
    }

    // ------------------------------------------------------------------ helpers

    /**
     * The simulation, if the caller can read its results; else 404, as for one that does not exist (the policy answers
     * false for both). Admins can read every existing simulation.
     */
    private SimulationRep requireReadableSimulation(User caller, KeyValue simKey) throws DataAccessException, SQLException {
        if (!accessPolicy.canReadResults(caller, simKey)) {
            throw notFound(simKey);
        }
        SimulationRep simRep = store.readSimulationRep(simKey);
        if (simRep == null) {
            // deleted since the (cached) decision
            throw notFound(simKey);
        }
        return simRep;
    }

    /**
     * The document's simulations with their owners, read in one statement (no stored simulation text is parsed). The
     * document is checked to exist first, at the point where #2 and #4 re-read the simulation: a cached "readable"
     * decision can outlive a deleted document, which is then 404, not an empty list.
     */
    private List<LinkedSimulation> linkedSimulations(KeyValue documentKey, boolean bioModel, ProblemException notFound) throws SQLException {
        Object lock = new Object();
        Connection con = connectionFactory.getConnection(lock);
        try {
            boolean exists = bioModel
                    ? DocumentSimulationsDbDriver.bioModelExists(con, documentKey)
                    : DocumentSimulationsDbDriver.mathModelExists(con, documentKey);
            if (!exists) {
                throw notFound;
            }
            return bioModel
                    ? DocumentSimulationsDbDriver.simulationsOfBioModel(con, documentKey)
                    : DocumentSimulationsDbDriver.simulationsOfMathModel(con, documentKey);
        } finally {
            connectionFactory.release(con, lock);
        }
    }

    private SimulationRunStatuses statusesOf(User caller, List<LinkedSimulation> simulations) throws DataAccessException, SQLException {
        List<SimulationRunStatus> statuses = new ArrayList<>(simulations.size());
        boolean admin = caller != null && callers.isAdmin(caller);
        for (LinkedSimulation simulation : simulations) {
            User owner = simulation.owner();
            boolean internal = caller != null && (caller.getID().equals(owner.getID()) || admin);
            try {
                // the data simulation comes with the document query (design §2.9): no lookup per simulation
                statuses.add(statusOf(simulation.simulationKey(), simulation.dataSimulationKey(), owner, internal));
            } catch (DataAccessException e) {
                if (!(e.getCause() instanceof RuntimeException)) {
                    throw e;   // the database, not one simulation's rows: fail the request
                }
                unreadable(simulation, e);
            } catch (RuntimeException e) {
                unreadable(simulation, e);
            }
        }
        return SimulationStatusMapper.toStatusesDto(statuses);
    }

    /**
     * The run status of one simulation, read from its data simulation (design §2.9): pending requests first, then the
     * job rows (see the class comment).
     */
    private SimulationRunStatus statusOf(KeyValue simKey, KeyValue dataKey, User owner, boolean includeInternalDetails) throws DataAccessException, SQLException {
        List<SimRunRequest> pending = store.getPendingRunRequests(dataKey);
        SimulationJobStatusPersistent[] tasks = store.readAllJobTasks(dataKey);
        Integer latestRun = RunTasks.latestRun(tasks);
        if (latestRun == null) {
            return SimulationStatusMapper.toDto(simKey.toString(), dataKey.toString(), null, owner, false, includeInternalDetails);
        }
        List<SimulationJobStatusPersistent> members = RunTasks.membersOfRun(tasks, latestRun);
        return SimulationStatusMapper.toDto(simKey.toString(), dataKey.toString(), RunTasks.toDomain(members), owner,
                stopPending(pending, latestRun), includeInternalDetails);
    }

    /**
     * One simulation whose stored rows this software cannot read (an unknown state, a missing column on old data) is
     * left out of the document's view and logged, so it does not fail the view of every other simulation (as step 6's
     * job queries skip unreadable rows). #4 for that simulation still answers 500.
     */
    private static void unreadable(LinkedSimulation simulation, Exception e) {
        lg.warn("run status of simulation {} left out of its document's view: its stored rows cannot be read: {}",
                simulation.simulationKey(), e.getMessage(), e);
    }

    /** Whether a stop of run {@code run} is pending, on any site. */
    static boolean stopPending(List<SimRunRequest> pending, int run) {
        return pending.stream().anyMatch(r -> r.kind() == SimRunRequest.Kind.STOP && r.runID() != null && r.runID() == run);
    }

    /** Compute host and batch job id: for the simulation's owner and admins only (design §2.4). */
    private boolean includeInternalDetails(User caller, User owner) throws DataAccessException {
        if (caller == null) {
            return false;
        }
        return caller.getID().equals(owner.getID()) || callers.isAdmin(caller);
    }

    private static void validate(String... namesAndValues) {
        List<FieldError> errors = SimulationIds.validate(namesAndValues);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "An id in the path is not valid.", errors);
        }
    }

    private static ProblemException notFound(KeyValue simKey) {
        return new ProblemException(ProblemType.NOT_FOUND, "No simulation " + simKey + " that you can read.");
    }
}
