package cbit.vcell.math;

import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.FunctionInvocation;
import cbit.vcell.xml.XmlHelper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code normalZ()}, the membrane normal's Z component, is a reserved math function as {@code normalX()} and
 * {@code normalY()} are (vcell#2598): it parses, binds in a MathDescription, and survives the VCML text and the math
 * XML.
 */
@Tag("Fast")
public class MembraneNormalZTest {

	/** a 3D moving-boundary task (a sphere in a box): its front's velocity is edited to read the normal */
	static final String MOVING_3D = "/org/vcell/solver/fenics/moving3d_furrow_SimID_516481304_0__0.simtask.xml";

	/** the 3D moving fixture with its front moving along its own normal at speed {@code speed}: X, Y and Z */
	public static String sphereOnItsNormal(double speed) throws Exception {
		String xml;
		try (InputStream in = MembraneNormalZTest.class.getResourceAsStream(MOVING_3D)) {
			assertNotNull(in, MOVING_3D);
			xml = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
		}
		String edited = xml
				.replace("<Function Name=\"sobj_Cyt1_EC0_velX\" Domain=\"Cyt_EC_membrane\">sproc_0.velocityX</Function>",
						"<Function Name=\"sobj_Cyt1_EC0_velX\" Domain=\"Cyt_EC_membrane\">(" + speed + " * normalX())</Function>")
				.replace("<Function Name=\"sobj_Cyt1_EC0_velY\" Domain=\"Cyt_EC_membrane\">sproc_0.velocityY</Function>",
						"<Function Name=\"sobj_Cyt1_EC0_velY\" Domain=\"Cyt_EC_membrane\">(" + speed + " * normalY())</Function>")
				.replace("<Function Name=\"sobj_Cyt1_EC0_velZ\" Domain=\"Cyt_EC_membrane\">sproc_0.velocityZ</Function>",
						"<Function Name=\"sobj_Cyt1_EC0_velZ\" Domain=\"Cyt_EC_membrane\">(" + speed + " * normalZ())</Function>");
		assertEquals(3, edited.split("normal[XYZ]\\(\\)", -1).length - 1, "the three velocity components edited");
		return edited;
	}

	@Test
	public void testNormalZParses() throws Exception {
		Expression exp = new Expression("0.5 * normalZ()");
		FunctionInvocation[] calls = exp.getFunctionInvocations(null);
		assertEquals(1, calls.length);
		assertEquals("normalZ", calls[0].getFunctionName());
		assertEquals("(0.5 * normalZ())", exp.infix());
		// reserved, as normalX and normalY are (a math's own function of that name would be refused)
		assertNotNull(ReservedMathSymbolEntries.getEntry("normalX()", false));
		assertNotNull(ReservedMathSymbolEntries.getEntry("normalZ()", false), "normalZ is a reserved math function");
	}

	@Test
	public void testNormalZBindsAndRoundTripsThroughVcmlAndXml() throws Exception {
		SimulationTask simTask = XmlHelper.XMLToSimTask(sphereOnItsNormal(0.5));
		MathDescription math = simTask.getSimulation().getMathDescription();
		assertTrue(math.isValid(), math.getWarning());
		Function velZ = (Function) math.getVariable("sobj_Cyt1_EC0_velZ");
		assertEquals("(0.5 * normalZ())", velZ.getExpression().infix());
		// bound to the reserved function, not left unresolved
		assertNotNull(ReservedMathSymbolEntries.getEntry("normalZ()", false), "normalZ is a reserved math function");

		// the VCML text (the database and the math editor)
		String vcml = math.getVCML_database();
		assertTrue(vcml.contains("normalZ()"), vcml);
		MathDescription fromVcml = MathDescription.fromEditor(math, vcml);
		assertTrue(fromVcml.isValid(), fromVcml.getWarning());
		assertEquals(vcml, fromVcml.getVCML_database(), "VCML round trip");
		assertEquals("(0.5 * normalZ())", fromVcml.getVariable("sobj_Cyt1_EC0_velZ").getExpression().infix());

		// the math XML (the SimulationTask a solver is given)
		String xml = XmlHelper.simTaskToXML(simTask);
		assertTrue(xml.contains("normalZ()"), "normalZ() written to the XML");
		MathDescription fromXml = XmlHelper.XMLToSimTask(xml).getSimulation().getMathDescription();
		assertTrue(fromXml.isValid(), fromXml.getWarning());
		assertEquals(vcml, fromXml.getVCML_database(), "XML round trip");
		assertTrue(Arrays.stream(fromXml.getVariable("sobj_Cyt1_EC0_velZ").getExpression().getFunctionInvocations(null))
				.anyMatch(fi -> fi.getFunctionName().equals("normalZ")));
	}
}
