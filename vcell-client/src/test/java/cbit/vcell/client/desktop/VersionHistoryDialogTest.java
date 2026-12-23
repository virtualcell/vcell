package cbit.vcell.client.desktop;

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
import java.time.Instant;
import java.util.Date;
import java.util.List;

/** Version History's rows: their kinds, the marks beside them, their order, and what the rename button says. */
@Tag("Fast")
public class VersionHistoryDialogTest {

	private static VersionHistoryDialog.Entry saved(long key, String givenName, boolean inThisWindow){
		return VersionHistoryDialogTest.saved(key, givenName, inThisWindow, "Rel_Version_8.4.2_build_01");
	}

	private static VersionHistoryDialog.Entry saved(long key, String givenName, boolean inThisWindow, String savedWith){
		Version version = new Version(new KeyValue(String.valueOf(key)), "My model", new User("me", new KeyValue("1")),
				new GroupAccessNone(), null, BigDecimal.ONE, new Date(1_800_000_000_000L), VersionFlag.Current, null);
		BioModelInfo info = new BioModelInfo(version, (String) null, VCellSoftwareVersion.fromString(savedWith));
		info.setGivenName(givenName);
		return VersionHistoryDialog.Entry.of(info, inThisWindow);
	}

	private static VersionHistoryDialog.Entry keptHere(){
		return new VersionHistoryDialog.Entry(Instant.EPOCH, "Autosaved", "Add Species", null, null, false);
	}

	@Test
	public void aVersionWithANameIsOfficialAndOneWithoutIsABackup(){
		Assertions.assertEquals(VersionHistoryDialog.Kind.OFFICIAL, VersionHistoryDialog.Kind.of(VersionHistoryDialogTest.saved(1, "Figure 3", false)));
		Assertions.assertEquals(VersionHistoryDialog.Kind.BACKUP, VersionHistoryDialog.Kind.of(VersionHistoryDialogTest.saved(1, null, false)));
		Assertions.assertEquals(VersionHistoryDialog.Kind.RECOVERY, VersionHistoryDialog.Kind.of(VersionHistoryDialogTest.keptHere()));
	}

	@Test
	public void aVersionFromBeforeNamesIsOfficial(){
		VersionHistoryDialog.Entry beforeNames = VersionHistoryDialogTest.saved(1, null, false, "Rel_Version_7.7.0_build_40");
		Assertions.assertEquals(VersionHistoryDialog.Kind.OFFICIAL, VersionHistoryDialog.Kind.of(beforeNames));
		Assertions.assertEquals("Official", VersionHistoryDialog.kindOf(beforeNames), "users know only Official and Backup");
	}

	@Test
	public void theKindColumnSaysJustTheKind(){
		Assertions.assertEquals("Official", VersionHistoryDialog.kindOf(VersionHistoryDialogTest.saved(1, "Figure 3", true)));
		Assertions.assertEquals("Backup", VersionHistoryDialog.kindOf(VersionHistoryDialogTest.saved(1, null, true)));
		Assertions.assertEquals("Autosaved", VersionHistoryDialog.kindOf(VersionHistoryDialogTest.keptHere()));
	}

	@Test
	public void theTagsMarkTheCurrentAndTheLatestVersion(){
		List<VersionHistoryDialog.Tag> both = VersionHistoryDialog.tagsOf(VersionHistoryDialogTest.saved(1, null, true), true);
		Assertions.assertEquals(List.of(VersionHistoryDialog.Tag.CURRENT, VersionHistoryDialog.Tag.LATEST), both);
		Assertions.assertEquals("Current, Latest", VersionHistoryDialog.tagLabels(both));
		Assertions.assertEquals(List.of(), VersionHistoryDialog.tagsOf(VersionHistoryDialogTest.keptHere(), false));
	}

	@Test
	public void theKeyExplainsEveryTag(){
		for (VersionHistoryDialog.Tag tag : VersionHistoryDialog.Tag.values()) {
			Assertions.assertTrue(VersionHistoryDialog.tagsKey().contains(tag.symbol()), tag.name());
			Assertions.assertTrue(VersionHistoryDialog.tagsKey().contains(tag.meaning()), tag.name());
		}
	}

	@Test
	public void theRenameButtonSaysWhatItDoes(){
		Assertions.assertEquals("Rename this Version", VersionHistoryDialog.renameText(true));
		Assertions.assertEquals("Make this Version Official", VersionHistoryDialog.renameText(false));
	}

	@Test
	public void aRenamedVersionIsStillTheSameVersion(){
		VersionHistoryDialog.Entry backup = VersionHistoryDialogTest.saved(9, null, false);
		Assertions.assertTrue(backup.isSameVersion(VersionHistoryDialogTest.saved(9, "Figure 3", true)));
		Assertions.assertFalse(backup.isSameVersion(VersionHistoryDialogTest.saved(10, null, false)));
		Assertions.assertFalse(backup.isSameVersion(VersionHistoryDialogTest.keptHere()));
		Assertions.assertFalse(VersionHistoryDialogTest.keptHere().isSameVersion(backup));
		Assertions.assertFalse(backup.isSameVersion(null));
	}

	@Test
	public void savedVersionsAreInKeyOrderWhateverTheirDates(){
		VersionHistoryDialog.Entry first = VersionHistoryDialogTest.saved(9, null, false);
		VersionHistoryDialog.Entry second = VersionHistoryDialogTest.saved(10, null, false);
		VersionHistoryDialog.Entry kept = VersionHistoryDialogTest.keptHere();
		Assertions.assertEquals(List.of(second, first, kept), VersionHistoryDialog.newestFirst(List.of(first, kept, second)));
	}
}
