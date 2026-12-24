package org.vcell.restq.v2.documents;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of v2 version names (docs/api-v2-database-families-design.md §2.10, #22-#25; style §3.1): the access
 * matrix (as for curation, §2.5), naming, renaming and removing a name, the name in the info the desktop reads, the
 * frozen and pre-2005 versions, and the error cases with their problem types. Every response is validated against the
 * committed spec, tools/openapi.yaml.
 *
 * <p>Users: bob's login is linked to {@code vcellNagios} (no special claims), alice's to {@code Administrator}. The
 * other owner, {@code randomUser}, has no login.
 */
@QuarkusTest
public class VersionNameResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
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
        TestEndpointUtils.removeAllMappings(this.agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(this.agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ callers and fixtures

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    /** Whose document, and how it is shared: bob's (vcellNagios) own private one, or randomUser's. */
    enum Sharing { OWN_PRIVATE, OTHER_PRIVATE, OTHER_SHARED_WITH_BOB, OTHER_PUBLIC }

    enum Kind {
        BIOMODEL("biomodels", VersionableType.BioModelMetaData, "vc_biomodel"),
        MATHMODEL("mathmodels", VersionableType.MathModelMetaData, "vc_mathmodel");

        final String collection;
        final VersionableType type;
        final String table;

        Kind(String collection, VersionableType type, String table) {
            this.collection = collection;
            this.type = type;
            this.table = table;
        }

        String path(Object id) {
            return "/api/v2/" + this.collection + "/" + id + "/version-name";
        }
    }

    private RequestSpecification as(Caller caller) throws Exception {
        return switch (caller) {
            case ANONYMOUS -> given().filter(RESPONSES_MATCH_THE_SPEC);
            case UNLINKED_LOGIN -> given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(this.keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            case BOB -> {
                TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(this.keycloakClient, this.testPort, TestOIDCUsers.bob));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(this.keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
            }
            case ALICE -> {
                TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(this.keycloakClient, this.testPort, TestOIDCUsers.alice));
                yield given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(this.keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
            }
        };
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(this.agroalConnectionFactory, this.agroalConnectionFactory.getKeyFactory());
    }

    /** A saved version owned by {@code owner}, current, private and unnamed. */
    private KeyValue document(Kind kind, User owner) throws Exception {
        String name = "VersionName " + System.nanoTime();   // an owner's documents need distinct names
        if (Kind.BIOMODEL == kind) {
            BioModel model = TestEndpointUtils.getTestBioModel();
            model.setName(name);
            return this.bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey();
        }
        MathModel model = TestEndpointUtils.getTestMathModel();
        model.setName(name);
        MathModel saved = XmlHelper.XMLToMathModel(new XMLSource(this.databaseServer().saveMathModel(owner,
                new BigString(XmlHelper.mathModelToXML(model)), null).toString()));
        return saved.getVersion().getVersionKey();
    }

    private KeyValue document(Kind kind, Sharing sharing) throws Exception {
        User owner = Sharing.OWN_PRIVATE == sharing ? NAGIOS : OTHER_OWNER;
        KeyValue key = this.document(kind, owner);
        switch (sharing) {
            case OTHER_SHARED_WITH_BOB -> this.databaseServer().groupAddUser(owner, kind.type, key, NAGIOS.getName(), false);
            case OTHER_PUBLIC -> this.databaseServer().groupSetPublic(owner, kind.type, key);
            default -> { }
        }
        return key;
    }

    /** The name as the info query reads it, the one the v1 summaries carry to the desktop. */
    private String nameInInfo(Kind kind, KeyValue key) throws Exception {
        return Kind.BIOMODEL == kind
                ? this.databaseServer().getBioModelInfo(NAGIOS, key).getGivenName()
                : this.databaseServer().getMathModelInfo(NAGIOS, key).getGivenName();
    }

    private String storedName(KeyValue key) throws SQLException {
        Object lock = new Object();
        Connection con = this.agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement statement = con.prepareStatement("SELECT givenName FROM vc_softwareversion WHERE versionableRef = ?")) {
            statement.setLong(1, Long.parseLong(key.toString()));
            try (ResultSet resultSet = statement.executeQuery()) {
                String name = resultSet.next() ? resultSet.getString(1) : null;
                con.commit();
                return name;
            }
        } finally {
            this.agroalConnectionFactory.release(con, lock);
        }
    }

    private void executeUpdate(String sql, KeyValue key) throws SQLException {
        Object lock = new Object();
        Connection con = this.agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement statement = con.prepareStatement(sql)) {
            statement.setLong(1, Long.parseLong(key.toString()));
            statement.executeUpdate();
            con.commit();
        } finally {
            this.agroalConnectionFactory.release(con, lock);
        }
    }

    private void setVersionFlag(Kind kind, KeyValue key, VersionFlag flag) throws SQLException {
        this.executeUpdate("UPDATE " + kind.table + " SET versionFlag = " + flag.getIntValue() + " WHERE id = ?", key);
    }

    private Response put(Caller caller, Kind kind, Object id, String body) throws Exception {
        return this.as(caller).contentType(ContentType.JSON).body(body).put(kind.path(id));
    }

    private static String named(String name) {
        return "{\"name\":\"" + name + "\"}";
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    // ------------------------------------------------------------------ the access matrix (as for curation, §2.5)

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
        KeyValue key = this.document(kind, sharing);
        Response response = this.as(caller).get(kind.path(key));
        if (404 == status) {
            VersionNameResourceTest.assertProblem(response, 404, ProblemType.NOT_FOUND);
            return;
        }
        response.then().statusCode(200).contentType(ContentType.JSON).body("name", nullValue());
    }

    static Stream<Arguments> replaceMatrix() {
        return Stream.of(Kind.values()).flatMap(k -> Stream.of(
                Arguments.of(k, "anonymous, public", Caller.ANONYMOUS, Sharing.OTHER_PUBLIC, 401, ProblemType.NOT_AUTHENTICATED),
                Arguments.of(k, "unlinked login, public", Caller.UNLINKED_LOGIN, Sharing.OTHER_PUBLIC, 403, ProblemType.ACCOUNT_NOT_LINKED),
                Arguments.of(k, "owner", Caller.BOB, Sharing.OWN_PRIVATE, 200, null),
                Arguments.of(k, "group member", Caller.BOB, Sharing.OTHER_SHARED_WITH_BOB, 403, ProblemType.FORBIDDEN),
                Arguments.of(k, "other user, public", Caller.BOB, Sharing.OTHER_PUBLIC, 403, ProblemType.FORBIDDEN),
                Arguments.of(k, "other user, not readable", Caller.BOB, Sharing.OTHER_PRIVATE, 404, ProblemType.NOT_FOUND),
                Arguments.of(k, "admin, not owner", Caller.ALICE, Sharing.OTHER_PRIVATE, 403, ProblemType.FORBIDDEN)));
    }

    @ParameterizedTest(name = "{0} as {1} -> {4}")
    @MethodSource("replaceMatrix")
    public void replaceMatrix(Kind kind, String row, Caller caller, Sharing sharing, int status, ProblemType problem) throws Exception {
        KeyValue key = this.document(kind, sharing);
        Response response = this.put(caller, kind, key, VersionNameResourceTest.named("Figure 3"));
        if (null != problem) {
            VersionNameResourceTest.assertProblem(response, status, problem);
            assertNull(this.storedName(key), "a refused request writes nothing");
            return;
        }
        response.then().statusCode(200).contentType(ContentType.JSON).body("name", equalTo("Figure 3"));
        assertEquals("Figure 3", this.storedName(key));
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    public void anUnknownIdIsNotFoundAndABadIdIsInvalid(Kind kind) throws Exception {
        VersionNameResourceTest.assertProblem(this.as(Caller.BOB).get(kind.path("999999999")), 404, ProblemType.NOT_FOUND);
        VersionNameResourceTest.assertProblem(this.put(Caller.BOB, kind, "999999999", VersionNameResourceTest.named("x")), 404, ProblemType.NOT_FOUND);
        Response bad = this.as(Caller.BOB).get(kind.path("abc"));
        VersionNameResourceTest.assertProblem(bad, 400, ProblemType.VALIDATION_FAILED);
        bad.then().body("errors[0].code", equalTo(FieldError.INVALID_ID));
    }

    // ------------------------------------------------------------------ naming, renaming, removing

    /** Name, rename, repeat, remove: the info the desktop reads follows each step, and the version keeps its key. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void nameRenameAndRemove(Kind kind) throws Exception {
        KeyValue key = this.document(kind, NAGIOS);
        assertNull(this.nameInInfo(kind, key), "a new version is a Backup version");

        this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Figure 3")).then().statusCode(200).body("name", equalTo("Figure 3"));
        assertEquals("Figure 3", this.nameInInfo(kind, key));
        this.as(Caller.BOB).get(kind.path(key)).then().statusCode(200).body("name", equalTo("Figure 3"));

        this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Figure 3, fitted")).then().statusCode(200).body("name", equalTo("Figure 3, fitted"));
        this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Figure 3, fitted")).then().statusCode(200).body("name", equalTo("Figure 3, fitted"));
        assertEquals("Figure 3, fitted", this.nameInInfo(kind, key));

        this.put(Caller.BOB, kind, key, "{}").then().statusCode(200).body("name", nullValue());
        assertNull(this.storedName(key));
        assertNull(this.nameInInfo(kind, key));
        this.put(Caller.BOB, kind, key, "{\"name\":null}").then().statusCode(200).body("name", nullValue());
    }

    /** Names are Unicode, stored and read back unchanged, up to 255 UTF-16 units. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void unicodeNamesUpToTheColumnSize(Kind kind) throws Exception {
        KeyValue key = this.document(kind, NAGIOS);
        String unicode = "\u03b1-actinin \u2192 \u4e2d\u6587 \u2713";
        this.put(Caller.BOB, kind, key, VersionNameResourceTest.named(unicode)).then().statusCode(200).body("name", equalTo(unicode));
        assertEquals(unicode, this.nameInInfo(kind, key));
        String longest = "x".repeat(255);
        this.put(Caller.BOB, kind, key, VersionNameResourceTest.named(longest)).then().statusCode(200).body("name", equalTo(longest));
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    public void anInvalidNameIsRefusedAndNothingIsWritten(Kind kind) throws Exception {
        KeyValue key = this.document(kind, NAGIOS);
        this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Kept")).then().statusCode(200);
        String[][] cases = {
                {"x".repeat(256), FieldError.TOO_LONG},
                {"   ", FieldError.INVALID_VALUE},
                {"two\\nlines", FieldError.INVALID_VALUE},
        };
        for (String[] invalid : cases) {
            Response response = this.put(Caller.BOB, kind, key, VersionNameResourceTest.named(invalid[0]));
            VersionNameResourceTest.assertProblem(response, 400, ProblemType.VALIDATION_FAILED);
            response.then().body("errors[0].field", equalTo("name")).body("errors[0].code", equalTo(invalid[1]));
        }
        // a JSON null is no request at all: it must not remove the name
        Response noBody = this.put(Caller.BOB, kind, key, "null");
        VersionNameResourceTest.assertProblem(noBody, 400, ProblemType.VALIDATION_FAILED);
        noBody.then().body("errors[0].code", equalTo(FieldError.REQUIRED));
        Response empty = this.as(Caller.BOB).contentType(ContentType.JSON).put(kind.path(key));
        VersionNameResourceTest.assertProblem(empty, 400, ProblemType.VALIDATION_FAILED);
        assertEquals("Kept", this.storedName(key), "a refused name writes nothing");
    }

    /** An archived or published version is frozen: its name cannot change, but asking for the name it has is fine. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aFrozenVersionKeepsItsName(Kind kind) throws Exception {
        for (VersionFlag flag : new VersionFlag[] {VersionFlag.Archived, VersionFlag.Published}) {
            KeyValue key = this.document(kind, NAGIOS);
            this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Submitted")).then().statusCode(200);
            this.setVersionFlag(kind, key, flag);

            Response rename = this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Changed"));
            VersionNameResourceTest.assertProblem(rename, 409, ProblemType.VERSION_NAME_LOCKED);
            rename.then().body("detail", containsString(flag.isPublished() ? "is published" : "is archived"));
            VersionNameResourceTest.assertProblem(this.put(Caller.BOB, kind, key, "{}"), 409, ProblemType.VERSION_NAME_LOCKED);
            this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Submitted")).then().statusCode(200).body("name", equalTo("Submitted"));
            assertEquals("Submitted", this.storedName(key));
        }
    }

    /** A version saved before 2005 has no vc_softwareversion row, so it cannot be named; it reads as unnamed. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aVersionWithNoSoftwareVersionRowCannotBeNamed(Kind kind) throws Exception {
        KeyValue key = this.document(kind, NAGIOS);
        this.executeUpdate("DELETE FROM vc_softwareversion WHERE versionableRef = ?", key);

        this.as(Caller.BOB).get(kind.path(key)).then().statusCode(200).body("name", nullValue());
        Response name = this.put(Caller.BOB, kind, key, VersionNameResourceTest.named("Old"));
        VersionNameResourceTest.assertProblem(name, 409, ProblemType.VERSION_NAME_LOCKED);
        name.then().body("detail", containsString("before VCell kept a record"));
        this.put(Caller.BOB, kind, key, "{}").then().statusCode(200).body("name", nullValue());
    }
}
