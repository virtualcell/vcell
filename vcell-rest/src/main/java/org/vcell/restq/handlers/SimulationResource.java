package org.vcell.restq.handlers;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.vcell.restq.Simulations.SimulationStatusPersistentRecord;
import org.vcell.restq.Simulations.StatusMessage;
import org.vcell.restq.services.SimulationRestService;
import org.vcell.restq.services.UserRestService;
import org.vcell.restq.errors.exceptions.ConflictWebException;
import org.vcell.restq.errors.exceptions.DataAccessWebException;
import org.vcell.restq.errors.exceptions.NotAuthenticatedWebException;
import org.vcell.restq.errors.exceptions.NotFoundWebException;
import org.vcell.restq.errors.exceptions.PermissionWebException;
import org.vcell.restq.errors.exceptions.RuntimeWebException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.User;

import java.sql.SQLException;
import java.util.ArrayList;

@Path("/api/v1/Simulation")
public class SimulationResource {

    @Inject
    SecurityIdentity securityIdentity;

    private final SimulationRestService simulationRestService;
    private final UserRestService userRestService;

    @Inject
    public SimulationResource(SimulationRestService simulationRestService, UserRestService userRestService) {
        this.simulationRestService = simulationRestService;
        this.userRestService = userRestService;
    }


    @POST
    @Path("/{simID}/startSimulation")
    @RolesAllowed("user")
    @Operation(operationId = "startSimulation", summary = "Start a simulation.",
            description = "Records a start request and returns an empty list; the scheduler starts the jobs within seconds. " +
                    "Until it does, the simulation status is START_REQUESTED. " +
                    "409 when the run its status shows is active or a start is already pending (simulation-running; " +
                    "for a never-started child that shows its parent's runs, also a start or stop pending on the parent), " +
                    "or when the parameter scan has more jobs than allowed (too-many-jobs).")
    @Produces(MediaType.APPLICATION_JSON)
    public ArrayList<StatusMessage> startSimulation(@PathParam("simID") String simID) throws PermissionWebException, NotAuthenticatedWebException, DataAccessWebException, NotFoundWebException, ConflictWebException {
        try {
            User user = userRestService.getUserFromIdentity(securityIdentity);
            return simulationRestService.startSimulation(simID, user);
        } catch (PermissionException e) {
            throw new PermissionWebException(e.getMessage(), e);
        } catch (ObjectNotFoundException e){
            throw new NotFoundWebException(e.getMessage(), e);
        } catch (DataAccessException e){
            throw new DataAccessWebException(e.getMessage(), e);
        } catch (SQLException e) {
            throw new RuntimeWebException("Database Exception", e);
        }
    }

    @POST
    @Path("/{simID}/stopSimulation")
    @RolesAllowed("user")
    @Operation(operationId = "stopSimulation", summary = "Stop a simulation.",
            description = "Cancels a pending start and records a stop request for the latest run; returns an empty list. " +
                    "The scheduler stops the jobs within seconds. Until it does, the simulation status is STOP_REQUESTED.")
    public ArrayList<StatusMessage> stopSimulation(@PathParam("simID") String simID) throws PermissionWebException, NotAuthenticatedWebException, DataAccessWebException, NotFoundWebException {
        try {
            User user = userRestService.getUserFromIdentity(securityIdentity);
            return simulationRestService.stopSimulation(simID, user);
        } catch (PermissionException e) {
            throw new PermissionWebException(e.getMessage(), e);
        } catch (ObjectNotFoundException e){
            throw new NotFoundWebException(e.getMessage(), e);
        } catch (DataAccessException e){
            throw new DataAccessWebException(e.getMessage(), e);
        } catch (SQLException e) {
            throw new RuntimeWebException(e.getMessage(), e);
        }
    }

    @GET
    @Path("/{simID}/simulationStatus")
    @RolesAllowed("user")
    @Operation(operationId = "getSimulationStatus", summary = "Get the status of simulation running")
    public SimulationStatusPersistentRecord getSimulationStatus(@PathParam("simID") String simID,
                                    @QueryParam("bioModelID") String bioModelID, @QueryParam("mathModelID") String mathModelID) throws PermissionWebException, NotAuthenticatedWebException, DataAccessWebException, NotFoundWebException {
        try {
            User user = userRestService.getUserFromIdentity(securityIdentity);
            return simulationRestService.getBioModelSimulationStatus(simID, bioModelID, user);
        } catch (PermissionException e) {
            throw new PermissionWebException(e.getMessage(), e);
        } catch (ObjectNotFoundException e){
            throw new NotFoundWebException(e.getMessage(), e);
        } catch (DataAccessException e){
            throw new DataAccessWebException(e.getMessage(), e);
        } catch (SQLException e) {
            throw new RuntimeWebException(e.getMessage(), e);
        }
    }

}
