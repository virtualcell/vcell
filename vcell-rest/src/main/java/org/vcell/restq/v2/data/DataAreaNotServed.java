package org.vcell.restq.v2.data;

import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.ScheduledExecution;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.restq.v2.ApiAreas;

/**
 * Skips the data area's scheduled jobs ({@link SimulationDataStore}'s write deadline and saturation check) on a pod
 * that does not serve the data area (D-22 stage B: {@code VCELL_API_AREAS=core}).
 *
 * <p>Without it, the scheduler would call those jobs through the bean's client proxy and so build the
 * {@link SimulationDataStore} on a core pod within seconds of startup, although a core pod must never build the data
 * area's beans (docs/api-v2-dataset-metadata-design.md §3.2). The jobs would do nothing there (nothing is reserved and
 * no worker pool exists), but the bean and its caches would exist. With the predicate the scheduler skips them before
 * it touches the bean.
 */
@Singleton
public class DataAreaNotServed implements Scheduled.SkipPredicate {

    private final boolean dataServed;

    @Inject
    public DataAreaNotServed(ApiAreas apiAreas) {
        this.dataServed = apiAreas.serves(Capabilities.AREA_DATA);
    }

    @Override
    public boolean test(ScheduledExecution execution) {
        return !dataServed;
    }
}
