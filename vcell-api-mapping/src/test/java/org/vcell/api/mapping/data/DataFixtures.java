package org.vcell.api.mapping.data;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/**
 * The repository's result fixtures (docs/api-v2-field-values-mesh-design.md §1.4), installed under a temporary
 * root and read through {@link DataServerImpl} as the data service reads them, with RPC's Java serialization
 * applied to every answer: what the desktop receives today. Same layout as vcell-core's {@code DataServerAnswers}.
 */
final class DataFixtures {

    static final User OWNER = new User("schaff", new KeyValue("17"));

    private static final Path CORE = Paths.get("../vcell-core/src/test/resources");
    private static final Path CLIENT = Paths.get("../vcell-client/src/test/resources/org/vcell/client/viz");

    /** A dataset on disk: {@code files} holds {@code SimID_<simKey>_…}. */
    record Fixture(String name, Path files, String simKey) {
        @Override
        public String toString() {
            return name;
        }
    }

    static final Fixture FV_2D_15 = new Fixture("fv_597714292 (2D 15x15)", CORE.resolve("simdata/n5/ezequiel23"), "597714292");
    static final Fixture FV_2D_101 = new Fixture("fv_1771409053 (2D 101x101)", CORE.resolve("simdata/temp"), "1771409053");
    static final Fixture FV_2D_868 = new Fixture("fv_868220316", CORE.resolve("simdata/n5/ezequiel23"), "868220316");
    static final Fixture FV_3D_MEMBRANE = new Fixture("fv_956955326 (3D 21^3, membrane)", CORE.resolve("simdata/MembraneFrap3D"), "956955326");
    static final Fixture FV_3D_PARTICLES = new Fixture("fv_1000 (3D 9x9x5, particles)", CLIENT.resolve("fv"), "1000");
    static final Fixture CHOMBO = new Fixture("chombo_104116603 (3D 8^3)", CORE.resolve("org/vcell/vis/chombo"), "104116603");
    static final Fixture MOVING_BOUNDARY = new Fixture("mb_1737498523 (2D 12x12)", CLIENT.resolve("mb"), "1737498523");

    static Stream<Fixture> finiteVolume() {
        return Stream.of(FV_2D_15, FV_2D_101, FV_2D_868, FV_3D_MEMBRANE, FV_3D_PARTICLES);
    }

    private DataFixtures() {
    }

    /** Copies the fixture under {@code root/primary/<owner>/} and returns a server over it, as the data service builds one. */
    static Server install(Fixture fixture, Path root) throws IOException {
        Path userDir = Files.createDirectories(root.resolve("primary").resolve(OWNER.getName()));
        Files.createDirectories(root.resolve("secondary").resolve(OWNER.getName()));
        if (!Files.isDirectory(fixture.files())) {
            throw new IOException("fixture directory missing: " + fixture.files().toAbsolutePath());
        }
        String prefix = "SimID_" + fixture.simKey() + "_";
        try (Stream<Path> files = Files.list(fixture.files())) {
            for (Path p : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(p) && p.getFileName().toString().startsWith(prefix)) {
                    Files.copy(p, userDir.resolve(p.getFileName().toString()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        DataSetControllerImpl dsc = new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                root.resolve("primary").toFile(), root.resolve("secondary").toFile());
        VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(
                new VCSimulationIdentifier(new KeyValue(fixture.simKey()), OWNER), 0);
        return new Server(new DataServerImpl(dsc, null), dsc, id);
    }

    record Server(DataServerImpl rpc, DataSetControllerImpl controller, VCSimulationDataIdentifier id) {
    }

    /** What the desktop holds after RPC: the answer serialized and read back. */
    @SuppressWarnings("unchecked")
    static <T extends Serializable> T overRpc(T answer) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(answer);
        }
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))) {
            return (T) ois.readObject();
        }
    }
}
