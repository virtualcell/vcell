package org.vcell.restq.health;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.restq.v2.ApiAreas;
import org.vcell.restq.v2.data.SimulationDataStore;
import org.vcell.restq.v2.data.StorageReadiness;

/**
 * Readiness: primary simulation storage answers (docs/api-v2-dataset-metadata-design.md §3.4, DM-23), on pods that
 * serve the {@code data} area: a {@code stat} of the primary root on its own thread within
 * {@code vcell.api.data.health-timeout}, holding one thread however long storage stalls
 * ({@link SimulationDataStore#storageReadiness()}). DOWN, with the reason, also when the root is not configured.
 *
 * <p>On a pod that does not serve the data area it is UP and says so ({@code served: false}) without touching
 * storage: core pods must not go unready with storage. Secondary storage is not probed, and worker saturation is a
 * metric, not readiness. There is no liveness check of storage: restarting a pod does not unstick NFS.
 */
@Readiness
@ApplicationScoped
public class StorageReadinessCheck implements HealthCheck {

    static final String NAME = "simulation-storage";

    @Inject
    ApiAreas apiAreas;

    @Inject
    SimulationDataStore dataStore;

    @Override
    public HealthCheckResponse call() {
        if (!apiAreas.serves(Capabilities.AREA_DATA)) {
            return HealthCheckResponse.named(NAME).withData("served", false).up().build();
        }
        StorageReadiness.Result result = dataStore.storageReadiness();
        return result.up()
                ? HealthCheckResponse.named(NAME).withData("served", true).up().build()
                : HealthCheckResponse.named(NAME).withData("served", true).withData("error", result.reason()).down().build();
    }
}
