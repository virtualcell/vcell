package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.LangevinTrajectoryMapper;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.api.UsersResourceApi;
import org.vcell.restclient.model.UserIdentityJSONSafe;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

import cbit.vcell.math.FunctionColumnDescription;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;
import cbit.vcell.util.ColumnDescription;

/**
 * Dev soak of the thin-v2 non-spatial results (docs/api-v2-nonspatial-results-design.md §7.3) and 3D viewer data
 * (docs/api-v2-3d-viewer-data-design.md §9 step 9, §9.1) against their RPC counterparts. For each dataset it reads each
 * v2 endpoint and its RPC counterpart {@code REPS} times, one request at a time (paced to about 2 starts a second; a
 * batch's parallel table reads start together), and records wall time to a usable Java object (deserialization and
 * mapping included; pacing excluded), bytes on the wire (RPC: the reply body; v2: the gzip body), and v2's identity
 * bytes once. It asserts equality on the live data. Server time is not measured here: read v2's {@code RequestLogLine}
 * {@code event.duration} and the data service's {@code rpcServiceTime} from Loki for the run's window.
 *
 * <p><b>Identity.</b> With {@code VCELL_API_TOKEN} (an Auth0 access token of a user linked to a VCell account) v2 is
 * read signed in and RPC is called as that user (the token is exchanged for the legacy RPC token, as the desktop does);
 * every RPC counterpart is then measured. Without it v2 is read anonymously (public data only) and RPC as the shared
 * guest account (the token is fetched at run time from {@code POST /api/v1/users/guestBearerToken}, as "Login as
 * Guest" desktops do), whose RPC allowlist ({@code RpcRestlet.vcellguestAllowed}) holds only D5, D6 and D25: the other
 * counterparts are then measured on v2 alone. No credential is stored here or written anywhere.
 *
 * <p><b>RPC D21 and D22 write VTU files into the results' storage directory</b> the first time a time index is viewed
 * (design §2); they are called only with {@code VCELL_SOAK_RPC_VTU=1}. v2 writes into its scratch directory only.
 *
 * <p><b>Skipped unless {@code VCELL_LIVE_SOAK_TEST} is set (or {@code -Dvcell.soak.live=true})</b>, and tagged
 * {@code live-service}, so no CI group runs it. From the repository root (JDK 17):
 * <pre>
 *   VCELL_LIVE_SOAK_TEST=1 VCELL_API_BASE_URL=https://vcell-dev.cam.uchc.edu \
 *   [VCELL_API_TOKEN='&lt;Auth0 access token&gt;'] [VCELL_SOAK_RPC_VTU=1] VCELL_SOAK_REPS=20 \
 *   VCELL_SOAK_ITEMS='ode:17178819:7:eungdamr:2267588:S,chombo:113755016:0:DCResasco:14570623:S' \
 *   mvn test -pl vcell-apiclient -am -Dtest=LiveThinV2SoakMeasurementTest -Dgroups=live-service \
 *       -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * {@code VCELL_SOAK_ITEMS} lists {@code kind:simulationKey:job:ownerName:ownerKey[:label]}, kind one of {@code ode},
 * {@code nfsim}, {@code langevin}, {@code chombo}, {@code mb}, {@code fenics} (the owner is needed by RPC to find the
 * results). The tables are printed on the console after each dataset, then every read ("RAW" lines).
 *
 * <p><b>FEniCSx</b> (design §9 step 9, B1-B4 against D9-D12; the bundle endpoints the desktop's
 * {@code DataServerBundleStore} reads through {@code SimulationDataV2Facade} with
 * {@code -Dvcell.desktop.dataV2.viewerData=true}). FEniCSx results are private until a public one exists, so this mode
 * needs {@code VCELL_API_TOKEN}. {@code VCELL_SOAK_FENICS_SIM} (default {@value #DEFAULT_FENICS_SIM}, a 3D moving-mesh
 * FEniCSx run of the lead architect's) and {@code VCELL_SOAK_FENICS_JOB} (default 0) add the item
 * {@code fenics:<sim>:<job>:<caller>} when {@code VCELL_SOAK_ITEMS} is unset, or append it when
 * {@code VCELL_SOAK_FENICS_SIM} is set explicitly; {@code VCELL_SOAK_FENICS_OWNER=name:key} names another owner than the
 * caller. Per dataset: D9 of the manifest and of the largest domain mesh, D12 of the manifest, the meshes and the
 * arrays' {@code .zarray} read to the end in prefixes, D11 of one domain's arrays at three vertices over every row of
 * the first segment, and D10 (moving segments only) at 64 points over every row of the first moving segment; each RPC
 * and v2 answer compared. A "read" of D10-D12 is every request until the prefixes cover the ask, as the desktop's
 * store loops.
 *
 * <p><b>Listing one's FEniCSx results</b> ({@code VCELL_SOAK_LIST_FENICS=1}, with {@code VCELL_API_TOKEN}): no v1 or
 * v2 endpoint lists a user's simulations by solver. This mode composes one: the caller's own BioModels and MathModels
 * ({@code GET /api/v1/bioModel/summaries} and {@code /api/v1/mathModel/summaries}, {@code includePublicAndShared=false}),
 * then for each of their simulations job 0's {@code GET …/fenics-bundle/file?path=.zattrs} (one request each, paced):
 * {@code 200} is a FEniCSx bundle (its manifest's status and row count printed), {@code 400 unsupported-format} is not,
 * {@code 404} has no results. It prints the list and measures nothing.
 */
@Tag("live-service")
public class LiveThinV2SoakMeasurementTest {

    /** The default FEniCSx dataset: a 3D moving-mesh FEniCSx run (private: it needs its owner's token). */
    static final String DEFAULT_FENICS_SIM = "326268289";

    static String env(String n, String d) {
        String v = System.getenv(n);
        return v == null || v.isBlank() ? d : v.trim();
    }

    // ------------------------------------------------------------------ pacing
    static final Object PACE = new Object();
    static long nextStart = 0;
    static final long GAP_NANOS = 500_000_000L;
    /** HTTP time of the current timed read (the rest is decoding and mapping). */
    static final ThreadLocal<Long> NET = ThreadLocal.withInitial(() -> 0L);
    static final ThreadLocal<Boolean> INSIDE = ThreadLocal.withInitial(() -> false);

    /** Waits until {@code n} request starts are allowed (one per 500 ms on average). */
    static void pace(int n) throws InterruptedException {
        if (INSIDE.get()) return;   // a timed read paced itself before its timer started
        long wait;
        synchronized (PACE) {
            long now = System.nanoTime();
            long start = Math.max(now, nextStart);
            nextStart = start + n * GAP_NANOS;
            wait = start - now;
        }
        if (wait > 0) Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
    }

    // ------------------------------------------------------------------ series
    static final class Series {
        final String dataset, cls, item, path;
        final List<Long> nanos = new ArrayList<>();
        final List<Long> bytes = new ArrayList<>();
        final List<Long> net = new ArrayList<>();
        int refusals = 0;
        String note = "";

        Series(String dataset, String cls, String item, String path) {
            this.dataset = dataset;
            this.cls = cls;
            this.item = item;
            this.path = path;
        }

        static long pct(List<Long> sorted, double p) {
            if (sorted.isEmpty()) return -1;
            return sorted.get((int) (p < 0.5 ? Math.floor(p * (sorted.size() - 1)) : Math.ceil(p * (sorted.size() - 1))));
        }

        /** p50 and p95 over every read but the first ("warm"); the first separately. */
        String row() {
            List<Long> warm = new ArrayList<>(nanos.subList(Math.min(1, nanos.size()), nanos.size()));
            warm.sort(null);
            List<Long> b = new ArrayList<>(bytes);
            b.sort(null);
            return String.format(Locale.ROOT, "| %s | %s | %s | %s | %d | %.1f | %.1f | %.1f | %,d | %d | %s |", dataset, cls, item, path,
                    nanos.size(), nanos.isEmpty() ? -1 : nanos.get(0) / 1e6, pct(warm, 0.5) / 1e6, pct(warm, 0.95) / 1e6,
                    b.isEmpty() ? -1 : b.get(b.size() / 2), refusals, note);
        }

        /** Every read, for the record. */
        String raw() {
            StringBuilder s = new StringBuilder(dataset + "|" + item + "|" + path + " ms:");
            for (long n : nanos) s.append(String.format(Locale.ROOT, " %.1f", n / 1e6));
            s.append(" bytes:");
            for (long n : bytes) s.append(' ').append(n);
            s.append(" http-ms:");
            for (long n : net) s.append(String.format(Locale.ROOT, " %.1f", n / 1e6));
            return s.toString();
        }
    }

    // ------------------------------------------------------------------ v2
    /** v2 over one kept-alive {@code HttpClient}, built as the desktop's session client builds it. */
    static final class V2 {
        final HttpClient http;
        final String base;
        final String bearer;   // null: anonymous

        V2(String base, String bearer) {
            this.base = base;
            this.bearer = bearer;
            this.http = org.vcell.restclient.CustomApiClientCode.createHttpClientBuilder(false)
                    .connectTimeout(Duration.ofSeconds(20)).build();
        }

        record Body(byte[] decoded, long wireBytes, int status, String retryAfter) {
        }

        Body get(String path, String accept, boolean gzip) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(150))
                    .header("Accept", accept);
            if (gzip) b.header("Accept-Encoding", "gzip");
            if (bearer != null) b.header("Authorization", "Bearer " + bearer);
            HttpResponse<byte[]> r = http.send(b.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            byte[] raw = r.body();
            byte[] dec = raw;
            if (r.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")) {
                try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(raw))) {
                    dec = in.readAllBytes();
                }
            }
            return new Body(dec, raw.length, r.statusCode(), r.headers().firstValue("Retry-After").orElse(null));
        }

        /** A POST of a JSON body (B2-B4). */
        Body post(String path, String accept, Object jsonBody, boolean gzip) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(150))
                    .header("Accept", accept).header("Content-Type", "application/json");
            if (gzip) b.header("Accept-Encoding", "gzip");
            if (bearer != null) b.header("Authorization", "Bearer " + bearer);
            HttpResponse<byte[]> r = http.send(b.POST(HttpRequest.BodyPublishers.ofByteArray(WireJson.MAPPER.writeValueAsBytes(jsonBody)))
                    .build(), HttpResponse.BodyHandlers.ofByteArray());
            byte[] raw = r.body();
            byte[] dec = raw;
            if (r.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip")) {
                try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(raw))) {
                    dec = in.readAllBytes();
                }
            }
            return new Body(dec, raw.length, r.statusCode(), r.headers().firstValue("Retry-After").orElse(null));
        }
    }

    /** A paced v2 POST; a refused one (429/503) waited out and retried. */
    static Body2 v2post(V2 v2, Series s, String path, String accept, Object body) throws Exception {
        for (int attempt = 0; ; attempt++) {
            pace(1);
            long n0 = System.nanoTime();
            V2.Body b = v2.post(path, accept, body, true);
            NET.set(NET.get() + System.nanoTime() - n0);
            if ((b.status() == 429 || b.status() == 503) && attempt < 4) {
                if (s != null) s.refusals++;
                long ra = b.retryAfter() == null ? 2 : Long.parseLong(b.retryAfter().trim());
                Thread.sleep(Math.min(ra, 30) * 1000L);
                continue;
            }
            if (b.status() != 200) {
                throw new IllegalStateException("POST " + path + " answered " + b.status() + ": "
                        + new String(b.decoded(), 0, Math.min(400, b.decoded().length), StandardCharsets.UTF_8));
            }
            return new Body2(b.decoded(), b.wireBytes());
        }
    }

    record Body2(byte[] decoded, long wireBytes) {
    }

    /** A v2 read: paced; a refused read (429/503) is waited out and retried (counted in the series, not timed apart). */
    static Body2 v2read(V2 v2, Series s, String path, String accept, boolean gzip) throws Exception {
        for (int attempt = 0; ; attempt++) {
            pace(1);
            long n0 = System.nanoTime();
            V2.Body b = v2.get(path, accept, gzip);
            NET.set(NET.get() + System.nanoTime() - n0);
            if ((b.status() == 429 || b.status() == 503) && attempt < 4) {
                if (s != null) s.refusals++;
                long ra = b.retryAfter() == null ? 2 : Long.parseLong(b.retryAfter().trim());
                Thread.sleep(Math.min(ra, 30) * 1000L);
                continue;
            }
            if (b.status() != 200) {
                throw new IllegalStateException("GET " + path + " answered " + b.status() + ": "
                        + new String(b.decoded(), 0, Math.min(400, b.decoded().length), StandardCharsets.UTF_8));
            }
            return new Body2(b.decoded(), b.wireBytes());
        }
    }

    // ------------------------------------------------------------------ RPC
    /** RPC as the desktop sends it ({@code VCellApiClient.sendRpcMessage}), with the reply body's size. */
    static final class Rpc {
        final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
        final String url;
        final String token;
        final User user;

        Rpc(String base, String token, User user) {
            this.url = base + "/api/v0/rpc";
            this.token = token;
            this.user = user;
        }

        record Reply(Object value, long bytes) {
        }

        Reply call(String method, Object[] args) throws Exception {
            pace(1);
            long n0 = System.nanoTime();
            VCellApiRpcRequest request = new VCellApiRpcRequest(user.getName(), VCellApiRpcBody.RpcDestination.DataRequestQueue,
                    method, args);
            byte[] body = DTOModelTransformerV0.toCompressedSerialized(new VCellApiRpcBody(
                    VCellApiRpcBody.RpcDestination.DataRequestQueue, request, true, 120_000, null, null));
            HttpRequest r = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(150))
                    .header("Content-Type", "application/octet-stream").header("username", user.getName())
                    .header("destination", VCellApiRpcBody.RpcDestination.DataRequestQueue.name()).header("method", method)
                    .header("returnRequired", "true").header("timeoutMS", "120000").header("compressed", "zip")
                    .header("class", VCellApiRpcBody.class.getCanonicalName()).header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            HttpResponse<byte[]> response = http.send(r, HttpResponse.BodyHandlers.ofByteArray());
            NET.set(NET.get() + System.nanoTime() - n0);
            if (response.statusCode() != 200) {
                throw new IllegalStateException("RPC " + method + " answered " + response.statusCode() + ": "
                        + new String(response.body(), 0, Math.min(400, response.body().length), StandardCharsets.UTF_8));
            }
            Serializable value = VCellApiClient.fromCompressedSerialized(response.body());
            if (value instanceof Exception e) {
                throw e;
            }
            return new Reply(value, response.body().length);
        }
    }

    @FunctionalInterface
    interface Read<T> {
        T read(long[] bytes) throws Exception;
    }

    static <T> T measure(Series s, Read<T> read) throws Exception {
        return measure(s, 1, read);
    }

    /** Paces the read's {@code requests} starts first, then times the read alone. */
    static <T> T measure(Series s, int requests, Read<T> read) throws Exception {
        long[] bytes = {0};
        pace(requests);
        INSIDE.set(true);
        NET.set(0L);
        long t0 = System.nanoTime();
        T v;
        try {
            v = read.read(bytes);
        } finally {
            INSIDE.set(false);
        }
        s.nanos.add(System.nanoTime() - t0);
        s.net.add(NET.get());
        s.bytes.add(bytes[0]);
        return v;
    }

    /** An RPC read inside {@link #measure}. */
    static <T> Read<T> rpcRead(Rpc rpc, String method, Object... args) {
        return bytes -> {
            Rpc.Reply rep = rpc.call(method, args);
            bytes[0] = rep.bytes();
            @SuppressWarnings("unchecked") T v = (T) rep.value();
            return v;
        };
    }

    // ------------------------------------------------------------------ equality
    static String odeDescribe(ODESimData d) {
        StringBuilder s = new StringBuilder("rows=" + d.getRowCount() + " cols=" + d.getColumnDescriptionsCount()
                + " data=" + d.getDataColumnCount() + "\n");
        for (int i = 0; i < d.getColumnDescriptionsCount(); i++) {
            ColumnDescription c = d.getColumnDescriptions(i);
            s.append(c.getClass().getSimpleName()).append(' ').append(c.getName()).append(" | ").append(c.getDisplayName())
                    .append(" | ").append(c.getParameterName());
            if (c instanceof FunctionColumnDescription f) {
                s.append(" = ").append(f.getExpression() == null ? null : f.getExpression().infix());
            }
            s.append('\n');
        }
        return s.toString();
    }

    /** Null when the tables are equal: columns, functions' infix, and every data value bit-equal. */
    static String odeEqual(ODESimData rpc, ODESimData v2) {
        if (rpc == null || v2 == null) return rpc == v2 ? null : "one side has no table (RPC " + rpc + ", v2 " + v2 + ")";
        String a = odeDescribe(rpc), b = odeDescribe(v2);
        if (!a.equals(b)) return "columns differ:\nRPC " + a.substring(0, Math.min(a.length(), 600)) + "\nv2 " + b.substring(0, Math.min(b.length(), 600));
        for (int r = 0; r < rpc.getRowCount(); r++) {
            double[] x = rpc.getRow(r), y = v2.getRow(r);
            int n = Math.min(rpc.getDataColumnCount(), Math.min(x.length, y.length));
            for (int c = 0; c < n; c++) {
                if (Double.doubleToRawLongBits(x[c]) != Double.doubleToRawLongBits(y[c])) {
                    return "row " + r + " col " + c + ": RPC " + x[c] + " v2 " + y[c];
                }
            }
        }
        return null;
    }

    static ODESimData batchTable(LangevinBatchResultSet b, NonSpatialTableId t) {
        return switch (t) {
            case MEAN -> b.getOdeSimDataAvg();
            case MIN -> b.getOdeSimDataMin();
            case MAX -> b.getOdeSimDataMax();
            case STD_DEV -> b.getOdeSimDataStd();
            case CLUSTER_COUNTS -> b.getOdeSimDataClusterCounts();
            case CLUSTER_MEAN -> b.getOdeSimDataClusterMean();
            case CLUSTER_OVERALL -> b.getOdeSimDataClusterOverall();
            default -> throw new IllegalArgumentException("not a batch table: " + t);
        };
    }

    static String bitDiff(double[] a, double[] b) {
        if (a.length != b.length) return "length " + a.length + " vs " + b.length;
        for (int i = 0; i < a.length; i++) {
            if (Double.doubleToRawLongBits(a[i]) != Double.doubleToRawLongBits(b[i])) return "element " + i + ": RPC " + a[i] + " v2 " + b[i];
        }
        return null;
    }

    static String vtuDiff(VtuFileContainer a, VtuFileContainer b) {
        if (a.getVtuMeshes().size() != b.getVtuMeshes().size()) return a.getVtuMeshes().size() + " vs " + b.getVtuMeshes().size() + " domains";
        for (int i = 0; i < a.getVtuMeshes().size(); i++) {
            VtuFileContainer.VtuMesh x = a.getVtuMeshes().get(i), y = b.getVtuMeshes().get(i);
            if (!x.domainName.equals(y.domainName) || Double.compare(x.time, y.time) != 0 || !Arrays.equals(x.vtuMeshContents, y.vtuMeshContents)) {
                return "domain " + i + " (" + x.domainName + "): names, times or VTU bytes differ";
            }
        }
        return null;
    }

    static byte[] serialized(Object o) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(o);
        }
        return bos.toByteArray();
    }

    /** The first path where two object graphs differ (non-static, non-transient fields, arrays element-wise), or null. */
    static String deepDiff(Object a, Object b, String path, java.util.IdentityHashMap<Object, Object> seen, int depth) throws Exception {
        if (a == b) return null;
        if (a == null || b == null) return path + " (" + a + " vs " + b + ")";
        if (a.getClass() != b.getClass()) return path + " class " + a.getClass() + " vs " + b.getClass();
        Class<?> c = a.getClass();
        if (c == Double.class) return Double.doubleToRawLongBits((Double) a) == Double.doubleToRawLongBits((Double) b) ? null : path + " " + a + " vs " + b;
        if (a instanceof Number || a instanceof String || a instanceof Boolean || a instanceof Character || c.isEnum()) {
            return a.equals(b) ? null : path + " " + a + " vs " + b;
        }
        if (seen.put(a, b) != null || depth > 60) return null;
        if (c.isArray()) {
            int n = java.lang.reflect.Array.getLength(a);
            if (n != java.lang.reflect.Array.getLength(b)) return path + " length " + n + " vs " + java.lang.reflect.Array.getLength(b);
            for (int i = 0; i < n; i++) {
                String d = deepDiff(java.lang.reflect.Array.get(a, i), java.lang.reflect.Array.get(b, i), path + "[" + i + "]", seen, depth + 1);
                if (d != null) return d;
            }
            return null;
        }
        if (a instanceof java.util.Collection<?> ca) {
            List<?> la = new ArrayList<>(ca), lb = new ArrayList<>((java.util.Collection<?>) b);
            if (la.size() != lb.size()) return path + " size " + la.size() + " vs " + lb.size();
            for (int i = 0; i < la.size(); i++) {
                String d = deepDiff(la.get(i), lb.get(i), path + "[" + i + "]", seen, depth + 1);
                if (d != null) return d;
            }
            return null;
        }
        if (a instanceof Map<?, ?> ma) {
            Map<?, ?> mb = (Map<?, ?>) b;
            if (ma.size() != mb.size()) return path + " size " + ma.size() + " vs " + mb.size();
            for (Map.Entry<?, ?> e : ma.entrySet()) {
                if (!mb.containsKey(e.getKey())) return path + " key " + e.getKey() + " missing";
                String d = deepDiff(e.getValue(), mb.get(e.getKey()), path + "{" + e.getKey() + "}", seen, depth + 1);
                if (d != null) return d;
            }
            return null;
        }
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                int m = f.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(m) || java.lang.reflect.Modifier.isTransient(m)) continue;
                try {
                    f.setAccessible(true);
                } catch (RuntimeException e) {
                    continue;
                }
                String d = deepDiff(f.get(a), f.get(b), path + "." + f.getName(), seen, depth + 1);
                if (d != null) return d;
            }
        }
        return null;
    }

    static String eq(String diff, String what) {
        return diff == null ? "EQUAL (" + what + ")" : "DIFFERENT: " + diff;
    }

    static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ identity
    record Identity(String v2Bearer, Rpc rpc, boolean signedIn) {
    }

    /** Signed in with {@code VCELL_API_TOKEN}, else the shared guest account for RPC and anonymous v2. */
    static Identity identity(String base) throws Exception {
        String token = env("VCELL_API_TOKEN", null);
        if (token != null) {
            ApiClient client = new org.vcell.restclient.SharedHttpClientApiClient();
            client.setHttpClientBuilder(org.vcell.restclient.CustomApiClientCode.createHttpClientBuilder(false));
            client.updateBaseUri(base);
            client.setRequestInterceptor(request -> request.header("Authorization", "Bearer " + token));
            client.setObjectMapper(new org.vcell.restclient.CustomObjectMapper());
            UserIdentityJSONSafe id = new UsersResourceApi(client).getMappedUser();
            User user = new User(id.getUserName(), new KeyValue(id.getId().toBigInteger().toString()));
            return new Identity(token, new Rpc(base, new UsersResourceApi(client).getLegacyApiToken().getToken(), user), true);
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
        HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(base + "/api/v1/users/guestBearerToken"))
                .timeout(Duration.ofSeconds(60)).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) fail("guest token: " + r.statusCode());
        Map<?, ?> g = WireJson.MAPPER.readValue(r.body(), Map.class);
        User guest = new User(String.valueOf(g.get("userId")), new KeyValue(String.valueOf(g.get("userKey"))));
        return new Identity(null, new Rpc(base, String.valueOf(g.get("token")), guest), false);
    }

    // ------------------------------------------------------------------ the run
    @Test
    public void soak() throws Exception {
        Assumptions.assumeTrue(System.getenv("VCELL_LIVE_SOAK_TEST") != null || Boolean.getBoolean("vcell.soak.live"),
                "live soak skipped: set VCELL_LIVE_SOAK_TEST=1 or -Dvcell.soak.live=true (see the class comment)");
        assertTrue(ArrowStream.available(), "this JVM lacks --add-opens=java.base/java.nio=ALL-UNNAMED");
        String base = env("VCELL_API_BASE_URL", "https://vcell-dev.cam.uchc.edu");
        int reps = Integer.parseInt(env("VCELL_SOAK_REPS", "20"));
        String items = env("VCELL_SOAK_ITEMS", null);
        boolean rpcVtu = env("VCELL_SOAK_RPC_VTU", null) != null;
        Identity who = identity(base);
        Rpc rpc = who.rpc();
        User user = rpc.user;
        V2 v2 = new V2(base, who.v2Bearer());
        if (env("VCELL_SOAK_LIST_FENICS", null) != null) {
            if (!who.signedIn()) fail("VCELL_SOAK_LIST_FENICS lists the caller's own simulations: set VCELL_API_TOKEN");
            listFenics(base, who.v2Bearer(), v2);
            return;
        }
        String fenicsSim = env("VCELL_SOAK_FENICS_SIM", null);
        if (items == null || fenicsSim != null) {
            if (!who.signedIn()) {
                fail("set VCELL_SOAK_ITEMS (kind:simulationKey:job:ownerName:ownerKey[:label],...), or VCELL_API_TOKEN for "
                        + "the default FEniCSx dataset " + DEFAULT_FENICS_SIM + " (private)");
            }
            String owner = env("VCELL_SOAK_FENICS_OWNER", user.getName() + ":" + user.getID());
            String fenics = "fenics:" + (fenicsSim == null ? DEFAULT_FENICS_SIM : fenicsSim) + ":"
                    + env("VCELL_SOAK_FENICS_JOB", "0") + ":" + owner + ":FEniCSx";
            items = items == null ? fenics : items + "," + fenics;
        }
        String arrow = ArrowStream.MEDIA_TYPE;
        String json = "application/json";
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        System.out.println("identity: " + (who.signedIn() ? "signed in as " + user.getName() : "guest RPC, anonymous v2")
                + (rpcVtu ? "; RPC D21/D22 on" : ""));

        List<Series> table = new ArrayList<>();
        List<String> results = new ArrayList<>();
        for (String entry : items.split(",")) {
            if (entry.isBlank()) continue;
            String[] p = entry.trim().split(":");
            String kind = p[0], key = p[1];
            int job = Integer.parseInt(p[2]);
            String cls = p.length > 5 ? p[5] : "";
            User owner = new User(p[3], new KeyValue(p[4]));
            VCSimulationDataIdentifier id = new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue(key), owner), job);
            String ds = key + ":" + job;
            String jobPath = "/api/v2/data/simulations/" + key + "/jobs/" + job;
            System.out.println("=== " + kind + " " + ds + " " + cls + " " + java.time.Instant.now());
            try {
                if (kind.equals("fenics")) {
                    fenics(rpc, user, who.signedIn(), v2, id, ds, cls, jobPath, reps, table, results);
                    System.out.println(render(table, results, base, reps));
                    continue;
                }
                DatasetInfo info = WireJson.MAPPER.readValue(v2read(v2, null, jobPath + "/info", json, true).decoded(), DatasetInfo.class);
                switch (kind) {
                    case "ode" -> {
                        Series r = new Series(ds, cls, "D6 tables/values", "RPC");
                        Series g = new Series(ds, cls, "D6 tables/values", "v2 gzip");
                        ODESimData rpcAns = null, v2Ans = null;
                        for (int i = 0; i < reps; i++) {
                            rpcAns = measure(r, rpcRead(rpc, "getODEData", user, id));
                            v2Ans = measure(g, bytes -> {
                                Body2 b = v2read(v2, g, jobPath + "/tables/values", arrow, true);
                                bytes[0] = b.wireBytes();
                                return NonSpatialTableMapper.toODESimData(NonSpatialTableMapper.fromArrow(new ByteArrayInputStream(b.decoded())), id);
                            });
                        }
                        Body2 plain = v2read(v2, null, jobPath + "/tables/values", arrow, false);
                        g.note = "identity " + String.format(Locale.ROOT, "%,d", plain.wireBytes()) + " B; " + v2Ans.getRowCount() + "x" + v2Ans.getDataColumnCount()
                                + " (+" + (v2Ans.getColumnDescriptionsCount() - v2Ans.getDataColumnCount()) + " fn)";
                        results.add(ds + " D6: " + eq(odeEqual(rpcAns, v2Ans), "columns, functions' infix, every data value bit-equal"));
                        table.add(r);
                        table.add(g);
                    }
                    case "nfsim" -> {
                        Series r = new Series(ds, cls, "D25 nfsim-species", "RPC");
                        Series g = new Series(ds, cls, "D25 nfsim-species", "v2 gzip");
                        NFSimMolecularConfigurations rpcAns = null, v2Ans = null;
                        for (int i = 0; i < reps; i++) {
                            rpcAns = measure(r, rpcRead(rpc, "getNFSimMolecularConfigurations", user, id));
                            v2Ans = measure(g, bytes -> {
                                Body2 b = v2read(v2, g, jobPath + "/nfsim-species", json, true);
                                bytes[0] = b.wireBytes();
                                return NfsimSpeciesMapper.toMolecularConfigurations(WireJson.MAPPER.readValue(b.decoded(), NfsimSpecies.class));
                            });
                        }
                        Map<String, Integer> a = rpcAns.getMolecularConfigurations(), b = v2Ans.getMolecularConfigurations();
                        boolean same = a.equals(b) && new ArrayList<>(a.keySet()).equals(new ArrayList<>(b.keySet()));
                        Body2 plain = v2read(v2, null, jobPath + "/nfsim-species", json, false);
                        g.note = "identity " + String.format(Locale.ROOT, "%,d", plain.wireBytes()) + " B; " + b.size() + " species";
                        results.add(ds + " D25: " + eq(same ? null : a.size() + " vs " + b.size() + " entries, or another order", a.size() + " entries, same order"));
                        table.add(r);
                        table.add(g);
                    }
                    case "langevin" -> langevin(rpc, user, who.signedIn(), v2, id, info, ds, cls, jobPath, reps, table, results);
                    case "chombo", "mb" -> vtu(kind.equals("chombo"), rpc, user, who.signedIn(), rpcVtu, none, v2, id, info, ds, cls,
                            jobPath, reps, table, results);
                    default -> throw new IllegalArgumentException("unknown kind " + kind);
                }
            } catch (Throwable t) {
                results.add(ds + " " + kind + ": FAILED " + t);
                t.printStackTrace(System.out);
            }
            // print as we go, so a stopped run keeps what it measured
            System.out.println(render(table, results, base, reps));
        }
        System.out.println("FINAL\n" + render(table, results, base, reps));
        for (Series s : table) System.out.println("RAW " + s.raw());
    }

    /** D7 (the batch tables, read in parallel as NS-2's facade reads them) and D8 (trajectory and site ids). */
    static void langevin(Rpc rpc, User user, boolean signedIn, V2 v2, VCSimulationDataIdentifier id, DatasetInfo info,
                         String ds, String cls, String jobPath, int reps, List<Series> table, List<String> results) throws Exception {
        String arrow = ArrowStream.MEDIA_TYPE;
        List<NonSpatialTableId> present = info.outputs().tables().stream().filter(t -> t != NonSpatialTableId.VALUES).toList();
        Series r = new Series(ds, cls, "D7 batch (" + present.size() + " tables)", "RPC");
        Series g = new Series(ds, cls, "D7 batch (" + present.size() + " tables, parallel)", "v2 gzip");
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, present.size()));
        LangevinBatchResultSet rpcAns = null;
        List<ODESimData> v2Ans = null;
        try {
            for (int i = 0; i < reps; i++) {
                if (signedIn) rpcAns = measure(r, rpcRead(rpc, "getLangevinBatchResultSet", user, id));
                v2Ans = measure(g, present.size(), bytes -> {
                    List<Future<Body2>> fs = new ArrayList<>();
                    for (NonSpatialTableId t : present) {
                        Callable<Body2> c = () -> {
                            V2.Body bb = v2.get(jobPath + "/tables/" + t.value(), arrow, true);
                            if (bb.status() != 200) throw new IllegalStateException("table " + t.value() + " answered " + bb.status());
                            return new Body2(bb.decoded(), bb.wireBytes());
                        };
                        fs.add(pool.submit(c));
                    }
                    List<ODESimData> out = new ArrayList<>();
                    for (Future<Body2> f : fs) {
                        Body2 b = f.get();
                        bytes[0] += b.wireBytes();
                        out.add(NonSpatialTableMapper.toODESimData(NonSpatialTableMapper.fromArrow(new ByteArrayInputStream(b.decoded())), id));
                    }
                    return out;
                });
            }
        } finally {
            pool.shutdown();
        }
        if (signedIn) {
            table.add(r);
            String diff = null;
            for (int i = 0; i < present.size() && diff == null; i++) {
                String d = odeEqual(batchTable(rpcAns, present.get(i)), v2Ans.get(i));
                if (d != null) diff = present.get(i).value() + ": " + d;
            }
            results.add(ds + " D7: " + eq(diff, present.size() + " tables, each as D6"));
        }
        table.add(g);
        if (info.outputs().langevinTrajectory()) {
            boolean ids = info.outputs().langevinSiteIds();
            Series rt = new Series(ds, cls, "D8 langevin-trajectory", "RPC");
            Series t = new Series(ds, cls, "D8 langevin-trajectory" + (ids ? " + site-ids" : ""), "v2 gzip");
            Object rpcTr = null, v2Tr = null;
            for (int i = 0; i < reps; i++) {
                if (signedIn) rpcTr = measure(rt, rpcRead(rpc, "getLangevinTrajectory", user, id));
                v2Tr = measure(t, ids ? 2 : 1, bytes -> {
                    Body2 tr = v2read(v2, t, jobPath + "/langevin-trajectory", "text/plain", true);
                    bytes[0] = tr.wireBytes();
                    InputStream siteIds = null;
                    if (ids) {
                        Body2 si = v2read(v2, t, jobPath + "/langevin-trajectory/site-ids", "text/csv", true);
                        bytes[0] += si.wireBytes();
                        siteIds = new ByteArrayInputStream(si.decoded());
                    }
                    return LangevinTrajectoryMapper.toTrajectory(new ByteArrayInputStream(tr.decoded()), siteIds);
                });
            }
            if (signedIn) {
                table.add(rt);
                results.add(ds + " D8: " + eq(deepDiff(rpcTr, v2Tr, "trajectory", new java.util.IdentityHashMap<>(), 0),
                        "header, frames, sites, links and site identities deep-equal"));
            }
            table.add(t);
        }
    }

    /** M1 against D5 (Chombo only), then V1-V3 against D23, D21, D22. */
    static void vtu(boolean chombo, Rpc rpc, User user, boolean signedIn, boolean rpcVtu, OutputContext none, V2 v2,
                    VCSimulationDataIdentifier id, DatasetInfo info, String ds, String cls, String jobPath, int reps,
                    List<Series> table, List<String> results) throws Exception {
        String arrow = ArrowStream.MEDIA_TYPE;
        String json = "application/json";
        if (chombo) {
            // M1 against D5 (Chombo getMesh), both to a usable CartesianMeshChombo
            Series r = new Series(ds, cls, "D5 Chombo mesh / chombo-file", "RPC");
            Series g = new Series(ds, cls, "D5 Chombo mesh / chombo-file", "v2 gzip");
            CartesianMesh rpcMesh = null, v2Mesh = null;
            for (int i = 0; i < reps; i++) {
                rpcMesh = measure(r, rpcRead(rpc, "getMesh", user, id));
                v2Mesh = measure(g, bytes -> {
                    Body2 b = v2read(v2, g, jobPath + "/meshes/0/chombo-file", "application/x-hdf5", true);
                    bytes[0] = b.wireBytes();
                    File f = File.createTempFile("soak", ".mesh.hdf5");
                    try {
                        Files.write(f.toPath(), b.decoded());
                        return CartesianMeshChombo.readMeshFile(f);
                    } finally {
                        f.delete();
                    }
                });
            }
            boolean same = Arrays.equals(serialized(rpcMesh), serialized(v2Mesh));
            String diff = same ? null : deepDiff(rpcMesh, v2Mesh, "mesh", new java.util.IdentityHashMap<>(), 0);
            results.add(ds + " D5/M1: " + (same ? "EQUAL (Java-serialized CartesianMeshChombo byte-identical)"
                    : eq(diff, "every non-transient field deep-equal")));
            table.add(r);
            table.add(g);
        }
        // V1 against D23 (no storage writes)
        Series rv = new Series(ds, cls, "D23 vtu/variables", "RPC");
        Series sv = new Series(ds, cls, "D23 vtu/variables", "v2 gzip");
        VtuVarInfo[] vars = null, rpcVars = null;
        for (int i = 0; i < reps; i++) {
            if (signedIn) rpcVars = measure(rv, rpcRead(rpc, "getVtuVarInfos", user, none, id));
            vars = measure(sv, bytes -> {
                Body2 b = v2read(v2, sv, jobPath + "/vtu/variables", json, true);
                bytes[0] = b.wireBytes();
                return VtuMapper.fromDto(WireJson.MAPPER.readValue(b.decoded(), VtuVariables.class));
            });
        }
        sv.note = vars.length + " variables";
        if (signedIn) {
            table.add(rv);
            results.add(ds + " D23: " + eq(deepDiff(rpcVars, vars, "vars", new java.util.IdentityHashMap<>(), 0), vars.length + " VtuVarInfos deep-equal"));
        }
        table.add(sv);
        boolean rpcWrites = signedIn && rpcVtu;
        int nTimes = info.times().size();
        // V2 against D21: cold = the first read of distinct time indices (MovingBoundary; one mesh for Chombo)
        Series mc = new Series(ds, cls, "D21 vtu/meshes", "v2 gzip cold");
        Series mw = new Series(ds, cls, "D21 vtu/meshes", "v2 gzip warm");
        Series rm = new Series(ds, cls, "D21 vtu/meshes", "RPC (time 0)");
        int coldN = chombo ? 1 : Math.min(reps, Math.max(0, nTimes - 1));
        for (int i = 0; i < coldN; i++) {
            int t = chombo ? 0 : 1 + i;
            measure(mc, bytes -> {
                Body2 b = v2read(v2, mc, jobPath + "/vtu/meshes?timeIndex=" + t, arrow, true);
                bytes[0] = b.wireBytes();
                return VtuMapper.meshesFromArrow(new ByteArrayInputStream(b.decoded()));
            });
        }
        // warm: time 0, primed twice before the measured reads
        for (int i = 0; i < 2; i++) v2read(v2, null, jobPath + "/vtu/meshes?timeIndex=0", arrow, true);
        VtuFileContainer mesh0 = null, rpcMesh0 = null;
        for (int i = 0; i < reps; i++) {
            if (rpcWrites) rpcMesh0 = measure(rm, rpcRead(rpc, "getEmptyVtuMeshFiles", user, id, 0));
            mesh0 = measure(mw, bytes -> {
                Body2 b = v2read(v2, mw, jobPath + "/vtu/meshes?timeIndex=0", arrow, true);
                bytes[0] = b.wireBytes();
                return VtuMapper.meshesFromArrow(new ByteArrayInputStream(b.decoded()));
            });
        }
        long vtuBytes = 0;
        for (VtuFileContainer.VtuMesh m : mesh0.getVtuMeshes()) vtuBytes += m.vtuMeshContents.length;
        mw.note = mesh0.getVtuMeshes().size() + " domain VTU(s), " + String.format(Locale.ROOT, "%,d", vtuBytes) + " B decoded";
        mc.note = chombo ? "first read; Chombo has one mesh (timeIndex 0)" : "time indices 1.." + coldN + ", each read once";
        table.add(mc);
        if (rpcWrites) {
            table.add(rm);
            results.add(ds + " D21: " + eq(vtuDiff(rpcMesh0, mesh0), "time 0, every domain's VTU byte-identical"));
        }
        table.add(mw);
        // V3 against D22: the first stored variable that is not a mesh quantity; cold at distinct time indices
        VtuVarInfo var = null;
        for (VtuVarInfo v : vars) {
            if (v.functionExpression == null && v.domainName != null && !v.bMeshVariable) {
                var = v;
                break;
            }
        }
        if (var == null) return;
        VtuVarInfo theVar = var;
        String q = "/vtu/field-values?variable=" + enc(var.name) + "&domain=" + enc(var.domainName) + "&timeIndex=";
        double fill = VtuMapper.fillFor(info.format());
        Series fc = new Series(ds, cls, "D22 vtu/field-values " + var.name + "@" + var.domainName, "v2 gzip cold");
        Series fw = new Series(ds, cls, "D22 vtu/field-values " + var.name + "@" + var.domainName, "v2 gzip warm");
        Series rf = new Series(ds, cls, "D22 vtu/field-values " + var.name + "@" + var.domainName, "RPC (last time)");
        int start = chombo ? 0 : 1 + coldN;
        int coldF = Math.min(reps, Math.max(0, nTimes - start));
        for (int i = 0; i < coldF; i++) {
            int t = start + i;
            measure(fc, bytes -> {
                Body2 b = v2read(v2, fc, jobPath + q + t, arrow, true);
                bytes[0] = b.wireBytes();
                return VtuMapper.fieldFromArrow(new ByteArrayInputStream(b.decoded()), fill);
            });
        }
        fc.note = chombo ? "time indices 0.." + (coldF - 1) + " (index file already written by meshes)"
                : "time indices " + start + ".." + (start + coldF - 1) + " (mesh not yet in scratch)";
        int tw = nTimes - 1;
        double time = info.times().get(tw);
        for (int i = 0; i < 2; i++) v2read(v2, null, jobPath + q + tw, arrow, true);
        double[] vals = null, rpcVals = null;
        for (int i = 0; i < reps; i++) {
            if (rpcWrites) rpcVals = measure(rf, rpcRead(rpc, "getVtuMeshData", user, none, id, theVar, time));
            vals = measure(fw, bytes -> {
                Body2 b = v2read(v2, fw, jobPath + q + tw, arrow, true);
                bytes[0] = b.wireBytes();
                return VtuMapper.fieldFromArrow(new ByteArrayInputStream(b.decoded()), fill);
            });
        }
        fw.note = "timeIndex " + tw + ", " + vals.length + " values";
        table.add(fc);
        if (rpcWrites) {
            table.add(rf);
            results.add(ds + " D22: " + eq(bitDiff(rpcVals, vals), vals.length + " values bit-equal"));
        }
        table.add(fw);
    }

    // ------------------------------------------------------------------ FEniCSx bundles (B1-B4 against D9-D12)

    /** The bundle read file by file over v2 B1 (absent: 404, null), to open its manifest. */
    static org.vcell.solver.fenics.BundleStore v2Store(V2 v2, String jobPath) {
        return new org.vcell.solver.fenics.BundleStore() {
            @Override
            public byte[] read(String relativePath) throws java.io.IOException {
                try {
                    pace(1);
                    V2.Body b = v2.get(jobPath + "/fenics-bundle/file?path=" + enc(relativePath), "*/*", true);
                    if (b.status() == 404) return null;
                    if (b.status() != 200) {
                        throw new java.io.IOException(relativePath + ": " + b.status() + " "
                                + new String(b.decoded(), 0, Math.min(300, b.decoded().length), StandardCharsets.UTF_8));
                    }
                    return b.decoded();
                } catch (java.io.IOException e) {
                    throw e;
                } catch (Exception e) {
                    throw new java.io.IOException(e);
                }
            }

            @Override
            public String describe() {
                return "v2 " + jobPath;
            }
        };
    }

    static String fileDiff(byte[][] a, byte[][] b) {
        if (a.length != b.length) return a.length + " vs " + b.length + " files";
        for (int i = 0; i < a.length; i++) {
            if (!Arrays.equals(a[i], b[i])) return "file " + i + " differs";
        }
        return null;
    }

    static int[] range(int n) {
        return java.util.stream.IntStream.range(0, n).toArray();
    }

    /** D9 (manifest, largest mesh), D12, D11, D10 (moving segments) against B1-B4, each read as the desktop's store loops. */
    static void fenics(Rpc rpc, User user, boolean signedIn, V2 v2, VCSimulationDataIdentifier id, String ds, String cls,
                       String jobPath, int reps, List<Series> table, List<String> results) throws Exception {
        String arrow = ArrowStream.MEDIA_TYPE;
        String json = "application/json";
        org.vcell.solver.fenics.FenicsBundle bundle = org.vcell.solver.fenics.FenicsBundle.open(v2Store(v2, jobPath));
        org.vcell.solver.fenics.FenicsBundle.Segment s0 = bundle.getSegments().get(0);
        List<String> domains = new ArrayList<>();
        for (org.vcell.solver.fenics.FenicsBundle.Variable v : bundle.getVariables()) {
            if (!domains.contains(v.domain())) domains.add(v.domain());
        }
        System.out.println(ds + ": FEniCSx bundle, status " + bundle.getStatus() + ", " + bundle.getTimes().size() + " rows, "
                + bundle.getSegments().size() + " segment(s), moving " + bundle.isMoving() + ", domains " + domains
                + ", " + bundle.getVariables().size() + " variables");
        // the largest domain mesh of the first segment
        String bigMesh = null;
        int bigPoints = -1;
        for (String d : domains) {
            org.vcell.solver.fenics.FenicsBundle.Domain dom = bundle.domain(d);
            if (dom.numPoints() > bigPoints) {
                bigPoints = dom.numPoints();
                bigMesh = s0.prefix() + dom.mesh();
            }
        }
        // D9 / B1
        for (String path : List.of(".zattrs", bigMesh)) {
            Series r = new Series(ds, cls, "D9 fenics-bundle/file " + path, "RPC");
            Series g = new Series(ds, cls, "D9 fenics-bundle/file " + path, "v2 gzip");
            byte[] rpcAns = null, v2Ans = null;
            for (int i = 0; i < reps; i++) {
                if (signedIn) rpcAns = measure(r, rpcRead(rpc, "getFenicsBundleFile", user, id, path));
                v2Ans = measure(g, bytes -> {
                    Body2 b = v2read(v2, g, jobPath + "/fenics-bundle/file?path=" + enc(path), "*/*", true);
                    bytes[0] = b.wireBytes();
                    return b.decoded();
                });
            }
            g.note = String.format(Locale.ROOT, "%,d", v2Ans.length) + " B decoded";
            if (signedIn) {
                table.add(r);
                results.add(ds + " D9 " + path + ": " + eq(Arrays.equals(rpcAns, v2Ans) ? null : "bytes differ", v2Ans.length + " bytes identical"));
            }
            table.add(g);
        }
        // D12 / B2: the manifest, every domain mesh of every segment, every array's .zarray; read to the end
        List<String> paths = new ArrayList<>(List.of(".zattrs"));
        for (org.vcell.solver.fenics.FenicsBundle.Segment sg : bundle.getSegments()) {
            for (String d : domains) paths.add(sg.prefix() + bundle.domain(d).mesh());
            for (org.vcell.solver.fenics.FenicsBundle.Variable v : bundle.getVariables()) paths.add(sg.prefix() + v.path() + "/.zarray");
        }
        List<String> asked = paths.subList(0, Math.min(paths.size(), 256));
        Series rf = new Series(ds, cls, "D12 fenics-bundle/files (" + asked.size() + " paths, prefixes)", "RPC");
        Series gf = new Series(ds, cls, "D12 fenics-bundle/files (" + asked.size() + " paths, prefixes)", "v2 gzip Arrow");
        byte[][] rpcFiles = null, v2Files = null;
        int[] v2Calls = {0};
        for (int i = 0; i < reps; i++) {
            if (signedIn) rpcFiles = measure(rf, bytes -> {
                List<byte[]> all = new ArrayList<>();
                while (all.size() < asked.size()) {
                    Rpc.Reply rep = rpc.call("getFenicsBundleFiles", new Object[]{user, id,
                            asked.subList(all.size(), asked.size()).toArray(new String[0])});
                    bytes[0] += rep.bytes();
                    byte[][] got = (byte[][]) rep.value();
                    if (got.length == 0) throw new IllegalStateException("RPC answered no files");
                    all.addAll(Arrays.asList(got));
                }
                return all.toArray(new byte[0][]);
            });
            v2Calls[0] = 0;
            v2Files = measure(gf, bytes -> {
                List<byte[]> all = new ArrayList<>();
                while (all.size() < asked.size()) {
                    Body2 b = v2post(v2, gf, jobPath + "/fenics-bundle/files/query", arrow,
                            new org.vcell.api.dto.data.FenicsBundleFilesQuery(new ArrayList<>(asked.subList(all.size(), asked.size()))));
                    bytes[0] += b.wireBytes();
                    v2Calls[0]++;
                    byte[][] got = org.vcell.api.mapping.data.FenicsBundleMapper.filesFromArrow(new ByteArrayInputStream(b.decoded()));
                    if (got.length == 0) throw new IllegalStateException("v2 answered no files");
                    all.addAll(Arrays.asList(got));
                }
                return all.toArray(new byte[0][]);
            });
        }
        gf.note = v2Calls[0] + " request(s) per read";
        if (signedIn) {
            table.add(rf);
            results.add(ds + " D12: " + eq(fileDiff(rpcFiles, v2Files), asked.size() + " files identical"));
        }
        table.add(gf);
        // D11 / B3: one domain's arrays (at most 16) at three vertices, every row of the first segment
        String d0 = null;
        for (String d : domains) {
            if (bundle.domain(d).numPoints() == bigPoints) d0 = d;
        }
        List<String> arrays = new ArrayList<>();
        for (org.vcell.solver.fenics.FenicsBundle.Variable v : bundle.getVariables()) {
            if (v.domain().equals(d0) && arrays.size() < 16) arrays.add(s0.prefix() + v.path());
        }
        int n = bundle.domain(d0).numPoints();
        int[] indices = java.util.stream.IntStream.of(0, n / 2, n - 1).distinct().sorted().toArray();
        int[] rows = range(Math.min(s0.count(), 1000));
        Series rsm = new Series(ds, cls, "D11 samples (" + arrays.size() + " arrays x " + indices.length + " vertices x "
                + rows.length + " rows)", "RPC");
        Series gsm = new Series(ds, cls, rsm.item, "v2 gzip Arrow");
        org.vcell.solver.fenics.FenicsSamples rpcS = null, v2S = null;
        String[] arrayArr = arrays.toArray(new String[0]);
        for (int i = 0; i < reps && rows.length > 0; i++) {
            if (signedIn) rpcS = measure(rsm, bytes -> {
                Rpc.Reply rep = rpc.call("getFenicsBundleSamples", new Object[]{user, id, arrayArr, indices, rows});
                bytes[0] = rep.bytes();
                return (org.vcell.solver.fenics.FenicsSamples) rep.value();
            });
            v2S = measure(gsm, bytes -> {
                Body2 b = v2post(v2, gsm, jobPath + "/fenics-bundle/samples/query", arrow, new org.vcell.api.dto.data.FenicsSamplesQuery(
                        arrays, Arrays.stream(indices).boxed().toList(), Arrays.stream(rows).boxed().toList()));
                bytes[0] = b.wireBytes();
                return org.vcell.api.mapping.data.FenicsBundleMapper.samplesFromArrow(new ByteArrayInputStream(b.decoded()));
            });
        }
        if (v2S != null) {
            gsm.note = v2S.rows.length + " of " + rows.length + " rows answered (one reply; the rest a prefix away)";
            if (signedIn) {
                table.add(rsm);
                results.add(ds + " D11: " + eq(deepDiff(rpcS, v2S, "samples", new java.util.IdentityHashMap<>(), 0),
                        "rows, values and written flags deep-equal"));
            }
            table.add(gsm);
        }
        // D10 / B4: the first moving segment, 64 points at its row-0 vertices, every row of the segment
        org.vcell.solver.fenics.FenicsBundle.Segment moving = bundle.getSegments().stream()
                .filter(sg -> "ale".equals(sg.motion())).findFirst().orElse(null);
        if (moving == null) {
            results.add(ds + " D10: not measured (no moving segment)");
            return;
        }
        int firstRow = 0;
        for (org.vcell.solver.fenics.FenicsBundle.Segment sg : bundle.getSegments()) {
            if (sg == moving) break;
            firstRow += sg.count();
        }
        double[] coords = bundle.coords(d0, firstRow);
        int np = Math.min(64, coords.length / 3);
        double[] points = Arrays.copyOf(coords, 3 * np);
        List<Double> pointList = Arrays.stream(points).boxed().toList();
        String meshPath = moving.prefix() + bundle.domain(d0).mesh();
        String coordsPath = moving.prefix() + d0 + "/_coords";
        List<String> movingArrays = new ArrayList<>();
        for (org.vcell.solver.fenics.FenicsBundle.Variable v : bundle.getVariables()) {
            if (v.domain().equals(d0) && movingArrays.size() < 16) movingArrays.add(moving.prefix() + v.path());
        }
        String[] movingArr = movingArrays.toArray(new String[0]);
        int[] mrows = range(Math.min(moving.count(), 1000));
        Series rl = new Series(ds, cls, "D10 located-samples (" + np + " points x " + mrows.length + " rows, prefixes)", "RPC");
        Series gl = new Series(ds, cls, rl.item, "v2 gzip JSON");
        List<org.vcell.solver.fenics.FenicsLocatedSamples> rpcL = null, v2L = null;
        int[] v2LCalls = {0};
        for (int i = 0; i < reps; i++) {
            if (signedIn) rpcL = measure(rl, bytes -> {
                List<org.vcell.solver.fenics.FenicsLocatedSamples> parts = new ArrayList<>();
                int next = 0;
                while (next < mrows.length) {
                    Rpc.Reply rep = rpc.call("getFenicsBundleLocatedSamples", new Object[]{user, id, meshPath, coordsPath, movingArr,
                            points, true, Arrays.copyOfRange(mrows, next, mrows.length)});
                    bytes[0] += rep.bytes();
                    org.vcell.solver.fenics.FenicsLocatedSamples got = (org.vcell.solver.fenics.FenicsLocatedSamples) rep.value();
                    if (got.rows.length == 0) throw new IllegalStateException("RPC answered no rows");
                    parts.add(got);
                    next += got.rows.length;
                }
                return parts;
            });
            v2LCalls[0] = 0;
            v2L = measure(gl, bytes -> {
                List<org.vcell.solver.fenics.FenicsLocatedSamples> parts = new ArrayList<>();
                int next = 0;
                while (next < mrows.length) {
                    Body2 b = v2post(v2, gl, jobPath + "/fenics-bundle/located-samples/query", json,
                            new org.vcell.api.dto.data.FenicsLocatedSamplesQuery(meshPath, coordsPath, movingArrays, pointList, true,
                                    Arrays.stream(Arrays.copyOfRange(mrows, next, mrows.length)).boxed().toList()));
                    bytes[0] += b.wireBytes();
                    v2LCalls[0]++;
                    org.vcell.solver.fenics.FenicsLocatedSamples got = org.vcell.api.mapping.data.FenicsBundleMapper.locatedFromDto(
                            WireJson.MAPPER.readValue(b.decoded(), org.vcell.api.dto.data.FenicsLocatedSamples.class));
                    if (got.rows.length == 0) throw new IllegalStateException("v2 answered no rows");
                    parts.add(got);
                    next += got.rows.length;
                }
                return parts;
            });
        }
        gl.note = v2LCalls[0] + " request(s) per read";
        if (signedIn) {
            table.add(rl);
            // the prefixes may split differently (v2's JSON budget is smaller, design §5): compare row by row
            String diff = null;
            List<int[]> rpcRows = new ArrayList<>(), v2Rows = new ArrayList<>();
            for (var p : rpcL) rpcRows.add(p.rows);
            for (var p : v2L) v2Rows.add(p.rows);
            if (rpcL.size() == v2L.size()) {
                diff = deepDiff(rpcL, v2L, "located", new java.util.IdentityHashMap<>(), 0);
            } else {
                diff = "split into " + rpcL.size() + " RPC and " + v2L.size() + " v2 replies; compare per row by hand";
            }
            results.add(ds + " D10: " + eq(diff, mrows.length + " rows, cells, vertices, coordinates and values deep-equal"));
        }
        table.add(gl);
    }

    /** The caller's own simulations that have a FEniCSx bundle (job 0), from their model summaries; see the class comment. */
    static void listFenics(String base, String bearer, V2 v2) throws Exception {
        List<String[]> sims = new ArrayList<>();   // key, model, simulation name
        for (String kind : List.of("bioModel", "mathModel")) {
            V2.Body b = v2.get("/api/v1/" + kind + "/summaries?includePublicAndShared=false", "application/json", true);
            if (b.status() != 200) fail(kind + " summaries: " + b.status());
            com.fasterxml.jackson.databind.JsonNode models = WireJson.MAPPER.readTree(b.decoded());
            for (com.fasterxml.jackson.databind.JsonNode m : models) {
                String model = kind + " " + m.path("version").path("name").asText("?");
                com.fasterxml.jackson.databind.JsonNode child = m.has("summary") ? m.get("summary") : m.path("modelInfo");
                List<String> keys = new ArrayList<>(), names = new ArrayList<>();
                flatten(child.path("simKeys"), keys);
                flatten(child.has("simNames") ? child.get("simNames") : child.path("simulationNames"), names);
                for (int i = 0; i < keys.size(); i++) {
                    sims.add(new String[]{keys.get(i), model, i < names.size() ? names.get(i) : "?"});
                }
            }
        }
        System.out.println(sims.size() + " simulations in the caller's own models; probing job 0 of each for a FEniCSx bundle");
        int found = 0;
        for (String[] sim : sims) {
            pace(1);
            V2.Body b = v2.get("/api/v2/data/simulations/" + sim[0] + "/jobs/0/fenics-bundle/file?path=.zattrs", "*/*", true);
            if (b.status() == 200) {
                found++;
                String status = "?";
                try {
                    com.fasterxml.jackson.databind.JsonNode manifest = WireJson.MAPPER.readTree(b.decoded()).path("vcell_fenics");
                    status = manifest.path("status").asText("?") + ", " + manifest.path("times").size() + " rows";
                } catch (Exception ignored) {
                    // printed as unknown
                }
                System.out.println("FENICS " + sim[0] + " | " + sim[1] + " | " + sim[2] + " | " + status);
            }
        }
        System.out.println(found + " FEniCSx results found. Measure one with VCELL_SOAK_FENICS_SIM=<key> [VCELL_SOAK_FENICS_JOB=<job>].");
    }

    static void flatten(com.fasterxml.jackson.databind.JsonNode node, List<String> out) {
        if (node == null || node.isMissingNode() || node.isNull()) return;
        if (node.isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode n : node) flatten(n, out);
        } else if (node.isObject() && node.has("value")) {
            out.add(node.get("value").asText());
        } else {
            out.add(node.asText());
        }
    }

    static String render(List<Series> table, List<String> results, String base, int reps) {
        StringBuilder out = new StringBuilder();
        out.append("\nThin-v2 soak against ").append(base).append(", ").append(reps).append(" reps, ").append(java.time.Instant.now()).append('\n');
        out.append("| dataset | class | item | path | n | first ms | p50 ms | p95 ms | bytes (median) | refusals | note |\n");
        out.append("|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (Series s : table) out.append(s.row()).append('\n');
        out.append("Equality:\n");
        for (String r : results) out.append("  ").append(r).append('\n');
        out.append("budget: v2 p50 and p95 <= RPC's, v2 gzip bytes <= 1.1 x RPC bytes, per size class\n");
        return out.toString();
    }
}
