package org.vcell.restq.v2.documents;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.stream.Stream;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.BigString;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of v2 curation (docs/api-v2-database-families-design.md §2.1 #9-#12; style §3.1): the access matrix
 * (§2.5 rows "get curation" and "replace curation"), the transition table (§2.7), the cached VCML row (deleted by an
 * archive in the same transaction, rebuilt on the next read; docs/database-design-patterns.md "Cached VCML"),
 * equivalence with RPC {@code curate(ARCHIVE)} (§5.2), and the error cases with their problem types. Every response is
 * validated against the committed spec, tools/openapi.yaml.
 *
 * <p>Users: bob's login is linked to {@code vcellNagios} (no special claims), alice's to {@code Administrator} (in the
 * database's {@code admins} and {@code publicationEditors}). The other owner, {@code randomUser}, has no login.
 */
@QuarkusTest
public class CurationStatusResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User ADMIN = TestEndpointUtils.administratorUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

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

    /** Also before: a mapping or model left by another test class would change what these see. */
    @BeforeEach
    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ callers and fixtures

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    /** Whose document, and how it is shared: bob's (vcellNagios) own private one, or randomUser's. */
    enum Sharing { OWN_PRIVATE, OTHER_PRIVATE, OTHER_SHARED_WITH_BOB, OTHER_PUBLIC }

    enum Kind {
        BIOMODEL("biomodels", VersionableType.BioModelMetaData, "vc_biomodel", "vc_biomodelxml", "biomodelref"),
        MATHMODEL("mathmodels", VersionableType.MathModelMetaData, "vc_mathmodel", "vc_mathmodelxml", "mathmodelref");

        final String collection;
        final VersionableType type;
        final String table;
        final String xmlTable;
        final String xmlRef;

        Kind(String collection, VersionableType type, String table, String xmlTable, String xmlRef) {
            this.collection = collection;
            this.type = type;
            this.table = table;
            this.xmlTable = xmlTable;
            this.xmlRef = xmlRef;
        }

        String path(Object id) {
            return "/api/v2/" + collection + "/" + id + "/curation-status";
        }
    }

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

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    /** A saved version owned by {@code owner}, current and private, with its cached VCML row. */
    private KeyValue document(Kind kind, User owner) throws Exception {
        KeyValue key;
        String name = "CurationStatus " + System.nanoTime();   // an owner's documents need distinct names
        if (kind == Kind.BIOMODEL) {
            BioModel model = TestEndpointUtils.getTestBioModel();
            model.setName(name);
            BioModel saved = bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null);
            key = saved.getVersion().getVersionKey();
        } else {
            MathModel model = TestEndpointUtils.getTestMathModel();
            model.setName(name);
            MathModel saved = XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(owner,
                    new BigString(XmlHelper.mathModelToXML(model)), null).toString()));
            key = saved.getVersion().getVersionKey();
        }
        readVcml(kind, owner, key); // makes sure the cached row exists, whichever way the save wrote it
        assertEquals(1, cachedVcmlRows(kind, key), "fixture: the cached VCML row exists");
        assertEquals(VersionFlag.Current.getIntValue(), versionFlag(kind, key), "fixture: a new version is current");
        return key;
    }

    private KeyValue document(Kind kind, Sharing sharing) throws Exception {
        User owner = sharing == Sharing.OWN_PRIVATE ? NAGIOS : OTHER_OWNER;
        KeyValue key = document(kind, owner);
        switch (sharing) {
            case OTHER_SHARED_WITH_BOB -> databaseServer().groupAddUser(owner, kind.type, key, NAGIOS.getName(), false);
            case OTHER_PUBLIC -> databaseServer().groupSetPublic(owner, kind.type, key);
            default -> { }
        }
        return key;
    }

    /** Reads the VCML as the desktop does (RPC getBioModelXML / getMathModelXML), which rebuilds a missing cache row. */
    private String readVcml(Kind kind, User user, KeyValue key) throws Exception {
        BigString xml = kind == Kind.BIOMODEL ? databaseServer().getBioModelXML(user, key) : databaseServer().getMathModelXML(user, key);
        return xml.toString();
    }

    /** The version flag the VCML records in its Version element. */
    private static int vcmlVersionFlag(Kind kind, String vcml) throws Exception {
        return kind == Kind.BIOMODEL
                ? XmlHelper.XMLToBioModel(new XMLSource(vcml)).getVersion().getFlag().getIntValue()
                : XmlHelper.XMLToMathModel(new XMLSource(vcml)).getVersion().getFlag().getIntValue();
    }

    private int cachedVcmlRows(Kind kind, KeyValue key) throws SQLException {
        return queryInt("SELECT COUNT(*) FROM " + kind.xmlTable + " WHERE " + kind.xmlRef + " = ?", key);
    }

    private int versionFlag(Kind kind, KeyValue key) throws SQLException {
        return queryInt("SELECT versionFlag FROM " + kind.table + " WHERE id = ?", key);
    }

    /** Sets a fixture's flag directly (a curator's publish is step 4b's path, not this one's). */
    private void setVersionFlag(Kind kind, KeyValue key, VersionFlag flag) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("UPDATE " + kind.table + " SET versionFlag = ? WHERE id = ?")) {
            ps.setInt(1, flag.getIntValue());
            ps.setLong(2, Long.parseLong(key.toString()));
            assertEquals(1, ps.executeUpdate());
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private int queryInt(String sql, KeyValue key) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setLong(1, Long.parseLong(key.toString()));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                int value = rs.getInt(1);
                con.commit();
                return value;
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private Response put(Caller caller, Kind kind, Object id, String state) throws Exception {
        return as(caller).contentType(ContentType.JSON).body("{\"state\":\"" + state + "\"}").put(kind.path(id));
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    // ------------------------------------------------------------------ the access matrix (design §2.5)

    /**
     * Row "get curation" (#9, #11): whoever can read the version (owner, group member, anyone for a public one,
     * administrators); anyone else gets 404, as for an id that does not exist. A login with no linked account is
     * anonymous.
     */
    static Stream<Arguments> readMatrix() {
        return Stream.of(Kind.values()).flatMap(k -> Stream.of(
                Arguments.of(k, "anonymous, public", Caller.ANONYMOUS, Sharing.OTHER_PUBLIC, 200),
                Arguments.of(k, "anonymous, private", Caller.ANONYMOUS, Sharing.OTHER_PRIVATE, 404),
                Arguments.of(k, "anonymous, shared", Caller.ANONYMOUS, Sharing.OTHER_SHARED_WITH_BOB, 404),
                Arguments.of(k, "unlinked login, public", Caller.UNLINKED_LOGIN, Sharing.OTHER_PUBLIC, 200),
                Arguments.of(k, "unlinked login, private", Caller.UNLINKED_LOGIN, Sharing.OTHER_PRIVATE, 404),
                Arguments.of(k, "owner", Caller.BOB, Sharing.OWN_PRIVATE, 200),
                Arguments.of(k, "group member", Caller.BOB, Sharing.OTHER_SHARED_WITH_BOB, 200),
                Arguments.of(k, "other user, public", Caller.BOB, Sharing.OTHER_PUBLIC, 200),
                Arguments.of(k, "other user, not readable", Caller.BOB, Sharing.OTHER_PRIVATE, 404),
                Arguments.of(k, "admin, not owner", Caller.ALICE, Sharing.OTHER_PRIVATE, 200)));
    }

    @ParameterizedTest(name = "{0} as {1} -> {4}")
    @MethodSource("readMatrix")
    public void readMatrix(Kind kind, String row, Caller caller, Sharing sharing, int status) throws Exception {
        KeyValue key = document(kind, sharing);
        Response response = as(caller).get(kind.path(key));
        if (status == 404) {
            assertProblem(response, 404, ProblemType.NOT_FOUND);
            return;
        }
        response.then().statusCode(200).contentType(ContentType.JSON).body("state", equalTo("current"));
    }

    /**
     * Row "replace curation" (#10, #12): the owner alone archives. A reader who is not the owner gets 403, an
     * administrator included (P4-24); a caller who cannot read the version gets 404; an anonymous caller 401; a login
     * with no linked account 403 account-not-linked. A refused request writes nothing.
     */
    static Stream<Arguments> replaceMatrix() {
        return Stream.of(Kind.values()).flatMap(k -> Stream.of(
                Arguments.of(k, "anonymous, public", Caller.ANONYMOUS, Sharing.OTHER_PUBLIC, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(k, "unlinked login, public", Caller.UNLINKED_LOGIN, Sharing.OTHER_PUBLIC, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(k, "owner", Caller.BOB, Sharing.OWN_PRIVATE, 200, null),
                Arguments.of(k, "group member", Caller.BOB, Sharing.OTHER_SHARED_WITH_BOB, 403, ProblemType.FORBIDDEN),
                Arguments.of(k, "other user, public", Caller.BOB, Sharing.OTHER_PUBLIC, 403, ProblemType.FORBIDDEN),
                Arguments.of(k, "other user, not readable", Caller.BOB, Sharing.OTHER_PRIVATE, 404, ProblemType.NOT_FOUND),
                Arguments.of(k, "admin, not owner", Caller.ALICE, Sharing.OTHER_PRIVATE, 403, ProblemType.FORBIDDEN),
                Arguments.of(k, "admin and publication editor, not owner, public", Caller.ALICE, Sharing.OTHER_PUBLIC, 403, ProblemType.FORBIDDEN)));
    }

    @ParameterizedTest(name = "{0} as {1} -> {4}")
    @MethodSource("replaceMatrix")
    public void replaceMatrix(Kind kind, String row, Caller caller, Sharing sharing, int status, ProblemType problem) throws Exception {
        KeyValue key = document(kind, sharing);
        Response response = put(caller, kind, key, "archived");
        if (problem != null) {
            assertProblem(response, status, problem);
            assertEquals(VersionFlag.Current.getIntValue(), versionFlag(kind, key), "a refused request writes nothing");
            assertEquals(1, cachedVcmlRows(kind, key), "a refused request leaves the cached VCML");
            return;
        }
        response.then().statusCode(200).contentType(ContentType.JSON).body("state", equalTo("archived"));
        assertEquals(VersionFlag.Archived.getIntValue(), versionFlag(kind, key));
    }

    /** A 404 for an id the caller cannot see is the same answer as for one that does not exist (nothing revealed). */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void anUnknownIdIsNotFound(Kind kind) throws Exception {
        assertProblem(as(Caller.BOB).get(kind.path("999999999")), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ALICE).get(kind.path("999999999")), 404, ProblemType.NOT_FOUND);
        assertProblem(put(Caller.BOB, kind, "999999999", "archived"), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ the transition table (design §2.7)

    /** From, requested, status: every pair of the three states, as the owner. */
    static Stream<Arguments> transitions() {
        return Stream.of(Kind.values()).flatMap(k -> Stream.of(
                Arguments.of(k, VersionFlag.Current, "current", 200),
                Arguments.of(k, VersionFlag.Current, "archived", 200),
                Arguments.of(k, VersionFlag.Current, "published", 409),
                Arguments.of(k, VersionFlag.Archived, "current", 409),
                Arguments.of(k, VersionFlag.Archived, "archived", 200),
                Arguments.of(k, VersionFlag.Archived, "published", 409),
                Arguments.of(k, VersionFlag.Published, "current", 409),
                Arguments.of(k, VersionFlag.Published, "archived", 409),
                Arguments.of(k, VersionFlag.Published, "published", 200)));
    }

    @ParameterizedTest(name = "{0}: {1} -> {2} = {3}")
    @MethodSource("transitions")
    public void transitionTable(Kind kind, VersionFlag from, String requested, int status) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        if (!from.compareEqual(VersionFlag.Current)) {
            setVersionFlag(kind, key, from);
        }
        Response response = put(Caller.BOB, kind, key, requested);
        boolean changes = from.compareEqual(VersionFlag.Current) && requested.equals("archived");
        if (status == 409) {
            assertProblem(response, 409, ProblemType.CURATION_TRANSITION);
            response.then().body("detail", requested.equals("published")
                    ? containsString("publication workflow")
                    : containsString("only change this resource makes is from 'current' to 'archived'"));
            assertEquals(from.getIntValue(), versionFlag(kind, key), "a refused transition writes nothing");
            assertEquals(1, cachedVcmlRows(kind, key), "a refused transition leaves the cached VCML");
            return;
        }
        response.then().statusCode(200).body("state", equalTo(requested));
        assertEquals(changes ? VersionFlag.Archived.getIntValue() : from.getIntValue(), versionFlag(kind, key));
        assertEquals(changes ? 0 : 1, cachedVcmlRows(kind, key), changes
                ? "archiving deletes the cached VCML row" : "a repeated state changes nothing, the cached VCML included");
        as(Caller.BOB).get(kind.path(key)).then().statusCode(200).body("state", equalTo(requested));
    }

    /** Q-2: a publication editor who owns the version is refused 'published' here too; publishing is the curator's workflow. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aPublicationEditorWhoOwnsTheVersionCannotPublishIt(Kind kind) throws Exception {
        // vcellNagios made a publication editor for this test (the test MathModel cannot be saved as Administrator)
        executeUpdate("INSERT INTO vc_specialusers VALUES (9001, 'publicationEditors', " + NAGIOS.getID() + ", NULL)");
        try {
            KeyValue key = document(kind, NAGIOS);
            databaseServer().groupSetPublic(NAGIOS, kind.type, key);
            assertProblem(put(Caller.BOB, kind, key, "published"), 409, ProblemType.CURATION_TRANSITION);
            assertEquals(VersionFlag.Current.getIntValue(), versionFlag(kind, key));

            // archived and public: what RPC's owner-publish accepts from a publication editor; v2 still refuses
            put(Caller.BOB, kind, key, "archived").then().statusCode(200).body("state", equalTo("archived"));
            Response publish = put(Caller.BOB, kind, key, "published");
            assertProblem(publish, 409, ProblemType.CURATION_TRANSITION);
            publish.then().body("detail", containsString("/api/v1/publications"));
            assertEquals(VersionFlag.Archived.getIntValue(), versionFlag(kind, key), "nothing written");
        } finally {
            executeUpdate("DELETE FROM vc_specialusers WHERE id = 9001");
        }
    }

    private void executeUpdate(String sql) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.executeUpdate();
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    // ------------------------------------------------------------------ cached VCML and RPC equivalence

    /**
     * docs/database-design-patterns.md "Cached VCML": archiving edits a saved version's row in place, so its cached
     * VCML row (which records the old flag) is deleted in the same transaction, and the next read rebuilds it with the
     * new flag.
     */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void archivingDeletesTheCachedVcmlAndTheNextReadRebuildsIt(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        assertEquals(VersionFlag.Current.getIntValue(), vcmlVersionFlag(kind, readVcml(kind, NAGIOS, key)));

        put(Caller.BOB, kind, key, "archived").then().statusCode(200).body("state", equalTo("archived"));
        assertEquals(0, cachedVcmlRows(kind, key), "the archive deleted the cached VCML row");

        String rebuilt = readVcml(kind, NAGIOS, key);
        assertEquals(1, cachedVcmlRows(kind, key), "the next read rebuilt the cached VCML row");
        assertEquals(VersionFlag.Archived.getIntValue(), vcmlVersionFlag(kind, rebuilt), "the rebuilt VCML records the new flag");
    }

    /**
     * §5.2: {@code PUT} to {@code archived} and RPC {@code curate} with {@code ARCHIVE} (the method the RPC handler calls,
     * {@code DatabaseServerImpl.curate}) leave the same version flag and both remove the cached VCML row. One difference,
     * by design: repeating the archive is 200 here and an error over RPC.
     */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void archivingMatchesRpcCurate(Kind kind) throws Exception {
        KeyValue viaV2 = document(kind, NAGIOS);
        KeyValue viaRpc = document(kind, NAGIOS);

        put(Caller.BOB, kind, viaV2, "archived").then().statusCode(200).body("state", equalTo("archived"));
        VCDocumentInfo rpcInfo = databaseServer().curate(NAGIOS, archiveSpec(kind, viaRpc));
        assertNotNull(rpcInfo);

        assertEquals(versionFlag(kind, viaRpc), versionFlag(kind, viaV2), "same stored flag");
        assertEquals(VersionFlag.Archived.getIntValue(), versionFlag(kind, viaV2));
        assertEquals(rpcInfo.getVersion().getFlag().getIntValue(), versionFlag(kind, viaV2), "RPC reports the flag v2 stored");
        assertEquals(0, cachedVcmlRows(kind, viaRpc), "RPC removes the cached VCML row");
        assertEquals(0, cachedVcmlRows(kind, viaV2), "v2 removes the cached VCML row");
        as(Caller.BOB).get(kind.path(viaRpc)).then().statusCode(200).body("state", equalTo("archived"));

        put(Caller.BOB, kind, viaRpc, "archived").then().statusCode(200).body("state", equalTo("archived"));
        org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
                () -> databaseServer().curate(NAGIOS, archiveSpec(kind, viaV2)), "RPC refuses a repeated archive");
    }

    // ------------------------------------------------------------------ races (DbDriver.curate's compare-and-set)

    /**
     * A curator publishes the version while the owner's archive is between its read and its update. A transaction
     * holds the row with an uncommitted {@code versionFlag = published}; the PUT reads 'current' (the committed value),
     * then its update waits for the row lock; the publish commits; the update re-checks its condition, matches no
     * row, and the archive is refused. The version stays published (not turned back into archived), the cached VCML
     * row stays (the archive's delete was rolled back with it), and the answer is 409, a step back (§2.7).
     */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void anArchiveThatLosesTheRaceToAPublishIs409AndDoesNotOverwriteIt(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        Response response = putWhileAnotherTransactionSets(kind, key, VersionFlag.Published);
        assertProblem(response, 409, ProblemType.CURATION_TRANSITION);
        assertEquals(VersionFlag.Published.getIntValue(), versionFlag(kind, key), "the publish is not overwritten");
        assertEquals(1, cachedVcmlRows(kind, key), "the refused archive deleted nothing");
    }

    /** The same race lost to another archive: the state asked for is stored, so 200 (the PUT is repeatable). */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void anArchiveThatLosesTheRaceToAnotherArchiveIs200(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        Response response = putWhileAnotherTransactionSets(kind, key, VersionFlag.Archived);
        response.then().statusCode(200).body("state", equalTo("archived"));
        assertEquals(VersionFlag.Archived.getIntValue(), versionFlag(kind, key));
    }

    /** Two archives of one version at once: both answer 200 (one archives, the other finds it archived), nothing breaks. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void twoArchivesAtOnceBothAnswer200(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        RequestSpecification first = as(Caller.BOB);
        RequestSpecification second = as(Caller.BOB);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<Response> a = pool.submit(() -> {
                start.await();
                return first.contentType(ContentType.JSON).body("{\"state\":\"archived\"}").put(kind.path(key));
            });
            java.util.concurrent.Future<Response> b = pool.submit(() -> {
                start.await();
                return second.contentType(ContentType.JSON).body("{\"state\":\"archived\"}").put(kind.path(key));
            });
            start.countDown();
            for (java.util.concurrent.Future<Response> f : java.util.List.of(a, b)) {
                f.get(60, java.util.concurrent.TimeUnit.SECONDS).then().statusCode(200).body("state", equalTo("archived"));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(VersionFlag.Archived.getIntValue(), versionFlag(kind, key));
        assertEquals(0, cachedVcmlRows(kind, key), "the winning archive deleted the cached VCML row");
    }

    /**
     * PUTs 'archived' as the owner while another transaction holds the version's row with an uncommitted
     * {@code versionFlag = flag}; commits that transaction once the PUT's update is waiting for the row lock
     * (PostgreSQL's pg_stat_activity), and returns the PUT's response.
     */
    private Response putWhileAnotherTransactionSets(Kind kind, KeyValue key, VersionFlag flag) throws Exception {
        RequestSpecification owner = as(Caller.BOB);
        Object lock = new Object();
        Connection holder = agroalConnectionFactory.getConnection(lock);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            holder.setAutoCommit(false);
            try (PreparedStatement ps = holder.prepareStatement("UPDATE " + kind.table + " SET versionFlag = ? WHERE id = ?")) {
                ps.setInt(1, flag.getIntValue());
                ps.setLong(2, Long.parseLong(key.toString()));
                assertEquals(1, ps.executeUpdate());
            }
            java.util.concurrent.Future<Response> put = pool.submit(() ->
                    owner.contentType(ContentType.JSON).body("{\"state\":\"archived\"}").put(kind.path(key)));
            long deadline = System.currentTimeMillis() + 30_000;
            while (!aSessionWaitsForARowLock()) {
                if (put.isDone()) {
                    holder.rollback();
                    throw new AssertionError("the PUT finished without waiting for the row: " + put.get().asString());
                }
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError("the PUT's update never waited for the row lock");
                }
                Thread.sleep(50);
            }
            holder.commit();
            return put.get(60, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            agroalConnectionFactory.release(holder, lock);
        }
    }

    private boolean aSessionWaitsForARowLock() throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE 'UPDATE%versionFlag%'")) {
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                int waiting = rs.getInt(1);
                con.commit();
                return waiting > 0;
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private CurateSpec archiveSpec(Kind kind, KeyValue key) throws Exception {
        if (kind == Kind.BIOMODEL) {
            BioModelInfo info = databaseServer().getBioModelInfo(NAGIOS, key);
            return new CurateSpec(info, CurateSpec.ARCHIVE);
        }
        MathModelInfo info = databaseServer().getMathModelInfo(NAGIOS, key);
        return new CurateSpec(info, CurateSpec.ARCHIVE);
    }

    // ------------------------------------------------------------------ request errors (status and problem type)

    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aMalformedIdIsInvalidId(Kind kind) throws Exception {
        String parameter = kind == Kind.BIOMODEL ? "bioModelId" : "mathModelId";
        Response get = as(Caller.BOB).get(kind.path("abc"));
        assertProblem(get, 400, ProblemType.VALIDATION_FAILED);
        get.then().body("errors[0].field", equalTo(parameter)).body("errors[0].code", equalTo(FieldError.INVALID_ID));
        Response put = put(Caller.BOB, kind, "0", "archived");
        assertProblem(put, 400, ProblemType.VALIDATION_FAILED);
        put.then().body("errors[0].code", equalTo(FieldError.INVALID_ID));
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aMissingOrUnknownStateIsValidationFailed(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        Response missing = as(Caller.BOB).contentType(ContentType.JSON).body("{}").put(kind.path(key));
        assertProblem(missing, 400, ProblemType.VALIDATION_FAILED);
        missing.then().body("errors[0].field", equalTo("state")).body("errors[0].code", equalTo(FieldError.REQUIRED));
        Response unknown = put(Caller.BOB, kind, key, "frozen");
        assertProblem(unknown, 400, ProblemType.VALIDATION_FAILED);
        unknown.then().body("errors[0].field", equalTo("state")).body("errors[0].code", equalTo(FieldError.INVALID_VALUE));
        assertEquals(VersionFlag.Current.getIntValue(), versionFlag(kind, key), "nothing written");
    }
}
