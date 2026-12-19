package org.vcell.restq.legacy;

import java.io.IOException;

import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.openapi.annotations.Operation;

import cbit.vcell.resource.ClientIdentification;
import cbit.vcell.resource.PropertyLoader;
import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code POST /api/v0/rpc}: what is left of the v0 RPC endpoint after RPC was removed (plan §5.1.2 item 3, D-26). It
 * answers only the legacy-client refusal ({@link LegacyClientRefusal}), byte for byte as vcell-api did, so an 8.1
 * desktop shows the site's one-line message instead of exception text.
 * <ul>
 * <li>Refused ({@code getPreferences}, switch on, client not 8.3 or later): {@code 500},
 * {@code application/octet-stream}, the deflated, serialized {@code RuntimeException} carrying the message.</li>
 * <li>Anything else (switch off, another method, an 8.3 or later client): {@code 404} with no body, as if the route
 * did not exist. There is no RPC service behind it to answer.</li>
 * </ul>
 * <p>
 * <b>Nothing from the request is deserialized.</b> The body is never read; only the {@code Method},
 * {@code VCell-Client-Version} and {@code username} headers are looked at. The call is not authenticated: the 8.1
 * desktop sends its legacy token as a bearer token, which is not an Auth0 JWT, so {@link LegacyRpcTenantResolver}
 * turns OIDC off for this path (otherwise every 8.1 call would be answered 401 before reaching here). The refusal
 * text is the same for every caller, a public notice; no data is served.
 * <p>
 * Hidden from the OpenAPI spec: no generated client calls it.
 */
@Path(LegacyRpcRefusalResource.PATH)
public class LegacyRpcRefusalResource {

	public static final String PATH = "/api/v0/rpc";

	@POST
	@PermitAll
	@Operation(hidden = true)
	public Response rpc(@HeaderParam("Method") String method,
			@HeaderParam(ClientIdentification.VERSION_HEADER) String clientVersion,
			@HeaderParam("username") String claimedUserName) throws IOException {
		String message = LegacyClientRefusal.clean(
				ConfigProvider.getConfig().getOptionalValue(PropertyLoader.legacyClientRefusalMessage, String.class).orElse(null));
		String refusal = LegacyClientRefusal.refusalFor(message, method, clientVersion);
		if (refusal == null) {
			return Response.status(Response.Status.NOT_FOUND).build();
		}
		LegacyClientRefusal.logRefusal(claimedUserName, clientVersion);
		return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
				.type(MediaType.APPLICATION_OCTET_STREAM_TYPE)
				.entity(LegacyClientRefusal.bodyFor(refusal))
				.build();
	}
}
