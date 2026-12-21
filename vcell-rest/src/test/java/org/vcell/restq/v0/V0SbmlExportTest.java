package org.vcell.restq.v0;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SBML export on vcell-rest's classpath, which has no log4j-core (#2658): {@code SBMLExporter} used to set JSBML's log
 * level through log4j-core in its static initializer and could not be loaded here at all
 * ({@code NoClassDefFoundError: org/apache/logging/log4j/core/LoggerContext}).
 */
@Tag("Fast")
public class V0SbmlExportTest {

	@Test
	public void classpath_hasNoLog4jCore() {
		// the condition this test is about; if log4j-core is ever added, the test below stops proving anything
		assertThrows(ClassNotFoundException.class, () -> Class.forName("org.apache.logging.log4j.core.LoggerContext"));
	}

	@Test
	public void exportSbml_withoutLog4jCore() throws Exception {
		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(TestEndpointUtils.getResourceString("/TestVCML.vcml")));
		SimulationContext simulationContext = bioModel.getSimulationContext(0);
		String sbml = XmlHelper.exportSBML(bioModel, 3, 1, 0,
				simulationContext.getGeometryContext().getGeometry().getDimension() > 0, simulationContext, true);
		assertTrue(sbml.contains("<sbml"), sbml.substring(0, Math.min(400, sbml.length())));
	}
}
