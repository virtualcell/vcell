package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;

import cbit.vcell.math.Variable;
import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.document.TimeSeriesJobResults;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.VCDataIdentifier;

/**
 * The desktop's time plot of a membrane function of a volume variable on Chombo results, over RPC
 * ({@code DataServerImpl.getTimeSeriesValues}): {@code DataSetControllerImpl.findFunctionIndexes} names the volume
 * variable {@code X_INSIDE} (so Chombo reads its extrapolated values) and {@code SimulationData.getSimDataTimeSeries0}
 * looks that name up in the dataset's identifiers. Since {@code getEntry} no longer adds {@code X_INSIDE} to the shared
 * list (field-values step 7's review), the lookup must resolve it from {@code X}; before that fix it threw a
 * NullPointerException (the negative control: this test failed on #2422's head {@code 1c7c6f755a}). Also: the
 * dataset's identifiers list no {@code X_INSIDE} afterwards.
 */
@Tag("Fast")
public class ChomboMembraneFunctionTimeSeriesTest {

	@Test
	public void aMembraneFunctionOfAVolumeVariableHasATimeSeries(@TempDir Path root) throws Exception {
		FieldAnswers.Fixture chombo = FieldAnswers.fixtures().stream().filter(f -> f.name().equals("chombo_104116603"))
				.findFirst().orElseThrow();
		FieldAnswers.install(chombo, root);
		DataSetControllerImpl controller = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
				root.resolve("primary").toFile(), root.resolve("secondary").toFile());
		DataServerImpl rpc = new DataServerImpl(controller, null);
		VCDataIdentifier id = FieldAnswers.identifier(chombo, 0);
		OutputContext none = new OutputContext(new AnnotatedFunction[0]);
		DataIdentifier[] ids = rpc.getDataIdentifiers(none, DataServerAnswers.OWNER, id);
		DataIdentifier volume = Arrays.stream(ids).filter(d -> !d.isFunction() && d.getVariableType().equals(VariableType.VOLUME))
				.findFirst().orElseThrow();
		DataIdentifier membrane = Arrays.stream(ids).filter(d -> d.getVariableType().equals(VariableType.MEMBRANE) && d.getDomain() != null)
				.findFirst().orElse(null);
		CartesianMesh mesh = rpc.getMesh(DataServerAnswers.OWNER, id);
		assertTrue(mesh.isChomboMesh() && mesh.getNumMembraneElements() > 0, "a Chombo mesh with membrane elements");
		AnnotatedFunction m = new AnnotatedFunction("membraneOfVolume", new Expression(volume.getName() + " * 2"),
				membrane == null ? null : new Variable.Domain(membrane.getDomain().getName()), null, VariableType.MEMBRANE,
				AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION);
		OutputContext context = new OutputContext(new AnnotatedFunction[]{m});
		double[] times = rpc.getDataSetTimes(DataServerAnswers.OWNER, id);
		TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{m.getName()}, new int[][]{{0, 1}}, null,
				times[0], 1, times[times.length - 1], null);
		TimeSeriesJobResults results = rpc.getTimeSeriesValues(context, DataServerAnswers.OWNER, id, spec);
		assertNotNull(results);
		double[][] values = ((org.vcell.util.document.TSJobResultsNoStats) results).getTimesAndValuesForVariable(m.getName());
		assertNotNull(values, "values for the function");
		assertEquals(3, values.length, "the times, then one row per membrane element asked for");
		assertEquals(times.length, values[0].length, "one value per saved time");
		// no beside-membrane name added to the dataset's own identifier list (D1 filters them, so the list is read)
		java.util.Map<String, cbit.vcell.parser.SymbolTableEntry> entries = new java.util.HashMap<>();
		controller.getVCData(id).getEntries(entries);
		assertTrue(entries.keySet().stream().noneMatch(n -> n.endsWith("_INSIDE") || n.endsWith("_OUTSIDE")),
				"beside-membrane names in the dataset's list: " + entries.keySet());
	}
}
