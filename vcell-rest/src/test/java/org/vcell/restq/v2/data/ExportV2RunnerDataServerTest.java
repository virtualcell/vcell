package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.stream.Stream;

import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The export pod's results reader ({@link ExportV2Runner#newDataServer}) keeps its datasets read
 * (docs/api-v2-exports-postprocessing-design.md §7.4): the dataset and its mesh are read once, not for each time of
 * each variable; blocks are read from their files as before. Without the cache every block read built the dataset again and read its mesh again; on
 * the fixture below that is ~65 ms a block against ~0.3 ms, and on the 2026-12-18 soak it made a 26-time CSV export
 * seconds slower than RPC's.
 */
@Tag("Fast")
public class ExportV2RunnerDataServerTest {

    private static final Path FV3D = Paths.get("../vcell-core/src/test/resources/cbit/vcell/simdata/fields/fv3d_1003");
    private static final User OWNER = new User("exportcacheuser", new KeyValue("17"));
    private static final OutputContext NO_FUNCTIONS = new OutputContext(new AnnotatedFunction[0]);

    private Path root;
    private boolean previousMongo;

    @BeforeEach
    public void install() throws Exception {
        previousMongo = VCMongoMessage.enabled;
        VCMongoMessage.enabled = false;
        root = Files.createTempDirectory("export-data-server");
        Path user = Files.createDirectories(root.resolve(OWNER.getName()));
        try (Stream<Path> files = Files.list(FV3D)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                Files.copy(p, user.resolve(p.getFileName()));
            }
        }
    }

    @AfterEach
    public void remove() throws Exception {
        VCMongoMessage.enabled = previousMongo;
        try (Stream<Path> files = Files.walk(root)) {
            files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(java.io.File::delete);
        }
    }

    @Test
    public void theDatasetAndItsMeshAreReadOnceTheBlocksAsBefore() throws Exception {
        ExportV2Runner runner = new ExportV2Runner();
        runner.cacheDatasets = 20;
        DataServerImpl server = runner.newDataServer(root.toFile(), root.toFile());
        VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("1003"), OWNER), 0);

        assertSame(server.getMesh(OWNER, id), server.getMesh(OWNER, id), "one mesh: the dataset is cached");

        String variable = null;
        for (DataIdentifier d : server.getDataIdentifiers(NO_FUNCTIONS, OWNER, id)) {
            if (!d.isFunction()) {
                variable = d.getName();
                break;
            }
        }
        assertNotNull(variable);
        double time = server.getDataSetTimes(OWNER, id)[1];
        SimDataBlock first = server.getSimDataBlock(NO_FUNCTIONS, OWNER, id, variable, time);
        SimDataBlock again = server.getSimDataBlock(NO_FUNCTIONS, OWNER, id, variable, time);
        assertNotSame(first, again, "blocks are not cached: the budget counts datasets, not their bytes");
        assertArrayEquals(first.getData(), again.getData());
    }
}
