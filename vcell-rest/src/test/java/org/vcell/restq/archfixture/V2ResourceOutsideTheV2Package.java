package org.vcell.restq.archfixture;

import io.quarkus.arc.profile.IfBuildProfile;
import io.quarkus.security.Authenticated;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.vcell.api.dto.users.Preferences;

/**
 * Negative-control fixture for {@code ApiV2ArchitectureTest}: an /api/v2 resource outside
 * {@code org.vcell.restq.v2}, which the package rule must reject. Never registered as an endpoint
 * (the build profile never exists).
 */
@IfBuildProfile("archunit-fixture-never-active")
@Path("/api/v2/archunit-fixtures/outside")
@Authenticated
public class V2ResourceOutsideTheV2Package {
    @GET
    public Preferences get() {
        return null;
    }
}
