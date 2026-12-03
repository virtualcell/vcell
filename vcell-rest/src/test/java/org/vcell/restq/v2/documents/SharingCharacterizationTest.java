package org.vcell.restq.v2.documents;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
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
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.GroupAccessAll;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.GroupAccessSome;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionableType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Characterization of today's sharing behaviour (docs/api-v2-database-families-design.md §5.3, build step 1),
 * through {@link DatabaseServerImpl}, the object the RPC {@code db} handler dispatches B19–B22 and B2 to. These
 * assertions record what today's code does, including what the design calls wrong; step 3 adds the v2 side.
 *
 * <ol>
 *   <li><b>A partly applied access list.</b> The desktop's permissions dialog
 *   ({@code DatabaseWindowManager.accessPermissions}) turns one edit into one B19 per added name and one B20 per
 *   removed name, collecting per-name errors and carrying on. {@link #applyLikeThePermissionsDialog} does the same.
 *   An edit with one unknown name therefore applies the others. <i>Expected on the RPC path</i>; with v2's
 *   {@code PUT …/access} (§2.6) nothing changes: {@code DocumentAccessResourceTest.anEditWithOneUnknownNameChangesNothing}.</li>
 *   <li><b>The cached VCML after a sharing change</b> (§1.2). A sharing change leaves the version's
 *   {@code vc_biomodelxml} row in place, so a later read serves the access the version had when the row was
 *   written. {@code curate} deletes the row, so the next read is regenerated with the current access and flag.</li>
 * </ol>
 */
@QuarkusTest
public class SharingCharacterizationTest {

	@Inject
	AgroalConnectionFactory agroalConnectionFactory;

	private static final User OWNER = TestEndpointUtils.vcellNagiosUser;
	private static final User MEMBER = TestEndpointUtils.randomUser;
	private static final User SUPPORT = TestEndpointUtils.vcellSupportUser;
	private static final String UNKNOWN_NAME = "noSuchVCellUser";

	private DatabaseServerImpl db;
	private KeyValue bioModelKey;

	@BeforeAll
	public static void setupConfig() {
		PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
	}

	@BeforeEach
	public void saveAPrivateBioModel() throws Exception {
		db = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
		BioModel bioModel = TestEndpointUtils.getTestBioModel();
		bioModel.setName("SharingCharacterization " + System.nanoTime());   // other tests may leave OWNER's models behind
		String vcml = XmlHelper.bioModelToXML(bioModel);
		BigString saved = db.saveBioModel(OWNER, new BigString(vcml), null);
		bioModelKey = XmlHelper.XMLToBioModel(new XMLSource(saved.toString())).getVersion().getVersionKey();
		Assertions.assertInstanceOf(GroupAccessNone.class, storedAccess(), "a saved BioModel starts private");
	}

	@AfterEach
	public void cleanup() throws Exception {
		TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
	}

	// ---------------------------------------------------------------------------------------------------------
	// 1. A partly applied access list
	// ---------------------------------------------------------------------------------------------------------

	@Test
	public void aDialogEditWithOneUnknownNameAppliesTheOtherNames() throws Exception {
		// private -> {member, unknown, support}: the two known names are added, the unknown one is reported
		List<String> errors = applyLikeThePermissionsDialog(List.of(MEMBER.getName(), UNKNOWN_NAME, SUPPORT.getName()));
		Assertions.assertEquals(1, errors.size(), "one error, for the unknown name: " + errors);
		Assertions.assertTrue(errors.get(0).contains(UNKNOWN_NAME), errors.get(0));
		Assertions.assertEquals(Set.of(MEMBER.getName(), SUPPORT.getName()), memberNames(storedAccess()),
				"RPC path, expected today: the edit is partly applied (v2's PUT would change nothing)");

		// {member, support} -> {support, unknown}: the unknown add fails, the removal of member still runs
		errors = applyLikeThePermissionsDialog(List.of(SUPPORT.getName(), UNKNOWN_NAME));
		Assertions.assertEquals(1, errors.size(), errors.toString());
		Assertions.assertEquals(Set.of(SUPPORT.getName()), memberNames(storedAccess()),
				"RPC path, expected today: the removal is applied although the edit as a whole failed");
	}

	/**
	 * The permissions dialog's loop ({@code DatabaseWindowManager.accessPermissions}, the "shared" branch): the
	 * difference between the stored list and the edited one, one B19 per added name, then one B20 per removed name;
	 * a {@link DataAccessException} is collected per name and the loop carries on. Returns the collected errors.
	 */
	private List<String> applyLikeThePermissionsDialog(List<String> editedNames) throws Exception {
		Set<String> original = memberNames(storedAccess());
		List<String> errors = new ArrayList<>();
		for (String name : editedNames) {
			if (original.contains(name)) continue;
			try {
				db.groupAddUser(OWNER, VersionableType.BioModelMetaData, bioModelKey, name, false);
			} catch (ObjectNotFoundException e) {
				errors.add("not found: " + e.getMessage());
				break;
			} catch (DataAccessException e) {
				errors.add("Error adding user '" + name + "' : " + e.getMessage());
			}
		}
		for (String name : original) {
			if (editedNames.contains(name)) continue;
			try {
				db.groupRemoveUser(OWNER, VersionableType.BioModelMetaData, bioModelKey, name, false);
			} catch (DataAccessException e) {
				errors.add("Error Removing user '" + name + "' : " + e.getMessage());
			}
		}
		return errors;
	}

	// ---------------------------------------------------------------------------------------------------------
	// 2. The cached VCML after a sharing change
	// ---------------------------------------------------------------------------------------------------------

	@Test
	public void theCachedVcmlKeepsTheOldAccessAfterASharingChange() throws Exception {
		Assertions.assertEquals(1, cacheRows(), "saving writes the cached VCML row");
		Assertions.assertInstanceOf(GroupAccessNone.class, vcmlAccess(OWNER), "cached VCML right after the save: private");

		// B19: share with a member. The row says shared; the cached VCML still says private, to the owner and the member.
		db.groupAddUser(OWNER, VersionableType.BioModelMetaData, bioModelKey, MEMBER.getName(), false);
		Assertions.assertEquals(Set.of(MEMBER.getName()), memberNames(storedAccess()));
		Assertions.assertEquals(1, cacheRows(), "a sharing change leaves the cached row in place");
		Assertions.assertInstanceOf(GroupAccessNone.class, vcmlAccess(OWNER),
				"recorded 2026-12-01: the cached VCML is stale after B19 (it still says private)");
		Assertions.assertInstanceOf(GroupAccessNone.class, vcmlAccess(MEMBER),
				"the member, who can now read it, is served the same stale access");

		// B22: make it public. Still the access of the save.
		db.groupSetPublic(OWNER, VersionableType.BioModelMetaData, bioModelKey);
		Assertions.assertInstanceOf(GroupAccessAll.class, storedAccess());
		Assertions.assertEquals(1, cacheRows());
		Assertions.assertInstanceOf(GroupAccessNone.class, vcmlAccess(OWNER),
				"recorded 2026-12-01: the cached VCML is stale after B22 (it still says private)");

		// B2 ARCHIVE deletes the row; the next read regenerates it with the current access and flag.
		db.curate(OWNER, new CurateSpec(db.getBioModelInfo(OWNER, bioModelKey), CurateSpec.ARCHIVE));
		Assertions.assertEquals(0, cacheRows(), "curate deletes the cached VCML row");
		BioModel regenerated = vcmlBioModel(OWNER);
		Assertions.assertInstanceOf(GroupAccessAll.class, regenerated.getVersion().getGroupAccess(),
				"after curate the VCML is regenerated with the current access");
		Assertions.assertTrue(regenerated.getVersion().getFlag().compareEqual(VersionFlag.Archived));
		Assertions.assertEquals(1, cacheRows(), "the read writes the row again");
	}

	// ---------------------------------------------------------------------------------------------------------

	private GroupAccess storedAccess() throws DataAccessException {
		BioModelInfo info = db.getBioModelInfo(OWNER, bioModelKey);
		return info.getVersion().getGroupAccess();
	}

	private static Set<String> memberNames(GroupAccess access) {
		Set<String> names = new TreeSet<>();
		if (access instanceof GroupAccessSome some) {
			for (User u : some.getNormalGroupMembers()) names.add(u.getName());
		}
		return names;
	}

	private BioModel vcmlBioModel(User reader) throws Exception {
		return XmlHelper.XMLToBioModel(new XMLSource(db.getBioModelXML(reader, bioModelKey).toString()));
	}

	private GroupAccess vcmlAccess(User reader) throws Exception {
		return vcmlBioModel(reader).getVersion().getGroupAccess();
	}

	private int cacheRows() throws Exception {
		Object lock = new Object();
		Connection con = agroalConnectionFactory.getConnection(lock);
		try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM vc_biomodelxml WHERE biomodelRef = ?")) {
			ps.setLong(1, Long.parseLong(bioModelKey.toString()));
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getInt(1);
			}
		} finally {
			agroalConnectionFactory.release(con, lock);
		}
	}
}
