package cbit.vcell.client;

import java.net.URI;
import java.net.URISyntaxException;

import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.VCDocumentInfo;

/**
 * What the Publish menu item does since API v2 Phase 4 (docs/api-v2-database-families-design.md §2.7, §4.1): a
 * model's owner no longer publishes it; a VCell curator publishes it with its publication, through the publication
 * workflow, once the owner has made the version public and archived it. The menu item explains these steps and opens
 * the website's publications pages; the desktop never sends RPC's owner-publish (B2 {@code PUBLISH}), whatever the
 * server.
 */
public final class PublicationWorkflow {

    /** The website's publications pages (webapp-ng's {@code publications} route). */
    static final String PUBLICATIONS_PATH = "/publications";

    private PublicationWorkflow() {
    }

    /** The steps, for the selected version (or in general when none is selected). */
    public static String explanation(VCDocumentInfo document) {
        String which = document == null ? "a model"
                : "'" + document.getVersion().getName() + "' (saved " + document.getVersion().getDate() + ", "
                + typeName(document) + " ID " + document.getVersion().getVersionKey() + ")";
        return "Models are published by a VCell curator, together with their publication; the VCell desktop no "
                + "longer publishes a model itself.\n\n"
                + "To have " + which + " published:\n"
                + "  1. Make this version public: Permissions... > Public.\n"
                + "  2. Archive this version: Archive. Archiving cannot be undone.\n"
                + "  3. Ask a VCell curator to publish it with its publication, on the Publications pages of the "
                + "VCell website.\n\n"
                + "A curator can publish only versions that are public and archived.";
    }

    /**
     * The website's publications pages on the server this desktop is connected to: the website is served from the
     * same host and port as the API.
     *
     * @param http true for a plain-HTTP server (a developer's), false for HTTPS
     */
    public static URI publicationsUri(String apiHost, Integer apiPort, boolean http) throws URISyntaxException {
        String scheme = http ? "http" : "https";
        boolean defaultPort = apiPort == null || apiPort <= 0 || (http ? apiPort == 80 : apiPort == 443);
        return new URI(scheme, null, apiHost, defaultPort ? -1 : apiPort, PUBLICATIONS_PATH, null, null);
    }

    private static String typeName(VCDocumentInfo document) {
        if (document instanceof BioModelInfo) {
            return "BioModel";
        }
        if (document instanceof MathModelInfo) {
            return "MathModel";
        }
        return "document";
    }
}
