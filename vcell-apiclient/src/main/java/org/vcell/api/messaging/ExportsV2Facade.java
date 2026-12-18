package org.vcell.api.messaging;

import cbit.rmi.event.ExportEvent;
import cbit.rmi.event.MessageEvent;
import cbit.vcell.export.server.ExportEnums.ExportProgressType;
import cbit.vcell.export.server.ExportFormat;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.HumanReadableExportData;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.events.ExportJobState;
import org.vcell.api.dto.exports.ExportJob;
import org.vcell.api.mapping.exports.ExportFormats;
import org.vcell.api.mapping.exports.ExportRequestMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * The desktop's exports over {@code /api/v2/data/exports} (docs/api-v2-exports-postprocessing-design.md §6): RPC D17
 * {@code makeRemoteFile} for an exact {@link VCSimulationDataIdentifier}, while the switch {@value #PROPERTY} is on
 * (default off: RPC, with its v0 completion events). With it on no export sends an RPC, so the events switch
 * ({@link V0EventsOnDemand}) never reads v0 for one: exports make no v0 call.
 *
 * <ul>
 *   <li><b>Start.</b> The specification becomes the format's request ({@link ExportRequestMapper#toRequest}) with only
 *   the user's functions the export uses and those they use; X1 is sent with a fresh {@code Idempotency-Key} (once
 *   more, same key, if no answer came); the {@code EXPORT_START} event is returned, as the v1 N5 call returns one.
 *   What v2 does not carry, or refuses, is a {@link DataAccessException} with the reason: no RPC fallback (D-25).</li>
 *   <li><b>Completion.</b> The export pod's {@code export-job} events arrive on the v2 event feed, but only once they
 *   are older than the feed's settle window (5 s, {@code vcell.eventlog.settle}). So each poll's events go through
 *   {@link #polled}: this session's exports are given the labels they were sent with (the feed's events have none; the
 *   local history reads them), and X2 (the job's row, which the export pod moves just before it writes the event, and
 *   which no settle window holds back) is read for each export as it runs, on the poll's tick: at every tick while it is young,
 *   then at most every tenth of its age, and at least every {@value #MAX_READ_INTERVAL_SECONDS} s
 *   ({@link #readInterval}); and
 *   for all of them after the feed resynchronized. A final state there becomes the event the feed would have given;
 *   {@code V2EventSession} delivers each export's final event once, whichever comes first.</li>
 *   <li><b>Fast poll.</b> While an export is outstanding ({@link #wantsFastPoll}), the event poll runs every second
 *   rather than every 3 s ({@code AsynchMessageManager}), so a finished export is seen sooner (exports design §7.4,
 *   decided 2026-12-18). An export counts for at most {@link #FAST_POLL_CEILING} from its start, final event or not.</li>
 *   <li><b>Download.</b> X3 through the session's client, streamed to a file ({@link #download}): no 2 GB limit.</li>
 * </ul>
 *
 * <p>N5 stays on v1 {@code POST /api/v1/export/N5} until the export pod runs v2 N5 (design step 9); merged datasets
 * stay on RPC (DM-16).
 */
public final class ExportsV2Facade {

    private static final Logger lg = LogManager.getLogger(ExportsV2Facade.class);

    /**
     * The switch: {@code true} sends exports to v2 (with {@value SimulationDataV2Facade#SWITCH_PROPERTY} also true).
     * Read on each call. Off (the default): RPC D17, and v1 for N5, as before.
     */
    public static final String PROPERTY = "vcell.desktop.dataV2.exports";

    /**
     * An export is read with X2 at least this often while it runs, and at most a tenth of its age apart
     * ({@link #readInterval}).
     */
    static final long MAX_READ_INTERVAL_SECONDS = 30;

    /** Between two X2 reads of an export, at most this fraction of its age (1/10): a tenth of its run, at worst. */
    static final long AGE_FRACTION = 10;

    /**
     * Two X2 reads of an export are at least this far apart, however often the feed is polled. X2 is read only on the
     * event poll's tick ({@link #polled}), never on a timer of its own: at the fast poll's 1 s pace a young export gets one
     * X2 read a tick; this is just under the tick so a tick that comes a little early still reads, and an immediate
     * re-poll (the feed's {@code hasMore}) does not read again.
     */
    static final long MIN_READ_INTERVAL_MILLIS = 900;

    /** At most this many X2 reads in one poll; the rest wait for the next. */
    static final int READS_PER_POLL = 10;

    /** At most this many exports followed; the oldest is forgotten first. */
    static final int FOLLOWED = 200;

    /**
     * The longest an export keeps the event poll fast ({@link #wantsFastPoll}), from its start, whether or not its final
     * event arrives: the export's own timeout ({@code vcell.export.timeout}, 4 h by default, which the desktop does not
     * know) or 30 minutes, whichever is less; so 30 minutes.
     */
    public static final java.time.Duration FAST_POLL_CEILING = java.time.Duration.ofMinutes(30);

    /**
     * The {@code OutputContext} functions an export of the named variables sends, checked against dataset {@code id};
     * null for none. {@code every}: all of them when the server accepts them all (as RPC's export receives them),
     * otherwise, and without it, those the variables use ({@link SimulationDataV2Facade#exportFunctions}).
     */
    @FunctionalInterface
    interface Functions {
        List<FunctionDefinition> of(VCSimulationDataIdentifier id, OutputContext outputContext, String[] names,
                boolean every) throws DataAccessException;
    }

    /** The server's limit on an X1 body ({@code vcell.api.data.export-body-max-bytes}'s default). */
    static final int BODY_MAX_BYTES = 262_144;

    /** An export this session started over v2. */
    private static final class Started {
        final String format;
        final HumanReadableExportData labels;
        /** When X1 accepted it (nanoClock); the fast poll's ceiling and the X2 read interval count from here. */
        final long startedAt;
        /** When X2 was last read for it; its start until then. */
        long readAt;

        Started(String format, HumanReadableExportData labels, long startedAt) {
            this.format = format;
            this.labels = labels;
            this.startedAt = startedAt;
            this.readAt = startedAt;
        }
    }

    private final SimulationDataClient client;
    private final Functions functions;
    private volatile BooleanSupplier enabled;
    private final LongSupplier nanoClock;
    /** By job id, oldest first; guarded by {@code this}. */
    private final Map<Long, Started> started = new LinkedHashMap<>();
    /** Told after an export starts (the event poll, to poll sooner); never null. */
    private volatile Runnable onStarted = () -> { };

    public static boolean enabledFromProperty() {
        return Boolean.parseBoolean(System.getProperty(PROPERTY, "false"))
                && Boolean.parseBoolean(System.getProperty(SimulationDataV2Facade.SWITCH_PROPERTY, "true"));
    }

    ExportsV2Facade(SimulationDataClient client, Functions functions) {
        this(client, functions, ExportsV2Facade::enabledFromProperty, System::nanoTime);
    }

    /** Tests: the switch and the clock (nanoseconds). */
    ExportsV2Facade(SimulationDataClient client, Functions functions, BooleanSupplier enabled, LongSupplier nanoClock) {
        this.client = client;
        this.functions = functions;
        this.enabled = enabled;
        this.nanoClock = nanoClock;
    }

    /**
     * The formats v2 exports as RPC does: tables (CSV, HDF5), images (GIF, JPEG), animations (animated GIF, QuickTime)
     * and volumes (NRRD, UCD, VTK, PLY). Images and animations carry no display mask: the export pod computes the one
     * the desktop would send (§4.2), so the request drops it. Not N5 (v1 until the export pod writes it, step 9).
     */
    static final java.util.Set<ExportFormat> FORMATS = java.util.Collections.unmodifiableSet(java.util.EnumSet.of(
            ExportFormat.CSV, ExportFormat.HDF5, ExportFormat.GIF, ExportFormat.FORMAT_JPEG, ExportFormat.ANIMATED_GIF,
            ExportFormat.QUICKTIME, ExportFormat.NRRD, ExportFormat.UCD, ExportFormat.VTK_IMAGE,
            ExportFormat.VTK_UNSTRUCT, ExportFormat.PLY));

    /** Whether {@link #makeRemoteFile} takes this export: the switch on, an exact simulation dataset, a {@link #FORMATS} format. */
    public boolean handles(ExportSpecs specs) {
        return enabled.getAsBoolean()
                && specs.getVCDataIdentifier() != null
                && specs.getVCDataIdentifier().getClass() == VCSimulationDataIdentifier.class
                && FORMATS.contains(specs.getFormat());
    }

    /** D17 over X1: the export's {@code EXPORT_START} event. */
    public ExportEvent makeRemoteFile(OutputContext outputContext, ExportSpecs specs) throws DataAccessException {
        ExportRequestMapper.ExportCall call;
        try {
            call = ExportRequestMapper.toRequest(specs);
        } catch (IllegalArgumentException e) {
            throw new DataAccessException("This export is not available: " + e.getMessage(), e);
        }
        VCSimulationDataIdentifier id = (VCSimulationDataIdentifier) specs.getVCDataIdentifier();
        VCSimulationDataIdentifier checked = checkedDataset(call.body(), id);
        String[] names = specs.getVariableSpecs().getVariableNames();
        Object body = ExportRequestMapper.withFunctions(call.body(), functions.of(checked, outputContext, names, true));
        if (bodyBytes(body) > BODY_MAX_BYTES) {
            // the functions the export does not use must not push it over the server's limit
            body = ExportRequestMapper.withFunctions(call.body(), functions.of(checked, outputContext, names, false));
        }
        String key = UUID.randomUUID().toString();
        ExportJob job;
        try {
            try {
                job = client.createExport(call.format(), body, key);
            } catch (ApiException e) {
                if (e.getCode() != 0) {
                    throw e;
                }
                // no answer: the same key makes a second try safe (the server answers the job it made, if it did)
                lg.warn("export: no answer to X1 ({}); sending it once more with the same Idempotency-Key", e.getMessage());
                job = client.createExport(call.format(), body, key);
            }
        } catch (ApiException e) {
            throw failure(e);
        }
        long jobId;
        try {
            jobId = Long.parseLong(job.exportJobId());
        } catch (NumberFormatException | NullPointerException e) {
            throw new DataAccessException("The export was accepted with an id this client cannot follow: " + job.exportJobId());
        }
        synchronized (this) {
            started.put(jobId, new Started(label(specs.getFormat()), specs.getHumanReadableExportData(), nanoClock.getAsLong()));
            while (started.size() > FOLLOWED) {
                Iterator<Long> oldest = started.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
        }
        try {
            onStarted.run();   // outside this object's monitor: the poll's scheduler takes its own lock
        } catch (RuntimeException e) {
            lg.warn("export: telling the event poll that export {} started failed", jobId, e);
        }
        ExportEvent event = new ExportEvent(this, jobId, null, specs.getVCDataIdentifier(), ExportProgressType.EXPORT_START,
                label(specs.getFormat()), "", 0.0);
        event.setHumanReadableExportData(specs.getHumanReadableExportData());
        return event;
    }

    /**
     * The dataset the server checks a request's functions against (its first simulation and job, {@code
     * ExportV2Runner.prepare}): for a table export of other simulations or scans that need not be {@code viewed}.
     */
    static VCSimulationDataIdentifier checkedDataset(Object body, VCSimulationDataIdentifier viewed) {
        if (body instanceof org.vcell.api.dto.exports.TableExportRequest t && t.simulations() != null
                && !t.simulations().isEmpty() && t.simulations().get(0) != null
                && t.simulations().get(0).simulationId() != null) {
            org.vcell.api.dto.exports.TableSimulation first = t.simulations().get(0);
            int job = first.jobIndexes() == null || first.jobIndexes().isEmpty() ? 0 : first.jobIndexes().get(0);
            return new VCSimulationDataIdentifier(new cbit.vcell.solver.VCSimulationIdentifier(
                    new KeyValue(first.simulationId()), viewed.getVcSimID().getOwner()), job);
        }
        return viewed;
    }

    /** The request's size as JSON, as the client sends it; 0 if it cannot be measured (the server decides). */
    static long bodyBytes(Object body) {
        try {
            return new org.vcell.restclient.CustomObjectMapper().writeValueAsBytes(body).length;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Whether {@link #download} fetches {@code location}: an X3 download of this API. */
    public boolean downloads(String location) {
        return client.isExportDownload(location);
    }

    /**
     * X3: the export at {@code location} streamed into {@code target}, its size returned. {@code cancelled} stops it; a
     * partial file is deleted.
     */
    public long download(String location, Path target, BooleanSupplier cancelled) throws DataAccessException {
        try {
            return client.downloadExport(location, target, cancelled);
        } catch (ApiException e) {
            try {
                java.nio.file.Files.deleteIfExists(target);
            } catch (java.io.IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            if (cancelled.getAsBoolean()) {
                throw new DataAccessException("Download cancelled", e);
            }
            throw failure(e);
        }
    }

    /**
     * The time between two X2 reads of an export {@code ageNanos} old: a tenth of its age, at least
     * {@value #MIN_READ_INTERVAL_MILLIS} ms and at most {@value #MAX_READ_INTERVAL_SECONDS} s. A young export is read at
     * every poll (the poll's tick is 1 s apart while an export is outstanding, 3 s otherwise), so its completion is seen at the first poll after the export pod records it;
     * a long one costs a read every 30 s.
     */
    static long readInterval(long ageNanos) {
        long tenth = Math.max(0, ageNanos) / AGE_FRACTION;
        return Math.min(TimeUnit.SECONDS.toNanos(MAX_READ_INTERVAL_SECONDS),
                Math.max(TimeUnit.MILLISECONDS.toNanos(MIN_READ_INTERVAL_MILLIS), tenth));
    }

    /**
     * One event poll's v2 events, of {@code caller}: this session's exports among them are given their labels, and a
     * final one ends the following; returned, the events of exports X2 found finished, each followed export read when
     * its {@link #readInterval} has passed since its last read (or after {@code resync}, every followed export), at
     * most {@value #READS_PER_POLL} a poll. A failed read is tried again at its next interval.
     */
    public List<MessageEvent> polled(List<MessageEvent> events, boolean resync, User caller) {
        long now = nanoClock.getAsLong();
        List<Long> due = new ArrayList<>();
        synchronized (this) {
            if (started.isEmpty()) {
                return List.of();
            }
            for (MessageEvent event : events) {
                if (event instanceof ExportEvent export) {
                    Started s = started.get(export.getJobID());
                    if (s == null) {
                        continue;
                    }
                    if (export.getHumanReadableData() == null) {
                        export.setHumanReadableExportData(s.labels);
                    }
                    if (isFinal(export)) {
                        started.remove(export.getJobID());
                    }
                }
            }
            for (Map.Entry<Long, Started> e : started.entrySet()) {
                if (due.size() >= READS_PER_POLL) {
                    break;
                }
                Started s = e.getValue();
                if (resync || now - s.readAt >= readInterval(now - s.startedAt)) {
                    due.add(e.getKey());
                    s.readAt = now;   // not read again before its next interval, whatever the answer
                }
            }
        }
        List<MessageEvent> found = new ArrayList<>();
        for (long jobId : due) {
            ExportJob job;
            try {
                job = client.getExport(Long.toString(jobId));
            } catch (ApiException e) {
                if (e.getCode() == 404) {
                    synchronized (this) {
                        started.remove(jobId);   // not this caller's, or gone: nothing to wait for
                    }
                } else {
                    lg.warn("export: reading export job {} failed (HTTP {}); tried again at its next read", jobId,
                            e.getCode());
                }
                continue;
            }
            ExportEvent event = eventOf(jobId, job, caller, client::exportLocation);
            if (event != null) {
                Started s;
                synchronized (this) {
                    s = started.remove(jobId);
                }
                if (s != null) {
                    event.setHumanReadableExportData(s.labels);
                    found.add(event);
                }
            }
        }
        return found;
    }

    /** The event a final X2 state stands for (what the export pod's event carries); null while it runs. */
    static ExportEvent eventOf(long jobId, ExportJob job, User caller, java.util.function.UnaryOperator<String> locations) {
        ExportProgressType type;
        String location;
        Double progress;
        if (job.state() == ExportJobState.COMPLETED && job.file() != null) {
            type = ExportProgressType.EXPORT_COMPLETE;
            location = locations.apply(job.file().location());   // X2's is a path on this API
            progress = 1.0;
        } else if (job.state() == ExportJobState.FAILED) {
            type = ExportProgressType.EXPORT_FAILURE;
            location = job.problem() == null ? "The export failed." : job.problem();
            progress = null;
        } else {
            return null;
        }
        ExportFormat format = ExportFormats.fromPath(job.format());
        return new ExportEvent(ExportsV2Facade.class, jobId, caller, job.dataId(),
                job.simulationId() == null ? null : new KeyValue(job.simulationId()), type,
                format == null ? job.format() : label(format), location, progress);
    }

    /**
     * The format as the export pod's final events name it (ExportServiceImpl's {@code fileFormat}), so an event built
     * here and the feed's land on the same row of the local history: CSV for CSV and HDF5, MOV, GIF for both GIFs,
     * JPEG, NRRD; the volume formats have none (null), as there.
     */
    static String label(ExportFormat format) {
        return switch (format) {
            case CSV, HDF5 -> "CSV";
            case QUICKTIME -> "MOV";
            case GIF, ANIMATED_GIF -> "GIF";
            case FORMAT_JPEG -> "JPEG";
            case NRRD -> "NRRD";
            case N5 -> cbit.vcell.export.server.N5Specs.n5Suffix.toUpperCase();
            default -> null;
        };
    }

    /**
     * Whether the event poll should run at its fast interval: some export this session started over v2 has had no final
     * event (nor a final X2 state, nor a {@code 404}) and started less than {@link #FAST_POLL_CEILING} ago.
     */
    public synchronized boolean wantsFastPoll() {
        long now = nanoClock.getAsLong();
        long ceiling = FAST_POLL_CEILING.toNanos();
        for (Started s : started.values()) {
            if (now - s.startedAt < ceiling) {
                return true;
            }
        }
        return false;
    }

    /** Who is told after an export starts ({@code AsynchMessageManager}, to poll sooner); null: no one. */
    public void setOnStarted(Runnable onStarted) {
        this.onStarted = onStarted == null ? () -> { } : onStarted;
    }

    /**
     * A reconnect's new facade takes over the exports {@code previous} (the old connection's) was following, so their
     * completions still get labels and X2 reads.
     */
    public void adopt(ExportsV2Facade previous) {
        if (previous == this) {
            return;
        }
        Map<Long, Started> taken;
        synchronized (previous) {
            taken = new LinkedHashMap<>(previous.started);
            previous.started.clear();
        }
        synchronized (this) {
            taken.forEach(started::putIfAbsent);
        }
    }

    private static boolean isFinal(ExportEvent event) {
        return event.getEventType() == ExportProgressType.EXPORT_COMPLETE
                || event.getEventType() == ExportProgressType.EXPORT_FAILURE;
    }

    /** Tests: the switch, without a JVM-wide property (test classes run in parallel). */
    void enabledForTests(BooleanSupplier enabled) {
        this.enabled = enabled;
    }

    /** Tests: the exports followed. */
    synchronized List<Long> followed() {
        return new ArrayList<>(started.keySet());
    }

    /** A v2 failure as the export dialog shows it: {@code 401} asks to sign in; the rest as the data facade's. */
    static DataAccessException failure(ApiException e) {
        if (e.getCode() == 401) {
            return new DataAccessException("Sign in to export.", e);
        }
        return SimulationDataV2Facade.failure("Export", e);
    }
}
