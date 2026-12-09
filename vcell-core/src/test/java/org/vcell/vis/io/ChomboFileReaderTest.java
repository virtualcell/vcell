package org.vcell.vis.io;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.vis.chombo.ChomboMesh;

/**
 * Reads the mesh of real Chombo runs from 2014, written before the solver added the
 * {@code featurephasevols} dataset to the mesh file.
 */
@Tag("Fast")
public class ChomboFileReaderTest {

	private static File meshFile(String name) throws Exception {
		try (InputStream in = ChomboFileReaderTest.class.getResourceAsStream("/cbit/vcell/solvers/chombo/" + name)) {
			Assertions.assertNotNull(in, "test resource " + name + " missing");
			Path temp = Files.createTempFile(name, ".mesh.hdf5");
			Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
			temp.toFile().deleteOnExit();
			return temp.toFile();
		}
	}

	/**
	 * SimID_90939287 (2D, two compartments and a membrane, Sep 2014). The missing feature phases were
	 * iterated without a null check, so reading the run for VTK failed with a NullPointerException
	 * ("Cannot read the array length"). The rest of the code base already reads this older format —
	 * ChomboMesh.getPhase answers null and SimulationData.getChomboFiles searches for the volume files.
	 */
	@Test
	public void readsMeshWithoutFeaturePhaseVols() throws Exception {
		File meshFile = meshFile("chombo2d-no-featurephasevols-2014.mesh.hdf5");
		ChomboMesh mesh = ChomboFileReader.readChomboMesh(meshFile);

		Assertions.assertEquals(2, mesh.getDimension());
		Assertions.assertNull(mesh.getPhase("inside"), "no feature phases in this format");
		// the 84 membrane vertices and segments of the inside/outside boundary
		Assertions.assertEquals(84, mesh.getBoundaries().getPoints().size());
		Assertions.assertEquals(84, mesh.getBoundaries().getSegments().size());
	}

	/**
	 * SimID_85998195 (2D, one compartment, Feb 2014): no featurephasevols, and the membrane tables
	 * (vertices, segments) are empty — read as tables with no rows.
	 */
	@Test
	public void readsMeshWithoutMembrane() throws Exception {
		File meshFile = meshFile("chombo2d-no-membrane-2014.mesh.hdf5");
		ChomboMesh mesh = ChomboFileReader.readChomboMesh(meshFile);

		Assertions.assertEquals(2, mesh.getDimension());
		Assertions.assertEquals(0, mesh.getBoundaries().getPoints().size());
		Assertions.assertEquals(0, mesh.getBoundaries().getSegments().size());
	}
}
