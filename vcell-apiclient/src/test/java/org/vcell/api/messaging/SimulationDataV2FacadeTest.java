package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.api.mapping.data.ParticlesMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.Coordinate;
import org.vcell.util.DataAccessException;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.Origin;
import org.vcell.util.ResultsNotAvailableYetException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.SubdomainInfo.CompartmentSubdomainInfo;
import cbit.vcell.solvers.MembraneElement;
import cbit.vcell.solvers.SubdomainInfo.MembraneSubdomainInfo;
import cbit.vcell.solvers.SubdomainInfo;

/**
 * The desktop's results facade (field values step 9, dataset metadata step 7) against fakes of the v2 client and of
 * RPC, which count every call: each method over v2 with the right request, the {@code OutputContext}'s functions
 * appended as {@code SimulationData} does, only a client function's dependencies in #8's body, the caches and their
 * revalidation, what stays on RPC, and no RPC fallback (plan D-25) for any failure. The HTTP plumbing (Arrow, gzip,
 * headers) is tested in {@link SimulationDataClientHttpTest}; the equivalence with {@code DataServerImpl} on the
 * repository's fixtures in vcell-rest's {@code DesktopDataFacadeEquivalenceTest}.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class SimulationDataV2FacadeTest {

    static final User OWNER = new User("jdoe", new KeyValue("101"));
    static final VCSimulationDataIdentifier ID =
            new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("123"), OWNER), 2);
    static final String INFO_TAG = "\"info-1\"";
    static final String MESH_TAG = "\"mesh-1\"";
    static final List<Double> TIMES = List.of(0.0, 0.5, 1.0);

    // ------------------------------------------------------------------ fixtures

    static DatasetVariable variable(String name, VariableKind kind, String domain) {
        return new DatasetVariable(name, name, kind, domain, false, false, null, null, null);
    }

    static DatasetVariable function(String name, VariableKind kind, String domain, String expression, FunctionOrigin origin) {
        return new DatasetVariable(name, name, kind, domain, true, false, expression, origin, null);
    }

    static final List<DatasetVariable> VARIABLES = List.of(
            variable("C", VariableKind.VOLUME, "cyt"),
            variable("J", VariableKind.MEMBRANE, "pm"),
            variable("projectionZ", VariableKind.POST_PROCESSING, null),
            variable("contourV", VariableKind.CONTOUR, null),
            function("fStored", VariableKind.VOLUME, "cyt", "(2.0 * C)", FunctionOrigin.PREDEFINED),
            function("ppFn", VariableKind.VOLUME, "cyt", "C", FunctionOrigin.POST_PROCESSING));

    static DatasetInfo info(ResultsFormat format, List<Double> times, MeshKind meshKind) {
        return new DatasetInfo("123", 2, "123", "rv", true, format, times, VARIABLES, new DatasetOutputs(true, false),
                2, List.of(0.0, 0.0, 0.0), List.of(3.0, 1.0, 1.0), "um",
                meshKind == null ? List.of() : List.of(new MeshSummary("0", meshKind, 0, times.size() - 1)));
    }

    /** Field data 77 of the owner (FM §9 row 10). */
    static final ExternalDataIdentifier FD = new ExternalDataIdentifier(new KeyValue("77"), OWNER, "fd77");
    static final String FD_INFO_TAG = "\"fd-info-1\"";

    /** A copy of a simulation's results: two stored variables and the function copied with them (option (a)). */
    static final List<DatasetVariable> FD_VARIABLES = List.of(
            variable("C", VariableKind.VOLUME, "cyt"),
            variable("J", VariableKind.MEMBRANE, "pm"),
            function("fStored", VariableKind.VOLUME, "cyt", "(2.0 * C)", FunctionOrigin.PREDEFINED));

    /** The field data's info as {@code GET {fd}/info} answers it: its key as the ids, job 0, final, one mesh. */
    static DatasetInfo fieldDataInfo(List<Double> times) {
        return new DatasetInfo("77", 0, "77", "fdrv", true, ResultsFormat.FINITE_VOLUME, times, FD_VARIABLES,
                new DatasetOutputs(false, false), 2, List.of(0.0, 0.0, 0.0), List.of(3.0, 1.0, 1.0), "um",
                List.of(new MeshSummary("0", MeshKind.CARTESIAN, 0, times.size() - 1)));
    }

    /** SyntheticMeshTest's mesh: four compartment regions of three subdomains, two membranes. */
    static CartesianMesh mesh() throws Exception {
        List<CartesianMeshFactory.VolumeRegion> volumes = List.of(
                new CartesianMeshFactory.VolumeRegion(0, 5, 3.0, "ec"),
                new CartesianMeshFactory.VolumeRegion(1, 2, 2.0, "cyt"),
                new CartesianMeshFactory.VolumeRegion(2, 9, 1.0, "nuc"),
                new CartesianMeshFactory.VolumeRegion(3, 2, 2.0, "cyt"));
        List<CartesianMeshFactory.MembraneRegion> membranes = List.of(
                new CartesianMeshFactory.MembraneRegion(0, 1, 0, 1.5),
                new CartesianMeshFactory.MembraneRegion(1, 2, 1, 0.5),
                new CartesianMeshFactory.MembraneRegion(2, 3, 0, 1.0));
        MembraneElement[] elements = {
                new MembraneElement(0, 1, 0, 2, -1, -1, -1, 0.5f, 1f, 0f, 0f, 0.25f, 0.5f, 0f),
                new MembraneElement(1, 2, 3, -1, -1, -1, -1, 0.5f, -1f, 0f, 0f, 2.5f, 0.5f, 0f),
                new MembraneElement(2, 5, 4, 0, 3, -1, -1, 0.5f, 0f, 1f, 0f, 0.75f, 1.5f, 0f),
                new MembraneElement(3, 6, 7, 2, -1, -1, -1, 0.5f, 0f, -1f, 0f, 2.75f, 1.5f, 0f)};
        CompartmentSubdomainInfo ec = new CompartmentSubdomainInfo("ec", 5);
        CompartmentSubdomainInfo cyt = new CompartmentSubdomainInfo("cyt", 2);
        CompartmentSubdomainInfo nuc = new CompartmentSubdomainInfo("nuc", 9);
        SubdomainInfo subdomains = new SubdomainInfo(new CompartmentSubdomainInfo[]{ec, cyt, nuc},
                new MembraneSubdomainInfo[]{new MembraneSubdomainInfo("pm", cyt, ec),
                        new MembraneSubdomainInfo("ne", nuc, cyt)});
        return CartesianMeshFactory.create(new ISize(4, 2, 1), new Origin(0, 0, 0), new Extent(3, 1, 1), volumes,
                membranes, new int[]{0, 1, 2, 1, 0, 3, 3, 0}, elements, new int[]{0, 1, 2, 2}, subdomains);
    }

    static byte[] bytes(ArrowStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);
        return out.toByteArray();
    }

    static byte[] field(String variable, VariableKind kind, int timeIndex, double time, double[] values, BitSet missing)
            throws IOException {
        return bytes(FieldValuesMapper.toArrow(variable, kind, "cyt", timeIndex, time, "0", null, "vv", values, missing, 3));
    }

    static ApiException problem(int status, String slug) {
        String body = "{\"type\":\"/api/problems/" + slug + "\",\"title\":\"" + slug + "\",\"status\":" + status
                + ",\"detail\":\"detail of " + slug + "\"}";
        return new ApiException(status, "HTTP " + status, null, body);
    }

    /** A {@code 413 too-large} of the server's saved-time cap, with its {@code maxTimes}. */
    static ApiException tooManyTimes(int maxTimes) {
        String body = "{\"type\":\"/api/problems/too-large\",\"title\":\"too-large\",\"status\":413,"
                + "\"detail\":\"too many saved times\",\"maxTimes\":" + maxTimes + "}";
        return new ApiException(413, "HTTP 413", null, body);
    }

    static ApiException validation(String code) {
        String body = "{\"type\":\"/api/problems/validation-failed\",\"title\":\"The request failed validation\","
                + "\"status\":400,\"errors\":[{\"field\":\"meshId\",\"code\":\"" + code + "\",\"message\":\"m\"}]}";
        return new ApiException(400, "HTTP 400", null, body);
    }

    // ------------------------------------------------------------------ fakes

    /** RPC, recording each call; answers fixed values. */
    static class FakeRpc implements SimulationDataV2Facade.Legacy {
        final List<String> calls = new ArrayList<>();
        final SimDataBlock block = new SimDataBlock(new cbit.vcell.simdata.PDEDataInfo(OWNER, "rpc", "x", 0, 0),
                new double[]{42}, VariableType.VOLUME);

        @Override
        public DataIdentifier[] getDataIdentifiers(OutputContext oc, VCDataIdentifier id) {
            calls.add("getDataIdentifiers");
            return new DataIdentifier[0];
        }

        @Override
        public double[] getDataSetTimes(VCDataIdentifier id) {
            calls.add("getDataSetTimes");
            return new double[]{9};
        }

        @Override
        public AnnotatedFunction[] getFunctions(OutputContext oc, VCDataIdentifier id) {
            calls.add("getFunctions");
            return new AnnotatedFunction[0];
        }

        @Override
        public boolean getParticleDataExists(VCDataIdentifier id) {
            calls.add("getParticleDataExists");
            return false;
        }

        @Override
        public double[] getVtuTimes(VCDataIdentifier id) {
            calls.add("getVtuTimes");
            return new double[]{9};
        }

        @Override
        public CartesianMesh getMesh(VCDataIdentifier id) {
            calls.add("getMesh");
            return null;
        }

        @Override
        public SimDataBlock getSimDataBlock(OutputContext oc, VCDataIdentifier id, String variable, double time) {
            calls.add("getSimDataBlock " + variable);
            return block;
        }

        @Override
        public ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) {
            calls.add("getParticleDataBlock");
            return null;
        }

        @Override
        public org.vcell.util.document.TimeSeriesJobResults getTimeSeriesValues(OutputContext oc, VCDataIdentifier id,
                org.vcell.util.document.TimeSeriesJobSpec spec) {
            calls.add("getTimeSeriesValues");
            return null;
        }

        @Override
        public cbit.plot.PlotData getLineScan(OutputContext oc, VCDataIdentifier id, String variable, double time,
                                              cbit.vcell.simdata.SpatialSelection selection) {
            calls.add("getLineScan " + variable);
            return null;
        }
    }

    /** What one fake request answers: a body (Arrow bytes or a DTO), a 304, or an exception. */
    record Reply(Object body, String eTag, ApiException error) {
        static Reply ok(Object body, String eTag) {
            return new Reply(body, eTag, null);
        }

        static Reply notModified(String eTag) {
            return new Reply(null, eTag, null);
        }

        static Reply fail(ApiException e) {
            return new Reply(null, null, e);
        }
    }

    /** The v2 client: each request recorded as text, answered by the function for its endpoint. */
    static class FakeV2 implements SimulationDataClient {
        // the mesh's element tables are asked for on other threads
        final List<String> requests = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<FieldValuesQuery> queries = new java.util.concurrent.CopyOnWriteArrayList<>();
        Function<String, Reply> info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, TIMES, MeshKind.CARTESIAN), INFO_TAG);
        Function<String, Reply> mesh = req -> Reply.fail(new ApiException(0, "no mesh answer set"));
        Function<String, Reply> volume = req -> Reply.fail(new ApiException(0, "no volume answer set"));
        Function<String, Reply> membrane = req -> Reply.fail(new ApiException(0, "no membrane answer set"));
        Function<String, Reply> fieldValues = req -> Reply.fail(new ApiException(0, "no field answer set"));
        Function<FieldValuesQuery, Reply> query = q -> Reply.fail(new ApiException(0, "no query answer set"));
        Function<String, Reply> particles = req -> Reply.fail(new ApiException(0, "no particles answer set"));

        @SuppressWarnings("unchecked")
        private <T> Answer<T> answer(Reply r, Decoder<T> decoder) throws ApiException {
            if (r.error() != null) {
                throw r.error();
            }
            if (r.body() == null) {
                return new Answer<>(null, r.eTag(), 0);
            }
            if (r.body() instanceof byte[] arrow) {
                try {
                    return new Answer<>(decoder.read(new ByteArrayInputStream(arrow)), r.eTag(), arrow.length);
                } catch (IOException e) {
                    throw new ApiException(0, "unreadable: " + e.getMessage());
                }
            }
            return new Answer<>((T) r.body(), r.eTag(), 100);
        }

        @Override
        public Answer<DatasetInfo> getDatasetInfo(String sim, int job, String ifNoneMatch) throws ApiException {
            String req = "info " + sim + "/" + job + (ifNoneMatch == null ? "" : " If-None-Match=" + ifNoneMatch);
            requests.add(req);
            return answer(info.apply(req), null);
        }

        @Override
        public Answer<Mesh> getMesh(String sim, int job, String meshId, String ifNoneMatch) throws ApiException {
            String req = "mesh " + sim + "/" + job + "/" + meshId + (ifNoneMatch == null ? "" : " If-None-Match=" + ifNoneMatch);
            requests.add(req);
            return answer(mesh.apply(req), null);
        }

        @Override
        public <T> Answer<T> getMeshVolumeElements(String sim, int job, String meshId, Decoder<T> arrow) throws ApiException {
            String req = "volume-elements " + sim + "/" + job + "/" + meshId;
            requests.add(req);
            return answer(volume.apply(req), arrow);
        }

        @Override
        public <T> Answer<T> getMeshMembraneElements(String sim, int job, String meshId, List<String> columns, Decoder<T> arrow)
                throws ApiException {
            String req = "membrane-elements " + sim + "/" + job + "/" + meshId + " columns=" + String.join(",", columns);
            requests.add(req);
            return answer(membrane.apply(req), arrow);
        }

        @Override
        public <T> Answer<T> getFieldValues(String sim, int job, String variable, int timeIndex, String ifNoneMatch,
                                            Decoder<T> arrow) throws ApiException {
            String req = "field-values " + sim + "/" + job + " " + variable + "@" + timeIndex
                    + (ifNoneMatch == null ? "" : " If-None-Match=" + ifNoneMatch);
            requests.add(req);
            return answer(fieldValues.apply(req), arrow);
        }

        @Override
        public <T> Answer<T> queryFieldValues(String sim, int job, FieldValuesQuery q, Decoder<T> arrow) throws ApiException {
            requests.add("query " + sim + "/" + job + " " + q.variable() + "@" + q.timeIndex());
            queries.add(q);
            return answer(query.apply(q), arrow);
        }

        @Override
        public <T> Answer<T> getParticles(String sim, int job, int timeIndex, Decoder<T> arrow) throws ApiException {
            String req = "particles " + sim + "/" + job + "@" + timeIndex;
            requests.add(req);
            return answer(particles.apply(req), arrow);
        }

        /** Time series, region statistics and line scans: the query as sent, and its answer. */
        final List<Object> timeSeriesQueries = new java.util.concurrent.CopyOnWriteArrayList<>();
        Function<Object, Reply> timeSeries = q -> Reply.fail(new ApiException(0, "no time-series answer set"));

        @Override
        public <T> Answer<T> query(boolean fieldData, String id, int jobIndex, String what, Object query, String accept,
                                   Decoder<T> decoder) throws ApiException {
            requests.add((fieldData ? "fd-" : "") + what + " " + id + (fieldData ? "" : "/" + jobIndex) + " " + accept);
            timeSeriesQueries.add(query);
            return answer(timeSeries.apply(query), decoder);
        }

        @Override
        public <T> Decoder<T> json(Class<T> type) {
            return in -> {
                throw new IOException("the fake answers DTOs, not JSON");
            };
        }

        // field data, under {fd}: its own answers, so a request of the wrong kind finds no answer set
        Function<String, Reply> fdInfo = req -> Reply.ok(fieldDataInfo(TIMES), FD_INFO_TAG);
        Function<String, Reply> fdMesh = req -> Reply.fail(new ApiException(0, "no field data mesh answer set"));
        Function<String, Reply> fdVolume = req -> Reply.fail(new ApiException(0, "no field data volume answer set"));
        Function<String, Reply> fdMembrane = req -> Reply.fail(new ApiException(0, "no field data membrane answer set"));
        Function<String, Reply> fdFieldValues = req -> Reply.fail(new ApiException(0, "no field data field answer set"));

        @Override
        public Answer<DatasetInfo> getFieldDataInfo(String fd, String ifNoneMatch) throws ApiException {
            String req = "fd-info " + fd + (ifNoneMatch == null ? "" : " If-None-Match=" + ifNoneMatch);
            requests.add(req);
            return answer(fdInfo.apply(req), null);
        }

        @Override
        public Answer<Mesh> getFieldDataMesh(String fd, String meshId, String ifNoneMatch) throws ApiException {
            String req = "fd-mesh " + fd + "/" + meshId + (ifNoneMatch == null ? "" : " If-None-Match=" + ifNoneMatch);
            requests.add(req);
            return answer(fdMesh.apply(req), null);
        }

        @Override
        public <T> Answer<T> getFieldDataMeshVolumeElements(String fd, String meshId, Decoder<T> arrow) throws ApiException {
            String req = "fd-volume-elements " + fd + "/" + meshId;
            requests.add(req);
            return answer(fdVolume.apply(req), arrow);
        }

        @Override
        public <T> Answer<T> getFieldDataMeshMembraneElements(String fd, String meshId, List<String> columns, Decoder<T> arrow)
                throws ApiException {
            String req = "fd-membrane-elements " + fd + "/" + meshId + " columns=" + String.join(",", columns);
            requests.add(req);
            return answer(fdMembrane.apply(req), arrow);
        }

        @Override
        public <T> Answer<T> getFieldDataFieldValues(String fd, String variable, int timeIndex, String ifNoneMatch,
                                                     Decoder<T> arrow) throws ApiException {
            String req = "fd-field-values " + fd + " " + variable + "@" + timeIndex
                    + (ifNoneMatch == null ? "" : " If-None-Match=" + ifNoneMatch);
            requests.add(req);
            return answer(fdFieldValues.apply(req), arrow);
        }

        Function<FieldValuesQuery, Reply> fdQuery = q -> Reply.fail(new ApiException(0, "no field data query answer set"));

        @Override
        public <T> Answer<T> queryFieldDataFieldValues(String fd, FieldValuesQuery q, Decoder<T> arrow) throws ApiException {
            requests.add("fd-query " + fd + " " + q.variable() + "@" + q.timeIndex());
            queries.add(q);
            return answer(fdQuery.apply(q), arrow);
        }
    }

    final FakeRpc rpc = new FakeRpc();
    final FakeV2 v2 = new FakeV2();
    final AtomicLong now = new AtomicLong(1_000_000);
    boolean arrow = true;
    boolean enabled = true;

    SimulationDataV2Facade facade() {
        return new SimulationDataV2Facade(rpc, v2, () -> arrow, () -> enabled, now::get);
    }

    static AnnotatedFunction outputFunction(String name, String expression) throws Exception {
        return new AnnotatedFunction(name, new Expression(expression), new cbit.vcell.math.Variable.Domain("cyt"), name, null,
                VariableType.VOLUME, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION);
    }

    // ------------------------------------------------------------------ dataset metadata

    @Test
    public void theMetadataOfAViewerOpeningADatasetIsOneRequest() throws Exception {
        SimulationDataV2Facade f = facade();
        DataIdentifier[] ids = f.getDataIdentifiers(null, ID);
        assertEquals(VARIABLES.stream().map(DatasetVariable::name).toList(), Arrays.stream(ids).map(DataIdentifier::getName).toList());
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getDataSetTimes(ID));
        assertEquals(List.of("fStored", "ppFn"), Arrays.stream(f.getFunctions(null, ID)).map(AnnotatedFunction::getName).toList());
        assertTrue(f.getParticleDataExists(ID));
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getVtuTimes(ID));
        assertEquals(List.of("info 123/2"), v2.requests, "one GET …/info for the five calls");
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Soak 2026-12-18: the desktop's root logger is WARN (log4j2-vcell-client.xml), so the timing switch's lines, at
     * info, never appeared. With the switch on a v2 call's line passes a WARN logger; with it off (the control) it
     * stays at debug and does not.
     */
    @Test
    @ResourceLock("log4jConfiguration")
    public void theTimingSwitchsLinePassesTheDesktopsWarnLogger() throws Exception {
        org.apache.logging.log4j.core.LoggerContext context =
                (org.apache.logging.log4j.core.LoggerContext) org.apache.logging.log4j.LogManager.getContext(false);
        org.apache.logging.log4j.core.config.LoggerConfig root = context.getConfiguration().getRootLogger();
        org.apache.logging.log4j.Level rootLevel = root.getLevel();
        List<String> lines = java.util.Collections.synchronizedList(new ArrayList<>());
        org.apache.logging.log4j.core.appender.AbstractAppender capture =
                new org.apache.logging.log4j.core.appender.AbstractAppender("timingCapture", null, null, true,
                        org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY) {
                    @Override
                    public void append(org.apache.logging.log4j.core.LogEvent event) {
                        if (event.getLoggerName().equals(SimulationDataV2Facade.class.getName())) {
                            lines.add(event.getMessage().getFormattedMessage());
                        }
                    }
                };
        capture.start();
        String before = System.getProperty(SimulationDataV2Facade.TIMING_PROPERTY);
        try {
            root.setLevel(org.apache.logging.log4j.Level.WARN);   // as the desktop configures it
            root.addAppender(capture, null, null);
            context.updateLoggers();

            System.clearProperty(SimulationDataV2Facade.TIMING_PROPERTY);
            facade().getDataSetTimes(ID);
            assertEquals(List.of(), lines, "control: the switch off logs nothing at WARN");

            System.setProperty(SimulationDataV2Facade.TIMING_PROPERTY, "true");
            facade().getDataSetTimes(ID);
            assertEquals(1, lines.size(), lines.toString());
            assertTrue(lines.get(0).startsWith("data v2 getDataSetTimes "), lines.get(0));
        } finally {
            if (before == null) {
                System.clearProperty(SimulationDataV2Facade.TIMING_PROPERTY);
            } else {
                System.setProperty(SimulationDataV2Facade.TIMING_PROPERTY, before);
            }
            root.removeAppender("timingCapture");
            root.setLevel(rootLevel);
            context.updateLoggers();
            capture.stop();
        }
    }

    @Test
    public void aLaterTimesReadRevalidatesWithTheETag() throws Exception {
        SimulationDataV2Facade f = facade();
        f.getDataSetTimes(ID);
        now.addAndGet(SimulationDataV2Facade.INFO_FRESH_MILLIS);
        v2.info = req -> Reply.notModified(INFO_TAG);
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getDataSetTimes(ID), "304: the cached times");
        now.addAndGet(SimulationDataV2Facade.INFO_FRESH_MILLIS);
        v2.info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, List.of(0.0, 0.5, 1.0, 1.5), MeshKind.CARTESIAN), "\"info-2\"");
        assertArrayEquals(new double[]{0, 0.5, 1, 1.5}, f.getDataSetTimes(ID), "200: a live run's new time");
        now.addAndGet(SimulationDataV2Facade.INFO_FRESH_MILLIS);
        v2.info = req -> Reply.notModified("\"info-2\"");
        f.getDataSetTimes(ID);
        assertEquals(List.of("info 123/2", "info 123/2 If-None-Match=" + INFO_TAG, "info 123/2 If-None-Match=" + INFO_TAG,
                "info 123/2 If-None-Match=\"info-2\""), v2.requests);
    }

    @Test
    public void theOutputContextsFunctionsAreAppendedAsSimulationDataAppendsThem() throws Exception {
        SimulationDataV2Facade f = facade();
        AnnotatedFunction mine = outputFunction("mine", "C + 1");
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{mine});
        DataIdentifier[] ids = f.getDataIdentifiers(oc, ID);
        DataIdentifier last = ids[ids.length - 1];
        assertEquals("mine", last.getName());
        assertTrue(last.isFunction());
        assertEquals(VariableType.VOLUME, last.getVariableType());
        assertEquals("cyt", last.getDomain().getName());
        AnnotatedFunction[] functions = f.getFunctions(oc, ID);
        assertSame(mine, functions[functions.length - 1]);
        assertEquals(3, functions.length);
    }

    @Test
    public void aClashingOutputFunctionFailsD1AndEndsD3AsRpcDoes() throws Exception {
        SimulationDataV2Facade f = facade();
        AnnotatedFunction first = outputFunction("first", "C");
        OutputContext variableClash = new OutputContext(new AnnotatedFunction[]{first, outputFunction("C", "2"),
                outputFunction("after", "C")});
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getDataIdentifiers(variableClash, ID));
        assertEquals("Error adding function 'C', identifier exists with same name", e.getMessage());
        assertEquals(List.of("fStored", "ppFn", "first"),
                Arrays.stream(f.getFunctions(variableClash, ID)).map(AnnotatedFunction::getName).toList(),
                "D3 answers the functions added before the refusal");
        OutputContext functionClash = new OutputContext(new AnnotatedFunction[]{outputFunction("fStored", "C")});
        assertEquals("Error adding function 'fStored', already defined",
                assertThrows(DataAccessException.class, () -> f.getDataIdentifiers(functionClash, ID)).getMessage());
        OutputContext twice = new OutputContext(new AnnotatedFunction[]{outputFunction("a", "C"), outputFunction("a", "C")});
        assertEquals("Error adding function 'a', already defined",
                assertThrows(DataAccessException.class, () -> f.getDataIdentifiers(twice, ID)).getMessage());
        OutputContext self = new OutputContext(new AnnotatedFunction[]{outputFunction("s", "s + 1")});
        assertTrue(assertThrows(DataAccessException.class, () -> f.getDataIdentifiers(self, ID)).getMessage()
                .contains("cannot refer to self"));
        assertEquals(List.of(), rpc.calls);
    }

    // ------------------------------------------------------------------ mesh

    void serveMesh(CartesianMesh mesh, String meshVersion) {
        Mesh dto = MeshMapper.toDto(mesh, "0", meshVersion);
        v2.mesh = req -> Reply.ok(dto, MESH_TAG);
        v2.volume = req -> {
            try {
                return Reply.ok(bytes(MeshMapper.volumeElementsToArrow(MeshMapper.volumeElementRegions(mesh), "0", meshVersion, 3)), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        v2.membrane = req -> {
            try {
                return Reply.ok(bytes(MeshMapper.membraneElementsToArrow(MeshMapper.membraneTable(mesh, MeshMapper.MEMBRANE_COLUMNS),
                        "0", meshVersion, 3)), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
    }

    @Test
    public void theMeshIsRebuiltFromItsThreeResourcesAndRevalidated() throws Exception {
        CartesianMesh expected = mesh();
        serveMesh(expected, "mv1");
        SimulationDataV2Facade f = facade();
        CartesianMesh mesh = f.getMesh(ID);
        assertEquals(CartesianMeshFactory.describe(expected), CartesianMeshFactory.describe(mesh));
        // the three after the description, in any order (they are sent together)
        assertEquals("info 123/2", v2.requests.get(0));
        assertEquals(java.util.Set.of("mesh 123/2/0", "volume-elements 123/2/0",
                "membrane-elements 123/2/0 columns=" + String.join(",", MeshMapper.MEMBRANE_COLUMNS)),
                java.util.Set.copyOf(v2.requests.subList(1, v2.requests.size())));
        assertEquals(4, v2.requests.size());
        // a job change or a function edit opens a new context: one revalidation, no tables
        v2.requests.clear();
        v2.mesh = req -> Reply.notModified(MESH_TAG);
        assertSame(mesh, f.getMesh(ID));
        assertEquals(List.of("mesh 123/2/0 If-None-Match=" + MESH_TAG), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * FM §7.4: a mesh is three requests, sent together, so its latency is one request's. Each fake answer waits until
     * the others have been asked for; read one after another, the first would time out.
     */
    @Test
    public void aMeshsThreeRequestsAreInFlightTogether() throws Exception {
        CartesianMesh expected = mesh();
        serveMesh(expected, "mv1");
        java.util.concurrent.CountDownLatch all = new java.util.concurrent.CountDownLatch(3);
        Function<String, Reply> mesh = v2.mesh;
        Function<String, Reply> volume = v2.volume;
        Function<String, Reply> membrane = v2.membrane;
        v2.mesh = req -> together(all, mesh, req);
        v2.volume = req -> together(all, volume, req);
        v2.membrane = req -> together(all, membrane, req);
        SimulationDataV2Facade f = facade();
        assertEquals(CartesianMeshFactory.describe(expected), CartesianMeshFactory.describe(f.getMesh(ID)));

        // revalidated and changed: the structure first (a 304 would need no table), then the two tables together
        CartesianMesh changed = mesh();
        serveMesh(changed, "mv2");
        java.util.concurrent.CountDownLatch tables = new java.util.concurrent.CountDownLatch(2);
        Function<String, Reply> volume2 = v2.volume;
        Function<String, Reply> membrane2 = v2.membrane;
        v2.volume = req -> together(tables, volume2, req);
        v2.membrane = req -> together(tables, membrane2, req);
        v2.requests.clear();
        f.getMesh(ID);
        assertEquals("mesh 123/2/0 If-None-Match=" + MESH_TAG, v2.requests.get(0));
        assertEquals(3, v2.requests.size());
        assertEquals(List.of(), rpc.calls);
    }

    private static Reply together(java.util.concurrent.CountDownLatch latch, Function<String, Reply> answer, String req) {
        latch.countDown();
        try {
            if (!latch.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                return Reply.fail(new ApiException(0, req + ": the other requests were not sent while this one was"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Reply.fail(new ApiException(0, "interrupted"));
        }
        return answer.apply(req);
    }

    @Test
    public void aFailedTableFailsTheMesh() throws Exception {
        serveMesh(mesh(), "mv1");
        v2.membrane = req -> Reply.fail(new ApiException(503, "busy"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getMesh(ID));
        assertTrue(e.getMessage().startsWith("Reading the mesh of simulation 123 job 2 failed"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void tablesOfAnotherMeshVersionAreRefusedNotStitched() throws Exception {
        CartesianMesh m = mesh();
        serveMesh(m, "mv1");
        Mesh newer = MeshMapper.toDto(m, "0", "mv2");
        v2.mesh = req -> Reply.ok(newer, MESH_TAG);
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getMesh(ID));
        assertTrue(e.getMessage().contains("not of mesh"), e.getMessage());
    }

    @Test
    public void aMovingBoundaryMeshIsItsStructureOnly() throws Exception {
        v2.info = req -> Reply.ok(info(ResultsFormat.MOVING_BOUNDARY, TIMES, MeshKind.MOVING_BOUNDARY), INFO_TAG);
        Mesh mb = new Mesh("0", MeshKind.MOVING_BOUNDARY, 2, List.of(12, 12, 1), List.of(0.0, 0.0, 0.0),
                List.of(1.0, 1.0, 1.0), org.vcell.api.dto.data.ElementCenters.CELL_CENTERS, 144, 0, List.of(), List.of(),
                null, "mv");
        v2.mesh = req -> Reply.ok(mb, MESH_TAG);
        CartesianMesh mesh = facade().getMesh(ID);
        assertEquals(144, mesh.getNumVolumeElements());
        assertEquals(List.of("info 123/2", "mesh 123/2/0"), v2.requests);
    }

    /** The facade over a fake RPC and a fake v2 whose description is of {@code format}, with no mesh. */
    private SimulationDataV2Facade over(FakeRpc r, FakeV2 c, ResultsFormat format) {
        c.info = req -> Reply.ok(info(format, TIMES, null), INFO_TAG);
        return new SimulationDataV2Facade(r, c, () -> true, () -> true, now::get);
    }

    /**
     * 3D viewer data design §10: D5 of results without a mesh makes no RPC call. Non-spatial results answer RPC's own
     * {@code null} (DataSetControllerImpl.getMesh finds no mesh file and answers null; probed on the IDA fixture);
     * COMSOL results are refused. A format this client does not know is refused too (2026-12-16; it was RPC's).
     */
    @Test
    public void resultsWithoutAMeshAreAnsweredWithoutRpc() throws Exception {
        FakeRpc r = new FakeRpc();
        FakeV2 c = new FakeV2();
        assertNull(over(r, c, ResultsFormat.NONSPATIAL).getMesh(ID), "non-spatial: RPC's null");
        assertEquals(List.of(), r.calls, "non-spatial: no RPC call");
        assertEquals(List.of("info 123/2"), c.requests, "non-spatial: only the description, no mesh request");

        FakeRpc r2 = new FakeRpc();
        FakeV2 c2 = new FakeV2();
        DataAccessException e = assertThrows(DataAccessException.class, () -> over(r2, c2, ResultsFormat.COMSOL).getMesh(ID));
        assertEquals(SimulationDataV2Facade.COMSOL_MESH_REFUSED, e.getMessage());
        assertEquals("A comsol mesh is not available here.", SimulationDataV2Facade.COMSOL_MESH_REFUSED);
        assertEquals(List.of(), r2.calls, "comsol: no RPC call");
        assertEquals(List.of("info 123/2"), c2.requests, "comsol: only the description, no mesh request");

        FakeRpc r3 = new FakeRpc();
        assertEquals(SimulationDataV2Facade.refusedUnknownFormat(SimulationDataV2Facade.MESH_OF_THESE_RESULTS),
                assertThrows(DataAccessException.class, () -> over(r3, new FakeV2(), ResultsFormat.UNKNOWN).getMesh(ID))
                        .getMessage());
        assertEquals(List.of(), r3.calls, "a format this client does not know: refused, no RPC call (2026-12-16)");
    }

    /**
     * 3D viewer data design §10: D15 and D13 of non-spatial and COMSOL results are refused with no RPC call: D15 in the
     * server's words (RPC's own failure is a NullPointerException's text for non-spatial results, probed on the IDA
     * fixture, and depends on the files for COMSOL), D13 with RPC's own message. A format this client does not know is
     * refused too, with its own message (2026-12-16; it was RPC's).
     */
    @Test
    public void fieldsAndParticlesOfResultsWithoutAMeshAreRefusedWithoutRpc() throws Exception {
        for (ResultsFormat format : List.of(ResultsFormat.NONSPATIAL, ResultsFormat.COMSOL)) {
            FakeRpc r = new FakeRpc();
            FakeV2 c = new FakeV2();
            SimulationDataV2Facade f = over(r, c, format);
            OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C + 1")});
            for (String variable : List.of("C", "mine", "unknown")) {
                DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(oc, ID, variable, 0.5),
                        format.value() + " " + variable);
                assertEquals(SimulationDataV2Facade.refusedFormat(format), e.getMessage());
            }
            DataAccessException p = assertThrows(DataAccessException.class, () -> f.getParticleDataBlock(ID, 0.5));
            assertEquals("particle data doesn't exist for time = 0.5", p.getMessage(), format.value() + ": RPC's message");
            assertEquals(List.of(), r.calls, format.value() + ": no RPC call");
            assertEquals(List.of("info 123/2"), c.requests, format.value() + ": only the description");
            assertEquals(List.of(), c.queries);
        }
        assertEquals("These results are not spatial: they have no field values.",
                SimulationDataV2Facade.refusedFormat(ResultsFormat.NONSPATIAL));
        assertEquals("Field values of comsol results are not available.",
                SimulationDataV2Facade.refusedFormat(ResultsFormat.COMSOL));

        FakeRpc r = new FakeRpc();
        SimulationDataV2Facade f = over(r, new FakeV2(), ResultsFormat.UNKNOWN);
        assertEquals(SimulationDataV2Facade.refusedUnknownFormat(SimulationDataV2Facade.FIELD_VALUES_OF_THESE_RESULTS),
                assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, ID, "C", 0.5)).getMessage());
        assertEquals(SimulationDataV2Facade.refusedUnknownFormat(SimulationDataV2Facade.PARTICLES_OF_THESE_RESULTS),
                assertThrows(DataAccessException.class, () -> f.getParticleDataBlock(ID, 0.5)).getMessage());
        assertEquals(List.of(), r.calls, "an unknown format: refused, no RPC call (2026-12-16)");
    }

    /**
     * M1 serves simulations only: a Chombo-format field data dataset's mesh is refused with no RPC call, with the group
     * on or off (lead architect, 2026-12-16; it was RPC's).
     */
    @Test
    public void aChomboFieldDataMeshIsRefusedWithoutRpc() throws Exception {
        for (boolean group : new boolean[]{true, false}) {
            FakeRpc r = new FakeRpc();
            FakeV2 c = new FakeV2();
            c.fdInfo = req -> Reply.ok(info(ResultsFormat.CHOMBO, TIMES, MeshKind.CHOMBO), INFO_TAG);
            DataAccessException e = assertThrows(DataAccessException.class,
                    () -> new SimulationDataV2Facade(r, c, () -> true, () -> true, () -> group, now::get).getMesh(FD));
            assertEquals(SimulationDataV2Facade.CHOMBO_FIELD_DATA_MESH_REFUSED, e.getMessage());
            assertEquals(List.of(), r.calls, "group switch " + group);
            assertEquals(List.of("fd-info 77"), c.requests, "only the description; getChomboMeshFile is not called");
        }
    }

    /**
     * Lead architect, 2026-12-16 (supersedes CD-20, which kept it on RPC): a mesh the server answers unsupported-mesh
     * for is refused with no RPC call.
     */
    @Test
    public void aMeshTheServerDoesNotServeIsRefusedWithoutRpc() throws Exception {
        v2.mesh = req -> Reply.fail(validation(MeshMapper.UNSUPPORTED_MESH));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getMesh(ID));
        assertEquals(SimulationDataV2Facade.UNSUPPORTED_MESH_REFUSED, e.getMessage());
        assertEquals(List.of(), rpc.calls);
        // negative control: another 400 is reported, not sent to RPC
        FakeRpc r = new FakeRpc();
        FakeV2 c = new FakeV2();
        c.mesh = req -> Reply.fail(validation("unknown-name"));
        assertThrows(DataAccessException.class, () -> new SimulationDataV2Facade(r, c, () -> true, () -> true, now::get).getMesh(ID));
        assertEquals(List.of(), r.calls);
    }

    // ------------------------------------------------------------------ field values

    @Test
    public void aStoredVariableIsReadAtItsTimeIndexAndRevalidated() throws Exception {
        BitSet missing = new BitSet();
        missing.set(1);
        byte[] arrowBytes = field("C", VariableKind.VOLUME, 1, 0.5, new double[]{1.5, 99, 3.5}, missing);
        v2.fieldValues = req -> Reply.ok(arrowBytes, "\"fv-1\"");
        SimulationDataV2Facade f = facade();
        SimDataBlock block = f.getSimDataBlock(null, ID, "C", 0.5);
        assertArrayEquals(new double[]{1.5, 0.0, 3.5}, block.getData(), "a missing value is finite volume's 0.0 (FM-5)");
        assertEquals(VariableType.VOLUME, block.getVariableType());
        assertEquals(ID.getID(), block.getPDEDataInfo().getSimID());
        assertEquals(0.5, block.getPDEDataInfo().getSimTime());
        block.getData()[0] = -7;   // the caller's array is its own
        v2.fieldValues = req -> Reply.notModified("\"fv-1\"");
        SimDataBlock again = f.getSimDataBlock(null, ID, "C", 0.5);
        assertArrayEquals(new double[]{1.5, 0.0, 3.5}, again.getData(), "a 304 answers from the cache, unchanged");
        assertNotSame(again.getData(), f.getSimDataBlock(null, ID, "C", 0.5).getData());
        assertEquals(List.of("info 123/2", "field-values 123/2 C@1", "field-values 123/2 C@1 If-None-Match=\"fv-1\"",
                "field-values 123/2 C@1 If-None-Match=\"fv-1\""), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void aStoredFunctionIsTheGetAndChomboFillsNaN() throws Exception {
        v2.info = req -> Reply.ok(info(ResultsFormat.CHOMBO, TIMES, MeshKind.CHOMBO), INFO_TAG);
        BitSet missing = new BitSet();
        missing.set(0);
        v2.fieldValues = req -> {
            try {
                return Reply.ok(field("fStored", VariableKind.VOLUME, 0, 0.0, new double[]{5, 6}, missing), "\"t\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimDataBlock block = facade().getSimDataBlock(new OutputContext(new AnnotatedFunction[]{outputFunction("other", "C")}),
                ID, "fStored", 0.0);
        assertTrue(Double.isNaN(block.getData()[0]), "Chombo's missing values are NaN, as RPC's sentinel (FM-8)");
        assertEquals(6, block.getData()[1]);
        assertEquals(List.of("info 123/2", "field-values 123/2 fStored@0"), v2.requests, "a stored function is #7, not #8");
        assertEquals(List.of(), v2.queries);
    }

    @Test
    public void anOutputFunctionIsTheQueryWithOnlyTheFunctionsItUses() throws Exception {
        AnnotatedFunction a = outputFunction("a", "C + 1");
        AnnotatedFunction b = outputFunction("b", "a * 2");
        AnnotatedFunction asked = outputFunction("asked", "b + fStored");
        AnnotatedFunction unrelated = outputFunction("unrelated", "vcField('fd', 'v', 0.0, 'Volume')");
        AnnotatedFunction alsoUnrelated = outputFunction("alsoUnrelated", "a + 2");
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{unrelated, a, alsoUnrelated, b, asked});
        v2.query = q -> {
            try {
                return Reply.ok(field("asked", VariableKind.VOLUME, 2, 1.0, new double[]{8, 9}, null), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimulationDataV2Facade f = facade();
        SimDataBlock block = f.getSimDataBlock(oc, ID, "asked", 1.0);
        assertArrayEquals(new double[]{8, 9}, block.getData());
        FieldValuesQuery q = v2.queries.get(0);
        assertEquals("asked", q.variable());
        assertEquals(2, q.timeIndex());
        assertNull(q.subdomain());
        assertEquals(List.of("a", "b", "asked"), q.functions().stream().map(FunctionDefinition::name).toList(),
                "the function and what it uses, in the OutputContext's order; not the unrelated ones");
        assertEquals("cyt", q.functions().get(2).domain());
        assertEquals(VariableKind.VOLUME, q.functions().get(2).kind());
        // #8 has no ETag: not cached, a repeat is another query
        f.getSimDataBlock(oc, ID, "asked", 1.0);
        assertEquals(2, v2.queries.size());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void dependenciesFollowChainsAndCycles() throws Exception {
        AnnotatedFunction x = outputFunction("x", "y + 1");
        AnnotatedFunction y = outputFunction("y", "x + 1");
        AnnotatedFunction z = outputFunction("z", "C");
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{z, y, x});
        assertEquals(List.of("y", "x"), SimulationDataV2Facade.dependencies(x, oc).stream().map(AnnotatedFunction::getName).toList());
        assertEquals(List.of("z"), SimulationDataV2Facade.dependencies(z, oc).stream().map(AnnotatedFunction::getName).toList());
    }

    /**
     * Contour variables and a stored post-processing function of another kind: refused with no RPC call (lead architect,
     * 2026-12-16, superseding CD-20, which kept them on RPC), after the description is read once more.
     */
    @Test
    public void variablesWithoutFieldValuesHereAreRefusedWithoutRpc() throws Exception {
        SimulationDataV2Facade f = facade();
        DatasetInfo described = info(ResultsFormat.FINITE_VOLUME, TIMES, MeshKind.CARTESIAN);
        for (String v : List.of("contourV", "ppFn")) {
            DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, ID, v, 0.5), v);
            assertEquals(SimulationDataV2Facade.refusedVariable(v, FieldValuesMapper.variableOf(described, v), false),
                    e.getMessage());
        }
        assertEquals(List.of(), rpc.calls);
        assertTrue(v2.requests.stream().allMatch(r -> r.startsWith("info 123/2")), "only the description: " + v2.requests);
    }

    /** The description of {@link #info} with a nonspatial and an undetermined function (an old functions file). */
    void serveRefusedKinds() {
        List<DatasetVariable> variables = new java.util.ArrayList<>(VARIABLES);
        variables.add(function("nsV", VariableKind.NONSPATIAL, "cyt", "(3.0 * C)", FunctionOrigin.PREDEFINED));
        variables.add(function("undV", VariableKind.UNDETERMINED, "cyt", "(4.0 * C)", FunctionOrigin.PREDEFINED));
        DatasetInfo base = info(ResultsFormat.FINITE_VOLUME, TIMES, MeshKind.CARTESIAN);
        DatasetInfo withThem = new DatasetInfo(base.simulationId(), base.jobIndex(), base.dataSimulationId(), base.resultsVersion(),
                base.resultsFinal(), base.format(), base.times(), List.copyOf(variables), base.outputs(), base.dimension(),
                base.origin(), base.extent(), base.lengthUnit(), base.meshes());
        v2.info = req -> Reply.ok(withThem, INFO_TAG);
    }

    /**
     * Plan §5.1.1 G2, Jim 2026-12-11: a nonspatial or undetermined variable of a spatial result is refused here, with
     * no request but the description and no RPC call. Control: a contour variable, also outside the field kinds, is
     * refused with its own message (2026-12-16), so each kind says why.
     */
    @Test
    public void nonspatialAndUndeterminedVariablesAreRefusedWithoutARequest() throws Exception {
        serveRefusedKinds();
        SimulationDataV2Facade f = facade();
        for (String v : List.of("nsV", "undV")) {
            DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, ID, v, 0.5), v);
            assertEquals(SimulationDataV2Facade.refusedKind(v, v.equals("nsV") ? VariableKind.NONSPATIAL
                    : VariableKind.UNDETERMINED), e.getMessage());
        }
        assertEquals("Values of 'nsV', a nonspatial variable, are not available in a spatial result.",
                SimulationDataV2Facade.refusedKind("nsV", VariableKind.NONSPATIAL));
        assertEquals(List.of(), rpc.calls, "no RPC path");
        DataAccessException contour = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, ID, "contourV", 0.5));
        assertTrue(contour.getMessage().startsWith("Values of 'contourV', a contour variable, are not available"),
                contour.getMessage());
        assertEquals(List.of(), rpc.calls);
        assertTrue(v2.requests.stream().allMatch(r -> r.startsWith("info 123/2")), "only the description: " + v2.requests);
    }

    /**
     * Review of the G2 refusal: a cached description may predate a re-run that writes the variable with a served kind,
     * so the refusal re-reads it first; then the variable is read over v2. Control: the refusal test above, where the
     * fresh description still says nonspatial.
     */
    @Test
    public void aStaleDescriptionIsReadAgainBeforeRefusing() throws Exception {
        serveRefusedKinds();
        SimulationDataV2Facade f = facade();
        f.getDataIdentifiers(null, ID);   // the viewer opens: nsV is nonspatial in the cached description
        List<DatasetVariable> rerun = new java.util.ArrayList<>(VARIABLES);
        rerun.add(variable("nsV", VariableKind.VOLUME, "cyt"));
        DatasetInfo base = info(ResultsFormat.FINITE_VOLUME, TIMES, MeshKind.CARTESIAN);
        DatasetInfo after = new DatasetInfo(base.simulationId(), base.jobIndex(), base.dataSimulationId(),
                base.resultsVersion(), base.resultsFinal(), base.format(), base.times(), List.copyOf(rerun), base.outputs(),
                base.dimension(), base.origin(), base.extent(), base.lengthUnit(), base.meshes());
        v2.info = req -> Reply.ok(after, "\"info-rerun\"");
        serveAnyFieldAtHalf();
        v2.requests.clear();
        SimDataBlock block = f.getSimDataBlock(null, ID, "nsV", 0.5);
        assertArrayEquals(new double[]{4}, block.getData());
        assertEquals(List.of(), rpc.calls);
        assertTrue(v2.requests.contains("field-values 123/2 nsV@1"), v2.requests.toString());
    }

    /** Plan §5.1.1 G2 (a): a post-processing image variable is #7 (VD-5), served as stored on its own grid. */
    @Test
    public void postProcessingVariablesAreReadOverFieldValues() throws Exception {
        v2.fieldValues = req -> {
            try {
                return Reply.ok(field("projectionZ", VariableKind.POST_PROCESSING, 1, 0.5, new double[]{1, 2, 3}, null), "\"p\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimDataBlock block = facade().getSimDataBlock(null, ID, "projectionZ", 0.5);
        assertArrayEquals(new double[]{1, 2, 3}, block.getData());
        assertEquals(VariableType.POSTPROCESSING, block.getVariableType());
        assertEquals(List.of(), rpc.calls);
        assertEquals(List.of("info 123/2", "field-values 123/2 projectionZ@1"), v2.requests);
    }

    /**
     * FM-20: a moving boundary point object's position is #7, its one value, as RPC's one-value Point block. A point
     * function (which the server does not serve) is refused with no RPC call (2026-12-16; it was RPC's).
     */
    @Test
    public void pointVariablesAreReadOverFieldValues() throws Exception {
        List<DatasetVariable> variables = new java.util.ArrayList<>(VARIABLES);
        variables.add(variable("posX", VariableKind.POINT, null));
        variables.add(function("posFn", VariableKind.POINT, null, "(2.0 * posX)", FunctionOrigin.PREDEFINED));
        DatasetInfo base = info(ResultsFormat.MOVING_BOUNDARY, TIMES, MeshKind.MOVING_BOUNDARY);
        DatasetInfo withPoints = new DatasetInfo(base.simulationId(), base.jobIndex(), base.dataSimulationId(),
                base.resultsVersion(), base.resultsFinal(), base.format(), base.times(), List.copyOf(variables),
                base.outputs(), base.dimension(), base.origin(), base.extent(), base.lengthUnit(), base.meshes());
        v2.info = req -> Reply.ok(withPoints, INFO_TAG);
        v2.fieldValues = req -> {
            try {
                return Reply.ok(field("posX", VariableKind.POINT, 1, 0.5, new double[]{0.3}, null), "\"pt\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimulationDataV2Facade f = facade();
        SimDataBlock block = f.getSimDataBlock(null, ID, "posX", 0.5);
        assertArrayEquals(new double[]{0.3}, block.getData());
        assertEquals(VariableType.POINT_VARIABLE, block.getVariableType());
        assertEquals(List.of(), rpc.calls);
        assertEquals(List.of("info 123/2", "field-values 123/2 posX@1"), v2.requests);
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, ID, "posFn", 0.5));
        assertTrue(e.getMessage().startsWith("Values of 'posFn', a point function, are not available"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    /** A field reply for whatever is asked: the variable's name echoed, time index 1 (t = 0.5). */
    private void serveAnyFieldAtHalf() {
        v2.fieldValues = req -> {
            try {
                String variable = req.replaceAll("field-values \\S+ (\\S+)@.*", "$1");
                return Reply.ok(field(variable, VariableKind.VOLUME, 1, 0.5, new double[]{4}, null), "\"f\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        v2.query = q -> {
            try {
                return Reply.ok(field(q.variable(), VariableKind.VOLUME, 1, 0.5, new double[]{5}, null), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
    }

    /**
     * D15 as RPC answers it with a clashing {@code OutputContext}: {@code SimulationData.getFunction} logs the clash and
     * looks the name up in the functions added before it, so a stored variable or stored function named like an
     * {@code OutputContext} function is read as stored (#7); an {@code OutputContext} function after the clash is not
     * there (refused, as RPC cannot find it), one before it is #8 with only the functions added before the clash.
     */
    @Test
    public void aClashingOutputContextReadsTheStoredValuesAsRpcDoes() throws Exception {
        serveAnyFieldAtHalf();
        SimulationDataV2Facade f = facade();
        OutputContext clashC = new OutputContext(new AnnotatedFunction[]{outputFunction("C", "2")});
        assertArrayEquals(new double[]{4}, f.getSimDataBlock(clashC, ID, "C", 0.5).getData(), "the stored variable");
        OutputContext clashFn = new OutputContext(new AnnotatedFunction[]{outputFunction("fStored", "3")});
        assertArrayEquals(new double[]{4}, f.getSimDataBlock(clashFn, ID, "fStored", 0.5).getData(), "the stored function");
        assertEquals(List.of("info 123/2", "field-values 123/2 C@1", "field-values 123/2 fStored@1"), v2.requests);
        assertEquals(List.of(), v2.queries);

        OutputContext before = new OutputContext(new AnnotatedFunction[]{outputFunction("a", "C + 1"), outputFunction("C", "2"),
                outputFunction("after", "a * 2")});
        assertArrayEquals(new double[]{5}, f.getSimDataBlock(before, ID, "a", 0.5).getData(), "added before the clash");
        assertEquals(List.of("a"), v2.queries.get(0).functions().stream().map(FunctionDefinition::name).toList());
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(before, ID, "after", 0.5));
        assertTrue(e.getMessage().contains("Error adding function 'C', identifier exists with same name"), e.getMessage());
        assertEquals(1, v2.queries.size(), "nothing sent for a function RPC cannot find");
        assertEquals(List.of(), rpc.calls);
    }

    /** RPC keeps the first of two functions of one name (the second is refused): so does #8's body. */
    @Test
    public void aDuplicateNameIsItsFirstDefinitionWithItsDependencies() throws Exception {
        serveAnyFieldAtHalf();
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("g", "C + 1"), outputFunction("f", "g * 2"),
                outputFunction("f", "C")});
        facade().getSimDataBlock(oc, ID, "f", 0.5);
        FieldValuesQuery q = v2.queries.get(0);
        assertEquals(List.of("g", "f"), q.functions().stream().map(FunctionDefinition::name).toList());
        assertTrue(q.functions().get(1).expression().contains("g"), q.functions().get(1).expression());
    }

    /** RPC appends {@code OutputContext} functions only to spatial results (DataServerAnswers: ODE, NFSim, Langevin). */
    @Test
    public void nonSpatialResultsGetNoOutputFunctions() throws Exception {
        v2.info = req -> Reply.ok(info(ResultsFormat.NONSPATIAL, TIMES, null), INFO_TAG);
        SimulationDataV2Facade f = facade();
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C + 1"), outputFunction("C", "2")});
        assertEquals(VARIABLES.size(), f.getDataIdentifiers(oc, ID).length, "no function appended, and no clash refused");
        assertEquals(List.of("fStored", "ppFn"), Arrays.stream(f.getFunctions(oc, ID)).map(AnnotatedFunction::getName).toList());
    }

    /** Two concurrent reads of a description: the one sent later is kept, whichever answer arrives last. */
    @Test
    public void theLaterDescriptionWinsOverAnEarlierOneThatArrivesLast() throws Exception {
        java.util.concurrent.CountDownLatch firstSent = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch secondDone = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        v2.info = req -> {
            if (calls.incrementAndGet() == 1) {
                firstSent.countDown();
                try {
                    secondDone.await();
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                return Reply.ok(info(ResultsFormat.FINITE_VOLUME, List.of(0.0), MeshKind.CARTESIAN), "\"old\"");
            }
            return Reply.ok(info(ResultsFormat.FINITE_VOLUME, List.of(0.0, 0.5), MeshKind.CARTESIAN), "\"new\"");
        };
        SimulationDataV2Facade f = facade();
        Thread first = new Thread(() -> {
            try {
                f.getDataSetTimes(ID);
            } catch (DataAccessException e) {
                throw new RuntimeException(e);
            }
        });
        first.start();
        firstSent.await();
        assertArrayEquals(new double[]{0, 0.5}, f.getDataSetTimes(ID));
        secondDone.countDown();
        first.join();
        assertArrayEquals(new double[]{0, 0.5}, f.getDataSetTimes(ID), "the earlier read's late answer is not kept");
    }

    /** The mesh cache is weighed (estimated from element counts): a mesh over the budget is not kept. */
    @Test
    public void aMeshOverTheCachesBudgetIsNotKept() throws Exception {
        CartesianMesh m = mesh();
        serveMesh(m, "mv1");
        SimulationDataV2Facade f = facade();
        long weight = SimulationDataV2Facade.meshWeight(m.getNumVolumeElements(), m.getNumMembraneElements());
        f.setMeshCacheBytesForTesting(weight - 1);
        f.getMesh(ID);
        f.getMesh(ID);
        // a mesh's three requests are sent together, so in any order
        List<String> sorted = new ArrayList<>(v2.requests);
        sorted.sort(null);
        assertEquals(List.of("info 123/2", "membrane-elements 123/2/0 columns=" + String.join(",", MeshMapper.MEMBRANE_COLUMNS),
                "membrane-elements 123/2/0 columns=" + String.join(",", MeshMapper.MEMBRANE_COLUMNS), "mesh 123/2/0",
                "mesh 123/2/0", "volume-elements 123/2/0", "volume-elements 123/2/0"), sorted,
                "not kept: read whole again, no If-None-Match");
        // control: at its weight it is kept
        v2.requests.clear();
        SimulationDataV2Facade g = facade();
        g.setMeshCacheBytesForTesting(weight);
        g.getMesh(ID);
        v2.mesh = req -> Reply.notModified(MESH_TAG);
        g.getMesh(ID);
        assertEquals("mesh 123/2/0 If-None-Match=" + MESH_TAG, v2.requests.get(v2.requests.size() - 1));
        assertTrue(SimulationDataV2Facade.meshWeight(10_000_000, 0) > SimulationDataV2Facade.MESH_CACHE_BYTES,
                "a 10^7-voxel mesh is not kept at the default budget");
    }

    @Test
    public void aTimeNotInTheDescriptionRevalidatesItOnceThenFailsAsRpc() throws Exception {
        SimulationDataV2Facade f = facade();
        v2.info = req -> req.contains("If-None-Match") ? Reply.notModified(INFO_TAG)
                : Reply.ok(info(ResultsFormat.FINITE_VOLUME, TIMES, MeshKind.CARTESIAN), INFO_TAG);
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, ID, "C", 0.25));
        assertEquals("data at time=0.25 not found", e.getMessage());
        assertEquals(List.of("info 123/2", "info 123/2 If-None-Match=" + INFO_TAG), v2.requests);
        // a live run saved it meanwhile: the revalidation brings it
        v2.requests.clear();
        v2.info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, List.of(0.0, 0.5, 1.0, 1.25), MeshKind.CARTESIAN), "\"i2\"");
        v2.fieldValues = req -> {
            try {
                return Reply.ok(field("C", VariableKind.VOLUME, 3, 1.25, new double[]{1}, null), "\"f\"");
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            }
        };
        assertArrayEquals(new double[]{1}, f.getSimDataBlock(null, ID, "C", 1.25).getData());
        assertEquals(List.of("info 123/2 If-None-Match=" + INFO_TAG, "field-values 123/2 C@3"), v2.requests);
        // times are matched exactly: 0.5000000001 is not 0.5
        assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, ID, "C", 0.5000000001));
    }

    @Test
    public void anAnswerOfAnotherTimeRereadsTheDescription() throws Exception {
        // the simulation was re-run with other times: index 1 is now t=0.75
        v2.fieldValues = req -> {
            try {
                return req.endsWith("@1") ? Reply.ok(field("C", VariableKind.VOLUME, 1, 0.75, new double[]{1}, null), "\"a\"")
                        : Reply.ok(field("C", VariableKind.VOLUME, 2, 0.5, new double[]{2}, null), "\"b\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimulationDataV2Facade f = facade();
        f.getDataSetTimes(ID);
        v2.info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, List.of(0.0, 0.75, 0.5), MeshKind.CARTESIAN), "\"i2\"");
        assertArrayEquals(new double[]{2}, f.getSimDataBlock(null, ID, "C", 0.5).getData());
        assertEquals(List.of("info 123/2", "field-values 123/2 C@1", "info 123/2 If-None-Match=" + INFO_TAG,
                "field-values 123/2 C@2"), v2.requests);
    }

    @Test
    public void theFieldCacheKeepsItsBudget() throws Exception {
        // fields of 900,000 values (7.2 MB): four fit in 32 MB, a fifth evicts the least recently used
        int n = 900_000;
        List<Double> times = List.of(0.0, 0.5, 1.0, 1.5, 2.0);
        v2.fieldValues = req -> {
            try {
                int ti = Integer.parseInt(req.replaceAll(".*@(\\d+).*", "$1"));
                return req.contains("If-None-Match") ? Reply.notModified("\"f" + ti + "\"")
                        : Reply.ok(field("C", VariableKind.VOLUME, ti, times.get(ti), new double[n], null), "\"f" + ti + "\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        v2.info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, times, MeshKind.CARTESIAN), INFO_TAG);
        SimulationDataV2Facade f = facade();
        for (double t : new double[]{0.0, 0.5, 1.0, 1.5}) {
            f.getSimDataBlock(null, ID, "C", t);
        }
        assertEquals(4 * (8L * n + 128), f.fieldCacheBytes(), "four fields kept");
        f.getSimDataBlock(null, ID, "C", 0.0);    // a hit: 0.0 is now the most recently used
        f.getSimDataBlock(null, ID, "C", 2.0);    // the fifth: 0.5 is evicted
        assertEquals(4 * (8L * n + 128), f.fieldCacheBytes());
        v2.requests.clear();
        f.getSimDataBlock(null, ID, "C", 0.5);
        f.getSimDataBlock(null, ID, "C", 0.0);
        assertEquals(List.of("field-values 123/2 C@1", "field-values 123/2 C@0 If-None-Match=\"f0\""), v2.requests,
                "0.5 was evicted, 0.0 kept");
        assertTrue(f.fieldCacheBytes() <= SimulationDataV2Facade.FIELD_CACHE_BYTES);
    }

    @Test
    public void aFieldOverAQuarterOfTheBudgetIsNotCached() throws Exception {
        int n = (int) (SimulationDataV2Facade.FIELD_CACHE_BYTES / 4 / 8) + 1;
        v2.fieldValues = req -> {
            try {
                return Reply.ok(field("C", VariableKind.VOLUME, 0, 0.0, new double[n], null), "\"big\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimulationDataV2Facade f = facade();
        f.getSimDataBlock(null, ID, "C", 0.0);
        f.getSimDataBlock(null, ID, "C", 0.0);
        assertEquals(List.of("info 123/2", "field-values 123/2 C@0", "field-values 123/2 C@0"), v2.requests,
                "no If-None-Match: nothing was kept");
        assertEquals(0, f.fieldCacheBytes());
    }

    // ------------------------------------------------------------------ particles

    @Test
    public void particlesAreReadAtTheTimesIndex() throws Exception {
        Map<String, List<Coordinate>> positions = new LinkedHashMap<>();
        positions.put("A", List.of(new Coordinate(1, 2, 3), new Coordinate(4, 5, 6)));
        positions.put("B", List.of(new Coordinate(7, 8, 9)));
        ParticleDataBlock expected = new ParticleDataBlock(OWNER, ID.getID(), 1.0, 0L, positions);
        v2.particles = req -> {
            try {
                return Reply.ok(bytes(ParticlesMapper.toArrow(ParticlesMapper.ParticleTable.of(expected), 2, 1.0, null, 2)), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        ParticleDataBlock block = facade().getParticleDataBlock(ID, 1.0);
        assertEquals(java.util.Set.of("A", "B"), block.getSpecies());
        assertEquals(expected.getCoordinates("A").toString(), block.getCoordinates("A").toString());
        assertEquals(expected.getCoordinates("B").toString(), block.getCoordinates("B").toString());
        assertEquals(List.of("info 123/2", "particles 123/2@2"), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    // ------------------------------------------------------------------ failures: reported, never over RPC (D-25)

    @Test
    public void aNotFoundIsFinal() throws Exception {
        v2.info = req -> Reply.fail(problem(404, "not-found"));
        assertInstanceOf(ObjectNotFoundException.class, assertThrows(DataAccessException.class, () -> facade().getDataSetTimes(ID)));
        assertEquals(List.of("info 123/2"), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void noResultsIsTheDataAccessExceptionForMissingData() throws Exception {
        v2.info = req -> Reply.fail(problem(404, "no-results"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getDataIdentifiers(null, ID));
        assertFalse(e instanceof ObjectNotFoundException, "no-results is not not-found (DM §5.1)");
        assertTrue(e.getMessage().contains("detail of no-results"), e.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * A running solver's results file the server cannot read yet (dev 2026-12-10, a moving boundary run): {@code 404
     * no-results} with the server's "still being written, try again shortly". Every read the desktop makes of it (info,
     * a field, the mesh, a time series) is a {@link ResultsNotAvailableYetException} carrying the server's words alone,
     * not "… failed: …", so the desktop shows it as a notice; never repeated, never over RPC, and not cached: once the
     * file is readable the next call answers.
     */
    @Test
    public void resultsStillBeingWrittenAreNotAvailableYetNotAFailure() throws Exception {
        String detail = "The results of simulation 123 job 2 are still being written and cannot be read yet. Try again shortly.";
        ApiException stillWriting = new ApiException(404, "HTTP 404", null, "{\"type\":\"/api/problems/no-results\","
                + "\"title\":\"No results\",\"status\":404,\"detail\":\"" + detail + "\"}");
        v2.info = req -> Reply.fail(stillWriting);
        SimulationDataV2Facade f = facade();
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getDataIdentifiers(null, ID));
        assertInstanceOf(ResultsNotAvailableYetException.class, e);
        assertEquals(detail, e.getMessage(), "the server's words, without a failure prefix");
        assertTrue(ResultsNotAvailableYetException.isCause(new RuntimeException(e)), "found through a wrapper");
        assertInstanceOf(ResultsNotAvailableYetException.class, assertThrows(DataAccessException.class, () -> f.getDataSetTimes(ID)));
        assertEquals(List.of("info 123/2", "info 123/2"), v2.requests, "each call asked once; the failure was not kept");
        assertEquals(List.of(), rpc.calls);
        // a 500 is still an error the user sees as one
        v2.info = req -> Reply.fail(problem(500, "internal-error"));
        DataAccessException fault = assertThrows(DataAccessException.class, () -> f.getDataIdentifiers(null, ID));
        assertFalse(fault instanceof ResultsNotAvailableYetException, fault.toString());
    }

    @Test
    public void everyOtherFailureIsReportedOnceAndNeverRepeatedOverRpc() throws Exception {
        List<ApiException> failures = List.of(problem(500, "internal-error"), problem(503, "service-unavailable"),
                problem(401, "not-authenticated"), problem(400, "validation-failed"), new ApiException(new IOException("reset")),
                new ApiException(502, "HTTP 502", null, "<html>bad gateway</html>"));
        for (ApiException failure : failures) {
            for (String call : List.of("info", "field", "query", "mesh", "particles")) {
                FakeRpc r = new FakeRpc();
                FakeV2 c = new FakeV2();
                switch (call) {
                    case "info" -> c.info = req -> Reply.fail(failure);
                    case "field" -> c.fieldValues = req -> Reply.fail(failure);
                    case "query" -> c.query = q -> Reply.fail(failure);
                    case "mesh" -> c.mesh = req -> Reply.fail(failure);
                    default -> c.particles = req -> Reply.fail(failure);
                }
                SimulationDataV2Facade f = new SimulationDataV2Facade(r, c, () -> true, () -> true, now::get);
                OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C")});
                String what = call + " " + failure.getCode();
                DataAccessException e = assertThrows(DataAccessException.class, () -> {
                    switch (call) {
                        case "info", "field" -> f.getSimDataBlock(null, ID, "C", 0.5);
                        case "query" -> f.getSimDataBlock(oc, ID, "mine", 0.5);
                        case "mesh" -> f.getMesh(ID);
                        default -> f.getParticleDataBlock(ID, 0.5);
                    }
                }, what);
                assertFalse(e instanceof ObjectNotFoundException, what);
                assertEquals(List.of(), r.calls, what + ": no RPC");
                if (call.equals("mesh")) {
                    // the two element tables are asked for alongside the structure, and abandoned when it fails (so
                    // each may or may not have been sent): nothing is sent twice
                    // one snapshot: an abandoned element-table request may still be added from another thread (#2615)
                    List<String> sent = List.copyOf(c.requests);
                    assertEquals(sent.size(), new java.util.HashSet<>(sent).size(), what + ": not retried " + sent);
                    assertEquals(List.of("info 123/2", "mesh 123/2/0"),
                            sent.stream().filter(q -> q.startsWith("info") || q.startsWith("mesh")).toList(), what);
                } else {
                    assertEquals(call.equals("info") ? 1 : 2, c.requests.size(), what + ": one request, not retried " + c.requests);
                }
            }
        }
    }

    /**
     * D-20 (#2436): a {@code 429} that outlasted the client's one retry ({@code RetryAfterHttpClient}) is the desktop's
     * "server is busy" ({@link org.vcell.api.mapping.problem.ProblemMapper#SERVER_BUSY}), as {@code ExceptionHandler}
     * reports a v1 {@code 429}: from every data endpoint, with a {@code too-many-requests} problem or none (a proxy's),
     * and never sent to RPC.
     */
    @Test
    public void aTooManyRequestsIsTheServerIsBusyWithNoRpc() throws Exception {
        String limited = "{\"type\":\"/api/problems/too-many-requests\",\"title\":\"Too many requests\",\"status\":429,"
                + "\"detail\":\"Too many requests from your address without signing in.\",\"reason\":\"rate\"}";
        for (ApiException failure : List.of(new ApiException(429, "HTTP 429", null, limited),
                new ApiException(429, "HTTP 429", null, "<html>429 Too Many Requests</html>"))) {
            for (String call : List.of("info", "field", "query", "mesh", "particles")) {
                FakeRpc r = new FakeRpc();
                FakeV2 c = new FakeV2();
                switch (call) {
                    case "info" -> c.info = req -> Reply.fail(failure);
                    case "field" -> c.fieldValues = req -> Reply.fail(failure);
                    case "query" -> c.query = q -> Reply.fail(failure);
                    case "mesh" -> c.mesh = req -> Reply.fail(failure);
                    default -> c.particles = req -> Reply.fail(failure);
                }
                SimulationDataV2Facade f = new SimulationDataV2Facade(r, c, () -> true, () -> true, now::get);
                OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C")});
                String what = call + " " + failure.getResponseBody();
                DataAccessException e = assertThrows(DataAccessException.class, () -> {
                    switch (call) {
                        case "info", "field" -> f.getSimDataBlock(null, ID, "C", 0.5);
                        case "query" -> f.getSimDataBlock(oc, ID, "mine", 0.5);
                        case "mesh" -> f.getMesh(ID);
                        default -> f.getParticleDataBlock(ID, 0.5);
                    }
                }, what);
                assertEquals(org.vcell.api.mapping.problem.ProblemMapper.SERVER_BUSY, e.getMessage(), what);
                assertFalse(e instanceof ObjectNotFoundException, what);
                assertSame(failure, e.getCause(), what);
                assertEquals(List.of(), r.calls, what + ": no RPC");
            }
        }
    }

    /**
     * Amended 2026-12-04: a {@code 503} with a short {@code Retry-After} (the server's anonymous capacity or data share
     * full) that outlasted the client's retries ({@code RetryAfterHttpClient}, 3 attempts) is the desktop's "server is
     * busy", like a {@code 429}, from every data endpoint, and never sent to RPC. The control: the same {@code 503}
     * without {@code Retry-After}, or with a long one (the storage pool's 30 s), keeps the problem's text.
     */
    @Test
    public void aRetried503IsTheServerIsBusyAndOtherOnesKeepTheirText() throws Exception {
        String body = "{\"type\":\"/api/problems/service-unavailable\",\"title\":\"Service unavailable\",\"status\":503,"
                + "\"detail\":\"The server is busy reading data for visitors who are not signed in.\"}";
        java.net.http.HttpHeaders five = java.net.http.HttpHeaders.of(java.util.Map.of("Retry-After", List.of("5")), (a, b) -> true);
        java.net.http.HttpHeaders thirty = java.net.http.HttpHeaders.of(java.util.Map.of("Retry-After", List.of("30")), (a, b) -> true);
        for (ApiException failure : List.of(new ApiException(503, "HTTP 503", five, body),
                new ApiException(503, "HTTP 503", null, body), new ApiException(503, "HTTP 503", thirty, body))) {
            boolean busy = failure.getResponseHeaders() == five;
            for (String call : List.of("info", "field", "query", "mesh", "particles")) {
                FakeRpc r = new FakeRpc();
                FakeV2 c = new FakeV2();
                switch (call) {
                    case "info" -> c.info = req -> Reply.fail(failure);
                    case "field" -> c.fieldValues = req -> Reply.fail(failure);
                    case "query" -> c.query = q -> Reply.fail(failure);
                    case "mesh" -> c.mesh = req -> Reply.fail(failure);
                    default -> c.particles = req -> Reply.fail(failure);
                }
                SimulationDataV2Facade f = new SimulationDataV2Facade(r, c, () -> true, () -> true, now::get);
                OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C")});
                String what = call + " busy=" + busy;
                DataAccessException e = assertThrows(DataAccessException.class, () -> {
                    switch (call) {
                        case "info", "field" -> f.getSimDataBlock(null, ID, "C", 0.5);
                        case "query" -> f.getSimDataBlock(oc, ID, "mine", 0.5);
                        case "mesh" -> f.getMesh(ID);
                        default -> f.getParticleDataBlock(ID, 0.5);
                    }
                }, what);
                if (busy) {
                    assertEquals(org.vcell.api.mapping.problem.ProblemMapper.SERVER_BUSY, e.getMessage(), what);
                } else {
                    assertTrue(e.getMessage().contains("not signed in"), what + ": " + e.getMessage());
                }
                assertFalse(e instanceof ObjectNotFoundException, what);
                assertEquals(List.of(), r.calls, what + ": no RPC");
            }
        }
    }

    // ------------------------------------------------------------------ Arrow missing

    @Test
    public void withoutArrowEveryBulkReadFailsWithOneClearMessage() throws Exception {
        arrow = false;
        serveMesh(mesh(), "mv1");
        SimulationDataV2Facade f = facade();
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C")});
        for (org.junit.jupiter.api.function.Executable read : List.<org.junit.jupiter.api.function.Executable>of(
                () -> f.getMesh(ID), () -> f.getSimDataBlock(null, ID, "C", 0.5), () -> f.getSimDataBlock(oc, ID, "mine", 0.5),
                () -> f.getParticleDataBlock(ID, 0.5))) {
            DataAccessException e = assertThrows(DataAccessException.class, read);
            assertEquals(SimulationDataV2Facade.ARROW_MISSING, e.getMessage());
            assertTrue(e.getMessage().contains("--add-opens=java.base/java.nio=ALL-UNNAMED"));
        }
        assertEquals(List.of("info 123/2"), v2.requests, "no bulk request is sent");
        assertEquals(List.of(), rpc.calls, "no RPC");
        // the metadata needs no Arrow
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getDataSetTimes(ID));
    }

    // ------------------------------------------------------------------ what stays on RPC

    /**
     * Merged datasets (DM-16), old-style identifiers and a subclass of either identifier v2 reads (the facade maps
     * exact classes only) stay on RPC, for every method.
     */
    @Test
    public void otherIdentifiersStayOnRpc() throws Exception {
        SimulationDataV2Facade f = facade();
        VCDataIdentifier merged = new cbit.vcell.simdata.MergedDataInfo(OWNER, new VCDataIdentifier[]{ID, FD}, new String[]{"a", "b"});
        VCDataIdentifier oldStyle = cbit.vcell.solver.VCSimulationDataIdentifierOldStyle.createVCSimulationDataIdentifierOldStyle(ID);
        VCDataIdentifier fieldDataSubclass = new ExternalDataIdentifier(new KeyValue("77"), OWNER, "fd") {
        };
        for (VCDataIdentifier id : List.of(merged, oldStyle, fieldDataSubclass)) {
            rpc.calls.clear();
            f.getDataIdentifiers(null, id);
            f.getDataSetTimes(id);
            f.getFunctions(null, id);
            f.getParticleDataExists(id);
            f.getVtuTimes(id);
            f.getMesh(id);
            f.getSimDataBlock(null, id, "v", 0);
            f.getParticleDataBlock(id, 0);
            assertEquals(List.of("getDataIdentifiers", "getDataSetTimes", "getFunctions", "getParticleDataExists",
                    "getVtuTimes", "getMesh", "getSimDataBlock v", "getParticleDataBlock"), rpc.calls, id.getClass().getName());
        }
        assertEquals(List.of(), v2.requests);
    }

    // ------------------------------------------------------------------ field data (FM §9 row 10)

    /** D1, D2, D3, D14, D24 of field data: one {@code GET {fd}/info}; the copied function listed, no particles. */
    @Test
    public void theMetadataOfFieldDataIsOneInfoRequestUnderFd() throws Exception {
        SimulationDataV2Facade f = facade();
        assertEquals(List.of("C", "J", "fStored"), Arrays.stream(f.getDataIdentifiers(null, FD)).map(DataIdentifier::getName).toList());
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getDataSetTimes(FD));
        assertEquals(List.of("fStored"), Arrays.stream(f.getFunctions(null, FD)).map(AnnotatedFunction::getName).toList());
        assertFalse(f.getParticleDataExists(FD));
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getVtuTimes(FD));
        assertEquals(List.of("fd-info 77"), v2.requests, "one GET {fd}/info for the five calls");
        // revalidated with its ETag once stale, as a simulation's
        now.addAndGet(SimulationDataV2Facade.INFO_FRESH_MILLIS);
        v2.fdInfo = req -> Reply.notModified(FD_INFO_TAG);
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getDataSetTimes(FD));
        assertEquals(List.of("fd-info 77", "fd-info 77 If-None-Match=" + FD_INFO_TAG), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    /** The field data viewer's output functions are appended to D1 and D3 as RPC appends them (field data is spatial). */
    @Test
    public void theOutputContextsFunctionsAreAppendedToFieldDataAsRpcAppendsThem() throws Exception {
        SimulationDataV2Facade f = facade();
        AnnotatedFunction mine = outputFunction("mine", "C + 1");
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{mine});
        DataIdentifier[] ids = f.getDataIdentifiers(oc, FD);
        assertEquals(List.of("C", "J", "fStored", "mine"), Arrays.stream(ids).map(DataIdentifier::getName).toList());
        assertTrue(ids[3].isFunction());
        AnnotatedFunction[] functions = f.getFunctions(oc, FD);
        assertEquals(2, functions.length);
        assertSame(mine, functions[1]);
        OutputContext clash = new OutputContext(new AnnotatedFunction[]{outputFunction("fStored", "C")});
        assertEquals("Error adding function 'fStored', already defined",
                assertThrows(DataAccessException.class, () -> f.getDataIdentifiers(clash, FD)).getMessage());
        assertEquals(List.of("fd-info 77"), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    private void serveFieldDataMesh(CartesianMesh mesh, String meshVersion, String eTag) {
        serveMesh(mesh, meshVersion);
        Function<String, Reply> structure = v2.mesh;
        v2.fdMesh = req -> Reply.ok(structure.apply(req).body(), eTag);
        v2.fdVolume = v2.volume;
        v2.fdMembrane = v2.membrane;
        String unset = "a simulation's mesh request for field data";
        v2.mesh = req -> Reply.fail(new ApiException(0, unset));
        v2.volume = req -> Reply.fail(new ApiException(0, unset));
        v2.membrane = req -> Reply.fail(new ApiException(0, unset));
    }

    /** D5 of field data: {@code {fd}/meshes/0} and its two tables (all columns), then revalidated: a 304, the same mesh. */
    @Test
    public void theFieldDataMeshIsRebuiltFromItsThreeResourcesUnderFdAndRevalidated() throws Exception {
        CartesianMesh expected = mesh();
        serveFieldDataMesh(expected, "fmv1", "\"fd-mesh-1\"");
        SimulationDataV2Facade f = facade();
        CartesianMesh mesh = f.getMesh(FD);
        assertEquals(CartesianMeshFactory.describe(expected), CartesianMeshFactory.describe(mesh));
        assertEquals("fd-info 77", v2.requests.get(0));
        assertEquals(java.util.Set.of("fd-mesh 77/0", "fd-volume-elements 77/0",
                "fd-membrane-elements 77/0 columns=" + String.join(",", MeshMapper.MEMBRANE_COLUMNS)),
                java.util.Set.copyOf(v2.requests.subList(1, v2.requests.size())));
        assertEquals(4, v2.requests.size());
        v2.requests.clear();
        v2.fdMesh = req -> Reply.notModified("\"fd-mesh-1\"");
        assertSame(mesh, f.getMesh(FD));
        assertEquals(List.of("fd-mesh 77/0 If-None-Match=\"fd-mesh-1\""), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * D15 of field data: a stored variable and a stored (copied) function are {@code GET {fd}/field-values} at the
     * time's index, revalidated through the field cache; a 304 answers a copy from the cache.
     */
    @Test
    public void aFieldDataVariableOrStoredFunctionIsTheGetUnderFd() throws Exception {
        BitSet missing = new BitSet();
        missing.set(1);
        v2.fdFieldValues = req -> {
            try {
                String variable = req.replaceAll("fd-field-values \\S+ (\\S+)@.*", "$1");
                return req.contains("If-None-Match") ? Reply.notModified("\"fv-" + variable + "\"")
                        : Reply.ok(field(variable, VariableKind.VOLUME, 1, 0.5, new double[]{1.5, 99, 3.5}, missing), "\"fv-" + variable + "\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimulationDataV2Facade f = facade();
        SimDataBlock block = f.getSimDataBlock(null, FD, "C", 0.5);
        assertArrayEquals(new double[]{1.5, 0.0, 3.5}, block.getData(), "a missing value is finite volume's 0.0");
        assertEquals(FD.getID(), block.getPDEDataInfo().getSimID());
        block.getData()[0] = -7;
        assertArrayEquals(new double[]{1.5, 0.0, 3.5}, f.getSimDataBlock(null, FD, "C", 0.5).getData(), "304: the cached copy");
        OutputContext unrelated = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C + 1")});
        assertArrayEquals(new double[]{1.5, 0.0, 3.5}, f.getSimDataBlock(unrelated, FD, "fStored", 0.5).getData());
        assertEquals(List.of("fd-info 77", "fd-field-values 77 C@1", "fd-field-values 77 C@1 If-None-Match=\"fv-C\"",
                "fd-field-values 77 fStored@1"), v2.requests, "a stored function is the GET; nothing is a query");
        assertEquals(List.of(), v2.queries);
        assertEquals(List.of(), rpc.calls);
    }

    /** #8 under {@code {fd}} answers {@code variable} at index 1, time 0.5, with {@code values}. */
    private void serveFieldDataQueryAtHalf(double... values) {
        v2.fdQuery = q -> {
            try {
                return Reply.ok(field(q.variable(), VariableKind.VOLUME, 1, 0.5, values, null), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
    }

    /**
     * 3D viewer data design §4 E2, §10: an {@code OutputContext} function not stored with the field data is
     * {@code POST {fd}/field-values/query} ({@code queryFieldDataFieldValues}), with the same body as a job's #8 (the
     * function and only the {@code OutputContext} functions it uses, at the time's index), not cached, and no RPC call
     * (it went to RPC before). Never the simulations' query path.
     */
    @Test
    public void anOutputFunctionOfFieldDataIsTheQueryUnderFd() throws Exception {
        serveFieldDataQueryAtHalf(8, 9);
        SimulationDataV2Facade f = facade();
        AnnotatedFunction a = outputFunction("a", "C + 1");
        AnnotatedFunction unrelated = outputFunction("unrelated", "J * 3");
        AnnotatedFunction mine = outputFunction("mine", "a * fStored");
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{unrelated, a, mine});
        SimDataBlock block = f.getSimDataBlock(oc, FD, "mine", 0.5);
        assertArrayEquals(new double[]{8, 9}, block.getData());
        assertEquals(VariableType.VOLUME, block.getVariableType());
        assertEquals("mine", block.getPDEDataInfo().getVarName());
        assertEquals(0.5, block.getPDEDataInfo().getSimTime());
        assertEquals(List.of("fd-info 77", "fd-query 77 mine@1"), v2.requests);
        FieldValuesQuery q = v2.queries.get(0);
        assertEquals("mine", q.variable());
        assertEquals(1, q.timeIndex());
        assertNull(q.subdomain());
        assertEquals(List.of("a", "mine"), q.functions().stream().map(FunctionDefinition::name).toList(),
                "the function and what it uses, in the OutputContext's order; not the unrelated one");
        assertEquals("(a * fStored)", q.functions().get(1).expression());
        assertEquals("cyt", q.functions().get(1).domain());
        assertEquals(VariableKind.VOLUME, q.functions().get(1).kind());
        // #8 has no ETag: not cached, a repeat is another query
        f.getSimDataBlock(oc, FD, "a", 0.5);
        assertEquals(List.of("fd-info 77", "fd-query 77 mine@1", "fd-query 77 a@1"), v2.requests);
        assertEquals(List.of("a"), v2.queries.get(1).functions().stream().map(FunctionDefinition::name).toList());
        assertEquals(List.of(), rpc.calls, "no RPC call");
        assertTrue(v2.requests.stream().noneMatch(r -> r.startsWith("query ")), "never a simulation's query: " + v2.requests);
    }

    /**
     * A clashing {@code OutputContext} on field data is read as {@code SimulationData} reads it, as for a job's results:
     * a name that is a stored variable is the stored variable over {@code GET {fd}/field-values}; a function defined
     * before the clash is the query; one defined after it is not found, RPC's message, with no request and no RPC call.
     * A time the description does not list is revalidated once, then the query at its index.
     */
    @Test
    public void aClashingOutputContextOnFieldDataIsReadAsRpcReadsIt() throws Exception {
        serveAnyFieldDataFieldAtHalf();
        serveFieldDataQueryAtHalf(5);
        SimulationDataV2Facade f = facade();
        OutputContext clashing = new OutputContext(new AnnotatedFunction[]{outputFunction("before", "C + 1"),
                outputFunction("C", "2"), outputFunction("after", "C")});
        assertArrayEquals(new double[]{4}, f.getSimDataBlock(clashing, FD, "C", 0.5).getData(), "the stored variable");
        assertArrayEquals(new double[]{5}, f.getSimDataBlock(clashing, FD, "before", 0.5).getData(), "before the clash");
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(clashing, FD, "after", 0.5));
        assertEquals("Reading after of field data 77 failed: Error adding function 'C', identifier exists with same name",
                e.getMessage());
        assertEquals(List.of("fd-info 77", "fd-field-values 77 C@1", "fd-query 77 before@1"), v2.requests);
        assertEquals(List.of(), rpc.calls, "no RPC call");
    }

    /** Field data's #8 fails as every v2 failure does (D-25): reported once, never repeated over RPC. */
    @Test
    public void aFailedFieldDataQueryIsReportedWithoutRpc() throws Exception {
        v2.fdQuery = q -> Reply.fail(validation("expression-rejected"));
        OutputContext oc = new OutputContext(new AnnotatedFunction[]{outputFunction("mine", "C + 1")});
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getSimDataBlock(oc, FD, "mine", 0.5));
        assertTrue(e.getMessage().startsWith("Evaluating mine of field data 77 at t=0.5 failed: "), e.getMessage());
        assertEquals(List.of("fd-info 77", "fd-query 77 mine@1"), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    private void serveAnyFieldDataFieldAtHalf() {
        v2.fdFieldValues = req -> {
            try {
                String variable = req.replaceAll("fd-field-values \\S+ (\\S+)@.*", "$1");
                return Reply.ok(field(variable, VariableKind.VOLUME, 1, 0.5, new double[]{4}, null), "\"f\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
    }

    /**
     * 3D viewer data design §10: D13 of field data is refused with RPC's own message (DataServerImpl on field data
     * answers "particle data doesn't exist for time = t"; DesktopFieldDataFacadeEquivalenceTest compares it with RPC's on
     * real field data), with no RPC call and no request. Control: with the measurement switch off it goes to RPC.
     */
    @Test
    public void fieldDataParticlesAreRefusedWithRpcsMessageWithoutRpc() throws Exception {
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().getParticleDataBlock(FD, 0.5));
        assertEquals("particle data doesn't exist for time = 0.5", e.getMessage());
        assertEquals(List.of(), rpc.calls, "no RPC call");
        assertEquals(List.of(), v2.requests, "no request");
        enabled = false;
        facade().getParticleDataBlock(FD, 0.5);
        assertEquals(List.of("getParticleDataBlock"), rpc.calls, "control: the switch off is RPC");
    }

    /** A time not in the field data's times: one revalidation, then RPC's message. */
    @Test
    public void aFieldDataTimeNotInItsInfoRevalidatesOnceThenFailsAsRpc() throws Exception {
        SimulationDataV2Facade f = facade();
        f.getDataSetTimes(FD);
        v2.fdInfo = req -> Reply.notModified(FD_INFO_TAG);
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getSimDataBlock(null, FD, "C", 0.25));
        assertEquals("data at time=0.25 not found", e.getMessage());
        assertEquals(List.of("fd-info 77", "fd-info 77 If-None-Match=" + FD_INFO_TAG), v2.requests);
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Simulation 77 job 0 and field data 77 are different datasets: each has its own {@code info}, mesh and field cache
     * entries (the kind is part of the key). Were the keys shared, the second dataset's reads would be answered from the
     * first's entries (no {@code info} request, a revalidation instead of a first read).
     */
    @Test
    public void fieldDataAndASimulationOfTheSameNumberNeverShareACacheEntry() throws Exception {
        VCSimulationDataIdentifier sim77 = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("77"), OWNER), 0);
        v2.info = req -> Reply.ok(new DatasetInfo("77", 0, "77", "rv", true, ResultsFormat.FINITE_VOLUME, TIMES, VARIABLES,
                new DatasetOutputs(false, false), 2, List.of(0.0, 0.0, 0.0), List.of(3.0, 1.0, 1.0), "um",
                List.of(new MeshSummary("0", MeshKind.CARTESIAN, 0, 2))), "\"same\"");
        v2.fdInfo = req -> Reply.ok(fieldDataInfo(TIMES), "\"same\"");
        serveFieldDataMesh(mesh(), "mv", "\"same\"");
        v2.mesh = v2.fdMesh;
        v2.volume = v2.fdVolume;
        v2.membrane = v2.fdMembrane;
        v2.fieldValues = req -> {
            try {
                return Reply.ok(field("C", VariableKind.VOLUME, 1, 0.5, new double[]{1}, null), "\"same\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        v2.fdFieldValues = req -> {
            try {
                return Reply.ok(field("C", VariableKind.VOLUME, 1, 0.5, new double[]{2}, null), "\"same\"");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        SimulationDataV2Facade f = facade();
        assertArrayEquals(new double[]{1}, f.getSimDataBlock(null, sim77, "C", 0.5).getData());
        assertArrayEquals(new double[]{2}, f.getSimDataBlock(null, FD, "C", 0.5).getData(), "field data's own values");
        CartesianMesh simMesh = f.getMesh(sim77);
        CartesianMesh fdMesh = f.getMesh(FD);
        assertNotSame(simMesh, fdMesh, "each its own mesh");
        assertEquals(List.of("info 77/0", "field-values 77/0 C@1", "fd-info 77", "fd-field-values 77 C@1"),
                v2.requests.subList(0, 4), "a first read of each, never a revalidation of the other's");
        assertEquals(1, v2.requests.stream().filter(r -> r.equals("mesh 77/0/0")).count());
        assertEquals(1, v2.requests.stream().filter(r -> r.equals("fd-mesh 77/0")).count());
        assertTrue(v2.requests.stream().noneMatch(r -> r.contains("If-None-Match")), v2.requests.toString());
        assertEquals(List.of(), rpc.calls);
    }

    /** Field data failures as a simulation's (D-25): 404 final, 429 busy, the rest reported; never RPC, never twice. */
    @Test
    public void fieldDataFailuresAreReportedOnceAndNeverRepeatedOverRpc() throws Exception {
        String limited = "{\"type\":\"/api/problems/too-many-requests\",\"title\":\"Too many requests\",\"status\":429}";
        List<ApiException> failures = List.of(problem(404, "not-found"), problem(404, "no-results"), problem(500, "internal-error"),
                problem(503, "service-unavailable"), problem(401, "not-authenticated"), problem(400, "validation-failed"),
                new ApiException(new IOException("reset")), new ApiException(502, "HTTP 502", null, "<html>bad gateway</html>"),
                new ApiException(429, "HTTP 429", null, limited));
        for (ApiException failure : failures) {
            for (String call : List.of("info", "field", "mesh")) {
                FakeRpc r = new FakeRpc();
                FakeV2 c = new FakeV2();
                switch (call) {
                    case "info" -> c.fdInfo = req -> Reply.fail(failure);
                    case "field" -> c.fdFieldValues = req -> Reply.fail(failure);
                    default -> c.fdMesh = req -> Reply.fail(failure);
                }
                SimulationDataV2Facade f = new SimulationDataV2Facade(r, c, () -> true, () -> true, now::get);
                String what = call + " " + failure.getCode() + " " + failure.getResponseBody();
                DataAccessException e = assertThrows(DataAccessException.class, () -> {
                    switch (call) {
                        case "info", "field" -> f.getSimDataBlock(null, FD, "C", 0.5);
                        default -> f.getMesh(FD);
                    }
                }, what);
                boolean notFound = failure.getCode() == 404 && failure.getResponseBody().contains("not-found");
                assertEquals(notFound, e instanceof ObjectNotFoundException, what);
                boolean noResults = failure.getCode() == 404 && failure.getResponseBody().contains("no-results");
                assertEquals(noResults, e instanceof ResultsNotAvailableYetException, what);
                if (failure.getCode() == 429) {
                    assertEquals(org.vcell.api.mapping.problem.ProblemMapper.SERVER_BUSY, e.getMessage(), what);
                } else if (noResults) {
                    assertEquals("detail of no-results", e.getMessage(), what + ": the server's words alone");
                } else if (!notFound) {
                    assertTrue(e.getMessage().contains("field data 77"), what + ": " + e.getMessage());
                }
                assertEquals(List.of(), r.calls, what + ": no RPC");
                List<String> all = List.copyOf(c.requests);   // one snapshot, as above (#2615)
                List<String> sent = all.stream().filter(q -> !q.startsWith("fd-volume") && !q.startsWith("fd-membrane")).toList();
                assertEquals(call.equals("info") ? List.of("fd-info 77") : call.equals("field")
                        ? List.of("fd-info 77", "fd-field-values 77 C@1") : List.of("fd-info 77", "fd-mesh 77/0"), sent, what);
                assertEquals(all.size(), new java.util.HashSet<>(all).size(), what + ": not retried " + all);
            }
        }
    }

    /** Field data's bulk reads need Arrow as a simulation's do: one message, no request; its metadata needs none. */
    @Test
    public void withoutArrowFieldDataBulkReadsFailWithOneClearMessage() throws Exception {
        arrow = false;
        serveFieldDataMesh(mesh(), "mv1", "\"m\"");
        SimulationDataV2Facade f = facade();
        for (org.junit.jupiter.api.function.Executable read : List.<org.junit.jupiter.api.function.Executable>of(
                () -> f.getMesh(FD), () -> f.getSimDataBlock(null, FD, "C", 0.5), () -> f.getSimDataBlock(null, FD, "fStored", 0.5))) {
            assertEquals(SimulationDataV2Facade.ARROW_MISSING, assertThrows(DataAccessException.class, read).getMessage());
        }
        assertEquals(List.of("fd-info 77"), v2.requests, "no bulk request is sent");
        assertArrayEquals(new double[]{0, 0.5, 1}, f.getDataSetTimes(FD));
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void theMeasurementSwitchOffSendsEveryMethodToRpc() throws Exception {
        enabled = false;
        SimulationDataV2Facade f = facade();
        f.getDataIdentifiers(null, ID);
        f.getDataSetTimes(ID);
        f.getFunctions(null, ID);
        f.getParticleDataExists(ID);
        f.getVtuTimes(ID);
        f.getMesh(ID);
        f.getSimDataBlock(null, ID, "C", 0.5);
        f.getParticleDataBlock(ID, 0.5);
        assertEquals(8, rpc.calls.size());
        // field data too (FM §9 row 10)
        f.getDataIdentifiers(null, FD);
        f.getDataSetTimes(FD);
        f.getFunctions(null, FD);
        f.getParticleDataExists(FD);
        f.getVtuTimes(FD);
        f.getMesh(FD);
        f.getSimDataBlock(null, FD, "C", 0.5);
        f.getParticleDataBlock(FD, 0.5);
        assertEquals(16, rpc.calls.size());
        assertEquals(List.of(), v2.requests);
        // and on again: v2, read on each call
        enabled = true;
        f.getDataSetTimes(ID);
        f.getDataSetTimes(FD);
        assertEquals(List.of("info 123/2", "fd-info 77"), v2.requests);
    }

    // ------------------------------------------------------------------ time series and line scans (TS-1 to TS-8)

    static final org.vcell.util.document.VCDataJobID BACKGROUND =
            new org.vcell.util.document.VCDataJobID(7L, OWNER, true);

    /** The facade with the time-series switch on. */
    SimulationDataV2Facade timeSeriesFacade() {
        SimulationDataV2Facade f = facade();
        f.setTimeSeriesEnabledForTesting(() -> true);
        return f;
    }

    /** What the fake server answers a time-series query: value 100 * element + time index, as Arrow. */
    void serveTimeSeries() {
        serveTimeSeries(TIMES);
    }

    /** As {@link #serveTimeSeries()}, for results saved at {@code savedTimes}. */
    void serveTimeSeries(List<Double> savedTimes) {
        v2.timeSeries = q -> {
            org.vcell.api.dto.data.TimeSeriesQuery query = (org.vcell.api.dto.data.TimeSeriesQuery) q;
            int[] ti = org.vcell.api.mapping.data.TimeSeriesMapper.timeIndexes(query.window());
            List<org.vcell.api.dto.data.TimeSeriesValues> series = new ArrayList<>();
            for (org.vcell.api.dto.data.TimeSeriesRequest r : query.series()) {
                List<Integer> idx = ((org.vcell.api.dto.data.IndexPoints) r.points()).indices();
                List<Double> values = new ArrayList<>();
                for (int p : idx) {
                    for (int t : ti) {
                        values.add(100.0 * p + t);
                    }
                }
                series.add(new org.vcell.api.dto.data.TimeSeriesValues(r.variable(), VariableKind.VOLUME, idx.size(), values));
            }
            List<Integer> indexes = Arrays.stream(ti).boxed().toList();
            List<Double> times = indexes.stream().map(savedTimes::get).toList();
            try {
                return Reply.ok(bytes(org.vcell.api.mapping.data.TimeSeriesMapper.toArrow(
                        new org.vcell.api.dto.data.TimeSeries("0", indexes, times, series), 3)), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
    }

    static org.vcell.util.document.TimeSeriesJobSpec points(int[] indices, org.vcell.util.document.VCDataJobID job) {
        return new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C"}, new int[][]{indices}, null, 0.0, 1, 1.0, job);
    }

    @Test
    public void withTheSwitchOffTimeSeriesAndLineScansAreRpcs() throws Exception {
        SimulationDataV2Facade f = facade();   // the time-series switch defaults to off
        assertEquals(null, f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)));
        f.getLineScan(null, ID, "C", 0.5, null);
        assertEquals(List.of("getTimeSeriesValues", "getLineScan C"), rpc.calls);
        assertEquals(List.of(), v2.requests, "no v2 request");
    }

    /**
     * Soak 2026-12-18: the Time Plot window with every Y-axis variable deselected sent a time series of no variables,
     * which RPC failed with an index out of bounds. It is refused here with no request at all, v2 or RPC, whichever
     * path the switch picks. Negative control: the same series of one variable is sent.
     */
    @Test
    public void aTimeSeriesOfNoVariablesIsRefusedWithNoRequest() throws Exception {
        org.vcell.util.document.TimeSeriesJobSpec none = new org.vcell.util.document.TimeSeriesJobSpec(new String[0],
                new int[0][], null, 0.0, 1, 1.0, BACKGROUND);
        for (SimulationDataV2Facade f : List.of(timeSeriesFacade(), facade())) {   // v2, then RPC (switch off)
            DataAccessException e = assertThrows(DataAccessException.class, () -> f.getTimeSeriesValues(null, ID, none));
            assertEquals(SimulationDataV2Facade.NO_TIME_SERIES_VARIABLES, e.getMessage());
            assertEquals(List.of(), v2.requests, "no v2 request");
            assertEquals(List.of(), rpc.calls, "no RPC call");
        }
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        timeSeriesFacade().getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND));
        assertEquals(1, v2.timeSeriesQueries.size(), "control: one variable is sent");
    }

    @Test
    public void timeStatisticsAreRefusedBeforeAnyRequestButTheDescription() throws Exception {
        org.vcell.util.document.TimeSeriesJobSpec spec = new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C"},
                new int[][]{{1}}, 0.0, 1, 1.0, false, true, BACKGROUND);
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> timeSeriesFacade().getTimeSeriesValues(null, ID, spec));
        assertEquals(SimulationDataV2Facade.TIME_STATISTICS_REFUSED, e.getMessage());
        assertEquals(List.of("info 123/2"), v2.requests);
        assertEquals(List.of(), rpc.calls, "no RPC fallback");
    }

    /**
     * Plan §5.1.1 G2, Jim 2026-12-11: a time series naming a nonspatial or undetermined variable is refused before any
     * request but the description, beside a served variable too, with no RPC call. Negative control: the same series
     * without it is read over v2.
     */
    @Test
    public void timeSeriesOfNonspatialOrUndeterminedVariablesAreRefused() throws Exception {
        serveRefusedKinds();
        serveMesh(mesh(), "mv1");
        for (String v : List.of("nsV", "undV")) {
            rpc.calls.clear();
            v2.requests.clear();
            org.vcell.util.document.TimeSeriesJobSpec spec = new org.vcell.util.document.TimeSeriesJobSpec(
                    new String[]{"C", v}, new int[][]{{1}, {1}}, null, 0.0, 1, 1.0, BACKGROUND);
            DataAccessException e = assertThrows(DataAccessException.class,
                    () -> timeSeriesFacade().getTimeSeriesValues(null, ID, spec), v);
            assertTrue(e.getMessage().startsWith("Values of '" + v + "', a "), e.getMessage());
            assertEquals(List.of("info 123/2"), v2.requests, v + ": no query");
            assertEquals(List.of(), rpc.calls, v + ": no RPC path");
        }
        serveTimeSeries();
        v2.requests.clear();
        assertTrue(timeSeriesFacade().getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND))
                instanceof org.vcell.util.document.TSJobResultsNoStats, "control: C alone is read over v2");
        assertTrue(v2.requests.stream().anyMatch(r -> r.contains("time-series") || r.startsWith("timeSeries")), v2.requests.toString());
        assertEquals(List.of(), rpc.calls);
    }

    @Test
    public void otherFormatsAreRefusedWithoutRpc() throws Exception {
        // finite volume, Chombo and moving boundary are served (design §0.1 (a)); the rest are refused (2026-12-16)
        for (ResultsFormat format : ResultsFormat.values()) {
            if (SimulationDataV2Facade.TIME_SERIES_FORMATS.contains(format)) {
                continue;
            }
            FakeRpc r = new FakeRpc();
            FakeV2 c = new FakeV2();
            c.info = req -> Reply.ok(info(format, TIMES, null), INFO_TAG);
            SimulationDataV2Facade f = new SimulationDataV2Facade(r, c, () -> true, () -> true, now::get);
            f.setTimeSeriesEnabledForTesting(() -> true);
            DataAccessException e = assertThrows(DataAccessException.class,
                    () -> f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)), format.value());
            assertEquals(SimulationDataV2Facade.refusedSeriesFormat(format, SimulationDataV2Facade.TIME_SERIES_OF_THESE_RESULTS),
                    e.getMessage());
            assertEquals(List.of(), r.calls, format.value());
        }
        assertTrue(SimulationDataV2Facade.TIME_SERIES_FORMATS.containsAll(
                java.util.EnumSet.of(ResultsFormat.FINITE_VOLUME, ResultsFormat.CHOMBO, ResultsFormat.MOVING_BOUNDARY)));
    }

    /**
     * TS-5: a job over the window size is sent window by window, joined into RPC's results, with a DATA_PROGRESS event
     * per window for a background job; one window when it fits (the negative control).
     */
    @Test
    public void aLargeJobIsSentInWindowsWithLocalProgress() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        List<cbit.rmi.event.DataJobEvent> events = new java.util.concurrent.CopyOnWriteArrayList<>();
        f.setDataJobEvents(events::add);
        int[] indices = {1, 6, 1};
        org.vcell.util.document.TSJobResultsNoStats whole =
                (org.vcell.util.document.TSJobResultsNoStats) f.getTimeSeriesValues(null, ID, points(indices, BACKGROUND));
        assertEquals(1, v2.timeSeriesQueries.size(), "one window when it fits");
        f.setTimeSeriesWorkForTesting(8, 1L << 30);   // the whole 8-element field a time: one time per window
        v2.timeSeriesQueries.clear();
        events.clear();
        org.vcell.util.document.TSJobResultsNoStats windowed =
                (org.vcell.util.document.TSJobResultsNoStats) f.getTimeSeriesValues(null, ID, points(indices, BACKGROUND));
        assertEquals(3, v2.timeSeriesQueries.size(), "a window per time");
        assertArrayEquals(new double[]{0, 0.5, 1}, windowed.getTimes());
        for (int p = 0; p < indices.length; p++) {
            assertArrayEquals(new double[]{100.0 * indices[p], 100.0 * indices[p] + 1, 100.0 * indices[p] + 2},
                    windowed.getTimesAndValues(0)[p + 1], "point " + p);
            assertArrayEquals(whole.getTimesAndValues(0)[p + 1], windowed.getTimesAndValues(0)[p + 1]);
        }
        assertEquals(List.of(100.0 / 3, 200.0 / 3, 100.0), events.stream().map(cbit.rmi.event.DataJobEvent::getProgress).toList());
        assertTrue(events.stream().allMatch(e -> e.getEventTypeID() == cbit.rmi.event.MessageEvent.DATA_PROGRESS
                && e.getVcDataJobID().equals(BACKGROUND)));
        // a foreground job: no events
        events.clear();
        f.getTimeSeriesValues(null, ID, points(indices, new org.vcell.util.document.VCDataJobID(8L, OWNER, false)));
        assertEquals(List.of(), events);
        assertEquals(List.of(), rpc.calls);
    }

    /** TS-5: cancelling (the task's thread interrupted) stops the job between windows; no later window is sent. */
    @Test
    public void cancellingStopsBetweenWindows() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        f.setTimeSeriesWorkForTesting(1, 1L << 30);
        f.setDataJobEvents(e -> Thread.currentThread().interrupt());   // the user cancels after the first window
        try {
            assertThrows(org.vcell.util.UserCancelException.class,
                    () -> f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)));
        } finally {
            Thread.interrupted();
        }
        assertEquals(1, v2.timeSeriesQueries.size(), "the first window only");
    }

    /** TS-6: a job over what RPC could read in its 120 s is refused with RPC's text before any query. */
    @Test
    public void aJobTooLargeForRpcIsRefusedBeforeAnyQuery() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        f.setTimeSeriesWorkForTesting(1L << 25, 23);   // the whole 8-element field (the server's measure) x 3 times = 24
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> f.getTimeSeriesValues(null, ID, points(new int[]{1, 2, 3}, BACKGROUND)));
        assertTrue(e.getMessage().startsWith("Job too large"), e.getMessage());
        assertEquals(List.of(), v2.timeSeriesQueries);
        f.setTimeSeriesWorkForTesting(1L << 25, 24);
        f.getTimeSeriesValues(null, ID, points(new int[]{1, 2, 3}, BACKGROUND));
        assertEquals(1, v2.timeSeriesQueries.size(), "the control: at the limit it is sent");
    }

    /** Only the OutputContext functions a series needs travel with the query (one bad function elsewhere is not sent). */
    @Test
    public void aSeriesSendsOnlyTheFunctionsItNeeds() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        OutputContext context = new OutputContext(new AnnotatedFunction[]{outputFunction("g", "C * 2"),
                outputFunction("h", "g + 1"), outputFunction("unrelated", "C / 0 + nosuch")});
        org.vcell.util.document.TimeSeriesJobSpec spec = new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"h"},
                new int[][]{{1}}, null, 0.0, 1, 1.0, BACKGROUND);
        timeSeriesFacade().getTimeSeriesValues(context, ID, spec);
        org.vcell.api.dto.data.TimeSeriesQuery q = (org.vcell.api.dto.data.TimeSeriesQuery) v2.timeSeriesQueries.get(0);
        assertEquals(List.of("g", "h"), q.functions().stream().map(FunctionDefinition::name).toList());
    }

    /**
     * Soak 2026-12-18 (FRAP2, simulation 84241070): a CSV exported over v2 listed one function fewer in its header than
     * RPC's, because the export carried only the functions its variables use, where RPC's carries the whole
     * {@code OutputContext} (and the header lists the dataset's variables with it). An export now carries every
     * function, in the {@code OutputContext}'s order, when the server accepts them all. Negative control (master): an
     * export of a stored variable carried none.
     */
    @Test
    public void anExportCarriesEveryOutputFunctionAsRpcDoes() throws Exception {
        OutputContext context = new OutputContext(new AnnotatedFunction[]{outputFunction("g", "C * 2"),
                outputFunction("h", "g + 1"), outputFunction("APCtot", "C + 1")});
        SimulationDataV2Facade f = facade();
        for (String[] names : List.of(new String[]{"C"}, new String[]{"h"}, new String[]{"C", "APCtot"})) {
            List<FunctionDefinition> sent = f.exportFunctions(ID, context, names, true);
            assertEquals(List.of("g", "h", "APCtot"), sent == null ? null : sent.stream().map(FunctionDefinition::name).toList(),
                    String.join(",", names));
        }
        assertEquals(List.of("info 123/2"), v2.requests, "the description, once");
        assertEquals(List.of(), rpc.calls);
        assertNull(f.exportFunctions(ID, new OutputContext(new AnnotatedFunction[0]), new String[]{"C"}, true), "no functions, none");
    }

    /**
     * One function the server would refuse (an unknown symbol) is not sent when the export does not use it, so it
     * cannot fail the export: the export then carries only what it uses, as before (the CSV header differs from RPC's
     * only in that case).
     */
    @Test
    public void anExportWithARefusedFunctionCarriesOnlyWhatItUses() throws Exception {
        OutputContext context = new OutputContext(new AnnotatedFunction[]{outputFunction("g", "C * 2"),
                outputFunction("h", "g + 1"), outputFunction("unrelated", "C / 0 + nosuch")});
        SimulationDataV2Facade f = facade();
        assertEquals(List.of("g", "h"), f.exportFunctions(ID, context, new String[]{"h"}, true).stream()
                .map(FunctionDefinition::name).toList());
        assertNull(f.exportFunctions(ID, context, new String[]{"C"}, true), "a stored variable uses none");
    }

    /**
     * A function that uses one defined after it fails RPC ({@code SimulationData} binds in order) while the server would
     * accept it, so such a list is not sent whole: only what the export uses. Without {@code every} too (the export
     * facade's fallback for a body over the server's limit). Control: the same functions in order are sent whole.
     */
    @Test
    public void anExportSendsTheWholeListOnlyWhenRpcBindsItInOrder() throws Exception {
        SimulationDataV2Facade f = facade();
        OutputContext forward = new OutputContext(new AnnotatedFunction[]{outputFunction("h", "g + 1"),
                outputFunction("g", "C * 2"), outputFunction("u", "C + 1")});
        assertNull(f.exportFunctions(ID, forward, new String[]{"C"}, true), "a stored variable uses none");
        assertEquals(List.of("h", "g"), f.exportFunctions(ID, forward, new String[]{"h"}, true).stream()
                .map(FunctionDefinition::name).toList());
        OutputContext inOrder = new OutputContext(new AnnotatedFunction[]{outputFunction("g", "C * 2"),
                outputFunction("h", "g + 1"), outputFunction("u", "C + 1")});
        assertEquals(List.of("g", "h", "u"), f.exportFunctions(ID, inOrder, new String[]{"C"}, true).stream()
                .map(FunctionDefinition::name).toList(), "control");
        assertNull(f.exportFunctions(ID, inOrder, new String[]{"C"}, false), "without every: what the export uses");
    }

    /** D4: a volume selection is sampled on the dataset's mesh here; the samples go to line-scan/query. */
    @Test
    public void aLineScanSendsTheSelectionsSamples() throws Exception {
        CartesianMesh mesh = mesh();
        serveMesh(mesh, "mv1");
        v2.timeSeries = q -> {
            org.vcell.api.dto.data.LineScanQuery query = (org.vcell.api.dto.data.LineScanQuery) q;
            List<Double> values = query.samples().indices().stream().map(i -> 10.0 * i).toList();
            return Reply.ok(new org.vcell.api.dto.data.LineScan(query.variable(), VariableKind.VOLUME, query.timeIndex(),
                    TIMES.get(query.timeIndex()), values), null);
        };
        cbit.vcell.simdata.SpatialSelectionVolume selection = new cbit.vcell.simdata.SpatialSelectionVolume(
                new cbit.vcell.geometry.CurveSelectionInfo(new cbit.vcell.geometry.PolyLine(new org.vcell.util.Coordinate[]{
                        mesh.getCoordinateFromVolumeIndex(0), mesh.getCoordinateFromVolumeIndex(3)})), VariableType.VOLUME, mesh);
        cbit.vcell.simdata.SpatialSelection.SSHelper h = selection.getIndexSamples(0.0, 1.0);
        cbit.plot.PlotData plot = timeSeriesFacade().getLineScan(null, ID, "C", 0.5, selection);
        org.vcell.api.dto.data.LineScanQuery q = (org.vcell.api.dto.data.LineScanQuery) v2.timeSeriesQueries.get(0);
        assertEquals(1, q.timeIndex());
        assertEquals(Arrays.stream(h.getSampledIndexes()).boxed().toList(), q.samples().indices());
        assertArrayEquals(h.getWorldCoordinateLengths(), plot.getIndependent());
        assertArrayEquals(Arrays.stream(h.getSampledIndexes()).mapToDouble(i -> 10.0 * i).toArray(), plot.getDependent());
        assertTrue(v2.requests.contains("line-scan 123/2 application/json"));
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * CD-106 (2026-12-10): every size or work cap answers {@code 413} ({@code request-too-large} for the request,
     * {@code too-large} for the work or the result), no longer {@code 400 too-many}. A time-series window or a line
     * scan refused so is a {@link DataAccessException} with the server's text, final: not an
     * {@link ObjectNotFoundException}, not the server-busy text, and not repeated over RPC.
     */
    @Test
    public void aCapAnswered413IsTheServersTextAndNotAnRpc() throws Exception {
        CartesianMesh mesh = mesh();
        serveMesh(mesh, "mv1");
        cbit.vcell.simdata.SpatialSelectionVolume selection = new cbit.vcell.simdata.SpatialSelectionVolume(
                new cbit.vcell.geometry.CurveSelectionInfo(new cbit.vcell.geometry.PolyLine(new org.vcell.util.Coordinate[]{
                        mesh.getCoordinateFromVolumeIndex(0), mesh.getCoordinateFromVolumeIndex(3)})), VariableType.VOLUME, mesh);
        for (String slug : List.of("too-large", "request-too-large")) {
            v2.timeSeries = q -> Reply.fail(problem(413, slug));
            SimulationDataV2Facade f = timeSeriesFacade();
            DataAccessException series = assertThrows(DataAccessException.class,
                    () -> f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)));
            DataAccessException scan = assertThrows(DataAccessException.class,
                    () -> f.getLineScan(null, ID, "C", 0.5, selection));
            for (DataAccessException e : List.of(series, scan)) {
                assertFalse(e instanceof ObjectNotFoundException, slug);
                assertFalse(e instanceof ResultsNotAvailableYetException, slug);
                assertTrue(e.getMessage().contains("detail of " + slug), e.getMessage());
                assertFalse(e.getMessage().equals(org.vcell.api.mapping.problem.ProblemMapper.SERVER_BUSY), slug);
            }
        }
        assertEquals(List.of(), rpc.calls, "no RPC fallback");
    }

    /** A contour selection is refused with no RPC call (G5, 2026-12-16; no desktop caller builds one). */
    @Test
    public void contoursAreRefusedWithoutRpc() throws Exception {
        serveMesh(mesh(), "mv1");
        SimulationDataV2Facade f = timeSeriesFacade();
        cbit.vcell.simdata.SpatialSelectionContour contour = new cbit.vcell.simdata.SpatialSelectionContour(
                new cbit.vcell.geometry.CurveSelectionInfo(new cbit.vcell.geometry.PolyLine(new org.vcell.util.Coordinate[]{
                        new org.vcell.util.Coordinate(0, 0, 0), new org.vcell.util.Coordinate(1, 0, 0)})), VariableType.CONTOUR,
                mesh(), new int[]{0, 1});
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.getLineScan(null, ID, "C", 0.5, contour));
        assertEquals(SimulationDataV2Facade.CONTOUR_SELECTION_REFUSED, e.getMessage());
        assertEquals(List.of(), rpc.calls);
        assertEquals(List.of(), v2.requests, "no request at all");
    }

    /** The dataset's info with a volume-region variable R and a membrane-region variable M besides VARIABLES. */
    void serveRegionVariables() {
        List<DatasetVariable> withRegion = new ArrayList<>(VARIABLES);
        withRegion.add(variable("R", VariableKind.VOLUME_REGION, null));
        withRegion.add(variable("M", VariableKind.MEMBRANE_REGION, null));
        v2.info = req -> Reply.ok(new DatasetInfo("123", 2, "123", "rv", true, ResultsFormat.FINITE_VOLUME, TIMES,
                withRegion, new DatasetOutputs(true, false), 2, List.of(0.0, 0.0, 0.0), List.of(3.0, 1.0, 1.0), "um",
                List.of(new MeshSummary("0", MeshKind.CARTESIAN, 0, 2))), INFO_TAG);
    }

    /**
     * G5: statistics of a region variable (v2 computes none) are computed here from its v2 time series, with RPC's
     * arithmetic (VCData.calcSpaceStats): weights the volumes of the volume elements of the same indexes, min and max
     * skip a NaN while the sums and means take it. Nothing goes to RPC. Equality with RPC itself is
     * DesktopDataFacadeEquivalenceTest's.
     */
    @Test
    public void regionVariableStatisticsAreComputedFromV2Values() throws Exception {
        CartesianMesh mesh = mesh();
        serveMesh(mesh, "mv1");
        serveRegionVariables();
        // value 100 * index + time index; index 2 at time index 1 is NaN
        v2.timeSeries = q -> {
            org.vcell.api.dto.data.TimeSeriesQuery query = (org.vcell.api.dto.data.TimeSeriesQuery) q;
            int[] ti = org.vcell.api.mapping.data.TimeSeriesMapper.timeIndexes(query.window());
            List<org.vcell.api.dto.data.TimeSeriesValues> series = new ArrayList<>();
            for (org.vcell.api.dto.data.TimeSeriesRequest r : query.series()) {
                List<Integer> idx = ((org.vcell.api.dto.data.IndexPoints) r.points()).indices();
                List<Double> values = new ArrayList<>();
                for (int p : idx) {
                    for (int t : ti) {
                        values.add(p == 2 && t == 1 ? Double.NaN : 100.0 * p + t);
                    }
                }
                series.add(new org.vcell.api.dto.data.TimeSeriesValues(r.variable(), VariableKind.VOLUME_REGION, idx.size(), values));
            }
            List<Integer> indexes = Arrays.stream(ti).boxed().toList();
            try {
                return Reply.ok(bytes(org.vcell.api.mapping.data.TimeSeriesMapper.toArrow(new org.vcell.api.dto.data.TimeSeries(
                        "0", indexes, indexes.stream().map(TIMES::get).toList(), series), 3)), null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        int[] ix = {0, 2, 3};
        org.vcell.util.document.TSJobResultsSpaceStats s = (org.vcell.util.document.TSJobResultsSpaceStats)
                timeSeriesFacade().getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(
                        new String[]{"R"}, new int[][]{ix}, 0.0, 1, 1.0, true, false, BACKGROUND));
        assertEquals(List.of(), rpc.calls, "no RPC");
        assertEquals(1, v2.timeSeriesQueries.size());
        assertTrue(v2.timeSeriesQueries.get(0) instanceof org.vcell.api.dto.data.TimeSeriesQuery, "R's values, as a time series");
        assertArrayEquals(new double[]{0, 0.5, 1}, s.getTimes());
        double total = 0;
        double[] w = new double[ix.length];
        for (int j = 0; j < ix.length; j++) {
            w[j] = mesh.calculateMeshElementVolumeFromVolumeIndex(ix[j]);
            total += w[j];
        }
        for (int t = 0; t < 3; t++) {
            double[] vals = {t, t == 1 ? Double.NaN : 200 + t, 300 + t};
            double sum = vals[0] + vals[1] + vals[2];
            double wsum = vals[0] * w[0] + vals[1] * w[1] + vals[2] * w[2];
            assertEquals(t, s.getMinimums()[0][t], "min at " + t + ": a NaN skipped, as RPC");
            assertEquals(300 + t, s.getMaximums()[0][t], "max at " + t);
            assertEquals(sum, s.getUnweightedSum()[0][t]);
            assertEquals(sum / 3, s.getUnweightedMean()[0][t]);
            assertEquals(wsum, s.getWeightedSum()[0][t]);
            assertEquals(wsum / total, s.getWeightedMean()[0][t]);
        }
        assertTrue(Double.isNaN(s.getUnweightedSum()[0][1]), "a NaN makes the sum NaN");
        assertEquals(total, s.getTotalSpace()[0]);
    }

    /**
     * G5: a membrane-region variable's statistics are weighed by the areas of the membrane elements of the same
     * indexes; an undefined area leaves the whole answer without weighted statistics, as RPC's.
     */
    @Test
    public void membraneRegionStatisticsAreWeighedByArea() throws Exception {
        CartesianMesh mesh = mesh();
        serveMesh(mesh, "mv1");
        serveRegionVariables();
        serveTimeSeries();
        org.vcell.util.document.TSJobResultsSpaceStats s = (org.vcell.util.document.TSJobResultsSpaceStats)
                timeSeriesFacade().getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(
                        new String[]{"M"}, new int[][]{{0, 1}}, 0.0, 1, 1.0, true, false, BACKGROUND));
        double a0 = mesh.getMembraneElements()[0].getArea();
        double a1 = mesh.getMembraneElements()[1].getArea();
        if (a0 == MembraneElement.AREA_UNDEFINED || a1 == MembraneElement.AREA_UNDEFINED) {
            assertEquals(null, s.getWeightedMean());
        } else {
            assertEquals((0 * a0 + 100 * a1) / (a0 + a1), s.getWeightedMean()[0][0], 1e-12);
            assertEquals(a0 + a1, s.getTotalSpace()[0]);
        }
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Review finding 1: work is counted as the server counts it, the whole field per time even for one point (an indexed
     * read inflates the file anyway), so no window is refused 413 by the server. Counting the point alone (the old
     * estimate, 1 x 3 = 3) would have sent it: the control.
     */
    @Test
    public void onePointIsCountedAsTheWholeFieldAsTheServerCountsIt() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        f.setTimeSeriesWorkForTesting(1L << 25, 23);
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)));
        assertTrue(e.getMessage().contains("reads approx. 24 values"), e.getMessage());
        assertEquals(List.of(), v2.timeSeriesQueries);
        f.setTimeSeriesWorkForTesting(8, 24);
        f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND));
        assertEquals(3, v2.timeSeriesQueries.size(), "a window of 8 values read holds one time of one point");
    }

    /** A 100 x 100 mesh of one compartment, cyt: large enough that a page (1,024 values) is less than a field. */
    static CartesianMesh largeMesh() throws Exception {
        CompartmentSubdomainInfo cyt = new CompartmentSubdomainInfo("cyt", 0);
        SubdomainInfo subdomains = new SubdomainInfo(new CompartmentSubdomainInfo[]{cyt}, new MembraneSubdomainInfo[0]);
        return CartesianMeshFactory.create(new ISize(100, 100, 1), new Origin(0, 0, 0), new Extent(10, 10, 1),
                List.of(new CartesianMeshFactory.VolumeRegion(0, 0, 100.0, "cyt")), List.of(), new int[10_000],
                new MembraneElement[0], new int[0], subdomains);
    }

    /**
     * Design §6.2 as amended 2026-12-17: a time plot of a few points is sized by the pages the server reads around
     * them (its indexed path, TimeSeriesMapper.indexedValuesReadPerTime), not by whole fields: with a window of 10,000
     * values read, three points of a 10,000-element variable over three times are one request (2 x 1,024 values a
     * time). Negative control: before, each time counted the whole field, so the same plot was three requests.
     */
    @Test
    public void aFewPointsOfALargeMeshAreOneWindow() throws Exception {
        serveMesh(largeMesh(), "mv-large");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        f.setTimeSeriesWorkForTesting(10_000, 1L << 30);
        int[] indices = {1, 6, 1};
        org.vcell.util.document.TSJobResultsNoStats r =
                (org.vcell.util.document.TSJobResultsNoStats) f.getTimeSeriesValues(null, ID, points(indices, BACKGROUND));
        assertEquals(1, v2.timeSeriesQueries.size(), "one window: 3 x 2,048 values read");
        assertArrayEquals(new double[]{100, 101, 102}, r.getTimesAndValues(0)[1]);
        // the control: more than 20 % of the elements is read by whole fields (the server's special path), a time a window
        v2.timeSeriesQueries.clear();
        int[] many = new int[2_001];
        for (int i = 0; i < many.length; i++) {
            many[i] = i;
        }
        f.setTimeSeriesWorkForTesting(10_000 + 2 * 1024, 1L << 30);
        f.getTimeSeriesValues(null, ID, points(many, BACKGROUND));
        assertEquals(3, v2.timeSeriesQueries.size(), "a window per time for 2,001 of 10,000 elements");
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Windows also hold at most {@code WINDOW_TIME_FILES} saved-time files (dev, 2026-12-17: a file not read before
     * takes 25-35 ms, so a window of a few points over thousands of times would outlast the 30 s storage timeout
     * cold). With two files a window, three times of one series are two requests.
     */
    @Test
    public void aWindowHoldsAtMostItsFiles() throws Exception {
        serveMesh(largeMesh(), "mv-large");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        f.setTimeSeriesFilesForTesting(2);
        org.vcell.util.document.TSJobResultsNoStats r =
                (org.vcell.util.document.TSJobResultsNoStats) f.getTimeSeriesValues(null, ID, points(new int[]{7}, BACKGROUND));
        assertEquals(2, v2.timeSeriesQueries.size(), "times 0-1, then time 2");
        assertArrayEquals(new double[]{700, 701, 702}, r.getTimesAndValues(0)[1]);
        assertEquals(512, SimulationDataV2Facade.WINDOW_TIME_FILES);
    }

    /**
     * Where the facade counts pages but the server reads by whole fields (its path decided by its own predicate), the
     * first window answers 413 too-large: the job is then sent again in windows sized by whole fields, and answered.
     * The fake server refuses any window of more than one time.
     */
    @Test
    public void aFirstWindowRefused413IsSentAgainByWholeFields() throws Exception {
        serveMesh(largeMesh(), "mv-large");
        serveTimeSeries();
        java.util.function.Function<Object, Reply> serve = v2.timeSeries;
        v2.timeSeries = q -> {
            org.vcell.api.dto.data.TimeSeriesQuery query = (org.vcell.api.dto.data.TimeSeriesQuery) q;
            return query.window().toTimeIndex() > query.window().fromTimeIndex()
                    ? Reply.fail(problem(413, "too-large")) : serve.apply(q);
        };
        SimulationDataV2Facade f = timeSeriesFacade();
        f.setTimeSeriesWorkForTesting(10_000, 1L << 30);
        org.vcell.util.document.TSJobResultsNoStats r =
                (org.vcell.util.document.TSJobResultsNoStats) f.getTimeSeriesValues(null, ID, points(new int[]{1, 6}, BACKGROUND));
        assertEquals(4, v2.timeSeriesQueries.size(), "the refused window, then a window per time");
        assertArrayEquals(new double[]{100, 101, 102}, r.getTimesAndValues(0)[1]);
        assertArrayEquals(new double[]{600, 601, 602}, r.getTimesAndValues(0)[2]);
        // a second 413 (a single time too large) is the failure it was
        v2.timeSeries = q -> Reply.fail(problem(413, "too-large"));
        v2.timeSeriesQueries.clear();
        assertThrows(DataAccessException.class, () -> f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)));
        assertEquals(2, v2.timeSeriesQueries.size(), "the paged window, then the first whole-field window");
    }

    /** 1,501 saved times, at 0, 1, ..., 1,500 s, served by the fake server for a large mesh. */
    static final List<Double> LONG_RUN = java.util.stream.IntStream.rangeClosed(0, 1_500).mapToObj(i -> (double) i)
            .toList();

    /**
     * Serves {@link #LONG_RUN} as the server would under a saved-time cap of {@code maxTimes} (time-series design §5.2):
     * a window of more saved times is {@code 413 too-large} with the cap as {@code maxTimes}.
     */
    private void serveLongRunCappedAt(int maxTimes) throws Exception {
        serveMesh(largeMesh(), "mv-large");
        v2.info = req -> Reply.ok(info(ResultsFormat.FINITE_VOLUME, LONG_RUN, MeshKind.CARTESIAN), INFO_TAG);
        serveTimeSeries(LONG_RUN);
        java.util.function.Function<Object, Reply> serve = v2.timeSeries;
        v2.timeSeries = q -> org.vcell.api.mapping.data.TimeSeriesMapper.timeIndexes(
                ((org.vcell.api.dto.data.TimeSeriesQuery) q).window()).length > maxTimes
                ? Reply.fail(tooManyTimes(maxTimes)) : serve.apply(q);
    }

    private static int timesOf(Object query) {
        return org.vcell.api.mapping.data.TimeSeriesMapper.timeIndexes(
                ((org.vcell.api.dto.data.TimeSeriesQuery) query).window()).length;
    }

    /**
     * The server's saved-time cap (512 by default; decided 2026-12-18) is never met by the facade's windows, which hold at
     * most WINDOW_TIME_FILES (512) saved-time files: a point over 1,501 saved times is three windows (512, 512, 477),
     * none refused; the same plot every 10th time is 151 saved times, one window.
     */
    @Test
    public void windowsNeverHoldMoreSavedTimesThanTheServersCap() throws Exception {
        serveLongRunCappedAt(512);
        SimulationDataV2Facade f = timeSeriesFacade();
        org.vcell.util.document.TSJobResultsNoStats r = (org.vcell.util.document.TSJobResultsNoStats)
                f.getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C"},
                        new int[][]{{7}}, null, 0.0, 1, 1_500.0, BACKGROUND));
        assertEquals(List.of(512, 512, 477), v2.timeSeriesQueries.stream().map(q -> timesOf(q)).toList());
        assertEquals(1_501, r.getTimesAndValues(0)[1].length);
        assertEquals(700 + 1_500, r.getTimesAndValues(0)[1][1_500]);
        v2.timeSeriesQueries.clear();
        r = (org.vcell.util.document.TSJobResultsNoStats) f.getTimeSeriesValues(null, ID,
                new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C"}, new int[][]{{7}}, null, 0.0, 10,
                        1_500.0, BACKGROUND));
        assertEquals(List.of(151), v2.timeSeriesQueries.stream().map(q -> timesOf(q)).toList(), "every 10th time");
        assertEquals(700 + 1_500, r.getTimesAndValues(0)[1][150]);
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * A server whose cap is below the facade's windows (a site's lower time-series.max-times) answers the first window
     * 413 with its maxTimes: the job is sent again in windows of at most that many, not by whole fields and not to RPC.
     * Negative control: a 413 that carries maxTimes but does not shrink the window is the failure it was, after that
     * one request, not a loop.
     */
    @Test
    public void aSavedTimeCap413IsSentAgainInWindowsOfItsMaxTimes() throws Exception {
        serveLongRunCappedAt(100);
        SimulationDataV2Facade f = timeSeriesFacade();
        org.vcell.util.document.TSJobResultsNoStats r = (org.vcell.util.document.TSJobResultsNoStats)
                f.getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C"},
                        new int[][]{{7}}, null, 0.0, 1, 1_500.0, BACKGROUND));
        List<Integer> sent = v2.timeSeriesQueries.stream().map(q -> timesOf(q)).toList();
        assertEquals(512, sent.get(0), "the first window, refused");
        assertEquals(1 + 16, sent.size(), "then 1,501 saved times in windows of at most 100: " + sent);
        assertTrue(sent.subList(1, sent.size()).stream().allMatch(t -> t <= 100), sent.toString());
        for (int t = 0; t <= 1_500; t++) {
            assertEquals(700 + t, r.getTimesAndValues(0)[1][t], "time " + t);
        }
        assertEquals(List.of(), rpc.calls);
        // the control: maxTimes no smaller than the window refused is not followed again
        v2.timeSeries = q -> Reply.fail(tooManyTimes(512));
        v2.timeSeriesQueries.clear();
        assertThrows(DataAccessException.class, () -> f.getTimeSeriesValues(null, ID,
                new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C"}, new int[][]{{7}}, null, 0.0, 1, 1_500.0,
                        BACKGROUND)));
        assertEquals(1, v2.timeSeriesQueries.size(), "the first window only: a saved-time 413 is not a whole-field one");
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * Review of the saved-time cap, finding 3: while pods with different caps serve one job (a config roll), a later
     * window can be the first refused. The job restarts in windows of the returned cap, every time once in the answer.
     */
    @Test
    public void aSavedTimeCap413OnALaterWindowRestartsTheJob() throws Exception {
        serveLongRunCappedAt(512);
        java.util.function.Function<Object, Reply> serve = v2.timeSeries;
        java.util.concurrent.atomic.AtomicInteger requests = new java.util.concurrent.atomic.AtomicInteger();
        v2.timeSeries = q -> requests.incrementAndGet() > 1 && timesOf(q) > 100 ? Reply.fail(tooManyTimes(100))
                : serve.apply(q);
        SimulationDataV2Facade f = timeSeriesFacade();
        org.vcell.util.document.TSJobResultsNoStats r = (org.vcell.util.document.TSJobResultsNoStats)
                f.getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C"},
                        new int[][]{{7}}, null, 0.0, 1, 1_500.0, BACKGROUND));
        List<Integer> sent = v2.timeSeriesQueries.stream().map(q -> timesOf(q)).toList();
        assertEquals(List.of(512, 512), sent.subList(0, 2), "the first window answered, the second refused");
        assertEquals(2 + 16, sent.size(), sent.toString());
        assertEquals(1_501, r.getTimesAndValues(0)[1].length);
        for (int t = 0; t <= 1_500; t++) {
            assertEquals(700 + t, r.getTimesAndValues(0)[1][t], "time " + t);
        }
        assertEquals(List.of(), rpc.calls);
    }

    /** Review finding 2: a cancel during a request (the thread interrupted) is a cancel, not a failure. */
    @Test
    public void aCancelDuringARequestIsACancel() throws Exception {
        serveMesh(mesh(), "mv1");
        SimulationDataV2Facade f = timeSeriesFacade();
        v2.timeSeries = q -> {
            Thread.currentThread().interrupt();   // as SimulationDataClient.send leaves it on InterruptedException
            return Reply.fail(new ApiException(new InterruptedException()));
        };
        try {
            assertThrows(org.vcell.util.UserCancelException.class,
                    () -> f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)));
        } finally {
            Thread.interrupted();
        }
        v2.timeSeries = q -> Reply.fail(new ApiException(500, "broken"));   // the control: not interrupted, a failure
        assertThrows(DataAccessException.class, () -> f.getTimeSeriesValues(null, ID, points(new int[]{1}, BACKGROUND)));
    }

    /**
     * Review finding 3, then option A (lead architect, 2026-12-16): a kymograph of a volume-region variable across a
     * membrane is read from v2 with its crossings dropped, the region values unadjusted (RPC's adjustment there is an
     * index-confusion artefact); no RPC call. The same series with crossings all -1 sends none either (v2 refuses
     * crossings on a region variable whatever their values) and answers the same. Crossings on a membrane variable,
     * which no desktop selection makes, are still refused, with no RPC call.
     */
    @Test
    public void crossingsOnARegionVariableAreDroppedAndItsValuesReadFromV2() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        List<DatasetVariable> withRegion = new ArrayList<>(VARIABLES);
        withRegion.add(variable("R", VariableKind.VOLUME_REGION, null));
        withRegion.add(variable("Mb", VariableKind.MEMBRANE, null));
        v2.info = req -> Reply.ok(new DatasetInfo("123", 2, "123", "rv", true, ResultsFormat.FINITE_VOLUME, TIMES,
                withRegion, new DatasetOutputs(true, false), 2, List.of(0.0, 0.0, 0.0), List.of(3.0, 1.0, 1.0), "um",
                List.of(new MeshSummary("0", MeshKind.CARTESIAN, 0, 2))), INFO_TAG);
        SimulationDataV2Facade f = timeSeriesFacade();
        org.vcell.util.document.TSJobResultsNoStats crossed = (org.vcell.util.document.TSJobResultsNoStats)
                f.getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"R"},
                        new int[][]{{0, 1}}, new int[][]{{-1, 0}}, 0.0, 1, 1.0, BACKGROUND));
        // the fake answers 100 * index + time index: region 0 then region 1, at times 0, 0.5, 1
        assertArrayEquals(new double[][]{{0.0, 0.5, 1.0}, {0, 1, 2}, {100, 101, 102}}, crossed.getTimesAndValues(0));
        org.vcell.api.dto.data.TimeSeriesQuery sent = (org.vcell.api.dto.data.TimeSeriesQuery) v2.timeSeriesQueries.get(0);
        assertNull(((org.vcell.api.dto.data.IndexPoints) sent.series().get(0).points()).crossingMembraneIndices(),
                "no crossings sent");
        org.vcell.util.document.TSJobResultsNoStats plain = (org.vcell.util.document.TSJobResultsNoStats)
                f.getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"R"},
                        new int[][]{{0, 1}}, new int[][]{{-1, -1}}, 0.0, 1, 1.0, BACKGROUND));
        assertArrayEquals(crossed.getTimesAndValues(0), plain.getTimesAndValues(0), "control: as without a crossing");
        org.vcell.api.dto.data.TimeSeriesQuery sentPlain =
                (org.vcell.api.dto.data.TimeSeriesQuery) v2.timeSeriesQueries.get(v2.timeSeriesQueries.size() - 1);
        assertNull(((org.vcell.api.dto.data.IndexPoints) sentPlain.series().get(0).points()).crossingMembraneIndices(),
                "no crossings sent, even all -1");
        DataAccessException membrane = assertThrows(DataAccessException.class, () -> f.getTimeSeriesValues(null, ID,
                new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"Mb"}, new int[][]{{0, 1}},
                        new int[][]{{-1, 0}}, 0.0, 1, 1.0, BACKGROUND)));
        assertEquals(SimulationDataV2Facade.refusedCrossings(SimulationDataV2Facade.KYMOGRAPH, "Mb",
                VariableKind.MEMBRANE), membrane.getMessage());
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * G5: more series than one query carries is split over several queries, joined in the request's order; at the cap,
     * one query (the control). Nothing goes to RPC.
     */
    @Test
    public void moreSeriesThanOneQueryCarriesAreSplit() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        int cap = org.vcell.api.mapping.data.TimeSeriesMapper.MAX_SERIES;
        for (int n : new int[]{cap, 2 * cap + 1}) {
            v2.timeSeriesQueries.clear();
            String[] names = new String[n];
            int[][] indices = new int[n][];
            java.util.Arrays.fill(names, "C");
            for (int v = 0; v < n; v++) {
                indices[v] = new int[]{v % 8};
            }
            org.vcell.util.document.TSJobResultsNoStats r = (org.vcell.util.document.TSJobResultsNoStats)
                    f.getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(names, indices, null,
                            0.0, 1, 1.0, BACKGROUND));
            assertEquals(n == cap ? 1 : 3, v2.timeSeriesQueries.size(), n + " series");
            for (Object q : v2.timeSeriesQueries) {
                assertTrue(((org.vcell.api.dto.data.TimeSeriesQuery) q).series().size() <= cap);
            }
            for (int v = 0; v < n; v++) {
                assertArrayEquals(new double[]{100.0 * (v % 8), 100.0 * (v % 8) + 1, 100.0 * (v % 8) + 2},
                        r.getTimesAndValues(v)[1], "series " + v);
            }
        }
        assertEquals(List.of(), rpc.calls);
    }

    /**
     * G5: a series of more points than one query carries, or more bytes, is split over several queries and joined in
     * point order; a series with crossings goes alone (v2 takes crossings in a one-series query).
     */
    @Test
    public void morePointsThanOneQueryCarriesAreSplit() throws Exception {
        serveMesh(mesh(), "mv1");
        serveTimeSeries();
        SimulationDataV2Facade f = timeSeriesFacade();
        f.setTimeSeriesWorkForTesting(1L << 25, 1L << 40);
        int max = org.vcell.api.mapping.data.TimeSeriesMapper.MAX_POINTS;
        int[] many = java.util.stream.IntStream.range(0, max + 3).map(i -> i % 8).toArray();
        org.vcell.util.document.TSJobResultsNoStats r = (org.vcell.util.document.TSJobResultsNoStats)
                f.getTimeSeriesValues(null, ID, points(many, BACKGROUND));
        // two series of C in one query: the point cap is per series
        assertEquals(1, v2.timeSeriesQueries.size());
        assertEquals(List.of(max, 3), ((org.vcell.api.dto.data.TimeSeriesQuery) v2.timeSeriesQueries.get(0)).series()
                .stream().map(x -> ((org.vcell.api.dto.data.IndexPoints) x.points()).indices().size()).toList());
        for (int p = 0; p < many.length; p += 4099) {
            assertEquals(100.0 * many[p] + 2, r.getTimesAndValues(0)[p + 1][2], "point " + p);
        }
        assertEquals(100.0 * many[many.length - 1], r.getTimesAndValues(0)[many.length][0]);
        // bytes: 60,000 eight-digit indexes are over the query's byte budget though under the point cap
        v2.timeSeriesQueries.clear();
        int[] wide = java.util.stream.IntStream.range(0, 60_000).map(i -> 10_000_000 + i).toArray();
        f.getTimeSeriesValues(null, ID, points(wide, BACKGROUND));
        assertEquals(2, v2.timeSeriesQueries.size(), "bytes over the budget");
        // crossings: the series with them alone, the other in its own query
        v2.timeSeriesQueries.clear();
        f.getTimeSeriesValues(null, ID, new org.vcell.util.document.TimeSeriesJobSpec(new String[]{"C", "C"},
                new int[][]{{0, 1}, {1, 2}}, new int[][]{{-1, 0}, null}, 0.0, 1, 1.0, BACKGROUND));
        assertEquals(2, v2.timeSeriesQueries.size(), "a series with crossings goes alone");
        assertEquals(List.of(), rpc.calls);
    }
}
