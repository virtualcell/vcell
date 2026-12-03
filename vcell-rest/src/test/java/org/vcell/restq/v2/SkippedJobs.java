package org.vcell.restq.v2;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.quarkus.scheduler.SkippedExecution;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;

/** Test bean: the identities of the scheduled jobs the scheduler has skipped so far (its {@link SkippedExecution} event). */
@Singleton
public class SkippedJobs {

    private final Set<String> skipped = ConcurrentHashMap.newKeySet();

    void onSkipped(@Observes SkippedExecution event) {
        skipped.add(event.triggerId);
    }

    /** True once the job with this identity has been skipped at least once. */
    public boolean wasSkipped(String identity) {
        return skipped.contains(identity);
    }
}
