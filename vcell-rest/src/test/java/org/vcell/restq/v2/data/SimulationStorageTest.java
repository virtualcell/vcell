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

    /** A non-spatial dataset as the solver writes it: .log and .functions once at the start, the data file growing. */
    private File nonSpatial(String logContent, String dataFile) throws IOException {
        Files.writeString(new File(userDir, "SimID_555_0_.log").toPath(), logContent);
        Files.writeString(new File(userDir, "SimID_555_0_.functions").toPath(), "##---------------------------------------------\n");
        File data = new File(userDir, dataFile);
        Files.writeString(data.toPath(), "t:A:\n0.0 1.0\n");
        return data;
    }

    /**
     * During a live ODE/IDA run (also Langevin batch, an IDA log) .log and .functions are written once at the start and
     * only the data file the .log names grows: the fingerprint must follow it, or the cached DatasetInfo and its times
     * stay stale until the run ends.
     */
    @Test
    public void aGrowingNonSpatialDataFileChangesTheFingerprint() throws Exception {
        SimulationStorage storage = new SimulationStorage(root.toFile(), null, 500_000);
        File ida = nonSpatial("IDAData logfile\nIDAData text format version 1\nSimID_555_0_.ida\nKeepMost 1000\n", "SimID_555_0_.ida");
        File log = new File(userDir, "SimID_555_0_.log");
        long logLength = log.length(), logModified = log.lastModified();
        String before = storage.fingerprint(dataset(new KeyValue("555"), 0));
        assertNotNull(before);

        Files.writeString(ida.toPath(), "0.5 1.5\n", StandardOpenOption.APPEND);
        assertEquals(logLength, log.length());
        assertEquals(logModified, log.lastModified(), "the .log is unchanged");
        assertNotEquals(before, storage.fingerprint(dataset(new KeyValue("555"), 0)), "the saved times grew");
    }

    @Test
    public void aGrowingNFSimDataFileChangesTheFingerprint() throws Exception {
        SimulationStorage storage = new SimulationStorage(root.toFile(), null, 500_000);
        File gdat = nonSpatial("NFSimData logfile /some/run/dir/SimID_555_0_.gdat\n", "SimID_555_0_.gdat");
        String before = storage.fingerprint(dataset(new KeyValue("555"), 0));
        Files.writeString(gdat.toPath(), "0.5 1.5\n", StandardOpenOption.APPEND);
        assertNotEquals(before, storage.fingerprint(dataset(new KeyValue("555"), 0)));
    }

    @Test
    public void theNonSpatialDataFileIsTheOneTheLogNames() throws Exception {
        assertEquals("SimID_1_0_.ida", logNames("IDAData logfile\nIDAData text format version 1\nSimID_1_0_.ida\n"));
        assertEquals("SimID_1_0_.ode", logNames("ODEData logfile\nODEData binary format version 1\nSimID_1_0_.ode\r\n"));
        assertEquals("SimID_1_0_.nc", logNames("NetCDFData logfile\nNetCDF\nSimID_1_0_.nc\n"));
        assertEquals("SimID_1_0_.gdat", logNames("NFSimData logfile /run/dir/SimID_1_0_.gdat\n"));
        assertNull(logNames("   0 SimID_1_0_0000.sim SimID_1_0_00.zip 0\n"), "spatial: the .log lists the times itself");
        assertNull(logNames("IDAData logfile\n"), "truncated: no data file yet");
    }

    /** Only an NFSim {@code .log} marks NFSim results (non-spatial since 2026-12-03); a missing log is not one. */
    @Test
    public void onlyAnNFSimLogIsAnNFSimLog() throws Exception {
        File log = new File(root.toFile(), "probe.log");
        Files.writeString(log.toPath(), "NFSimData logfile /run/dir/SimID_1_0_.gdat\n");
        assertTrue(SimulationStorage.isNFSimLog(log));
        Files.writeString(log.toPath(), "IDAData logfile\nIDAData text format version 1\nSimID_1_0_.ida\n");
        assertFalse(SimulationStorage.isNFSimLog(log));
        Files.writeString(log.toPath(), "   0 SimID_1_0_0000.sim SimID_1_0_00.zip 0\n");
        assertFalse(SimulationStorage.isNFSimLog(log));
        assertFalse(SimulationStorage.isNFSimLog(new File(root.toFile(), "missing.log")));
    }

    private String logNames(String content) throws Exception {
        File log = new File(root.toFile(), "probe.log");
        Files.writeString(log.toPath(), content);
        return SimulationStorage.nonSpatialDataFile(log);
    }

    /**
     * A user whose results are only on secondary storage (no primary directory): found there, as the RPC path finds them,
     * and nothing is created on primary storage.
     */
    @Test
    public void aUserOnlyOnSecondaryStorageIsReadWithoutCreatingDirectories() throws Exception {
        File primary = new File(root.toFile(), "primary");
        assertTrue(primary.mkdir());
        SimulationStorage storage = new SimulationStorage(primary, root.toFile(), 500_000);
        assertFalse(storage.onPrimary(dataset(SIM, 0)));
        assertNotNull(storage.fingerprint(dataset(SIM, 0)));
        DatasetStorage.StoredMetadata m = storage.read(dataset(SIM, 0));
        assertArrayEquals(new double[]{0, 0.5, 1, 1.5, 2}, m.times);
        assertFalse(new File(primary, "Administrator").exists(), "no primary user directory was created");
    }

    @Test
    public void onPrimaryLooksOnlyAtPrimary() throws Exception {
        SimulationStorage storage = new SimulationStorage(root.toFile(), new File(root.toFile(), "secondary"), 500_000);
        assertTrue(storage.onPrimary(dataset(SIM, 0)));
        assertFalse(storage.onPrimary(dataset(SIM, 1)));
        assertFalse(storage.onPrimary(dataset(new KeyValue("123"), 0)));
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
