package org.vcell.api.messaging;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.documents.AccessVisibility;
import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.api.dto.documents.SharedUser;
import org.vcell.api.dto.meta.Capabilities;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.documents.DocumentGeometriesMapper;
import org.vcell.api.mapping.documents.ReferencingDocumentMapper;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.ReferenceQueryResult;
import org.vcell.util.document.ReferenceQuerySpec;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.VersionInfo;
import org.vcell.util.document.VersionableType;

import cbit.vcell.numericstest.ModelGeometryOP;
import cbit.vcell.numericstest.TestSuiteOP;
import cbit.vcell.numericstest.TestSuiteOPResults;
import cbit.vcell.server.AccessChangeRefusedException;
import cbit.vcell.server.AccessChangeRefusedException.Reason;
import cbit.vcell.server.ChangedButNotRefreshedException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.DocumentAccessSetting.Visibility;
import cbit.vcell.server.ReferencingDocuments;

/**
 * The desktop's database-family calls (sharing, curation, references, document geometries) over {@code /api/v2}
 * when the server offers them, RPC otherwise (docs/api-v2-database-families-design.md §4.1, build step 7).
 * {@code LocalUserMetaDbServerMessaging} delegates these methods here; callers above it do not change, except the
 * permissions dialog, which reads and replaces a version's whole access setting ({@link #getDocumentAccess},
 * {@link #replaceDocumentAccess}), and the two reference dialogs, which show a flat list
 * ({@link #listReferencingDocuments}).
 *
 * <p><b>v2 or RPC, per feature group, once per session</b> (§4.1, D-16). The first call reads
 * {@code GET /api/v2/capabilities}, and the answer holds for this connection: a group is used over v2 only if it is
 * listed and the {@code core} area is served. A server without the endpoint (an older server), or no answer at all,
 * means RPC for every group for the session. The system property {@value #OVERRIDE_PROPERTY} overrides the check for
 * testing: {@code v2} (or {@code true}) uses every group, {@code rpc} (or {@code false}) none.
 *
 * <ul>
 *   <li>{@code documents.access}: the permissions dialog reads the access with its {@code ETag} and replaces it in one
 *       {@code PUT} with {@code If-Match}. The group methods ({@link #groupAddUser} ...) become read, modify, replace
 *       with {@code If-Match}.</li>
 *   <li>{@code documents.curation}: Archive is {@code PUT …/curation-status} with {@code archived}.</li>
 *   <li>{@code documents.references}: every page of #13 or #14.</li>
 *   <li>{@code documents.geometries}: {@code ModelGeometryOP} is #15 or #16.</li>
 * </ul>
 *
 * <p><b>Reads fall back to RPC per call</b> on a transport failure, a timeout, a {@code 5xx} or a refused token
 * ({@code 401}: a guest, whom RPC refuses too): references and document geometries. Any other problem is final: the
 * facade never repeats over RPC what the v2 policy refused ({@code 404}, {@code 403}). The access read has no RPC
 * counterpart that carries a tag, so its failure is reported (see {@link #getDocumentAccess}).
 *
 * <p><b>Writes never fall back</b> (access replace, archive): not after a refusal ({@code 4xx}), and not after an
 * ambiguous failure (a timeout or {@code 5xx} may have taken effect). The error is reported; see
 * {@link #replaceDocumentAccess} and {@link #curate}.
 *
 * <p><b>Publish is never sent</b> (§4.1, decided 2026-12-01): a curator publishes through the publication workflow, so
 * {@link #curate} refuses {@link CurateSpec#PUBLISH} whatever the server; released desktops keep RPC's owner-publish
 * until RPC retires.
 */
public class DocumentFamiliesV2Facade {

    private static final Logger lg = LogManager.getLogger(DocumentFamiliesV2Facade.class);

    /** Developer override of the capability check: {@code v2}/{@code true} or {@code rpc}/{@code false}. */
    public static final String OVERRIDE_PROPERTY = "vcell.api.v2.documents";

    /** The four Phase 4 feature groups the desktop switches (§4.1), each on its own. */
    public static final List<String> FEATURE_GROUPS = List.of(Capabilities.FEATURE_DOCUMENTS_ACCESS,
            Capabilities.FEATURE_DOCUMENTS_CURATION, Capabilities.FEATURE_DOCUMENTS_REFERENCES,
            Capabilities.FEATURE_DOCUMENTS_GEOMETRIES);

    /** The page size the reference dialogs ask for: the endpoint's maximum (§2.2). */
    static final int REFERENCE_PAGE_LIMIT = 500;

    /**
     * Pages after which a reference listing stops with an error instead of reading on: a guard against a server that
     * never ends the list, far beyond any real one (a page can be empty, §2.8, but every cursor moves on).
     */
    static final int MAX_REFERENCE_PAGES = 10_000;

    /** VCell support's address, as the desktop's Help > Contact VCell Support uses it. */
    public static final String SUPPORT_EMAIL = "vcell_support@uchc.edu";

    /** The text the desktop shows instead of sending B2 {@code PUBLISH}; the Publish menu says the same. */
    public static final String PUBLISH_BY_CURATOR_MESSAGE = "VCell no longer publishes a model from the desktop. "
            + "A VCell curator publishes it with its publication: make the version public (Permissions...), "
            + "archive it (Archive), then contact VCell support (" + SUPPORT_EMAIL + ", or Help > Contact VCell "
            + "Support) with the publication's reference and the model's ID, and ask for it to be published.";

    /**
     * The RPC calls this facade switches from, the v1 summary reads it answers with after a v2 write (P4-23: the
     * {@code GroupAccess} mapping stays in one place), as one seam: {@code LocalUserMetaDbServerMessaging} provides
     * them; tests use a fake.
     */
    public interface Legacy {
        VersionInfo groupAddUser(VersionableType type, KeyValue key, String userName, boolean hidden) throws DataAccessException;

        VersionInfo groupRemoveUser(VersionableType type, KeyValue key, String userName, boolean hidden) throws DataAccessException;

        VersionInfo groupSetPrivate(VersionableType type, KeyValue key) throws DataAccessException;

        VersionInfo groupSetPublic(VersionableType type, KeyValue key) throws DataAccessException;

        VCDocumentInfo curate(CurateSpec curateSpec) throws DataAccessException;

        ReferenceQueryResult findReferences(ReferenceQuerySpec rqs) throws DataAccessException;

        TestSuiteOPResults doTestSuiteOP(TestSuiteOP op) throws DataAccessException;

        /** The version's summary as the server has it now (v1 {@code …/summary}), mapped to the desktop's info. */
        VersionInfo readSummary(VersionableType type, KeyValue key) throws DataAccessException;
    }

    private final Legacy rpc;
    private final DocumentsClient v2;
    private final Supplier<String> override;
    private final Object decisionLock = new Object();
    private volatile Set<String> offered = null;
    private final AtomicBoolean fallbackLogged = new AtomicBoolean(false);

    /**
     * @param rpc      the RPC calls and v1 summary reads
     * @param v2       the v2 calls (with their timeouts, {@link DocumentsClient#of})
     * @param override the developer override's value (normally the system property), read once
     */
    public DocumentFamiliesV2Facade(Legacy rpc, DocumentsClient v2, Supplier<String> override) {
        this.rpc = rpc;
        this.v2 = v2;
        this.override = override == null ? () -> null : override;
    }

    /** Production wiring: the override is the system property {@value #OVERRIDE_PROPERTY}. */
    public DocumentFamiliesV2Facade(Legacy rpc, DocumentsClient v2) {
        this(rpc, v2, () -> System.getProperty(OVERRIDE_PROPERTY));
    }

    // ------------------------------------------------------------------ the decision

    /** True if this session uses /api/v2 for the feature group; decided for all four groups on the first call. */
    public boolean offers(String featureGroup) {
        Set<String> decided = offered;
        if (decided == null) {
            synchronized (decisionLock) {
                if (offered == null) {
                    offered = decide();
                }
                decided = offered;
            }
        }
        return decided.contains(featureGroup);
    }

    private Set<String> decide() {
        String forced = override.get();
        if (forced != null && !forced.isBlank()) {
            String f = forced.trim().toLowerCase();
            if (f.equals("v2") || f.equals("true")) {
                lg.warn("documents: /api/v2 forced by -D" + OVERRIDE_PROPERTY + "=" + forced + " (capability check skipped)");
                return Set.copyOf(FEATURE_GROUPS);
            }
            if (f.equals("rpc") || f.equals("false")) {
                lg.info("documents: RPC forced by -D" + OVERRIDE_PROPERTY + "=" + forced);
                return Set.of();
            }
            lg.warn("documents: ignoring -D" + OVERRIDE_PROPERTY + "=" + forced + " (use v2 or rpc)");
        }
        try {
            Capabilities capabilities = v2.getCapabilities();
            if (capabilities == null || !capabilities.servesArea(Capabilities.AREA_CORE)) {
                lg.info("documents: RPC for this session (the server does not serve the core area)");
                return Set.of();
            }
            List<String> groups = new ArrayList<>();
            for (String group : FEATURE_GROUPS) {
                if (capabilities.offersFeatureGroup(group)) {
                    groups.add(group);
                }
            }
            lg.info("documents: /api/v2 for " + groups + ", RPC for the rest (server " + capabilities.serverVersion() + ")");
            return Set.copyOf(groups);
        } catch (ApiException e) {
            // no capabilities endpoint (an older server: 404), no answer or a timeout: the older path, for the session
            lg.info("documents: RPC for this session (GET /api/v2/capabilities failed: " + problemText(e, problemOf(e)) + ")");
            return Set.of();
        } catch (RuntimeException e) {
            lg.warn("documents: RPC for this session (GET /api/v2/capabilities unreadable)", e);
            return Set.of();
        }
    }

    // ------------------------------------------------------------------ sharing

    /** True if the permissions dialog reads and replaces the whole access setting over v2 ({@code documents.access}). */
    public boolean replacesDocumentAccess() {
        return offers(Capabilities.FEATURE_DOCUMENTS_ACCESS);
    }

    /**
     * The access setting of one version with the {@code ETag} of this read (#1, #3, #5, #7), which the replace sends
     * back as {@code If-Match}. Only when {@link #replacesDocumentAccess()}.
     *
     * <p>A failed read is reported, not answered over RPC: RPC has no read of one version's access, and the summary
     * the desktop holds carries no tag, so a replace based on it could overwrite a change made elsewhere.
     */
    public DocumentAccessSetting getDocumentAccess(VersionableType type, KeyValue key) throws DataAccessException {
        requireAccessGroup();
        DocumentsClient.TaggedAccess read;
        try {
            read = v2.getAccess(type, key.toString());
        } catch (ApiException e) {
            throw refused("Reading the access of " + describe(type, key) + " failed", e);
        }
        return toSetting(read, type, key);
    }

    /**
     * Replaces the access of one version in one {@code PUT} (#2, #4, #6, #8), with {@code If-Match} from the read the
     * setting came from, and answers the version's summary as the server has it now. Refusals change nothing:
     * <ul>
     *   <li>{@code 412}: {@link AccessChangeRefusedException} {@link Reason#CHANGED_ELSEWHERE}: the access changed since
     *       it was read; the dialog reads it again;</li>
     *   <li>{@code 409 document-published}: {@link Reason#PUBLISHED};</li>
     *   <li>{@code 503}: {@link Reason#BUSY}: another change held the version; nothing was written;</li>
     *   <li>{@code 400}, {@code 413}: {@link Reason#INVALID}, one line per refused entry (an unknown user name ...);</li>
     *   <li>{@code 403}: {@link PermissionException}; {@code 404}: {@link ObjectNotFoundException};</li>
     *   <li>a transport failure, a timeout or another {@code 5xx}: a {@link DataAccessException} saying the change may
     *       or may not have been made. Never repeated, over v2 or RPC.</li>
     * </ul>
     */
    public VersionInfo replaceDocumentAccess(VersionableType type, KeyValue key, DocumentAccessSetting setting)
            throws DataAccessException {
        requireAccessGroup();
        if (setting.eTag() == null || setting.eTag().isBlank()) {
            // never a replace without If-Match: without it the last writer wins (the caller reads again first)
            throw new DataAccessException("The access of " + describe(type, key) + " was not changed: the server's answer "
                    + "carried no ETag to make the change conditional on. Open Permissions... again; if this repeats, "
                    + "contact VCell support.");
        }
        DocumentAccess body = toDto(setting);
        try {
            v2.replaceAccess(type, key.toString(), body, setting.eTag());
        } catch (ApiException e) {
            if (e.getCode() != 412 || !alreadyAsRequested(type, key, setting)) {
                throw accessChangeRefused(type, key, body, e);
            }
            // a 412 for a version that already has the requested access: the HTTP client resent a PUT whose first
            // copy took effect (the JDK client may retry any method), so the change was made
            lg.info("documents: PUT access of " + describe(type, key) + " answered 412, but the version already has the "
                    + "requested access; reported as done");
        }
        return summaryAfterChange(type, key, "The access of " + describe(type, key) + " was changed");
    }

    /** After a 412: one fresh read; true if the version already has exactly the access the request asked for. */
    private boolean alreadyAsRequested(VersionableType type, KeyValue key, DocumentAccessSetting requested) {
        try {
            return toSetting(v2.getAccess(type, key.toString()), type, key).sameAccess(requested);
        } catch (ApiException | DataAccessException | RuntimeException readFailed) {
            return false;
        }
    }

    /**
     * The version's summary read again after a change that was made. If that read fails, the change still stands:
     * {@link ChangedButNotRefreshedException} says so and suggests refreshing, rather than reporting a failure.
     */
    private VersionInfo summaryAfterChange(VersionableType type, KeyValue key, String what) throws DataAccessException {
        try {
            return rpc.readSummary(type, key);
        } catch (DataAccessException | RuntimeException e) {
            throw new ChangedButNotRefreshedException(what + ", but its details could not be read again ("
                    + e.getMessage() + "). Reconnect (Server > Reconnect) to refresh the list.", e);
        }
    }

    /** B19: over v2 ({@code documents.access}), read, add the user, replace with {@code If-Match}; RPC otherwise. */
    public VersionInfo groupAddUser(VersionableType type, KeyValue key, String userName, boolean hidden)
            throws DataAccessException {
        if (!replacesDocumentAccess()) {
            return rpc.groupAddUser(type, key, userName, hidden);
        }
        refuseHidden(hidden);
        DocumentAccessSetting current = getDocumentAccess(type, key);
        List<String> names = current.visibility() == Visibility.SHARED ? new ArrayList<>(current.memberNames()) : new ArrayList<>();
        if (!names.contains(userName)) {
            names.add(userName);
        }
        return replaceDocumentAccess(type, key, DocumentAccessSetting.shared(names).withETag(current.eTag()));
    }

    /** B20: over v2, read, remove the user (the last one makes the version private, as RPC does), replace. */
    public VersionInfo groupRemoveUser(VersionableType type, KeyValue key, String userName, boolean hidden)
            throws DataAccessException {
        if (!replacesDocumentAccess()) {
            return rpc.groupRemoveUser(type, key, userName, hidden);
        }
        refuseHidden(hidden);
        DocumentAccessSetting current = getDocumentAccess(type, key);
        if (current.visibility() != Visibility.SHARED || !current.memberNames().contains(userName)) {
            throw new DataAccessException("'" + userName + "' is not among the users " + describe(type, key) + " is shared with");
        }
        List<String> names = new ArrayList<>(current.memberNames());
        names.remove(userName);
        return replaceDocumentAccess(type, key, DocumentAccessSetting.shared(names).withETag(current.eTag()));
    }

    /** B21: over v2, read for the tag, replace with private. */
    public VersionInfo groupSetPrivate(VersionableType type, KeyValue key) throws DataAccessException {
        if (!replacesDocumentAccess()) {
            return rpc.groupSetPrivate(type, key);
        }
        DocumentAccessSetting current = getDocumentAccess(type, key);
        return replaceDocumentAccess(type, key, DocumentAccessSetting.privateAccess().withETag(current.eTag()));
    }

    /** B22: over v2, read for the tag, replace with public. */
    public VersionInfo groupSetPublic(VersionableType type, KeyValue key) throws DataAccessException {
        if (!replacesDocumentAccess()) {
            return rpc.groupSetPublic(type, key);
        }
        DocumentAccessSetting current = getDocumentAccess(type, key);
        return replaceDocumentAccess(type, key, DocumentAccessSetting.publicAccess().withETag(current.eTag()));
    }

    /**
     * The whole-setting calls exist only over v2: on a server without {@code documents.access} the desktop changes
     * access one user at a time over RPC (the callers check {@link #replacesDocumentAccess()} first).
     */
    private void requireAccessGroup() {
        if (!replacesDocumentAccess()) {
            throw new UnsupportedOperationException("this server does not offer " + Capabilities.FEATURE_DOCUMENTS_ACCESS);
        }
    }

    /** Hidden members are not on the wire (P4-3) and no desktop caller adds or removes them. */
    private static void refuseHidden(boolean hidden) throws DataAccessException {
        if (hidden) {
            throw new DataAccessException("hidden group members cannot be changed from the desktop");
        }
    }

    // ------------------------------------------------------------------ curation

    /**
     * B2. {@link CurateSpec#PUBLISH} is refused, whatever the server ({@link #PUBLISH_BY_CURATOR_MESSAGE}).
     * {@link CurateSpec#ARCHIVE} is {@code PUT …/curation-status} with {@code archived} ({@code documents.curation}),
     * then the summary as the server has it now; RPC otherwise. Refusals: {@code 409 curation-transition} (the
     * problem's detail names the allowed step), {@code 403} ({@link PermissionException}), {@code 404}
     * ({@link ObjectNotFoundException}); a transport failure, timeout or {@code 5xx} is reported as possibly done,
     * never repeated.
     */
    public VCDocumentInfo curate(CurateSpec curateSpec) throws DataAccessException {
        if (curateSpec.getCurateType() == CurateSpec.PUBLISH) {
            throw new DataAccessException(PUBLISH_BY_CURATOR_MESSAGE);
        }
        if (!offers(Capabilities.FEATURE_DOCUMENTS_CURATION)) {
            return rpc.curate(curateSpec);
        }
        VCDocumentInfo document = curateSpec.getVCDocumentInfo();
        VersionableType type = document.getVersionType();
        KeyValue key = document.getVersion().getVersionKey();
        try {
            v2.replaceCurationStatus(type, key.toString(), new CurationStatus(CurationState.ARCHIVED));
        } catch (ApiException e) {
            Problem problem = problemOf(e);
            if (isAmbiguous(e)) {
                throw new DataAccessException("Archiving " + describe(type, key) + " failed, and it may or may not have "
                        + "been archived (" + problemText(e, problem) + "). Reconnect (Server > Reconnect) to see its state.", e);
            }
            throw refused("Archiving " + describe(type, key) + " failed", e);
        }
        return (VCDocumentInfo) summaryAfterChange(type, key, describeCapitalized(type, key) + " was archived");
    }

    // ------------------------------------------------------------------ references

    /**
     * B6, flat: the document versions that use a geometry or a field data. Over v2 ({@code documents.references}),
     * every page of #13 or #14; on a transport failure, timeout, {@code 5xx} or {@code 401}, and on servers without
     * the group, RPC's graph flattened by {@link ReferencingDocumentMapper#toPage}, the helper the server's rows are
     * checked against, so both give the same list.
     */
    public ReferencingDocuments listReferencingDocuments(ReferenceQuerySpec rqs) throws DataAccessException {
        boolean fieldData = rqs.isExternalDataIdentiferType();
        if (!fieldData && !VersionableType.Geometry.equals(rqs.getVersionableType())) {
            throw new IllegalArgumentException("references are listed for a geometry or a field data, not " + rqs.getVersionableType());
        }
        if (offers(Capabilities.FEATURE_DOCUMENTS_REFERENCES)) {
            try {
                return readAllReferencePages(rqs.getKeyValue().toString(), fieldData);
            } catch (ApiException e) {
                if (!fallsBackPerCall(e)) {
                    throw refused("Finding the models that use " + (fieldData ? "this field data" : "this geometry") + " failed", e);
                }
                logFallback("GET referencing-documents", e);
            }
        }
        ReferenceQueryResult result = rpc.findReferences(rqs);
        return toDomain(List.of(ReferencingDocumentMapper.toPage(result, fieldData)));
    }

    private ReferencingDocuments readAllReferencePages(String id, boolean fieldData) throws ApiException, DataAccessException {
        List<ReferencingDocumentPage> pages = new ArrayList<>();
        String cursor = null;
        boolean restarted = false;
        while (true) {
            if (pages.size() >= MAX_REFERENCE_PAGES) {
                throw new DataAccessException("the server's list of referencing documents did not end after "
                        + MAX_REFERENCE_PAGES + " pages");
            }
            ReferencingDocumentPage page;
            try {
                page = fieldData
                        ? v2.listFieldDataReferencingDocuments(id, cursor, REFERENCE_PAGE_LIMIT)
                        : v2.listGeometryReferencingDocuments(id, cursor, REFERENCE_PAGE_LIMIT);
            } catch (ApiException e) {
                if (cursor == null || restarted || !SimulationControllerV2Facade.isInvalidCursor(e)) {
                    throw e;
                }
                // the cursor of the last page does not open here (another replica's key, a server restarted with a
                // new one): read the list again from its first page, once (review round 8, fix 3)
                lg.warn("documents: the server refused the paging cursor (invalid-cursor); reading the referencing documents again from the first page");
                restarted = true;
                pages.clear();
                cursor = null;
                continue;
            }
            pages.add(page);
            cursor = page == null ? null : page.nextCursor();
            if (cursor == null) {
                break;
            }
        }
        return toDomain(pages);
    }

    /**
     * Wire to domain: the rows of every page, in order; {@code hasUnlinkedReferences} if any page says so;
     * {@code unreadableCount} the sum of the pages' counts (§2.2: a client that wants the total sums the pages), null
     * when no page gave one. A row of a kind this client does not know cannot be opened and is left out.
     */
    static ReferencingDocuments toDomain(List<ReferencingDocumentPage> pages) {
        List<ReferencingDocuments.Row> rows = new ArrayList<>();
        boolean unlinked = false;
        Integer unreadable = null;
        for (ReferencingDocumentPage page : pages) {
            if (page == null) {
                continue;
            }
            if (page.items() != null) {
                for (ReferencingDocument item : page.items()) {
                    VersionableType type;
                    try {
                        type = ReferencingDocumentMapper.typeOf(item.kind());
                    } catch (IllegalArgumentException unknownKind) {
                        lg.warn("documents: a referencing document of a kind this client does not know is not shown (" + item.documentId() + ")");
                        continue;
                    }
                    rows.add(new ReferencingDocuments.Row(type, ReferencingDocumentMapper.documentKey(item), item.name(),
                            item.ownerName(), item.savedAt() == null ? null : Date.from(item.savedAt().toInstant()),
                            item.applicationName()));
                }
            }
            if (Boolean.TRUE.equals(page.hasUnlinkedReferences())) {
                unlinked = true;
            }
            if (page.unreadableCount() != null) {
                unreadable = (unreadable == null ? 0 : unreadable) + page.unreadableCount();
            }
        }
        return new ReferencingDocuments(rows, unlinked, unreadable);
    }

    // ------------------------------------------------------------------ document geometries

    /**
     * B5. {@code ModelGeometryOP} over v2 ({@code documents.geometries}): #15 for a BioModel, matched by application
     * name, or #16 for a MathModel; on a transport failure, timeout, {@code 5xx} or {@code 401}, RPC. Every other test
     * suite operation stays on RPC (the testing framework is not ported, §1.6).
     */
    public TestSuiteOPResults doTestSuiteOP(TestSuiteOP op) throws DataAccessException {
        if (op instanceof ModelGeometryOP geometryOP && offers(Capabilities.FEATURE_DOCUMENTS_GEOMETRIES)) {
            VCDocumentInfo document = geometryOP.getVCDocumentInfo();
            boolean bioModel = VersionableType.BioModelMetaData.equals(document.getVersionType());
            String id = document.getVersion().getVersionKey().toString();
            try {
                DocumentGeometries geometries = bioModel ? v2.listBioModelGeometries(id) : v2.listMathModelGeometries(id);
                return DocumentGeometriesMapper.toModelGeometryOPResults(geometries,
                        bioModel ? geometryOP.getBioModelApplicationName() : null);
            } catch (ApiException e) {
                if (!fallsBackPerCall(e)) {
                    throw refused("Reading the geometries of " + describe(document.getVersionType(), document.getVersion().getVersionKey()) + " failed", e);
                }
                logFallback("GET geometries", e);
            }
        }
        return rpc.doTestSuiteOP(op);
    }

    // ------------------------------------------------------------------ mapping

    /** Wire to domain: the visibility, member names and tag of a read. */
    static DocumentAccessSetting toSetting(DocumentsClient.TaggedAccess read, VersionableType type, KeyValue key)
            throws DataAccessException {
        DocumentAccess access = read == null ? null : read.access();
        if (access == null || access.visibility() == null || access.visibility() == AccessVisibility.UNKNOWN) {
            throw new DataAccessException("The server answered an access setting of " + describe(type, key)
                    + " this version of VCell does not know; update VCell to change it");
        }
        List<String> names = new ArrayList<>();
        if (access.sharedWith() != null) {
            for (SharedUser member : access.sharedWith()) {
                names.add(member.userName());
            }
        }
        Visibility visibility = switch (access.visibility()) {
            case PRIVATE -> Visibility.PRIVATE;
            case PUBLIC -> Visibility.PUBLIC;
            default -> Visibility.SHARED;
        };
        return new DocumentAccessSetting(visibility, visibility == Visibility.SHARED ? names : List.of(), read.eTag());
    }

    /** Domain to wire: a replace's body; members by name only (the server resolves them, §2.3). */
    static DocumentAccess toDto(DocumentAccessSetting setting) {
        return switch (setting.visibility()) {
            case PRIVATE -> new DocumentAccess(AccessVisibility.PRIVATE, List.of());
            case PUBLIC -> new DocumentAccess(AccessVisibility.PUBLIC, List.of());
            case SHARED -> new DocumentAccess(AccessVisibility.SHARED,
                    setting.memberNames().stream().map(name -> new SharedUser(null, name)).toList());
        };
    }

    // ------------------------------------------------------------------ problems

    /** The exception a refused replace of the access maps to (see {@link #replaceDocumentAccess}). */
    static DataAccessException accessChangeRefused(VersionableType type, KeyValue key, DocumentAccess body, ApiException e) {
        Problem problem = problemOf(e);
        String what = describe(type, key);
        if (e.getCode() == 503) {
            return new AccessChangeRefusedException(Reason.BUSY, "The access of " + what + " is being changed by another "
                    + "request. Nothing was changed; try again in a moment.", e);
        }
        if (isAmbiguous(e)) {
            return new DataAccessException("Changing the access of " + what + " failed, and the change may or may not "
                    + "have been made (" + problemText(e, problem) + "). Open Permissions... again to see the current access.", e);
        }
        if (e.getCode() == 412) {
            return new AccessChangeRefusedException(Reason.CHANGED_ELSEWHERE, "The access of " + what + " was changed "
                    + "elsewhere after it was read here. Nothing was changed; the dialog shows the current access, "
                    + "make your change again.", e);
        }
        ProblemType type409 = typeOf(problem);
        if (type409 == ProblemType.DOCUMENT_PUBLISHED) {
            return new AccessChangeRefusedException(Reason.PUBLISHED, what.substring(0, 1).toUpperCase() + what.substring(1)
                    + " is published. Published versions stay public, so their access cannot be changed.", e);
        }
        if (e.getCode() == 400 || e.getCode() == 413) {
            return new AccessChangeRefusedException(Reason.INVALID, invalidAccessText(problem, body, e), e);
        }
        return refused("Changing the access of " + what + " failed", e);
    }

    /** One line per refused entry, as the dialog's error list has always shown them ("Error adding user 'x' : ..."). */
    static String invalidAccessText(Problem problem, DocumentAccess body, ApiException e) {
        if (e.getCode() == 413) {
            return "Too many users: a version can be shared with at most " + DocumentAccess.MAX_SHARED_WITH + " users.";
        }
        if (problem == null || problem.errors() == null || problem.errors().isEmpty()) {
            return problemText(e, problem);
        }
        StringBuilder text = new StringBuilder();
        for (FieldError error : problem.errors()) {
            String name = memberName(error.field(), body);
            if (name != null) {
                text.append("Error adding user '").append(name).append("' : ").append(error.message()).append("\n");
            } else {
                text.append(error.message()).append("\n");
            }
        }
        return text.toString().trim();
    }

    /** The user name a {@code sharedWith[i]…} field names, from the request's body; null for another field. */
    private static String memberName(String field, DocumentAccess body) {
        if (field == null || !field.startsWith("sharedWith[") || body == null || body.sharedWith() == null) {
            return null;
        }
        int end = field.indexOf(']');
        try {
            int i = Integer.parseInt(field.substring("sharedWith[".length(), end));
            return i >= 0 && i < body.sharedWith().size() ? body.sharedWith().get(i).userName() : null;
        } catch (RuntimeException notAnIndex) {
            return null;
        }
    }

    /**
     * A refusal as the exceptions the dialogs already show: {@code 404} {@link ObjectNotFoundException}, {@code 403}
     * and {@code 401} {@link PermissionException}, {@code 409} with the problem's detail; otherwise a
     * {@link DataAccessException} with the problem's text.
     */
    static DataAccessException refused(String what, ApiException e) {
        Problem problem = problemOf(e);
        if (problem != null) {
            Exception domain = ProblemMapper.toDomainException(problem);
            if (domain instanceof PermissionException permission) {
                throw permission;
            }
            if (domain instanceof DataAccessException dae) {
                return dae;
            }
        } else if (e.getCode() == 404) {
            return new ObjectNotFoundException(what + ": not found");
        } else if (e.getCode() == 403 || e.getCode() == 401) {
            throw new PermissionException(what + ": not allowed (HTTP " + e.getCode() + ")");
        }
        return new DataAccessException(what + ": " + problemText(e, problem), e);
    }

    private static String describeCapitalized(VersionableType type, KeyValue key) {
        String d = describe(type, key);
        return d.substring(0, 1).toUpperCase() + d.substring(1);
    }

    /** "BioModel 201234567" and so on, for messages. */
    static String describe(VersionableType type, KeyValue key) {
        String name = VersionableType.BioModelMetaData.equals(type) ? "BioModel"
                : VersionableType.MathModelMetaData.equals(type) ? "MathModel"
                : VersionableType.Geometry.equals(type) ? "geometry"
                : VersionableType.VCImage.equals(type) ? "image" : String.valueOf(type);
        return "the " + name + " version " + key;
    }

    /** A transport failure, a timeout or a server error: the call may have taken effect. */
    static boolean isAmbiguous(ApiException e) {
        return e.getCode() == 0 || e.getCode() >= 500 || e.getCause() instanceof IOException;
    }

    /** Reads fall back to RPC for one call on these (§4.1; the pilot's 401 rule, which also covers guests). */
    static boolean fallsBackPerCall(ApiException e) {
        return isAmbiguous(e) || e.getCode() == 401;
    }

    private static ProblemType typeOf(Problem problem) {
        return problem == null ? ProblemType.UNKNOWN : ProblemType.fromType(problem.type());
    }

    /** The RFC 9457 problem in an /api/v2 error response, or null if the body is not one. */
    static Problem problemOf(ApiException e) {
        return SimulationControllerV2Facade.problemOf(e);
    }

    static String problemText(ApiException e, Problem problem) {
        return SimulationControllerV2Facade.problemText(e, problem);
    }

    private void logFallback(String call, ApiException e) {
        String message = "documents: " + call + " failed (" + problemText(e, problemOf(e)) + "); reading it over RPC";
        if (fallbackLogged.compareAndSet(false, true)) {
            lg.warn(message, e);
        } else if (lg.isDebugEnabled()) {
            lg.debug(message, e);
        }
    }
}
