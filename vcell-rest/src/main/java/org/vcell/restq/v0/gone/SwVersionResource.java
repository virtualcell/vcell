package org.vcell.restq.v0.gone;

import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.openapi.annotations.Operation;

import java.util.Optional;
import java.util.Set;

/**
 * {@code GET /swversion}, {@code /api/v0/swversion} and {@code /api/v0/}: the server's software version as plain text,
 * as vcell-api's {@code SWVersionRestlet} answered them (for example {@code Alpha_Version_8.3.20_build_01}, read from
 * {@code vcell.softwareVersion}). Older desktops read it at connect; master-line desktops read {@code /api/v2/version}
 * instead. vcell-api required the setting, so a server without it answers 500, as vcell-api would have failed.
 * Hidden from the OpenAPI spec.
 */
@Path("/")
@PermitAll
public class SwVersionResource {

	static final Set<String> PATHS = Set.of("/swversion", "/swversion/", "/api/v0", "/api/v0/",
			"/api/v0/swversion", "/api/v0/swversion/");

	@Inject
	@ConfigProperty(name = "vcell.softwareVersion")
	Optional<String> softwareVersion;

	static boolean isSwVersionPath(String path) {
		return path != null && PATHS.contains(path);
	}

	@GET
	@Path("swversion")
	@Operation(hidden = true)
	public Response swversion() {
		return version();
	}

	@GET
	@Path("api/v0/swversion")
	@Operation(hidden = true)
	public Response v0SwVersion() {
		return version();
	}

	@GET
	@Path("api/v0")
	@Operation(hidden = true)
	public Response v0Root() {
		return version();
	}

	private Response version() {
		String version = softwareVersion.map(String::trim).filter(v -> !v.isEmpty())
				.orElseThrow(() -> new IllegalStateException("vcell.softwareVersion is not set"));
		return Response.ok(version).type(GoneV0Filter.TEXT_PLAIN_UTF8).build();
	}
}
