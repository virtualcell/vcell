package org.vcell.restq.db;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.clientdb.ServerRejectedSaveException;
import cbit.vcell.geometry.Geometry;
import cbit.vcell.mapping.SimulationContext;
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
import org.vcell.restq.db.DocumentRows.VersionRow;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.vcell.restq.db.DocumentRows.CURRENT;
import static org.vcell.restq.db.DocumentRows.PRIVATE;
import static org.vcell.restq.db.DocumentRows.PUBLIC;
import static org.vcell.restq.db.DocumentRows.PUBLISHED;

/**
 * Characterization of today's document save (docs/api-v2-documents-design.md §3.1, §4.3, §4.6, §7; build step 1), on
 * the real schema (init.sql, PostgreSQL). {@link DatabaseServerImpl} is the save path that RPC and v1 share, and that
 * v2's #5 and #6 will call; these tests are rerun against v2 as equivalence tests in build step 7.
 *
 * <p>What is pinned:
 * <ul>
 *   <li>a new document: one {@code Current}, private row that starts its own branch;</li>
 *   <li>a new version: a new key on the base's branch, with the base's name, and access taken from the base's
 *   database row (BioModel, MathModel, geometry), also when the base is published (Q-11);</li>
 *   <li>Save As: a new private branch under the new name, sharing the unchanged children;</li>
 *   <li>an unchanged save: refused, nothing written;</li>
 *   <li>a name the owner already uses: refused, no version row written; Save As under the current name is a plain
 *   save;</li>
 *   <li>a document owned by someone else: saved as the caller's own private copy, children cloned;</li>
 *   <li>the order of versions on a branch: keys increase with each save, dates never decrease (§4.3);</li>
 *   <li>the saved base is not checked to be the newest of its branch on this path (§4.3: v2 #6 adds the check;
 *   RPC and v1 keep this).</li>
 * </ul>
 * The {@code vc_image} rows of one save (#2212) are pinned by {@link SaveBioModelImageRowsTest}.
 *
 * <p>Users: Administrator (2) owns the documents; randomUser (5) is another user. Both are in init.sql.
 */
@QuarkusTest
public class DocumentSaveCharacterizationTest {

    private static final User OWNER = TestEndpointUtils.administratorUser;
    private static final User OTHER = TestEndpointUtils.randomUser;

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
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    // ---- helpers ----

    /**
     * A never-saved BioModel built in code: one application, one simulation. Its math is generated with the model's
     * current physical constants, so a save that changes nothing else leaves the math, application and simulation
     * unchanged.
     */
    private static BioModel newBioModel(String name) throws Exception {
        BioModel bioModel = TestEndpointUtils.defaultBiomodel();
        bioModel.setName(name);
        bioModel.setDescription("");
        return bioModel;
    }

    private BioModel save(User user, BioModel bioModel) throws Exception {
        return parse(server.saveBioModel(user, new BigString(XmlHelper.bioModelToXML(bioModel)), null));
    }

    private BioModel saveAs(User user, BioModel bioModel, String newName) throws Exception {
        return parse(server.saveBioModelAs(user, new BigString(XmlHelper.bioModelToXML(bioModel)), newName, null));
    }

    private static BioModel parse(BigString xml) throws Exception {
        return XmlHelper.XMLToBioModel(new XMLSource(xml.toString()));
    }

    private static KeyValue key(BioModel bioModel) {
        return bioModel.getVersion().getVersionKey();
    }

    private VersionRow row(BioModel bioModel) throws Exception {
        return rows.version("vc_biomodel", key(bioModel));
    }

    /** The keys of a saved BioModel's model, applications and simulations, from the returned document. */
    private static Set<String> childKeys(BioModel bioModel) {
        Set<String> keys = new TreeSet<>();
        keys.add("model:" + bioModel.getModel().getVersion().getVersionKey());
        for (SimulationContext sc : bioModel.getSimulationContexts()) {
            keys.add("application:" + sc.getVersion().getVersionKey());
            keys.add("math:" + sc.getMathDescription().getVersion().getVersionKey());
            keys.add("geometry:" + sc.getGeometry().getVersion().getVersionKey());
        }
        for (Simulation sim : bioModel.getSimulations()) {
            keys.add("simulation:" + sim.getVersion().getVersionKey());
        }
        return keys;
    }

    /** The link rows of a BioModel version: its applications and simulations. */
    private Set<Long> linkedSimulations(KeyValue bioModelKey) throws Exception {
        return rows.longs("SELECT simRef FROM vc_biomodelsim WHERE bioModelRef = " + bioModelKey);
    }

    private Set<Long> linkedApplications(KeyValue bioModelKey) throws Exception {
        return rows.longs("SELECT simContextRef FROM vc_biomodelsimcontext WHERE bioModelRef = " + bioModelKey);
    }

    private void setAccess(String table, KeyValue key, long privacy, int versionFlag) throws Exception {
        rows.execute("UPDATE " + table + " SET privacy = ?, versionFlag = ? WHERE id = ?", privacy, versionFlag, Long.parseLong(key.toString()));
    }

    // ---- a new document ----

    @Test
    public void newDocumentIsOneCurrentPrivateRowOnItsOwnBranch() throws Exception {
        BioModel saved = save(OWNER, newBioModel("characterize-new"));

        VersionRow row = row(saved);
        Assertions.assertNotNull(row, "the returned document names the saved row");
        Assertions.assertEquals("characterize-new", row.name());
        Assertions.assertEquals(Long.parseLong(OWNER.getID().toString()), row.ownerRef());
        Assertions.assertEquals(PRIVATE, row.privacy(), "a new document is private");
        Assertions.assertEquals(CURRENT, row.versionFlag());
        Assertions.assertNull(row.versionPRef(), "a new document records no branch point");
        Assertions.assertEquals(List.of(row), rows.branch("vc_biomodel", row.branchId()), "it is alone on its branch");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_biomodelxml WHERE bioModelRef = " + key(saved)), "the cached VCML is stored");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_biomodel WHERE id = " + key(saved) + " AND childSummaryLRG IS NOT NULL OR id = "
                + key(saved) + " AND childSummarySML IS NOT NULL"), "the child summary is stored");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_softwareversion WHERE versionableRef = " + key(saved)), "the saving software is recorded");
        Assertions.assertEquals(saved.getNumSimulations(), linkedSimulations(key(saved)).size());
        Assertions.assertEquals(saved.getNumSimulationContexts(), linkedApplications(key(saved)).size());
    }

    // ---- a new version ----

    @Test
    public void newVersionIsANewRowOnTheBaseBranchWithTheBaseName() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-version"));
        VersionRow baseRow = row(base);

        base.setDescription("edited");
        BioModel next = save(OWNER, base);
        VersionRow nextRow = row(next);

        Assertions.assertNotEquals(baseRow.id(), nextRow.id(), "every save is a new row");
        Assertions.assertEquals(baseRow.branchId(), nextRow.branchId(), "on the base's branch");
        Assertions.assertEquals(baseRow.name(), nextRow.name());
        Assertions.assertEquals(CURRENT, nextRow.versionFlag());
        Assertions.assertEquals("edited", nextRow.annot());
        Assertions.assertEquals(baseRow, row(base), "the base row is unchanged: saved versions are immutable");
        Assertions.assertEquals(2, rows.branch("vc_biomodel", baseRow.branchId()).size());
    }

    @Test
    public void newVersionTakesAccessFromTheBaseRow() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-access"));
        // shared after it was loaded: the open document still says private
        setAccess("vc_biomodel", key(base), PUBLIC, CURRENT);

        base.setDescription("edited after sharing");
        BioModel next = save(OWNER, base);

        Assertions.assertEquals(PUBLIC, row(next).privacy(), "access comes from the base's database row");
    }

    @Test
    public void newVersionOfAPublishedBaseIsPublicAndCurrent() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-published"));
        setAccess("vc_biomodel", key(base), PUBLIC, PUBLISHED);

        base.setDescription("edited after publishing");
        BioModel next = save(OWNER, base);

        VersionRow nextRow = row(next);
        Assertions.assertEquals(PUBLIC, nextRow.privacy(), "Q-11: the base's access, published bases included");
        Assertions.assertEquals(CURRENT, nextRow.versionFlag(), "a new version is never published itself");
        Assertions.assertEquals(PUBLISHED, row(base).versionFlag(), "the published base is unchanged");
    }

    @Test
    public void newMathModelVersionTakesAccessFromTheBaseRow() throws Exception {
        MathModel mathModel = TestEndpointUtils.getTestMathModel();
        mathModel.setName("characterize-math-access");
        mathModel.getMathDescription().clearVersion();
        mathModel.getMathDescription().getGeometry().clearVersion();
        for (Simulation sim : mathModel.getSimulations()) sim.clearVersion();
        MathModel base = XmlHelper.XMLToMathModel(new XMLSource(
                server.saveMathModel(OWNER, new BigString(XmlHelper.mathModelToXML(mathModel)), null).toString()));
        VersionRow baseRow = rows.version("vc_mathmodel", base.getVersion().getVersionKey());
        Assertions.assertEquals(PRIVATE, baseRow.privacy());
        setAccess("vc_mathmodel", base.getVersion().getVersionKey(), PUBLIC, CURRENT);

        base.setDescription("edited after sharing");
        MathModel next = XmlHelper.XMLToMathModel(new XMLSource(
                server.saveMathModel(OWNER, new BigString(XmlHelper.mathModelToXML(base)), null).toString()));

        VersionRow nextRow = rows.version("vc_mathmodel", next.getVersion().getVersionKey());
        Assertions.assertEquals(baseRow.branchId(), nextRow.branchId());
        Assertions.assertEquals(PUBLIC, nextRow.privacy(), "access comes from the base's database row");
        Assertions.assertEquals(CURRENT, nextRow.versionFlag());
    }

    @Test
    public void newGeometryVersionTakesAccessFromTheBaseRow() throws Exception {
        Geometry geometry = XmlHelper.XMLToGeometry(new XMLSource(TestEndpointUtils.getResourceString("/TestGeometry.vcml")));
        geometry.clearVersion();
        geometry.setName("characterize-geometry-access");
        Geometry base = XmlHelper.XMLToGeometry(new XMLSource(
                server.saveGeometry(OWNER, new BigString(XmlHelper.geometryToXML(geometry))).toString()));
        VersionRow baseRow = rows.version("vc_geometry", base.getVersion().getVersionKey());
        Assertions.assertEquals(PRIVATE, baseRow.privacy());
        setAccess("vc_geometry", base.getVersion().getVersionKey(), PUBLIC, CURRENT);

        base.setDescription("edited after sharing");
        Geometry next = XmlHelper.XMLToGeometry(new XMLSource(
                server.saveGeometry(OWNER, new BigString(XmlHelper.geometryToXML(base))).toString()));

        VersionRow nextRow = rows.version("vc_geometry", next.getVersion().getVersionKey());
        Assertions.assertNotEquals(baseRow.id(), nextRow.id());
        Assertions.assertEquals(baseRow.branchId(), nextRow.branchId());
        Assertions.assertEquals(PUBLIC, nextRow.privacy(), "access comes from the base's database row");
    }

    // ---- children ----

    @Test
    public void newVersionReusesUnchangedChildren() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-children"));

        base.setDescription("only the description changed");
        BioModel next = save(OWNER, base);

        Assertions.assertEquals(childKeys(base), childKeys(next), "model, applications, maths, geometries and simulations keep their keys");
        Assertions.assertEquals(linkedSimulations(key(base)), linkedSimulations(key(next)));
        Assertions.assertEquals(linkedApplications(key(base)), linkedApplications(key(next)));
    }

    @Test
    public void newVersionWritesANewRowOnlyForTheChangedChild() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-changed-child"));
        Simulation baseSim = base.getSimulations()[0];
        KeyValue baseSimKey = baseSim.getVersion().getVersionKey();

        baseSim.setDescription("changed simulation");
        BioModel next = save(OWNER, base);

        Simulation nextSim = next.getSimulation(baseSim.getName());
        Assertions.assertNotEquals(baseSimKey, nextSim.getVersion().getVersionKey(), "the changed simulation is a new row");
        Assertions.assertEquals(base.getModel().getVersion().getVersionKey(), next.getModel().getVersion().getVersionKey(), "the unchanged model is reused");
        Assertions.assertEquals(1, rows.count("SELECT COUNT(*) FROM vc_simulation WHERE id = " + baseSimKey), "the base's simulation row stays");
    }

    // ---- Save As ----

    @Test
    public void saveAsStartsANewPrivateBranchAndSharesUnchangedChildren() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-saveas-base"));
        setAccess("vc_biomodel", key(base), PUBLIC, CURRENT);
        VersionRow baseRow = row(base);

        BioModel copy = saveAs(OWNER, base, "characterize-saveas-copy");

        VersionRow copyRow = row(copy);
        Assertions.assertEquals("characterize-saveas-copy", copyRow.name());
        Assertions.assertNotEquals(baseRow.branchId(), copyRow.branchId(), "a new branch");
        Assertions.assertEquals(PRIVATE, copyRow.privacy(), "Save As is private, whatever the base's access");
        Assertions.assertEquals(CURRENT, copyRow.versionFlag());
        Assertions.assertNull(copyRow.versionPRef());
        Assertions.assertEquals(childKeys(base), childKeys(copy), "the unchanged children are shared with the original");
        Assertions.assertEquals(baseRow, row(base), "the original is unchanged");
    }

    @Test
    public void saveAsUnderTheCurrentNameIsANewVersion() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-same-name"));
        VersionRow baseRow = row(base);

        base.setDescription("edited");
        BioModel next = saveAs(OWNER, base, "characterize-same-name");

        Assertions.assertEquals(baseRow.branchId(), row(next).branchId(), "a new name equal to the current one is a plain save");
    }

    // ---- refusals ----

    @Test
    public void unchangedSaveIsRefusedAndWritesNothing() throws Exception {
        BioModel saved = save(OWNER, newBioModel("characterize-unchanged"));
        long bioModels = rows.countRows("vc_biomodel");
        long simulations = rows.countRows("vc_simulation");

        ServerRejectedSaveException e = Assertions.assertThrows(ServerRejectedSaveException.class, () -> save(OWNER, saved));
        Assertions.assertTrue(e.getMessage().contains("contents match"), e.getMessage());
        Assertions.assertEquals(bioModels, rows.countRows("vc_biomodel"));
        Assertions.assertEquals(simulations, rows.countRows("vc_simulation"));
    }

    @Test
    public void aNameTheOwnerAlreadyUsesIsRefused() throws Exception {
        save(OWNER, newBioModel("characterize-taken"));
        long bioModels = rows.countRows("vc_biomodel");

        DataAccessException asNew = Assertions.assertThrows(DataAccessException.class, () -> save(OWNER, newBioModel("characterize-taken")));
        Assertions.assertTrue(asNew.getMessage().contains("already has a BioModel with name"), asNew.getMessage());

        BioModel other = save(OWNER, newBioModel("characterize-other"));
        other.setDescription("renamed");
        DataAccessException saveAs = Assertions.assertThrows(DataAccessException.class, () -> saveAs(OWNER, other, "characterize-taken"));
        Assertions.assertTrue(saveAs.getMessage().contains("already has a BioModel with name"), saveAs.getMessage());

        Assertions.assertEquals(bioModels + 1, rows.countRows("vc_biomodel"), "the only new version row is characterize-other's");
    }

    @Test
    public void anotherUserMayUseTheSameName() throws Exception {
        save(OWNER, newBioModel("characterize-shared-name"));
        BioModel others = save(OTHER, newBioModel("characterize-shared-name"));
        Assertions.assertEquals(Long.parseLong(OTHER.getID().toString()), row(others).ownerRef(), "names are unique per owner and type only");
    }

    // ---- a document owned by someone else ----

    @Test
    public void savingAnotherUsersDocumentSavesTheCallersOwnCopy() throws Exception {
        BioModel original = save(OWNER, newBioModel("characterize-foreign"));
        setAccess("vc_biomodel", key(original), PUBLIC, CURRENT);
        VersionRow originalRow = row(original);

        BioModel copy = save(OTHER, original);

        VersionRow copyRow = row(copy);
        Assertions.assertNotEquals(originalRow.id(), copyRow.id());
        Assertions.assertEquals(Long.parseLong(OTHER.getID().toString()), copyRow.ownerRef(), "owned by the caller");
        Assertions.assertNotEquals(originalRow.branchId(), copyRow.branchId(), "a new branch");
        Assertions.assertEquals(PRIVATE, copyRow.privacy());
        Assertions.assertEquals(CURRENT, copyRow.versionFlag());
        Assertions.assertTrue(copy.getDescription().startsWith("cloned from 'characterize-foreign' owned by user " + OWNER.getName()), copy.getDescription());
        Set<String> shared = new TreeSet<>(childKeys(original));
        shared.retainAll(childKeys(copy));
        Assertions.assertEquals(Set.of(), shared, "every child is cloned");
        Assertions.assertEquals(originalRow, row(original), "the original is unchanged");
        Assertions.assertEquals(Set.of(Long.parseLong(OTHER.getID().toString())),
                rows.longs("SELECT ownerRef FROM vc_simulation WHERE id IN (SELECT simRef FROM vc_biomodelsim WHERE bioModelRef = " + key(copy) + ")"),
                "the cloned simulations are the caller's");
    }

    // ---- versions on a branch (§4.3) ----

    @Test
    public void keysIncreaseAndDatesNeverDecreaseAlongABranch() throws Exception {
        BioModel v = save(OWNER, newBioModel("characterize-order"));
        for (int i = 1; i <= 3; i++) {
            v.setDescription("edit " + i);
            v = save(OWNER, v);
        }

        List<VersionRow> branch = rows.branch("vc_biomodel", row(v).branchId());
        Assertions.assertEquals(4, branch.size());
        for (int i = 1; i < branch.size(); i++) {
            VersionRow earlier = branch.get(i - 1);
            VersionRow later = branch.get(i);
            Assertions.assertTrue(later.id() > earlier.id(), "each save takes a larger key");
            Assertions.assertFalse(later.versionDate().before(earlier.versionDate()), "dates never decrease with the key");
            Assertions.assertEquals("edit " + i, later.annot(), "key order is save order");
            Assertions.assertNull(later.versionPRef(), "a version records no pointer to its base");
        }
    }

    @Test
    public void thisPathAcceptsABaseThatIsNoLongerTheNewest() throws Exception {
        BioModel base = save(OWNER, newBioModel("characterize-two-from-one"));
        String baseXml = XmlHelper.bioModelToXML(base);

        BioModel first = parse(new BigString(baseXml));
        first.setDescription("first edit");
        save(OWNER, first);
        BioModel second = parse(new BigString(baseXml));
        second.setDescription("second edit");
        save(OWNER, second);

        List<VersionRow> branch = rows.branch("vc_biomodel", row(base).branchId());
        Assertions.assertEquals(3, branch.size(), "both saves from the one base are versions on its branch");
        Assertions.assertEquals(List.of(CURRENT, CURRENT, CURRENT), branch.stream().map(VersionRow::versionFlag).toList());
    }
}
