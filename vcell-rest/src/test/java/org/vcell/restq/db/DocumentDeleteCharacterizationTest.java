package org.vcell.restq.db;

import cbit.image.VCImage;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.geometry.Geometry;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.Simulation;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.sql.Timestamp;
import java.util.Set;

import static org.vcell.restq.db.DocumentRows.ARCHIVED;
import static org.vcell.restq.db.DocumentRows.CURRENT;
import static org.vcell.restq.db.DocumentRows.PUBLIC;
import static org.vcell.restq.db.DocumentRows.PUBLISHED;

/**
 * Characterization of today's document delete (docs/api-v2-documents-design.md §5.1, §7; build step 1), on the real
 * schema (init.sql, PostgreSQL), through {@link DatabaseServerImpl}, the path RPC and v1 share.
 *
 * <p>What is pinned:
 * <ul>
 *   <li>the owner's delete removes the version row; its link rows, cached VCML and metadata go with it
 *   ({@code ON DELETE CASCADE}); its children stay for the cleanup sweep;</li>
 *   <li>versions of one branch are deleted independently;</li>
 *   <li>a publication's link to the deleted version is removed with it ({@code vc_publicationmodellink},
 *   {@code ON DELETE CASCADE}); the publication stays. Build step 6 replaces this with a refusal
 *   ({@code document-in-publication}), and this test changes with it;</li>
 *   <li>a simulation job that is running does not block the delete (Q-7 (b): kept);</li>
 *   <li>the refusals: published, archived, another user's readable version, an unreadable version, a geometry still
 *   used by an application or math, an image still used by a geometry, and a version already deleted.</li>
 * </ul>
 * {@link DatabaseServerImpl#deleteBioModel} and the other deletes rethrow every refusal except "not found" as a plain
 * {@link DataAccessException} carrying the message, so the refusals are told apart here by message, as v1's callers
 * see them.
 * Users: Administrator (2) owns the documents; randomUser (5) is another user.
 */
@QuarkusTest
public class DocumentDeleteCharacterizationTest {

    private static final User OWNER = TestEndpointUtils.administratorUser;
    private static final User OTHER = TestEndpointUtils.randomUser;
    private static final long PUBLICATION = 930001;
    private static final long BIOMODEL_LINK = 930002;
    private static final long MATHMODEL_LINK = 930003;
    private static final long JOB = 930004;
    private static final String IMAGE_FIXTURE = "/org/vcell/restq/db/three_apps_one_image.vcml";

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    private DatabaseServerImpl server;
    private DocumentRows rows;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void setup() throws Exception {
        server = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        rows = new DocumentRows(agroalConnectionFactory);
        removeFixture();
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    @AfterEach
    public void cleanup() throws Exception {
        removeFixture();
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    private void removeFixture() throws Exception {
        rows.execute("DELETE FROM vc_publicationmodellink WHERE pubRef = " + PUBLICATION);
        rows.execute("DELETE FROM vc_publication WHERE id = " + PUBLICATION);
        rows.execute("DELETE FROM vc_simulationjob WHERE id = " + JOB);
    }

    // ---- helpers ----

    private BioModel saveBioModel(String name) throws Exception {
        BioModel bioModel = TestEndpointUtils.defaultBiomodel();
        bioModel.setName(name);
        bioModel.setDescription("");
        return parse(server.saveBioModel(OWNER, new BigString(XmlHelper.bioModelToXML(bioModel)), null));
    }

    private BioModel saveNewVersion(BioModel base, String description) throws Exception {
        base.setDescription(description);
        return parse(server.saveBioModel(OWNER, new BigString(XmlHelper.bioModelToXML(base)), null));
    }

    private MathModel saveMathModel(String name) throws Exception {
        MathModel mathModel = TestEndpointUtils.getTestMathModel();
        mathModel.setName(name);
        mathModel.getMathDescription().clearVersion();
        mathModel.getMathDescription().getGeometry().clearVersion();
        for (Simulation sim : mathModel.getSimulations()) sim.clearVersion();
        return XmlHelper.XMLToMathModel(new XMLSource(
                server.saveMathModel(OWNER, new BigString(XmlHelper.mathModelToXML(mathModel)), null).toString()));
    }

    private static BioModel parse(BigString xml) throws Exception {
        return XmlHelper.XMLToBioModel(new XMLSource(xml.toString()));
    }

    private static KeyValue key(BioModel bioModel) {
        return bioModel.getVersion().getVersionKey();
    }

    private void setAccess(String table, KeyValue key, long privacy, int versionFlag) throws Exception {
        rows.execute("UPDATE " + table + " SET privacy = ?, versionFlag = ? WHERE id = ?", privacy, versionFlag, Long.parseLong(key.toString()));
    }

    private boolean exists(String table, KeyValue key) throws Exception {
        return rows.count("SELECT COUNT(*) FROM " + table + " WHERE id = " + key) == 1;
    }

    private void insertPublication() throws Exception {
        rows.execute("INSERT INTO vc_publication (id, title, year) VALUES (?, 'characterization publication', 2026)", PUBLICATION);
    }

    // ---- the owner's delete ----

    @Test
    public void ownerDeleteRemovesTheVersionAndItsRowsButNotItsChildren() throws Exception {
        BioModel saved = saveBioModel("characterize-delete");
        KeyValue key = key(saved);
        Set<Long> simulations = rows.longs("SELECT simRef FROM vc_biomodelsim WHERE bioModelRef = " + key);
        Set<Long> applications = rows.longs("SELECT simContextRef FROM vc_biomodelsimcontext WHERE bioModelRef = " + key);
        long modelKey = rows.count("SELECT modelRef FROM vc_biomodel WHERE id = " + key);
        Assertions.assertFalse(simulations.isEmpty());
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_biomodelxml WHERE bioModelRef = " + key));

        server.deleteBioModel(OWNER, key);

        Assertions.assertFalse(exists("vc_biomodel", key));
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_biomodelsim WHERE bioModelRef = " + key), "link rows cascade");
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_biomodelsimcontext WHERE bioModelRef = " + key), "link rows cascade");
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_biomodelxml WHERE bioModelRef = " + key), "the cached VCML cascades");
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_metadata WHERE bioModelRef = " + key), "the metadata cascades");
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_softwareversion WHERE versionableRef = " + key), "the software version row is removed");
        for (long sim : simulations) {
            Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_simulation WHERE id = " + sim), "simulations stay, for the sweep");
        }
        for (long app : applications) {
            Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_simcontext WHERE id = " + app), "applications stay, for the sweep");
        }
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_model WHERE id = " + modelKey), "the model stays, for the sweep");
    }

    @Test
    public void versionsOfOneBranchAreDeletedIndependently() throws Exception {
        BioModel v1 = saveBioModel("characterize-delete-branch");
        BioModel v2 = saveNewVersion(v1, "second");
        BioModel v3 = saveNewVersion(v2, "third");

        server.deleteBioModel(OWNER, key(v1));   // the oldest
        Assertions.assertFalse(exists("vc_biomodel", key(v1)));
        server.deleteBioModel(OWNER, key(v3));   // the newest
        Assertions.assertFalse(exists("vc_biomodel", key(v3)));

        Assertions.assertTrue(exists("vc_biomodel", key(v2)), "the remaining version is untouched");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_biomodelxml WHERE bioModelRef = " + key(v2)));
    }

    @Test
    public void ownerDeletesAMathModelVersion() throws Exception {
        MathModel saved = saveMathModel("characterize-delete-math");
        KeyValue key = saved.getVersion().getVersionKey();

        server.deleteMathModel(OWNER, key);

        Assertions.assertFalse(exists("vc_mathmodel", key));
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_mathmodelsim WHERE mathModelRef = " + key), "link rows cascade");
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_mathmodelxml WHERE mathModelRef = " + key), "the cached VCML cascades");
    }

    // ---- publication links ----

    @Test
    public void deletingABioModelVersionRemovesItsPublicationLink() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-published-link");
        insertPublication();
        rows.execute("INSERT INTO vc_publicationmodellink (id, pubRef, biomodelRef) VALUES (?, ?, ?)",
                BIOMODEL_LINK, PUBLICATION, Long.parseLong(key(saved).toString()));

        server.deleteBioModel(OWNER, key(saved));

        Assertions.assertFalse(exists("vc_biomodel", key(saved)));
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_publicationmodellink WHERE id = " + BIOMODEL_LINK),
                "the link cascades with the version (step 6 refuses this delete instead)");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_publication WHERE id = " + PUBLICATION), "the publication stays");
    }

    @Test
    public void deletingAMathModelVersionRemovesItsPublicationLink() throws Exception {
        MathModel saved = saveMathModel("characterize-delete-published-math-link");
        KeyValue key = saved.getVersion().getVersionKey();
        insertPublication();
        rows.execute("INSERT INTO vc_publicationmodellink (id, pubRef, mathmodelRef) VALUES (?, ?, ?)",
                MATHMODEL_LINK, PUBLICATION, Long.parseLong(key.toString()));

        server.deleteMathModel(OWNER, key);

        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_publicationmodellink WHERE id = " + MATHMODEL_LINK),
                "the link cascades with the version (step 6 refuses this delete instead)");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_publication WHERE id = " + PUBLICATION), "the publication stays");
    }

    // ---- running simulations (Q-7 (b): kept) ----

    @Test
    public void aRunningSimulationDoesNotBlockTheDelete() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-running");
        long sim = Long.parseLong(saved.getSimulations()[0].getVersion().getVersionKey().toString());
        Timestamp now = new Timestamp(System.currentTimeMillis());
        rows.execute("INSERT INTO vc_simulationjob (id, simRef, submitDate, taskID, schedulerStatus, startDate, latestUpdateDate, serverID, jobIndex)"
                + " VALUES (?, ?, ?, 0, 3, ?, ?, 'TEST', 0)", JOB, sim, now, now, now);   // 3 = RUNNING

        server.deleteBioModel(OWNER, key(saved));

        Assertions.assertFalse(exists("vc_biomodel", key(saved)));
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_simulation WHERE id = " + sim), "the simulation stays, now linked by no version");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_simulationjob WHERE id = " + JOB), "the job row is untouched");
        Assertions.assertEquals(0, rows.count("SELECT COUNT(*) FROM vc_biomodelsim WHERE simRef = " + sim));
    }

    // ---- refusals ----

    @Test
    public void aPublishedVersionIsRefused() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-published");
        setAccess("vc_biomodel", key(saved), PUBLIC, PUBLISHED);

        DataAccessException e = Assertions.assertThrows(DataAccessException.class, () -> server.deleteBioModel(OWNER, key(saved)));
        Assertions.assertTrue(e.getMessage().contains("PUBLISHED"), e.getMessage());
        Assertions.assertTrue(exists("vc_biomodel", key(saved)));
    }

    @Test
    public void anArchivedVersionIsRefused() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-archived");
        setAccess("vc_biomodel", key(saved), DocumentRows.PRIVATE, ARCHIVED);

        DataAccessException e = Assertions.assertThrows(DataAccessException.class, () -> server.deleteBioModel(OWNER, key(saved)));
        Assertions.assertTrue(e.getMessage().contains("ARCHIVED"), e.getMessage());
        Assertions.assertTrue(exists("vc_biomodel", key(saved)));
    }

    @Test
    public void anotherUsersReadableVersionIsRefused() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-not-owner");
        setAccess("vc_biomodel", key(saved), PUBLIC, CURRENT);

        DataAccessException e = Assertions.assertThrows(DataAccessException.class, () -> server.deleteBioModel(OTHER, key(saved)));
        Assertions.assertTrue(e.getMessage().contains("not owned by user"), e.getMessage());
        Assertions.assertTrue(exists("vc_biomodel", key(saved)));
    }

    @Test
    public void aVersionTheCallerCannotReadIsNotFound() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-unreadable");   // private

        Assertions.assertThrows(ObjectNotFoundException.class, () -> server.deleteBioModel(OTHER, key(saved)));
        Assertions.assertTrue(exists("vc_biomodel", key(saved)));
    }

    @Test
    public void aDeletedVersionIsNotFound() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-twice");
        server.deleteBioModel(OWNER, key(saved));

        Assertions.assertThrows(ObjectNotFoundException.class, () -> server.deleteBioModel(OWNER, key(saved)));
    }

    @Test
    public void aGeometryUsedByAnApplicationIsRefused() throws Exception {
        BioModel saved = saveBioModel("characterize-delete-geometry-in-use");
        Geometry geometry = saved.getSimulationContext(0).getGeometry();
        KeyValue geometryKey = geometry.getVersion().getVersionKey();

        DataAccessException e = Assertions.assertThrows(DataAccessException.class, () -> server.deleteGeometry(OWNER, geometryKey));
        Assertions.assertTrue(e.getMessage().contains("has references from"), e.getMessage());
        Assertions.assertTrue(exists("vc_geometry", geometryKey));
    }

    @Test
    public void anImageUsedByAGeometryIsRefused() throws Exception {
        BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(TestEndpointUtils.getResourceString(IMAGE_FIXTURE)));
        bioModel.clearVersion();
        bioModel.visitChildVersionables(new BioModel.ClearVersion());
        bioModel.setName("characterize-delete-image-in-use");
        BioModel saved = parse(server.saveBioModel(OWNER, new BigString(XmlHelper.bioModelToXML(bioModel)), null));
        VCImage image = saved.getSimulationContext(0).getGeometry().getGeometrySpec().getImage();
        KeyValue imageKey = image.getVersion().getVersionKey();

        DataAccessException e = Assertions.assertThrows(DataAccessException.class, () -> server.deleteVCImage(OWNER, imageKey));
        Assertions.assertTrue(e.getMessage().contains("has references from"), e.getMessage());
        Assertions.assertTrue(exists("vc_image", imageKey));
    }
}
