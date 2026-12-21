package org.vcell.api.messaging;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.GeometrySpecs;
import cbit.vcell.export.server.HumanReadableExportData;
import cbit.vcell.export.server.N5Specs;
import cbit.vcell.export.server.TimeSpecs;
import cbit.vcell.export.server.VariableSpecs;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.exports.ExportFile;
import org.vcell.api.dto.exports.ExportJob;
import org.vcell.api.dto.exports.VolumeExportRequest;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.lang.reflect.Proxy;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link ExportsV2Facade} against a fake client (docs/api-v2-exports-postprocessing-design.md §6). */
@Tag("Fast")
public class ExportsV2FacadeTest {

    static final User OWNER = new User("owner", new KeyValue("17"));
    static final VCSimulationDataIdentifier SIM = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1001"), OWNER), 0);
    static final HumanReadableExportData LABELS =
            new HumanReadableExportData("sim one", "app one", "model one", new ArrayList<>(), "", "spatial", false, null);

    /** What the fake client is asked and answers. */
    static final class Fake {
        final List<String> calls = new ArrayList<>();
        final List<Object> bodies = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        final List<ApiException> createFailures = new ArrayList<>();
        ExportJob next;
        ApiException getFailure;
        String createdId = "42";

        SimulationDataClient client() {
            return (SimulationDataClient) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {SimulationDataClient.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "createExport" -> {
                                calls.add("create " + args[0]);
                                bodies.add(args[1]);
                                keys.add((String) args[2]);
                                if (!createFailures.isEmpty()) {
                                    throw createFailures.remove(0);
                                }
                                return job(createdId, ExportJobState.ASSEMBLING, null, null);
                            }
                            case "getExport" -> {
                                calls.add("get " + args[0]);
                                if (getFailure != null) {
                                    throw getFailure;
                                }
                                return next;
                            }
                            case "isExportDownload" -> {
                                return true;
                            }
                            case "exportLocation" -> {
                                String location = (String) args[0];
                                return location != null && location.startsWith("/") ? "https://h" + location : location;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        }
                    });
        }
    }

    static ExportJob job(String id, ExportJobState state, String location, String problem) {
        OffsetDateTime now = OffsetDateTime.now();
        return new ExportJob(id, "1001", 0, SIM.getID(), "ucd", state, null, problem, now, now, null,
                location == null ? null : new ExportFile("SimID_1001_0_.zip", 10, "application/zip", location), null, null);
    }

    static ExportSpecs ucd(VCSimulationDataIdentifier id, String... variables) {
        return new ExportSpecs(id, ExportFormat.UCD, new VariableSpecs(variables, ExportEnums.VariableMode.VARIABLE_MULTI),
                new TimeSpecs(0, 1, new double[] {0.0, 1.0}, ExportEnums.TimeMode.TIME_RANGE),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), null, "sim one", "app one", LABELS);
    }

    private final AtomicLong clock = new AtomicLong();
    private final List<String[]> functionRequests = new ArrayList<>();

    private ExportsV2Facade facade(Fake fake, boolean on) {
        return new ExportsV2Facade(fake.client(), (id, oc, names, every) -> {
            functionRequests.add(names);
            return oc == null || oc.getOutputFunctions().length == 0 ? null
                    : List.of(new FunctionDefinition("f", "Ca*2", null, null));
        }, clock::get);
    }

    // ---- which exports go over v2

    @Test
    public void onlyAnExactSimulationDatasetOtherThanN5() {
        Fake fake = new Fake();
        ExportsV2Facade on = facade(fake, true);
        assertTrue(on.handles(ucd(SIM, "Ca")));
        ExportSpecs n5 = new ExportSpecs(SIM, ExportFormat.N5, new VariableSpecs(new String[] {"Ca"}, ExportEnums.VariableMode.VARIABLE_MULTI),
                new TimeSpecs(0, 1, new double[] {0.0, 1.0}, ExportEnums.TimeMode.TIME_RANGE), null,
                new N5Specs(ExportEnums.ExportableDataType.PDE_VARIABLE_DATA, ExportFormat.N5, N5Specs.CompressionLevel.RAW, "d"), "s", "a");
        assertFalse(on.handles(n5), "N5 stays on v1 until the export pod runs v2 N5");
        VCSimulationDataIdentifier merged = new VCSimulationDataIdentifier(SIM.getVcSimID(), 0) {
        };
        assertFalse(on.handles(ucd(merged, "Ca")), "only the exact class (merged datasets stay on RPC, DM-16)");
        assertTrue(fake.calls.isEmpty());
    }

    /** Every format v2 exports as RPC does, images and animations included (the export pod computes their masks); not N5. */
    @Test
    public void onlyFormatsV2ExportsAsRpcDoesGoToV2() {
        ExportsV2Facade on = facade(new Fake(), true);
        java.util.Set<ExportFormat> routed = java.util.EnumSet.noneOf(ExportFormat.class);
        for (ExportFormat format : ExportFormat.values()) {
            ExportSpecs specs = new ExportSpecs(SIM, format, new VariableSpecs(new String[] {"Ca"}, ExportEnums.VariableMode.VARIABLE_MULTI),
                    new TimeSpecs(0, 1, new double[] {0.0, 1.0}, ExportEnums.TimeMode.TIME_RANGE),
                    new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL), null, "s", "a");
            if (on.handles(specs)) {
                routed.add(format);
            }
        }
        assertEquals(java.util.EnumSet.of(ExportFormat.CSV, ExportFormat.HDF5, ExportFormat.GIF, ExportFormat.FORMAT_JPEG,
                ExportFormat.ANIMATED_GIF, ExportFormat.QUICKTIME, ExportFormat.NRRD, ExportFormat.UCD,
                ExportFormat.VTK_IMAGE, ExportFormat.VTK_UNSTRUCT, ExportFormat.PLY), routed);
    }

    // ---- X1

    /**
     * The functions are checked against the dataset the server checks them against: a table export's first simulation
     * and job, which need not be the one viewed; any other request's own (the viewed) dataset.
     */
    @Test
    public void theFunctionsAreCheckedAgainstTheRequestsFirstDataset() {
        org.vcell.api.dto.exports.TableExportRequest table = new org.vcell.api.dto.exports.TableExportRequest(
                List.of(new org.vcell.api.dto.exports.TableSimulation("2002", List.of(3, 4), "other", null, null),
                        new org.vcell.api.dto.exports.TableSimulation("1001", List.of(0), "viewed", null, null)),
                List.of("Ca"), 0, 1, null, org.vcell.api.dto.exports.TableDataType.VARIABLES, null, false,
                org.vcell.api.dto.exports.CsvLayout.VAR_TIME_VAL, null, null);
        VCSimulationDataIdentifier checked = ExportsV2Facade.checkedDataset(table, SIM);
        assertEquals("2002", checked.getSimulationKey().toString());
        assertEquals(3, checked.getJobIndex());
        assertSame(SIM, ExportsV2Facade.checkedDataset(new Object(), SIM), "control: another request, the viewed dataset");
    }

    /**
     * Every function is sent only while the request stays within the server's body limit: otherwise the export carries
     * only the functions it uses, as before. Control: a small list is sent whole.
     */
    @Test
    public void functionsTheExportDoesNotUseNeverPushItOverTheBodyLimit() throws Exception {
        Fake fake = new Fake();
        List<Boolean> asked = new ArrayList<>();
        String huge = "Ca" + " + Ca".repeat(60_000);   // about 300 KB
        ExportsV2Facade facade = new ExportsV2Facade(fake.client(), (id, oc, names, every) -> {
            asked.add(every);
            return every ? List.of(new FunctionDefinition("f", "Ca*2", null, null), new FunctionDefinition("big", huge, null, null))
                    : List.of(new FunctionDefinition("f", "Ca*2", null, null));
        }, clock::get);
        facade.makeRemoteFile(new OutputContext(new AnnotatedFunction[0]), ucd(SIM, "Ca", "f"));
        assertEquals(List.of(true, false), asked);
        assertEquals(List.of("f"), ((VolumeExportRequest) fake.bodies.get(0)).functions().stream()
                .map(FunctionDefinition::name).toList());

        asked.clear();
        ExportsV2Facade small = new ExportsV2Facade(fake.client(), (id, oc, names, every) -> {
            asked.add(every);
            return List.of(new FunctionDefinition("f", "Ca*2", null, null), new FunctionDefinition("g", "Ca*3", null, null));
        }, clock::get);
        small.makeRemoteFile(new OutputContext(new AnnotatedFunction[0]), ucd(SIM, "Ca", "f"));
        assertEquals(List.of(true), asked, "control");
        assertEquals(2, ((VolumeExportRequest) fake.bodies.get(1)).functions().size());
    }

    @Test
    public void anExportSendsItsRequestWithTheFunctionsItUsesAndAFreshKey() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        OutputContext context = new OutputContext(new AnnotatedFunction[] {
                new AnnotatedFunction("f", new cbit.vcell.parser.Expression("Ca*2"), null, "",
                        cbit.vcell.math.VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
        ExportEvent first = facade.makeRemoteFile(context, ucd(SIM, "Ca", "f"));
        ExportEvent second = facade.makeRemoteFile(context, ucd(SIM, "Ca"));

        assertEquals(List.of("create ucd", "create ucd"), fake.calls);
        VolumeExportRequest body = (VolumeExportRequest) fake.bodies.get(0);
        assertEquals("1001", body.simulationId());
        assertEquals(List.of("Ca", "f"), body.variables());
        assertEquals(1, body.functions().size(), "the functions the facade's data side named");
        assertEquals("f", body.functions().get(0).name());
        assertEquals(List.of("Ca", "f"), List.of(functionRequests.get(0)));
        UUID.fromString(fake.keys.get(0));
        assertFalse(fake.keys.get(0).equals(fake.keys.get(1)), "a fresh Idempotency-Key per export");

        assertEquals(42L, first.getJobID());
        assertEquals(ExportProgressType.EXPORT_START, first.getEventType());
        assertNull(first.getFormat(), "as the export pod names UCD: none");
        assertSame(LABELS, first.getHumanReadableData());
        assertNotNull(second);
        assertEquals(List.of(42L), facade.followed());
    }

    @Test
    public void noAnswerIsSentOnceMoreWithTheSameKeyARefusalIsNot() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        fake.createFailures.add(new ApiException(0, "timed out"));
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        assertEquals(2, fake.keys.size());
        assertEquals(fake.keys.get(0), fake.keys.get(1), "the same key: the server answers the job it made, if any");

        Fake refused = new Fake();
        refused.createFailures.add(new ApiException(400, "bad", null,
                "{\"type\":\"/api/problems/validation\",\"title\":\"Invalid request\",\"status\":400,\"detail\":\"no such variable 'Zz'\"}"));
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> facade(refused, true).makeRemoteFile(null, ucd(SIM, "Zz")));
        assertEquals(1, refused.keys.size(), "a refusal is not sent again");
        assertTrue(e.getMessage().contains("no such variable"), e.getMessage());
    }

    @Test
    public void signedOutAsksToSignIn() {
        Fake fake = new Fake();
        fake.createFailures.add(new ApiException(401, "unauthorized"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade(fake, true).makeRemoteFile(null, ucd(SIM, "Ca")));
        assertEquals(cbit.vcell.client.server.SignInRequired.EXPORT, e.getMessage());
        assertTrue(e.getCause() instanceof cbit.vcell.client.server.SignInRequiredException, "the Sign in button");
    }

    @Test
    public void whatV2DoesNotCarryIsAnErrorNotAnRpc() {
        Fake fake = new Fake();
        // a table of ODE data: not a v2 export (the RPC's deprecated path)
        ExportSpecs ode = new ExportSpecs(SIM, ExportFormat.CSV, new VariableSpecs(new String[] {"Ca"}, ExportEnums.VariableMode.VARIABLE_MULTI),
                new TimeSpecs(0, 1, new double[] {0.0, 1.0}, ExportEnums.TimeMode.TIME_RANGE),
                new GeometrySpecs(null, 2, 0, ExportEnums.GeometryMode.GEOMETRY_FULL),
                new cbit.vcell.export.server.ASCIISpecs(new cbit.vcell.export.server.SimNameSimDataID[] {
                        new cbit.vcell.export.server.SimNameSimDataID("sim one", SIM.getVcSimID(), null)},
                        ExportEnums.ExportableDataType.ODE_VARIABLE_DATA, ExportFormat.CSV, null,
                        cbit.vcell.export.server.ASCIISpecs.CsvRoiLayout.var_time_val, true, true), "s", "a");
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade(fake, true).makeRemoteFile(null, ode));
        assertTrue(e.getMessage().startsWith("This export is not available"), e.getMessage());
        assertTrue(fake.calls.isEmpty(), "no request");
    }

    // ---- following an export

    @Test
    public void anExportWantsTheFastPollFromItsStartUntilItsFinalEventOrTheCeiling() throws Exception {
        Fake fake = new Fake();
        fake.next = job("42", ExportJobState.ASSEMBLING, null, null);   // X2 after a silence: still running
        ExportsV2Facade facade = facade(fake, true);
        List<String> told = new ArrayList<>();
        facade.setOnStarted(() -> told.add("started"));
        assertFalse(facade.wantsFastPoll(), "nothing outstanding");
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        assertEquals(List.of("started"), told, "the poll is told when an export starts");
        assertTrue(facade.wantsFastPoll());
        ExportEvent done = new ExportEvent(this, 42L, OWNER, SIM.getID(), SIM.getDataKey(), ExportProgressType.EXPORT_FAILURE, "UCD", "no", null);
        facade.polled(List.of(done), false, OWNER);
        assertFalse(facade.wantsFastPoll(), "a final event ends it");

        fake.createdId = "43";
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        assertTrue(facade.wantsFastPoll());
        clock.addAndGet(ExportsV2Facade.FAST_POLL_CEILING.toNanos() - 1);
        facade.polled(List.of(), false, OWNER);   // reads X2 (silent): still running
        assertTrue(facade.wantsFastPoll(), "just inside the ceiling");
        clock.addAndGet(1);
        assertFalse(facade.wantsFastPoll(), "30 minutes from its start, with no final event: no longer fast");
        assertEquals(List.of(43L), facade.followed(), "though still followed (X2 at each silence), as before");
        assertEquals(30, ExportsV2Facade.FAST_POLL_CEILING.toMinutes());
    }

    @Test
    public void anExportThatIsNotAcceptedDoesNotTellThePoll() {
        Fake fake = new Fake();
        fake.createFailures.add(new ApiException(400, "bad"));
        ExportsV2Facade facade = facade(fake, true);
        List<String> told = new ArrayList<>();
        facade.setOnStarted(() -> told.add("started"));
        assertThrows(DataAccessException.class, () -> facade.makeRemoteFile(null, ucd(SIM, "Ca")));
        assertTrue(told.isEmpty());
        assertFalse(facade.wantsFastPoll());
    }

    @Test
    public void theFeedsEventsGetTheirLabelsAndAFinalOneEndsTheFollowing() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        ExportEvent progress = new ExportEvent(this, 42L, OWNER, SIM.getID(), SIM.getDataKey(), ExportProgressType.EXPORT_PROGRESS, "UCD", null, 0.5);
        ExportEvent other = new ExportEvent(this, 7L, OWNER, SIM.getID(), SIM.getDataKey(), ExportProgressType.EXPORT_COMPLETE, "CSV", "x", 1.0);
        assertTrue(facade.polled(List.of(progress, other), false, OWNER).isEmpty());
        assertSame(LABELS, progress.getHumanReadableData());
        assertNull(other.getHumanReadableData(), "not this session's v2 export");
        assertEquals(List.of(42L), facade.followed());

        ExportEvent done = new ExportEvent(this, 42L, OWNER, SIM.getID(), SIM.getDataKey(), ExportProgressType.EXPORT_COMPLETE, "UCD", "https://h/f", 1.0);
        facade.polled(List.of(done), false, OWNER);
        assertSame(LABELS, done.getHumanReadableData(), "the local history reads them");
        assertTrue(facade.followed().isEmpty());
        clock.addAndGet(TimeUnit.MINUTES.toNanos(5));
        assertTrue(facade.polled(List.of(), false, OWNER).isEmpty());
        assertEquals(List.of("create ucd"), fake.calls, "nothing read for a finished export");
    }

    @Test
    public void aYoungExportIsReadAtEveryPollSoItsCompletionIsNotHeldBackByTheFeedsSettleWindow() throws Exception {
        // the soak of 2026-12-18 (exports design §7.4): the feed holds an event back 5 s, so the completion of a 1 s
        // export reached the desktop 6-8 s later; X2 (the row) has it as soon as the export pod records it
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        clock.addAndGet(TimeUnit.SECONDS.toNanos(3));
        fake.next = job("42", ExportJobState.PROGRESS, null, null);
        ExportEvent progress = new ExportEvent(this, 42L, OWNER, SIM.getID(), SIM.getDataKey(), ExportProgressType.EXPORT_PROGRESS, "UCD", null, 0.5);
        assertTrue(facade.polled(List.of(progress), false, OWNER).isEmpty());
        assertEquals("get 42", fake.calls.get(1), "read at the first poll, an event from the feed or not");
        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(500));
        assertTrue(facade.polled(List.of(), false, OWNER).isEmpty());
        assertEquals(2, fake.calls.size(), "not again at an immediate re-poll (hasMore)");

        clock.addAndGet(TimeUnit.SECONDS.toNanos(3));
        // X2 gives the file's location as a path on the API, as ExportJobsService.fileLocation writes it
        fake.next = job("42", ExportJobState.COMPLETED, "/api/v2/data/exports/42/file/SimID_1001_0_.zip", null);
        List<MessageEvent> found = facade.polled(List.of(), false, OWNER);
        assertEquals(1, found.size(), "seen at the next poll, not after the settle window and a 30 s silence");
        ExportEvent event = (ExportEvent) found.get(0);
        assertEquals(ExportProgressType.EXPORT_COMPLETE, event.getEventType());
        assertEquals(42L, event.getJobID());
        assertNull(event.getFormat(), "as the export pod's final event names UCD");
        assertEquals("https://h/api/v2/data/exports/42/file/SimID_1001_0_.zip", event.getLocation(), "made absolute on the API's origin");
        assertSame(LABELS, event.getHumanReadableData());
        assertTrue(facade.followed().isEmpty());
        clock.addAndGet(TimeUnit.SECONDS.toNanos(3));
        facade.polled(List.of(), false, OWNER);
        assertEquals(3, fake.calls.size(), "a finished export is not read again");
    }

    @Test
    public void atTheFastPollsPaceAYoungExportGetsOneStatusReadATickNoMore() throws Exception {
        // #2621's 1 s event poll: X2 rides on its tick (one read a tick), never adds a request between ticks, and a
        // tick that comes a little early still reads
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        assertTrue(facade.wantsFastPoll());
        fake.next = job("42", ExportJobState.PROGRESS, null, null);
        java.util.function.LongSupplier reads = () -> fake.calls.stream().filter(c -> c.startsWith("get ")).count();
        long[] ticksMillis = {1_000, 1_950, 2_950, 3_900, 4_000, 4_950};
        long[] expected = {1, 2, 3, 4, 4, 5};   // 4_000 is an immediate re-poll (hasMore) 100 ms after a read
        for (int i = 0; i < ticksMillis.length; i++) {
            clock.set(TimeUnit.MILLISECONDS.toNanos(ticksMillis[i]));
            facade.polled(List.of(), false, OWNER);
            assertEquals(expected[i], reads.getAsLong(), "tick at " + ticksMillis[i] + " ms");
        }
        fake.next = job("42", ExportJobState.COMPLETED, "/api/v2/data/exports/42/file/f.zip", null);
        clock.set(TimeUnit.MILLISECONDS.toNanos(5_950));
        assertEquals(1, facade.polled(List.of(), false, OWNER).size());
        assertFalse(facade.wantsFastPoll(), "a final X2 state ends the fast poll too");
    }

    @Test
    public void aLongExportIsReadAtMostEveryTenthOfItsAgeAndAtLeastEveryThirtySeconds() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        fake.next = job("42", ExportJobState.PROGRESS, null, null);
        java.util.function.LongSupplier reads = () -> fake.calls.stream().filter(c -> c.startsWith("get ")).count();

        clock.set(TimeUnit.SECONDS.toNanos(100));   // the export was started at 0
        facade.polled(List.of(), false, OWNER);
        assertEquals(1, reads.getAsLong());
        clock.set(TimeUnit.SECONDS.toNanos(109));
        facade.polled(List.of(), false, OWNER);
        assertEquals(1, reads.getAsLong(), "9 s later: under a tenth of its age (10.9 s)");
        clock.set(TimeUnit.SECONDS.toNanos(112));
        facade.polled(List.of(), false, OWNER);
        assertEquals(2, reads.getAsLong(), "12 s later: over a tenth of its age (11.2 s)");

        clock.set(TimeUnit.SECONDS.toNanos(1000));
        facade.polled(List.of(), false, OWNER);
        assertEquals(3, reads.getAsLong());
        clock.set(TimeUnit.SECONDS.toNanos(1029));
        facade.polled(List.of(), false, OWNER);
        assertEquals(3, reads.getAsLong(), "29 s later: never more often than a tenth of its age, here 100 s, capped at 30 s");
        clock.set(TimeUnit.SECONDS.toNanos(1030));
        facade.polled(List.of(), false, OWNER);
        assertEquals(4, reads.getAsLong(), "30 s later: at least every 30 s");
    }

    @Test
    public void theReadIntervalIsATenthOfTheAgeBetweenATickAndThirtySeconds() {
        assertEquals(TimeUnit.MILLISECONDS.toNanos(900), ExportsV2Facade.readInterval(0), "once a 1 s tick, at most");
        assertEquals(TimeUnit.MILLISECONDS.toNanos(900), ExportsV2Facade.readInterval(-5), "a clock that went back");
        assertEquals(TimeUnit.MILLISECONDS.toNanos(900), ExportsV2Facade.readInterval(TimeUnit.SECONDS.toNanos(3)));
        assertEquals(TimeUnit.SECONDS.toNanos(2), ExportsV2Facade.readInterval(TimeUnit.SECONDS.toNanos(20)));
        assertEquals(TimeUnit.SECONDS.toNanos(30), ExportsV2Facade.readInterval(TimeUnit.SECONDS.toNanos(300)));
        assertEquals(TimeUnit.SECONDS.toNanos(30), ExportsV2Facade.readInterval(TimeUnit.HOURS.toNanos(4)));
    }

    @Test
    public void aFailureReadFromX2CarriesItsProblemAndAResyncReadsAtOnce() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        fake.next = job("42", ExportJobState.FAILED, null, "The export did not finish.");
        List<MessageEvent> found = facade.polled(List.of(), true, OWNER);
        assertEquals(1, found.size(), "after a resync every followed export is read, silent or not");
        assertEquals(ExportProgressType.EXPORT_FAILURE, ((ExportEvent) found.get(0)).getEventType());
        assertEquals("The export did not finish.", ((ExportEvent) found.get(0)).getLocation());
    }

    @Test
    public void aJobX2DoesNotKnowIsForgottenAnotherFailureIsTriedAgain() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        fake.getFailure = new ApiException(503, "busy");
        facade.polled(List.of(), true, OWNER);
        assertEquals(List.of(42L), facade.followed(), "a 503: tried again");
        fake.getFailure = new ApiException(404, "gone");
        facade.polled(List.of(), true, OWNER);
        assertTrue(facade.followed().isEmpty(), "a 404: nothing to wait for");
    }

    @Test
    public void formatsAreNamedAsTheExportPodNamesThem() {
        assertEquals("CSV", ExportsV2Facade.label(ExportFormat.CSV));
        assertEquals("CSV", ExportsV2Facade.label(ExportFormat.HDF5));
        assertEquals("MOV", ExportsV2Facade.label(ExportFormat.QUICKTIME));
        assertEquals("GIF", ExportsV2Facade.label(ExportFormat.ANIMATED_GIF));
        assertEquals("JPEG", ExportsV2Facade.label(ExportFormat.FORMAT_JPEG));
        assertNull(ExportsV2Facade.label(ExportFormat.VTK_IMAGE));
    }

    @Test
    public void aReconnectsFacadeTakesOverTheExportsFollowed() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade before = facade(fake, true);
        before.makeRemoteFile(null, ucd(SIM, "Ca"));
        ExportsV2Facade after = facade(fake, true);
        after.adopt(before);
        assertEquals(List.of(42L), after.followed());
        assertTrue(before.followed().isEmpty(), "followed by one facade only");
        ExportEvent done = new ExportEvent(this, 42L, OWNER, SIM.getID(), SIM.getDataKey(), ExportProgressType.EXPORT_COMPLETE, null, "https://h/f", 1.0);
        after.polled(List.of(done), false, OWNER);
        assertSame(LABELS, done.getHumanReadableData(), "the labels survive the reconnect");
    }

    @Test
    public void atMostTenReadsAPoll() throws Exception {
        Fake fake = new Fake();
        ExportsV2Facade facade = facade(fake, true);
        for (int i = 0; i < 12; i++) {
            fake.createdId = Integer.toString(100 + i);
            facade.makeRemoteFile(null, ucd(SIM, "Ca"));
        }
        fake.next = job("1", ExportJobState.PROGRESS, null, null);
        facade.polled(List.of(), true, OWNER);
        assertEquals(ExportsV2Facade.READS_PER_POLL, fake.calls.stream().filter(c -> c.startsWith("get ")).count());
    }
}
