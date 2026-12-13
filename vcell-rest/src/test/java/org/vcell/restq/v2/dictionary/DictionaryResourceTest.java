package org.vcell.restq.v2.dictionary;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.FormalSpeciesType;
import cbit.vcell.model.ReactionDescription;
import cbit.vcell.model.ReactionQuerySpec;
import cbit.vcell.model.ReactionStepInfo;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.dictionary.DictionaryCompounds;
import org.vcell.api.dto.dictionary.DictionaryEnzymes;
import org.vcell.api.dto.dictionary.DictionaryProteins;
import org.vcell.api.dto.dictionary.ModelReaction;
import org.vcell.api.dto.dictionary.ModelReactions;
import org.vcell.api.dto.dictionary.ReactionSources;
import org.vcell.api.dto.dictionary.SpeciesNameMatches;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.dictionary.DictionarySpeciesMapper;
import org.vcell.api.mapping.dictionary.ModelReactionMapper;
import org.vcell.api.mapping.dictionary.ReactionSourceMapper;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of the dictionary (docs/api-v2-database-families-design.md §2.9, thin v2 of B9, B12, B13, B18):
 * the access matrix, validation, equivalence with the RPC methods (the same server code, called as RPC calls it), the
 * readability filters, and the bounds. Every response is validated against the committed spec, tools/openapi.yaml.
 *
 * <p>Fixtures: three saves of the test BioModel (bob's private one, randomUser's private one, randomUser's public
 * one), a compound, an enzyme and a protein written straight into the dictionary tables, and a binding of the compound
 * to one species of bob's model; all removed after each test. bob's login is linked to {@code vcellNagios}, alice's to
 * {@code Administrator} (in {@code admins}).
 */
@QuarkusTest
public class DictionaryResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User BOB = TestEndpointUtils.vcellNagiosUser;
    static final User OTHER = TestEndpointUtils.randomUser;

    private static final AtomicLong NEXT_KEY = new AtomicLong(9_100_000_000L + (System.currentTimeMillis() % 100_000) * 10_000);
    private static final ObjectMapper JSON = WireJson.MAPPER;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private DatabaseServerImpl db;
    private String tag;
    private KeyValue bobModel, otherPrivate, otherPublic;
    private long compound, enzyme, protein, binding;
    private final List<String[]> written = new ArrayList<>();

    private static boolean previousMongoEnabled;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
        previousMongoEnabled = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
    }

    @AfterAll
    public static void restoreConfig() {
        VCMongoMessage.enabled = previousMongoEnabled;
    }

    @BeforeEach
    public void setUp() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        tag = "dt" + NEXT_KEY.get();
        bobModel = save(BOB, tag + "-bob");
        otherPrivate = save(OTHER, tag + "-other");
        otherPublic = save(OTHER, tag + "-public");
        db.groupSetPublic(OTHER, VersionableType.BioModelMetaData, otherPublic);

        compound = key();
        insert("vc_compound", "id, keggId, formula, casId", compound, "K" + compound, "C10H16N5O13P3", "56-65-5");
        insert("vc_compoundalias", "id, compoundRef, name, preferred", key(), compound, tag + "ATP", "T");
        insert("vc_compoundalias", "id, compoundRef, name, preferred", key(), compound, tag + "Adenosine triphosphate", "F");
        enzyme = key();
        insert("vc_enzyme", "id, ecnumber, reaction, sysname, casid", enzyme, "E" + enzyme, "ATP = ADP", "kinase sys", "9001");
        insert("vc_enzymealias", "id, enzymeRef, name, preferred", key(), enzyme, tag + "hexokinase", "T");
        protein = key();
        insert("vc_protein", "id, swissprotid, organism, accessionnumber, keywords, description, molWeight", protein,
                "P" + protein, "Homo sapiens", "P50053", "Kinase", "Ketohexokinase.", 32713.0);
        insert("vc_proteinalias", "id, proteinRef, name, preferred", key(), protein, tag + "Ketohexokinase", "T");
        binding = key();
        insert("vc_dbspecies", "id, compoundRef", binding, compound);
    }

    @AfterEach
    public void tearDown() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        update("UPDATE vc_species SET dbSpeciesRef = NULL WHERE dbSpeciesRef = ?", binding);
        for (int i = written.size() - 1; i >= 0; i--) {
            update("DELETE FROM " + written.get(i)[0] + " WHERE id = ?", Long.parseLong(written.get(i)[1]));
        }
        written.clear();
        for (Object[] doc : new Object[][]{{BOB, bobModel}, {OTHER, otherPrivate}, {OTHER, otherPublic}}) {
            try {
                db.deleteBioModel((User) doc[0], (KeyValue) doc[1]);
            } catch (DataAccessException e) {
                // left for the database's own cleanup
            }
        }
    }

    // ------------------------------------------------------------------ fixtures

    private static long key() {
        return NEXT_KEY.incrementAndGet();
    }

    private KeyValue save(User owner, String name) throws Exception {
        BioModel bm = TestEndpointUtils.getTestBioModel();
        bm.setName(name);
        String saved = db.saveBioModel(owner, new BigString(XmlHelper.bioModelToXML(bm)), null).toString();
        return XmlHelper.XMLToBioModel(new XMLSource(saved)).getVersion().getVersionKey();
    }

    private void insert(String table, String columns, Object... values) throws Exception {
        String marks = String.join(", ", java.util.Collections.nCopies(values.length, "?"));
        update("INSERT INTO " + table + " (" + columns + ") VALUES (" + marks + ")", values);
        written.add(new String[]{table, values[0].toString()});
    }

    /**
     * Binds the compound to bob's RanC_cyt. Only the tests that need a binding make one: on PostgreSQL a model with a
     * bound species cannot be loaded (DictionaryDbDriver compares UPPER(id) with a number, which only Oracle accepts),
     * so the model endpoint's tests run on unbound models.
     */
    private void bindRanC() throws Exception {
        bindSpecies(bobModel, "RanC_cyt", binding);
    }

    private void bindSpecies(KeyValue bioModel, String speciesContextName, long dbSpecies) throws Exception {
        update("UPDATE vc_species SET dbSpeciesRef = ? WHERE id IN (SELECT sc.speciesRef FROM vc_modelsc sc, vc_biomodel b"
                + " WHERE b.id = ? AND sc.modelRef = b.modelRef AND sc.name = ?)",
                dbSpecies, Long.parseLong(bioModel.toString()), speciesContextName);
    }

    private void update(String sql, Object... values) throws Exception {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                ps.setObject(i + 1, values[i]);
            }
            ps.executeUpdate();
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    /** The reaction ids of a BioModel version, by name. */
    private String reaction(KeyValue bioModel, String name) throws Exception {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("SELECT r.id FROM vc_reactstep r, vc_biomodel b"
                + " WHERE b.id = ? AND r.modelRef = b.modelRef AND r.name = ?")) {
            ps.setLong(1, Long.parseLong(bioModel.toString()));
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "no reaction " + name);
                return rs.getBigDecimal(1).toPlainString();
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    // ------------------------------------------------------------------ callers

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    private RequestSpecification as(Caller caller) throws Exception {
        return switch (caller) {
            case ANONYMOUS -> given().filter(RESPONSES_MATCH_THE_SPEC);
            case UNLINKED_LOGIN -> given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case BOB -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
            case ALICE -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    private static void assertInvalid(Response response, String field, String code) {
        assertProblem(response, 400, ProblemType.VALIDATION_FAILED);
        response.then().body("errors.field", hasItem(field)).body("errors.code", hasItem(code));
    }

    private static <T> T read(Response response, Class<T> type) throws Exception {
        response.then().statusCode(200);
        return JSON.readValue(response.asString(), type);
    }

    /** As RPC calls the server: the caller with its database claims (RpcRestlet's SpecialUser). */
    private static User rpcUser(User user, SpecialUser.SPECIAL_CLAIM... claims) {
        return new SpecialUser(user.getName(), user.getID(), claims);
    }

    // ------------------------------------------------------------------ the access matrix: signed-in only, as RPC

    static Stream<Arguments> everyEndpoint() {
        return Stream.of(
                Arguments.of("/api/v2/dictionary/compounds?pattern=%25a%25"),
                Arguments.of("/api/v2/dictionary/enzymes?pattern=%25a%25"),
                Arguments.of("/api/v2/dictionary/proteins?pattern=%25a%25"),
                Arguments.of("/api/v2/dictionary/species-name-matches?speciesName=%25a%25"),
                Arguments.of("/api/v2/dictionary/reactions?participantName=%25a%25"),
                Arguments.of("/api/v2/dictionary/reaction-sources?reactionId=1"),
                Arguments.of("/api/v2/dictionary/reactions/1/model"));
    }

    @ParameterizedTest
    @MethodSource("everyEndpoint")
    public void anonymousCallersAreRefused(String path) throws Exception {
        assertProblem(as(Caller.ANONYMOUS).get(path), 401, ProblemType.NOT_AUTHENTICATED);
    }

    @ParameterizedTest
    @MethodSource("everyEndpoint")
    public void aLoginWithNoLinkedAccountIsRefused(String path) throws Exception {
        assertProblem(as(Caller.UNLINKED_LOGIN).get(path), 403, ProblemType.ACCOUNT_NOT_LINKED);
    }

    // ------------------------------------------------------------------ B9 a: the dictionary entries

    @Test
    public void compoundSearchEqualsRpcInEveryScope() throws Exception {
        bindRanC();
        int restrict = FormalSpeciesType.COMPOUND_ALIAS | FormalSpeciesType.COMPOUND_KEGGID
                | FormalSpeciesType.COMPOUND_CASID | FormalSpeciesType.COMPOUND_FORMULA;
        String pattern = "%" + tag.toUpperCase() + "ATP%";
        for (String scope : DictionarySpeciesMapper.SCOPES) {
            DictionaryCompounds v2 = read(as(Caller.BOB).queryParam("pattern", pattern).queryParam("scope", scope)
                    .get("/api/v2/dictionary/compounds"), DictionaryCompounds.class);
            DBFormalSpecies[] rpc = db.getDatabaseSpecies(rpcUser(BOB), pattern, DictionarySpeciesMapper.isBound(scope),
                    FormalSpeciesType.compound, restrict, 200, DictionarySpeciesMapper.onlyUser(scope));
            assertNotNull(rpc, scope);
            DBFormalSpecies[] back = DictionarySpeciesMapper.toDomain(v2);
            assertEquals(rpc.length, back.length, scope);
            for (int i = 0; i < rpc.length; i++) {
                assertTrue(rpc[i].compareEqual(back[i]), scope + ": " + rpc[i] + " vs " + back[i]);
                assertEquals(rpc[i].getClass(), back[i].getClass(), scope);
            }
            assertEquals(scope.equals("all") ? null : String.valueOf(binding), v2.items().get(0).bindingId());
            assertFalse(v2.truncated());
        }
    }

    @Test
    public void mineIsOnlyTheCallersOwnBindings() throws Exception {
        bindRanC();
        String pattern = "%" + tag.toUpperCase() + "ATP%";
        // the binding is in bob's model: the administrator's own models have none
        DictionaryCompounds adminMine = read(as(Caller.ALICE).queryParam("pattern", pattern).queryParam("scope", "mine")
                .get("/api/v2/dictionary/compounds"), DictionaryCompounds.class);
        assertTrue(adminMine.items().isEmpty());
        DictionaryCompounds bobMine = read(as(Caller.BOB).queryParam("pattern", pattern).queryParam("scope", "mine")
                .get("/api/v2/dictionary/compounds"), DictionaryCompounds.class);
        assertEquals(1, bobMine.items().size());
    }

    @Test
    public void theLimitCountsNamesAsRpcDoes() throws Exception {
        String pattern = "%" + tag.toUpperCase() + "%";
        DictionaryCompounds v2 = read(as(Caller.BOB).queryParam("pattern", pattern).queryParam("field", "name")
                .queryParam("limit", "1").get("/api/v2/dictionary/compounds"), DictionaryCompounds.class);
        assertTrue(v2.truncated());
        assertEquals(1, v2.items().size());
        assertEquals(1, v2.items().get(0).names().size()); // its second name was past the limit, as in RPC
        DBFormalSpecies[] rpc = db.getDatabaseSpecies(rpcUser(BOB), pattern, false, FormalSpeciesType.compound,
                FormalSpeciesType.COMPOUND_ALIAS, 1, false);
        assertTrue(rpc[0].compareEqual(DictionarySpeciesMapper.toDomain(v2)[0]));
    }

    @Test
    public void enzymeAndProteinSearchesEqualRpc() throws Exception {
        String pattern = "%" + tag.toUpperCase() + "%";
        DictionaryEnzymes enzymes = read(as(Caller.BOB).queryParam("pattern", pattern).get("/api/v2/dictionary/enzymes"),
                DictionaryEnzymes.class);
        DBFormalSpecies[] rpcE = db.getDatabaseSpecies(rpcUser(BOB), pattern, false, FormalSpeciesType.enzyme,
                DictionarySpeciesMapper.restrictSearch(FormalSpeciesType.enzyme,
                        List.copyOf(DictionarySpeciesMapper.ENZYME_FIELDS.keySet())), 200, false);
        assertEquals(1, rpcE.length);
        assertTrue(rpcE[0].compareEqual(DictionarySpeciesMapper.toDomain(enzymes)[0]));
        assertEquals("kinase sys", enzymes.items().get(0).systematicName());

        DictionaryProteins proteins = read(as(Caller.BOB).queryParam("pattern", pattern).queryParam("field", "name")
                .get("/api/v2/dictionary/proteins"), DictionaryProteins.class);
        DBFormalSpecies[] rpcP = db.getDatabaseSpecies(rpcUser(BOB), pattern, false, FormalSpeciesType.protein,
                FormalSpeciesType.PROTEIN_ALIAS, 200, false);
        assertTrue(rpcP[0].compareEqual(DictionarySpeciesMapper.toDomain(proteins)[0]));
        assertEquals(32713.0, proteins.items().get(0).molecularWeight());
    }

    @Test
    public void aSearchOutsideTheChosenFieldsFindsNothing() throws Exception {
        // the pattern is a name, not a formula: negative control for 'field'
        DictionaryCompounds v2 = read(as(Caller.BOB).queryParam("pattern", "%" + tag.toUpperCase() + "ATP%")
                .queryParam("field", "formula").get("/api/v2/dictionary/compounds"), DictionaryCompounds.class);
        assertTrue(v2.items().isEmpty());
    }

    @Test
    public void invalidSpeciesSearchesAreRefused() throws Exception {
        assertInvalid(as(Caller.BOB).get("/api/v2/dictionary/compounds"), "pattern", FieldError.REQUIRED);
        assertInvalid(as(Caller.BOB).queryParam("pattern", "x".repeat(256)).get("/api/v2/dictionary/compounds"),
                "pattern", FieldError.TOO_LONG);
        assertInvalid(as(Caller.BOB).queryParam("pattern", "%a%").queryParam("field", "ec-number")
                .get("/api/v2/dictionary/compounds"), "field", FieldError.INVALID_VALUE);
        assertInvalid(as(Caller.BOB).queryParam("pattern", "%a%").queryParam("scope", "everyone")
                .get("/api/v2/dictionary/enzymes"), "scope", FieldError.INVALID_VALUE);
        // '/' must escape '%', '_' or '/': anything else fails in Oracle (ORA-01424), so it is refused before the query
        assertInvalid(as(Caller.BOB).queryParam("pattern", "%ca/cam%").get("/api/v2/dictionary/compounds"),
                "pattern", FieldError.INVALID_VALUE);
        assertInvalid(as(Caller.BOB).queryParam("pattern", "%atp/").get("/api/v2/dictionary/compounds"),
                "pattern", FieldError.INVALID_VALUE);
        assertInvalid(as(Caller.BOB).queryParam("speciesName", "%ca/cam%").get("/api/v2/dictionary/species-name-matches"),
                "speciesName", FieldError.INVALID_VALUE);
        as(Caller.BOB).queryParam("pattern", "%ca//cam/%/_%").get("/api/v2/dictionary/compounds").then().statusCode(200);
        assertInvalid(as(Caller.BOB).queryParam("pattern", "%a%").queryParam("limit", "0")
                .get("/api/v2/dictionary/proteins"), "limit", FieldError.OUT_OF_RANGE);
        assertInvalid(as(Caller.BOB).queryParam("pattern", "%a%").queryParam("limit", "1001")
                .get("/api/v2/dictionary/proteins"), "limit", FieldError.OUT_OF_RANGE);
        assertInvalid(as(Caller.BOB).queryParam("pattern", "%a%").queryParam("limit", "many")
                .get("/api/v2/dictionary/proteins"), "limit", FieldError.INVALID_VALUE);
    }

    // ------------------------------------------------------------------ B9 b: BioModels by species names

    private SpeciesNameMatches matches(Caller caller, String... names) throws Exception {
        RequestSpecification r = as(caller);
        for (String n : names) {
            r = r.queryParam("speciesName", n);
        }
        return read(r.get("/api/v2/dictionary/species-name-matches"), SpeciesNameMatches.class);
    }

    @Test
    public void speciesNameMatchesListOnlyReadableVersions() throws Exception {
        List<String> ids = matches(Caller.BOB, "%ranc_cyt%").bioModelIds();
        assertTrue(ids.contains(bobModel.toString()));
        assertTrue(ids.contains(otherPublic.toString()));
        assertFalse(ids.contains(otherPrivate.toString()), "randomUser's private version is not bob's to see");
    }

    @Test
    public void speciesNamePatternsIgnoreCaseAndMustAllMatch() throws Exception {
        assertTrue(matches(Caller.BOB, "%RANC_CYT%").bioModelIds().contains(bobModel.toString()));
        assertTrue(matches(Caller.BOB, "%ranc_cyt%", "c/_cyt").bioModelIds().contains(bobModel.toString()));
        assertFalse(matches(Caller.BOB, "%ranc_cyt%", "%" + tag + "nosuchspecies%").bioModelIds().contains(bobModel.toString()));
    }

    @Test
    public void speciesNameMatchesAreBounded() throws Exception {
        SpeciesNameMatches one = read(as(Caller.BOB).queryParam("speciesName", "%ranc_cyt%").queryParam("limit", "1")
                .get("/api/v2/dictionary/species-name-matches"), SpeciesNameMatches.class);
        assertEquals(1, one.bioModelIds().size());
        assertTrue(one.truncated());
        assertInvalid(as(Caller.BOB).get("/api/v2/dictionary/species-name-matches"), "speciesName", FieldError.REQUIRED);
        RequestSpecification many = as(Caller.BOB);
        for (int i = 0; i < 21; i++) {
            many = many.queryParam("speciesName", "%a" + i + "%");
        }
        assertInvalid(many.get("/api/v2/dictionary/species-name-matches"), "speciesName", FieldError.TOO_MANY);
    }

    // ------------------------------------------------------------------ B18: reactions in readable BioModels

    private static List<List<String>> fingerprints(ReactionDescription[] rds) {
        List<List<String>> out = new ArrayList<>();
        for (ReactionDescription rd : rds == null ? new ReactionDescription[0] : rds) {
            List<String> f = new ArrayList<>(Arrays.asList(rd.getReactionName(), String.valueOf(rd.getReactionType()),
                    String.valueOf(rd.getVCellRXID()), String.valueOf(rd.getVCellBioModelID()), String.valueOf(rd.getVCellStructRef())));
            List<String> participants = new ArrayList<>();
            for (int i = 0; i < rd.elementCount(); i++) {
                participants.add(rd.getReactionElement(i).getPreferredName() + "/" + rd.getType(i) + "/" + rd.getStoich(i));
            }
            participants.sort(null); // the query orders reactions, not the participants within one
            f.addAll(participants);
            out.add(f);
        }
        return out;
    }

    @Test
    public void reactionSearchEqualsRpcAndListsOnlyReadableVersions() throws Exception {
        ModelReactions v2 = read(as(Caller.BOB).queryParam("participantName", "%ranc_cyt%")
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        List<String> bioModels = v2.items().stream().map(ModelReaction::bioModelId).distinct().toList();
        assertTrue(bioModels.contains(bobModel.toString()));
        assertTrue(bioModels.contains(otherPublic.toString()));
        assertFalse(bioModels.contains(otherPrivate.toString()));
        assertFalse(v2.truncated());

        ReactionDescription[] rpc = db.getUserReactionDescriptions(rpcUser(BOB), new ReactionQuerySpec("%ranc_cyt%", null));
        assertEquals(fingerprints(rpc), fingerprints(ModelReactionMapper.toDomain(v2)));
    }

    @Test
    public void aFluxReactionHasItsTypeAndParticipants() throws Exception {
        // a flux saved today has a reactant and a product; the legacy 'flux' role (old saves) is the mappers' tests'
        ModelReactions v2 = read(as(Caller.BOB).queryParam("participantName", "%ranc_nuc%")
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        ModelReaction flux = v2.items().stream().filter(r -> r.bioModelId().equals(bobModel.toString())
                && r.name().equals("flux0")).findFirst().orElseThrow();
        assertEquals("flux-reversible", flux.type().value());
        assertEquals(List.of("RanC_cyt/reactant/1", "RanC_nuc/product/1"), flux.participants().stream()
                .map(p -> p.speciesContextName() + "/" + p.role().value() + "/" + p.stoichiometry()).sorted().toList());
    }

    @Test
    public void aSearchByDictionaryEntryFindsTheBoundSpeciesReactions() throws Exception {
        bindRanC();
        ModelReactions v2 = read(as(Caller.BOB).queryParam("reactantDictionaryId", String.valueOf(compound))
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        assertFalse(v2.items().isEmpty());
        assertTrue(v2.items().stream().allMatch(r -> r.bioModelId().equals(bobModel.toString())),
                "only bob's model binds the compound");
        ReactionQuerySpec spec = org.vcell.api.mapping.dictionary.ReactionSearchMapper.toQuerySpec(
                new org.vcell.api.mapping.dictionary.ReactionSearchMapper.ReactionSearch(null, null, null,
                        String.valueOf(compound), null, null, null, null));
        assertEquals(fingerprints(db.getUserReactionDescriptions(rpcUser(BOB), spec)), fingerprints(ModelReactionMapper.toDomain(v2)));
    }

    @Test
    public void anyParticipantByDictionaryEntryEqualsRpc() throws Exception {
        bindRanC();
        ModelReactions v2 = read(as(Caller.BOB).queryParam("participantDictionaryId", String.valueOf(compound))
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        assertFalse(v2.items().isEmpty());
        // the desktop's search: any participant, the entry the species search returned (DBReactionWizardPanel)
        DBFormalSpecies entry = db.getDatabaseSpecies(rpcUser(BOB), "%" + tag.toUpperCase() + "ATP%", false,
                FormalSpeciesType.compound, FormalSpeciesType.COMPOUND_ALIAS, 200, false)[0];
        ReactionDescription[] rpc = db.getUserReactionDescriptions(rpcUser(BOB), new ReactionQuerySpec(null, entry));
        assertEquals(fingerprints(rpc), fingerprints(ModelReactionMapper.toDomain(v2)));
    }

    @Test
    public void anEmptyNameIsNoCriterion() throws Exception {
        // an empty any-participant name does not turn the role search into a mixed one, and matches as absent
        ModelReactions v2 = read(as(Caller.BOB).queryParam("participantName", "").queryParam("productName", "%ran_cyt%")
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        assertTrue(v2.items().stream().anyMatch(r -> r.bioModelId().equals(bobModel.toString()) && r.name().equals("r0")));
    }

    private boolean bobsReactionMatches(String participantName) throws Exception {
        ModelReactions v2 = read(as(Caller.BOB).queryParam("participantName", participantName)
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        return v2.items().stream().anyMatch(r -> r.bioModelId().equals(bobModel.toString()));
    }

    private int compoundsNamed(String pattern) throws Exception {
        return read(as(Caller.BOB).queryParam("pattern", pattern).queryParam("field", "name")
                .get("/api/v2/dictionary/compounds"), DictionaryCompounds.class).items().size();
    }

    /**
     * A name with a quote, '%', '_' and a backslash matches as it always has. The reaction search has no escape
     * character, so on PostgreSQL its default, the backslash, escapes; the dictionary search escapes with '/' only.
     */
    @Test
    public void namesWithQuotesWildcardsAndBackslashesMatchAsBefore() throws Exception {
        String tricky = tag + "q'u%o_t\\e";
        update("UPDATE vc_modelsc SET name = ? WHERE name = 'RanC_cyt'"
                + " AND modelRef = (SELECT modelRef FROM vc_biomodel WHERE id = ?)", tricky, Long.parseLong(bobModel.toString()));
        assertTrue(bobsReactionMatches(tricky.substring(0, tag.length() + 3) + "%"), "the quote");
        assertTrue(bobsReactionMatches(tag + "q'u\\%o%"), "an escaped '%' matches a '%'");
        assertFalse(bobsReactionMatches(tag + "q'u\\_o%"), "an escaped '_' matches only a '_'");
        assertTrue(bobsReactionMatches(tag + "q'u_o%"), "'_' matches any character");
        assertTrue(bobsReactionMatches(tag + "q'u%o_t\\\\e"), "an escaped backslash matches a backslash");
        assertFalse(bobsReactionMatches(tag + "q'u%o_t\\e"), "a backslash escapes the 'e'");
        assertFalse(bobsReactionMatches(tag + "x' OR 'a'='a"), "a quote is part of the name");

        insert("vc_compoundalias", "id, compoundRef, name, preferred", key(), compound, tricky, "F");
        String upper = tag.toUpperCase();
        assertEquals(1, compoundsNamed(upper + "Q'U/%O/_T\\E"), "'/' escapes '%' and '_'; a backslash is itself");
        assertEquals(1, compoundsNamed(upper + "Q'U_O%"));
        assertEquals(0, compoundsNamed(upper + "Q'U/_O%"));
        assertEquals(0, compoundsNamed(upper + "Q'U%O_T\\\\E"), "two backslashes are two characters");
        assertEquals(0, compoundsNamed(upper + "X' OR 'A'='A"));
    }

    @Test
    public void reactionsAreBounded() throws Exception {
        ModelReactions one = read(as(Caller.BOB).queryParam("participantName", "%ranc_cyt%").queryParam("limit", "1")
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        assertEquals(1, one.items().size());
        assertTrue(one.truncated());
        // the reaction cut out of the full result is whole: every participant row of it, none of the next
        ModelReactions all = read(as(Caller.BOB).queryParam("participantName", "%ranc_cyt%")
                .get("/api/v2/dictionary/reactions"), ModelReactions.class);
        assertFalse(all.truncated());
        assertEquals(fingerprints(ModelReactionMapper.toDomain(new ModelReactions(all.items().subList(0, 1), false))),
                fingerprints(ModelReactionMapper.toDomain(one)));
    }

    @Test
    public void invalidReactionSearchesAreRefused() throws Exception {
        assertInvalid(as(Caller.BOB).queryParam("participantName", "%a%").queryParam("productName", "%b%")
                .get("/api/v2/dictionary/reactions"), "participantName", FieldError.INVALID_VALUE);
        assertInvalid(as(Caller.BOB).queryParam("catalystDictionaryId", "1 OR 1=1")
                .get("/api/v2/dictionary/reactions"), "catalystDictionaryId", FieldError.INVALID_ID);
        assertInvalid(as(Caller.BOB).queryParam("limit", "5001").get("/api/v2/dictionary/reactions"),
                "limit", FieldError.OUT_OF_RANGE);
    }

    // ------------------------------------------------------------------ B13: the BioModels that contain reactions

    @Test
    public void reactionSourcesEqualRpcAndLeaveOutUnreadableVersions() throws Exception {
        String own = reaction(bobModel, "r0"), hidden = reaction(otherPrivate, "r0"), shown = reaction(otherPublic, "r0");
        ReactionSources v2 = read(as(Caller.BOB).queryParam("reactionId", own).queryParam("reactionId", hidden)
                .queryParam("reactionId", shown).get("/api/v2/dictionary/reaction-sources"), ReactionSources.class);
        List<String> ids = v2.items().stream().map(s -> s.reactionId()).toList();
        assertTrue(ids.contains(own));
        assertTrue(ids.contains(shown));
        assertFalse(ids.contains(hidden));

        ReactionStepInfo[] rpc = db.getReactionStepInfos(rpcUser(BOB), new KeyValue[]{new KeyValue(own),
                new KeyValue(hidden), new KeyValue(shown)});
        ReactionStepInfo[] back = ReactionSourceMapper.toDomain(v2);
        assertEquals(rpc.length, back.length);
        for (int i = 0; i < rpc.length; i++) {
            assertEquals(rpc[i].getReactionKey(), back[i].getReactionKey());
            assertEquals(rpc[i].getBioModelName(), back[i].getBioModelName());
            assertEquals(rpc[i].getOwner(), back[i].getOwner());
            assertEquals(rpc[i].getStructType(), back[i].getStructType());
            assertEquals(rpc[i].getBioModelVersionDate().toString(), back[i].getBioModelVersionDate().toString());
        }
    }

    @Test
    public void invalidReactionSourcesAreRefused() throws Exception {
        assertInvalid(as(Caller.BOB).get("/api/v2/dictionary/reaction-sources"), "reactionId", FieldError.REQUIRED);
        assertInvalid(as(Caller.BOB).queryParam("reactionId", "r0").get("/api/v2/dictionary/reaction-sources"),
                "reactionId", FieldError.INVALID_ID);
        RequestSpecification many = as(Caller.BOB);
        for (int i = 1; i <= 201; i++) {
            many = many.queryParam("reactionId", String.valueOf(i));
        }
        assertInvalid(many.get("/api/v2/dictionary/reaction-sources"), "reactionId", FieldError.TOO_MANY);
    }

    // ------------------------------------------------------------------ B12: a reaction's model

    private static String modelPath(String reactionId) {
        return "/api/v2/dictionary/reactions/" + reactionId + "/model";
    }

    @Test
    public void theOwnerReadsTheModelAsRpcReturnsIt() throws Exception {
        String own = reaction(bobModel, "r0");
        Response r = as(Caller.BOB).get(modelPath(own));
        r.then().statusCode(200).contentType("application/xml");
        assertEquals(db.getReactionStepAsModel(rpcUser(BOB), new KeyValue(own)), r.asString());
    }

    @Test
    public void aPublicBioModelsReactionIsReadableByReach() throws Exception {
        String shown = reaction(otherPublic, "r0");
        // the model row itself stays private to its owner: publishing a BioModel does not change it
        as(Caller.BOB).get(modelPath(shown)).then().statusCode(200);
    }

    @Test
    public void anUnreadableOrUnknownReactionIsNotFound() throws Exception {
        assertProblem(as(Caller.BOB).get(modelPath(reaction(otherPrivate, "r0"))), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.BOB).get(modelPath("999999999999")), 404, ProblemType.NOT_FOUND);
        assertInvalid(as(Caller.BOB).get(modelPath("r0")), "reactionId", FieldError.INVALID_ID);
    }

    @Test
    public void anAdministratorReadsAnyReactionsModel() throws Exception {
        as(Caller.ALICE).get(modelPath(reaction(otherPrivate, "r0"))).then().statusCode(200);
    }

    @Test
    public void theModelHoldsTheReaction() throws Exception {
        String xml = as(Caller.BOB).get(modelPath(reaction(bobModel, "flux0"))).then().statusCode(200).extract().asString();
        assertTrue(xml.contains("flux0"), xml.substring(0, Math.min(200, xml.length())));
    }
}
