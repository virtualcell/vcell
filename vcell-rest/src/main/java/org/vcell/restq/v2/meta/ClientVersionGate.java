package org.vcell.restq.v2.meta;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import cbit.vcell.resource.ClientIdentification;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.metrics.Metadata;
import org.eclipse.microprofile.metrics.MetricRegistry;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.meta.ClientVersions;
import org.vcell.restq.v2.ApiV2;
import org.vcell.restq.v2.problems.ProblemResponses;

/**
 * The forced update of migration plan D-16 (decision C): an {@code /api/v2} request from a VCell desktop
 * ({@code VCell-Client: vcell-desktop}) whose {@code VCell-Client-Version} is below this site's minimum client version
 * ({@link ClientVersionSettings}) is answered {@code 426} with the {@code client-too-old} problem, whose detail says
 * where to download the current version. {@code GET /api/v2/version} ({@link VersionResource}) is never refused, so a
 * refused desktop can always read why.
 *
 * <p>Never refused: requests from other clients (pyvcell, the webapp, scripts), requests without the headers, and
 * requests whose version is not a known VCell version ({@code unknown}, malformed; {@link ClientVersions#isBelow}), as
 * are all requests while no minimum is set. {@code /api/v1} and {@code /api/v0} are not gated.
 *
 * <p>The first refusal of each client version is logged at {@code INFO}, later ones at {@code DEBUG}; every refusal is
 * counted ({@value #REFUSED_METRIC}). RFC 9110 asks a {@code 426} to name a protocol in {@code Upgrade}; there is no
 * protocol to name here (the upgrade is a new desktop), so none is sent.
 */
public class ClientVersionGate {

    private static final Logger lg = LogManager.getLogger(ClientVersionGate.class);

    /** The {@code VCell-Client} value of the VCell desktop. */
    public static final String DESKTOP = ClientIdentification.DESKTOP_CLIENT_NAME;

    /** Counter of desktop requests refused as below the minimum client version. */
    public static final String REFUSED_METRIC = "vcell_api_client_too_old";

    static final Metadata REFUSED = Metadata.builder()
            .withName(REFUSED_METRIC)
            .withDescription("/api/v2 requests from VCell desktops below this site's minimum client version "
                    + "(" + ClientVersionSettings.MINIMUM + "), answered 426 client-too-old.")
            .build();

    /** Client versions already logged at INFO (bounded: past it, every refusal is DEBUG only). */
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();
    static final int MAX_LOGGED_VERSIONS = 100;
    /** Longest part of a path that is logged. */
    static final int MAX_LOGGED_PATH = 200;

    @Inject
    ClientVersionSettings settings;

    @Inject
    ProblemResponses problemResponses;

    @Inject
    MetricRegistry metrics;

    @ServerRequestFilter(preMatching = true)
    public Response gate(ContainerRequestContext request) {
        String minimum = settings.minimumClientVersion();
        if (minimum == null) {
            return null;
        }
        String path = request.getUriInfo().getPath();
        if (!ApiV2.isV2Path(path) || isExempt(path)) {
            return null;
        }
        String client = request.getHeaderString(ClientIdentification.CLIENT_HEADER);
        String version = request.getHeaderString(ClientIdentification.VERSION_HEADER);
        if (!isRefused(client, version, minimum)) {
            return null;
        }
        metrics.counter(REFUSED).inc();
        String shown = ClientIdentification.clean(version, ClientIdentification.MAX_NAME_LENGTH);
        String line = "refused /api/v2 request from a VCell desktop below the minimum client version: version "
                + shown + " < " + minimum + " (" + request.getMethod() + " " + ClientIdentification.clean(path, MAX_LOGGED_PATH) + ")";
        if (LOGGED.size() < MAX_LOGGED_VERSIONS && LOGGED.add(shown)) {
            lg.info(line);
        } else if (lg.isDebugEnabled()) {
            lg.debug(line);
        }
        return problemResponses.of(ProblemType.CLIENT_TOO_OLD, detail(settings.downloadUrl()), null, null);
    }

    /** The {@code client-too-old} problem's detail, safe to show to a user. */
    public static String detail(String downloadUrl) {
        return "This version of VCell is no longer supported. Please download the current version from " + downloadUrl + ".";
    }

    /** {@code GET /api/v2/version} (with or without a trailing slash). */
    static boolean isExempt(String path) {
        return path.equals(VersionResource.PATH) || path.equals(VersionResource.PATH + "/");
    }

    /** A VCell desktop whose known version is below {@code minimum}. */
    static boolean isRefused(String client, String version, String minimum) {
        return client != null && DESKTOP.equals(client.trim()) && ClientVersions.isBelow(version, minimum);
    }
}
