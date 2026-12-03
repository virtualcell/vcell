package org.vcell.restq.v2;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v2.data.SimulationDataStore;

/**
 * Startup test of the production configuration of a core pod, {@code VCELL_API_AREAS=core} (D-22 condition 1;
 * design §3.2, §3.5 stage B): the pod starts, serves the core area, and refuses the data area with the gate's
 * {@code 404 about:blank}, a {@code WARN} line and the counter.
 */
@QuarkusTest
@TestProfile(CoreAreaOnlyTest.CoreAreaOnly.class)
public class CoreAreaOnlyTest {

    public static class CoreAreaOnly implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(ApiAreas.SETTING, "core");
        }
    }

    @Inject
    MetricRegistry metrics;

    @Inject
    SkippedJobs skippedJobs;

    @Inject
    BeanManager beanManager;

    @Test
    public void servesTheCoreArea() {
        AreaSwitchSupport.assertAllowed("/api/v2/capabilities", "core", "core", metrics).statusCode(200);
    }

    @Test
    public void refusesTheDataArea() {
        AreaSwitchSupport.assertRefused("/api/v2/data/simulations/1/jobs/0/info", "data", "core", metrics);
        AreaSwitchSupport.assertRefused("/api/v2/data", "data", "core", metrics);
    }

    @Test
    public void capabilitiesListTheCoreAreaOnly() {
        given().get("/api/v2/capabilities").then().statusCode(200).body("areas", equalTo(List.of("core")));
    }

    @Test
    public void v1IsNotGated() {
        given().get("/api/v1/helloworld").then().statusCode(200);
    }

    @Test
    public void healthReadinessIsTheDatabaseAndLivenessIsTheProcess() {
        AreaSwitchSupport.assertHealth(false);
    }

    /**
     * The data area's scheduled jobs are skipped, so the scheduler does not build the data store on a core pod
     * (design §3.2). Waits for the first skip of the 5 s write-deadline job, or for the bean to appear (which is what
     * happens without the skip predicate), then checks both.
     */
    @Test
    public void theDataAreaJobsAreSkippedAndTheDataStoreIsNeverBuilt() {
        await().atMost(Duration.ofSeconds(15)).until(
                () -> skippedJobs.wasSkipped("data-field-write-deadline") || dataStoreInstance() != null);
        assertNull(dataStoreInstance(), "the scheduler built the data store on a core-only pod");
        assertTrue(skippedJobs.wasSkipped("data-field-write-deadline"));
    }

    /** The application-scoped data store's instance, if one was built; never builds one. */
    private Object dataStoreInstance() {
        Bean<?> bean = beanManager.resolve(beanManager.getBeans(SimulationDataStore.class));
        return beanManager.getContext(ApplicationScoped.class).get(bean);
    }
}
