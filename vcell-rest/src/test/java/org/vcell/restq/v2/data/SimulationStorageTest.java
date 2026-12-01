package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * {@link SimulationStorage} on the finite volume fixture ({@code simdata/Administrator/SimID_597714292_0_}, copied so it
 * can be changed): the metadata it reads, and the fingerprint and {@code resultsVersion} that key the {@code DatasetInfo}
 * cache (design §4.1, §4.2), which change when the results change and only then.
 */
@Tag("Fast")
public class SimulationStorageTest {

    static final User ADMINISTRATOR = new User("Administrator", new KeyValue("2"));
    static final KeyValue SIM = new KeyValue("597714292");

    @TempDir
    Path root;

    private File userDir;

    @BeforeEach
    public void copyFixture() throws IOException {
        File fixture = new File(SimulationStorageTest.class.getResource("/simdata/Administrator").getPath());
        userDir = new File(root.toFile(), "Administrator");
        assertTrue(userDir.mkdir());
        for (File f : fixture.listFiles()) {
            Files.copy(f.toPath(), new File(userDir, f.getName()).toPath());
        }
    }

    private static VCSimulationDataIdentifier dataset(KeyValue sim, int job) {
        return new VCSimulationDataIdentifier(new VCSimulationIdentifier(sim, ADMINISTRATOR), job);
    }

    @Test
    public void readsTheStoredMetadata() throws Exception {
        SimulationStorage storage = new SimulationStorage(root.toFile(), null, 500_000);
        DatasetStorage.StoredMetadata m = storage.read(dataset(SIM, 0));
        assertEquals(ResultsFormat.FINITE_VOLUME, m.format);
        assertArrayEquals(new double[]{0, 0.5, 1, 1.5, 2}, m.times);
        assertTrue(m.identifiers.length > 0);
        long functions = Arrays.stream(m.identifiers).filter(di -> di.isFunction()).count();
        assertTrue(functions > 0, "the fixture stores functions");
        assertTrue(m.functions.length >= functions, "D3 answers at least every function of D1");
        assertFalse(m.particles);
        assertFalse(m.nfsimMolecularConfigurations);
    }

    @Test
    public void theFingerprintChangesWithTheResultsAndOnlyThen() throws Exception {
        SimulationStorage storage = new SimulationStorage(root.toFile(), null, 500_000);
        String before = storage.fingerprint(dataset(SIM, 0));
        assertNotNull(before);
        assertEquals(before, storage.fingerprint(dataset(SIM, 0)), "stable while nothing changes");

        // a live run saves another time: .log grows
        Files.writeString(new File(userDir, "SimID_597714292_0_.log").toPath(),
                "   5 SimID_597714292_0_0005.sim SimID_597714292_0_00.zip 2.5\n", StandardOpenOption.APPEND);
        String afterLog = storage.fingerprint(dataset(SIM, 0));
        assertNotEquals(before, afterLog);

        // the functions are rewritten (same length, newer time)
        File functions = new File(userDir, "SimID_597714292_0_.functions");
        assertTrue(functions.setLastModified(functions.lastModified() + 60_000));
        assertNotEquals(afterLog, storage.fingerprint(dataset(SIM, 0)));
    }

    @Test
    public void noResultsFilesIsNoFingerprint() throws Exception {
        SimulationStorage storage = new SimulationStorage(root.toFile(), null, 500_000);
        assertNull(storage.fingerprint(dataset(SIM, 1)), "no job 1");
        assertNull(storage.fingerprint(dataset(new KeyValue("123"), 0)), "no such simulation");
        assertNull(storage.fingerprint(new VCSimulationDataIdentifier(
                new VCSimulationIdentifier(SIM, new User("nobody", new KeyValue("99"))), 0)), "no such user directory");
    }

    @Test
    public void theResultsVersionCoversEveryInput() {
        ResolvedDataset d = new ResolvedDataset(SIM, 0, SIM, ADMINISTRATOR, 16, true);
        String v = d.resultsVersion("f");
        assertTrue(v.matches("[0-9a-f]{16}"), v);
        assertEquals(v, new ResolvedDataset(new KeyValue("1"), 0, SIM, ADMINISTRATOR, 16, true).resultsVersion("f"),
                "the named simulation is not part of it: same results, same version");
        assertNotEquals(v, d.resultsVersion("g"), "storage fingerprint");
        assertNotEquals(v, new ResolvedDataset(SIM, 0, SIM, ADMINISTRATOR, 32, true).resultsVersion("f"), "task id (a new run)");
        assertNotEquals(v, new ResolvedDataset(SIM, 0, SIM, ADMINISTRATOR, 16, false).resultsVersion("f"), "ended");
        assertNotEquals(v, new ResolvedDataset(SIM, 1, SIM, ADMINISTRATOR, 16, true).resultsVersion("f"), "job index");
        assertNotEquals(v, new ResolvedDataset(SIM, 0, new KeyValue("1"), ADMINISTRATOR, 16, true).resultsVersion("f"), "data simulation");
    }
}
