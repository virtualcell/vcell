package org.vcell.api.messaging;

import java.util.concurrent.atomic.AtomicLong;

import org.vcell.api.dto.events.ExportJobState;
import org.vcell.util.DataAccessException;

/**
 * Tests outside this package (the event poll's, {@code AsynchMessageManagerV2PollTest}): an {@link ExportsV2Facade} on
 * a fake client and a fake clock, whose exports are started with {@link #start}. X2 answers that the export still runs.
 */
public final class ExportsV2Fixture {

    /** The facade's clock (nanoseconds); advance it to move time on. */
    public final AtomicLong clock = new AtomicLong();
    private final ExportsV2FacadeTest.Fake fake = new ExportsV2FacadeTest.Fake();
    public final ExportsV2Facade facade;

    public ExportsV2Fixture() {
        fake.next = ExportsV2FacadeTest.job("0", ExportJobState.ASSEMBLING, null, null);
        facade = new ExportsV2Facade(fake.client(), (id, oc, names, every) -> null, () -> true, clock::get);
    }

    /** Starts an export (X1 answers job {@code jobId}). */
    public void start(long jobId) throws DataAccessException {
        fake.createdId = Long.toString(jobId);
        facade.makeRemoteFile(null, ExportsV2FacadeTest.ucd(ExportsV2FacadeTest.SIM, "Ca"));
    }
}
