package org.vcell.client.versions;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Fast")
public class VcmlBaseTest {
	private static final String NS = "http://sourceforge.net/projects/vcell/vcml";

	private static String bioModel(String versionKey, String content){
		return "<vcml xmlns=\"" + NS + "\" Version=\"Rel_Version_7\"><BioModel Name=\"m\">"
				+ "<Version Name=\"m\" KeyValue=\"" + versionKey + "\" BranchId=\"5\"><Owner Name=\"u\" Identifier=\"1\"/></Version>"
				+ content + "</BioModel></vcml>";
	}

	@Test
	public void takesTheBasesTopVersionAndKeepsTheContent(){
		String latest = VcmlBaseTest.bioModel("100", "<Model Name=\"latest\"><Version KeyValue=\"7\"/></Model>");
		String named = VcmlBaseTest.bioModel("120", "<Model Name=\"work\"><Version KeyValue=\"8\"/></Model>");
		String result = VcmlBase.withBaseOf(latest, named);
		Assertions.assertTrue(result.contains("KeyValue=\"120\""), result);
		Assertions.assertFalse(result.contains("KeyValue=\"100\""), result);
		String compact = result.replaceAll(">\\s+<", "><").replace(" />", "/>"); // the result is indented
		Assertions.assertTrue(compact.contains("<Model Name=\"latest\"><Version KeyValue=\"7\"/></Model>"), result); // parts keep their keys
		Assertions.assertFalse(result.contains("work"), result);
		Assertions.assertTrue(result.indexOf("KeyValue=\"120\"") < result.indexOf("Name=\"latest\""), result); // still first
	}

	@Test
	public void refusesMismatchedKinds(){
		String bioModel = VcmlBaseTest.bioModel("100", "");
		String mathModel = "<vcml xmlns=\"" + NS + "\"><MathModel Name=\"m\"><Version KeyValue=\"3\"/></MathModel></vcml>";
		Assertions.assertThrows(IllegalArgumentException.class, () -> VcmlBase.withBaseOf(bioModel, mathModel));
		String unsaved = "<vcml xmlns=\"" + NS + "\"><BioModel Name=\"m\"/></vcml>";
		Assertions.assertThrows(IllegalArgumentException.class, () -> VcmlBase.withBaseOf(unsaved, bioModel));
	}
}
