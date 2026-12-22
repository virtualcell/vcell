package org.vcell.client.versions;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

@Tag("Fast")
public class VersionOrderTest {
	private static final User OWNER = new User("owner", new KeyValue("1"));

	// dates run backwards against keys: the order must come from the keys
	private static BioModelInfo version(long key, String givenName){
		Version version = new Version(new KeyValue(String.valueOf(key)), "model", VersionOrderTest.OWNER, new GroupAccessNone(), null,
				BigDecimal.ONE, new Date(1_800_000_000_000L - key * 1000L), VersionFlag.Current, null);
		BioModelInfo info = new BioModelInfo(version, (String) null, null);
		info.setGivenName(givenName);
		return info;
	}

	@Test
	public void newestIsByKey(){
		VCDocumentInfo older = VersionOrderTest.version(9, null);
		VCDocumentInfo newer = VersionOrderTest.version(10, null);
		Assertions.assertSame(newer, VersionOrder.newer(older, newer));
		Assertions.assertSame(newer, VersionOrder.newer(newer, older));
		Assertions.assertEquals(new BigDecimal("10"), VersionOrder.key(newer));
	}

	@Test
	public void latestThenOfficialThenBackup(){
		VCDocumentInfo v1 = VersionOrderTest.version(1, "First");
		VCDocumentInfo v2 = VersionOrderTest.version(2, null);
		VCDocumentInfo v3 = VersionOrderTest.version(3, "Figure 3");
		VCDocumentInfo v4 = VersionOrderTest.version(4, null);
		VCDocumentInfo v5 = VersionOrderTest.version(5, null);
		Assertions.assertEquals(List.of(v5, v3, v1, v4, v2), VersionOrder.latestThenOfficialThenBackup(List.of(v2, v5, v1, v4, v3)));
		VCDocumentInfo named = VersionOrderTest.version(6, "Latest and named");
		Assertions.assertEquals(List.of(named, v3, v1, v5), VersionOrder.latestThenOfficialThenBackup(List.of(v1, v3, v5, named)));
		Assertions.assertEquals(List.of(), VersionOrder.latestThenOfficialThenBackup(List.of()));
	}
}
