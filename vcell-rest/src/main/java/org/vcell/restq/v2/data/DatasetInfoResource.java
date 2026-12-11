package org.vcell.restq.v2.data;

import java.sql.SQLException;
import java.util.List;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.PermitAll;
import jakarta.enterprise.event.Observes;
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
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.simulations.SimulationIds;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.SignInRequiredException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * {@code GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info} (docs/api-v2-dataset-metadata-design.md
 * §2.1 #1, build step 6): the metadata of one dataset, one job of a simulation's results, in one read (RPC D1, D2, D3,
 * D14 and D24). The work is {@link SimulationDataStore}'s (step 5): this class validates the path, resolves the caller,
 * and answers {@code ETag} revalidation.
 *
 * <p>Access (§2.5; the access-matrix test is {@code DatasetInfoResourceTest}): whoever can reach the named simulation
 * ({@code AccessPolicy.canReadResults}, style §10.4 with DM-3): its owner, administrators (DM-14), members of a group a
 * linking document is shared with, and anyone, anonymous included, when a public document links it or a same-owner
 * child of it. Anyone else gets 404 {@code not-found}, as for a simulation that does not exist. A login with no linked
 * VCell account reads as anonymous (DM-15). Anonymous reads are switched by {@code vcell.api.data.anonymous} (DM-22),
 * <b>on by default</b> (the lead architect, 2026-12-01: anonymous reads of public datasets are allowed). A deployment can
 * turn it off ({@code VCELL_API_DATA_ANONYMOUS=false}); an anonymous caller and an unlinked login then get
 * {@code 401 not-authenticated} with {@code WWW-Authenticate: Bearer}, before the path is validated or anything is read.
 * Its value is logged once at startup.
 *
 * <p>Caching (§4.2, DM-13): the strong {@code ETag} is the {@code resultsVersion}; every answer carries
 * {@code Cache-Control: private, no-cache}, so a cache must revalidate, and revalidation runs the access check again:
 * {@code AccessPolicy}'s decision, which it caches for 60 s per caller and simulation, so a revoked share or an unpublished
 * document stops being served within a minute, not instantly. A matching {@code If-None-Match} answers {@code 304} after the database steps and a few {@code stat}s, without reading
 * the results' metadata.
 */
@Path(ApiV2.PATH + "/data/simulations/{simulationId}/jobs/{jobIndex}/info")
@Tag(name = ApiV2.TAG_SIMULATION_DATA, description = "Simulation data: the results of simulation runs.")
@PermitAll
public class DatasetInfoResource {

    /**
     * The {@code 404 no-results} text of every job data operation (DM-8; CD-1, lead architect 2026-12-10): it also
     * answers a running job whose results file is still being written, so it can turn into results while a run is
     * active.
     */
    public static final String NO_RESULTS = "Problem no-results: the simulation has no results for this job yet (it "
            + "has not run, or has written nothing readable yet). While a run of the simulation is active this can "
            + "turn into results: ask again later; it does not mean the run failed.";


    private static final Logger lg = LogManager.getLogger(DatasetInfoResource.class);

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    /** The {@code Cache-Control} of every answer (DM-13): any cache may keep it, but must revalidate first. */
    static final String CACHE_CONTROL = "private, no-cache";

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    SimulationDataStore store;

    /** The setting that lets anonymous callers read public datasets (DM-22). */
    static final String ANONYMOUS_SETTING = "vcell.api.data.anonymous";

    /** Whether anonymous callers may read public datasets (DM-22): on unless a deployment turns it off. */
    @ConfigProperty(name = ANONYMOUS_SETTING, defaultValue = "true")
    boolean anonymousReads;

    /** Logs the anonymous switch once, at startup, so a deployment's setting is visible in its log. */
    void logAnonymousSwitch(@Observes StartupEvent event) {
        lg.info("anonymous dataset reads: {} ({})", anonymousReads ? "enabled" : "disabled", ANONYMOUS_SETTING);
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    // optional sign-in (security: [{openId: []}, {}]): generated clients send a token when they have one, so an owner
    // reads their own private results, and anonymous callers are still allowed
    @SecurityRequirementsSet(@SecurityRequirement(name = "openId"))
    @SecurityRequirementsSet
    @Operation(operationId = "getDatasetInfo", summary = "Get the metadata of one job's results",
            description = "Returns the metadata of the results of one job of a simulation (one point of its parameter "
                    + "scan): the saved times, the variables and the functions stored with the results, and which other "
                    + "outputs exist. The simulation may be the one whose results are wanted or the one that holds them "
                    + "(a simulation saved as equivalent to an earlier one reads that one's results until it is run "
                    + "itself). Readable by whoever can read a document version that links the simulation, or a "
                    + "simulation of the same owner that inherits its results: its owner, administrators, members of a "
                    + "group such a document is shared with, and anyone, without signing in, when such a document is "
                    + "public (on servers that allow anonymous data reads). A login with no linked VCell account is "
                    + "treated as anonymous. Anyone else gets 404 (not-found), as for a simulation that does not exist. "
                    + "The response's ETag is its resultsVersion; send it back in If-None-Match to get 304 while the "
                    + "results have not changed (a running simulation's results change with every saved time).")
    @Parameter(name = "simulationId", description = "The simulation.",
            schema = @Schema(type = SchemaType.STRING, example = "301234567"))
    @Parameter(name = SimulationIds.JOB_INDEX, description = "The job's index, from 0: its parameter scan point.",
            schema = @Schema(type = SchemaType.STRING, example = "0"))
    @APIResponse(responseCode = "200", description = "The dataset's metadata.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The results' version (resultsVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))},
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = DatasetInfo.class)))
    @APIResponse(responseCode = "304", description = "Not modified: If-None-Match names the results' current version.",
            headers = {
                    @Header(name = HttpHeaders.ETAG, description = "The results' version (resultsVersion), quoted.",
                            schema = @Schema(type = SchemaType.STRING)),
                    @Header(name = HttpHeaders.CACHE_CONTROL, description = "private, no-cache: revalidate before reuse.",
                            schema = @Schema(type = SchemaType.STRING))})
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the simulation id is not a number, or "
            + "the job index not a non-negative whole number (errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: a token was sent but is invalid or "
            + "expired, or this server does not allow anonymous data reads and the caller is anonymous or its login "
            + "has no linked VCell account (signing in again does not help such a login).",
            headers = @Header(name = "WWW-Authenticate", description = "Bearer", schema = @Schema(type = SchemaType.STRING)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem forbidden: a token was sent for a login linked to more "
            + "than one VCell account. (A login with no linked account reads as anonymous.)",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such simulation, not one the caller can "
            + "read, or no such job index. " + DatasetInfoResource.NO_RESULTS,
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "503", description = "Problem service-unavailable: simulation storage did not answer "
            + "in time, or is busy. Retry after the Retry-After header's seconds.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.",
                    schema = @Schema(type = SchemaType.INTEGER)),
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<DatasetInfo> getDatasetInfo(@PathParam("simulationId") String simulationId,
                                                    @PathParam(SimulationIds.JOB_INDEX) String jobIndex,
                                                    @Parameter(description = "The ETag of a copy the caller already "
                                                            + "has; 304 if the results have not changed since.",
                                                            example = "\"4f9c2a17e0b3d685\"")
                                                    @HeaderParam(HttpHeaders.IF_NONE_MATCH) String ifNoneMatch,
                                                    @Context HttpHeaders headers)
            throws DataAccessException, SQLException {
        User caller = callers.optionalLinkedUser(securityIdentity);
        if (caller == null && !anonymousReads) {
            // DM-22: until D-20's limits exist, production serves data to signed-in users only
            throw new SignInRequiredException(
                    "Sign in with a login linked to a VCell account to read simulation results on this server.");
        }
        validate(simulationId, jobIndex);
        ResolvedDataset dataset = store.resolve(caller, new KeyValue(simulationId), Integer.parseInt(jobIndex));
        return answer(store, dataset, headers);
    }

    /**
     * The {@code info} of a resolved dataset (a simulation's job, or field data, {@link FieldDataDatasetResource}):
     * {@code 304} when an {@code If-None-Match} line names its {@code resultsVersion}, else the metadata, with
     * {@code ETag} and {@code Cache-Control}.
     */
    static RestResponse<DatasetInfo> answer(SimulationDataStore store, ResolvedDataset dataset, HttpHeaders headers)
            throws DataAccessException {
        // every If-None-Match line, not only the first (the parameter above documents the header)
        List<String> conditions = headers.getRequestHeader(HttpHeaders.IF_NONE_MATCH);
        if (conditions != null && !conditions.isEmpty()) {
            String version = store.resultsVersion(dataset);
            if (conditions.stream().anyMatch(c -> matches(c, version))) {
                return RestResponse.ResponseBuilder.<DatasetInfo>create(RestResponse.Status.NOT_MODIFIED)
                        .tag(new EntityTag(version)).header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL).build();
            }
        }
        DatasetInfo info = store.datasetInfo(dataset);
        return RestResponse.ResponseBuilder.ok(info, MediaType.APPLICATION_JSON_TYPE)
                .tag(new EntityTag(info.resultsVersion())).header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL).build();
    }

    /** §2.4: a simulation id is a database key, a job index a non-negative {@code int}; else {@code 400 invalid-id}. */
    static void validate(String simulationId, String jobIndex) {
        List<FieldError> errors = SimulationIds.validate("simulationId", simulationId, SimulationIds.JOB_INDEX, jobIndex);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "An id in the path is not valid.", errors);
        }
    }

    /**
     * Whether {@code If-None-Match} names {@code version} (RFC 9110 §13.1.2: a list of entity tags, compared weakly, or
     * {@code *}, which any current representation matches).
     */
    static boolean matches(String ifNoneMatch, String version) {
        String quoted = "\"" + version + "\"";
        for (String part : ifNoneMatch.split(",")) {
            String tag = part.trim();
            if (tag.equals("*")) {
                return true;
            }
            if (tag.startsWith("W/")) {
                tag = tag.substring(2);
            }
            if (tag.equals(quoted)) {
                return true;
            }
        }
        return false;
    }
}
