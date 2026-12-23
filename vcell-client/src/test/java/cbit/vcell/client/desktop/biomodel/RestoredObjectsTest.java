package cbit.vcell.client.desktop.biomodel;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.model.Feature;
import cbit.vcell.model.Model;
import cbit.vcell.model.SimpleReaction;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** What undo and redo select again: the objects of the restored model that stand for those of the replaced one. */
@Tag("Fast")
public class RestoredObjectsTest {
	private BioModel replaced;
	private Model model;
	private SpeciesContext species;
	private SimpleReaction reaction;
	private SimulationContext application;

	@BeforeEach
	public void setUp() throws Exception {
		this.replaced = new BioModel(null);
		this.model = this.replaced.getModel();
		Feature structure = this.model.addFeature("cell");
		this.species = this.model.createSpeciesContext(structure);
		this.model.createSpeciesContext(structure);
		this.reaction = this.model.createSimpleReaction(structure);
		this.reaction.addReactant(this.species, 1);
		this.reaction.addProduct(this.species, 1);
		this.model.createSimpleReaction(structure);
		this.application = this.replaced.addNewSimulationContext("app", SimulationContext.Application.NETWORK_DETERMINISTIC);
	}

	// as an undo step does
	private BioModel copy() throws Exception {
		return XmlHelper.XMLToBioModel(new XMLSource(XmlHelper.bioModelToXML(this.replaced, true)));
	}

	@Test
	public void findsTheSameObjectsInTheRestoredModel() throws Exception {
		BioModel restored = this.copy();
		RestoredObjects objects = new RestoredObjects(this.replaced, restored);
		Assertions.assertSame(restored, objects.find(this.replaced));
		SimpleReaction restoredReaction = (SimpleReaction) restored.getModel().getReactionStep(this.reaction.getName());
		Assertions.assertSame(restoredReaction, objects.find(this.reaction));
		Assertions.assertSame(restored.getModel().getSpeciesContext(this.species.getName()), objects.find(this.species));
		Assertions.assertSame(restoredReaction.getKinetics().getKineticsParameters()[0], objects.find(this.reaction.getKinetics().getKineticsParameters()[0]));
		Assertions.assertEquals(this.reaction.getReactionParticipants()[1].getClass(), objects.find(this.reaction.getReactionParticipants()[1]).getClass(),
				"the product, though the reactant is the same species");
		SimulationContext restoredApplication = restored.getSimulationContext("app");
		Assertions.assertSame(restoredApplication, objects.find(this.application));
		Assertions.assertSame(restoredApplication.getReactionContext().getSpeciesContextSpecs(0).getSpeciesContext(),
				objects.find(this.application.getReactionContext().getSpeciesContextSpecs(0)).getSpeciesContext());
	}

	@Test
	public void findsAnObjectTheStepRenamedAndNoneForOneItRemoved() throws Exception {
		BioModel beforeRename = this.copy();
		String oldName = this.reaction.getName();
		this.reaction.setName("renamed");
		Assertions.assertSame(beforeRename.getModel().getReactionStep(oldName), new RestoredObjects(this.replaced, beforeRename).find(this.reaction));

		BioModel beforeAdding = this.copy();
		SimpleReaction added = this.model.createSimpleReaction(this.reaction.getStructure());
		RestoredObjects objects = new RestoredObjects(this.replaced, beforeAdding);
		Assertions.assertNull(objects.find(added), "undoing the addition leaves nothing to select");
		Assertions.assertNotNull(objects.find(this.reaction));
	}
}
