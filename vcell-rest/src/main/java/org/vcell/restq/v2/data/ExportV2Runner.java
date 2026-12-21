package org.vcell.restq.v2.data;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import cbit.vcell.export.server.ExportServiceImpl;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.ExportJobDBTopLevel;
import cbit.vcell.modeldb.ExportJobRecord;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.arc.properties.IfBuildProperty;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.context.ManagedExecutor;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.exports.AnimationExportRequest;
import org.vcell.api.dto.exports.ExportSelections;
import org.vcell.api.dto.exports.ImageExportRequest;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.exports.ExportDisplayMasks;
import org.vcell.api.mapping.exports.ExportFormats;
import org.vcell.api.mapping.exports.ExportRequestMapper;
import org.vcell.restq.activemq.ExportRequestV2Message;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.restq.services.Exports.ServerExportEventController;
import org.vcell.restq.v2.ApiV2;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.UserInfo;

/**
 * The export pod's side of a v2 export (docs/api-v2-exports-postprocessing-design.md §4.3, build step 4): runs the
 * {@code vc_exportjob} row a {@link ExportRequestV2Message} names, with {@code ExportServiceImpl} unchanged, its output
 * in the v2 directory ({@code <exportJobId>/<fileName>}, {@value ExportJobsService#V2_DIR_SETTING}).
 *
 * <ol>
 *   <li>The row is the request, and the pod claims it ({@code assembling} → {@code started}, a conditional update)
 *       before anything else: a message for another site, for a row that is gone, or for one it cannot claim (another
 *       delivery has it, or rest-data failed it because the publish timed out and the broker delivered it later) is
 *       acknowledged and dropped.</li>
 *   <li>The request is resolved again, as its creator: read access on every simulation it names, its data
 *       simulation, results present ({@link SimulationDataStore#resolve}); the functions against the dataset
 *       ({@link ClientFunctions#resolve}). A refusal fails the row; nothing is exported.</li>
 *   <li>The owner is registered with the event controller ({@link ServerExportEventController#registerV2Job}), so its
 *       events find their user, and the event writer moves the row with them (on its own thread).</li>
 *   <li>The export runs on this pod's own pool ({@value #CONCURRENCY_SETTING}, default 2, at once), at most
 *       {@value #TIMEOUT_SETTING} (4 h) from its start; past it the job fails. Any failure of the run fails the row
 *       directly as well as through the events, and a sweep fails this site's jobs that have stopped changing.</li>
 * </ol>
 *
 * <p>Images and animations get each variable's display mask here, as the desktop computes it for RPC
 * ({@link ExportDisplayMasks}, §4.2). A completed export's directory is removed after its retention by
 * {@link ExportV2RetentionSweeper} (§4.5; off by default, when it only reports). Not yet (later steps of the design):
 * N5 under random keys (§4.7; a v2 N5 export fails).
 */
@ApplicationScoped
@IfBuildProperty(name = "vcell.exporter", stringValue = "true")
public class ExportV2Runner {

    private static final Logger lg = LogManager.getLogger(ExportV2Runner.class);

    /** The longest a v2 export may run (§4.3: 4 h). */
    public static final String TIMEOUT_SETTING = "vcell.export.timeout";

    @Inject
    AgroalConnectionFactory connectionFactory;

    @Inject
    SimulationDataStore store;

    @Inject
    ServerExportEventController events;

    @Inject
    ObjectMapper mapper;

    @Inject
    ManagedExecutor executor;

    @ConfigProperty(name = TIMEOUT_SETTING, defaultValue = "PT4H")
    Duration timeout;

    @ConfigProperty(name = ExportJobsService.V2_DIR_SETTING)
    Optional<String> v2Dir;

    /** The site's public origin, which the X3 location in the events is formed from (as N5's location is). */
    @ConfigProperty(name = "vcell.s3.export.baseURL")
    Optional<String> publicOrigin;

    private volatile ExportJobDBTopLevel db;
    private volatile DataServerImpl dataServer;
    private volatile Path v2DirForTesting;

    void setV2DirForTesting(Path dir) {
        this.v2DirForTesting = dir;
    }

    void setTimeoutForTesting(Duration timeout) {
        this.timeout = timeout;
    }

    /** For tests: the results the export reads (null: the configured simulation data directories). */
    void setDataServerForTesting(DataServerImpl server) {
        this.dataServer = server;
    }

    /** For tests: whether the job waits in this pod's queue for a slot (the stale sweep then re-stamps it). */
    boolean isQueuedForTesting(long id) {
        return this.queued.contains(id);
    }

    private ExportJobDBTopLevel db() {
        if (db == null) {
            synchronized (this) {
                if (db == null) {
                    db = new ExportJobDBTopLevel(connectionFactory);
                }
            }
        }
        return db;
    }

    /** Datasets the exporter keeps read ({@value #CACHE_DATASETS_SETTING}); see {@link #newDataServer}. */
    public static final String CACHE_DATASETS_SETTING = "vcell.export.cache-datasets";

    /** The data service's expiry ({@code SimDataServer}: 20 minutes). */
    static final long CACHE_EXPIRY_MS = 20 * Cachetable.minute;

    @ConfigProperty(name = CACHE_DATASETS_SETTING, defaultValue = "20")
    int cacheDatasets;

    DataServerImpl dataServer() throws Exception {
        if (dataServer == null) {
            synchronized (this) {
                if (dataServer == null) {
                    String primary = PropertyLoader.getRequiredProperty(PropertyLoader.primarySimDataDirInternalProperty);
                    String secondary = PropertyLoader.getRequiredProperty(PropertyLoader.secondarySimDataDirInternalProperty);
                    dataServer = newDataServer(new File(primary), new File(secondary));
                }
            }
        }
        return dataServer;
    }

    /**
     * The results the exports read: through a {@link Cachetable} of the datasets ({@code SimulationData}, with its
     * variables and its mesh), at most {@link #cacheDatasets} of them, each kept 20 minutes after its last use (the data
     * service's expiry). Without one every block read built the dataset again and read its mesh again, for each time of
     * each variable: on the 2026-12-18 soak that made a 26-time CSV export seconds slower than RPC's (design §7.4).
     *
     * <p>Blocks are not cached (each is read from its file once per export, as it was): the {@code Cachetable} counts a
     * dataset as {@value SimulationStorage#BYTES_PER_DATASET} bytes whatever its mesh holds, so its budget is an entry
     * count here, as in the data area's ({@link SimulationStorage}); blocks in it would make the count meaningless, and
     * one of more than a tenth of the budget is refused with a WARN and a stack trace, for each block of a large export.
     */
    DataServerImpl newDataServer(File primary, File secondary) throws java.io.FileNotFoundException {
        Cachetable cache = new Cachetable(CACHE_EXPIRY_MS, Math.max(1, cacheDatasets) * SimulationStorage.BYTES_PER_DATASET);
        return new DataServerImpl(new DataSetControllerImpl(cache, primary, secondary, false), new ExportServiceImpl());
    }

    Path exportDir() {
        Path testing = v2DirForTesting;
        if (testing != null) {
            return testing.toAbsolutePath().normalize();
        }
        return Paths.get(v2Dir.orElseThrow(() -> new IllegalStateException(ExportJobsService.V2_DIR_SETTING + " is not set")))
                .toAbsolutePath().normalize();
    }

    /**
     * Takes a v2 message and returns at once: the message's site and id are checked here, on the consumer's thread;
     * the row, the resolution and the export run on the managed executor (database and storage reads never on the
     * messaging thread).
     *
     * @return the job's work, done when the export has finished or failed, or when nothing was started (dropped, or
     *         failed before it ran); null when the message was dropped at once
     */
    public CompletableFuture<Void> run(ExportRequestV2Message message) {
        long id = ExportJobsService.parseId(message.exportJobId());
        String site = ExportJobsService.site();
        if (id <= 0 || !site.equals(message.site())) {
            lg.warn("v2 export request for another site or with an invalid id, dropped: {}", message);
            return null;
        }
        return CompletableFuture.supplyAsync(() -> start(id, site), executor)
                .thenCompose(export -> export == null ? CompletableFuture.completedFuture(null) : export);
    }

    /** Checks the row, resolves and registers the job, and starts the export; null when nothing was started. */
    CompletableFuture<Void> start(long id, String site) {
        ExportJobRecord row;
        try {
            row = db().get(id, site);
            if (row == null || row.state() != ExportJobRecord.State.ASSEMBLING || !db().claim(id)) {
                // no row, or another delivery has it, or rest-data failed it (queued too late): not run
                lg.info("export job {}: {}, not run", id, row == null ? "no row" : "not assembling (" + row.state() + ") or claimed");
                return null;
            }
        } catch (Exception e) {
            // the row cannot be read or claimed: the stale-job sweep fails it
            lg.error("export job {}: its row could not be read or claimed", id, e);
            return null;
        }
        Prepared prepared;
        try {
            prepared = prepare(row);
        } catch (Exception e) {
            String problem = e instanceof org.vcell.restq.v2.problems.ProblemException pe ? pe.detail()
                    : e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            lg.warn("export job {} refused before it ran: {}", id, problem, e);
            fail(id, problem);
            return null;
        }
        String format = row.format();
        VCSimulationDataIdentifier dataId = (VCSimulationDataIdentifier) prepared.specs().getVCDataIdentifier();
        try {
            events.registerV2Job(id, prepared.requester(), dataId, format);
        } catch (RuntimeException e) {
            lg.error("export job {} could not be registered", id, e);
            fail(id, "The export failed.");
            return null;
        }
        CompletableFuture<Void> result = new CompletableFuture<>();
        queued.add(id);   // until a slot takes it: the stale sweep re-stamps it (it is waiting, not stuck)
        try {
            exports().execute(() -> export(id, prepared, result));   // may wait in the pool's queue
        } catch (java.util.concurrent.RejectedExecutionException e) {
            queued.remove(id);
            result.completeExceptionally(e);   // shutting down
        }
        return result.exceptionally(e -> {
            Throwable cause = e instanceof java.util.concurrent.CompletionException && e.getCause() != null ? e.getCause() : e;
            String problem;
            if (cause instanceof TimeoutException) {
                lg.error("export job {} did not finish within {}", id, timeout);
                problem = "The export did not finish within " + describe(timeout) + ".";
            } else if (cause instanceof AlreadyFinal) {
                // failed while it waited in the pool's queue (the stale sweep): not run; its row keeps its problem
                lg.warn("export job {} was final before it could start, not run", id);
                problem = STALE_PROBLEM;
            } else {
                lg.error("export job {} failed", id, cause);
                problem = "The export failed.";
            }
            rowUpdater.forget(id);
            // the event (for listMyEvents) when the job still has its user; ExportServiceImpl fires its own failure
            // first when it fails, and then this one is logged and dropped by the controller
            try {
                events.fireExportFailed(id, dataId, format, problem);
            } catch (RuntimeException ex) {
                lg.error("export job {}: its failure event was not sent", id, ex);
            }
            // and the row, directly: a guarded update, a no-op when the event has already made it final
            fail(id, problem);
            return null;
        });
    }

    /**
     * Runs one export on a pool thread; its time ({@value #TIMEOUT_SETTING}) is counted from here, not from when it was
     * queued. Past it, {@code result} fails and the thread is interrupted (the exporter may not notice; its late
     * completion cannot move the row, which is final).
     */
    private void export(long id, Prepared prepared, CompletableFuture<Void> result) {
        queued.remove(id);
        java.util.function.LongConsumer before = beforeStartForTesting;
        if (before != null) {
            before.accept(id);
        }
        // the job may have waited in the pool's queue: a guarded update starts its time (the stale sweep counts from
        // here) and refuses a row made final meanwhile (failed by the sweep), which must not run
        try {
            if (!db().updateProgress(id, ExportJobRecord.State.STARTED, null)) {
                result.completeExceptionally(new AlreadyFinal());
                return;
            }
        } catch (Exception e) {
            lg.warn("export job {}: its start could not be recorded; run anyway", id, e);
        }
        java.util.function.LongConsumer after = afterStartForTesting;
        if (after != null) {
            after.accept(id);
        }
        running.incrementAndGet();
        Thread thread = Thread.currentThread();
        java.util.concurrent.ScheduledFuture<?> deadline = timer.schedule(() -> {
            if (result.completeExceptionally(new TimeoutException())) {
                thread.interrupt();
            }
        }, timeout.toMillis(), TimeUnit.MILLISECONDS);
        try {
            ExportServiceImpl.makeRemoteFile(prepared.outputContext(), prepared.requester(), dataServer(),
                    prepared.specs(), new Measuring(events, prepared.dir(), rowUpdater, () -> result.complete(null)), id,
                    prepared.dir().toString() + File.separator, prepared.urlBase());
            result.complete(null);
        } catch (Throwable e) {
            result.completeExceptionally(e);
        } finally {
            deadline.cancel(false);
            Thread.interrupted();   // a late interrupt must not reach the pool's next export
            running.decrementAndGet();
        }
    }

    /**
     * The event controller the exporter sees: the server's, except that a completion first measures the file it names,
     * on this (the export's) thread, for the row ({@link ExportJobRowUpdater#recordSize}).
     */
    static final class Measuring implements cbit.rmi.event.ExportEventController {
        private final ServerExportEventController delegate;
        private final Path dir;
        private final org.vcell.restq.services.Exports.ExportJobRowUpdater rows;
        private final java.util.function.BooleanSupplier claim;

        /**
         * {@code claim} ends the job as completed and says whether it did: false when it had already ended (timed
         * out). Claimed before the event is fired, so a completion and the timeout never both count.
         */
        Measuring(ServerExportEventController delegate, Path dir, org.vcell.restq.services.Exports.ExportJobRowUpdater rows,
                  java.util.function.BooleanSupplier claim) {
            this.delegate = delegate;
            this.dir = dir;
            this.rows = rows;
            this.claim = claim;
        }

        @Override
        public cbit.rmi.event.ExportEvent fireExportCompleted(long jobID, org.vcell.util.document.VCDataIdentifier vcdID, String format,
                                                             String location, ExportSpecs exportSpecs) {
            if (!claim.getAsBoolean()) {
                // the job timed out and its row is final: a late completion moves nothing (its file stays, unserved)
                lg.info("export job {}: completed after it ended, ignored", jobID);
                return null;
            }
            String name = org.vcell.restq.services.Exports.ExportJobRowUpdater.fileName(location);
            if (name != null) {
                try {
                    rows.recordSize(jobID, Files.size(dir.resolve(name)));
                } catch (java.io.IOException e) {
                    lg.warn("export job {}: its file {} could not be measured", jobID, name, e);
                }
            }
            cbit.rmi.event.ExportEvent event = delegate.fireExportCompleted(jobID, vcdID, format, location, exportSpecs);
            if (event == null) {
                rows.forget(jobID);   // no event, so the row updater never takes the size (the job ended meanwhile)
            }
            return event;
        }

        @Override
        public void addExportListener(cbit.rmi.event.ExportListener listener) {
            delegate.addExportListener(listener);
        }

        @Override
        public void fireExportAssembling(long jobID, org.vcell.util.document.VCDataIdentifier vcdID, String format) {
            delegate.fireExportAssembling(jobID, vcdID, format);
        }

        @Override
        public void fireExportEvent(cbit.rmi.event.ExportEvent event) {
            delegate.fireExportEvent(event);
        }

        @Override
        public void fireExportFailed(long jobID, org.vcell.util.document.VCDataIdentifier vcdID, String format, String message) {
            delegate.fireExportFailed(jobID, vcdID, format, message);
        }

        @Override
        public void fireExportProgress(long jobID, org.vcell.util.document.VCDataIdentifier vcdID, String format, double progress) {
            delegate.fireExportProgress(jobID, vcdID, format, progress);
        }

        @Override
        public void fireExportStarted(long jobID, org.vcell.util.document.VCDataIdentifier vcdID, String format) {
            delegate.fireExportStarted(jobID, vcdID, format);
        }
    }

    /**
     * Fails this site's jobs that are not final and have not changed for {@value #TIMEOUT_SETTING} plus an hour: their
     * export pod restarted or crashed mid-export (the message was acknowledged), their message was lost or expired, or
     * a final row update was lost. Without it X2 would never report them final. Only this site's rows; never deletes.
     */
    @io.quarkus.scheduler.Scheduled(identity = "export-v2-stale-jobs", every = "${vcell.export.stale-sweep-every:10m}",
            delayed = "1m", concurrentExecution = io.quarkus.scheduler.Scheduled.ConcurrentExecution.SKIP)
    void failStaleJobs() {
        if (!staleSweepEnabled) {
            return;
        }
        // a job waiting in this pod's queue is not stale: its time counts from its start, so re-stamp it first
        for (Long id : queued) {
            try {
                db().updateProgress(id, ExportJobRecord.State.STARTED, null);
            } catch (Exception e) {
                lg.warn("export job {}: its place in the queue could not be recorded", id, e);
            }
        }
        try {
            int n = db().failStale(ExportJobsService.site(), timeout.plusHours(1), STALE_PROBLEM);
            if (n > 0) {
                lg.warn("{} v2 export job(s) of site {} had not changed for {} and were failed", n, ExportJobsService.site(),
                        timeout.plusHours(1));
            }
        } catch (Exception e) {
            lg.error("the stale v2 export job sweep failed", e);
        }
    }

    static final String STALE_PROBLEM = "The export did not finish.";

    /** Jobs accepted by this pod and waiting for a pool slot. */
    private final java.util.Set<Long> queued = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** A queued job whose row was made final before it could start. */
    static final class AlreadyFinal extends RuntimeException {
        AlreadyFinal() {
            super("final before it started", null, false, false);
        }
    }

    /** For tests: run at the start of each export, on its pool thread, before the start is recorded. */
    private volatile java.util.function.LongConsumer beforeStartForTesting;

    /** For tests: run once the start is recorded, before the export runs. */
    private volatile java.util.function.LongConsumer afterStartForTesting;

    /** For tests (a method, so it reaches the bean through its CDI proxy): the hooks around an export's start. */
    void setStartHooksForTesting(java.util.function.LongConsumer before, java.util.function.LongConsumer after) {
        this.beforeStartForTesting = before;
        this.afterStartForTesting = after;
    }

    @ConfigProperty(name = "vcell.export.stale-sweep.enabled", defaultValue = "true")
    boolean staleSweepEnabled;

    /** Exports at once in this pod ({@value #CONCURRENCY_SETTING}); the rest wait their turn, their time not yet counted. */
    public static final String CONCURRENCY_SETTING = "vcell.export.concurrency";

    @ConfigProperty(name = CONCURRENCY_SETTING, defaultValue = "2")
    int concurrency;

    @Inject
    org.vcell.restq.services.Exports.ExportJobRowUpdater rowUpdater;

    private final java.util.concurrent.atomic.AtomicInteger running = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.ScheduledExecutorService timer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "export-v2-timeout");
        t.setDaemon(true);
        return t;
    });
    private volatile java.util.concurrent.ThreadPoolExecutor exports;

    private java.util.concurrent.ThreadPoolExecutor exports() {
        if (exports == null) {
            synchronized (this) {
                if (exports == null) {
                    java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
                    exports = new java.util.concurrent.ThreadPoolExecutor(concurrency, concurrency, 0L, TimeUnit.MILLISECONDS,
                            new java.util.concurrent.LinkedBlockingQueue<>(), r -> {
                                Thread t = new Thread(r, "export-v2-" + n.incrementAndGet());
                                t.setDaemon(true);
                                return t;
                            });
                }
            }
        }
        return exports;
    }

    @jakarta.annotation.PreDestroy
    void shutdown() {
        timer.shutdownNow();
        if (exports != null) {
            exports.shutdownNow();
        }
    }

    /** For tests: exports running now. */
    int runningForTesting() {
        return running.get();
    }

    static String describe(Duration d) {
        if (d.toHours() >= 1 && d.toMinutes() % 60 == 0) {
            return d.toHours() + (d.toHours() == 1 ? " hour" : " hours");
        }
        if (d.toMinutes() >= 1 && d.getSeconds() % 60 == 0) {
            return d.toMinutes() + (d.toMinutes() == 1 ? " minute" : " minutes");
        }
        return d.toMillis() + " ms";
    }

    private void fail(long id, String problem) {
        try {
            db().fail(id, problem);
        } catch (Exception e) {
            lg.error("export job {} could not be marked failed", id, e);
        }
    }

    /** A job ready to run. */
    static final class Prepared {
        private final User requester;
        private final ExportSpecs specs;
        private final OutputContext outputContext;
        private final Path dir;
        private final String urlBase;

        Prepared(User requester, ExportSpecs specs, OutputContext outputContext, Path dir, String urlBase) {
            this.requester = requester;
            this.specs = specs;
            this.outputContext = outputContext;
            this.dir = dir;
            this.urlBase = urlBase;
        }

        User requester() {
            return requester;
        }

        ExportSpecs specs() {
            return specs;
        }

        OutputContext outputContext() {
            return outputContext;
        }

        Path dir() {
            return dir;
        }

        String urlBase() {
            return urlBase;
        }
    }

    /** Resolution and mapping, before anything runs. */
    Prepared prepare(ExportJobRecord row) throws Exception {
        if (ExportFormats.path(cbit.vcell.export.server.ExportFormat.N5).equals(row.format())) {
            throw new IllegalStateException("N5 exports are not available through this interface yet.");
        }
        UserInfo info = new AdminDBTopLevel(connectionFactory).getUserInfo(new KeyValue(Long.toString(row.ownerKey())), true);
        User requester = new User(info.userid, info.id);
        Object body = mapper.readValue(row.request(), ExportJobsService.requestClass(row.format()));
        ExportJobsService.Shared shared = ExportJobsService.shared(body);

        // every simulation, again, as its creator: access may have changed since the request was accepted
        List<ResolvedDataset> resolved = new ArrayList<>();
        for (ExportJobsService.Named named : shared.simulations()) {
            resolved.add(store.resolve(requester, new KeyValue(named.simulationId()), named.jobIndexes().get(0)));
        }
        java.util.Map<String, ExportRequestMapper.SimulationRef> refs = new java.util.HashMap<>();
        for (int i = 0; i < resolved.size(); i++) {
            ResolvedDataset d = resolved.get(i);
            refs.put(shared.simulations().get(i).simulationId(), new ExportRequestMapper.SimulationRef(
                    new VCSimulationIdentifier(d.dataSimulationKey(), d.owner()), store.jobCount(d.simulationKey())));
        }
        ResolvedDataset first = resolved.get(0);
        DatasetInfo info0 = store.datasetInfo(first);
        ClientFunctions.Resolved functions = ClientFunctions.resolve(info0, shared.functions() == null ? List.of() : shared.functions());
        if (!functions.errors().isEmpty()) {
            throw new IllegalArgumentException(functions.errors().get(0).message());
        }
        double[] times = info0.times().stream().mapToDouble(Double::doubleValue).toArray();
        CartesianMesh mesh = null;
        VCSimulationDataIdentifier vcd = new VCSimulationDataIdentifier(
                new VCSimulationIdentifier(first.dataSimulationKey(), first.owner()), first.jobIndex());
        boolean images = body instanceof ImageExportRequest || body instanceof AnimationExportRequest;
        if (images || (body instanceof TableExportRequest t && t.geometry() instanceof ExportSelections)) {
            mesh = dataServer().getMesh(requester, vcd);
        }
        ExportSpecs specs = ExportRequestMapper.toExportSpecs(row.format(), body, refs::get, times, mesh);
        OutputContext outputContext = new OutputContext(functions.outputFunctions());
        if (images) {
            // §4.2: each variable's display mask, as the desktop computes it for RPC, from the dataset's variables as
            // it lists them with the request's functions (their domains), the mesh, and, for results that do not name
            // their compartments, the simulation's stored geometry
            ExportDisplayMasks.apply(specs, mesh, dataServer().getDataIdentifiers(outputContext, requester, vcd),
                    () -> geometryNames(connectionFactory, first.simulationKey()));
        }
        Path dir = exportDir().resolve(Long.toString(row.id()));
        Files.createDirectories(dir);
        String origin = publicOrigin.map(o -> o.endsWith("/") ? o.substring(0, o.length() - 1) : o).orElse("http://localhost");
        String urlBase = origin + ApiV2.PATH + "/data/exports/" + row.id() + "/file/";
        return new Prepared(requester, specs, outputContext, dir, urlBase);
    }

    /**
     * The sub-volume names of a simulation's stored geometry, by handle: what the desktop's
     * {@code SimulationWorkspaceModelInfo.getVolumeNameGeometry} reads from the open document, for results without a
     * {@code .subdomains} file (§4.2). Read from the simulation's math description's geometry.
     */
    static java.util.Map<Integer, String> geometryNames(AgroalConnectionFactory connections, KeyValue simulationKey)
            throws java.sql.SQLException {
        cbit.vcell.modeldb.SimulationTable sim = cbit.vcell.modeldb.SimulationTable.table;
        cbit.vcell.modeldb.MathDescTable math = cbit.vcell.modeldb.MathDescTable.table;
        cbit.vcell.modeldb.SubVolumeTable sv = cbit.vcell.modeldb.SubVolumeTable.table;
        String sql = "SELECT " + sv.handle.getQualifiedColName() + ", " + sv.name.getQualifiedColName()
                + " FROM " + sim.getTableName() + ", " + math.getTableName() + ", " + sv.getTableName()
                + " WHERE " + sim.id.getQualifiedColName() + " = ?"
                + " AND " + math.id.getQualifiedColName() + " = " + sim.mathRef.getQualifiedColName()
                + " AND " + sv.geometryRef.getQualifiedColName() + " = " + math.geometryRef.getQualifiedColName();
        Object lock = new Object();
        java.sql.Connection con = connections.getConnection(lock);
        try (java.sql.PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setLong(1, Long.parseLong(simulationKey.toString()));
            java.util.Map<Integer, String> names = new java.util.HashMap<>();
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    names.put(rs.getInt(1), rs.getString(2));
                }
            }
            if (names.isEmpty()) {
                throw new java.sql.SQLException("no stored geometry for simulation " + simulationKey);
            }
            return names;
        } finally {
            connections.release(con, lock);
        }
    }
}
