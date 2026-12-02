package cbit.vcell.client;

import org.vcell.api.messaging.DocumentFamiliesV2Facade;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.VCDocumentInfo;

/**
 * What the Publish menu item does since API v2 Phase 4 (docs/api-v2-database-families-design.md §2.7, §4.1): a
 * model's owner no longer publishes it; a VCell curator publishes it with its publication, once the owner has made the
 * version public and archived it and has asked VCell support for it. The menu item explains these steps; the desktop
 * never sends RPC's owner-publish (B2 {@code PUBLISH}), whatever the server.
 *
 * <p>The website's publications pages are not offered as the place to ask: they need a sign-in and are read-only for
 * anyone who is not a curator. The channel is VCell support's address, the one Help > Contact VCell Support opens.
 */
public final class PublicationWorkflow {

    /** VCell support's address (Help > Contact VCell Support). */
    public static final String SUPPORT_EMAIL = DocumentFamiliesV2Facade.SUPPORT_EMAIL;

    private PublicationWorkflow() {
    }

    /** The steps, for the selected version (or in general when none is selected). */
    public static String explanation(VCDocumentInfo document) {
        String which = document == null ? "a model"
                : "'" + document.getVersion().getName() + "' (saved " + document.getVersion().getDate() + ", "
                + typeName(document) + " ID " + document.getVersion().getVersionKey() + ")";
        String id = document == null ? "the model's ID" : "its ID (" + document.getVersion().getVersionKey() + ")";
        return "Models are published by a VCell curator, together with their publication; the VCell desktop no "
                + "longer publishes a model itself.\n\n"
                + "To have " + which + " published:\n"
                + "  1. Make this version public: Permissions... > Public.\n"
                + "  2. Archive this version: Archive. Archiving cannot be undone.\n"
                + "  3. Contact VCell support (" + SUPPORT_EMAIL + ", or Help > Contact VCell Support) with the\n"
                + "     publication's reference and " + id + ", and ask for it to be published.\n\n"
                + "A curator can publish only versions that are public and archived. Published models are listed in\n"
                + "the Published folder of the database window.";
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
