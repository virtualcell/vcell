package org.vcell.restq.v2.dictionary;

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
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.resteasy.reactive.NoCache;
import org.vcell.api.dto.problem.Problem;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.auth.Callers;
import org.vcell.util.DataAccessException;
import org.eclipse.microprofile.openapi.annotations.extensions.Extension;
import org.vcell.restq.v2.Transitional;

/**
 * The species half of the dictionary, thin v2 of the RPC method {@code getDatabaseSpecies} (B9;
 * docs/api-v2-database-families-design.md §2.9): searches of the reference compounds, enzymes and proteins (the
 * reaction wizard's species search, {@code SpeciesQueryPanel}), and the species-name search of BioModels (the
 * species box that filters the desktop's BioModel list, {@code DatabaseSearchPanel}). The rules and the work are in
 * {@link DictionaryService}; the tests are {@code DictionaryResourceTest}.
 */
@Path(ApiV2.PATH + "/dictionary")
@Tag(name = ApiV2.TAG_DICTIONARY, description = ApiV2.TAG_DICTIONARY_DESCRIPTION)
public class DictionarySpeciesResource {

    private static final String PROBLEM = Problem.MEDIA_TYPE;

    @Inject
    SecurityIdentity securityIdentity;

    @Inject
    Callers callers;

    @Inject
    DictionaryService dictionaryService;

    @GET
    @Path("/compounds")
    @Authenticated
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listDictionaryCompounds",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Search the dictionary's compounds",
            description = Transitional.PORT_OF + "RPC B9 `getDatabaseSpecies` (compounds)" + Transitional.NOT_FINAL
                    + "Searches the reference dictionary's compounds whose chosen fields match a name pattern. "
                    + "'scope' chooses the entries: 'all' (default), 'bound' (only entries linked to a species in "
                    + "some saved model; each item then carries its 'bindingId'), or 'mine' (only entries linked in "
                    + "the caller's own models). Results come in the order of their entry ids. The search reads at "
                    + "most 'limit' names, and an entry has one or more, so when 'truncated' is true the last entry "
                    + "may lack some of its names and more may match. " + "Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "The compounds found.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.dictionary.DictionaryCompounds.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming each invalid "
            + "parameter: 'pattern' (required, too-long, invalid-value: a '/' not before '%', '_' or '/'), 'field' or 'scope' (invalid-value), 'limit' (invalid-value, "
            + "out-of-range).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public org.vcell.api.dto.dictionary.DictionaryCompounds listDictionaryCompounds(
            @Parameter(required = true, description = "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 255, example = "%atp%"))
            @QueryParam("pattern") String pattern,
            @Parameter(description = "The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'kegg-id', 'cas-id', 'formula'.",
                    schema = @Schema(type = SchemaType.ARRAY, implementation = String.class))
            @QueryParam("field") List<String> field,
            @Parameter(description = "Which entries: 'all' (default), 'bound' or 'mine'.",
                    schema = @Schema(type = SchemaType.STRING, enumeration = {"all", "bound", "mine"}, defaultValue = "all"))
            @QueryParam("scope") String scope,
            @Parameter(description = "At most this many names are read, from 1 to 1000; default 200.",
                    schema = @Schema(type = SchemaType.INTEGER, format = "int32", minimum = "1", maximum = "1000",
                            defaultValue = "200"))
            @QueryParam("limit") String limit) throws DataAccessException {
        return dictionaryService.compounds(callers.requireLinkedUser(securityIdentity), pattern, field, scope, limit);
    }

    @GET
    @Path("/enzymes")
    @Authenticated
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listDictionaryEnzymes",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Search the dictionary's enzymes",
            description = Transitional.PORT_OF + "RPC B9 `getDatabaseSpecies` (enzymes)" + Transitional.NOT_FINAL
                    + "Searches the reference dictionary's enzymes whose chosen fields match a name pattern. "
                    + "'scope' chooses the entries: 'all' (default), 'bound' (only entries linked to a species in "
                    + "some saved model; each item then carries its 'bindingId'), or 'mine' (only entries linked in "
                    + "the caller's own models). Results come in the order of their entry ids. The search reads at "
                    + "most 'limit' names, and an entry has one or more, so when 'truncated' is true the last entry "
                    + "may lack some of its names and more may match. " + "Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "The enzymes found.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.dictionary.DictionaryEnzymes.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming each invalid "
            + "parameter: 'pattern' (required, too-long, invalid-value: a '/' not before '%', '_' or '/'), 'field' or 'scope' (invalid-value), 'limit' (invalid-value, "
            + "out-of-range).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public org.vcell.api.dto.dictionary.DictionaryEnzymes listDictionaryEnzymes(
            @Parameter(required = true, description = "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 255, example = "%kinase%"))
            @QueryParam("pattern") String pattern,
            @Parameter(description = "The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'ec-number', 'systematic-name', 'reaction', 'cas-id'.",
                    schema = @Schema(type = SchemaType.ARRAY, implementation = String.class))
            @QueryParam("field") List<String> field,
            @Parameter(description = "Which entries: 'all' (default), 'bound' or 'mine'.",
                    schema = @Schema(type = SchemaType.STRING, enumeration = {"all", "bound", "mine"}, defaultValue = "all"))
            @QueryParam("scope") String scope,
            @Parameter(description = "At most this many names are read, from 1 to 1000; default 200.",
                    schema = @Schema(type = SchemaType.INTEGER, format = "int32", minimum = "1", maximum = "1000",
                            defaultValue = "200"))
            @QueryParam("limit") String limit) throws DataAccessException {
        return dictionaryService.enzymes(callers.requireLinkedUser(securityIdentity), pattern, field, scope, limit);
    }

    @GET
    @Path("/proteins")
    @Authenticated
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listDictionaryProteins",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Search the dictionary's proteins",
            description = Transitional.PORT_OF + "RPC B9 `getDatabaseSpecies` (proteins)" + Transitional.NOT_FINAL
                    + "Searches the reference dictionary's proteins whose chosen fields match a name pattern. "
                    + "'scope' chooses the entries: 'all' (default), 'bound' (only entries linked to a species in "
                    + "some saved model; each item then carries its 'bindingId'), or 'mine' (only entries linked in "
                    + "the caller's own models). Results come in the order of their entry ids. The search reads at "
                    + "most 'limit' names, and an entry has one or more, so when 'truncated' is true the last entry "
                    + "may lack some of its names and more may match. " + "Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "The proteins found.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.dictionary.DictionaryProteins.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming each invalid "
            + "parameter: 'pattern' (required, too-long, invalid-value: a '/' not before '%', '_' or '/'), 'field' or 'scope' (invalid-value), 'limit' (invalid-value, "
            + "out-of-range).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public org.vcell.api.dto.dictionary.DictionaryProteins listDictionaryProteins(
            @Parameter(required = true, description = "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.",
                    schema = @Schema(type = SchemaType.STRING, maxLength = 255, example = "%actin%"))
            @QueryParam("pattern") String pattern,
            @Parameter(description = "The fields to match, repeated (field=name&field=formula); default all. One of: 'name', 'organism', 'accession', 'swiss-prot-id', 'keyword', 'description'.",
                    schema = @Schema(type = SchemaType.ARRAY, implementation = String.class))
            @QueryParam("field") List<String> field,
            @Parameter(description = "Which entries: 'all' (default), 'bound' or 'mine'.",
                    schema = @Schema(type = SchemaType.STRING, enumeration = {"all", "bound", "mine"}, defaultValue = "all"))
            @QueryParam("scope") String scope,
            @Parameter(description = "At most this many names are read, from 1 to 1000; default 200.",
                    schema = @Schema(type = SchemaType.INTEGER, format = "int32", minimum = "1", maximum = "1000",
                            defaultValue = "200"))
            @QueryParam("limit") String limit) throws DataAccessException {
        return dictionaryService.proteins(callers.requireLinkedUser(securityIdentity), pattern, field, scope, limit);
    }

    @GET
    @Path("/species-name-matches")
    @Authenticated
    @Produces(MediaType.APPLICATION_JSON)
    @NoCache
    @Operation(operationId = "listSpeciesNameMatches",
            extensions = @Extension(name = Transitional.EXTENSION, value = "true", parseValue = true),
            summary = "Find BioModels by species names",
            description = Transitional.PORT_OF + "RPC B9 `speciesMatchSearch`" + Transitional.NOT_FINAL
                    + "Returns the BioModel versions the caller can read (their own, shared with them, or public) "
                    + "that have, for every 'speciesName' pattern, a species whose name matches it, newest first, at "
                    + "most 'limit'. " + "Requires a signed-in user with a linked VCell account: anonymous callers get 401 (not-authenticated), a login with no linked account 403 (account-not-linked).")
    @APIResponse(responseCode = "200", description = "The matching BioModel versions.",
            content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = org.vcell.api.dto.dictionary.SpeciesNameMatches.class)))
    @APIResponse(responseCode = "400", description = "Problem validation-failed, with errors[] naming each invalid "
            + "parameter: 'speciesName' (required, too-many, too-long, invalid-value: a '/' not before '%', '_' or '/'), 'limit' (invalid-value, out-of-range).",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "401", description = "Problem not-authenticated: no valid sign-in.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "403", description = "Problem account-not-linked: the login has no linked VCell account; "
            + "or forbidden: the login is linked to more than one VCell account.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    @APIResponse(responseCode = "500", description = "Problem internal-error: unexpected server error.",
            content = @Content(mediaType = PROBLEM, schema = @Schema(implementation = Problem.class)))
    public org.vcell.api.dto.dictionary.SpeciesNameMatches listSpeciesNameMatches(
            @Parameter(required = true, description = "A species name pattern, repeated, 1 to 20; every one must match "
                    + "a species of the BioModel. " + "A name pattern in SQL LIKE syntax, compared without regard to case: '%' matches any run of characters, '_' any one character, and '/' makes the next character literal ('/%' is a percent sign, '//' a slash; any other character after '/' is refused). The desktop turns a typed '*' into '%' and searches for the text anywhere when it has no wildcard.",
                    schema = @Schema(type = SchemaType.ARRAY, implementation = String.class))
            @QueryParam("speciesName") List<String> speciesName,
            @Parameter(description = "At most this many versions, from 1 to 10000; default 1000.",
                    schema = @Schema(type = SchemaType.INTEGER, format = "int32", minimum = "1", maximum = "10000",
                            defaultValue = "1000"))
            @QueryParam("limit") String limit) throws DataAccessException {
        return dictionaryService.speciesNameMatches(callers.requireLinkedUser(securityIdentity), speciesName, limit);
    }
}
