package org.vcell.client.undo;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Fast")
public class VcmlEditDescriberTest {

	// a trimmed BioModel in the shape XmlHelper writes: global parameters, a compartment, species, reactions with their
	// own kinetics parameters, a diagram, and one application with generated math and a simulation
	private static final String BIOMODEL = "<vcml><BioModel Name=\"model\"><Model Name=\"unnamed\">"
			+ "<ModelParameters><Parameter Name=\"k1on\" Role=\"user defined\" Unit=\"s-1\">0.05</Parameter>"
			+ "<Parameter Name=\"c_initial\" Role=\"user defined\" Unit=\"uM\">5.0</Parameter></ModelParameters>"
			+ "<Compound Name=\"s1\" /><Compound Name=\"s3\" />"
			+ "<Feature Name=\"V\" KeyValue=\"1\" />"
			+ "<LocalizedCompound Name=\"p1\" CompoundRef=\"s1\" Structure=\"V\" KeyValue=\"2\" />"
			+ "<LocalizedCompound Name=\"p2\" CompoundRef=\"s3\" Structure=\"V\" KeyValue=\"3\" />"
			+ "<SimpleReaction Structure=\"V\" Name=\"Barbed\" KeyValue=\"4\"><Product LocalizedCompoundRef=\"p2\" Stoichiometry=\"1\" />"
			+ "<Kinetics KineticsType=\"GeneralLumpedKinetics\"><Parameter Name=\"k2on\" Role=\"user defined\" Unit=\"s-1\">0.5</Parameter></Kinetics></SimpleReaction>"
			+ "<SimpleReaction Structure=\"V\" Name=\"Pointed\" KeyValue=\"5\"><Product LocalizedCompoundRef=\"p1\" Stoichiometry=\"1\" />"
			+ "<Kinetics KineticsType=\"GeneralLumpedKinetics\"><Parameter Name=\"LumpedJ\" Role=\"lumped reaction rate\">k1on</Parameter></Kinetics></SimpleReaction>"
			+ "<Diagram Name=\"c0\" Structure=\"V\"><SimpleReactionShape SimpleReactionRef=\"Barbed\" LocationX=\"107\" LocationY=\"145\" />"
			+ "<LocalizedCompoundShape LocalizedCompoundRef=\"p1\" LocationX=\"151\" LocationY=\"85\" /></Diagram>"
			+ "</Model>"
			+ "<SimulationSpec Name=\"App\" Stochastic=\"false\"><Geometry Name=\"non-spatial1\" Dimension=\"0\"><Extent X=\"10.0\" /></Geometry>"
			+ "<ReactionContext><LocalizedCompoundSpec LocalizedCompoundRef=\"p1\"><InitialConcentration>0.0</InitialConcentration></LocalizedCompoundSpec></ReactionContext>"
			+ "<MathDescription Name=\"App_generated\"><Constant Name=\"k1on\">0.05</Constant></MathDescription>"
			+ "<Simulation Name=\"Simulation0\"><SolverTaskDescription TaskType=\"Unsteady\"><TimeBound StartTime=\"0.0\" EndTime=\"150.0\" /></SolverTaskDescription></Simulation>"
			+ "</SimulationSpec></BioModel></vcml>";

	private static String describe(String afterVcml){
		return VcmlEditDescriber.BIOMODEL.describe(VcmlEditDescriberTest.BIOMODEL, afterVcml);
	}

	private static String edited(String target, String replacement){
		Assertions.assertTrue(VcmlEditDescriberTest.BIOMODEL.contains(target), "the test model has " + target);
		return VcmlEditDescriberTest.BIOMODEL.replace(target, replacement);
	}

	@Test
	public void addingASpeciesNamesIt(){
		String after = VcmlEditDescriberTest.edited("<SimpleReaction Structure=\"V\" Name=\"Barbed\"",
				"<LocalizedCompound Name=\"s0\" CompoundRef=\"s0\" Structure=\"V\" KeyValue=\"9\" /><SimpleReaction Structure=\"V\" Name=\"Barbed\"");
		Assertions.assertEquals("Add Species s0", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void deletingAReactionNamesItAndNotTheMathItChanged(){
		int start = VcmlEditDescriberTest.BIOMODEL.indexOf("<SimpleReaction Structure=\"V\" Name=\"Pointed\"");
		int end = VcmlEditDescriberTest.BIOMODEL.indexOf("<Diagram");
		String after = VcmlEditDescriberTest.BIOMODEL.substring(0, start) + VcmlEditDescriberTest.BIOMODEL.substring(end);
		after = after.replace("<Constant Name=\"k1on\">0.05</Constant>", "");
		Assertions.assertEquals("Delete Reaction Pointed", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void deletingSeveralCountsThem(){
		String after = VcmlEditDescriberTest.BIOMODEL
				.replace("<LocalizedCompound Name=\"p1\" CompoundRef=\"s1\" Structure=\"V\" KeyValue=\"2\" />", "")
				.replace("<LocalizedCompound Name=\"p2\" CompoundRef=\"s3\" Structure=\"V\" KeyValue=\"3\" />", "");
		Assertions.assertEquals("Delete 2 Species", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void deletingACompartmentNamesTheCompartmentNotItsContents(){
		String after = VcmlEditDescriberTest.BIOMODEL.replace("<Feature Name=\"V\" KeyValue=\"1\" />", "")
				.replace("<LocalizedCompound Name=\"p1\" CompoundRef=\"s1\" Structure=\"V\" KeyValue=\"2\" />", "");
		Assertions.assertEquals("Delete Compartment V", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void renamingIsOneDeleteAndOneAddOfTheSameKind(){
		String after = VcmlEditDescriberTest.BIOMODEL.replace("Barbed", "Capping");
		Assertions.assertEquals("Rename Barbed to Capping", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void renamingAnApplicationIsNotAGeometryRename(){
		String after = VcmlEditDescriberTest.BIOMODEL.replace("SimulationSpec Name=\"App\"", "SimulationSpec Name=\"Spatial\"")
				.replace("non-spatial1", "non-spatial2");
		Assertions.assertEquals("Rename App to Spatial", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void changingKineticsNamesTheReaction(){
		String after = VcmlEditDescriberTest.edited("Unit=\"s-1\">0.5</Parameter>", "Unit=\"s-1\">0.7</Parameter>");
		Assertions.assertEquals("Edit Reaction Barbed", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void changingAGlobalParameterNamesItAndNotTheRegeneratedMath(){
		String after = VcmlEditDescriberTest.edited("Unit=\"s-1\">0.05</Parameter>", "Unit=\"s-1\">0.1</Parameter>")
				.replace("<Constant Name=\"k1on\">0.05</Constant>", "<Constant Name=\"k1on\">0.1</Constant>");
		Assertions.assertEquals("Edit Parameter k1on", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void changingASimulationNamesIt(){
		String after = VcmlEditDescriberTest.edited("EndTime=\"150.0\"", "EndTime=\"300.0\"");
		Assertions.assertEquals("Edit Simulation Simulation0", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void changingAnInitialConditionNamesTheApplication(){
		String after = VcmlEditDescriberTest.edited("<InitialConcentration>0.0</InitialConcentration>",
				"<InitialConcentration>2.0</InitialConcentration>");
		Assertions.assertEquals("Edit Application App", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void movingInTheDiagramOnly(){
		String after = VcmlEditDescriberTest.edited("LocationX=\"107\"", "LocationX=\"230\"");
		Assertions.assertEquals("Move in Diagram", VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void addingAndDeletingOneKindTogetherHasNoName(){
		String after = VcmlEditDescriberTest.BIOMODEL.replace("Barbed", "Capping").replace("Pointed", "Severing");
		Assertions.assertNull(VcmlEditDescriberTest.describe(after));
	}

	@Test
	public void anUnnamedChangeHasNoName(){
		String after = VcmlEditDescriberTest.edited("<Compound Name=\"s3\" />", "<Compound Name=\"s3\" Annotation=\"x\" />");
		Assertions.assertNull(VcmlEditDescriberTest.describe(after));
		Assertions.assertNull(VcmlEditDescriberTest.describe(VcmlEditDescriberTest.BIOMODEL));
		Assertions.assertNull(VcmlEditDescriber.BIOMODEL.describe(null, VcmlEditDescriberTest.BIOMODEL));
	}

	@Test
	public void kineticsParametersAreNotGlobalParameters(){
		Assertions.assertEquals(java.util.List.of("k1on", "c_initial"),
				VcmlEditDescriber.namesOf(new VcmlEditDescriber.ElementKind("Parameter", "Parameter", "Parameters", true, "ModelParameters", true),
						VcmlEditDescriberTest.BIOMODEL));
	}

	@Test
	public void longNamesAreShortened(){
		String longName = "a_reaction_name_far_longer_than_the_menu_should_show";
		String after = VcmlEditDescriberTest.BIOMODEL.replace("Barbed", longName);
		String label = VcmlEditDescriberTest.describe(after);
		Assertions.assertTrue(label.startsWith("Rename Barbed to a_reaction_name"), label);
		Assertions.assertTrue(label.endsWith("…"), label);
	}

	@Test
	public void imagePixelsAreComparedButNotScannedPerKind(){
		String image = "<Image Name=\"img\"><ImageData X=\"2\" Y=\"1\" Z=\"1\">0A0B</ImageData></Image>";
		String withImage = VcmlEditDescriberTest.BIOMODEL.replace("<Extent X=\"10.0\" />", "<Extent X=\"10.0\" />" + image);
		String repainted = withImage.replace(">0A0B<", ">0A0C<");
		Assertions.assertFalse(VcmlEditDescriber.withoutPixels(withImage).contains("0A0B"));
		Assertions.assertEquals("Edit Geometry non-spatial1", VcmlEditDescriber.BIOMODEL.describe(withImage, repainted));
	}

	@Test
	public void mathModelEditsNameTheMath(){
		String mathModel = "<vcml><MathModel Name=\"m\"><Geometry Name=\"g\" Dimension=\"0\" />"
				+ "<MathDescription Name=\"m_math\"><Constant Name=\"k\">1.0</Constant></MathDescription>"
				+ "<Simulation Name=\"Simulation0\"><TimeBound EndTime=\"10.0\" /></Simulation></MathModel></vcml>";
		Assertions.assertEquals("Edit Math", VcmlEditDescriber.MATHMODEL.describe(mathModel, mathModel.replace("1.0", "2.0")));
		Assertions.assertEquals("Add Simulation Simulation1", VcmlEditDescriber.MATHMODEL.describe(mathModel,
				mathModel.replace("</MathModel>", "<Simulation Name=\"Simulation1\" /></MathModel>")));
	}
}
