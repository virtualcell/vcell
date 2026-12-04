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
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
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
import org.vcell.api.dto.data.Particles;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.ParticlesMapper;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.SignInRequiredException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The particle positions of one saved time (docs/api-v2-field-values-mesh-design.md §2.1 #9, §2.2, §2.3; build step
 * 8), {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/particles?timeIndex=[&species=]}: as an Arrow
 * IPC stream or JSON, chosen by {@code Accept} (FM-1, FM-2; {@link BulkRepresentations}). Replaces RPC
 * {@code getParticleDataBlock} (D13). The work is {@link SimulationDataStore}'s ({@link ParticleReader}).
 *
 * <p><b>Which results</b> (design §3): Smoldyn's particle positions, saved by spatial stochastic runs
 * ({@code info.outputs.particles}). Results without them answer {@code 400 validation-failed} as {@code field-values}
 * answers non-spatial results: {@code not-spatial} for non-spatial results, {@code no-particles} for spatial results
 * that saved no positions.
 *
 * <p><b>Access, caching and memory</b> are exactly {@link FieldValuesResource}'s: the same resolution before any
 * storage read, the anonymous switch (DM-22), {@code Cache-Control: private, no-cache} and {@code Vary}; an explicit
 * {@code If-None-Match} revalidated from {@code stat}s after the served checks, {@code *} through the read path; the
 * reservation's release registered on the response's end <b>before</b> the read, a response already ended when the
 * read returns released at once, and the write deadline closing the connection.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/particles")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = "Simulation data: the results of simulation runs.")
@PermitAll
public class ParticlesResource {

    private static final Logger lg = LogManager.getLogger(ParticlesResource.class);

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationDataStore store;

    @Inject
    BulkRepresentations representations;

    @Inject
    RoutingContext routingContext;

    /** {@link DatasetInfoResource#ANONYMOUS_SETTING} (DM-22): the data area's one switch. */
    @ConfigProperty(name = DatasetInfoResource.ANONYMOUS_SETTING, defaultValue = "true")
    boolean anonymousReads;

    @GET
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getParticles", summary = "Get the particle positions at one saved time",
            description = "Returns the positions of the particles at one saved time of a job's spatial stochastic "
                    + "results (Smoldyn; the dataset's info.outputs.particles is true), per species: species sorted by "
                    + "name, each one's positions [x, y, z] in micrometres in the order the results store them; or, "
                    + "with species, only that species (no species at all when it has no particles at that time). As "
                    + "an Arrow IPC stream (Accept: application/vnd.apache.arrow.stream; one row per particle in the "
                    + "same order, columns 'species' (dictionary-encoded string), 'x', 'y', 'z' (float64); the schema "
                    + "metadata carries vcell.timeIndex, vcell.time, vcell.species when asked for, and vcell.rowCount, "
                    + "which a reader must check) or as JSON, up to the JSON limit of values, 3 a particle (413 above "
                    + "it). Results without particle positions have none here (400). Readable by whoever can read the "
                    + "dataset's info. The ETag depends on that time's particle file, the species and the "
                    + "representation; send it back in If-None-Match to get 304 while they have not changed. Saving "
                    + "later times does not change it.")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The particles.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The particles' version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = {
                    @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Particles.class)),
                    @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the particles' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The particles' version, quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: an id in the path is not valid (code "
            + "invalid-id); timeIndex is missing (code required); timeIndex is not a whole number, species is empty, "
            + "or a parameter is sent more than once (code invalid-value); timeIndex is not an index into the "
            + "dataset's times (code out-of-range); the results are not spatial (code not-spatial); the results saved "
            + "no particle positions (code no-particles).",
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
            + "read, or no such job index. Problem no-results: the simulation has no results for this job.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "406", description = "Problem about:blank: neither JSON nor the Arrow stream is acceptable.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "413", description = "Problem too-large: the JSON form would have more values than its "
            + "limit (ask for application/vnd.apache.arrow.stream, or for one species), or the set more particles "
            + "than one response may carry (export the results instead)."
            + DataShare.ANONYMOUS_TOO_LARGE_DESCRIPTION,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error, such as a "
            + "particle file that cannot be read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time or is busy, or the server is reading too much data now. Retry after the Retry-After header's "
            + "seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<Particles> getParticles(
            @PathParam("simulationId") String simulationId,
            @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
            @Parameter(required = true, description = "The saved time: an index into the dataset's info.times, from 0.",
                    schema = @Schema(type = SchemaType.INTEGER, minimum = "0"), example = "0")
            @QueryParam(ParticlesMapper.TIME_INDEX_PARAM) String timeIndex,
            @Parameter(description = "Only the particles of this species, as the results name it; omit it for every "
                    + "species.", example = "A(solution)")
            @QueryParam(ParticlesMapper.SPECIES_PARAM) String species,
            @Parameter(description = "The ETag of a copy the caller already has; 304 if the particles have not changed "
                    + "since.", example = "\"51be0f9a2c7d4e18\"")
            @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
            @Context HttpHeaders headers) throws DataAccessException, SQLException {
        BulkRepresentations.Form form = representations.negotiate(headers);
        ResolvedDataset dataset = resolve(simulationId, jobIndex,
                // every occurrence, not only the first the annotated parameters receive: a repeated one is refused
                ParticlesMapper.validateQuery(routingContext.queryParam(ParticlesMapper.TIME_INDEX_PARAM),
                        routingContext.queryParam(ParticlesMapper.SPECIES_PARAM)));
        int index = FieldValuesMapper.timeIndexOf(timeIndex);
        if (MeshResource.hasConditions(headers) && !MeshResource.hasStar(headers)) {
            // after the checks that the particles are served (against the dataset's info), from stats only
            String version = store.particlesVersion(dataset, index, species, form);
            if (version != null && MeshResource.conditionsMatch(headers, version)) {
                return MeshResource.notModified(version);
            }
        }
        // The release is registered before the read reserves anything (#2407 review, design rows 5 and 6): a client gone
        // while the file is read has already ended the response, and an end handler added after that never runs.
        HttpServerResponse response = routingContext.response();
        AtomicReference<ParticleRead> held = new AtomicReference<>();
        routingContext.addEndHandler(ended -> {
            ParticleRead r = held.get();
            if (r != null) {
                r.close();
            }
        });
        ParticleRead read = store.particles(dataset, index, species, form);
        held.set(read);
        if (response.ended() || response.closed()) {
            read.close();   // the client left while the file was read; nothing will be written
        }
        if (MeshResource.hasStar(headers)) {
            // If-None-Match: * matches any current representation, and only one that exists: this read proved it does
            read.close();
            return MeshResource.notModified(read.version());
        }
        try {
            // always: the write deadline then closes the connection, not only the stream
            read.onWriteDeadline(() -> {
                try {
                    response.reset();
                } catch (RuntimeException e) {
                    lg.debug("closing a response past its write deadline: {}", e.getMessage());
                }
            });
            Object entity;
            MediaType type;
            if (form == BulkRepresentations.Form.ARROW) {
                entity = read.toArrow();   // ArrowStreamBodyWriter (see its note on RestResponse endpoints)
                type = BulkRepresentations.ARROW;
            } else {
                entity = read.toDto();     // released by the end handler when the response completes
                type = MediaType.APPLICATION_JSON_TYPE;
            }
            return MeshResource.typed(RestResponse.ResponseBuilder.ok(entity, type).tag(new EntityTag(read.version()))
                    .header(HttpHeaders.CACHE_CONTROL, DatasetInfoResource.CACHE_CONTROL)
                    .header(HttpHeaders.VARY, MeshResource.VARY).build());
        } catch (RuntimeException | Error e) {
            read.close();
            throw e;
        }
    }

    /**
     * The anonymous switch, the path's ids and the query's {@code errors}, then resolution (the database steps, before
     * any storage read), as {@code info}, the mesh and field values do.
     */
    private ResolvedDataset resolve(String simulationId, String jobIndex, List<FieldError> errors)
            throws DataAccessException, SQLException {
        User caller = callers.optionalLinkedUser(securityIdentity);
        if (caller == null && !anonymousReads) {
            throw new SignInRequiredException(
                    "Sign in with a login linked to a VCell account to read simulation results on this server.");
        }
        DatasetInfoResource.validate(simulationId, jobIndex);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
        }
        return store.resolve(caller, new KeyValue(simulationId), Integer.parseInt(jobIndex));
    }
}
