package org.vcell.restq.testresources;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;

/**
 * A fresh, empty {@code vcell.optimization.parest-data-dir} for each start of the test application, deleted when it
 * stops.
 *
 * <p>Why: every fresh test database hands out the same optimization job ids, so a shared folder (the {@code %test}
 * default, {@code ${java.io.tmpdir}/vcell-parest-test}) keeps {@code CopasiParest_<id>_optRun.json} files from earlier
 * local runs, and the server then reports a newly submitted job as already COMPLETE.
 *
 * <p>Declared on {@code OptimizationE2ETest} without {@code restrictToAnnotatedClass}, so it applies to every
 * {@code @QuarkusTest} in the module (as the other test resources do) and causes no extra application restart.
 */
public class ParestDataDirTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String PROPERTY = "vcell.optimization.parest-data-dir";
    private static final Logger lg = LogManager.getLogger(ParestDataDirTestResource.class);

    private Path dir;

    @Override
    public Map<String, String> start() {
        try {
            dir = Files.createTempDirectory("vcell-parest-test-");
        } catch (IOException e) {
            throw new UncheckedIOException("creating the optimization test folder failed", e);
        }
        lg.info("optimization test folder: {}", dir);
        return Map.of(PROPERTY, dir.toString());
    }

    @Override
    public void stop() {
        if (dir == null) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    lg.warn("could not delete {}: {}", p, e.getMessage());
                }
            });
        } catch (IOException e) {
            lg.warn("could not clean up the optimization test folder {}: {}", dir, e.getMessage());
        }
        dir = null;
    }
}
