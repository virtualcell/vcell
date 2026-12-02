package org.vcell.restq.v2.documents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.numericstest.ModelGeometryOP;
import cbit.vcell.numericstest.ModelGeometryOPResults;
import cbit.vcell.numericstest.TestSuiteOP;
import cbit.vcell.numericstest.TestSuiteOPResults;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.AccessChangeRefusedException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.ReferencingDocuments;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.keycloak.client.KeycloakTestClient;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.api.messaging.DocumentFamiliesV2Facade;
import org.vcell.api.messaging.DocumentsClient;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.BioModelResourceApi;
import org.vcell.restclient.api.MathModelResourceApi;
import org.vcell.restclient.utils.DtoModelTransforms;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.TestEndpointUtils.TestOIDCUsers;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.BioModelRestService;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.BioModelChildSummary;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.ReferenceQueryResult;
import org.vcell.util.document.ReferenceQuerySpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionInfo;
import org.vcell.util.document.VersionableType;

/**
 * The desktop's database-family calls (docs/api-v2-database-families-design.md §4.1, build step 7) against this
 * server: the facade the desktop uses ({@link DocumentFamiliesV2Facade}, vcell-apiclient) over the generated client
 * ({@link DocumentsClient#over}), with the RPC side played by {@link DatabaseServerImpl} as the RPC {@code db} handler
 * calls it and the summaries read over v1 as the desktop reads them. The facade's rules are tested in vcell-apiclient
 * against fakes; this test pins what they rest on: the real {@code ETag}, {@code If-Match}, 412, 409 and 400 answers,
 * the summary re-read after a change (P4-23), and the flat reference list and document geometries equal to what the
 * RPC fallback builds.
 *
 * <p>Caller: bob, linked to vcellNagios. Fixtures are owned by vcellNagios.
 */
@QuarkusTest
public class DocumentFamiliesDesktopClientTest {

    static final User NAGIOS = TestEndpointUtils.vcellNagiosUser;
    private static final AtomicLong NEXT_KEY = new AtomicLong(9_100_000_000L + (System.currentTimeMillis() % 100_000) * 10_000);

    @ConfigProperty(name = "quarkus.http.test-port")
    Integer testPort;

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    @Inject
    BioModelRestService bioModelRestService;

    final KeycloakTestClient keycloakClient = new KeycloakTestClient();
    private final List<Object[]> written = new ArrayList<>();
    private LocalDateTime clock = LocalDateTime.of(2026, 3, 1, 9, 0, 0);
    private long extent;
    private long model;
    private ApiClient bob;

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
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
        bob = TestEndpointUtils.createAuthenticatedAPIClient(keycloakClient, testPort, TestOIDCUsers.bob);
        TestEndpointUtils.mapApiClientToNagios(bob);
        extent = key();
        insert("vc_geomextent", "id, extentX, extentY, extentZ", extent, 1, 1, 1);
        model = version("vc_model", "", NAGIOS, 1, "model");
    }

    @AfterEach
    public void tearDown() throws Exception {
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
        TestEndpointUtils.removeAllMappings(agroalConnectionFactory);
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ------------------------------------------------------------------ the desktop's facade, wired to this server

    /** The RPC side as the db handler runs it for bob (vcellNagios); summaries read over v1, as the desktop does. */
    final class Rpc implements DocumentFamiliesV2Facade.Legacy {
        final List<String> calls = new ArrayList<>();
        final DatabaseServerImpl db;

        Rpc() throws DataAccessException {
            db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        }

        @Override
        public VersionInfo groupAddUser(VersionableType type, KeyValue key, String userName, boolean hidden) {
            throw new AssertionError("no RPC write expected");
        }

        @Override
        public VersionInfo groupRemoveUser(VersionableType type, KeyValue key, String userName, boolean hidden) {
            throw new AssertionError("no RPC write expected");
        }

        @Override
        public VersionInfo groupSetPrivate(VersionableType type, KeyValue key) {
            throw new AssertionError("no RPC write expected");
        }

        @Override
        public VersionInfo groupSetPublic(VersionableType type, KeyValue key) {
            throw new AssertionError("no RPC write expected");
        }

        @Override
        public VCDocumentInfo curate(CurateSpec curateSpec) {
            throw new AssertionError("no RPC write expected");
        }

        @Override
        public ReferenceQueryResult findReferences(ReferenceQuerySpec rqs) throws DataAccessException {
            calls.add("findReferences");
            return db.findReferences(NAGIOS, rqs);
        }

        @Override
        public TestSuiteOPResults doTestSuiteOP(TestSuiteOP op) throws DataAccessException {
            calls.add("doTestSuiteOP");
            return db.doTestSuiteOP(NAGIOS, op);
        }

        @Override
        public VersionInfo readSummary(VersionableType type, KeyValue key) throws DataAccessException {
            try {
                if (VersionableType.BioModelMetaData.equals(type)) {
                    return DtoModelTransforms.bioModelContextToBioModelInfo(new BioModelResourceApi(bob).getBioModelSummary(key.toString()));
                }
                return DtoModelTransforms.mathModelContextToMathModel(new MathModelResourceApi(bob).getSummary(key.toString()));
            } catch (ApiException e) {
                throw new DataAccessException("summary read failed: HTTP " + e.getCode(), e);
            }
        }
    }

    private DocumentFamiliesV2Facade facade(Rpc rpc, String override) {
        return new DocumentFamiliesV2Facade(rpc, DocumentsClient.over(timeout -> bob), () -> override);
    }

    private KeyValue savedBioModel() throws Exception {
        BioModel model = TestEndpointUtils.getTestBioModel();
        model.setName("DocumentFamiliesDesktop " + System.nanoTime());
        return bioModelRestService.save(NAGIOS, XmlHelper.bioModelToXML(model), null, null).getVersion().getVersionKey();
    }

    // ------------------------------------------------------------------ sharing

    @Test
    public void theServerOffersTheFourGroupsSoTheDesktopSwitchesThem() throws Exception {
        DocumentFamiliesV2Facade f = facade(new Rpc(), null);
        for (String group : DocumentFamiliesV2Facade.FEATURE_GROUPS) {
            assertTrue(f.offers(group), group);
        }
    }

    @Test
    public void aChangeSendsTheReadsTagAndTheSummaryReadAfterwardsShowsIt() throws Exception {
        KeyValue key = savedBioModel();
        Rpc rpc = new Rpc();
        DocumentFamiliesV2Facade f = facade(rpc, null);

        DocumentAccessSetting read = f.getDocumentAccess(VersionableType.BioModelMetaData, key);
        assertEquals(DocumentAccessSetting.Visibility.PRIVATE, read.visibility());
        assertNotNull(read.eTag());

        String member = TestEndpointUtils.randomUser.getName();
        VersionInfo after = f.replaceDocumentAccess(VersionableType.BioModelMetaData, key,
                DocumentAccessSetting.shared(List.of(member)).withETag(read.eTag()));
        // P4-23: the summary the desktop caches is read over v1 after the change, and shows it
        GroupAccessSome group = assertInstanceOf(GroupAccessSome.class, after.getVersion().getGroupAccess());
        assertEquals(List.of(member), List.of(group.getNormalGroupMembers()).stream().map(User::getName).toList());

        // the same tag again: the access changed since that read
        AccessChangeRefusedException stale = assertThrows(AccessChangeRefusedException.class, () -> f.replaceDocumentAccess(
                VersionableType.BioModelMetaData, key, DocumentAccessSetting.publicAccess().withETag(read.eTag())));
        assertEquals(AccessChangeRefusedException.Reason.CHANGED_ELSEWHERE, stale.reason());

        // an unknown user: one line naming it, as the dialog lists them; nothing changed
        DocumentAccessSetting current = f.getDocumentAccess(VersionableType.BioModelMetaData, key);
        AccessChangeRefusedException invalid = assertThrows(AccessChangeRefusedException.class, () -> f.replaceDocumentAccess(
                VersionableType.BioModelMetaData, key, DocumentAccessSetting.shared(List.of(member, "noSuchVCellUser")).withETag(current.eTag())));
        assertEquals(AccessChangeRefusedException.Reason.INVALID, invalid.reason());
        assertTrue(invalid.getMessage().startsWith("Error adding user 'noSuchVCellUser' : "), invalid.getMessage());
        assertEquals(current, f.getDocumentAccess(VersionableType.BioModelMetaData, key));
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void archiveThenAPublishedVersionsAccessIsRefusedAndPublishIsNeverSent() throws Exception {
        KeyValue key = savedBioModel();
        Rpc rpc = new Rpc();
        DocumentFamiliesV2Facade f = facade(rpc, null);
        BioModelInfo current = (BioModelInfo) rpc.readSummary(VersionableType.BioModelMetaData, key);

        VCDocumentInfo archived = f.curate(new CurateSpec(current, CurateSpec.ARCHIVE));
        assertTrue(archived.getVersion().getFlag().compareEqual(VersionFlag.Archived), "the summary read after the archive");

        DataAccessException publish = assertThrows(DataAccessException.class, () -> f.curate(new CurateSpec(current, CurateSpec.PUBLISH)));
        assertEquals(DocumentFamiliesV2Facade.PUBLISH_BY_CURATOR_MESSAGE, publish.getMessage());

        // a curator published it (the publication workflow's write, done here directly)
        execute("UPDATE vc_biomodel SET versionFlag = ?, privacy = 0 WHERE id = ?", VersionFlag.Published.getIntValue(),
                Long.parseLong(key.toString()));
        DocumentAccessSetting read = f.getDocumentAccess(VersionableType.BioModelMetaData, key);
        AccessChangeRefusedException published = assertThrows(AccessChangeRefusedException.class, () -> f.replaceDocumentAccess(
                VersionableType.BioModelMetaData, key, DocumentAccessSetting.privateAccess().withETag(read.eTag())));
        assertEquals(AccessChangeRefusedException.Reason.PUBLISHED, published.reason());
        assertEquals(List.of(), rpc.calls);
    }

    // ------------------------------------------------------------------ references and document geometries

    @Test
    public void theFlatReferenceListOverV2EqualsTheRpcFallbacks() throws Exception {
        long g = geometry("shared geometry", 3);
        long math = math(g);
        long olderApp = app("older", g, math);
        long older = bioModel(olderApp);
        long a1 = app("3D spatial", g, math), a2 = app("2D slice", g, math);
        long newer = bioModel(a1, a2);
        long mm = version("vc_mathmodel", ", mathRef, childSummarySML", NAGIOS, 1, "mm " + System.nanoTime(), math, null);
        ReferenceQuerySpec rqs = new ReferenceQuerySpec(VersionableType.Geometry, new KeyValue(Long.toString(g)));

        Rpc rpc = new Rpc();
        ReferencingDocuments overV2 = facade(rpc, null).listReferencingDocuments(rqs);
        assertEquals(List.of(), rpc.calls, "read over v2");
        ReferencingDocuments overRpc = facade(rpc, "rpc").listReferencingDocuments(rqs);
        assertEquals(List.of("findReferences"), rpc.calls, "read over RPC");

        assertEquals(4, overV2.rows().size(), overV2.toString());
        assertEquals(rowsAsText(overRpc.rows()), rowsAsText(overV2.rows()));
        assertEquals(List.of(Long.toString(mm), Long.toString(newer), Long.toString(newer), Long.toString(older)),
                overV2.rows().stream().map(r -> r.documentKey().toString()).toList(), "newest first");
        assertEquals(overRpc.hasUnlinkedReferences(), overV2.hasUnlinkedReferences());
        assertEquals(0, overV2.unreadableCount(), "the owner is told how many it cannot read: none");
    }

    @Test
    public void documentGeometriesOverV2EqualTheRpcFallbacks() throws Exception {
        long g3 = geometry("cube", 3), g2 = geometry("slice", 2);
        long m3 = math(g3), m2 = math(g2);
        long bm = bioModel(new BioModelChildSummary(new String[]{"z cube", "a slice"},
                        new BioModelChildSummary.MathType[]{BioModelChildSummary.MathType.Deterministic, BioModelChildSummary.MathType.Deterministic},
                        new String[]{"", ""}, new String[][]{{}, {}}, new String[][]{{}, {}}, new String[0],
                        new String[]{"cube", "slice"}, new int[]{3, 2}),
                app("z cube", g3, m3), app("a slice", g2, m2));
        Rpc rpc = new Rpc();
        BioModelInfo info = rpc.db.getBioModelInfo(NAGIOS, new KeyValue(Long.toString(bm)));
        for (String application : List.of("z cube", "a slice")) {
            ModelGeometryOP op = new ModelGeometryOP(info, application);
            KeyValue overV2 = ((ModelGeometryOPResults) facade(rpc, null).doTestSuiteOP(op)).getGeometryKey();
            KeyValue overRpc = ((ModelGeometryOPResults) facade(rpc, "rpc").doTestSuiteOP(op)).getGeometryKey();
            assertEquals(overRpc, overV2, application);
        }
        assertEquals(List.of("doTestSuiteOP", "doTestSuiteOP"), rpc.calls, "only the forced-RPC reads went over RPC");
        assertFalse(rpc.calls.contains("findReferences"));
    }

    /** A row without the time of day: the RPC walk keeps only the day on PostgreSQL (ReferencingDocumentsResourceTest). */
    private static List<String> rowsAsText(List<ReferencingDocuments.Row> rows) {
        return rows.stream().map(r -> r.documentType().getTypeName() + " " + r.documentKey() + " " + r.name() + " " + r.ownerName()
                + " " + r.applicationName() + " " + r.savedAt().toInstant().atZone(ZoneId.systemDefault()).toLocalDate()).sorted().toList();
    }

    // ------------------------------------------------------------------ fixtures (as ReferencingDocumentsResourceTest)

    private long key() {
        return NEXT_KEY.incrementAndGet();
    }

    private long geometry(String name, int dimension) throws Exception {
        return version("vc_geometry", ", dimension, originX, originY, originZ, extentRef", NAGIOS, 1, name, dimension, 0, 0, 0, extent);
    }

    private long math(long geometry) throws Exception {
        return version("vc_math", ", geometryRef, language", NAGIOS, 1, "math", geometry, "x");
    }

    private long app(String name, long geometry, long math) throws Exception {
        return version("vc_simcontext", ", mathRef, modelRef, geometryRef", NAGIOS, 1, name, math, model, geometry);
    }

    private long bioModel(long... apps) throws Exception {
        return bioModel((BioModelChildSummary) null, apps);
    }

    private long bioModel(BioModelChildSummary summary, long... apps) throws Exception {
        long id = version("vc_biomodel", ", modelRef, childSummarySML", NAGIOS, 1, "bm " + System.nanoTime(), model,
                summary == null ? null : org.vcell.util.TokenMangler.getSQLEscapedString(summary.toDatabaseSerialization()));
        for (long app : apps) {
            insert("vc_biomodelsimcontext", "id, biomodelRef, simContextRef", key(), id, app);
        }
        return id;
    }

    /** A versioned row; each one is saved a minute after the previous. */
    private long version(String table, String extraColumns, User owner, long privacy, String name, Object... extra) throws Exception {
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

    private void insert(String table, String columns, Object... values) throws Exception {
        execute("INSERT INTO " + table + " (" + columns + ") VALUES (" + "?, ".repeat(values.length - 1) + "?)", values);
        written.add(new Object[]{table, (Long) values[0]});
    }

    private void execute(String sql, Object... values) throws Exception {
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
}
