package org.vcell.restq;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.modeldb.BioModelReferenceRep;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.modeldb.MathModelReferenceRep;
import cbit.vcell.modeldb.PublicationRep;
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
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

/**
 * The curator's publish with the Q-2 tightening (docs/api-v2-database-families-design.md §2.7, "The curator path";
 * build step 4b): v1 {@code PUT /api/v1/publications/{id}/publish} and the legacy v0 publication resource, which both
 * reach {@code DatabaseServerImpl.publishDirectly} → {@code DbDriver.publishDirectly}.
 *
 * <ul>
 * <li>every key must be linked to the publication, every version archived (or already published) and public;</li>
 * <li>all or nothing: one refused version leaves every listed version, and its cached VCML row, as it was;</li>
 * <li>{@code versionFlag} only: publish never writes {@code privacy};</li>
 * <li>the precondition is in the {@code UPDATE} itself, so a version made private between the check and the
 * update is refused, and the versions updated before it are rolled back.</li>
 * </ul>
 *
 * <p>The curator is alice's login, linked to {@code Administrator} (in the database's {@code publicationEditors}). The
 * documents belong to {@code randomUser}, who has no login: a curator publishes other owners' versions. v1 responses
 * are validated against the committed spec, tools/openapi.yaml.
 */
@QuarkusTest
public class PublishModelsTest {

    static final OpenApiValidationFilter RESPONSES_MATCH_THE_SPEC = new OpenApiValidationFilter(
            OpenApiInteractionValidator.createForSpecificationUrl(Path.of("../tools/openapi.yaml").toAbsolutePath().toString())
                    .withLevelResolver(LevelResolver.create().withLevel("validation.request", ValidationReport.Level.IGNORE).build())
                    .build());

    static final User CURATOR = TestEndpointUtils.administratorUser;
    static final User OWNER = TestEndpointUtils.randomUser;

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();

    private final List<KeyValue> publications = new ArrayList<>();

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
    public void before() throws Exception {
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    /** Other test classes count publications, so each one made here is deleted. */
    @AfterEach
    public void after() throws Exception {
        for (KeyValue pub : publications) {
            databaseServer().deletePublicationRep(pub, CURATOR);
        }
        publications.clear();
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ fixtures

    enum Kind {
        BIOMODEL(VersionableType.BioModelMetaData, "vc_biomodel", "vc_biomodelxml", "biomodelref"),
        MATHMODEL(VersionableType.MathModelMetaData, "vc_mathmodel", "vc_mathmodelxml", "mathmodelref");

        final VersionableType type;
        final String table;
        final String xmlTable;
        final String xmlRef;

        Kind(VersionableType type, String table, String xmlTable, String xmlRef) {
            this.type = type;
            this.table = table;
            this.xmlTable = xmlTable;
            this.xmlRef = xmlRef;
        }
    }

    /** How the owner left the version. */
    enum Prepared { ARCHIVED_PUBLIC, CURRENT_PUBLIC, ARCHIVED_PRIVATE, ARCHIVED_SHARED }

    record Doc(Kind kind, KeyValue key) { }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
    }

    /** A saved version of {@link #OWNER}'s, prepared as given by the owner's own calls, with its cached VCML row. */
    private Doc document(Kind kind, Prepared prepared) throws Exception {
        KeyValue key;
        String name = "Publish " + System.nanoTime();
        if (kind == Kind.BIOMODEL) {
            BioModel model = TestEndpointUtils.getTestBioModel();
            model.setName(name);
            key = bioModelRestService.save(OWNER, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey();
        } else {
            MathModel model = TestEndpointUtils.getTestMathModel();
            model.setName(name);
            key = XmlHelper.XMLToMathModel(new XMLSource(databaseServer().saveMathModel(OWNER,
                    new BigString(XmlHelper.mathModelToXML(model)), null).toString())).getVersion().getVersionKey();
        }
        DatabaseServerImpl db = databaseServer();
        switch (prepared) {
            case ARCHIVED_PUBLIC, CURRENT_PUBLIC -> db.groupSetPublic(OWNER, kind.type, key);
            case ARCHIVED_SHARED -> db.groupAddUser(OWNER, kind.type, key, TestEndpointUtils.vcellNagiosUser.getName(), false);
            case ARCHIVED_PRIVATE -> { }
        }
        if (prepared != Prepared.CURRENT_PUBLIC) {
            CurateSpec archive = kind == Kind.BIOMODEL
                    ? new CurateSpec(db.getBioModelInfo(OWNER, key), CurateSpec.ARCHIVE)
                    : new CurateSpec(db.getMathModelInfo(OWNER, key), CurateSpec.ARCHIVE);
            db.curate(OWNER, archive);
        }
        readVcml(kind, key); // rebuilds the cached row the archive deleted
        assertEquals(1, cachedVcmlRows(kind, key), "fixture: the cached VCML row exists");
        return new Doc(kind, key);
    }

    /** A publication linking the given versions, saved by the curator (writes vc_publicationmodellink). */
    private KeyValue publication(Doc... docs) throws Exception {
        List<BioModelReferenceRep> bms = new ArrayList<>();
        List<MathModelReferenceRep> mms = new ArrayList<>();
        for (Doc d : docs) {
            if (d.kind == Kind.BIOMODEL) bms.add(new BioModelReferenceRep(d.key, null, null, null, null));
            else mms.add(new MathModelReferenceRep(d.key, null, null, null));
        }
        PublicationRep rep = new PublicationRep(null, "publish test", new String[]{"author"}, 2026, "citation", null, null, null,
                null, bms.toArray(new BioModelReferenceRep[0]), mms.toArray(new MathModelReferenceRep[0]), null, new java.util.Date());
        KeyValue pub = databaseServer().savePublicationRep(rep, CURATOR);
        publications.add(pub);
        return pub;
    }

    private RequestSpecification curator() throws Exception {
        TestEndpointUtils.mapApiClientToAdmin(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.alice));
        return given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.alice.name()));
    }

    /** v1 publish with the listed keys; {@code docs} empty sends no body (publish every linked version). */
    private Response publishV1(RequestSpecification as, KeyValue pub, Doc... docs) {
        RequestSpecification request = as.contentType(ContentType.JSON);
        if (docs.length > 0) {
            List<String> bms = new ArrayList<>();
            List<String> mms = new ArrayList<>();
            for (Doc d : docs) (d.kind == Kind.BIOMODEL ? bms : mms).add(d.key.toString());
            request = request.body("{\"biomodelKeys\":[" + String.join(",", bms) + "],\"mathmodelKeys\":[" + String.join(",", mms) + "]}");
        }
        return request.put("/api/v1/publications/" + pub + "/publish");
    }

    /** The call the legacy v0 publication resource makes (RestDatabaseService.publishDirectly delegates to it). */
    private void publishV0(KeyValue pub, Doc... docs) throws Exception {
        List<KeyValue> bms = new ArrayList<>();
        List<KeyValue> mms = new ArrayList<>();
        for (Doc d : docs) (d.kind == Kind.BIOMODEL ? bms : mms).add(d.key);
        databaseServer().publishDirectly(pub, bms.toArray(new KeyValue[0]), mms.toArray(new KeyValue[0]), CURATOR);
    }

    private String readVcml(Kind kind, KeyValue key) throws Exception {
        BigString xml = kind == Kind.BIOMODEL ? databaseServer().getBioModelXML(OWNER, key) : databaseServer().getMathModelXML(OWNER, key);
        return xml.toString();
    }

    private int vcmlVersionFlag(Doc d) throws Exception {
        String vcml = readVcml(d.kind, d.key);
        return d.kind == Kind.BIOMODEL
                ? XmlHelper.XMLToBioModel(new XMLSource(vcml)).getVersion().getFlag().getIntValue()
                : XmlHelper.XMLToMathModel(new XMLSource(vcml)).getVersion().getFlag().getIntValue();
    }

    private int cachedVcmlRows(Kind kind, KeyValue key) throws SQLException {
        return queryInt("SELECT COUNT(*) FROM " + kind.xmlTable + " WHERE " + kind.xmlRef + " = ?", key);
    }

    private int versionFlag(Doc d) throws SQLException {
        return queryInt("SELECT versionFlag FROM " + d.kind.table + " WHERE id = ?", d.key);
    }

    private int privacy(Doc d) throws SQLException {
        return queryInt("SELECT privacy FROM " + d.kind.table + " WHERE id = ?", d.key);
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

    private void assertPublished(Doc d) throws Exception {
        assertEquals(VersionFlag.Published.getIntValue(), versionFlag(d), d + " published");
        assertEquals(0, privacy(d), d + " still public");
        assertEquals(0, cachedVcmlRows(d.kind, d.key), d + ": the cached VCML row was deleted");
    }

    /** Unchanged: the flag and privacy it was prepared with, and its cached VCML row still there. */
    private void assertUnchanged(Doc d, VersionFlag flag, int privacy) throws Exception {
        assertEquals(flag.getIntValue(), versionFlag(d), d + " flag unchanged");
        assertEquals(privacy, privacy(d), d + " privacy unchanged");
        assertEquals(1, cachedVcmlRows(d.kind, d.key), d + ": the cached VCML row is left alone");
    }

    private static void assertRefused(Response response, String... messageParts) {
        response.then().statusCode(409);
        assertEquals("PublishRefusedException", response.jsonPath().getString("exceptionType"));
        String message = response.jsonPath().getString("message");
        assertTrue(message.contains("nothing was published"), message);
        for (String part : messageParts) {
            assertTrue(message.contains(part), "message names '" + part + "': " + message);
        }
    }

    // ------------------------------------------------------------------ the happy path

    @Test
    public void aCuratorPublishesAnArchivedPublicBioModel() throws Exception {
        Doc bm = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        KeyValue pub = publication(bm);
        publishV1(curator(), pub).then().statusCode(204);   // no body: every linked version
        assertPublished(bm);
        assertEquals(VersionFlag.Published.getIntValue(), vcmlVersionFlag(bm), "the next read rebuilds the cached VCML with the new flag");
        // repeating a publish stays harmless
        publishV1(curator(), pub, bm).then().statusCode(204);
        assertPublished(bm);
    }

    @Test
    public void aCuratorPublishesSeveralModelsOfBothTypes() throws Exception {
        Doc bm1 = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc bm2 = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc mm = document(Kind.MATHMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc unlisted = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        KeyValue pub = publication(bm1, bm2, mm, unlisted);
        publishV1(curator(), pub, bm1, bm2, mm, bm1).then().statusCode(204);   // a repeated key is harmless
        assertPublished(bm1);
        assertPublished(bm2);
        assertPublished(mm);
        assertUnchanged(unlisted, VersionFlag.Archived, 0);   // linked but not selected
    }

    // ------------------------------------------------------------------ refusals: nothing changes

    @Test
    public void anUnarchivedVersionIsRefused() throws Exception {
        Doc bm = document(Kind.BIOMODEL, Prepared.CURRENT_PUBLIC);
        KeyValue pub = publication(bm);
        assertRefused(publishV1(curator(), pub, bm), bm.key.toString(), "is not archived");
        assertUnchanged(bm, VersionFlag.Current, 0);
    }

    @Test
    public void aPrivateOrSharedVersionIsRefusedAndStaysPrivate() throws Exception {
        Doc priv = document(Kind.BIOMODEL, Prepared.ARCHIVED_PRIVATE);
        Doc shared = document(Kind.MATHMODEL, Prepared.ARCHIVED_SHARED);
        int sharedPrivacy = privacy(shared);
        assertTrue(sharedPrivacy > 1, "fixture: a group");
        KeyValue pub = publication(priv, shared);
        Response response = publishV1(curator(), pub);
        assertRefused(response, priv.key.toString(), shared.key.toString(), "is not public");
        response.then().body("message", not(containsString("is not archived")));
        // publish used to make them public; it no longer writes privacy
        assertUnchanged(priv, VersionFlag.Archived, 1);
        assertUnchanged(shared, VersionFlag.Archived, sharedPrivacy);
    }

    @Test
    public void aKeyOutsideThePublicationIsRefused() throws Exception {
        Doc linked = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc outside = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc outsideMath = document(Kind.MATHMODEL, Prepared.ARCHIVED_PUBLIC);
        KeyValue pub = publication(linked);
        publication(outside);   // linked to another publication: still not this one's
        assertRefused(publishV1(curator(), pub, linked, outside, outsideMath),
                "BioModel " + outside.key + " is not linked to publication " + pub,
                "MathModel " + outsideMath.key + " is not linked to publication " + pub);
        assertUnchanged(linked, VersionFlag.Archived, 0);
        assertUnchanged(outside, VersionFlag.Archived, 0);
        assertUnchanged(outsideMath, VersionFlag.Archived, 0);
        // a key with no row at all is refused the same way
        curator().contentType(ContentType.JSON).body("{\"biomodelKeys\":[999999999]}")
                .put("/api/v1/publications/" + pub + "/publish").then().statusCode(409)
                .body("message", allOf(containsString("999999999"), containsString("not linked")));
    }

    /** Also: a refusal is an expected outcome, so nothing is logged at ERROR (no stack trace) on the way to the 409. */
    @Test
    public void aMixedSetChangesNothing() throws Exception {
        Doc good = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc goodMath = document(Kind.MATHMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc current = document(Kind.MATHMODEL, Prepared.CURRENT_PUBLIC);
        KeyValue pub = publication(good, goodMath, current);
        RequestSpecification curator = curator();
        List<java.util.logging.LogRecord> errors = errorsLoggedDuring(() -> assertRefused(publishV1(curator, pub), current.key.toString()));
        assertTrue(errors.isEmpty(), "a refused publish logs no ERROR: " + errors.stream().map(java.util.logging.LogRecord::getMessage).toList());
        assertUnchanged(good, VersionFlag.Archived, 0);
        assertUnchanged(goodMath, VersionFlag.Archived, 0);
        assertUnchanged(current, VersionFlag.Current, 0);
    }

    /** The records at ERROR (SEVERE) or above that reach the root logger while {@code action} runs. */
    private static List<java.util.logging.LogRecord> errorsLoggedDuring(Runnable action) {
        List<java.util.logging.LogRecord> errors = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.logging.Handler handler = new java.util.logging.Handler() {
            @Override public void publish(java.util.logging.LogRecord r) {
                if (r.getLevel().intValue() >= java.util.logging.Level.SEVERE.intValue()) errors.add(r);
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
        root.addHandler(handler);
        try {
            action.run();
        } finally {
            root.removeHandler(handler);
        }
        return errors;
    }

    /** A caller without publicationEditors is refused with 403 (PermissionException), and nothing changes. */
    @Test
    public void aNonCuratorIsForbidden() throws Exception {
        Doc bm = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        KeyValue pub = publication(bm);
        TestEndpointUtils.mapApiClientToNagios(TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob));
        RequestSpecification bob = given().filter(RESPONSES_MATCH_THE_SPEC).auth().oauth2(keycloakClient.getAccessToken(TestOIDCUsers.bob.name()));
        publishV1(bob, pub).then().statusCode(403).body("message", containsString("does not have permission to publish"));
        assertUnchanged(bm, VersionFlag.Archived, 0);
    }

    @Test
    public void anUnknownPublicationIsNotFound() throws Exception {
        curator().contentType(ContentType.JSON).body("{\"biomodelKeys\":[]}")
                .put("/api/v1/publications/999999999/publish").then().statusCode(404);
    }

    // ------------------------------------------------------------------ the race (the precondition in the UPDATE)

    /**
     * The owner makes a version private while the curator's publish is between its check and its update. A
     * transaction holds the version's row with an uncommitted {@code privacy = 1}; the publish reads it as public
     * (the committed value), publishes the version with the lower key, then its update of this one waits for the row
     * lock; the owner's change commits; the update re-checks {@code privacy = 0}, matches no row, and the publish is
     * refused and rolled back: the lower-key version, already updated in the same transaction, is archived again
     * with its cached VCML row, and the raced version stays private.
     */
    @Test
    public void aVersionMadePrivateDuringThePublishIsRefusedAndNothingIsPublished() throws Exception {
        Doc first = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc raced = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        assertTrue(Long.parseLong(first.key.toString()) < Long.parseLong(raced.key.toString()), "fixture: updated first");
        KeyValue pub = publication(first, raced);
        RequestSpecification curator = curator();

        Object lock = new Object();
        Connection owner = agroalConnectionFactory.getConnection(lock);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Response response;
        try {
            owner.setAutoCommit(false);
            try (PreparedStatement ps = owner.prepareStatement("UPDATE vc_biomodel SET privacy = 1 WHERE id = ?")) {
                ps.setLong(1, Long.parseLong(raced.key.toString()));
                assertEquals(1, ps.executeUpdate());
            }
            Future<Response> put = pool.submit(() -> publishV1(curator, pub, first, raced));
            long deadline = System.currentTimeMillis() + 30_000;
            while (!aPublishWaitsForARowLock()) {
                if (put.isDone()) {
                    owner.rollback();
                    throw new AssertionError("the publish finished without waiting for the row: " + put.get().asString());
                }
                if (System.currentTimeMillis() > deadline) {
                    owner.rollback();
                    throw new AssertionError("the publish's update never waited for the row lock");
                }
                Thread.sleep(50);
            }
            owner.commit();
            response = put.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            agroalConnectionFactory.release(owner, lock);
        }
        response.then().statusCode(409).body("message", allOf(containsString(raced.key.toString()), containsString("nothing was published")));
        assertUnchanged(first, VersionFlag.Archived, 0);
        assertUnchanged(raced, VersionFlag.Archived, 1);
    }

    private boolean aPublishWaitsForARowLock() throws SQLException {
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

    // ------------------------------------------------------------------ v0 goes through the same rule

    @Test
    public void theLegacyV0PathFollowsTheSameRule() throws Exception {
        Doc good = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        Doc priv = document(Kind.MATHMODEL, Prepared.ARCHIVED_PRIVATE);
        Doc outside = document(Kind.BIOMODEL, Prepared.ARCHIVED_PUBLIC);
        KeyValue pub = publication(good, priv);

        DataAccessException notPublic = assertThrows(DataAccessException.class, () -> publishV0(pub, good, priv));
        assertTrue(notPublic.getMessage().contains("is not public"), notPublic.getMessage());
        assertUnchanged(good, VersionFlag.Archived, 0);
        assertUnchanged(priv, VersionFlag.Archived, 1);

        DataAccessException notLinked = assertThrows(DataAccessException.class, () -> publishV0(pub, outside));
        assertTrue(notLinked.getMessage().contains("not linked"), notLinked.getMessage());
        assertUnchanged(outside, VersionFlag.Archived, 0);

        publishV0(pub, good);
        assertPublished(good);
    }
}
