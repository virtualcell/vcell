package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.Serializable;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.api.UsersResourceApi;
import org.vcell.restclient.model.UserIdentityJSONSafe;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;

/**
 * FM §7.4 item 1 and DM §6.4: the desktop's results reads both ways against a live site, measured and compared. For each
 * simulation of a sample (public simulations with spatial results: the largest meshes of step 1's counts, plus typical
 * ones), it reads the mesh, one volume field and one membrane field (a stored variable each, at the last saved time)
 * over RPC ({@code POST /api/v0/rpc}, as the desktop did) and over v2 through the desktop's facade
 * ({@link SimulationDataV2Facade}, with and without {@code Accept-Encoding: gzip}), {@code REPS} times each, and records
 * per read the bytes on the wire (RPC: the response body; v2: the bodies of the requests that read, compressed if they
 * were) and the wall time to a usable {@code CartesianMesh} / {@code double[]} (deserialization included). Each v2 read
 * uses a fresh facade (no client cache; its {@code info} read first and not timed), so the numbers are transfer and
 * decoding, not cache hits; over the desktop's session client, one {@code HttpClient} whose connections stay open
 * between reads (as RPC's do), so they are not new TCP and TLS handshakes either. It also asserts equivalence on the
 * live data: the rebuilt mesh {@code describe}s as RPC's, the fields are bit-identical, {@code info} gives RPC's D1,
 * D2, D3 (as a set) and D14; and it prints the largest {@code times} and {@code variables} counts seen (DM-21).
 *
 * <p>"first" is each item's first read in the run (the server's caches may be warm from earlier runs); p50/p95 are over
 * the other reads. Server time is not measured here: read it from the data service's and vcell-rest's log lines
 * (Loki) for the run's window.
 *
 * <p><b>Skipped unless {@code VCELL_LIVE_DATA_TEST} is set</b> (and tagged {@code live-service}, so no CI group runs it).
 * One command, from the repository root:
 * <pre>
 *   VCELL_LIVE_DATA_TEST=1 VCELL_API_BASE_URL=https://vcell-dev.cam.uchc.edu \
 *   VCELL_API_TOKEN='&lt;Auth0 access token of a user linked to a VCell account&gt;' \
 *   VCELL_LIVE_DATA_SIMS='260475134@ra_mb_jb_jmh/258119600,28136558:0@CMC/2794180' \
 *   mvn test -pl vcell-apiclient -am -Dtest=LiveDesktopDataMeasurementTest -Dgroups=live-service \
 *       -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * {@code VCELL_LIVE_DATA_SIMS} lists {@code simulationKey[:jobIndex][@ownerName/ownerKey]} (job 0 by default; the
 * owner, needed by RPC for another user's simulation, defaults to the caller); {@code VCELL_LIVE_DATA_REPS}
 * sets the repetitions (default 20). The token is needed for RPC (exchanged for the legacy RPC token, as the desktop
 * does); v2 is read with the same token. The results table is printed on the console.
 */
@Tag("live-service")
public class LiveDesktopDataMeasurementTest {

    private static String env(String name, String dflt) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? dflt : v.trim();
    }

    /** One measured read path of one item. */
    static final class Series {
        final String dataset;
        final String item;
        final String path;
        final List<Long> nanos = new ArrayList<>();
        final List<Long> bytes = new ArrayList<>();

        Series(String dataset, String item, String path) {
            this.dataset = dataset;
            this.item = item;
            this.path = path;
        }

        static double ms(long nanos) {
            return nanos / 1e6;
        }

        String row() {
            List<Long> warm = new ArrayList<>(nanos.subList(Math.min(1, nanos.size()), nanos.size()));
            warm.sort(null);
            long p50 = warm.isEmpty() ? 0 : warm.get((int) Math.floor(0.5 * (warm.size() - 1)));
            long p95 = warm.isEmpty() ? 0 : warm.get((int) Math.ceil(0.95 * (warm.size() - 1)));
            long medianBytes = bytes.isEmpty() ? 0 : bytes.stream().sorted().toList().get(bytes.size() / 2);
            return String.format(Locale.ROOT, "| %s | %s | %s | %.1f | %.1f | %.1f | %,d |", dataset, item, path,
                    nanos.isEmpty() ? 0 : ms(nanos.get(0)), ms(p50), ms(p95), medianBytes);
        }
    }

    /** RPC as the desktop sends it ({@code VCellApiClient.sendRpcMessage}), with the response body's size. */
    static final class Rpc {
        final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
        final String url;
        final String legacyToken;
        final User user;

        Rpc(String baseUrl, String legacyToken, User user) {
            this.url = baseUrl + "/api/v0/rpc";
            this.legacyToken = legacyToken;
            this.user = user;
        }

        Object call(String method, Object[] args, AtomicLong bytes) throws Exception {
            VCellApiRpcRequest request = new VCellApiRpcRequest(user.getName(), VCellApiRpcBody.RpcDestination.DataRequestQueue,
                    method, args);
            byte[] body = DTOModelTransformerV0.toCompressedSerialized(new VCellApiRpcBody(
                    VCellApiRpcBody.RpcDestination.DataRequestQueue, request, true, 120_000, null, null));
            HttpRequest r = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(150))
                    .header("Content-Type", "application/octet-stream").header("username", user.getName())
                    .header("destination", VCellApiRpcBody.RpcDestination.DataRequestQueue.name()).header("method", method)
                    .header("returnRequired", "true").header("timeoutMS", "120000").header("compressed", "zip")
                    .header("class", VCellApiRpcBody.class.getCanonicalName()).header("Authorization", "Bearer " + legacyToken)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            HttpResponse<byte[]> response = http.send(r, HttpResponse.BodyHandlers.ofByteArray());
            bytes.addAndGet(response.body().length);
            if (response.statusCode() != 200) {
                throw new IllegalStateException("RPC " + method + " answered " + response.statusCode() + ": "
                        + new String(response.body(), java.nio.charset.StandardCharsets.UTF_8));
            }
            Serializable value = VCellApiClient.fromCompressedSerialized(response.body());
            if (value instanceof Exception e) {
                throw e;
            }
            return value;
        }
    }

    /** A v2 client counting the bytes of every answer. */
    static SimulationDataClient counting(SimulationDataClient c, AtomicLong bytes) {
        return new SimulationDataClient() {
            private <T> Answer<T> n(Answer<T> a) {
                bytes.addAndGet(a.wireBytes());
                return a;
            }

            @Override
            public Answer<DatasetInfo> getDatasetInfo(String s, int j, String i) throws ApiException {
                return n(c.getDatasetInfo(s, j, i));
            }

            @Override
            public Answer<Mesh> getMesh(String s, int j, String m, String i) throws ApiException {
                return n(c.getMesh(s, j, m, i));
            }

            @Override
            public <T> Answer<T> getMeshVolumeElements(String s, int j, String m, Decoder<T> d) throws ApiException {
                return n(c.getMeshVolumeElements(s, j, m, d));
            }

            @Override
            public <T> Answer<T> getMeshMembraneElements(String s, int j, String m, List<String> cols, Decoder<T> d) throws ApiException {
                return n(c.getMeshMembraneElements(s, j, m, cols, d));
            }

            @Override
            public <T> Answer<T> getFieldValues(String s, int j, String v, int t, String i, Decoder<T> d) throws ApiException {
                return n(c.getFieldValues(s, j, v, t, i, d));
            }

            @Override
            public <T> Answer<T> queryFieldValues(String s, int j, FieldValuesQuery q, Decoder<T> d) throws ApiException {
                return n(c.queryFieldValues(s, j, q, d));
            }

            @Override
            public <T> Answer<T> getParticles(String s, int j, int t, Decoder<T> d) throws ApiException {
                return n(c.getParticles(s, j, t, d));
            }

            @Override
            public Answer<DatasetInfo> getFieldDataInfo(String fd, String i) throws ApiException {
                return n(c.getFieldDataInfo(fd, i));
            }

            @Override
            public Answer<Mesh> getFieldDataMesh(String fd, String m, String i) throws ApiException {
                return n(c.getFieldDataMesh(fd, m, i));
            }

            @Override
            public <T> Answer<T> getFieldDataMeshVolumeElements(String fd, String m, Decoder<T> d) throws ApiException {
                return n(c.getFieldDataMeshVolumeElements(fd, m, d));
            }

            @Override
            public <T> Answer<T> getFieldDataMeshMembraneElements(String fd, String m, List<String> cols, Decoder<T> d)
                    throws ApiException {
                return n(c.getFieldDataMeshMembraneElements(fd, m, cols, d));
            }

            @Override
            public <T> Answer<T> getFieldDataFieldValues(String fd, String v, int t, String i, Decoder<T> d) throws ApiException {
                return n(c.getFieldDataFieldValues(fd, v, t, i, d));
            }

            @Override
            public <T> Answer<T> queryFieldDataFieldValues(String fd, FieldValuesQuery q, Decoder<T> d) throws ApiException {
                return n(c.queryFieldDataFieldValues(fd, q, d));
            }
        };
    }

    /** Fails the RPC side if called: a facade under measurement must not reach it. */
    static final SimulationDataV2Facade.Legacy NO_RPC = (SimulationDataV2Facade.Legacy) java.lang.reflect.Proxy.newProxyInstance(
            LiveDesktopDataMeasurementTest.class.getClassLoader(), new Class<?>[]{SimulationDataV2Facade.Legacy.class},
            (proxy, m, a) -> {
                throw new AssertionError("the v2 facade called RPC " + m.getName() + " (no v2 endpoint for this dataset?)");
            });

    @FunctionalInterface
    interface Read<T> {
        T read() throws Exception;
    }

    private static <T> T measure(Series s, AtomicLong bytes, Read<T> read) throws Exception {
        bytes.set(0);
        long start = System.nanoTime();
        T value = read.read();
        s.nanos.add(System.nanoTime() - start);
        s.bytes.add(bytes.get());
        return value;
    }

    @Test
    public void theDesktopsResultsReadsOverRpcAndV2() throws Exception {
        Assumptions.assumeTrue(System.getenv("VCELL_LIVE_DATA_TEST") != null,
                "live data measurement skipped: set VCELL_LIVE_DATA_TEST=1 (see the class comment)");
        String baseUrl = env("VCELL_API_BASE_URL", "https://vcell-dev.cam.uchc.edu");
        String token = env("VCELL_API_TOKEN", null);
        String sims = env("VCELL_LIVE_DATA_SIMS", null);
        int reps = Integer.parseInt(env("VCELL_LIVE_DATA_REPS", "20"));
        if (token == null || sims == null) {
            fail("set VCELL_API_TOKEN (an Auth0 access token; RPC needs it) and VCELL_LIVE_DATA_SIMS (simulationKey[:job],...)");
        }
        assertTrue(ArrowStream.available(), "this JVM lacks --add-opens=java.base/java.nio=ALL-UNNAMED");

        // the desktop's session client (VCellApiClient.createDefaultQuarkusClient): its builder, one HttpClient for
        // every call, so connections are kept alive between reads as the desktop keeps them
        ApiClient client = new org.vcell.restclient.SharedHttpClientApiClient();
        client.setHttpClientBuilder(org.vcell.restclient.CustomApiClientCode.createHttpClientBuilder(false));
        client.updateBaseUri(baseUrl);
        client.setRequestInterceptor(request -> request.header("Authorization", "Bearer " + token));
        client.setObjectMapper(new org.vcell.restclient.CustomObjectMapper());
        UserIdentityJSONSafe identity = new UsersResourceApi(client).getMappedUser();
        User user = new User(identity.getUserName(), new KeyValue(identity.getId().toBigInteger().toString()));
        Rpc rpc = new Rpc(baseUrl, new UsersResourceApi(client).getLegacyApiToken().getToken(), user);
        Supplier<SimulationDataClient> gzip = () -> SimulationDataClient.over(t -> withTimeout(client, t), true);
        Supplier<SimulationDataClient> plain = () -> SimulationDataClient.over(t -> withTimeout(client, t), false);

        List<Series> table = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int largestTimes = 0;
        int largestVariables = 0;
        String largestTimesAt = "";
        String largestVariablesAt = "";
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        for (String entry : sims.split(",")) {
            // simulationKey[:job][@ownerName/ownerKey]: RPC finds the results in the OWNER's directory, from the owner
            // on the identifier (as the desktop sends it, from the simulation); v2 resolves the owner on the server
            String[] ownerSplit = entry.trim().split("@", 2);
            String[] parts = ownerSplit[0].split(":");
            String simKey = parts[0];
            int job = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            String dataset = simKey + ":" + job;
            User owner = user;
            if (ownerSplit.length > 1) {
                String[] o = ownerSplit[1].split("/", 2);
                owner = new User(o[0], new KeyValue(o[1]));
            }
            VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(simKey), owner), job);
            try {
                AtomicLong bytes = new AtomicLong();
                // ---- info against D1, D2, D3, D14 (DM §6.4)
                DatasetInfo info = gzip.get().getDatasetInfo(simKey, job, null).body();
                if (info.times().size() > largestTimes) {
                    largestTimes = info.times().size();
                    largestTimesAt = dataset;
                }
                if (info.variables().size() > largestVariables) {
                    largestVariables = info.variables().size();
                    largestVariablesAt = dataset;
                }
                SimulationDataV2Facade metadata = new SimulationDataV2Facade(NO_RPC, gzip.get());
                assertEquals(describe((DataIdentifier[]) rpc.call("getDataIdentifiers", new Object[]{none, user, id}, bytes)),
                        describe(metadata.getDataIdentifiers(none, id)), dataset + ": D1");
                assertEquals(Arrays.toString((double[]) rpc.call("getDataSetTimes", new Object[]{user, id}, bytes)),
                        Arrays.toString(metadata.getDataSetTimes(id)), dataset + ": D2");
                assertEquals(describe((AnnotatedFunction[]) rpc.call("getFunctions", new Object[]{none, user, id}, bytes)),
                        describe(metadata.getFunctions(none, id)), dataset + ": D3");
                assertEquals(rpc.call("getParticleDataExists", new Object[]{user, id}, bytes),
                        metadata.getParticleDataExists(id), dataset + ": D14");

                double last = info.times().get(info.times().size() - 1);
                List<String[]> items = new ArrayList<>();
                if (info.format() != org.vcell.api.dto.data.ResultsFormat.CHOMBO) {
                    items.add(new String[]{"mesh", null});   // a Chombo mesh is M1, measured by LiveThinV2SoakMeasurementTest
                }
                for (VariableKind kind : List.of(VariableKind.VOLUME, VariableKind.MEMBRANE)) {
                    info.variables().stream().filter(v -> !v.function() && v.kind() == kind && !v.hidden()).findFirst()
                            .map(DatasetVariable::name).ifPresent(v -> items.add(new String[]{kind.value() + " " + v, v}));
                }
                for (String[] item : items) {
                    Series overRpc = new Series(dataset, item[0], "RPC");
                    Series overGzip = new Series(dataset, item[0], "v2 gzip");
                    Series overPlain = new Series(dataset, item[0], "v2 identity");
                    Object rpcAnswer = null;
                    Object v2Answer = null;
                    for (int rep = 0; rep < reps; rep++) {
                        for (Series s : List.of(overRpc, overGzip, overPlain)) {
                            if (s == overRpc) {
                                rpcAnswer = measure(s, bytes, () -> item[1] == null
                                        ? rpc.call("getMesh", new Object[]{user, id}, bytes)
                                        : rpc.call("getSimDataBlock", new Object[]{none, user, id, item[1], last}, bytes));
                            } else {
                                SimulationDataV2Facade f = new SimulationDataV2Facade(NO_RPC,
                                        counting(s == overGzip ? gzip.get() : plain.get(), bytes));
                                f.getDataSetTimes(id);   // the description, not timed
                                Object answer = measure(s, bytes, () -> item[1] == null ? f.getMesh(id)
                                        : f.getSimDataBlock(none, id, item[1], last));
                                if (s == overGzip) {
                                    v2Answer = answer;
                                }
                            }
                        }
                    }
                    table.add(overRpc);
                    table.add(overGzip);
                    table.add(overPlain);
                    if (item[1] == null) {
                        if (v2Answer != null && ((CartesianMesh) v2Answer).getClass() == CartesianMesh.class) {
                            assertEquals(CartesianMeshFactory.describe((CartesianMesh) rpcAnswer),
                                    CartesianMeshFactory.describe((CartesianMesh) v2Answer), dataset + ": the mesh");
                        }
                    } else {
                        double[] a = ((SimDataBlock) rpcAnswer).getData();
                        double[] b = ((SimDataBlock) v2Answer).getData();
                        assertEquals(a.length, b.length, dataset + " " + item[0] + ": length");
                        for (int i = 0; i < a.length; i++) {
                            if (Double.doubleToLongBits(a[i]) != Double.doubleToLongBits(b[i])) {
                                fail(dataset + " " + item[0] + ": element " + i + " is " + b[i] + " over v2, " + a[i] + " over RPC");
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                failures.add(dataset + ": " + t);
            }
        }

        StringBuilder out = new StringBuilder();
        out.append("\nDesktop results reads against ").append(baseUrl).append(", ").append(reps)
                .append(" repetitions, ").append(java.time.Instant.now()).append('\n');
        out.append("| dataset | item | path | first ms | p50 ms | p95 ms | bytes (median) |\n");
        out.append("|---|---|---|---|---|---|---|\n");
        for (Series s : table) {
            out.append(s.row()).append('\n');
        }
        out.append("largest times: ").append(largestTimes).append(" (").append(largestTimesAt).append("); largest variables: ")
                .append(largestVariables).append(" (").append(largestVariablesAt).append(")\n");
        out.append("budget (FM §7.4): v2 p50 and p95 <= RPC's, v2 gzip bytes <= 1.1 x RPC bytes, per size class\n");
        System.out.println(out);
        if (!failures.isEmpty()) {
            fail(failures.size() + " dataset(s) failed:\n  " + String.join("\n  ", failures));
        }
    }

    /** As the desktop's {@code VCellApiClient.withReadTimeout}: the shared client, with its own read timeout. */
    private static ApiClient withTimeout(ApiClient base, Duration timeout) {
        return new ApiClient() {
            @Override public HttpClient getHttpClient() { return base.getHttpClient(); }
            @Override public com.fasterxml.jackson.databind.ObjectMapper getObjectMapper() { return base.getObjectMapper(); }
            @Override public String getBaseUri() { return base.getBaseUri(); }
            @Override public java.util.function.Consumer<HttpRequest.Builder> getRequestInterceptor() { return base.getRequestInterceptor(); }
            @Override public Duration getReadTimeout() { return timeout; }
        };
    }

    static List<String> describe(DataIdentifier[] ids) {
        List<String> list = new ArrayList<>();
        for (DataIdentifier d : ids) {
            list.add(d.getName() + " | " + d.getDisplayName() + " | " + d.getVariableType() + " | "
                    + (d.getDomain() == null ? null : d.getDomain().getName()) + " | " + d.isFunction());
        }
        return list;
    }

    static java.util.Set<String> describe(AnnotatedFunction[] functions) {
        java.util.Set<String> set = new java.util.TreeSet<>();
        for (AnnotatedFunction f : functions) {
            set.add(f.getName() + " | " + (f.getExpression() == null ? null : f.getExpression().infix()) + " | "
                    + (f.getDomain() == null ? null : f.getDomain().getName()) + " | " + f.getFunctionType() + " | "
                    + f.getFunctionCatogery());
        }
        return set;
    }
}
