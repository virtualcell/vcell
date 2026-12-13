package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.ext.web.RoutingContext;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.headers.Header;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirementsSet;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;
import org.vcell.restq.v2.Transitional;

/**
 * An NFSim run's species list at its end (docs/api-v2-nonspatial-results-design.md §2, §3.3; build step 4),
 * {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/nfsim-species}, as JSON. Replaces RPC
 * {@code getNFSimMolecularConfigurations} (D25). Access, the anonymous switch, {@code ETag}s, {@code 304} and the
 * reservation's release are as on every data endpoint.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/nfsim-species")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = ApiV2.TAG_SIMULATION_DATA_DESCRIPTION)
@PermitAll
public class NfsimSpeciesResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    static final String VARY = HttpHeaders.ACCEPT_ENCODING;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationDataStore store;

    @Inject
    RoutingContext routingContext;

    /** {@link DatasetInfoResource#ANONYMOUS_SETTING} (DM-22): the data area's one switch. */
    @ConfigProperty(name = DatasetInfoResource.ANONYMOUS_SETTING, defaultValue = "true")
    boolean anonymousReads;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getNfsimSpecies",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get an NFSim run's species at its end",
            description = Transitional.PORT_OF + "RPC D25 `getNFSimMolecularConfigurations`" + Transitional.NOT_FINAL
                    + "Returns the species an NFSim (rule-based) run listed at its end, each with its count, in the "
                    + "order the run listed them. The dataset's info.outputs.nfsimMolecularConfigurations says whether "
                    + "it has them. Readable by whoever can read the dataset's info. A list whose file is longer than "
                    + "one response may carry is 413. The ETag depends on the file; send it back in If-None-Match to "
                    + "get 304 while it has not changed.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The species.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The list's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = NfsimSpecies.class)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the list's current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The list's version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); the results saved no NFSim species (code no-output).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or "
            + "expired, or this server does not allow anonymous data reads and the caller is anonymous or its login "
            + "has no linked VCell account.",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more "
            + "than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation, not one the caller can "
            + "read, or no such job index. " + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: JSON is not acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the species file is longer than one response "
            + "may carry." + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a "
            + "species file that cannot be parsed.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<NfsimSpecies> getNfsimSpecies(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the list has not changed since.",
                    example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        ResolvedDataset dataset = NonSpatialTablesResource.resolve(callers, securityIdentity, store, anonymousReads,
                simulationId, jobIndex, List.of());
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            String version = store.outputFileVersion(dataset, DatasetStorage.OutputFile.NFSIM_SPECIES);
            if (MeshResource.conditionsMatch(headers, version)) {
                return LangevinTrajectoryResource.notModified(version);
            }
        }
        HttpServerResponse response = routingContext.response();
        AtomicReference<NfsimSpeciesRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            NfsimSpeciesRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        NfsimSpeciesRead read = store.nfsimSpecies(dataset);
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();
        }
        if (MeshResource.hasStar(headers)) {
            read.close();
            return LangevinTrajectoryResource.notModified(read.version());
        }
        try {
            return RestResponse.ResponseBuilder.ok(read.toDto(), MediaType.APPLICATION_JSON_TYPE)
                    .tag(new EntityTag(read.version()))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, VARY).build();
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }
}
