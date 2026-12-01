package cbit.vcell.biomodel;

import cbit.vcell.biomodel.meta.VCID;
import cbit.vcell.biomodel.meta.VCIDNames;
import cbit.vcell.biomodel.meta.VCIDNames.Role;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SpeciesContextSpec;
import cbit.vcell.mapping.StructureMapping;
import cbit.vcell.model.Kinetics;
import cbit.vcell.model.ReactionStep;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.TokenMangler;
import org.vcell.util.document.Identifiable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * {@link BioModel#getIdentifiableObject(VCID)} must find what {@link BioModel#getVCID(Identifiable)} identifies.
 * Parameter VCIDs hold their owners' names separately, since application and reaction names may contain '.'; the
 * string form documents save must not change.
 */
@Tag("Fast")
public class BioModelVCIDTest {

    /** Has an application named "const. active Ras-GTP, -sorafenib". */
    private static final String FIXTURE = "/org/vcell/sbml/vcml_published/biomodel_147699816.vcml";

    @Test
    public void dottedNameVCIDsRoundTrip() throws Exception {
        BioModel bioModel = BioModelVCIDTest.readFixture();
        Assertions.assertTrue(Arrays.stream(bioModel.getSimulationContexts()).anyMatch(sc -> sc.getName().contains(".")),
                "fixture should have an application name containing '.'");

        List<Identifiable> parameters = new ArrayList<>();
        for (SimulationContext simContext : bioModel.getSimulationContexts()) {
            for (SpeciesContextSpec spec : simContext.getReactionContext().getSpeciesContextSpecs()) {
                parameters.addAll(Arrays.asList(spec.getParameters()));
            }
            for (StructureMapping mapping : simContext.getGeometryContext().getStructureMappings()) {
                parameters.addAll(Arrays.asList(mapping.getParameters()));
            }
        }
        for (ReactionStep reaction : bioModel.getModel().getReactionSteps()) {
            for (Kinetics.KineticsParameter parameter : reaction.getKinetics().getKineticsParameters()) {
                parameters.add(parameter);
            }
        }
        Assertions.assertFalse(parameters.isEmpty());
        for (Identifiable parameter : parameters) {
            VCID vcid = bioModel.getVCID(parameter);
            Assertions.assertSame(parameter, bioModel.getIdentifiableObject(vcid), "VCID " + vcid.toASCIIString());
        }
    }

    /** Saved VCIDs (single-name entities) read back from their string form, unchanged. */
    @Test
    public void savedVCIDsRoundTripThroughText() throws Exception {
        BioModel bioModel = BioModelVCIDTest.readFixture();
        List<Identifiable> saved = new ArrayList<>();
        saved.add(bioModel);
        saved.addAll(Arrays.asList(bioModel.getModel().getSpeciesContexts()));
        saved.addAll(Arrays.asList(bioModel.getModel().getReactionSteps()));
        saved.addAll(Arrays.asList(bioModel.getModel().getStructures()));
        saved.addAll(Arrays.asList(bioModel.getModel().getModelParameters()));
        saved.addAll(Arrays.asList(bioModel.getSimulationContexts()));
        for (Identifiable identifiable : saved) {
            VCID vcid = bioModel.getVCID(identifiable);
            VCID read = VCID.fromString(vcid.toASCIIString());
            Assertions.assertEquals(vcid, read, vcid.toASCIIString());
            Assertions.assertEquals(vcid.toASCIIString(), read.toASCIIString());
            Assertions.assertSame(identifiable, bioModel.getIdentifiableObject(read), vcid.toASCIIString());
        }
    }

    /** The string form is the class, then the names joined with '.' and mangled, as before names were kept apart. */
    @Test
    public void stringFormIsUnchanged() throws Exception {
        BioModel bioModel = BioModelVCIDTest.readFixture();
        SimulationContext application = Arrays.stream(bioModel.getSimulationContexts())
                .filter(sc -> sc.getName().contains(".")).findFirst().orElseThrow();
        SpeciesContext speciesContext = bioModel.getModel().getSpeciesContexts()[0];
        SpeciesContextSpec.SpeciesContextSpecParameter initialConcentration = application.getReactionContext()
                .getSpeciesContextSpec(speciesContext).getParameterFromRole(SpeciesContextSpec.ROLE_InitialConcentration);
        String joined = application.getName() + "." + speciesContext.getName() + "." + initialConcentration.getName();
        Assertions.assertEquals(VCID.CLASS_SPECIES_CONTEXT_SPEC_PARAMETER + "(" + TokenMangler.mangleVCId(joined) + ")",
                bioModel.getVCID(initialConcentration).toASCIIString());
        VCIDNames names = bioModel.getVCID(initialConcentration).getNames();
        Assertions.assertEquals(application.getName(), names.get(Role.APPLICATION));
        Assertions.assertEquals(speciesContext.getName(), names.get(Role.SPECIES_CONTEXT));
        Assertions.assertEquals(initialConcentration.getName(), names.get(Role.PARAMETER));
        Assertions.assertEquals(joined, names.joined());
        Assertions.assertEquals("SpeciesContext(" + TokenMangler.mangleVCId(speciesContext.getName()) + ")",
                bioModel.getVCID(speciesContext).toASCIIString());
    }

    /** Roles are not in the text: a parameter VCID read back has one NAME, which a parameter lookup does not guess at. */
    @Test
    public void textVCIDsHaveNoRoles() throws Exception {
        BioModel bioModel = BioModelVCIDTest.readFixture();
        SimulationContext application = bioModel.getSimulationContexts()[0];
        SpeciesContext speciesContext = bioModel.getModel().getSpeciesContexts()[0];
        SpeciesContextSpec.SpeciesContextSpecParameter initialConcentration = application.getReactionContext()
                .getSpeciesContextSpec(speciesContext).getParameterFromRole(SpeciesContextSpec.ROLE_InitialConcentration);
        VCID read = VCID.fromString(bioModel.getVCID(initialConcentration).toASCIIString());
        Assertions.assertTrue(read.getNames().hasAll(Role.NAME));
        Assertions.assertFalse(read.getNames().hasAll(Role.APPLICATION));
        Assertions.assertNull(bioModel.getIdentifiableObject(read));
    }

    private static BioModel readFixture() throws Exception {
        try (InputStream in = Objects.requireNonNull(BioModelVCIDTest.class.getResourceAsStream(FIXTURE))) {
            return XmlHelper.XMLToBioModel(new XMLSource(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        }
    }
}
