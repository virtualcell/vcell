package cbit.vcell.simdata;

import cbit.vcell.solvers.CartesianMesh;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The harness's pieces that the dev counts depend on, checked against the parsed mesh. */
@Tag("Fast")
public class FieldPayloadHarnessTest {

	static final Path CORE = Paths.get("../vcell-core/src/test/resources");

	@Test
	public void meshHeaderCountsEqualTheParsedMesh() throws Exception {
		String[][] meshes = {
				{ "simdata/n5/ezequiel23", "597714292" },
				{ "simdata/temp", "1771409053" },
				{ "simdata/MembraneFrap3D", "956955326" },
				{ "cbit/vcell/simdata/fields/fv3d_1003", "1003" },
				{ "cbit/vcell/simdata/fields/fielddata_1004", "1004" } };
		for (String[] m : meshes) {
			Path dir = CORE.resolve(m[0]);
			Path meshFile = dir.resolve("SimID_" + m[1] + "_0_.mesh");
			Path metrics = dir.resolve("SimID_" + m[1] + "_0_.meshmetrics");
			CartesianMesh mesh = CartesianMesh.readFromFiles(meshFile.toFile(), Files.exists(metrics) ? metrics.toFile() : null, null);
			FieldPayloadHarness.MeshHeader h = FieldPayloadHarness.readMeshHeader(meshFile);
			assertArrayEquals(new int[] { mesh.getSizeX(), mesh.getSizeY(), mesh.getSizeZ(), mesh.getNumVolumeRegions(),
							mesh.getNumMembraneRegions(), mesh.getNumVolumeElements(), mesh.getNumMembraneElements(), 0 },
					new int[] { h.sizeX(), h.sizeY(), h.sizeZ(), h.volumeRegions(), h.membraneRegions(), h.volumeElements(),
							h.membraneElements(), h.contourElements() }, m[1]);
			assertEquals(mesh.getGeometryDimension(), h.dimension(), m[1]);
		}
	}

	@Test
	public void meshHeaderCountsContourElements(@TempDir Path dir) throws Exception {
		Path mesh = dir.resolve("SimID_1_0_.mesh");
		Files.writeString(mesh, String.join("\n",
				"Version 1.2", "CartesianMesh {", "\t//  X Y Z", "\tSize 4 3 1", "\tExtent 1 1 1", "\tOrigin 0 0 0", "",
				"\tVolumeRegionsMapSubvolume {", "\t1", "\t//VolRegID SubvolID Volume", "\t0 0 1.0", "\t}", "",
				"\tMembraneRegionsMapVolumeRegion {", "\t0", "\t}", "",
				"\tVolumeElementsMapVolumeRegion {", "\t12 Compressed", "\t789C", "\t}", "",
				"\tMembraneElements {", "\t0", "\t}", "",
				"\tContourElements {", "\t3", "\t0 0 0 1 1 0 0", "\t}", "}"));
		FieldPayloadHarness.MeshHeader h = FieldPayloadHarness.readMeshHeader(mesh);
		assertEquals(new FieldPayloadHarness.MeshHeader(4, 3, 1, 1, 0, 12, 0, 3), h);
		assertEquals(2, h.dimension());
	}

	@Test
	public void encodings() throws Exception {
		double[] v = { 1.5, Double.NaN, Double.NEGATIVE_INFINITY };
		assertEquals("[1.5,\"NaN\",\"-Infinity\"]", FieldPayloadHarness.json(v));
		byte[] raw = FieldPayloadHarness.float64(v);
		assertEquals(24, raw.length);
		assertEquals(0x3F, raw[7] & 0xFF, "little-endian: 1.5's sign and exponent byte is last");
		byte[] shuffled = FieldPayloadHarness.shuffle(raw);
		assertEquals(raw[7], shuffled[7 * 3], "byte 7 of value 0 leads the eighth plane");
	}
}
