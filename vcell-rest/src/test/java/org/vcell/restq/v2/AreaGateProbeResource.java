package org.vcell.restq.v2;

import io.quarkus.arc.properties.IfBuildProperty;
import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.openapi.annotations.Operation;

/**
 * A test-only endpoint in the data area, so {@link AreaGatePathNormalizationTest} can tell whether a request
 * reached a data-area resource. No real data endpoint exists yet (design §8 step 6). Built only in that test's
 * profiles ({@value #BUILD_PROPERTY}{@code =true}), so no other test, and no spec, ever sees it.
 */
@IfBuildProperty(name = AreaGateProbeResource.BUILD_PROPERTY, stringValue = "true")
@Path(AreaGateProbeResource.PATH)
public class AreaGateProbeResource {

    static final String BUILD_PROPERTY = "vcell.test.area-gate-probe";

    static final String PATH = "/api/v2/data/gate-probe";

    /** The body only this resource answers. */
    static final String REACHED = "reached-the-data-area-probe";

    @GET
    @PermitAll
    @Produces(MediaType.TEXT_PLAIN)
    @Operation(hidden = true)
    public String probe() {
        return REACHED;
    }
}
