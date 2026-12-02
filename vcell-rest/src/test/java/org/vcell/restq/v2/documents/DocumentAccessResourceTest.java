package org.vcell.restq.v2.documents;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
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
import org.junit.jupiter.api.Test;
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
import org.vcell.util.DataAccessException;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of v2 sharing (docs/api-v2-database-families-design.md §2.1 #1-#8; style §3.1): the access matrix
 * (§2.5 rows "get access" and "replace access", with geometries and images reached through a document), the error
 * cases with their problem types (§2.4), the whole setting applied or nothing (§5.3), the cached VCML row (deleted by a
 * change in the same transaction, rebuilt with the new access on the next read), group reuse only for an exact member
 * set, hidden members kept (P4-3), equivalence with the RPC sharing calls (§5.2), the {@code ETag}/{@code If-Match}
 * precondition (P4-5), and the races the final {@code UPDATE} decides (§2.6 step 5). Every response is validated
 * against the committed spec, tools/openapi.yaml.
 *
 * <p>Users: bob's login is linked to {@code vcellNagios} (no special claims), alice's to {@code Administrator} (in the
 * database's {@code admins} and {@code publicationEditors}). The other owner, {@code randomUser}, has no login.
 *
 * <p>{@code AccessPolicy} caches each (caller, object) decision for 60 s, so a test never asks as a caller before the
 * access that caller is meant to see is in place: each test uses new versions.
 */
@QuarkusTest
public class DocumentAccessResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    static final User ADMIN = TestEndpointUtils.administratorUser;
    static final User OTHER_OWNER = TestEndpointUtils.randomUser;
    static final User SUPPORT = TestEndpointUtils.vcellSupportUser;
    /** {P} and {Q} have the same group hash (keys chosen as in SharingGroupReuseTest). */
    static final User P = new User("groupReuseP", new KeyValue("715722710132"));
    static final User Q = new User("groupReuseQ", new KeyValue("554998828024"));

    static final long PUBLIC = 0;
    static final long PRIVATE = 1;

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
        update("UPDATE vc_geometry SET imageRef = NULL");   // clearAllBioModelEntries deletes images before geometries
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        deleteFixtureUsers();
    }

    // ------------------------------------------------------------------ callers and fixtures

    enum Caller { ANONYMOUS, UNLINKED_LOGIN, BOB, ALICE }

    /** Whose version, and how it is shared: bob's (vcellNagios) own private one, or randomUser's. */
    enum Sharing { OWN_PRIVATE, OTHER_PRIVATE, OTHER_SHARED_WITH_BOB, OTHER_PUBLIC }

    enum Kind {
        BIOMODEL("biomodels", VersionableType.BioModelMetaData, "vc_biomodel", "vc_biomodelxml", "biomodelref"),
        MATHMODEL("mathmodels", VersionableType.MathModelMetaData, "vc_mathmodel", "vc_mathmodelxml", "mathmodelref"),
        GEOMETRY("geometries", VersionableType.Geometry, "vc_geometry", null, null),
        IMAGE("images", VersionableType.VCImage, "vc_image", null, null);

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
            return "/api/v2/" + collection + "/" + id + "/access";
        }

        boolean hasCachedVcml() {
            return xmlTable != null;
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

    /**
     * A saved version owned by {@code owner}, current and private. BioModels and MathModels are saved as the desktop
     * saves them, with their cached VCML row; geometries and images are rows (they have no cached VCML).
     */
    private KeyValue document(Kind kind, User owner) throws Exception {
        String name = "DocumentAccess " + System.nanoTime();   // an owner's documents need distinct names
        KeyValue key = switch (kind) {
            case BIOMODEL -> {
                BioModel model = TestEndpointUtils.getTestBioModel();
                model.setName(name);
                yield bioModelRestService.save(owner, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey();
            }
            case MATHMODEL -> {
                MathModel model = TestEndpointUtils.getTestMathModel();
                model.setName(name);
                yield XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(owner,
                        new BigString(XmlHelper.mathModelToXML(model)), null).toString())).getVersion().getVersionKey();
            }
            case GEOMETRY -> new KeyValue(Long.toString(geometryRow(owner, PRIVATE, null)));
            case IMAGE -> new KeyValue(Long.toString(imageRow(owner, PRIVATE)));
        };
        if (kind.hasCachedVcml()) {
            readVcml(kind, owner, key); // makes sure the cached row exists, whichever way the save wrote it
            assertEquals(1, cachedVcmlRows(kind, key), "fixture: the cached VCML row exists");
        }
        assertEquals(PRIVATE, privacy(kind, key), "fixture: a new version is private");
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

    private long extent() throws SQLException {
        long id = newKey();
        update("INSERT INTO vc_geomextent (id, extentX, extentY, extentZ) VALUES (?, 1, 1, 1)", id);
        return id;
    }

    private long imageRow(User owner, long privacy) throws SQLException {
        long id = newKey();
        update("INSERT INTO vc_image (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, numX, numY, numZ, extentRef)"
                        + " VALUES (?, ?, ?, ?, ?, 0, ?, 1, 1, 1, ?)",
                id, "image " + id, key(owner), privacy, new Timestamp(System.currentTimeMillis()), id, extent());
        // the image's info (what the RPC sharing calls read back) joins its browse image, a GIF: here 1x1 pixel
        update("INSERT INTO vc_browsedata (id, imageRef, data) VALUES (?, ?, ?)", newKey(), id,
                java.util.Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"));
        return id;
    }

    private long geometryRow(User owner, long privacy, Long image) throws SQLException {
        long id = newKey();
        update("INSERT INTO vc_geometry (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, dimension,"
                        + " originX, originY, originZ, extentRef, imageRef) VALUES (?, ?, ?, ?, ?, 0, ?, 2, 0, 0, 0, ?, ?)",
                id, "geometry " + id, key(owner), privacy, new Timestamp(System.currentTimeMillis()), id, extent(), image);
        return id;
    }

    /** A MathModel row of {@code owner} with {@code privacy}, whose math uses geometry {@code geometry}. */
    private void mathModelUsing(User owner, long privacy, long geometry) throws SQLException {
        long math = newKey();
        update("INSERT INTO vc_math (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, geometryRef, language)"
                + " VALUES (?, 'math', ?, 1, ?, 0, ?, ?, 'x')", math, key(owner), new Timestamp(System.currentTimeMillis()), math, geometry);
        long mm = newKey();
        update("INSERT INTO vc_mathmodel (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, mathRef)"
                + " VALUES (?, ?, ?, ?, ?, 0, ?, ?)", mm, "mm " + mm, key(owner), privacy, new Timestamp(System.currentTimeMillis()), mm, math);
    }

    /** Reads the VCML as the desktop does (RPC getBioModelXML / getMathModelXML), which rebuilds a missing cache row. */
    private String readVcml(Kind kind, User user, KeyValue key) throws Exception {
        BigString xml = kind == Kind.BIOMODEL ? databaseServer().getBioModelXML(user, key) : databaseServer().getMathModelXML(user, key);
        return xml.toString();
    }

    /** The access the VCML records in its Version element. */
    private static GroupAccess vcmlAccess(Kind kind, String vcml) throws Exception {
        return kind == Kind.BIOMODEL
                ? XmlHelper.XMLToBioModel(new XMLSource(vcml)).getVersion().getGroupAccess()
                : XmlHelper.XMLToMathModel(new XMLSource(vcml)).getVersion().getGroupAccess();
    }

    // ------------------------------------------------------------------ request helpers

    private static String body(String visibility, String... names) {
        String members = Stream.of(names).map(n -> "{\"userName\":\"" + n + "\"}").collect(Collectors.joining(","));
        return "{\"visibility\":\"" + visibility + "\",\"sharedWith\":[" + members + "]}";
    }

    private Response put(Caller caller, Kind kind, Object id, String body) throws Exception {
        return as(caller).contentType(ContentType.JSON).body(body).put(kind.path(id));
    }

    private Response putIfMatch(Caller caller, Kind kind, Object id, String ifMatch, String body) throws Exception {
        return as(caller).contentType(ContentType.JSON).header("If-Match", ifMatch).body(body).put(kind.path(id));
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    private static List<String> sharedWithNames(Response response) {
        return response.then().extract().jsonPath().getList("sharedWith.userName", String.class);
    }

    // ------------------------------------------------------------------ the access matrix (design §2.5)

    /**
     * Row "get access" (#1, #3, #5, #7): whoever can read the version; members listed to the owner and administrators
     * only, any other reader gets the visibility; anyone else 404. A login with no linked account is anonymous.
     */
    static Stream<Arguments> readMatrix() {
        return Stream.of(Kind.values()).flatMap(k -> Stream.of(
                Arguments.of(k, "anonymous, public", Caller.ANONYMOUS, Sharing.OTHER_PUBLIC, 200, false),
                Arguments.of(k, "anonymous, private", Caller.ANONYMOUS, Sharing.OTHER_PRIVATE, 404, false),
                Arguments.of(k, "anonymous, shared", Caller.ANONYMOUS, Sharing.OTHER_SHARED_WITH_BOB, 404, false),
                Arguments.of(k, "unlinked login, public", Caller.UNLINKED_LOGIN, Sharing.OTHER_PUBLIC, 200, false),
                Arguments.of(k, "unlinked login, private", Caller.UNLINKED_LOGIN, Sharing.OTHER_PRIVATE, 404, false),
                Arguments.of(k, "owner", Caller.BOB, Sharing.OWN_PRIVATE, 200, true),
                Arguments.of(k, "group member", Caller.BOB, Sharing.OTHER_SHARED_WITH_BOB, 200, false),
                Arguments.of(k, "other user, public", Caller.BOB, Sharing.OTHER_PUBLIC, 200, false),
                Arguments.of(k, "other user, not readable", Caller.BOB, Sharing.OTHER_PRIVATE, 404, false),
                Arguments.of(k, "admin, not owner, shared", Caller.ALICE, Sharing.OTHER_SHARED_WITH_BOB, 200, true),
                Arguments.of(k, "admin, not owner, private", Caller.ALICE, Sharing.OTHER_PRIVATE, 200, true)));
    }

    @ParameterizedTest(name = "{0} as {1} -> {4}")
    @MethodSource("readMatrix")
    public void readMatrix(Kind kind, String row, Caller caller, Sharing sharing, int status, boolean members) throws Exception {
        KeyValue key = document(kind, sharing);
        Response response = as(caller).get(kind.path(key));
        if (status == 404) {
            assertProblem(response, 404, ProblemType.NOT_FOUND);
            return;
        }
        String visibility = switch (sharing) {
            case OTHER_PUBLIC -> "public";
            case OTHER_SHARED_WITH_BOB -> "shared";
            default -> "private";
        };
        response.then().statusCode(200).contentType(ContentType.JSON).header("ETag", notNullValue())
                .body("visibility", equalTo(visibility));
        if (!members) {
            response.then().body("sharedWith", nullValue());
        } else if (sharing == Sharing.OTHER_SHARED_WITH_BOB) {
            response.then().body("sharedWith.userName", equalTo(List.of(NAGIOS.getName())))
                    .body("sharedWith.userId", equalTo(List.of(NAGIOS.getID().toString())));
        } else {
            response.then().body("sharedWith", equalTo(List.of()));
        }
    }

    /**
     * Row "replace access" (#2, #4, #6, #8): the owner alone. A reader who is not the owner gets 403, an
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
        long before = privacy(kind, key);
        Response response = put(caller, kind, key, body("shared", SUPPORT.getName()));
        if (problem != null) {
            assertProblem(response, status, problem);
            assertEquals(before, privacy(kind, key), "a refused request writes nothing");
            if (kind.hasCachedVcml()) {
                assertEquals(1, cachedVcmlRows(kind, key), "a refused request leaves the cached VCML");
            }
            return;
        }
        response.then().statusCode(200).contentType(ContentType.JSON).header("ETag", notNullValue())
                .body("visibility", equalTo("shared")).body("sharedWith.userName", equalTo(List.of(SUPPORT.getName())));
        assertEquals(Set.of(member(SUPPORT, false)), members(privacy(kind, key)));
    }

    /**
     * Geometries and images are also readable through a document version that uses them (style §10.4): such a reader
     * gets the visibility only, and may not change it (403, not 404: they can read it).
     */
    @ParameterizedTest
    @EnumSource(value = Kind.class, names = {"GEOMETRY", "IMAGE"})
    public void aGeometryOrImageReachedThroughADocumentIsReadableNotChangeable(Kind kind) throws Exception {
        long image = imageRow(OTHER_OWNER, PRIVATE);
        long geometry = geometryRow(OTHER_OWNER, PRIVATE, image);
        mathModelUsing(OTHER_OWNER, PUBLIC, geometry);
        long id = kind == Kind.GEOMETRY ? geometry : image;

        as(Caller.BOB).get(kind.path(id)).then().statusCode(200)
                .body("visibility", equalTo("private")).body("sharedWith", nullValue());
        as(Caller.ANONYMOUS).get(kind.path(id)).then().statusCode(200).body("visibility", equalTo("private"));
        assertProblem(put(Caller.BOB, kind, id, body("public")), 403, ProblemType.FORBIDDEN);
        assertEquals(PRIVATE, privacy(kind, new KeyValue(Long.toString(id))), "nothing written");
    }

    /** A publication editor who neither owns nor can read a version is any other user: 404; reading a public one shows no members. */
    @Test
    public void aPublicationEditorIsAnotherUserHere() throws Exception {
        update("INSERT INTO vc_specialusers VALUES (9101, 'publicationEditors', " + NAGIOS.getID() + ", NULL)");
        try {
            KeyValue hidden = document(Kind.BIOMODEL, Sharing.OTHER_PRIVATE);
            KeyValue visible = document(Kind.BIOMODEL, Sharing.OTHER_PUBLIC);
            assertProblem(as(Caller.BOB).get(Kind.BIOMODEL.path(hidden)), 404, ProblemType.NOT_FOUND);
            as(Caller.BOB).get(Kind.BIOMODEL.path(visible)).then().statusCode(200).body("sharedWith", nullValue());
            assertProblem(put(Caller.BOB, Kind.BIOMODEL, visible, body("private")), 403, ProblemType.FORBIDDEN);
            assertEquals(PUBLIC, privacy(Kind.BIOMODEL, visible));
        } finally {
            update("DELETE FROM vc_specialusers WHERE id = 9101");
        }
    }

    @ParameterizedTest
    @EnumSource(Kind.class)
    public void anUnknownIdIsNotFound(Kind kind) throws Exception {
        assertProblem(as(Caller.BOB).get(kind.path("999999999")), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ALICE).get(kind.path("999999999")), 404, ProblemType.NOT_FOUND);
        assertProblem(put(Caller.BOB, kind, "999999999", body("public")), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ the owner's replace

    /** Private -> shared -> public -> private, as the owner; the response is what is stored, members sorted by name. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void theOwnerReplacesTheWholeSetting(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        Response shared = put(Caller.BOB, kind, key, body("shared", SUPPORT.getName(), OTHER_OWNER.getName(), ADMIN.getName()));
        shared.then().statusCode(200).body("visibility", equalTo("shared"));
        assertEquals(List.of(ADMIN.getName(), OTHER_OWNER.getName(), SUPPORT.getName()), sharedWithNames(shared), "sorted by name");
        assertEquals(Set.of(member(SUPPORT, false), member(OTHER_OWNER, false), member(ADMIN, false)), members(privacy(kind, key)));
        as(Caller.BOB).get(kind.path(key)).then().statusCode(200).body("sharedWith.userName", equalTo(sharedWithNames(shared)));

        put(Caller.BOB, kind, key, body("public")).then().statusCode(200).body("visibility", equalTo("public"))
                .body("sharedWith", equalTo(List.of()));
        assertEquals(PUBLIC, privacy(kind, key));
        put(Caller.BOB, kind, key, "{\"visibility\":\"private\"}").then().statusCode(200).body("visibility", equalTo("private"));
        assertEquals(PRIVATE, privacy(kind, key));
    }

    /** Only the version named changes: another version of the same owner keeps its own setting. */
    @Test
    public void onlyTheRequestedVersionChanges() throws Exception {
        KeyValue v1 = document(Kind.BIOMODEL, NAGIOS);
        KeyValue v2 = document(Kind.BIOMODEL, NAGIOS);
        put(Caller.BOB, Kind.BIOMODEL, v2, body("public")).then().statusCode(200);
        assertEquals(PRIVATE, privacy(Kind.BIOMODEL, v1));
        assertEquals(PUBLIC, privacy(Kind.BIOMODEL, v2));
    }

    /** P4-6: a published version stays public; changing its access is 409 document-published, and nothing is written. */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aPublishedVersionIsRefused(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        databaseServer().groupSetPublic(NAGIOS, kind.type, key);
        setVersionFlag(kind, key, VersionFlag.Published);
        Response response = put(Caller.BOB, kind, key, body("private"));
        assertProblem(response, 409, ProblemType.DOCUMENT_PUBLISHED);
        assertEquals(PUBLIC, privacy(kind, key), "nothing written");
        if (kind.hasCachedVcml()) {
            assertEquals(1, cachedVcmlRows(kind, key), "the cached VCML is kept");
        }
        // an archived version can still change (only published ones are frozen)
        KeyValue archived = document(kind, NAGIOS);
        setVersionFlag(kind, archived, VersionFlag.Archived);
        put(Caller.BOB, kind, archived, body("public")).then().statusCode(200).body("visibility", equalTo("public"));
    }

    // ------------------------------------------------------------------ request errors (status and problem type)

    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aMalformedIdIsInvalidId(Kind kind) throws Exception {
        Response get = as(Caller.BOB).get(kind.path("abc"));
        assertProblem(get, 400, ProblemType.VALIDATION_FAILED);
        get.then().body("errors[0].field", equalTo(kind == Kind.BIOMODEL ? "bioModelId" : kind == Kind.MATHMODEL ? "mathModelId"
                : kind == Kind.GEOMETRY ? "geometryId" : "imageId")).body("errors[0].code", equalTo(FieldError.INVALID_ID));
        assertProblem(put(Caller.BOB, kind, "0", body("public")), 400, ProblemType.VALIDATION_FAILED);
    }

    /** Every validation-failed code of §2.4, for a field each; a refused request writes nothing. */
    static Stream<Arguments> invalidBodies() {
        return Stream.of(
                Arguments.of("{}", "visibility", FieldError.REQUIRED),
                Arguments.of("{\"visibility\":\"everyone\"}", "visibility", FieldError.INVALID_VALUE),
                Arguments.of(body("private", "randomUser"), "sharedWith", FieldError.MEMBERS_NOT_ALLOWED),
                Arguments.of(body("public", "randomUser"), "sharedWith", FieldError.MEMBERS_NOT_ALLOWED),
                Arguments.of(body("shared"), "sharedWith", FieldError.MEMBERS_REQUIRED),
                Arguments.of("{\"visibility\":\"shared\",\"sharedWith\":[{\"userId\":\"5\"}]}", "sharedWith[0].userName", FieldError.REQUIRED),
                Arguments.of(body("shared", "randomUser", "noSuchVCellUser"), "sharedWith[1].userName", FieldError.UNKNOWN_USER),
                Arguments.of(body("shared", "vcellNagios"), "sharedWith[0].userName", FieldError.OWNER_IN_LIST),
                Arguments.of(body("shared", "randomUser", "randomUser"), "sharedWith[1].userName", FieldError.DUPLICATE_USER),
                Arguments.of("{\"visibility\":\"shared\",\"sharedWith\":[{\"userName\":\"randomUser\",\"userId\":\"4\"}]}",
                        "sharedWith[0].userId", FieldError.USER_ID_MISMATCH));
    }

    @ParameterizedTest(name = "{2}")
    @MethodSource("invalidBodies")
    public void anInvalidBodyIsValidationFailedAndWritesNothing(String body, String field, String code) throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        Response response = put(Caller.BOB, Kind.BIOMODEL, key, body);
        assertProblem(response, 400, ProblemType.VALIDATION_FAILED);
        response.then().body("errors[0].field", equalTo(field)).body("errors[0].code", equalTo(code));
        assertEquals(PRIVATE, privacy(Kind.BIOMODEL, key), "nothing written");
        assertEquals(1, cachedVcmlRows(Kind.BIOMODEL, key), "the cached VCML is kept");
    }

    @Test
    public void moreThan100UsersIsRequestTooLarge() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        String[] names = new String[101];
        for (int i = 0; i < names.length; i++) {
            names[i] = "user" + i;
        }
        assertProblem(put(Caller.BOB, Kind.BIOMODEL, key, body("shared", names)), 413, ProblemType.REQUEST_TOO_LARGE);
        assertEquals(PRIVATE, privacy(Kind.BIOMODEL, key));
    }

    /**
     * §5.3, the v2 side of {@code SharingCharacterizationTest}: the dialog's RPC loop with one unknown name applies the
     * other names; v2's one replace with the same list changes nothing.
     */
    @Test
    public void anEditWithOneUnknownNameChangesNothing() throws Exception {
        KeyValue viaRpc = document(Kind.BIOMODEL, NAGIOS);
        KeyValue viaV2 = document(Kind.BIOMODEL, NAGIOS);
        List<String> edit = List.of(OTHER_OWNER.getName(), "noSuchVCellUser", SUPPORT.getName());

        int failures = 0;
        for (String name : edit) {
            try {
                databaseServer().groupAddUser(NAGIOS, VersionableType.BioModelMetaData, viaRpc, name, false);
            } catch (DataAccessException | RuntimeException e) {
                failures++;
            }
        }
        assertEquals(1, failures);
        assertEquals(Set.of(member(OTHER_OWNER, false), member(SUPPORT, false)), members(privacy(Kind.BIOMODEL, viaRpc)),
                "RPC path: the edit is partly applied");

        Response response = put(Caller.BOB, Kind.BIOMODEL, viaV2, body("shared", edit.toArray(new String[0])));
        assertProblem(response, 400, ProblemType.VALIDATION_FAILED);
        response.then().body("errors[0].code", equalTo(FieldError.UNKNOWN_USER));
        assertEquals(PRIVATE, privacy(Kind.BIOMODEL, viaV2), "v2: nothing changes");
    }

    // ------------------------------------------------------------------ cached VCML

    /**
     * docs/database-design-patterns.md "Cached VCML": a change of access edits the version's row in place, so its
     * cached VCML row (which records the access of the save) is deleted in the same transaction, and the next read
     * rebuilds it with the new access. A request that changes nothing keeps it.
     */
    @ParameterizedTest
    @EnumSource(value = Kind.class, names = {"BIOMODEL", "MATHMODEL"})
    public void aChangeDeletesTheCachedVcmlAndTheNextReadHasTheNewAccess(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        assertInstanceOf(GroupAccessNone.class, vcmlAccess(kind, readVcml(kind, NAGIOS, key)));

        put(Caller.BOB, kind, key, body("shared", OTHER_OWNER.getName())).then().statusCode(200);
        assertEquals(0, cachedVcmlRows(kind, key), "the change deleted the cached VCML row");
        GroupAccess rebuilt = vcmlAccess(kind, readVcml(kind, OTHER_OWNER, key));
        assertEquals(1, cachedVcmlRows(kind, key), "the next read rebuilt it");
        GroupAccessSome some = assertInstanceOf(GroupAccessSome.class, rebuilt, "the rebuilt VCML records the new access");
        assertTrue(some.isNormalMember(OTHER_OWNER));

        put(Caller.BOB, kind, key, body("shared", OTHER_OWNER.getName())).then().statusCode(200);
        assertEquals(1, cachedVcmlRows(kind, key), "the same setting again writes nothing, the cached VCML included");
    }

    // ------------------------------------------------------------------ groups (design §2.6 step 4)

    /** Two versions shared with the same users, in any order, point at the same group; a different set gets another. */
    @Test
    public void aGroupIsReusedForAnExactMemberSet() throws Exception {
        KeyValue a = document(Kind.BIOMODEL, NAGIOS);
        KeyValue b = document(Kind.MATHMODEL, NAGIOS);
        KeyValue c = document(Kind.GEOMETRY, NAGIOS);
        put(Caller.BOB, Kind.BIOMODEL, a, body("shared", OTHER_OWNER.getName(), SUPPORT.getName())).then().statusCode(200);
        put(Caller.BOB, Kind.MATHMODEL, b, body("shared", SUPPORT.getName(), OTHER_OWNER.getName())).then().statusCode(200);
        put(Caller.BOB, Kind.GEOMETRY, c, body("shared", SUPPORT.getName())).then().statusCode(200);
        long group = privacy(Kind.BIOMODEL, a);
        assertEquals(group, privacy(Kind.MATHMODEL, b), "an exact member set reuses the group");
        assertNotEquals(group, privacy(Kind.GEOMETRY, c), "a subset is another group");
        assertEquals(Set.of(member(OTHER_OWNER, false), member(SUPPORT, false)), members(group));
    }

    /** A group with the same hash and other members is never reused (fixture users with chosen keys, see {@link #P}). */
    @Test
    public void aGroupWithTheSameHashAndOtherMembersIsNotReused() throws Exception {
        insertFixtureUsers();
        assertEquals(GroupAccess.calculateHash(new KeyValue[]{P.getID()}, new boolean[]{false}),
                GroupAccess.calculateHash(new KeyValue[]{Q.getID()}, new boolean[]{false}), "fixture: equal hashes");
        KeyValue withQ = document(Kind.BIOMODEL, NAGIOS);
        put(Caller.BOB, Kind.BIOMODEL, withQ, body("shared", Q.getName())).then().statusCode(200);
        long qGroup = privacy(Kind.BIOMODEL, withQ);

        KeyValue withP = document(Kind.BIOMODEL, NAGIOS);
        put(Caller.BOB, Kind.BIOMODEL, withP, body("shared", P.getName())).then().statusCode(200)
                .body("sharedWith.userName", equalTo(List.of(P.getName())));
        long pGroup = privacy(Kind.BIOMODEL, withP);
        assertNotEquals(qGroup, pGroup, "a group with the same hash and other members is not reused");
        assertEquals(Set.of(member(P, false)), members(pGroup));
        assertEquals(Set.of(member(Q, false)), members(qGroup), "the other group is unchanged");
    }

    /** P4-3: hidden members are never on the wire, and a shared replace keeps them; public and private drop them, as RPC does. */
    @Test
    public void hiddenMembersStayOffTheWireAndSurviveASharedReplace() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        long group = insertGroup(member(OTHER_OWNER, false), member(SUPPORT, true));
        update("UPDATE vc_biomodel SET privacy = ? WHERE id = ?", group, Long.parseLong(key.toString()));

        as(Caller.BOB).get(Kind.BIOMODEL.path(key)).then().statusCode(200)
                .body("sharedWith.userName", equalTo(List.of(OTHER_OWNER.getName())));
        put(Caller.BOB, Kind.BIOMODEL, key, body("shared", ADMIN.getName())).then().statusCode(200)
                .body("sharedWith.userName", equalTo(List.of(ADMIN.getName())));
        assertEquals(Set.of(member(ADMIN, false), member(SUPPORT, true)), members(privacy(Kind.BIOMODEL, key)),
                "the hidden member is still in the group");
        as(Caller.ALICE).get(Kind.BIOMODEL.path(key)).then().statusCode(200)
                .body("sharedWith.userName", equalTo(List.of(ADMIN.getName())));

        put(Caller.BOB, Kind.BIOMODEL, key, body("public")).then().statusCode(200);
        assertEquals(PUBLIC, privacy(Kind.BIOMODEL, key), "public: the group goes, hidden member included, as groupSetPublic does");
    }

    // ------------------------------------------------------------------ equivalence with RPC (design §5.2)

    /**
     * The same dialog edits, through today's RPC calls (one add or remove per name, as the permissions dialog sends
     * them) on one version and one {@code PUT} per edit on another: the stored {@code privacy}, and so the group rows
     * and hashes, are equal after every edit, and an existing group is reused by both.
     */
    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aSequenceOfEditsStoresWhatRpcStores(Kind kind) throws Exception {
        KeyValue viaRpc = document(kind, NAGIOS);
        KeyValue viaV2 = document(kind, NAGIOS);
        DatabaseServerImpl rpc = databaseServer();
        VersionableType t = kind.type;
        String member = OTHER_OWNER.getName();
        String admin = ADMIN.getName();
        String support = SUPPORT.getName();

        // add two users
        rpc.groupAddUser(NAGIOS, t, viaRpc, member, false);
        long firstRpcGroup = privacy(kind, viaRpc);
        rpc.groupAddUser(NAGIOS, t, viaRpc, admin, false);
        put(Caller.BOB, kind, viaV2, body("shared", member, admin)).then().statusCode(200);
        assertSameAccess(kind, viaRpc, viaV2, "two users added");
        // remove one
        rpc.groupRemoveUser(NAGIOS, t, viaRpc, member, false);
        put(Caller.BOB, kind, viaV2, body("shared", admin)).then().statusCode(200);
        assertSameAccess(kind, viaRpc, viaV2, "one removed");
        // add the support account
        rpc.groupAddUser(NAGIOS, t, viaRpc, support, false);
        put(Caller.BOB, kind, viaV2, body("shared", admin, support)).then().statusCode(200);
        assertSameAccess(kind, viaRpc, viaV2, "support added");
        // public, private
        rpc.groupSetPublic(NAGIOS, t, viaRpc);
        put(Caller.BOB, kind, viaV2, body("public")).then().statusCode(200);
        assertSameAccess(kind, viaRpc, viaV2, "public");
        rpc.groupSetPrivate(NAGIOS, t, viaRpc);
        put(Caller.BOB, kind, viaV2, body("private")).then().statusCode(200);
        assertSameAccess(kind, viaRpc, viaV2, "private");
        // share again: the group RPC created for the first add is reused by both
        rpc.groupAddUser(NAGIOS, t, viaRpc, member, false);
        put(Caller.BOB, kind, viaV2, body("shared", member)).then().statusCode(200);
        assertSameAccess(kind, viaRpc, viaV2, "shared again");
        assertEquals(firstRpcGroup, privacy(kind, viaV2), "an existing group is reused");

        // v2 first: a member set no group has yet (P is a fixture user, and every group holding it is deleted after
        // each test). RPC then reaches the same set one user at a time and must reuse the group v2 wrote, and RPC's
        // reader (the one prod's release uses for every document it loads) must build that group without error.
        insertFixtureUsers();
        assertEquals(0, count("SELECT COUNT(*) FROM vc_group WHERE userRef = ?", key(P)), "fixture: no group holds P");
        put(Caller.BOB, kind, viaV2, body("shared", P.getName(), admin)).then().statusCode(200);
        long v2Group = privacy(kind, viaV2);
        assertEquals(Set.of(member(P, false), member(ADMIN, false)), members(v2Group));
        rpc.groupSetPrivate(NAGIOS, t, viaRpc);
        rpc.groupAddUser(NAGIOS, t, viaRpc, admin, false);
        rpc.groupAddUser(NAGIOS, t, viaRpc, P.getName(), false);
        assertEquals(v2Group, privacy(kind, viaRpc), "RPC reuses the group v2 created");
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try {
            GroupAccessSome built = assertInstanceOf(GroupAccessSome.class,
                    cbit.vcell.modeldb.DbDriver.getGroupAccessFromGroupID(con, BigDecimal.valueOf(v2Group)),
                    "RPC's reader builds the group v2 wrote (its stored hash matches its rows)");
            assertTrue(built.isNormalMember(P) && built.isNormalMember(ADMIN));
            assertEquals(null, built.getHiddenGroupMembers(), "no hidden members");
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private void assertSameAccess(Kind kind, KeyValue viaRpc, KeyValue viaV2, String step) throws SQLException {
        long rpcPrivacy = privacy(kind, viaRpc);
        assertEquals(rpcPrivacy, privacy(kind, viaV2), step + ": the same privacy (group) as RPC");
        if (rpcPrivacy > PRIVATE) {
            assertEquals(1, count("SELECT COUNT(DISTINCT groupMemberHash) FROM vc_group WHERE groupid = ?", rpcPrivacy),
                    step + ": one hash per group");
        }
    }

    // ------------------------------------------------------------------ ETag and If-Match (P4-5)

    @ParameterizedTest
    @EnumSource(Kind.class)
    public void aStaleIfMatchIsPreconditionFailedAndWritesNothing(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        String etag = as(Caller.BOB).get(kind.path(key)).then().statusCode(200).extract().header("ETag");
        Response first = putIfMatch(Caller.BOB, kind, key, etag, body("shared", SUPPORT.getName()));
        first.then().statusCode(200);
        String newEtag = first.getHeader("ETag");
        assertNotEquals(etag, newEtag, "the ETag changes with the setting");
        assertEquals(newEtag, as(Caller.BOB).get(kind.path(key)).getHeader("ETag"), "the response's ETag is the stored setting's");

        long stored = privacy(kind, key);
        assertProblem(putIfMatch(Caller.BOB, kind, key, etag, body("public")), 412, ProblemType.PRECONDITION_FAILED);
        assertEquals(stored, privacy(kind, key), "a stale If-Match writes nothing");
        assertProblem(putIfMatch(Caller.BOB, kind, key, "W/" + newEtag, body("public")), 412, ProblemType.PRECONDITION_FAILED);
        assertEquals(stored, privacy(kind, key), "a weak tag never matches (RFC 9110 strong comparison)");

        putIfMatch(Caller.BOB, kind, key, "\"x\", " + newEtag, body("public")).then().statusCode(200).body("visibility", equalTo("public"));
        putIfMatch(Caller.BOB, kind, key, "*", body("private")).then().statusCode(200).body("visibility", equalTo("private"));
    }

    /** The ETag also stands for the curation state: archiving the version makes an ETag read before it stale. */
    @Test
    public void theEtagChangesWithTheCurationState() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        String etag = as(Caller.BOB).get(Kind.BIOMODEL.path(key)).getHeader("ETag");
        setVersionFlag(Kind.BIOMODEL, key, VersionFlag.Archived);
        assertNotEquals(etag, as(Caller.BOB).get(Kind.BIOMODEL.path(key)).getHeader("ETag"));
        assertProblem(putIfMatch(Caller.BOB, Kind.BIOMODEL, key, etag, body("public")), 412, ProblemType.PRECONDITION_FAILED);
    }

    // ------------------------------------------------------------------ races (the final UPDATE's conditions, §2.6 step 5)

    /**
     * The access changes between the PUT's read and its write, and the PUT sent If-Match: a transaction holds the
     * version's row with an uncommitted {@code privacy = public}; the PUT reads 'private' (the committed value) and
     * its ETag matches, then its locking read waits for the row lock; the other change commits; the locking read sees
     * a {@code privacy} that is no longer the one read, before any group row is inserted, and the PUT is 412 with
     * nothing written by it. (The guarded UPDATE's own conditions are the second line: with the confirmation removed,
     * this test still passes because the UPDATE refuses, and its rollback leaves no group row.)
     */
    @ParameterizedTest
    @EnumSource(value = Kind.class, names = {"BIOMODEL", "GEOMETRY"})
    public void aChangeBetweenTheReadAndTheWriteIsPreconditionFailedWithIfMatch(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        // no group holds P yet: an attempt that reached groupReplace would insert a new group before its UPDATE, so
        // the exact count below also catches a conflict path that commits instead of rolling back
        insertFixtureUsers();
        String etag = as(Caller.BOB).get(kind.path(key)).getHeader("ETag");
        int groupRows = count("SELECT COUNT(*) FROM vc_group", null);
        Response response = putWhileAnotherTransactionSets(kind, key, "privacy", PUBLIC, etag, body("shared", P.getName()));
        assertProblem(response, 412, ProblemType.PRECONDITION_FAILED);
        assertEquals(PUBLIC, privacy(kind, key), "the other change stands");
        assertEquals(groupRows, count("SELECT COUNT(*) FROM vc_group", null),
                "the refused attempt was rolled back: no group row of it is left");
        if (kind.hasCachedVcml()) {
            assertEquals(1, cachedVcmlRows(kind, key), "the refused PUT deleted no cached VCML");
        }
    }

    /** The same race without If-Match: the PUT reads the version again and applies the setting asked for (last writer wins). */
    @Test
    public void aChangeBetweenTheReadAndTheWriteIsRetriedWithoutIfMatch() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        Response response = putWhileAnotherTransactionSets(Kind.BIOMODEL, key, "privacy", PUBLIC, null, body("shared", SUPPORT.getName()));
        response.then().statusCode(200).body("visibility", equalTo("shared"));
        assertEquals(Set.of(member(SUPPORT, false)), members(privacy(Kind.BIOMODEL, key)));
        assertEquals(0, cachedVcmlRows(Kind.BIOMODEL, key));
    }

    /**
     * A curator publishes the version between the PUT's read and its write: the update's {@code versionFlag <>
     * published} condition matches no row, and the PUT is 409 document-published; the version stays public and
     * published, and its cached VCML row stays.
     */
    @ParameterizedTest
    @EnumSource(value = Kind.class, names = {"BIOMODEL", "GEOMETRY"})
    public void aPublishBetweenTheReadAndTheWriteIsDocumentPublished(Kind kind) throws Exception {
        KeyValue key = document(kind, NAGIOS);
        databaseServer().groupSetPublic(NAGIOS, kind.type, key);
        Response response = putWhileAnotherTransactionSets(kind, key, "versionFlag", VersionFlag.Published.getIntValue(), null,
                body("private"));
        assertProblem(response, 409, ProblemType.DOCUMENT_PUBLISHED);
        assertEquals(PUBLIC, privacy(kind, key), "a published version stays public");
        assertEquals(VersionFlag.Published.getIntValue(), queryLong("SELECT versionFlag FROM " + kind.table + " WHERE id = ?", key));
        if (kind.hasCachedVcml()) {
            assertEquals(1, cachedVcmlRows(kind, key));
        }
    }

    /**
     * The replace's row lock on PostgreSQL ({@code FOR NO KEY UPDATE}) does not conflict with the {@code FOR KEY SHARE}
     * that inserting a child row takes: another transaction holds an uncommitted insert of the version's cached VCML row
     * ({@code vc_biomodelxml.biomodelRef} references the version), as a concurrent reader rebuilding the cache does,
     * and the replace neither waits for it nor answers 503. With {@code FOR UPDATE} it would wait out the lock limit.
     */
    @Test
    public void aConcurrentCachedVcmlInsertDoesNotBlockTheReplace() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        long id = Long.parseLong(key.toString());
        update("DELETE FROM vc_biomodelxml WHERE biomodelRef = ?", id);   // biomodelRef is unique
        Object lock = new Object();
        Connection holder = agroalConnectionFactory.getConnection(lock);
        try {
            holder.setAutoCommit(false);
            try (PreparedStatement ps = holder.prepareStatement(
                    "INSERT INTO vc_biomodelxml (id, biomodelRef, bmxml, changeDate) VALUES (?, ?, 'x', CURRENT_TIMESTAMP)")) {
                ps.setLong(1, newKey());
                ps.setLong(2, id);
                assertEquals(1, ps.executeUpdate());
            }
            long started = System.currentTimeMillis();
            Response response = put(Caller.BOB, Kind.BIOMODEL, key, body("public"));
            response.then().statusCode(200).body("visibility", equalTo("public"));
            assertTrue(System.currentTimeMillis() - started < 2_500, "the replace did not wait for the child-row insert");
        } finally {
            holder.rollback();
            agroalConnectionFactory.release(holder, lock);
        }
        assertEquals(PUBLIC, privacy(Kind.BIOMODEL, key));
    }

    /**
     * A replace that changes nothing still confirms the row under a lock: the version is deleted between the PUT's read
     * and that confirmation (another transaction holds the row, deleted, and commits once the PUT waits for it), and
     * the PUT answers 404, not a server error.
     */
    @Test
    public void aNoOpReplaceOfAVersionDeletedMeanwhileIsNotFound() throws Exception {
        KeyValue key = document(Kind.GEOMETRY, NAGIOS);
        Response response = putWhileAnotherTransactionHolds(Kind.GEOMETRY, key, "DELETE FROM vc_geometry WHERE id = ?", null, null,
                body("private"), true);
        assertProblem(response, 404, ProblemType.NOT_FOUND);
    }

    /**
     * A replace that changes nothing, sent with If-Match, while another writer changes the version between the PUT's
     * read and its locked confirmation: 412, not a 200 whose body shows the other writer's setting.
     */
    @Test
    public void aNoOpReplaceWithIfMatchOfAVersionChangedMeanwhileIsPreconditionFailed() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        String etag = as(Caller.BOB).get(Kind.BIOMODEL.path(key)).getHeader("ETag");
        Response response = putWhileAnotherTransactionSets(Kind.BIOMODEL, key, "privacy", PUBLIC, etag, body("private"));
        assertProblem(response, 412, ProblemType.PRECONDITION_FAILED);
        assertEquals(PUBLIC, privacy(Kind.BIOMODEL, key), "the other writer's change stands");
        assertEquals(1, cachedVcmlRows(Kind.BIOMODEL, key));
    }

    /**
     * Another transaction holds the version's row lock past {@code vcell.api.sharing.lock-timeout-seconds} (3 s in
     * tests): the replace's locking read gives up, for a change and for no change alike, and the PUT answers
     * 503 service-unavailable with Retry-After; nothing is written.
     */
    @Test
    public void aRowLockHeldPastTheTimeoutIsServiceUnavailable() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, NAGIOS);
        String lockOnly = "UPDATE vc_biomodel SET versionFlag = versionFlag WHERE id = ?";
        for (String body : List.of(body("public"), body("private"))) {
            long started = System.currentTimeMillis();
            Response response = putWhileAnotherTransactionHolds(Kind.BIOMODEL, key, lockOnly, null, null, body, false);
            assertProblem(response, 503, ProblemType.SERVICE_UNAVAILABLE);
            response.then().header("Retry-After", notNullValue());
            assertTrue(System.currentTimeMillis() - started >= 2_500, "it waited for the configured timeout first");
            assertEquals(PRIVATE, privacy(Kind.BIOMODEL, key), "nothing written: " + body);
            assertEquals(1, cachedVcmlRows(Kind.BIOMODEL, key));
        }
        put(Caller.BOB, Kind.BIOMODEL, key, body("public")).then().statusCode(200);
    }

    /**
     * Readers other than the owner and administrators get an ETag made from what they are shown (key, visibility,
     * curation state): a change of the members alone does not move it, while the full ETag of an administrator does;
     * a change of visibility moves both.
     */
    @Test
    public void aReadersEtagDoesNotFollowTheMemberList() throws Exception {
        KeyValue key = document(Kind.BIOMODEL, Sharing.OTHER_SHARED_WITH_BOB);
        String member = as(Caller.BOB).get(Kind.BIOMODEL.path(key)).getHeader("ETag");
        String admin = as(Caller.ALICE).get(Kind.BIOMODEL.path(key)).getHeader("ETag");
        assertNotEquals(member, admin, "a reader's ETag is not the full one");

        databaseServer().groupAddUser(OTHER_OWNER, VersionableType.BioModelMetaData, key, SUPPORT.getName(), false);
        assertEquals(member, as(Caller.BOB).get(Kind.BIOMODEL.path(key)).getHeader("ETag"), "the members changed, not what bob is shown");
        String adminAfter = as(Caller.ALICE).get(Kind.BIOMODEL.path(key)).getHeader("ETag");
        assertNotEquals(admin, adminAfter, "the full ETag follows the members");

        databaseServer().groupSetPublic(OTHER_OWNER, VersionableType.BioModelMetaData, key);
        assertNotEquals(member, as(Caller.BOB).get(Kind.BIOMODEL.path(key)).getHeader("ETag"), "the visibility changed");
        assertNotEquals(adminAfter, as(Caller.ALICE).get(Kind.BIOMODEL.path(key)).getHeader("ETag"));
    }

    /**
     * Round 8, fix 4: revoking a share takes effect at once on the pod that made the change. The member's read is
     * cached by {@code AccessPolicy} (60 s); the replace forgets this pod's decisions about the version, so the next
     * read is 404, not the cached allow. (Other pods keep theirs for up to the TTL.) Not for a MathModel: the test
     * MathModel uses a geometry another user owns, so alice (the only owner with a login besides bob) cannot save it.
     */
    @ParameterizedTest
    @EnumSource(value = Kind.class, names = {"BIOMODEL", "GEOMETRY", "IMAGE"})
    public void aRevokedShareTakesEffectAtOnceOnThisPod(Kind kind) throws Exception {
        KeyValue key = document(kind, ADMIN);
        put(Caller.ALICE, kind, key, body("shared", NAGIOS.getName())).then().statusCode(200);
        as(Caller.BOB).get(kind.path(key)).then().statusCode(200).body("visibility", equalTo("shared"));   // cached: allowed

        put(Caller.ALICE, kind, key, "{\"visibility\":\"private\"}").then().statusCode(200);
        assertProblem(as(Caller.BOB).get(kind.path(key)), 404, ProblemType.NOT_FOUND);
    }

    /**
     * PUTs {@code body} as the owner while another transaction holds the version's row with an uncommitted
     * {@code column = value}; commits that transaction once the PUT's update is waiting for the row lock (PostgreSQL's
     * pg_stat_activity), and returns the PUT's response.
     */
    private Response putWhileAnotherTransactionSets(Kind kind, KeyValue key, String column, long value, String ifMatch, String body)
            throws Exception {
        return putWhileAnotherTransactionHolds(kind, key, "UPDATE " + kind.table + " SET " + column + " = ? WHERE id = ?",
                value, ifMatch, body, true);
    }

    /**
     * PUTs {@code body} as the owner while another transaction holds the version's row lock, taken by
     * {@code holderSql} (its last parameter is the version's key; {@code value}, if not null, the first), uncommitted.
     * Once the PUT waits for that lock, the other transaction commits ({@code commit}), or, without {@code commit},
     * keeps the lock until the PUT has answered and then rolls back. Returns the PUT's response.
     */
    private Response putWhileAnotherTransactionHolds(Kind kind, KeyValue key, String holderSql, Long value, String ifMatch,
                                                     String body, boolean commit) throws Exception {
        RequestSpecification owner = as(Caller.BOB);
        if (ifMatch != null) {
            owner = owner.header("If-Match", ifMatch);
        }
        RequestSpecification request = owner.contentType(ContentType.JSON).body(body);
        Object lock = new Object();
        Connection holder = agroalConnectionFactory.getConnection(lock);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            holder.setAutoCommit(false);
            int holderPid;
            try (PreparedStatement ps = holder.prepareStatement("SELECT pg_backend_pid()"); ResultSet rs = ps.executeQuery()) {
                rs.next();
                holderPid = rs.getInt(1);
            }
            try (PreparedStatement ps = holder.prepareStatement(holderSql)) {
                int i = 1;
                if (value != null) {
                    ps.setLong(i++, value);
                }
                ps.setLong(i, Long.parseLong(key.toString()));
                assertEquals(1, ps.executeUpdate());
            }
            Future<Response> put = pool.submit(() -> request.put(kind.path(key)));
            long deadline = System.currentTimeMillis() + 30_000;
            while (!aSessionWaitsForTheLockOf(holderPid, kind)) {
                if (put.isDone()) {
                    holder.rollback();
                    throw new AssertionError("the PUT finished without waiting for the row: " + put.get().asString());
                }
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError("the PUT never waited for the row lock");
                }
                Thread.sleep(50);
            }
            if (commit) {
                holder.commit();
                return put.get(60, TimeUnit.SECONDS);
            }
            Response response = put.get(60, TimeUnit.SECONDS);
            holder.rollback();
            return response;
        } finally {
            pool.shutdownNow();
            agroalConnectionFactory.release(holder, lock);
        }
    }

    /**
     * True while a session waits for a lock that this test's holder transaction ({@code holderPid}) holds, on a statement
     * against {@code kind}'s table. The holder locks only the one version's row, so this matches only a wait for that
     * key (the statements' values are bind parameters, so the key is not in their text).
     */
    private boolean aSessionWaitsForTheLockOf(int holderPid, Kind kind) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                + " AND ? = ANY(pg_blocking_pids(pid)) AND query ILIKE ?")) {
            ps.setInt(1, holderPid);
            ps.setString(2, "%" + kind.table + " %");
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

    // ------------------------------------------------------------------ database helpers

    record Member(long userRef, boolean hidden) { }

    private static Member member(User user, boolean hidden) {
        return new Member(key(user), hidden);
    }

    private static long key(User user) {
        return Long.parseLong(user.getID().toString());
    }

    private long newKey() throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try {
            long key = Long.parseLong(agroalConnectionFactory.getKeyFactory().getNewKey(con).toString());
            con.commit();
            return key;
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private long privacy(Kind kind, KeyValue key) throws SQLException {
        return queryLong("SELECT privacy FROM " + kind.table + " WHERE id = ?", key);
    }

    private int cachedVcmlRows(Kind kind, KeyValue key) throws SQLException {
        return (int) queryLong("SELECT COUNT(*) FROM " + kind.xmlTable + " WHERE " + kind.xmlRef + " = ?", key);
    }

    private void setVersionFlag(Kind kind, KeyValue key, VersionFlag flag) throws SQLException {
        update("UPDATE " + kind.table + " SET versionFlag = ? WHERE id = ?", flag.getIntValue(), Long.parseLong(key.toString()));
    }

    private Set<Member> members(long groupId) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement("SELECT userRef, isHiddenFromOwner FROM vc_group WHERE groupid = ?")) {
            ps.setLong(1, groupId);
            Set<Member> members = new HashSet<>();
            int rows = 0;
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    members.add(new Member(rs.getLong(1), rs.getLong(2) != 0));
                    rows++;
                }
            }
            con.commit();
            assertEquals(members.size(), rows, "group " + groupId + " has no duplicate rows");
            return members;
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    /** A new group whose rows are {@code members}, with their hash. Returns its group id. */
    private long insertGroup(Member... members) throws SQLException {
        KeyValue[] refs = new KeyValue[members.length];
        boolean[] hidden = new boolean[members.length];
        for (int i = 0; i < members.length; i++) {
            refs[i] = new KeyValue(Long.toString(members[i].userRef()));
            hidden[i] = members[i].hidden();
        }
        BigDecimal hash = GroupAccess.calculateHash(refs, hidden);
        long groupId = newKey();
        for (Member m : members) {
            update("INSERT INTO vc_group VALUES (?, ?, ?, ?, ?)", newKey(), groupId, m.userRef(), m.hidden() ? 1 : 0, hash);
        }
        return groupId;
    }

    private void insertFixtureUsers() throws SQLException {
        for (User user : List.of(P, Q)) {
            update("INSERT INTO vc_userinfo (id, userid, password, email, firstname, notify, insertDate, digestpw)"
                    + " VALUES (?, ?, 'x', 'x@example.com', 'x', 'off', CURRENT_TIMESTAMP, 'x')", key(user), user.getName());
        }
    }

    /** Deletes every group with a fixture user as a whole (a cascade would leave the group's other rows), then the users. */
    private void deleteFixtureUsers() throws SQLException {
        for (User user : List.of(P, Q)) {
            update("DELETE FROM vc_group WHERE groupid IN (SELECT groupid FROM vc_group WHERE userRef = ?)", key(user));
        }
        for (User user : List.of(P, Q)) {
            update("DELETE FROM vc_userinfo WHERE id = ?", key(user));
        }
    }

    private long queryLong(String sql, KeyValue key) throws SQLException {
        return queryLong(sql, Long.parseLong(key.toString()));
    }

    private int count(String sql, Long param) throws SQLException {
        return (int) queryLong(sql, param);
    }

    private long queryLong(String sql, Long param) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            if (param != null) {
                ps.setLong(1, param);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                long value = rs.getLong(1);
                con.commit();
                return value;
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private void update(String sql, Object... params) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                if (params[i] == null) {
                    ps.setNull(i + 1, java.sql.Types.BIGINT);
                } else {
                    ps.setObject(i + 1, params[i]);
                }
            }
            ps.executeUpdate();
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }
}
