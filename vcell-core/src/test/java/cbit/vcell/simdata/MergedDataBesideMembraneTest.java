package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.solver.AnnotatedFunction;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.document.VCDataIdentifier;

/**
 * A merged dataset (two results compared) evaluates a membrane function of a volume variable's {@code _INSIDE} values
 * and resolves {@code X_INSIDE} without adding it to its identifier list ({@code MergedData.getEntry}, as
 * {@code SimulationData}'s since field-values step 7's review). D1 already filters such names out, so the test reads the
 * list itself. Negative control: with #2422's {@code MergedData} at {@code 1c7c6f755a}, whose {@code getEntry} still
 * added the name, the last assertion fails.
 */
@Tag("Fast")
public class MergedDataBesideMembraneTest {

	@Test
	public void evaluatingInsideValuesAddsNoIdentifier(@TempDir Path root) throws Exception {
		FieldAnswers.Fixture fv = FieldAnswers.fixtures().stream().filter(f -> f.name().equals("fv_1771409053"))
				.findFirst().orElseThrow();
		FieldAnswers.install(fv, root);
		DataSetControllerImpl controller = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
				root.resolve("primary").toFile(), root.resolve("secondary").toFile());
		DataServerImpl rpc = new DataServerImpl(controller, null);
		VCDataIdentifier one = FieldAnswers.identifier(fv, 0);
		MergedDataInfo merged = new MergedDataInfo(DataServerAnswers.OWNER, new VCDataIdentifier[]{one, one}, new String[]{"Data1", "Data2"});
		OutputContext none = new OutputContext(new AnnotatedFunction[0]);
		DataIdentifier[] ids = rpc.getDataIdentifiers(none, DataServerAnswers.OWNER, merged);
		DataIdentifier volume = Arrays.stream(ids).filter(d -> !d.isFunction() && d.getVariableType().equals(VariableType.VOLUME)
				&& d.getName().contains("C_cyt")).findFirst().orElseThrow();
		AnnotatedFunction m = new AnnotatedFunction("insideTwice", new Expression(volume.getName() + "_INSIDE * 2"), null,
				null, VariableType.MEMBRANE, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION);
		OutputContext context = new OutputContext(new AnnotatedFunction[]{m});
		double time = rpc.getDataSetTimes(DataServerAnswers.OWNER, merged)[0];
		SimDataBlock block = rpc.getSimDataBlock(context, DataServerAnswers.OWNER, merged, m.getName(), time);
		assertEquals(rpc.getMesh(DataServerAnswers.OWNER, one).getNumMembraneElements(), block.getData().length);
		// as DataSetControllerImpl.findFunctionIndexes names a volume variable for a Chombo membrane time series
		VCData data = controller.getVCData(merged);
		assertTrue(data instanceof MergedData);
		assertTrue(data.getEntry(volume.getName() + "_INSIDE") instanceof DataSetIdentifier, "the name still resolves");
		// the dataset's own identifier list (D1 filters these names out, so the list itself is what is checked)
		java.util.Map<String, cbit.vcell.parser.SymbolTableEntry> entries = new java.util.HashMap<>();
		data.getEntries(entries);
		List<String> beside = entries.keySet().stream().filter(n -> n.endsWith("_INSIDE") || n.endsWith("_OUTSIDE")).toList();
		assertTrue(beside.isEmpty(), "beside-membrane names in the dataset's list: " + beside);
	}
}
