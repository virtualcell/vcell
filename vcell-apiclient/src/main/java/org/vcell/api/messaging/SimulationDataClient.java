package org.vcell.api.messaging;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;

import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamples;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.arrow.ArrowUnavailableException;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;

/**
 * The {@code /api/v2/data} calls the desktop's data facade makes ({@link SimulationDataV2Facade};
 * docs/api-v2-dataset-metadata-design.md #1 and #2, docs/api-v2-field-values-mesh-design.md #4-#9, and #4-#8 under
 * {@code {fd}} = {@code /api/v2/data/field-data/{fieldDataId}} for field data, FM §9 row 10 and the 3D viewer data
 * design's E2), as one seam: production
 * uses the session's generated client ({@link #of}); tests use a fake, or a client signed in as a test user
 * ({@link #over}).
 *
 * <p>Written over the generated client's HTTP client, base URI and interceptors (so the same sign-in, identification
 * and 426/401 watches), not over the generated {@code SimulationDataApi}, which reads only JSON: #5-#9 are asked for as
 * Arrow IPC streams (FM-1, §6.1) and decoded while they arrive, with {@code Accept-Encoding: gzip} (§2.3: compression is
 * HTTP's). Every method throws the generated client's {@link ApiException}: code 0 for a transport failure, a timeout or
 * a malformed or short body, otherwise the HTTP status with the RFC 9457 problem as the response body.
 * {@code 304 Not Modified} is an {@link Answer} with no body.
 */
public interface SimulationDataClient {

    /**
     * How long a response body may go without a byte arriving before it is abandoned: {@code HttpRequest.timeout}
     * covers only the wait for the headers, and a connection that stalls mid-body would otherwise block the read (and
     * the desktop's synchronized {@code VCDataManager} behind it) for ever. 30 s, the server's worker timeout.
     */
    Duration BODY_STALL_TIMEOUT = Duration.ofSeconds(30);

    /** Read timeout of {@code info} and the mesh structure (until the response's headers arrive). */
    Duration METADATA_TIMEOUT = Duration.ofSeconds(30);

    /**
     * Read timeout of the bulk reads (until the response's headers arrive; the body may take longer): longer than the
     * server's worker timeout ({@code vcell.api.data.timeout}, 30 s), so a stalled storage answers {@code 503} before
     * the desktop gives up.
     */
    Duration DATA_TIMEOUT = Duration.ofSeconds(60);

    /** Reads an Arrow body as it arrives. */
    @FunctionalInterface
    interface Decoder<T> {
        T read(InputStream in) throws IOException;
    }

    /**
     * An answer: the decoded body, or null for {@code 304 Not Modified}; the {@code ETag} (null if none); the bytes the
     * response body took on the wire (compressed, if it was).
     */
    record Answer<T>(T body, String eTag, long wireBytes) {
        public boolean notModified() {
            return body == null;
        }
    }

    /** #1 {@code GET …/info}, with {@code If-None-Match} when not null. */
    Answer<DatasetInfo> getDatasetInfo(String simulationId, int jobIndex, String ifNoneMatch) throws ApiException;

    /** #4 {@code GET …/meshes/{meshId}}, with {@code If-None-Match} when not null. */
    Answer<Mesh> getMesh(String simulationId, int jobIndex, String meshId, String ifNoneMatch) throws ApiException;

    /** #5 {@code GET …/meshes/{meshId}/volume-elements} as Arrow. */
    <T> Answer<T> getMeshVolumeElements(String simulationId, int jobIndex, String meshId, Decoder<T> arrow) throws ApiException;

    /** #6 {@code GET …/meshes/{meshId}/membrane-elements?columns=…} as Arrow. */
    <T> Answer<T> getMeshMembraneElements(String simulationId, int jobIndex, String meshId, List<String> columns,
                                          Decoder<T> arrow) throws ApiException;

    /** #7 {@code GET …/field-values?variable=&timeIndex=} as Arrow, with {@code If-None-Match} when not null. */
    <T> Answer<T> getFieldValues(String simulationId, int jobIndex, String variable, int timeIndex, String ifNoneMatch,
                                 Decoder<T> arrow) throws ApiException;

    /** #8 {@code POST …/field-values/query} as Arrow (no {@code ETag}, §5.2). */
    <T> Answer<T> queryFieldValues(String simulationId, int jobIndex, FieldValuesQuery query, Decoder<T> arrow) throws ApiException;

    /** #9 {@code GET …/particles?timeIndex=} as Arrow. */
    <T> Answer<T> getParticles(String simulationId, int jobIndex, int timeIndex, Decoder<T> arrow) throws ApiException;

    // field data, under {fd} = /api/v2/data/field-data/{fieldDataId} (FM §9 row 10; no #9 there, FM §2.1; #8 since
    // docs/api-v2-3d-viewer-data-design.md §4 E2)

    /** DM #2 {@code GET {fd}/info}, with {@code If-None-Match} when not null. */
    Answer<DatasetInfo> getFieldDataInfo(String fieldDataId, String ifNoneMatch) throws ApiException;

    /** #4 {@code GET {fd}/meshes/{meshId}}, with {@code If-None-Match} when not null. */
    Answer<Mesh> getFieldDataMesh(String fieldDataId, String meshId, String ifNoneMatch) throws ApiException;

    /** #5 {@code GET {fd}/meshes/{meshId}/volume-elements} as Arrow. */
    <T> Answer<T> getFieldDataMeshVolumeElements(String fieldDataId, String meshId, Decoder<T> arrow) throws ApiException;

    /** #6 {@code GET {fd}/meshes/{meshId}/membrane-elements?columns=…} as Arrow. */
    <T> Answer<T> getFieldDataMeshMembraneElements(String fieldDataId, String meshId, List<String> columns,
                                                   Decoder<T> arrow) throws ApiException;

    /** #7 {@code GET {fd}/field-values?variable=&timeIndex=} as Arrow, with {@code If-None-Match} when not null. */
    <T> Answer<T> getFieldDataFieldValues(String fieldDataId, String variable, int timeIndex, String ifNoneMatch,
                                          Decoder<T> arrow) throws ApiException;

    /**
     * #8 {@code POST {fd}/field-values/query} as Arrow (no {@code ETag}, §5.2): {@link #queryFieldValues} for field data
     * (docs/api-v2-3d-viewer-data-design.md §4 E2, operation {@code queryFieldDataFieldValues}). A fake that does not
     * serve it answers {@code UnsupportedOperationException}.
     */
    default <T> Answer<T> queryFieldDataFieldValues(String fieldDataId, FieldValuesQuery query, Decoder<T> arrow)
            throws ApiException {
        throw new UnsupportedOperationException("queryFieldDataFieldValues");
    }

    // time series, region statistics and line scans (docs/api-v2-time-series-design.md TS-1, TS-4), of a job or under {fd}

    /** {@code time-series/query}: values at element indexes over saved times. */
    String TIME_SERIES = "time-series";
    /** {@code region-statistics/query}: statistics of element regions over saved times. */
    String REGION_STATISTICS = "region-statistics";
    /** {@code line-scan/query}: values along a sampled curve at one saved time (JSON only). */
    String LINE_SCAN = "line-scan";

    /**
     * {@code POST …/{what}/query} with {@code query} as its JSON body, of simulation {@code id}'s job {@code jobIndex},
     * or of field data {@code id} when {@code fieldData} ({@code jobIndex} unused), answered as {@code accept} and read by
     * {@code decoder} (for JSON, the response's JSON body). {@code what} is {@link #TIME_SERIES},
     * {@link #REGION_STATISTICS} or {@link #LINE_SCAN}. A fake that does not serve these answers
     * {@code UnsupportedOperationException}.
     */
    default <T> Answer<T> query(boolean fieldData, String id, int jobIndex, String what, Object query, String accept,
                                Decoder<T> decoder) throws ApiException {
        throw new UnsupportedOperationException(what + "/query");
    }

    /** The JSON decoder of {@link #query} for {@code type}, with the session's object mapper. */
    default <T> Decoder<T> json(Class<T> type) {
        throw new UnsupportedOperationException("json");
    }

    // the 3D viewer's data (docs/api-v2-3d-viewer-data-design.md §4: V1-V3, B1-B4, M1). Defaults refuse, so a test
    // fake of the calls above need not implement these; the HTTP implementation does.

    /** V1 {@code GET …/vtu/variables}. */
    default Answer<VtuVariables> getVtuVariables(String simulationId, int jobIndex) throws ApiException {
        throw new UnsupportedOperationException("getVtuVariables");
    }

    /** V2 {@code GET …/vtu/meshes?timeIndex=} as Arrow. */
    default <T> Answer<T> getVtuMeshes(String simulationId, int jobIndex, int timeIndex, Decoder<T> arrow) throws ApiException {
        throw new UnsupportedOperationException("getVtuMeshes");
    }

    /** V3 {@code GET …/vtu/field-values?variable=&domain=&timeIndex=} as Arrow. */
    default <T> Answer<T> getVtuFieldValues(String simulationId, int jobIndex, String variable, String domain, int timeIndex,
                                            Decoder<T> arrow) throws ApiException {
        throw new UnsupportedOperationException("getVtuFieldValues");
    }

    /**
     * M1 {@code GET …/meshes/{meshId}/chombo-file}: the Chombo {@code .mesh.hdf5}, read as it arrives by {@code file}
     * (not gzipped, §6), with {@code If-None-Match} when not null.
     */
    default <T> Answer<T> getChomboMeshFile(String simulationId, int jobIndex, String meshId, String ifNoneMatch,
                                            Decoder<T> file) throws ApiException {
        throw new UnsupportedOperationException("getChomboMeshFile");
    }

    /** B1 {@code GET …/fenics-bundle/file?path=}: the file's bytes, whatever its media type (§5). */
    default <T> Answer<T> getFenicsBundleFile(String simulationId, int jobIndex, String path, Decoder<T> file) throws ApiException {
        throw new UnsupportedOperationException("getFenicsBundleFile");
    }

    /** B2 {@code POST …/fenics-bundle/files/query} as Arrow. */
    default <T> Answer<T> queryFenicsBundleFiles(String simulationId, int jobIndex, FenicsBundleFilesQuery query,
                                                 Decoder<T> arrow) throws ApiException {
        throw new UnsupportedOperationException("queryFenicsBundleFiles");
    }

    /** B3 {@code POST …/fenics-bundle/samples/query} as Arrow (RPC's budget of 2²⁰ values; JSON's is smaller, §5). */
    default <T> Answer<T> queryFenicsBundleSamples(String simulationId, int jobIndex, FenicsSamplesQuery query,
                                                   Decoder<T> arrow) throws ApiException {
        throw new UnsupportedOperationException("queryFenicsBundleSamples");
    }

    /** B4 {@code POST …/fenics-bundle/located-samples/query} (JSON only, §5). */
    default Answer<FenicsLocatedSamples> queryFenicsBundleLocatedSamples(String simulationId, int jobIndex,
                                                                         FenicsLocatedSamplesQuery query) throws ApiException {
        throw new UnsupportedOperationException("queryFenicsBundleLocatedSamples");
    }

    // non-spatial results (docs/api-v2-nonspatial-results-design.md §2: D6, D7, D8, D25). Defaults refuse, as above.

    /** {@code GET …/tables/{table}} as Arrow: D6's table ({@code values}) or one of D7's batch tables. */
    default <T> Answer<T> getNonSpatialTable(String simulationId, int jobIndex, String table, Decoder<T> arrow)
            throws ApiException {
        throw new UnsupportedOperationException("getNonSpatialTable");
    }

    /** {@code GET …/langevin-trajectory}: the SpringSaLaD viewer file as stored ({@code text/plain}), read by {@code file}. */
    default <T> Answer<T> getLangevinTrajectory(String simulationId, int jobIndex, Decoder<T> file) throws ApiException {
        throw new UnsupportedOperationException("getLangevinTrajectory");
    }

    /** {@code GET …/langevin-trajectory/site-ids}: {@code SiteIDs.csv} as stored ({@code text/csv}), read by {@code file}. */
    default <T> Answer<T> getLangevinSiteIds(String simulationId, int jobIndex, Decoder<T> file) throws ApiException {
        throw new UnsupportedOperationException("getLangevinSiteIds");
    }

    /** {@code GET …/nfsim-species} (JSON). */
    default Answer<NfsimSpecies> getNfsimSpecies(String simulationId, int jobIndex) throws ApiException {
        throw new UnsupportedOperationException("getNfsimSpecies");
    }

    // post-processing results (docs/api-v2-exports-postprocessing-design.md §5: P1-P3, RPC D18). Defaults refuse, as above.

    default Answer<org.vcell.api.dto.data.PostProcessingInfo> getPostProcessingInfo(String simulationId, int jobIndex)
            throws ApiException {
        throw new UnsupportedOperationException("getPostProcessingInfo");
    }

    /**
     * P1 with {@code statisticsFromTimeIndex}: the statistics' values from that time index, as many whole times as one
     * response carries; at or past the last time, none (the times and images alone). Null: every value, as above.
     */
    default Answer<org.vcell.api.dto.data.PostProcessingInfo> getPostProcessingInfo(String simulationId, int jobIndex,
                                                                                    Integer statisticsFromTimeIndex)
            throws ApiException {
        if (statisticsFromTimeIndex == null) {
            return getPostProcessingInfo(simulationId, jobIndex);
        }
        throw new UnsupportedOperationException("getPostProcessingInfo with statisticsFromTimeIndex");
    }

    default <T> Answer<T> getPostProcessingImage(String simulationId, int jobIndex, String variable, int timeIndex,
                                                 Decoder<T> arrow) throws ApiException {
        throw new UnsupportedOperationException("getPostProcessingImage");
    }

    default <T> Answer<T> queryPostProcessingTimeSeries(String simulationId, int jobIndex,
                                                        org.vcell.api.dto.data.PostProcessingTimeSeriesQuery query,
                                                        Decoder<T> arrow) throws ApiException {
        throw new UnsupportedOperationException("queryPostProcessingTimeSeries");
    }

    // exports (docs/api-v2-exports-postprocessing-design.md §4.1, §6)

    /** The path of every export operation, under which X3's downloads are. */
    String EXPORTS = "/api/v2/data/exports";

    /**
     * X1 {@code POST /api/v2/data/exports/{format}} with {@code request} as its JSON body and {@code idempotencyKey}
     * as its {@code Idempotency-Key}: the job ({@code 202}, or {@code 200} for a replay of the same key and body).
     */
    default org.vcell.api.dto.exports.ExportJob createExport(String format, Object request, String idempotencyKey)
            throws ApiException {
        throw new UnsupportedOperationException("createExport");
    }

    /** X2 {@code GET /api/v2/data/exports/{exportJobId}}. */
    default org.vcell.api.dto.exports.ExportJob getExport(String exportJobId) throws ApiException {
        throw new UnsupportedOperationException("getExport");
    }

    /**
     * Whether {@code location} is an X3 download of this API ({@code …/api/v2/data/exports/{id}/file/{name}} on the
     * API's own origin), the only locations {@link #downloadExport} fetches with the session's credentials.
     */
    default boolean isExportDownload(String location) {
        return false;
    }

    /**
     * An X2 file {@code location} as the desktop fetches it: X2 gives a path on this API ({@code /api/v2/…}), made
     * absolute on the API's origin; anything else as it is.
     */
    default String exportLocation(String location) {
        return location;
    }

    /**
     * X3: the file at {@code location} (an {@link #isExportDownload} location) streamed into {@code target}, its bytes
     * returned. {@code cancelled} is checked as the body arrives; once true the download stops with code 0.
     */
    default long downloadExport(String location, java.nio.file.Path target, java.util.function.BooleanSupplier cancelled)
            throws ApiException {
        throw new UnsupportedOperationException("downloadExport");
    }

    /** The session's generated client, with gzip. */
    static SimulationDataClient of(VCellApiClient apiClient) {
        return over(apiClient::getApiClient, true);
    }

    /**
     * These calls over the client {@code clients} gives for a read timeout (production: the connection's shared client
     * with that timeout; tests: a client signed in as a test user). {@code gzip}: send {@code Accept-Encoding: gzip}
     * (always in the desktop; off only to measure the uncompressed size, §7.4).
     */
    static SimulationDataClient over(Function<Duration, ApiClient> clients, boolean gzip) {
        return new Http(clients, gzip, BODY_STALL_TIMEOUT);
    }

    /** {@link #over(Function, boolean)} with another {@link #BODY_STALL_TIMEOUT} (tests). */
    static SimulationDataClient over(Function<Duration, ApiClient> clients, boolean gzip, Duration bodyStall) {
        return new Http(clients, gzip, bodyStall);
    }

    /** The HTTP implementation. */
    final class Http implements SimulationDataClient {
        static final String JSON = "application/json";
        /** M1's media type (the server's {@code SimulationDataStore.CHOMBO_MESH_MEDIA_TYPE}). */
        static final String CHOMBO_MESH = "application/x-hdf5";
        /** B1's media types: by the file's name, which only decides gzip (design §5). */
        static final List<String> BUNDLE_FILE = List.of("application/octet-stream", "application/xml", JSON);
        /** The SpringSaLaD trajectory's media type (the server's {@code text/plain; charset=utf-8}). */
        static final String TRAJECTORY = "text/plain";
        /** The trajectory's site names' media type (the server's {@code text/csv; charset=utf-8}). */
        static final String SITE_IDS = "text/csv";
        private final Function<Duration, ApiClient> clients;
        private final boolean gzip;
        private final Duration bodyStall;

        Http(Function<Duration, ApiClient> clients, boolean gzip, Duration bodyStall) {
            this.clients = clients;
            this.gzip = gzip;
            this.bodyStall = bodyStall;
        }

        private static String job(String simulationId, int jobIndex) {
            return "/api/v2/data/simulations/" + encode(simulationId) + "/jobs/" + jobIndex;
        }

        private static String fieldData(String fieldDataId) {
            return "/api/v2/data/field-data/" + encode(fieldDataId);
        }

        private static String encode(String s) {
            return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
        }

        /** Any media type: an X3 download is whatever its format is. */
        static final String ANY = "*/*";

        @Override
        public org.vcell.api.dto.exports.ExportJob createExport(String format, Object request, String idempotencyKey)
                throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            byte[] body;
            try {
                body = c.getObjectMapper().writeValueAsBytes(request);
            } catch (IOException e) {
                throw new ApiException(e);
            }
            return send(c, "POST", EXPORTS + "/" + encode(format), List.of(JSON), null,
                    java.util.Map.of("Idempotency-Key", idempotencyKey), body,
                    in -> c.getObjectMapper().readValue(in, org.vcell.api.dto.exports.ExportJob.class)).body();
        }

        @Override
        public org.vcell.api.dto.exports.ExportJob getExport(String exportJobId) throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            return send(c, "GET", EXPORTS + "/" + encode(exportJobId), JSON, null, null,
                    in -> c.getObjectMapper().readValue(in, org.vcell.api.dto.exports.ExportJob.class)).body();
        }

        @Override
        public String exportLocation(String location) {
            if (location == null || !location.startsWith("/") || location.startsWith("//")) {
                return location;
            }
            URI api = URI.create(clients.apply(DATA_TIMEOUT).getBaseUri());
            return api.getScheme() + "://" + api.getRawAuthority() + location;
        }

        @Override
        public boolean isExportDownload(String location) {
            return downloadPath(clients.apply(DATA_TIMEOUT), location) != null;
        }

        /** The path of an X3 download on the client's origin, or null for any other location. */
        static String downloadPath(ApiClient c, String location) {
            if (location == null) {
                return null;
            }
            try {
                URI at = URI.create(location);
                URI api = URI.create(c.getBaseUri());
                String path = at.getRawPath();
                if (at.getScheme() == null || !at.getScheme().equalsIgnoreCase(api.getScheme())
                        || at.getHost() == null || !at.getHost().equalsIgnoreCase(api.getHost())
                        || effectivePort(at) != effectivePort(api)
                        || path == null || !path.startsWith(EXPORTS + "/") || !path.contains("/file/")
                        || at.getRawQuery() != null || at.getRawFragment() != null) {
                    return null;
                }
                return path;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        private static int effectivePort(URI uri) {
            if (uri.getPort() >= 0) {
                return uri.getPort();
            }
            return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : "http".equalsIgnoreCase(uri.getScheme()) ? 80 : -1;
        }

        @Override
        public long downloadExport(String location, java.nio.file.Path target, java.util.function.BooleanSupplier cancelled)
                throws ApiException {
            ApiClient c = clients.apply(DATA_TIMEOUT);
            String path = downloadPath(c, location);
            if (path == null) {
                // the session's credentials go to this API's downloads only
                throw new ApiException(0, location + " is not a download of this API");
            }
            return send(c, "GET", path, List.of(ANY), null, null, null, in -> {
                long bytes = 0;
                byte[] buffer = new byte[64 * 1024];
                try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(target)) {
                    int n;
                    while ((n = in.read(buffer)) >= 0) {
                        if (cancelled.getAsBoolean()) {
                            throw new IOException("cancelled");
                        }
                        out.write(buffer, 0, n);
                        bytes += n;
                    }
                }
                return bytes;
            }).body();
        }

        @Override
        public Answer<DatasetInfo> getDatasetInfo(String simulationId, int jobIndex, String ifNoneMatch) throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            return send(c, "GET", job(simulationId, jobIndex) + "/info", JSON, ifNoneMatch, null,
                    in -> c.getObjectMapper().readValue(in, DatasetInfo.class));
        }

        @Override
        public Answer<Mesh> getMesh(String simulationId, int jobIndex, String meshId, String ifNoneMatch) throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            return send(c, "GET", job(simulationId, jobIndex) + "/meshes/" + encode(meshId), JSON, ifNoneMatch, null,
                    in -> c.getObjectMapper().readValue(in, Mesh.class));
        }

        @Override
        public <T> Answer<T> getMeshVolumeElements(String simulationId, int jobIndex, String meshId, Decoder<T> arrow)
                throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/meshes/" + encode(meshId)
                    + "/volume-elements", ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> getMeshMembraneElements(String simulationId, int jobIndex, String meshId, List<String> columns,
                                                     Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/meshes/" + encode(meshId)
                    + "/membrane-elements?columns=" + encode(String.join(",", columns)), ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> getFieldValues(String simulationId, int jobIndex, String variable, int timeIndex,
                                            String ifNoneMatch, Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/field-values?variable="
                    + encode(variable) + "&timeIndex=" + timeIndex, ArrowStream.MEDIA_TYPE, ifNoneMatch, null, arrow);
        }

        @Override
        public <T> Answer<T> queryFieldValues(String simulationId, int jobIndex, FieldValuesQuery query, Decoder<T> arrow)
                throws ApiException {
            ApiClient c = clients.apply(DATA_TIMEOUT);
            byte[] body;
            try {
                body = c.getObjectMapper().writeValueAsBytes(query);
            } catch (IOException e) {
                throw new ApiException(e);
            }
            return send(c, "POST", job(simulationId, jobIndex) + "/field-values/query", ArrowStream.MEDIA_TYPE, null, body, arrow);
        }

        @Override
        public <T> Answer<T> getParticles(String simulationId, int jobIndex, int timeIndex, Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/particles?timeIndex=" + timeIndex,
                    ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public Answer<DatasetInfo> getFieldDataInfo(String fieldDataId, String ifNoneMatch) throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            return send(c, "GET", fieldData(fieldDataId) + "/info", JSON, ifNoneMatch, null,
                    in -> c.getObjectMapper().readValue(in, DatasetInfo.class));
        }

        @Override
        public Answer<Mesh> getFieldDataMesh(String fieldDataId, String meshId, String ifNoneMatch) throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            return send(c, "GET", fieldData(fieldDataId) + "/meshes/" + encode(meshId), JSON, ifNoneMatch, null,
                    in -> c.getObjectMapper().readValue(in, Mesh.class));
        }

        @Override
        public <T> Answer<T> getFieldDataMeshVolumeElements(String fieldDataId, String meshId, Decoder<T> arrow)
                throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", fieldData(fieldDataId) + "/meshes/" + encode(meshId)
                    + "/volume-elements", ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> getFieldDataMeshMembraneElements(String fieldDataId, String meshId, List<String> columns,
                                                              Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", fieldData(fieldDataId) + "/meshes/" + encode(meshId)
                    + "/membrane-elements?columns=" + encode(String.join(",", columns)), ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> getFieldDataFieldValues(String fieldDataId, String variable, int timeIndex, String ifNoneMatch,
                                                     Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", fieldData(fieldDataId) + "/field-values?variable="
                    + encode(variable) + "&timeIndex=" + timeIndex, ArrowStream.MEDIA_TYPE, ifNoneMatch, null, arrow);
        }

        @Override
        public <T> Answer<T> queryFieldDataFieldValues(String fieldDataId, FieldValuesQuery query, Decoder<T> arrow)
                throws ApiException {
            ApiClient c = clients.apply(DATA_TIMEOUT);
            byte[] body;
            try {
                body = c.getObjectMapper().writeValueAsBytes(query);
            } catch (IOException e) {
                throw new ApiException(e);
            }
            return send(c, "POST", fieldData(fieldDataId) + "/field-values/query", ArrowStream.MEDIA_TYPE, null, body, arrow);
        }

        @Override
        public Answer<VtuVariables> getVtuVariables(String simulationId, int jobIndex) throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            return send(c, "GET", job(simulationId, jobIndex) + "/vtu/variables", JSON, null, null,
                    in -> c.getObjectMapper().readValue(in, VtuVariables.class));
        }

        @Override
        public <T> Answer<T> getVtuMeshes(String simulationId, int jobIndex, int timeIndex, Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/vtu/meshes?timeIndex=" + timeIndex,
                    ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> getVtuFieldValues(String simulationId, int jobIndex, String variable, String domain, int timeIndex,
                                               Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/vtu/field-values?variable="
                    + encode(variable) + "&domain=" + encode(domain) + "&timeIndex=" + timeIndex,
                    ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> getChomboMeshFile(String simulationId, int jobIndex, String meshId, String ifNoneMatch,
                                               Decoder<T> file) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/meshes/" + encode(meshId)
                    + "/chombo-file", List.of(CHOMBO_MESH), ifNoneMatch, null, file);
        }

        @Override
        public <T> Answer<T> getFenicsBundleFile(String simulationId, int jobIndex, String path, Decoder<T> file)
                throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/fenics-bundle/file?path="
                    + encode(path), BUNDLE_FILE, null, null, file);
        }

        @Override
        public <T> Answer<T> queryFenicsBundleFiles(String simulationId, int jobIndex, FenicsBundleFilesQuery query,
                                                    Decoder<T> arrow) throws ApiException {
            return post(simulationId, jobIndex, "/fenics-bundle/files/query", query, ArrowStream.MEDIA_TYPE, arrow);
        }

        @Override
        public <T> Answer<T> queryFenicsBundleSamples(String simulationId, int jobIndex, FenicsSamplesQuery query,
                                                      Decoder<T> arrow) throws ApiException {
            return post(simulationId, jobIndex, "/fenics-bundle/samples/query", query, ArrowStream.MEDIA_TYPE, arrow);
        }

        @Override
        public Answer<FenicsLocatedSamples> queryFenicsBundleLocatedSamples(String simulationId, int jobIndex,
                                                                            FenicsLocatedSamplesQuery query) throws ApiException {
            ApiClient c = clients.apply(DATA_TIMEOUT);
            return post(c, simulationId, jobIndex, "/fenics-bundle/located-samples/query", query, JSON,
                    in -> c.getObjectMapper().readValue(in, FenicsLocatedSamples.class));
        }

        @Override
        public <T> Answer<T> getNonSpatialTable(String simulationId, int jobIndex, String table, Decoder<T> arrow)
                throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/tables/" + encode(table),
                    ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> getLangevinTrajectory(String simulationId, int jobIndex, Decoder<T> file) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/langevin-trajectory",
                    TRAJECTORY, null, null, file);
        }

        @Override
        public <T> Answer<T> getLangevinSiteIds(String simulationId, int jobIndex, Decoder<T> file) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/langevin-trajectory/site-ids",
                    SITE_IDS, null, null, file);
        }

        @Override
        public Answer<NfsimSpecies> getNfsimSpecies(String simulationId, int jobIndex) throws ApiException {
            ApiClient c = clients.apply(DATA_TIMEOUT);
            return send(c, "GET", job(simulationId, jobIndex) + "/nfsim-species", JSON, null, null,
                    in -> c.getObjectMapper().readValue(in, NfsimSpecies.class));
        }

        @Override
        public Answer<org.vcell.api.dto.data.PostProcessingInfo> getPostProcessingInfo(String simulationId, int jobIndex)
                throws ApiException {
            return getPostProcessingInfo(simulationId, jobIndex, null);
        }

        @Override
        public Answer<org.vcell.api.dto.data.PostProcessingInfo> getPostProcessingInfo(String simulationId, int jobIndex,
                                                                                       Integer statisticsFromTimeIndex)
                throws ApiException {
            ApiClient c = clients.apply(METADATA_TIMEOUT);
            return send(c, "GET", job(simulationId, jobIndex) + "/post-processing"
                            + (statisticsFromTimeIndex == null ? "" : "?statisticsFromTimeIndex=" + statisticsFromTimeIndex),
                    JSON, null, null,
                    in -> c.getObjectMapper().readValue(in, org.vcell.api.dto.data.PostProcessingInfo.class));
        }

        @Override
        public <T> Answer<T> getPostProcessingImage(String simulationId, int jobIndex, String variable, int timeIndex,
                                                    Decoder<T> arrow) throws ApiException {
            return send(clients.apply(DATA_TIMEOUT), "GET", job(simulationId, jobIndex) + "/post-processing/images/"
                    + encode(variable) + "?timeIndex=" + timeIndex, ArrowStream.MEDIA_TYPE, null, null, arrow);
        }

        @Override
        public <T> Answer<T> queryPostProcessingTimeSeries(String simulationId, int jobIndex,
                                                           org.vcell.api.dto.data.PostProcessingTimeSeriesQuery query,
                                                           Decoder<T> arrow) throws ApiException {
            return post(simulationId, jobIndex, "/post-processing/time-series/query", query, ArrowStream.MEDIA_TYPE, arrow);
        }

        private <T> Answer<T> post(String simulationId, int jobIndex, String path, Object query, String accept,
                                   Decoder<T> decoder) throws ApiException {
            return post(clients.apply(DATA_TIMEOUT), simulationId, jobIndex, path, query, accept, decoder);
        }

        private <T> Answer<T> post(ApiClient c, String simulationId, int jobIndex, String path, Object query, String accept,
                                   Decoder<T> decoder) throws ApiException {
            return postJson(c, job(simulationId, jobIndex) + path, query, accept, decoder);
        }

        @Override
        public <T> Answer<T> query(boolean fieldData, String id, int jobIndex, String what, Object query, String accept,
                                   Decoder<T> decoder) throws ApiException {
            String dataset = fieldData ? fieldData(id) : job(id, jobIndex);
            return postJson(clients.apply(DATA_TIMEOUT), dataset + "/" + what + "/query", query, accept, decoder);
        }

        @Override
        public <T> Decoder<T> json(Class<T> type) {
            ApiClient c = clients.apply(DATA_TIMEOUT);
            return in -> c.getObjectMapper().readValue(in, type);
        }

        /** A POST of {@code query} as JSON, answered as {@code accept}. */
        private <T> Answer<T> postJson(ApiClient c, String path, Object query, String accept, Decoder<T> decoder)
                throws ApiException {
            byte[] body;
            try {
                body = c.getObjectMapper().writeValueAsBytes(query);
            } catch (IOException e) {
                throw new ApiException(e);
            }
            return send(c, "POST", path, accept, null, body, decoder);
        }

        private <T> Answer<T> send(ApiClient c, String method, String pathAndQuery, String accept, String ifNoneMatch,
                                   byte[] jsonBody, Decoder<T> decoder) throws ApiException {
            return send(c, method, pathAndQuery, List.of(accept), ifNoneMatch, jsonBody, decoder);
        }

        /**
         * One request: {@code accepts} as the only acceptable types, gzip when asked, {@code If-None-Match} when given, a
         * JSON body for a POST. A {@code 2xx} body of another type than those is refused (code 0), as is one the decoder
         * cannot read.
         */
        private <T> Answer<T> send(ApiClient c, String method, String pathAndQuery, List<String> accepts, String ifNoneMatch,
                                   byte[] jsonBody, Decoder<T> decoder) throws ApiException {
            return send(c, method, pathAndQuery, accepts, ifNoneMatch, null, jsonBody, decoder);
        }

        /** {@link #send(ApiClient, String, String, List, String, byte[], Decoder)} with more request headers. */
        private <T> Answer<T> send(ApiClient c, String method, String pathAndQuery, List<String> accepts, String ifNoneMatch,
                                   java.util.Map<String, String> headers, byte[] jsonBody, Decoder<T> decoder)
                throws ApiException {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(c.getBaseUri() + pathAndQuery));
            b.header("Accept", String.join(", ", accepts));
            if (headers != null) {
                headers.forEach(b::header);
            }
            if (gzip) {
                b.header("Accept-Encoding", "gzip");
            }
            if (ifNoneMatch != null) {
                b.header("If-None-Match", ifNoneMatch);
            }
            if (jsonBody != null) {
                b.header("Content-Type", JSON);
                b.method(method, HttpRequest.BodyPublishers.ofByteArray(jsonBody));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            if (c.getReadTimeout() != null) {
                b.timeout(c.getReadTimeout());
            }
            if (c.getRequestInterceptor() != null) {
                c.getRequestInterceptor().accept(b);
            }
            HttpResponse<InputStream> r;
            try {
                r = c.getHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
            } catch (IOException e) {
                throw new ApiException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiException(e);
            }
            if (c.getResponseInterceptor() != null) {
                c.getResponseInterceptor().accept(r);
            }
            String eTag = r.headers().firstValue("ETag").orElse(null);
            int status = r.statusCode();
            Counting counted = new Counting(r.body() == null ? InputStream.nullInputStream() : new Watched(r.body(), bodyStall));
            if (status == 304) {
                // no body, though the server may name the encoding the representation would have had
                try (InputStream in = counted) {
                    in.transferTo(OutputStreamSink.INSTANCE);
                } catch (IOException ignored) {
                    // nothing to read
                }
                return new Answer<>(null, eTag, counted.count);
            }
            try (InputStream in = gunzipping(r.headers().firstValue("Content-Encoding")
                    .map(e -> e.trim().equalsIgnoreCase("gzip")).orElse(false), counted)) {
                if (status / 100 != 2) {
                    String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    throw new ApiException(status, method + " " + pathAndQuery + " answered " + status + " - " + text,
                            r.headers(), text);
                }
                String type = r.headers().firstValue("Content-Type").orElse("").toLowerCase();
                if (!accepts.contains(ANY) && accepts.stream().noneMatch(type::startsWith)) {
                    throw new ApiException(0, method + " " + pathAndQuery + " answered " + type + ", not "
                            + String.join(" or ", accepts));
                }
                // a decoder may close what it reads (Jackson does): the stream is closed here, after it is counted
                T body = decoder.read(new FilterInputStream(in) {
                    @Override
                    public void close() {
                    }
                });
                in.transferTo(OutputStreamSink.INSTANCE);   // a well-formed body has nothing after it; count it all
                return new Answer<>(body, eTag, counted.count);
            } catch (IOException | RuntimeException e) {
                if (e instanceof ArrowUnavailableException unavailable) {
                    throw unavailable;   // the facade's own message (checked before any request, so not expected here)
                }
                throw new ApiException(method + " " + pathAndQuery + ": the response could not be read ("
                        + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ")", e, 0,
                        r.headers());
            }
        }

        /** The body, gunzipped when the response says so and has one (an empty body has no gzip header to read). */
        static InputStream gunzipping(boolean gzipped, InputStream body) throws IOException {
            if (!gzipped) {
                return body;
            }
            try {
                java.io.PushbackInputStream peek = new java.io.PushbackInputStream(body, 1);
                int first = peek.read();
                if (first < 0) {
                    return peek;
                }
                peek.unread(first);
                return new GZIPInputStream(peek);
            } catch (IOException | RuntimeException e) {
                // not returned, so the caller cannot close it: close the body here, freeing its connection
                try {
                    body.close();
                } catch (IOException suppressed) {
                    e.addSuppressed(suppressed);
                }
                throw e;
            }
        }

        /** Checks every open body for a stall; one daemon thread for all of them. */
        private static final java.util.concurrent.ScheduledExecutorService WATCHDOG =
                java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "v2-data-body-watchdog");
                    t.setDaemon(true);
                    return t;
                });

        /**
         * A response body abandoned when no byte arrives for {@code stall}: a watchdog closes the stream under a
         * blocked read (which unblocks it), and the read then fails with an {@link IOException} saying so.
         */
        static final class Watched extends FilterInputStream {
            private final long stallNanos;
            private volatile long lastProgress = System.nanoTime();
            private volatile boolean stalled;
            private final java.util.concurrent.ScheduledFuture<?> check;

            Watched(InputStream in, Duration stall) {
                super(in);
                this.stallNanos = stall.toNanos();
                long period = Math.max(10, Math.min(1000, stall.toMillis() / 4));
                this.check = WATCHDOG.scheduleWithFixedDelay(this::check, period, period, java.util.concurrent.TimeUnit.MILLISECONDS);
            }

            private void check() {
                if (!stalled && System.nanoTime() - lastProgress > stallNanos) {
                    stalled = true;
                    check.cancel(false);
                    try {
                        in.close();
                    } catch (IOException ignored) {
                        // the read it unblocks reports the stall
                    }
                }
            }

            private int progress(int n) throws IOException {
                if (stalled) {
                    throw new IOException("the response stalled: no byte arrived for " + stallNanos / 1_000_000 + " ms");
                }
                lastProgress = System.nanoTime();
                return n;
            }

            @Override
            public int read() throws IOException {
                try {
                    return progress(super.read());
                } catch (IOException e) {
                    throw stalledOr(e);
                }
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                try {
                    return progress(super.read(b, off, len));
                } catch (IOException e) {
                    throw stalledOr(e);
                }
            }

            private IOException stalledOr(IOException e) {
                return stalled && (e.getMessage() == null || !e.getMessage().startsWith("the response stalled"))
                        ? new IOException("the response stalled: no byte arrived for " + stallNanos / 1_000_000 + " ms", e) : e;
            }

            @Override
            public void close() throws IOException {
                check.cancel(false);
                super.close();
            }
        }

        /** Counts the bytes read from the wire. */
        static final class Counting extends FilterInputStream {
            long count;

            Counting(InputStream in) {
                super(in);
            }

            @Override
            public int read() throws IOException {
                int b = super.read();
                if (b >= 0) {
                    count++;
                }
                return b;
            }

            @Override
            public int read(byte[] buf, int off, int len) throws IOException {
                int n = super.read(buf, off, len);
                if (n > 0) {
                    count += n;
                }
                return n;
            }
        }

        /** Discards what it is given. */
        static final class OutputStreamSink extends java.io.OutputStream {
            static final OutputStreamSink INSTANCE = new OutputStreamSink();

            @Override
            public void write(int b) {
            }

            @Override
            public void write(byte[] b, int off, int len) {
            }
        }
    }
}
