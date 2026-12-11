package org.vcell.restq.v2.data;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FenicsBundleMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.solver.fenics.FenicsBundle;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.vis.vtk.VtuGridParser;

/**
 * Reads the FEniCSx bundle family of the 3D viewer's thin v2 data endpoints (docs/api-v2-3d-viewer-data-design.md §4
 * B1-B4, §6, §7; build step 5), for {@link SimulationDataStore}: the same {@code DataSetControllerImpl} methods RPC
 * D9-D12 call, in-process, on the data area's storage workers, after the same resolution as every data endpoint.
 * Desktop transport (VD-2): the bundle's layout is the solver's, not a stable contract.
 *
 * <p><b>Which results.</b> A FEniCSx run writes a bundle directory ({@code SimID_<key>_<job>_.fenics}) and no VCell
 * {@code .log}, so these never read the dataset's {@code info}: results without a bundle but with VCell results files
 * are {@code 400 unsupported-format}; results with neither are {@code 404 no-results}.
 *
 * <ul>
 *   <li><b>B1, one file</b>: found as RPC finds it ({@code resolveFenicsBundleFile}), refused over
 *       {@code bundle-file-max-bytes} from its size before it is read (RPC has no cap), streamed ({@link FileRead});
 *       an absent file is {@code 404 not-found} (RPC: null), normal while the solver runs.</li>
 *   <li><b>B2, files</b>: RPC's prefix rule exactly (at most {@value FenicsBundleMapper#MAX_FILES} paths, stop once
 *       the reply holds 8 MB, the first file always), each file also within {@code bundle-file-max-bytes}.</li>
 *   <li><b>B3, samples</b>: {@code FenicsBundle.gather}, with RPC's budget of 2<sup>20</sup> values for the Arrow
 *       form and {@code json-max-values} for the JSON form, so the JSON form never needs a {@code 413}, only more round
 *       trips (design §5).</li>
 *   <li><b>B4, located samples</b>: {@code FenicsBundle.locate}, JSON only, {@code json-max-values} values and
 *       {@code FenicsBundle.MAX_LOCATE_WORK} of work a reply. The segment's parsed mesh is kept for re-reads (below).</li>
 * </ul>
 *
 * <p><b>B4's mesh cache.</b> {@code FenicsBundle.locate} parses the segment's VTU mesh on every call, RPC's too. On dev
 * that was most of B4's time and nearly all of its garbage (a 1.4 MB, 23,205-tetrahedron mesh parsed into a DOM per
 * request: B4 p50 96 ms against RPC D10's 56 ms, 2026-12-09), so B4 keeps parsed meshes in a {@link RetainedCache} of
 * {@code mesh-cache-bytes}, accounted in {@code inflight-bytes} as the non-spatial table cache is. An entry's key is
 * the mesh file's version: its real path, length, modification time and file key, read before and after the parse; a
 * mesh whose file changed while it was read is answered and not kept. A mesh absent or unreadable is not cached: the
 * read goes on as RPC's would and fails as RPC's does. The answer is the same grid RPC parses from the same bytes.
 *
 * <p><b>Memory and D-20.</b> Every read holds a reservation of {@code inflight-bytes} for what its response holds: B1
 * the file's size, B2 its files twice (the heap copies and the Arrow batch), B3 8 bytes per value decoded (design §6:
 * {@code arrays × rows × indices}, so heavy samples cost more tokens, 1 per 8 MB reserved, D20-5) plus the response's
 * form, B4 its reply's values.
 */
public final class FenicsBundleReader {

    private static final Logger lg = LogManager.getLogger(FenicsBundleReader.class);

    /** Changes whenever a bundle file's representation changes: every B1 {@code ETag} changes. */
    static final String FILE_VERSION = "fenics-bundle-file/1";

    /** Heap bytes a value of a JSON form holds: a boxed {@code Double} and its list slot. */
    static final long JSON_BYTES_PER_VALUE = FieldReader.JSON_BYTES_PER_VALUE;

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final Supplier<ByteReservations> reservations;
    private final long fileMaxBytes;
    private final long jsonMaxValues;
    private final long filesMaxBytes;
    private final long sampleMaxValues;
    /** B4's parsed segment meshes (class comment). */
    private final RetainedCache<VtuGridParser.VtuGrid, IOException> meshes;

    /** The default of {@code vcell.api.data.mesh-cache-bytes}: 64 MB. */
    static final long DEFAULT_MESH_CACHE_BYTES = 64L << 20;

    /**
     * @param fileMaxBytes  {@code vcell.api.data.bundle-file-max-bytes}: the largest file B1 and B2 read
     * @param jsonMaxValues {@code vcell.api.data.json-max-values}: the values budget of a JSON reply (B3, B4)
     * @param meshCacheBytes {@code vcell.api.data.mesh-cache-bytes}: B4's mesh cache (0 keeps none)
     */
    public FenicsBundleReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                              Supplier<ByteReservations> reservations, long fileMaxBytes, long jsonMaxValues,
                              long meshCacheBytes) {
        this(storage, workers, reservations, fileMaxBytes, jsonMaxValues, FenicsBundleMapper.MAX_FILES_BYTES,
                FenicsBundle.MAX_SAMPLE_VALUES, meshCacheBytes);
    }

    /** With B2's byte budget and B3's Arrow values budget of its own (tests of prefix replies at reduced budgets). */
    FenicsBundleReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                       Supplier<ByteReservations> reservations, long fileMaxBytes, long jsonMaxValues, long filesMaxBytes,
                       long sampleMaxValues, long meshCacheBytes) {
        if (fileMaxBytes < 1 || jsonMaxValues < 1 || filesMaxBytes < 1 || sampleMaxValues < 1) {
            throw new IllegalArgumentException("bundle limits must be positive");
        }
        this.meshes = new RetainedCache<>("fenics-meshes", meshCacheBytes,
                FenicsBundleReader::meshBytes);
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.fileMaxBytes = fileMaxBytes;
        this.jsonMaxValues = jsonMaxValues;
        this.filesMaxBytes = filesMaxBytes;
        this.sampleMaxValues = sampleMaxValues;
    }

    // ------------------------------------------------------------------ B1

    /**
     * One bundle file for a streamed response, holding its reservation (the response releases it, {@link FileRead}).
     *
     * @throws ProblemException {@code not-found} (absent), {@code validation-failed} ({@code invalid-value},
     *                          {@code unsupported-format}), {@code too-large}, {@code no-results}, or {@code 503}
     */
    public FileRead file(ResolvedDataset dataset, String path) throws DataAccessException {
        String what = "bundle file " + path + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                requireBundle(dataset);
                Path file = resolve(dataset, "path", path);
                if (file == null) {
                    lg.debug("{}: no bundle file {} (yet)", dataset, path);
                    throw new ProblemException(ProblemType.NOT_FOUND, "The bundle has no file '" + path + "' (yet).");
                }
                // opened and measured here, on the worker: the body reads this channel, so what is tagged is what is sent
                java.nio.channels.FileChannel channel;
                try {
                    channel = java.nio.channels.FileChannel.open(file, java.nio.file.StandardOpenOption.READ);
                } catch (NoSuchFileException e) {
                    throw new ProblemException(ProblemType.NOT_FOUND, "The bundle has no file '" + path + "' (yet).");
                } catch (IOException e) {
                    throw new DataAccessException("could not open the bundle file " + path + " of " + dataset + ": "
                            + e.getMessage(), e);
                }
                try {
                    long size = channel.size();
                    if (size > fileMaxBytes) {
                        throw new ProblemException(ProblemType.TOO_LARGE, "The bundle file '" + path + "' is " + size
                                + " bytes, more than the " + fileMaxBytes + " one response may carry.");
                    }
                    String version = fileVersion(dataset, path, size, Files.getLastModifiedTime(file).toMillis());
                    reservation.resize(Math.max(1, size));
                    return new FileRead(channel, chunks(dataset, what), size, version, mediaTypeOf(path), reservation);
                } catch (IOException e) {
                    channel.close();
                    throw new DataAccessException("could not read the bundle file " + path + ": " + e.getMessage(), e);
                } catch (RuntimeException | Error e) {
                    channel.close();
                    throw e;
                }
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /**
     * Reads a streamed file's chunks on the storage workers (with a secondary permit for a bundle not on primary
     * storage), never on the response's thread. A chunk read is not tied to the request's anonymous lease, which ends
     * when the resource method returns: it takes a worker of the whole pool; its bytes are already reserved in the
     * request's share.
     */
    FileRead.ChunkReader chunks(ResolvedDataset dataset, String what) {
        boolean primary = storage.get().fenicsBundleOnPrimary(dataset.dataIdentifier());
        return FileRead.onWorkers(workers.get(), what, primary);
    }

    /** The {@code ETag} {@link #file} would answer, from {@code stat}s only. */
    public String fileVersion(ResolvedDataset dataset, String path) throws DataAccessException {
        return onStorage(dataset, "bundle file version " + path + " of " + dataset, () -> {
            requireBundle(dataset);
            Path file = resolve(dataset, "path", path);
            if (file == null) {
                throw new ProblemException(ProblemType.NOT_FOUND, "The bundle has no file '" + path + "' (yet).");
            }
            try {
                return fileVersion(dataset, path, Files.size(file), Files.getLastModifiedTime(file).toMillis());
            } catch (NoSuchFileException e) {
                throw new ProblemException(ProblemType.NOT_FOUND, "The bundle has no file '" + path + "' (yet).");
            } catch (IOException e) {
                throw new DataAccessException("could not read the bundle file " + path + " of " + dataset + ": "
                        + e.getMessage(), e);
            }
        });
    }

    private static String fileVersion(ResolvedDataset dataset, String path, long size, long modified) {
        return VtuReader.hash(FILE_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), path, Long.toString(size), Long.toString(modified));
    }

    /** The media type of a bundle file (design §5): it drives gzip only. */
    static String mediaTypeOf(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.endsWith(".vtu")) {
            return "application/xml";
        }
        if (name.equals(".zattrs") || name.equals(".zarray") || name.equals(".zgroup") || name.endsWith(".json")) {
            return "application/json";
        }
        return "application/octet-stream";
    }

    // ------------------------------------------------------------------ B2

    /**
     * Bundle files as RPC {@code getFenicsBundleFiles} answers them: a prefix of the paths, null for an absent file;
     * holding the response's reservation.
     */
    public HeldRead<byte[][]> files(ResolvedDataset dataset, FenicsBundleFilesQuery query, BulkRepresentations.Form form)
            throws DataAccessException {
        // the JSON form carries the files in base64: a smaller budget, as many bytes as json-max-values float64 values
        long budget = form == BulkRepresentations.Form.JSON ? Math.min(filesMaxBytes, 8 * jsonMaxValues) : filesMaxBytes;
        String what = "bundle files of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                requireBundle(dataset);
                List<String> paths = query.paths();
                List<byte[]> files = new ArrayList<>();
                long bytes = 0;
                for (int i = 0; i < paths.size(); i++) {
                    // RPC's rule (DataSetControllerImpl.getFenicsBundleFiles): stop once the reply holds the budget,
                    // and before a file that would take it over it, the first file always
                    if (!files.isEmpty() && bytes >= budget) {
                        break;
                    }
                    Path file = resolve(dataset, "paths[" + i + "]", paths.get(i));
                    long size = file == null ? 0 : sizeOf(file);
                    if (file != null && !files.isEmpty() && bytes + size > budget) {
                        break;   // the next request carries it (RPC's prefix rule comes before any cap, as RPC answers)
                    }
                    if (size > fileMaxBytes) {
                        throw new ProblemException(ProblemType.TOO_LARGE, "The bundle file '" + paths.get(i) + "' is "
                                + size + " bytes, more than the " + fileMaxBytes + " one response may carry.");
                    }
                    if (form == BulkRepresentations.Form.JSON && size > budget) {
                        throw new ProblemException(ProblemType.TOO_LARGE, "The bundle file '" + paths.get(i) + "' is "
                                + size + " bytes, over the JSON limit of " + budget + ". Ask for it as "
                                + org.vcell.api.mapping.arrow.ArrowStream.MEDIA_TYPE + " (the Accept header), or with "
                                + "fenics-bundle/file.");
                    }
                    // the heap copies and the Arrow batch
                    reservation.resize(2 * (bytes + size) + 64 * 1024);
                    byte[] content = file == null ? null : readAll(file, dataset);
                    files.add(content);
                    bytes += content == null ? 0 : content.length;
                }
                reservation.resize(2 * bytes + 64 * 1024);
                return new HeldRead<>(files.toArray(new byte[0][]), reservation, "these bundle files' response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    private static long sizeOf(Path file) throws DataAccessException {
        try {
            return Files.size(file);
        } catch (IOException e) {
            throw new DataAccessException("could not stat " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }

    private static byte[] readAll(Path file, ResolvedDataset dataset) throws DataAccessException {
        try {
            return Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return null;   // removed since it was found: absent, as RPC would answer a moment later
        } catch (IOException e) {
            throw new DataAccessException("could not read the bundle file " + file.getFileName() + " of " + dataset + ": "
                    + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ B3

    /**
     * Samples as RPC {@code getFenicsBundleSamples} answers them, within the form's values budget (design §5), holding
     * the response's reservation.
     */
    public HeldRead<FenicsSamples> samples(ResolvedDataset dataset, FenicsSamplesQuery query, BulkRepresentations.Form form)
            throws DataAccessException {
        String what = "bundle samples of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                requireBundle(dataset);
                long maxValues = form == BulkRepresentations.Form.JSON ? jsonMaxValues : sampleMaxValues;
                int arrays = query.arrays().size();
                int indices = query.indices().size();
                long perRow = FenicsBundleMapper.sampledValues(arrays, 1, indices);
                int fit = (int) Math.min(query.rows().size(), maxValues / perRow);
                if (fit < 1) {
                    // a reply-size cap, not a count in the request (CD-106): 413 too-large; only the JSON form can
                    // reach it (16 arrays at 65,536 indices is the Arrow form's whole budget)
                    throw new ProblemException(ProblemType.TOO_LARGE, "One row of " + arrays + " arrays at " + indices
                            + " indices is more than the " + maxValues + " values of one reply. Ask for it as "
                            + ArrowStream.MEDIA_TYPE + " (the Accept header), or for fewer arrays or indices.");
                }
                long values = FenicsBundleMapper.sampledValues(arrays, fit, indices);
                reservation.resize(8 * values + responseBytes(values, form));
                FenicsSamples samples;
                try {
                    samples = storage.get().fenicsBundleSamples(dataset.dataIdentifier(),
                            query.arrays().toArray(new String[0]), FenicsBundleMapper.ints(query.indices()),
                            FenicsBundleMapper.ints(query.rows()), maxValues);
                } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                    throw refused(e);
                } catch (DataAccessException e) {
                    throw refusedOrRethrown(e);
                }
                long sent = FenicsBundleMapper.sampledValues(arrays, samples.rows.length, indices);
                reservation.resize(8 * sent + responseBytes(sent, form));
                return new HeldRead<>(samples, reservation, "these bundle samples' response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ B4

    /**
     * Located samples as RPC {@code getFenicsBundleLocatedSamples} answers them, within {@code json-max-values} values
     * and {@code FenicsBundle.MAX_LOCATE_WORK} of work, holding the response's reservation.
     */
    public HeldRead<FenicsLocatedSamples> located(ResolvedDataset dataset, FenicsLocatedSamplesQuery query)
            throws DataAccessException {
        String what = "bundle located samples of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                requireBundle(dataset);
                // the reply's values are not known before the read: reserved at the budget, then at what was read
                reservation.resize(Math.min(Math.max(1, reservation.capacity() / 4),
                        8 * jsonMaxValues + responseBytes(jsonMaxValues, BulkRepresentations.Form.JSON)));
                FenicsLocatedSamples located;
                try {
                    located = storage.get().fenicsBundleLocatedSamples(dataset.dataIdentifier(), meshLoader(dataset),
                            query.meshPath(), query.coordsPath(), query.arrays().toArray(new String[0]),
                            FenicsBundleMapper.doubles(query.points()), Boolean.TRUE.equals(query.snap()),
                            FenicsBundleMapper.ints(query.rows()), jsonMaxValues, FenicsBundle.MAX_LOCATE_WORK);
                } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                    throw refused(e);
                } catch (DataAccessException e) {
                    throw refusedOrRethrown(e);
                }
                long values = FenicsBundleMapper.locatedValues(located);
                reservation.resize(8 * values + responseBytes(values, BulkRepresentations.Form.JSON));
                return new HeldRead<>(located, reservation, "these located samples' response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /**
     * B4's segment meshes for {@code dataset}: from the cache when its file's version is there, else read and parsed as
     * RPC reads it ({@link FenicsBundle#readMesh}) and kept (class comment).
     */
    private FenicsBundle.MeshLoader meshLoader(ResolvedDataset dataset) {
        return (store, meshPath) -> {
            String key = meshVersion(dataset, meshPath);
            if (key == null) {
                return FenicsBundle.readMesh(store, meshPath);   // absent, or not a plain file: fails as RPC's read does
            }
            return meshes.getOrLoad(key, () -> {
                VtuGridParser.VtuGrid mesh = FenicsBundle.readMesh(store, meshPath);
                return new RetainedCache.Loaded<>(mesh, key.equals(meshVersion(dataset, meshPath)));
            }, reservations.get()).value;
        };
    }

    /**
     * The version of a bundle mesh: its real path and its {@code stat} (length, modification time, file key); null when
     * it cannot be told (no such file, or storage refused), so the mesh is not cached.
     */
    private String meshVersion(ResolvedDataset dataset, String meshPath) {
        try {
            Path file = storage.get().fenicsBundleFile(dataset.dataIdentifier(), meshPath);
            if (file == null) {
                return null;
            }
            BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            // the resolved file is real: resolveFenicsBundleFile refuses links and paths leaving the real bundle
            return file + "|" + a.size() + "|" + a.lastModifiedTime().toMillis() + "|" + a.fileKey();
        } catch (IOException | RuntimeException | DataAccessException e) {
            lg.debug("{}: mesh {} not cached: {}", dataset, meshPath, e.toString());
            return null;
        }
    }

    /** The heap a parsed mesh holds: its points, its cells' vertex arrays, their types and any polyhedron faces. */
    static long meshBytes(VtuGridParser.VtuGrid mesh) {
        long bytes = 16 + 8L * mesh.points.length + 16 + 4L * mesh.cellTypes.length + 16 + 8L * mesh.cells.length;
        for (int[] cell : mesh.cells) {
            bytes += 16 + 4L * cell.length;
        }
        if (mesh.cellFaces != null) {
            bytes += 16 + 8L * mesh.cellFaces.length;
            for (int[][] faces : mesh.cellFaces) {
                if (faces != null) {
                    bytes += 16 + 8L * faces.length;
                    for (int[] face : faces) {
                        bytes += 16 + 4L * face.length;
                    }
                }
            }
        }
        return bytes;
    }

    /** Empties B4's mesh cache, giving back what it retains. */
    void clearMeshCache() {
        meshes.clear();
    }

    /** Bytes B4's mesh cache holds (retained from {@code inflight-bytes}). */
    long meshCacheBytes() {
        return meshes.bytes();
    }

    /** B4's mesh loader for {@code dataset} (tests). */
    FenicsBundle.MeshLoader meshLoaderForTesting(ResolvedDataset dataset) {
        return meshLoader(dataset);
    }

    /** B4's mesh cache (tests). */
    RetainedCache<VtuGridParser.VtuGrid, IOException> meshCache() {
        return meshes;
    }

    // ------------------------------------------------------------------ shared

    private static long responseBytes(long values, BulkRepresentations.Form form) {
        return form == BulkRepresentations.Form.JSON ? JSON_BYTES_PER_VALUE * values : 8 * values + 64 * 1024;
    }

    /**
     * The dataset has a bundle: {@code unsupported-format} for results without one but with VCell results files (not
     * FEniCSx results), {@code no-results} for results with neither (the job row says it has data; storage has none).
     */
    private void requireBundle(ResolvedDataset dataset) throws DataAccessException {
        DatasetStorage store = storage.get();
        SimResampleInfoProvider id = dataset.dataIdentifier();
        if (store.hasFenicsBundle(id)) {
            return;
        }
        if (store.fingerprint(id) != null) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, "These results are not FEniCSx results.",
                    List.of(FenicsBundleMapper.notFenicsResults()));
        }
        throw SimulationDataStore.noResultsFiles(dataset);
    }

    /** A file of the dataset's bundle, as RPC finds it; null when absent. Bad paths are {@code 400 invalid-value}. */
    private Path resolve(ResolvedDataset dataset, String field, String path) throws DataAccessException {
        try {
            return storage.get().fenicsBundleFile(dataset.dataIdentifier(), path);
        } catch (IllegalArgumentException e) {
            throw invalid(field, FieldError.INVALID_VALUE, "'" + path + "' is not a plain path relative to the bundle.");
        } catch (DataAccessException e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (m.contains("escapes the results bundle") || m.contains("is not a file of the results bundle")) {
                throw invalid(field, FieldError.INVALID_VALUE, "'" + path + "' is not a file of the results bundle.");
            }
            throw e;
        }
    }

    /**
     * {@code FenicsBundle}'s refusal of a request it cannot answer (a row past the arrays, mismatched rows): 400. One
     * row over the reply's values ({@code FenicsBundle}'s "one row of …" refusal; B4's located samples, where the row's
     * size is known only once its points are located) is a reply-size cap, {@code 413 too-large} (CD-106).
     */
    private static ProblemException refused(RuntimeException e) {
        if (e instanceof IllegalArgumentException && e.getMessage() != null && e.getMessage().startsWith("one row of ")) {
            return new ProblemException(ProblemType.TOO_LARGE, "One row of this reply is more values than one JSON reply "
                    + "may carry (" + e.getMessage() + ").");
        }
        String code = e instanceof IndexOutOfBoundsException ? FieldError.OUT_OF_RANGE : FieldError.INVALID_VALUE;
        String field = e instanceof IndexOutOfBoundsException ? "rows" : "arrays";
        return invalid(field, code, e.getMessage() == null ? "The bundle cannot answer this request." : e.getMessage());
    }

    /**
     * A storage failure, or a file the request names that the bundle does not have (an array's metadata, a mesh): the
     * latter is {@code 400 invalid-value}, as RPC refuses it with a {@code DataAccessException}.
     */
    private static Exception refusedOrRethrown(DataAccessException e) {
        for (Throwable c = e.getCause(); c != null && c != c.getCause(); c = c.getCause()) {
            if (c instanceof FileNotFoundException || c instanceof NoSuchFileException) {
                return invalid("arrays", FieldError.INVALID_VALUE, "The bundle has no such file: " + c.getMessage());
            }
            if (c instanceof IllegalArgumentException || c instanceof IndexOutOfBoundsException) {
                return refused((RuntimeException) c);
            }
        }
        return e;
    }

    private static ProblemException invalid(String field, String code, String message) {
        return new ProblemException(ProblemType.VALIDATION_FAILED, message,
                List.of(FenicsBundleMapper.refused(field, code, message)));
    }

    private <T> T onStorage(ResolvedDataset dataset, String what, Callable<T> read) throws DataAccessException {
        DatasetStorage store = storage.get();
        DataStorageWorkers w = workers.get();
        SimResampleInfoProvider id = dataset.dataIdentifier();
        // only primary storage is looked at before the secondary permit is taken: a secondary stall holds at most the
        // secondary permits' workers
        return ResultsInProgress.guard(dataset, () -> w.call(dataset.share(), what, () -> store.fenicsBundleOnPrimary(id) || store.onPrimary(id) ? read.call()
                : w.onSecondary(what, read)));
    }
}
