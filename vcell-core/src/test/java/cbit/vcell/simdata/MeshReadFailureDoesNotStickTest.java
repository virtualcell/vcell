package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.stream.Stream;

import cbit.vcell.solvers.CartesianMesh;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.VCDataIdentifier;

/**
 * A results file a running solver has not finished writing over NFS can be unreadable for a while (no HDF5 signature
 * yet: seen on dev 2026-12-10 with a moving boundary run). {@code SimulationData.readMesh} recorded the mesh file's
 * modification time <em>before</em> parsing it, so after a failed parse a later read of the dataset the
 * {@code Cachetable} holds, at the same modification time, returned early with no mesh: the failure stuck. Here the
 * HDF5 mesh file of cached Chombo results is made unreadable, read (fails), then restored with the same modification
 * time: the next read must parse it again and answer the mesh.
 */
@Tag("Fast")
public class MeshReadFailureDoesNotStickTest {

	@Test
	public void aFailedMeshReadIsReadAgainAtTheSameModificationTime(@TempDir Path root) throws Exception {
		FieldAnswers.Fixture chombo = FieldAnswers.fixtures().stream().filter(f -> f.name().equals("chombo_104116603"))
				.findFirst().orElseThrow();
		FieldAnswers.install(chombo, root);
		DataSetControllerImpl controller = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
				root.resolve("primary").toFile(), root.resolve("secondary").toFile());
		DataServerImpl rpc = new DataServerImpl(controller, null);
		VCDataIdentifier id = FieldAnswers.identifier(chombo, 0);

		CartesianMesh before = rpc.getMesh(DataServerAnswers.OWNER, id);
		assertTrue(before.isChomboMesh(), "the fixture's Chombo mesh, read and cached");

		Path meshFile;
		try (Stream<Path> files = Files.walk(root)) {
			meshFile = files.filter(p -> p.getFileName().toString().endsWith(".mesh.hdf5")).findFirst().orElseThrow();
		}
		byte[] content = Files.readAllBytes(meshFile);
		FileTime later = FileTime.fromMillis(Files.getLastModifiedTime(meshFile).toMillis() + 60_000L);

		// the solver's file as the reader may see it mid-run: its size, not yet its HDF5 signature
		Files.write(meshFile, new byte[content.length]);
		Files.setLastModifiedTime(meshFile, later);
		DataAccessException failed = assertThrows(DataAccessException.class, () -> rpc.getMesh(DataServerAnswers.OWNER, id));
		assertTrue(String.valueOf(failed.getMessage()).contains("HDF5"), failed.getMessage());

		// the writer's pages arrive; the modification time the failed read saw is unchanged
		Files.write(meshFile, content);
		Files.setLastModifiedTime(meshFile, later);
		CartesianMesh after = rpc.getMesh(DataServerAnswers.OWNER, id);
		assertNotNull(after, "the mesh is read again, not the failed read's missing mesh");
		assertTrue(after.isChomboMesh());
	}
}
