package org.vcell.restq.v2.dictionary;

import java.nio.charset.StandardCharsets;
import java.util.List;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.StreamingOutput;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;
import org.vcell.api.mapping.dictionary.ReactionSearchMapper.ReactionSearch;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;
import org.vcell.restq.v2.Transitional;

/**
 * The reaction half of the dictionary, thin v2 of the RPC methods {@code getUserReactionDescriptions} (B18),
 * {@code getReactionStepInfos} (B13) and {@code getReactionStepAsModel} (B12) (docs/api-v2-database-families-design.md
 * §2.9): the reaction wizard's search of reactions saved in readable BioModels, the BioModel versions behind one
 * result, and the model a chosen reaction is copied from ({@code DBReactionWizardPanel}). The rules and the work are
 * in {@link DictionaryService}; the tests are {@code DictionaryResourceTest}.
 */
@Path(ApiV2.PATH + "/dictionary")
@Tag(name = ApiV2.TAG_DICTIONARY, description = ApiV2.TAG_DICTIONARY_DESCRIPTION)
public class DictionaryReactionsResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    DictionaryService dictionaryService;

    @GET
    @Path("/reactions")
    @Authenticated
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listModelReactions",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Search reactions in saved models",
            description = Transitional.PORT_OF + "RPC B18 `getUserReactionDescriptions`" + Transitional.NOT_FINAL
                    + "Searches the reactions saved in BioModel versions the caller can read (their own, shared "
                    + "with them, or public): one item per reaction and version, by reaction id. A search names "
                    + "species either for any participant ('participantName', 'participantDictionaryId') or by role "
                    + "(reactant or flux, catalyst, product), not both; within a role a name and an entry match "
                    + "either, and roles must all match. A search that names nothing returns every readable reaction, "
                    + "up to 'limit'. Administrators search as users do. " + "Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "The reactions found.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.dictionary.ModelReactions.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming each invalid "
            + "parameter: a name (too-long), a dictionary id (invalid-id), 'participantName' or "
            + "'participantDictionaryId' (invalid-value: given with a role), 'limit' (invalid-value, out-of-range).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public org.vcell.api.dto.dictionary.ModelReactions listModelReactions(
            @Parameter(description = "Any participant's name pattern. " + "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 255))
            @QueryParam("participantName") String participantName,
            @Parameter(description = "Any participant's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.",
                    schema = @Schema(type = SchemaType.STRING, example = "1004"))
            @QueryParam("participantDictionaryId") String participantDictionaryId,
            @Parameter(description = "A reactant's (or a flux's) name pattern. " + "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 255))
            @QueryParam("reactantName") String reactantName,
            @Parameter(description = "A reactant's (or a flux's) dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.",
                    schema = @Schema(type = SchemaType.STRING, example = "1004"))
            @QueryParam("reactantDictionaryId") String reactantDictionaryId,
            @Parameter(description = "A catalyst's name pattern. " + "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 255))
            @QueryParam("catalystName") String catalystName,
            @Parameter(description = "A catalyst's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.",
                    schema = @Schema(type = SchemaType.STRING, example = "1004"))
            @QueryParam("catalystDictionaryId") String catalystDictionaryId,
            @Parameter(description = "A product's name pattern. " + "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters and '_' any one character. There is no escape character: every other character, '/' included, is literal.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 255))
            @QueryParam("productName") String productName,
            @Parameter(description = "A product's dictionary entry: a compound, enzyme or protein id, matched against the species bound to it.",
                    schema = @Schema(type = SchemaType.STRING, example = "1004"))
            @QueryParam("productDictionaryId") String productDictionaryId,
            @Parameter(description = "At most this many reactions, from 1 to 5000; default 1000.",
                    schema = @Schema(type = SchemaType.INTEGER, format = "int32", minimum = "1", maximum = "5000",
                            defaultValue = "1000"))
            @QueryParam("limit") String limit) throws DataAccessException {
        ReactionSearch search = new ReactionSearch(participantName, participantDictionaryId, reactantName,
                reactantDictionaryId, catalystName, catalystDictionaryId, productName, productDictionaryId);
        return dictionaryService.reactions(callers.requireLinkedUser(securityIdentity), search, limit);
    }

    @GET
    @Path("/reaction-sources")
    @Authenticated
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listReactionSources",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "List BioModels containing reactions",
            description = Transitional.PORT_OF + "RPC B13 `getReactionStepInfos`" + Transitional.NOT_FINAL
                    + "For each given reaction, the BioModel versions the caller can read that contain it: the "
                    + "reaction's name and structure type, and the version's name, owner and save day. A reaction no "
                    + "readable version contains, or that does not exist, is left out. " + "Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "The versions that contain the reactions.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.dictionary.ReactionSources.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming 'reactionId' "
            + "(required, too-many, invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public org.vcell.api.dto.dictionary.ReactionSources listReactionSources(
            @Parameter(required = true, description = "A reaction id, repeated, 1 to 200.",
                    schema = @Schema(type = SchemaType.ARRAY, implementation = String.class))
            @QueryParam("reactionId") List<String> reactionId) throws DataAccessException {
        return dictionaryService.reactionSources(callers.requireLinkedUser(securityIdentity), reactionId);
    }

    @GET
    @Path("/reactions/{reactionId}/model")
    @Authenticated
    @Produces(MediaType.APPLICATION_XML)
    @NoCache
    @Operation(operationId = "getModelReactionModelVcml",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Get a reaction's model as VCML",
            description = Transitional.PORT_OF + "RPC B12 `getReactionStepAsModel`" + Transitional.NOT_FINAL
                    + "Returns, as a VCML <Model> element, the whole physiology (species, structures and "
                    + "reactions) of the BioModel that contains the reaction, so a client can copy the reaction with "
                    + "its kinetics. Readable when the caller can read a BioModel version that contains it (its owner, "
                    + "members of the group it is shared with, anyone when it is public, administrators); anyone else "
                    + "gets 404 (not-found), as for a reaction that does not exist. " + "Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @Parameter(name = "reactionId", description = "The reaction.",
            schema = @Schema(type = SchemaType.STRING, example = "91347998"))
    @APIResponse(responseCode = "200", description = "The physiology, as VCML.",
            content = @Content(mediaType = MediaType.APPLICATION_XML, schema = @Schema(type = SchemaType.STRING)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed: the reaction id is not a number "
            + "(errors[] code invalid-id).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "404", description = "Problem not-found: no such reaction, or not one the caller can read.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public RestResponse<StreamingOutput> getModelReactionModelVcml(@PathParam("reactionId") String reactionId)
            throws DataAccessException {
        // a VCML document, served as the RPC method returns it: a body with no Java structure (as a stored file)
        byte[] vcml = dictionaryService.reactionModelVcml(callers.requireLinkedUser(securityIdentity), reactionId)
                .getBytes(StandardCharsets.UTF_8);
        StreamingOutput body = out -> out.write(vcml);
        return RestResponse.ResponseBuilder.ok(body, MediaType.APPLICATION_XML_TYPE.withCharset("UTF-8")).build();
    }
}
