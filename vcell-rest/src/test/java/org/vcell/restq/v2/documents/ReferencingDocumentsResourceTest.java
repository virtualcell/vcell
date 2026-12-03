package org.vcell.restq.v2.documents;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.PropertyLoader;
import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;
import com.atlassian.oai.validator.restassured.OpenApiValidationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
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
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.documents.ReferencingDocumentMapper;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.TokenMangler;
import org.vcell.util.document.BioModelChildSummary;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelChildSummary;
import org.vcell.util.document.ReferenceQuerySpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

/**
 * HTTP-level tests of the reference lists and the document geometries (docs/api-v2-database-families-design.md §2.1
 * #13-#16, §2.2, §2.5, §2.8; build step 5): the access matrix, rows hidden and counted, cross-owner references, keyset
 * paging where several applications share a {@code (savedAt, documentId)}, forged cursors, {@code limit} bounds,
 * equivalence with RPC {@code findReferences} (the dialogs' flat list), no write on {@code GET} (P4-10), and the
 * document geometries. Every response is validated against the committed spec, tools/openapi.yaml.
 *
 * <p>Fixtures are rows written straight into the test database with keys of their own, removed after each test. Users:
 * bob's login is linked to {@code vcellNagios} (no special claims), alice's to {@code Administrator} (in
 * {@code admins}); {@code randomUser}, with no login, owns the other documents.
 */
@QuarkusTest
public class ReferencingDocumentsResourceTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User BOB = TestEndpointUtils.vcellNagiosUser;
    static final User ADMIN = TestEndpointUtils.administratorUser;
    static final User OTHER = TestEndpointUtils.randomUser;
    static final long PUBLIC = 0, PRIVATE = 1;

    /** Keys of this test's rows: far above the key sequence, different on every run (the policy caches decisions). */
    private static final AtomicLong NEXT_KEY = new AtomicLong(9_000_000_000L + (System.currentTimeMillis() % 100_000) * 10_000);

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    ReferencingDocumentsService referencingDocumentsService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();
    final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    /** Rows this test wrote, as (table, id), in insertion order. */
    private final List<Object[]> written = new ArrayList<>();
    private long extent;
    private long model;
    private LocalDateTime clock = LocalDateTime.of(2026, 3, 1, 9, 0, 0);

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
        extent = key();
        insert("vc_geomextent", "id, extentX, extentY, extentZ", extent, 1, 1, 1);
        model = version("vc_model", "", OTHER, PRIVATE, "model");
    }

    @AfterEach
    public void tearDown() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try {
            for (int i = written.size() - 1; i >= 0; i--) {
                try (PreparedStatement ps = con.prepareStatement("DELETE FROM " + written.get(i)[0] + " WHERE id = ?")) {
                    ps.setLong(1, (Long) written.get(i)[1]);
                    ps.executeUpdate();
                }
            }
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
        written.clear();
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

    static String geometryPath(Object id) {
        return "/api/v2/geometries/" + id + "/referencing-documents";
    }

    static String fieldDataPath(Object id) {
        return "/api/v2/field-data/" + id + "/referencing-documents";
    }

    private static void assertProblem(Response response, int status, ProblemType type) {
        response.then().statusCode(status).contentType(Problem.MEDIA_TYPE)
                .body("type", equalTo(type.type())).body("status", equalTo(status));
    }

    private ReferencingDocumentPage page(Response response) throws Exception {
        response.then().statusCode(200).contentType(ContentType.JSON);
        return json.readValue(response.asString(), ReferencingDocumentPage.class);
    }

    // ------------------------------------------------------------------ the access matrix (design §2.5, row 13)

    /** How the asked-about geometry is owned and shared. */
    enum GeometryCase {
        /** bob's private geometry; used by bob's private BioModel and randomUser's private BioModel. */
        OWN,
        /** randomUser's geometry shared with bob's group; used as OWN's, mirrored. */
        SHARED_WITH_BOB,
        /** randomUser's public geometry. */
        PUBLIC,
        /** randomUser's private geometry, used by randomUser's public BioModel (bob reaches it through the document). */
        REACHABLE,
        /** randomUser's private geometry used only by randomUser's private BioModel. */
        NOT_READABLE
    }

    /** A geometry fixture: the geometry, a readable-to-its-owner version that uses it, and one owned by the other user. */
    record GeometryFixture(long geometry, long ownersVersion, long othersVersion) { }

    private GeometryFixture geometryFixture(GeometryCase c) throws Exception {
        User geometryOwner = c == GeometryCase.OWN ? BOB : OTHER;
        long privacy = switch (c) {
            case OWN, REACHABLE, NOT_READABLE -> PRIVATE;
            case SHARED_WITH_BOB -> group(BOB);
            case PUBLIC -> PUBLIC;
        };
        long g = geometry(geometryOwner, privacy, "G " + c, 3);
        long math = math(geometryOwner, g);
        User otherOwner = geometryOwner == BOB ? OTHER : BOB;
        long ownersPrivacy = c == GeometryCase.REACHABLE ? PUBLIC : PRIVATE;
        long ownersVersion = bioModel(geometryOwner, ownersPrivacy, app(geometryOwner, "own app", g, math));
        long othersVersion = c == GeometryCase.NOT_READABLE || c == GeometryCase.REACHABLE
                ? bioModel(geometryOwner, PRIVATE, app(geometryOwner, "second app", g, math))
                : bioModel(otherOwner, PRIVATE, app(otherOwner, "others app", g, math));
        return new GeometryFixture(g, ownersVersion, othersVersion);
    }

    static Stream<Arguments> geometryMatrix() {
        // caller, case, status, the versions it lists (o = the geometry owner's, x = the other one), unreadableCount
        return Stream.of(
                Arguments.of("anonymous", Caller.ANONYMOUS, GeometryCase.PUBLIC, 401, "", null),
                Arguments.of("unlinked login", Caller.UNLINKED_LOGIN, GeometryCase.PUBLIC, 403, "", null),
                Arguments.of("owner: own version listed, the other user's private one hidden and counted",
                        Caller.BOB, GeometryCase.OWN, 200, "o", 1),
                Arguments.of("group member: bob's own version listed, the owner's private one hidden, no count",
                        Caller.BOB, GeometryCase.SHARED_WITH_BOB, 200, "x", null),
                Arguments.of("other user, public geometry: own version listed, owner's private one hidden, no count",
                        Caller.BOB, GeometryCase.PUBLIC, 200, "x", null),
                Arguments.of("other user, reaches the geometry through a public document (cross-owner): only that one",
                        Caller.BOB, GeometryCase.REACHABLE, 200, "o", null),
                Arguments.of("other user, not readable", Caller.BOB, GeometryCase.NOT_READABLE, 404, "", null),
                Arguments.of("admin, not owner: every version, count 0", Caller.ALICE, GeometryCase.NOT_READABLE, 200, "ox", 0),
                Arguments.of("admin, a shared geometry", Caller.ALICE, GeometryCase.SHARED_WITH_BOB, 200, "ox", 0));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("geometryMatrix")
    public void geometryMatrix(String row, Caller caller, GeometryCase c, int status, String listed, Integer unreadable) throws Exception {
        GeometryFixture f = geometryFixture(c);
        Response response = as(caller).get(geometryPath(f.geometry()));
        switch (status) {
            case 401 -> { assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED); return; }
            case 403 -> { assertProblem(response, 403, ProblemType.ACCOUNT_NOT_LINKED); return; }
            case 404 -> { assertProblem(response, 404, ProblemType.NOT_FOUND); return; }
            default -> { }
        }
        ReferencingDocumentPage page = page(response);
        Set<String> expected = new HashSet<>();
        if (listed.contains("o")) expected.add(Long.toString(f.ownersVersion()));
        if (listed.contains("x")) expected.add(Long.toString(f.othersVersion()));
        Set<String> actual = new HashSet<>();
        page.items().forEach(i -> actual.add(i.documentId()));
        assertEquals(expected, actual, row + ": listed versions");
        assertEquals(unreadable, page.unreadableCount(), row + ": unreadableCount");
        assertNull(page.nextCursor());
        // like the count, given to the owner and administrators only
        assertEquals(unreadable == null ? null : Boolean.FALSE, page.hasUnlinkedReferences(), row + ": hasUnlinkedReferences");
    }

    static Stream<Arguments> fieldDataMatrix() {
        return Stream.of(
                Arguments.of("anonymous", Caller.ANONYMOUS, true, 401),
                Arguments.of("unlinked login", Caller.UNLINKED_LOGIN, true, 403),
                Arguments.of("owner", Caller.BOB, true, 200),
                Arguments.of("other user (field data has no sharing)", Caller.BOB, false, 404),
                Arguments.of("admin, not owner", Caller.ALICE, false, 200));
    }

    /** Row 14: the field data's owner and administrators only. Bob's field data is used by bob's and randomUser's versions. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fieldDataMatrix")
    public void fieldDataMatrix(String row, Caller caller, boolean bobsFieldData, int status) throws Exception {
        User owner = bobsFieldData ? BOB : OTHER;
        long x = fieldData(owner);
        long g = geometry(owner, PRIVATE, "fd geometry", 2);
        long math = math(owner, g);
        link(math, x);
        long ownersVersion = mathModel(owner, PRIVATE, math, null);
        User other = owner == BOB ? OTHER : BOB;
        long othersVersion = bioModel(other, PRIVATE, app(other, "fd app", g, math));
        Response response = as(caller).get(fieldDataPath(x));
        switch (status) {
            case 401 -> { assertProblem(response, 401, ProblemType.NOT_AUTHENTICATED); return; }
            case 403 -> { assertProblem(response, 403, ProblemType.ACCOUNT_NOT_LINKED); return; }
            case 404 -> { assertProblem(response, 404, ProblemType.NOT_FOUND); return; }
            default -> { }
        }
        ReferencingDocumentPage page = page(response);
        Set<String> ids = new HashSet<>();
        page.items().forEach(i -> ids.add(i.documentId()));
        if (caller == Caller.ALICE) {
            assertEquals(Set.of(Long.toString(ownersVersion), Long.toString(othersVersion)), ids, row);
            assertEquals(0, page.unreadableCount());
        } else {
            assertEquals(Set.of(Long.toString(ownersVersion)), ids, row + ": the other user's private version is hidden");
            assertEquals(1, page.unreadableCount(), row + ": and counted for the owner");
        }
    }

    @Test
    public void unknownAndMalformedIds() throws Exception {
        assertProblem(as(Caller.BOB).get(geometryPath(99_999_999_999L)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ALICE).get(geometryPath(99_999_999_999L)), 404, ProblemType.NOT_FOUND);
        assertProblem(as(Caller.ALICE).get(fieldDataPath(99_999_999_999L)), 404, ProblemType.NOT_FOUND);
        for (String bad : new String[]{"abc", "0", "-5", "1.5", "12345678901234567890"}) {
            Response r = as(Caller.BOB).get(geometryPath(bad));
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            r.then().body("errors[0].field", equalTo("geometryId")).body("errors[0].code", equalTo(FieldError.INVALID_ID));
            as(Caller.BOB).get(fieldDataPath(bad)).then().statusCode(400).body("errors[0].field", equalTo("fieldDataId"));
        }
    }

    // ------------------------------------------------------------------ paging (design §2.2)

    /**
     * Seven rows for one geometry, all readable by its owner: a BioModel version with three applications and another
     * with two, both saved at the same second, a MathModel saved at that second too, and an older BioModel. Read with
     * every limit from 1 to 8, the pages hold every row once, in key order; the last page has no cursor.
     */
    @Test
    public void pagingSkipsAndRepeatsNothingWhenApplicationsShareAKey() throws Exception {
        long g = geometry(BOB, PRIVATE, "paged", 3);
        long math = math(BOB, g);
        long[] apps1 = {app(BOB, "a1", g, math), app(BOB, "a2", g, math), app(BOB, "a3", g, math)};
        long[] apps2 = {app(BOB, "b1", g, math), app(BOB, "b2", g, math)};
        long app3 = app(BOB, "c1", g, math);
        LocalDateTime same = LocalDateTime.of(2026, 4, 1, 12, 0, 0);
        clock = same;
        long b1 = bioModel(BOB, PRIVATE, apps1);
        clock = same;
        long b2 = bioModel(BOB, PRIVATE, apps2);
        clock = same;
        long m1 = mathModel(BOB, PRIVATE, math, null);
        clock = same.minusDays(1);
        long b3 = bioModel(BOB, PRIVATE, app3);

        List<ReferencingDocument> all = readAll(Caller.BOB, geometryPath(g), 500);
        assertEquals(7, all.size(), "every (version, application) once: " + all);
        // newest first, then the document key, then the application key, all descending
        List<String> order = all.stream().map(d -> d.documentId() + "/" + d.applicationName()).toList();
        assertEquals(List.of(m1 + "/null", b2 + "/b2", b2 + "/b1", b1 + "/a3", b1 + "/a2", b1 + "/a1", b3 + "/c1"), order);
        for (int limit = 1; limit <= 8; limit++) {
            assertEquals(all, readAll(Caller.BOB, geometryPath(g), limit), "limit " + limit);
        }
    }

    /** Rows the caller cannot read are skipped and counted on the page they fall in; cursors are opaque. */
    @Test
    public void unreadableRowsAreCountedPerPageAndCursorsAreOpaque() throws Exception {
        long g = geometry(BOB, PUBLIC, "mixed", 3);
        long math = math(BOB, g);
        // newest to oldest: randomUser's private, bob's, randomUser's private twice, bob's, randomUser's private
        long a1 = app(OTHER, "r1", g, math), a2 = app(BOB, "b2", g, math), a3 = app(OTHER, "r3", g, math);
        long a4 = app(OTHER, "r4", g, math), a5 = app(BOB, "b5", g, math), a6 = app(OTHER, "r6", g, math);
        clock = LocalDateTime.of(2026, 5, 5, 10, 0, 0);
        long r1 = bioModel(OTHER, PRIVATE, a1);
        clock = LocalDateTime.of(2026, 5, 4, 10, 0, 0);
        long b2 = bioModel(BOB, PRIVATE, a2);
        clock = LocalDateTime.of(2026, 5, 3, 10, 0, 0);
        long r3 = bioModel(OTHER, PRIVATE, a3);
        clock = LocalDateTime.of(2026, 5, 2, 10, 0, 0);
        long r4 = bioModel(OTHER, PRIVATE, a4);
        clock = LocalDateTime.of(2026, 5, 1, 10, 0, 0);
        long b5 = bioModel(BOB, PRIVATE, a5);
        clock = LocalDateTime.of(2026, 4, 30, 10, 0, 0);
        long r6 = bioModel(OTHER, PRIVATE, a6);

        // limit 1: page 1 = r1 (counted) + b2; page 2 = r3, r4 (counted) + b5; page 3 = r6 (counted), empty, last
        ReferencingDocumentPage p1 = page(as(Caller.BOB).queryParam("limit", 1).get(geometryPath(g)));
        assertEquals(List.of(Long.toString(b2)), ids(p1));
        assertEquals(1, p1.unreadableCount());
        assertNotNull(p1.nextCursor());
        ReferencingDocumentPage p2 = page(as(Caller.BOB).queryParam("limit", 1).queryParam("cursor", p1.nextCursor()).get(geometryPath(g)));
        assertEquals(List.of(Long.toString(b5)), ids(p2));
        assertEquals(2, p2.unreadableCount());
        assertNotNull(p2.nextCursor());
        ReferencingDocumentPage p3 = page(as(Caller.BOB).queryParam("limit", 1).queryParam("cursor", p2.nextCursor()).get(geometryPath(g)));
        assertEquals(List.of(), ids(p3));
        assertEquals(1, p3.unreadableCount());
        assertNull(p3.nextCursor());
        // cursors are opaque: no key or date in them
        for (String c : new String[]{p1.nextCursor(), p2.nextCursor()}) {
            String decoded = new String(java.util.Base64.getUrlDecoder().decode(c), java.nio.charset.StandardCharsets.ISO_8859_1);
            for (long id : new long[]{r1, b2, r3, r4, b5, r6}) {
                assertFalse(decoded.contains(Long.toString(id)), "cursor shows a key");
            }
            assertFalse(decoded.contains("2026"), "cursor shows a date");
        }
        // the whole list at once: both of bob's, four counted
        ReferencingDocumentPage whole = page(as(Caller.BOB).get(geometryPath(g)));
        assertEquals(List.of(Long.toString(b2), Long.toString(b5)), ids(whole));
        assertEquals(4, whole.unreadableCount());
    }

    /**
     * vc_biomodelsimcontext has no unique constraint: an application linked twice to one version is one row, and the
     * rows after it still come. With limit 2 the first read asks for three rows and gets A, A, B (two after
     * deduplication); stopping there would lose C.
     */
    /**
     * With the normal budget, a page of one item over rows the caller cannot read takes one read of the reference
     * query, not one per hidden row (each read asks for the rest of the budget).
     */
    @Test
    public void hiddenRowsCostOneReadNotOnePerRow() throws Exception {
        long g = geometry(BOB, PUBLIC, "all hidden", 3);
        long math = math(BOB, g);
        long[] hiddenApps = new long[12];
        for (int i = 0; i < hiddenApps.length; i++) {
            hiddenApps[i] = app(OTHER, "h" + i, g, math);
        }
        for (int i = 0; i < hiddenApps.length; i++) {
            clock = LocalDateTime.of(2026, 8, 20 - i, 10, 0, 0);
            bioModel(OTHER, PRIVATE, hiddenApps[i]);
        }
        long before = referencingDocumentsService.queryReads();
        ReferencingDocumentPage p = page(as(Caller.BOB).queryParam("limit", 1).get(geometryPath(g)));
        long reads = referencingDocumentsService.queryReads() - before;
        assertEquals(List.of(), p.items());
        assertNull(p.nextCursor(), "every row examined in one request");
        assertTrue(reads >= 1 && reads <= 2, "reads of the reference query: " + reads);
    }

    @Test
    public void aDuplicatedLinkRowNeitherRepeatsNorEndsTheList() throws Exception {
        long g = geometry(BOB, PRIVATE, "duplicated", 3);
        long math = math(BOB, g);
        long appA = app(BOB, "a", g, math), appB = app(BOB, "b", g, math), appC = app(BOB, "c", g, math);
        clock = LocalDateTime.of(2026, 6, 3, 10, 0, 0);
        long a = bioModel(BOB, PRIVATE, appA);
        insert("vc_biomodelsimcontext", "id, biomodelRef, simContextRef", key(), a, appA);   // the same link again
        clock = LocalDateTime.of(2026, 6, 2, 10, 0, 0);
        long b = bioModel(BOB, PRIVATE, appB);
        clock = LocalDateTime.of(2026, 6, 1, 10, 0, 0);
        long cc = bioModel(BOB, PRIVATE, appC);
        List<String> expected = List.of(Long.toString(a), Long.toString(b), Long.toString(cc));
        for (int limit = 1; limit <= 4; limit++) {
            assertEquals(expected, readAll(Caller.BOB, geometryPath(g), limit).stream().map(ReferencingDocument::documentId).toList(),
                    "limit " + limit);
        }
    }

    /**
     * A request examines a bounded number of rows; past it the page ends, short or empty, with a cursor, and the counts
     * of all pages add up. The budget is lowered to 2 for this test (the rule gives 400 to 2,000).
     */
    @Test
    public void theScanIsBoundedAndAPageCanBeEmptyWithACursor() throws Exception {
        long g = geometry(BOB, PUBLIC, "bounded", 3);
        long math = math(BOB, g);
        long[] hiddenApps = {app(OTHER, "h1", g, math), app(OTHER, "h2", g, math), app(OTHER, "h3", g, math),
                app(OTHER, "h4", g, math), app(OTHER, "h5", g, math)};
        long bobsApp = app(BOB, "mine", g, math);
        for (int i = 0; i < hiddenApps.length; i++) {
            clock = LocalDateTime.of(2026, 7, 10 - i, 10, 0, 0);
            bioModel(OTHER, PRIVATE, hiddenApps[i]);
        }
        clock = LocalDateTime.of(2026, 7, 1, 10, 0, 0);
        long mine = bioModel(BOB, PRIVATE, bobsApp);
        referencingDocumentsService.overrideScanBudget(2);
        try {
            List<Integer> counts = new ArrayList<>();
            List<Integer> sizes = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            List<Long> reads = new ArrayList<>();
            String cursor = null;
            do {
                RequestSpecification r = as(Caller.BOB).queryParam("limit", 10);
                if (cursor != null) {
                    r = r.queryParam("cursor", cursor);
                }
                long before = referencingDocumentsService.queryReads();
                ReferencingDocumentPage p = page(r.get(geometryPath(g)));
                reads.add(referencingDocumentsService.queryReads() - before);
                counts.add(p.unreadableCount());
                sizes.add(p.items().size());
                ids.addAll(ids(p));
                cursor = p.nextCursor();
            } while (cursor != null && counts.size() < 20);
            assertEquals(List.of(0, 0, 1), sizes, "two empty pages with a cursor, then bob's row");
            assertEquals(List.of(2, 2, 1), counts, "every hidden row counted once");
            assertEquals(List.of(Long.toString(mine)), ids);
            assertTrue(reads.stream().allMatch(n -> n >= 1 && n <= 2), "one or two reads of the query per request: " + reads);
        } finally {
            referencingDocumentsService.overrideScanBudget(null);
        }
    }

    /**
     * A page whose last examined row was saved before 1970 (a date no cursor holds) is served with nextCursor null and a
     * WARN, instead of carrying a cursor that the next request refuses with 400 (as the job listing does since #2367).
     * Negative control (recorded in the PR): without the encoder's range check, page 1 carries a cursor and this test
     * fails.
     */
    @Test
    public void aLastRowNoCursorCanHoldEndsThePage() throws Exception {
        long g = geometry(BOB, PRIVATE, "old versions", 3);
        long math = math(BOB, g);
        long newApp = app(BOB, "new", g, math), oldApp = app(BOB, "old", g, math), olderApp = app(BOB, "older", g, math);
        clock = LocalDateTime.of(2026, 9, 1, 10, 0, 0);
        long recent = bioModel(BOB, PRIVATE, newApp);
        clock = LocalDateTime.of(1960, 1, 1, 0, 0, 0);
        long old = bioModel(BOB, PRIVATE, oldApp);
        clock = LocalDateTime.of(1950, 1, 1, 0, 0, 0);
        bioModel(BOB, PRIVATE, olderApp);
        // two rows fit, a third follows: the page ends at the 1960 version, whose date cannot be a cursor
        ReferencingDocumentPage p = page(as(Caller.BOB).queryParam("limit", 2).get(geometryPath(g)));
        assertEquals(List.of(Long.toString(recent), Long.toString(old)), ids(p));
        assertNull(p.nextCursor(), "no cursor that would answer 400");
    }

    @Test
    public void forgedCursorsAndLimitsAreRefused() throws Exception {
        long g = geometry(BOB, PRIVATE, "limits", 3);
        long other = geometry(BOB, PRIVATE, "another", 3);
        long math = math(BOB, g);
        bioModel(BOB, PRIVATE, app(BOB, "l1", g, math));
        bioModel(BOB, PRIVATE, app(BOB, "l2", g, math));
        long x = fieldData(BOB);
        String issued = page(as(Caller.BOB).queryParam("limit", 1).get(geometryPath(g))).nextCursor();
        assertNotNull(issued);
        as(Caller.BOB).queryParam("cursor", issued).get(geometryPath(g)).then().statusCode(200);
        // a position written by hand, in the cursor's old plain form, is not a cursor
        String handWritten = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("r1|2026-01-01T00:00|5|6".getBytes());
        // one character of an issued cursor changed
        char c = issued.charAt(issued.length() / 2);
        String altered = issued.substring(0, issued.length() / 2) + (c == 'A' ? 'B' : 'A') + issued.substring(issued.length() / 2 + 1);
        for (String forged : new String[]{"garbage", "cjF8", handWritten, altered, issued + "A", issued.substring(4)}) {
            Response r = as(Caller.BOB).queryParam("cursor", forged).get(geometryPath(g));
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            r.then().body("errors[0].field", equalTo("cursor")).body("errors[0].code", equalTo(FieldError.INVALID_CURSOR));
        }
        // a cursor opens only for the listing that issued it
        assertProblem(as(Caller.BOB).queryParam("cursor", issued).get(geometryPath(other)), 400, ProblemType.VALIDATION_FAILED);
        assertProblem(as(Caller.BOB).queryParam("cursor", issued).get(fieldDataPath(x)), 400, ProblemType.VALIDATION_FAILED);
        for (String limit : new String[]{"0", "501", "-1"}) {
            Response r = as(Caller.BOB).queryParam("limit", limit).get(geometryPath(g));
            assertProblem(r, 400, ProblemType.VALIDATION_FAILED);
            r.then().body("errors[0].field", equalTo("limit")).body("errors[0].code", equalTo(FieldError.OUT_OF_RANGE));
        }
        as(Caller.BOB).queryParam("limit", "ten").get(geometryPath(g)).then().statusCode(400)
                .body("errors[0].code", equalTo(FieldError.INVALID_VALUE));
        as(Caller.BOB).queryParam("limit", "500").get(geometryPath(g)).then().statusCode(200);
        as(Caller.BOB).queryParam("limit", "1").get(geometryPath(g)).then().statusCode(200);
    }

    // ------------------------------------------------------------------ equivalence with RPC and no write

    /**
     * For a geometry whose referencing versions bob can all read, the endpoint's rows equal the flat list the desktop
     * builds from RPC {@code findReferences} ({@link ReferencingDocumentMapper}, the dialogs' walk): a version with
     * two applications, an application that reaches the geometry only through its math (not listed), a branched
     * geometry and a MathModel. All are bob's: RPC refuses the whole call ("References Not Accessible") when any
     * referencing version belongs to someone else, even a public or shared one ({@code DBTopLevel.findReferences}
     * reads them with {@code bAll = false}, the caller's own only). Cross-owner rows are compared with the walk
     * itself in {@code ReferencingDocumentsSqlTest}.
     */
    @Test
    public void geometryRowsEqualRpcFindReferences() throws Exception {
        long g = geometry(BOB, PRIVATE, "rpc", 3);
        long branch = geometry(BOB, PRIVATE, "rpc branch", 3);
        update("UPDATE vc_geometry SET versionPRef = ? WHERE id = ?", g, branch);
        long elsewhere = geometry(BOB, PRIVATE, "elsewhere", 2);
        long math = math(BOB, g);
        long mathElsewhere = math(BOB, elsewhere);
        bioModel(BOB, PRIVATE, app(BOB, "two-a", g, mathElsewhere), app(BOB, "two-b", g, math));
        bioModel(BOB, PRIVATE, app(BOB, "only through its math", elsewhere, math));
        bioModel(BOB, PRIVATE, app(BOB, "on the branch", branch, mathElsewhere));
        mathModel(BOB, PRIVATE, math, null);

        DatabaseServerImpl rpc = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        ReferencingDocumentPage fromRpc = ReferencingDocumentMapper.toPage(
                rpc.findReferences(BOB, new ReferenceQuerySpec(VersionableType.Geometry, new KeyValue(Long.toString(g)))), false);
        List<ReferencingDocument> fromV2 = readAll(Caller.BOB, geometryPath(g), 2);
        assertEquals(4, fromRpc.items().size(), "fixture: " + fromRpc.items());
        assertEquals(rowsAsText(fromRpc.items()), rowsAsText(fromV2));
        // the walk on PostgreSQL keeps only the day of savedAt (VersionTable.getDate); v2 keeps the time
        for (ReferencingDocument d : fromV2) {
            assertEquals(0, d.savedAt().getSecond());
        }
    }

    /**
     * Field data: the rows equal RPC's for its owner, and the {@code GET} deletes nothing. A math description that links
     * the field data and that no document uses is reported by {@code hasUnlinkedReferences} only when no version uses it,
     * and stays in the database (RPC's {@code findReferences} would delete it first, {@code cleanupDeletedReferences}).
     */
    @Test
    public void fieldDataRowsEqualRpcAndTheGetWritesNothing() throws Exception {
        long x = fieldData(BOB);
        long g = geometry(BOB, PRIVATE, "fd", 2);
        long math = math(BOB, g);
        link(math, x);
        long branched = math(BOB, g);
        update("UPDATE vc_math SET versionPRef = ? WHERE id = ?", math, branched);
        bioModel(BOB, PRIVATE, app(BOB, "fd one", g, math), app(BOB, "fd two", g, branched));
        mathModel(BOB, PRIVATE, branched, null);

        DatabaseServerImpl rpc = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        ExternalDataIdentifier edi = new ExternalDataIdentifier(new KeyValue(Long.toString(x)), BOB, "fd");
        ReferencingDocumentPage fromRpc = ReferencingDocumentMapper.toPage(rpc.findReferences(BOB, new ReferenceQuerySpec(edi)), true);
        List<ReferencingDocument> fromV2 = readAll(Caller.BOB, fieldDataPath(x), 1);
        assertEquals(3, fromRpc.items().size(), "fixture: " + fromRpc.items());
        assertEquals(rowsAsText(fromRpc.items()), rowsAsText(fromV2));

        // an orphan: field data linked only by a math description that no document uses
        long orphanX = fieldData(BOB);
        long orphanMath = math(BOB, g);
        link(orphanMath, orphanX);
        long orphanApp = app(BOB, "unlinked", g, orphanMath);
        int before = count("SELECT COUNT(*) FROM vc_math WHERE id = ?", orphanMath) + count("SELECT COUNT(*) FROM vc_simcontext WHERE id = ?", orphanApp)
                + count("SELECT COUNT(*) FROM vc_mathdescextdata WHERE extDataRef = ?", orphanX);
        ReferencingDocumentPage orphan = page(as(Caller.BOB).get(fieldDataPath(orphanX)));
        assertEquals(List.of(), orphan.items());
        assertTrue(orphan.hasUnlinkedReferences(), "an unlinked math still uses it");
        assertEquals(0, orphan.unreadableCount());
        int after = count("SELECT COUNT(*) FROM vc_math WHERE id = ?", orphanMath) + count("SELECT COUNT(*) FROM vc_simcontext WHERE id = ?", orphanApp)
                + count("SELECT COUNT(*) FROM vc_mathdescextdata WHERE extDataRef = ?", orphanX);
        assertEquals(3, before);
        assertEquals(before, after, "GET deletes nothing (P4-10)");
        // the same as the walk's rule
        assertEquals(ReferencingDocumentMapper.toPage(new DatabaseServerImplWalk(agroalConnectionFactory).fieldData(BOB, orphanX), true)
                .hasUnlinkedReferences(), orphan.hasUnlinkedReferences());

        // field data nothing links: no row, nothing unlinked
        long unused = fieldData(BOB);
        ReferencingDocumentPage none = page(as(Caller.BOB).get(fieldDataPath(unused)));
        assertEquals(List.of(), none.items());
        assertFalse(none.hasUnlinkedReferences());
    }

    /** A geometry no version uses but an application no BioModel links still does: hasUnlinkedReferences. */
    @Test
    public void geometryUsedOnlyByUnlinkedRows() throws Exception {
        long g = geometry(BOB, PRIVATE, "unlinked", 3);
        long math = math(BOB, g);
        app(BOB, "no BioModel links me", g, math);
        ReferencingDocumentPage page = page(as(Caller.BOB).get(geometryPath(g)));
        assertEquals(List.of(), page.items());
        assertTrue(page.hasUnlinkedReferences());
        long unused = geometry(BOB, PRIVATE, "unused", 3);
        assertFalse(page(as(Caller.BOB).get(geometryPath(unused))).hasUnlinkedReferences());
        // a reader who is not the owner is not told: null, whether or not rows exist that they cannot see
        long others = geometry(OTHER, PUBLIC, "others unlinked", 3);
        app(OTHER, "no BioModel links me either", others, math(OTHER, others));
        ReferencingDocumentPage reader = page(as(Caller.BOB).get(geometryPath(others)));
        assertNull(reader.hasUnlinkedReferences());
        assertNull(reader.unreadableCount());
        assertEquals(Boolean.TRUE, page(as(Caller.ALICE).get(geometryPath(others))).hasUnlinkedReferences(), "an administrator is told");
    }

    // ------------------------------------------------------------------ document geometries (#15, #16)

    static Stream<Arguments> documentGeometriesMatrix() {
        return Stream.of(
                Arguments.of("anonymous, public", Caller.ANONYMOUS, PUBLIC, 200),
                Arguments.of("anonymous, private", Caller.ANONYMOUS, PRIVATE, 404),
                Arguments.of("unlinked login, public", Caller.UNLINKED_LOGIN, PUBLIC, 200),
                Arguments.of("unlinked login, private", Caller.UNLINKED_LOGIN, PRIVATE, 404),
                Arguments.of("group member", Caller.BOB, -1L, 200),
                Arguments.of("other user, public", Caller.BOB, PUBLIC, 200),
                Arguments.of("other user, not readable", Caller.BOB, PRIVATE, 404),
                Arguments.of("admin, not owner", Caller.ALICE, PRIVATE, 200));
    }

    /** Rows 15 and 16 for randomUser's documents (bob is never the owner here; an owner reads his own as any reader). */
    @ParameterizedTest(name = "{0}")
    @MethodSource("documentGeometriesMatrix")
    public void documentGeometriesMatrix(String row, Caller caller, long privacy, int status) throws Exception {
        long p = privacy == -1L ? group(BOB) : privacy;
        long g3 = geometry(OTHER, PRIVATE, "cell3d", 3);
        long g0 = geometry(OTHER, PRIVATE, BioModelChildSummary.COMPARTMENTAL_GEO_STR, 0);
        long m3 = math(OTHER, g3);
        long m0 = math(OTHER, g0);
        long bm = bioModel(OTHER, p, new BioModelChildSummary(new String[]{"compartmental", "spatial"},
                        new BioModelChildSummary.MathType[]{BioModelChildSummary.MathType.Deterministic, BioModelChildSummary.MathType.Deterministic},
                        new String[]{"", ""}, new String[][]{{}, {}}, new String[][]{{}, {}}, new String[0],
                        new String[]{BioModelChildSummary.COMPARTMENTAL_GEO_STR, "cell3d"}, new int[]{0, 3}),
                app(OTHER, "compartmental", g0, m0), app(OTHER, "spatial", g3, m3));
        long mm = mathModel(OTHER, p, m3, new MathModelChildSummary(BioModelChildSummary.MathType.Deterministic, "cell3d", 3,
                new String[0], new String[0], new String[0]));
        Response b = as(caller).get("/api/v2/biomodels/" + bm + "/geometries");
        Response m = as(caller).get("/api/v2/mathmodels/" + mm + "/geometries");
        if (status == 404) {
            assertProblem(b, 404, ProblemType.NOT_FOUND);
            assertProblem(m, 404, ProblemType.NOT_FOUND);
            return;
        }
        b.then().statusCode(200).contentType(ContentType.JSON)
                .body("geometries.size()", equalTo(1))
                .body("geometries[0].applicationName", equalTo("spatial"))
                .body("geometries[0].geometryId", equalTo(Long.toString(g3)))
                .body("geometries[0].geometryName", equalTo("cell3d"))
                .body("geometries[0].dimension", equalTo(3));
        m.then().statusCode(200).contentType(ContentType.JSON)
                .body("geometries.size()", equalTo(1))
                .body("geometries[0].applicationName", nullValue())
                .body("geometries[0].geometryId", equalTo(Long.toString(g3)))
                .body("geometries[0].dimension", equalTo(3));
    }

    /** The document geometries equal what RPC's {@code ModelGeometryOP} answers per application; a compartmental MathModel has none. */
    @Test
    public void documentGeometriesEqualModelGeometryOp() throws Exception {
        long g2 = geometry(BOB, PRIVATE, "slice", 2);
        long g3 = geometry(BOB, PRIVATE, "cube", 3);
        long g0 = geometry(BOB, PRIVATE, BioModelChildSummary.COMPARTMENTAL_GEO_STR, 0);
        long m2 = math(BOB, g2), m3 = math(BOB, g3), m0 = math(BOB, g0);
        String[] apps = {"z cube", "a slice", "compartments"};   // the summary's order, not the name order
        long bm = bioModel(BOB, PRIVATE, new BioModelChildSummary(apps,
                        new BioModelChildSummary.MathType[]{BioModelChildSummary.MathType.Deterministic, BioModelChildSummary.MathType.Deterministic, BioModelChildSummary.MathType.Deterministic},
                        new String[]{"", "", ""}, new String[][]{{}, {}, {}}, new String[][]{{}, {}, {}}, new String[0],
                        new String[]{"cube", "slice", BioModelChildSummary.COMPARTMENTAL_GEO_STR}, new int[]{3, 2, 0}),
                app(BOB, "z cube", g3, m3), app(BOB, "a slice", g2, m2), app(BOB, "compartments", g0, m0));
        as(Caller.BOB).get("/api/v2/biomodels/" + bm + "/geometries").then().statusCode(200)
                .body("geometries.applicationName", equalTo(List.of("z cube", "a slice")))
                .body("geometries.geometryId", equalTo(List.of(Long.toString(g3), Long.toString(g2))));
        DatabaseServerImpl rpc = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        org.vcell.util.document.BioModelInfo info = rpc.getBioModelInfo(BOB, new KeyValue(Long.toString(bm)));
        for (Map.Entry<String, Long> e : Map.of("z cube", g3, "a slice", g2).entrySet()) {
            cbit.vcell.numericstest.ModelGeometryOPResults r = (cbit.vcell.numericstest.ModelGeometryOPResults)
                    rpc.doTestSuiteOP(BOB, new cbit.vcell.numericstest.ModelGeometryOP(info, e.getKey()));
            assertEquals(new KeyValue(Long.toString(e.getValue())), r.getGeometryKey(), e.getKey());
        }
        long compartmental = mathModel(BOB, PRIVATE, m0, new MathModelChildSummary(BioModelChildSummary.MathType.Deterministic,
                BioModelChildSummary.COMPARTMENTAL_GEO_STR, 0, new String[0], new String[0], new String[0]));
        as(Caller.BOB).get("/api/v2/mathmodels/" + compartmental + "/geometries").then().statusCode(200)
                .body("geometries.size()", equalTo(0));
        // no stored summary (damaged rows only): answered from the links, by application name
        update("UPDATE vc_biomodel SET childSummarySML = NULL WHERE id = ?", bm);
        as(Caller.BOB).get("/api/v2/biomodels/" + bm + "/geometries").then().statusCode(200)
                .body("geometries.applicationName", equalTo(List.of("a slice", "z cube")));
        assertProblem(as(Caller.BOB).get("/api/v2/biomodels/abc/geometries"), 400, ProblemType.VALIDATION_FAILED);
        assertProblem(as(Caller.BOB).get("/api/v2/mathmodels/99999999999/geometries"), 404, ProblemType.NOT_FOUND);
    }

    // ------------------------------------------------------------------ the generated Java client (style §3.1.1)

    /** #13-#16 through the generated Java client, which works on the vcell-api-dto records, paging with its cursor. */
    @Test
    public void generatedClientReadsEveryEndpoint() throws Exception {
        long g = geometry(BOB, PRIVATE, "client", 3);
        long math = math(BOB, g);
        long[] apps = {app(BOB, "c1", g, math), app(BOB, "c2", g, math), app(BOB, "c3", g, math)};
        long bm = bioModel(BOB, PRIVATE, new BioModelChildSummary(new String[]{"c1", "c2", "c3"},
                        new BioModelChildSummary.MathType[]{BioModelChildSummary.MathType.Deterministic, BioModelChildSummary.MathType.Deterministic, BioModelChildSummary.MathType.Deterministic},
                        new String[]{"", "", ""}, new String[][]{{}, {}, {}}, new String[][]{{}, {}, {}}, new String[0],
                        new String[]{"client", "client", "client"}, new int[]{3, 3, 3}), apps);
        long mm = mathModel(BOB, PRIVATE, math, new MathModelChildSummary(BioModelChildSummary.MathType.Deterministic, "client", 3,
                new String[0], new String[0], new String[0]));
        long x = fieldData(BOB);
        link(math, x);

        org.vcell.restclient.ApiClient client = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(client);
        org.vcell.restclient.api.GeometriesApi geometries = new org.vcell.restclient.api.GeometriesApi(client);
        List<ReferencingDocument> read = new ArrayList<>();
        String cursor = null;
        do {
            ReferencingDocumentPage p = geometries.listGeometryReferencingDocuments(Long.toString(g), cursor, 2);
            read.addAll(p.items());
            assertEquals(0, p.unreadableCount());
            cursor = p.nextCursor();
        } while (cursor != null);
        assertEquals(4, read.size(), "three applications and the MathModel: " + read);
        assertEquals(4, new org.vcell.restclient.api.FieldDataApi(client).listFieldDataReferencingDocuments(Long.toString(x), null, null).items().size());
        assertEquals(3, new org.vcell.restclient.api.BioModelsApi(client).listBioModelGeometries(Long.toString(bm)).geometries().size());
        assertEquals(Long.toString(g), new org.vcell.restclient.api.MathModelsApi(client).listMathModelGeometries(Long.toString(mm))
                .geometries().get(0).geometryId());
        org.vcell.restclient.ApiException notFound = org.junit.jupiter.api.Assertions.assertThrows(org.vcell.restclient.ApiException.class,
                () -> geometries.listGeometryReferencingDocuments("99999999999", null, null));
        assertEquals(404, notFound.getCode());
    }

    // ------------------------------------------------------------------ helpers: reading

    private List<ReferencingDocument> readAll(Caller caller, String path, int limit) throws Exception {
        List<ReferencingDocument> all = new ArrayList<>();
        String cursor = null;
        for (int pages = 0; pages < 100; pages++) {
            RequestSpecification r = as(caller).queryParam("limit", limit);
            if (cursor != null) {
                r = r.queryParam("cursor", cursor);
            }
            ReferencingDocumentPage p = page(r.get(path));
            assertTrue(p.items().size() <= limit);
            all.addAll(p.items());
            cursor = p.nextCursor();
            if (cursor == null) {
                return all;
            }
        }
        throw new AssertionError("more than 100 pages");
    }

    private static List<String> ids(ReferencingDocumentPage page) {
        return page.items().stream().map(ReferencingDocument::documentId).toList();
    }

    /** A row without the time of day: the RPC walk keeps only the day on PostgreSQL. */
    private static List<String> rowsAsText(List<ReferencingDocument> rows) {
        return rows.stream().map(d -> d.kind().value() + " " + d.documentId() + " " + d.name() + " " + d.ownerName()
                + " " + d.applicationName() + " " + d.savedAt().toLocalDate()).sorted().toList();
    }

    // ------------------------------------------------------------------ helpers: fixtures

    private long key() {
        return NEXT_KEY.incrementAndGet();
    }

    private long geometry(User owner, long privacy, String name, int dimension) throws SQLException {
        return version("vc_geometry", ", dimension, originX, originY, originZ, extentRef", owner, privacy, name,
                dimension, 0, 0, 0, extent);
    }

    private long math(User owner, long geometry) throws SQLException {
        return version("vc_math", ", geometryRef, language", owner, PRIVATE, "math", geometry, "x");
    }

    private long app(User owner, String name, long geometry, long math) throws SQLException {
        return version("vc_simcontext", ", mathRef, modelRef, geometryRef", owner, PRIVATE, name, math, model, geometry);
    }

    private long bioModel(User owner, long privacy, long... apps) throws SQLException {
        return bioModel(owner, privacy, null, apps);
    }

    private long bioModel(User owner, long privacy, BioModelChildSummary summary, long... apps) throws SQLException {
        long id = version("vc_biomodel", ", modelRef, childSummarySML", owner, privacy, "bm " + System.nanoTime(),
                model, summary == null ? null : TokenMangler.getSQLEscapedString(summary.toDatabaseSerialization()));
        for (long app : apps) {
            insert("vc_biomodelsimcontext", "id, biomodelRef, simContextRef", key(), id, app);
        }
        return id;
    }

    private long mathModel(User owner, long privacy, long math, MathModelChildSummary summary) throws SQLException {
        return version("vc_mathmodel", ", mathRef, childSummarySML", owner, privacy, "mm " + System.nanoTime(),
                math, summary == null ? null : TokenMangler.getSQLEscapedString(summary.toDatabaseSerialization()));
    }

    private long fieldData(User owner) throws SQLException {
        long id = key();
        insert("vc_externaldata", "id, ownerRef, externaldataname", id, Long.parseLong(owner.getID().toString()), "fd" + id);
        return id;
    }

    private void link(long math, long fieldData) throws SQLException {
        insert("vc_mathdescextdata", "id, mathDescRef, extDataRef", key(), math, fieldData);
    }

    /** A group holding {@code member}, with the hash the RPC walk checks. */
    private long group(User member) throws SQLException {
        long groupId = key();
        KeyValue m = member.getID();
        insert("vc_group", "id, groupid, userRef, isHiddenFromOwner, groupMemberHash", key(), groupId,
                Long.parseLong(m.toString()), 0, GroupAccess.calculateHash(new KeyValue[]{m}, new boolean[]{false}));
        return groupId;
    }

    /** A versioned row; each one is saved a minute after the previous unless the test set {@link #clock}. */
    private long version(String table, String extraColumns, User owner, long privacy, String name, Object... extra) throws SQLException {
        long id = key();
        Object[] values = new Object[8 + extra.length];
        values[0] = id;
        values[1] = name;
        values[2] = Long.parseLong(owner.getID().toString());
        values[3] = privacy;
        values[4] = Timestamp.valueOf(clock);
        values[5] = 0;
        values[6] = id;
        values[7] = null;
        System.arraycopy(extra, 0, values, 8, extra.length);
        clock = clock.plusMinutes(1);
        insert(table, "id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, versionAnnot" + extraColumns, values);
        return id;
    }

    private void insert(String table, String columns, Object... values) throws SQLException {
        String sql = "INSERT INTO " + table + " (" + columns + ") VALUES (" + "?, ".repeat(values.length - 1) + "?)";
        execute(sql, values);
        written.add(new Object[]{table, (Long) values[0]});
    }

    private void update(String sql, Object... values) throws SQLException {
        execute(sql, values);
    }

    private void execute(String sql, Object... values) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                Object v = values[i];
                if (v == null) {
                    ps.setNull(i + 1, java.sql.Types.VARCHAR);
                } else if (v instanceof Long l) {
                    ps.setLong(i + 1, l);
                } else if (v instanceof Integer n) {
                    ps.setInt(i + 1, n);
                } else if (v instanceof java.math.BigDecimal d) {
                    ps.setBigDecimal(i + 1, d);
                } else if (v instanceof Timestamp t) {
                    ps.setTimestamp(i + 1, t);
                } else {
                    ps.setString(i + 1, v.toString());
                }
            }
            ps.executeUpdate();
            con.commit();
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    private int count(String sql, long key) throws SQLException {
        Object lock = new Object();
        Connection con = agroalConnectionFactory.getConnection(lock);
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setLong(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                int n = rs.getInt(1);
                con.commit();
                return n;
            }
        } finally {
            agroalConnectionFactory.release(con, lock);
        }
    }

    /** RPC's walk for field data without the sweep that {@code findReferences} runs first (which would delete the orphan). */
    static final class DatabaseServerImplWalk {
        private final AgroalConnectionFactory factory;

        DatabaseServerImplWalk(AgroalConnectionFactory factory) {
            this.factory = factory;
        }

        org.vcell.util.document.ReferenceQueryResult fieldData(User owner, long x) throws Exception {
            Object lock = new Object();
            Connection con = factory.getConnection(lock);
            try {
                KeyValue[] maths = cbit.vcell.modeldb.DbDriver.getMathDescKeysForExternalData(con, owner, new KeyValue(Long.toString(x)));
                org.vcell.util.document.VersionableFamily merged = null;
                for (KeyValue k : maths) {
                    org.vcell.util.document.VersionableFamily vf = cbit.vcell.modeldb.DbDriver.getAllReferences(con,
                            factory.getDatabaseSyntax(), VersionableType.MathDescription, k);
                    if (merged == null) {
                        merged = vf;
                    } else {
                        for (org.vcell.util.document.VersionableRelationship r : vf.getDependantRelationships()) {
                            merged.addDependantRelationship(r);
                        }
                    }
                }
                con.commit();
                return merged == null ? null : new org.vcell.util.document.ReferenceQueryResult(merged);
            } finally {
                factory.release(con, lock);
            }
        }
    }
}
