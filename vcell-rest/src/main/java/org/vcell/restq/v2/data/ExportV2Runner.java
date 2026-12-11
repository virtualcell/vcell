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
import org.vcell.api.dto.exports.ExportSelections;
import org.vcell.api.dto.exports.TableExportRequest;
import org.vcell.api.mapping.data.ClientFunctions;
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
 *   <li>The export runs on the managed executor, at most {@value #TIMEOUT_SETTING} (4 h); past it the job fails.</li>
 * </ol>
 *
 * <p>Not yet (later steps of the design): display masks (§4.2; images and animations have none yet), N5 under random
 * keys (§4.7; a v2 N5 export fails), the retention sweeper (§4.5).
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

    private DataServerImpl dataServer() throws Exception {
        if (dataServer == null) {
            synchronized (this) {
                if (dataServer == null) {
                    String primary = PropertyLoader.getRequiredProperty(PropertyLoader.primarySimDataDirInternalProperty);
                    String secondary = PropertyLoader.getRequiredProperty(PropertyLoader.secondarySimDataDirInternalProperty);
                    dataServer = new DataServerImpl(new DataSetControllerImpl(null, new File(primary), new File(secondary)),
                            new ExportServiceImpl());
                }
            }
        }
        return dataServer;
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
            // the row cannot be read or claimed: the job stays assembling until the active limit's stale time frees it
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
        events.registerV2Job(id, prepared.requester(), dataId, format);
        CompletableFuture<Void> export = CompletableFuture.runAsync(() -> {
            try {
                ExportServiceImpl.makeRemoteFile(prepared.outputContext(), prepared.requester(), dataServer(),
                        prepared.specs(), events, id, prepared.dir().toString() + File.separator, prepared.urlBase());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, executor).orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
        return export.exceptionally(e -> {
            Throwable cause = e instanceof java.util.concurrent.CompletionException && e.getCause() != null ? e.getCause() : e;
            String problem;
            if (cause instanceof TimeoutException) {
                lg.error("export job {} did not finish within {}", id, timeout);
                problem = "The export did not finish within " + describe(timeout) + ".";
            } else {
                lg.error("export job {} failed", id, cause);
                problem = "The export failed.";
            }
            // ExportServiceImpl fires its own failure first when it fails; then the job has no user left and this
            // one is logged and dropped by the controller, and the row is final either way
            try {
                events.fireExportFailed(id, dataId, format, problem);
            } catch (RuntimeException ex) {
                lg.error("export job {}: its failure event was not sent", id, ex);
                fail(id, problem);
            }
            return null;
        });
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
    record Prepared(User requester, ExportSpecs specs, OutputContext outputContext, Path dir, String urlBase) {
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
        if (body instanceof TableExportRequest t && t.geometry() instanceof ExportSelections) {
            VCSimulationDataIdentifier vcd = new VCSimulationDataIdentifier(
                    new VCSimulationIdentifier(first.dataSimulationKey(), first.owner()), first.jobIndex());
            mesh = dataServer().getMesh(requester, vcd);
        }
        ExportSpecs specs = ExportRequestMapper.toExportSpecs(row.format(), body, refs::get, times, mesh);
        Path dir = exportDir().resolve(Long.toString(row.id()));
        Files.createDirectories(dir);
        String origin = publicOrigin.map(o -> o.endsWith("/") ? o.substring(0, o.length() - 1) : o).orElse("http://localhost");
        String urlBase = origin + ApiV2.PATH + "/data/exports/" + row.id() + "/file/";
        return new Prepared(requester, specs, new OutputContext(functions.outputFunctions()), dir, urlBase);
    }
}
