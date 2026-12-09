package org.vcell.vis.mapping.chombo;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.vis.chombo.ChomboDataset;
import org.vcell.vis.chombo.ChomboDataset.ChomboCombinedVolumeMembraneDomain;
import org.vcell.vis.chombo.ChomboMeshData;
import org.vcell.vis.io.ChomboFileReader;
import org.vcell.vis.io.ChomboFiles;
import org.vcell.vis.io.VtuFunctionNotEvaluatedException;
import org.vcell.vis.io.VtuVarInfo;

import cbit.vcell.math.VariableType.VariableDomain;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * Functions on Chombo's VTU meshes (RPC D22, {@code DataSetControllerImpl.getVtuMeshData}), as the data server runs
 * them. On dev (2026-12-09) every function of a two-domain Chombo result failed: {@code C_init_0}, a function of
 * {@code x} and {@code y}, with "unable to find data for variable x", and {@code Cflux = 0.5 (Cout − Cins)} with
 * "unable to find data for variable Cins" in domain {@code outside}, because the evaluation looked every name up as a
 * variable stored in the cell's own domain.
 * <p>
 * The run is the 3D fixture of {@code org/vcell/vis/chombo} ({@code 104116603}, one volume domain, 8³ cells of
 * 1.25 µm) with functions added to its {@code .functions}, written without a domain as on dev, so that every volume
 * domain lists them. {@code RanC_nuc} at t = 0 is {@code 1e-8 · code}, the code of the voxel holding the point where
 * the solver evaluated it ({@link #code}): a function of {@code x}, {@code y}, {@code z} giving the code of the cell
 * centre must match it in every cell.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class ChomboVtuFunctionTest {

	static final User OWNER = new User("schaff", new KeyValue("17"));
	static final String SIM = "104116603";
	static final String VOLUME = "subdomain1.vol0";
	static final String MEMBRANE = "subdomain1.vol0_Membrane";
	static final double H = 1.25;
	static final double RANC_NUC_SCALE = 1e-8;

	/** Function lines (no domain) appended to the fixture's {@code .functions}. */
	static final String FUNCTIONS = String.join("\n",
			"vtuFnCode; ((floor((x / 1.25)) + (100.0 * floor((y / 1.25)))) + (10000.0 * floor((z / 1.25)))); ; Volume_VariableType; false",
			"vtuFnSum; (RanC_cyt + (2.0 * C_cyt)); ; Volume_VariableType; false",
			"vtuFnNested; (t * vtuFnSum); ; Volume_VariableType; false",
			"vtuFnConstant; 3.5; ; Volume_VariableType; false",
			"vtuFnRegion; (C_cyt / vcRegionVolume('subdomain1')); ; Volume_VariableType; false",
			"vtuFnMembrane; (2.0 * s2); ; Membrane_VariableType; false",
			"");

	private static final String[] SUFFIXES = { ".functions", ".fvinput", ".hdf5", ".log", ".mesh.hdf5", "00.hdf5.zip",
			"000000_subdomain1_vol0.hdf5", "000050_subdomain1_vol0.hdf5", "000100_subdomain1_vol0.hdf5", "_0.simtask.xml" };

	static double code(double x, double y, double z) {
		return Math.floor(x / H) + 100 * Math.floor(y / H) + 10000 * Math.floor(z / H);
	}

	/** The fixture under {@code root/<owner>/}, with {@link #FUNCTIONS} added when {@code withFunctions}. */
	static void install(Path root, boolean withFunctions) throws Exception {
		Path userDir = Files.createDirectories(root.resolve(OWNER.getName()));
		for (String suffix : SUFFIXES) {
			String name = "SimID_" + SIM + "_0_" + suffix;
			try (InputStream in = ChomboVtuFunctionTest.class.getResourceAsStream("/org/vcell/vis/chombo/" + name)) {
				Assertions.assertNotNull(in, "test resource " + name + " missing");
				Files.copy(in, userDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
			}
		}
		if (withFunctions) {
			Files.writeString(userDir.resolve("SimID_" + SIM + "_0_.functions"), "\n" + FUNCTIONS, StandardCharsets.UTF_8,
					StandardOpenOption.APPEND);
		}
	}

	static VCSimulationDataIdentifier vcdID() {
		return new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(SIM), OWNER), 0);
	}

	@Test
	public void functionsOfCoordinatesTimeAndVariablesAreEvaluatedOnTheVtuCells(@TempDir Path root) throws Exception {
		install(root, true);
		withServer(root, (server, controller) -> {
			OutputContext none = new OutputContext(new AnnotatedFunction[0]);
			Map<String, VtuVarInfo> vars = new HashMap<>();
			for (VtuVarInfo v : server.getVtuVarInfos(OWNER, none, vcdID())) {
				vars.put(v.name + "@" + v.domainName, v);
			}
			for (String fn : List.of("vtuFnCode", "vtuFnSum", "vtuFnNested", "vtuFnConstant", "vtuFnRegion")) {
				Assertions.assertNotNull(vars.get(fn + "@" + VOLUME), fn + " is listed in " + VOLUME + ": " + vars.keySet());
				Assertions.assertNotNull(vars.get(fn + "@" + VOLUME).functionExpression, fn + " is a function");
			}
			Assertions.assertNotNull(vars.get("vtuFnMembrane@" + MEMBRANE), "the membrane function is listed: " + vars.keySet());
			double[] times = server.getDataSetTimes(OWNER, vcdID());
			Assertions.assertTrue(times.length > 1);

			// x, y, z: the cell centres, in the voxel the solver evaluated RanC_nuc in at t = 0
			double[] code = server.getVtuMeshData(OWNER, none, vcdID(), vars.get("vtuFnCode@" + VOLUME), times[0]);
			double[] ranCNuc0 = server.getVtuMeshData(OWNER, none, vcdID(), vars.get("RanC_nuc@" + VOLUME), times[0]);
			Assertions.assertEquals(ranCNuc0.length, code.length);
			Assertions.assertTrue(code.length > 100, "cells: " + code.length);
			for (int c = 0; c < code.length; c++) {
				Assertions.assertEquals(Math.round(ranCNuc0[c] / RANC_NUC_SCALE), code[c], 0.0, "cell " + c);
			}
			for (double time : times) {
				double[] ranCCyt = server.getVtuMeshData(OWNER, none, vcdID(), vars.get("RanC_cyt@" + VOLUME), time);
				double[] cCyt = server.getVtuMeshData(OWNER, none, vcdID(), vars.get("C_cyt@" + VOLUME), time);
				double[] sum = server.getVtuMeshData(OWNER, none, vcdID(), vars.get("vtuFnSum@" + VOLUME), time);
				double[] nested = server.getVtuMeshData(OWNER, none, vcdID(), vars.get("vtuFnNested@" + VOLUME), time);
				double[] constant = server.getVtuMeshData(OWNER, none, vcdID(), vars.get("vtuFnConstant@" + VOLUME), time);
				for (int c = 0; c < sum.length; c++) {
					double expected = ranCCyt[c] + 2.0 * cCyt[c];
					Assertions.assertEquals(expected, sum[c], 0.0, "vtuFnSum, cell " + c + " at t=" + time);
					// a function of a function: substituted, then evaluated with t
					Assertions.assertEquals(time * expected, nested[c], Math.abs(time * expected) * 1e-12, "vtuFnNested, cell " + c);
					Assertions.assertEquals(3.5, constant[c], 0.0, "vtuFnConstant, cell " + c);
				}
			}

			// what has no values on these meshes is refused as unsupported, not answered wrong or failed otherwise
			assertNotEvaluated(server, controller, none, vars.get("vtuFnRegion@" + VOLUME), times[0], "vcRegionVolume");
			// a membrane function was all zeros (getMembraneCellData's answer for a name it does not store)
			assertNotEvaluated(server, controller, none, vars.get("vtuFnMembrane@" + MEMBRANE), times[0], "membrane function");
		});
	}

	/** Negative control: the fixture without the added functions lists none of them. */
	@Test
	public void theFixtureHasNoSuchFunctionsOfItsOwn(@TempDir Path root) throws Exception {
		install(root, false);
		withServer(root, (server, controller) -> {
			for (VtuVarInfo v : server.getVtuVarInfos(OWNER, new OutputContext(new AnnotatedFunction[0]), vcdID())) {
				Assertions.assertFalse(v.name.startsWith("vtuFn"), v.name);
				Assertions.assertNull(v.functionExpression, v.name + " (the fixture lists no function on its VTU meshes)");
			}
		});
	}

	/**
	 * A function of a variable stored only in another domain: NaN there, as the cartesian path's Chombo data is outside
	 * its domain (dev's {@code Cflux = 0.5 (Cout − Cins)} in domain {@code outside}). A second domain is added to the
	 * fixture's dataset, storing {@code Cother}.
	 */
	@Test
	public void aVariableOfAnotherDomainIsNaN(@TempDir Path root) throws Exception {
		install(root, false);
		ChomboFiles chomboFiles;
		DataSetControllerImpl controller = new DataSetControllerImpl(new Cachetable(10 * Cachetable.minute, 100_000_000L),
				root.toFile(), null);
		chomboFiles = controller.getChomboFiles(vcdID());
		ChomboDataset dataset = ChomboFileReader.readDataset(chomboFiles, chomboFiles.getTimeIndices().get(0));
		ChomboCombinedVolumeMembraneDomain own = dataset.getCombinedVolumeMembraneDomains().get(0);
		ChomboMeshData other = new ChomboMeshData(own.getChomboMesh(), own.getChomboMeshData().getTime());
		other.addComponentName("Cother");
		dataset.addDomain(new ChomboCombinedVolumeMembraneDomain(chomboFiles.getEntries(0).get(0), own.getChomboMesh(), other, 1));

		List<ChomboCellIndices> cells = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			cells.add(new ChomboVtkFileWriter.SimpleChomboCellIndices(0, 0, i));
		}
		double[] cCyt = own.getChomboMeshData().getVolumeCellData("C_cyt", cells);
		double[] mixed = ChomboVtkFileWriter.evaluateFunction(fn("mixed", "(C_cyt - Cother)"), dataset, own.getChomboMeshData(), cells, 0.0);
		double[] ownOnly = ChomboVtkFileWriter.evaluateFunction(fn("own", "(2.0 * C_cyt)"), dataset, own.getChomboMeshData(), cells, 0.0);
		for (int c = 0; c < cells.size(); c++) {
			Assertions.assertTrue(Double.isNaN(mixed[c]), "a variable of another domain is NaN here: " + mixed[c]);
			Assertions.assertEquals(2.0 * cCyt[c], ownOnly[c], 0.0);
		}
		// a name that is no variable of the results is not guessed at
		VtuFunctionNotEvaluatedException e = Assertions.assertThrows(VtuFunctionNotEvaluatedException.class,
				() -> ChomboVtkFileWriter.evaluateFunction(fn("unknown", "(C_cyt - nowhere)"), dataset, own.getChomboMeshData(), cells, 0.0));
		Assertions.assertTrue(e.getMessage().contains("'nowhere'"), e.getMessage());
	}

	private static VtuVarInfo fn(String name, String expression) {
		return new VtuVarInfo(name, name, VOLUME, VariableDomain.VARIABLEDOMAIN_VOLUME, expression, VtuVarInfo.DataType.CellData, false);
	}

	/**
	 * {@code var} is refused with a {@link VtuFunctionNotEvaluatedException}, which the v2 data service answers as a
	 * {@code 400}; RPC ({@link DataServerImpl}) keeps its message, as it keeps every VTU failure's.
	 */
	private static void assertNotEvaluated(DataServerImpl server, DataSetControllerImpl controller, OutputContext none,
			VtuVarInfo var, double time, String what) throws Exception {
		Assertions.assertNotNull(var);
		DataAccessException e = Assertions.assertThrows(DataAccessException.class,
				() -> controller.getVtuMeshData(controller.getChomboFiles(vcdID()), none, vcdID(), var, time), var.name);
		Assertions.assertInstanceOf(VtuFunctionNotEvaluatedException.class, e.getCause(), var.name + ": " + e);
		Assertions.assertTrue(e.getMessage().contains(what), e.getMessage());
		DataAccessException rpc = Assertions.assertThrows(DataAccessException.class,
				() -> server.getVtuMeshData(OWNER, none, vcdID(), var, time), var.name);
		Assertions.assertTrue(rpc.getMessage().contains(what), rpc.getMessage());
	}

	interface ServerTest {
		void run(DataServerImpl server, DataSetControllerImpl controller) throws Exception;
	}

	/** As the data service runs: the storage root from the property, {@code vcell.vtk.pythonDir} not set. */
	static void withServer(Path root, ServerTest test) throws Exception {
		String previousRoot = System.getProperty(PropertyLoader.primarySimDataDirInternalProperty);
		String previousPython = System.getProperty(PropertyLoader.vtkPythonDir);
		System.setProperty(PropertyLoader.primarySimDataDirInternalProperty, root.toString());
		System.clearProperty(PropertyLoader.vtkPythonDir);
		try {
			DataSetControllerImpl controller = new DataSetControllerImpl(
					new Cachetable(10 * Cachetable.minute, 100_000_000L), root.toFile(), null);
			test.run(new DataServerImpl(controller, null), controller);
		} finally {
			restore(PropertyLoader.primarySimDataDirInternalProperty, previousRoot);
			restore(PropertyLoader.vtkPythonDir, previousPython);
		}
	}

	private static void restore(String name, String value) {
		if (value == null) {
			System.clearProperty(name);
		} else {
			System.setProperty(name, value);
		}
	}
}
