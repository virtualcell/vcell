package org.vcell.client.versions;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellSoftwareVersion;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import java.math.BigDecimal;
import java.util.Date;

/** Which versions are Official, Backup and classic; a classic one is Official to the user. */
@Tag("Fast")
public class VersionKindTest {

	private static BioModelInfo savedWith(String softwareVersion, String givenName){
		Version version = new Version(new KeyValue("1"), "model", new User("me", new KeyValue("1")), new GroupAccessNone(), null,
				BigDecimal.ONE, new Date(1_700_000_000_000L), VersionFlag.Current, null);
		BioModelInfo info = new BioModelInfo(version, (String) null, VCellSoftwareVersion.fromString(softwareVersion));
		info.setGivenName(givenName);
		return info;
	}

	@Test
	public void aVersionFromBeforeNamesIsClassicAndCountsAsOfficial(){
		for (String beforeNames : new String[] {null, "", "unknown", "Rel_Version_4.8_build_01", "Rel_Version_7.7.0_build_40", "Alpha_Version_8.3.28_build_01"}) {
			BioModelInfo saved = VersionKindTest.savedWith(beforeNames, null);
			Assertions.assertEquals(VersionKind.CLASSIC, VersionKind.of(saved), beforeNames);
			Assertions.assertTrue(VersionKind.isOfficial(saved), beforeNames);
		}
	}

	@Test
	public void aVersionWithoutANameIsABackupOnceVersionsCouldHaveNames(){
		for (String withNames : new String[] {"Test_Version_8.4.1_build_01", "Rel_Version_8.10.0_build_01", "Rel_Version_9.0.0_build_01"}) {
			BioModelInfo saved = VersionKindTest.savedWith(withNames, null);
			Assertions.assertEquals(VersionKind.BACKUP, VersionKind.of(saved), withNames);
			Assertions.assertFalse(VersionKind.isOfficial(saved), withNames);
		}
	}

	@Test
	public void aNameMakesAnyVersionOfficial(){
		Assertions.assertEquals(VersionKind.OFFICIAL, VersionKind.of(VersionKindTest.savedWith("Rel_Version_8.4.2_build_01", "Figure 3")));
		Assertions.assertEquals(VersionKind.OFFICIAL, VersionKind.of(VersionKindTest.savedWith("Rel_Version_7.7.0_build_40", "Figure 3")));
	}
}
