package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.documents.AccessVisibility;
import org.vcell.api.dto.documents.CurationState;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.documents.DocumentGeometry;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.api.dto.documents.SharedUser;
import org.vcell.api.dto.documents.VersionName;
import org.vcell.api.mapping.documents.ReferencingDocumentMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.PermissionException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.CurateSpec;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.ReferenceQueryResult;
import org.vcell.util.document.ReferenceQuerySpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.document.VersionInfo;
import org.vcell.util.document.VersionableFamily;
import org.vcell.util.document.VersionableRelationship;
import org.vcell.util.document.VersionableType;
import org.vcell.util.document.VersionableTypeVersion;

import cbit.vcell.numericstest.ModelGeometryOP;
import cbit.vcell.numericstest.ModelGeometryOPResults;
import cbit.vcell.numericstest.TestSuiteOP;
import cbit.vcell.numericstest.TestSuiteOPResults;
import cbit.vcell.server.AccessChangeRefusedException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.DocumentAccessSetting.Visibility;
import cbit.vcell.server.ReferencingDocuments;

/**
 * The desktop's database-families facade (docs/api-v2-database-families-design.md §4.1, build step 7) against fakes
 * of the v2 client and of the RPC calls, which count every call: always v2, with no capability check and no RPC
 * fallback, of a read or a write (decision of 2026-12-02), {@code If-Match} and the 412, 409 and 503 answers of a
 * sharing write, Publish never sent, and flat reference lists equal to what the RPC helper builds from the graph.
 */
@Tag("Fast")
public class DocumentFamiliesV2FacadeTest {

    static final User OWNER = new User("jdoe", new KeyValue("101"));
    static final KeyValue BM_KEY = new KeyValue("201");
    static final KeyValue MM_KEY = new KeyValue("301");
    static final KeyValue GEOM_KEY = new KeyValue("500");
    static final String TAG = "\"0123456789abcdef0123456789abcdef\"";

    // ------------------------------------------------------------------ fakes

    /** The v1 summary reads, recording each call. */
    static class FakeSummaries implements DocumentFamiliesV2Facade.Summaries {
        final List<String> calls = new ArrayList<>();
        VersionInfo summary = bioModelInfo(BM_KEY, VersionFlag.Current);
        DataAccessException summaryFailure = null;

        @Override
        public VersionInfo readSummary(VersionableType type, KeyValue key) throws DataAccessException {
            calls.add("readSummary " + key);
            if (summaryFailure != null) {
                throw summaryFailure;
            }
            return summary;
        }
    }

    /** The v2 calls: answers queued per call (a value or an {@link ApiException} to throw); every call recorded. */
    static class FakeV2 implements DocumentsClient {
        final List<String> calls = new ArrayList<>();
        final Deque<Object> accessReads = new ArrayDeque<>();
        final Deque<Object> accessWrites = new ArrayDeque<>();
        final List<DocumentAccess> writtenBodies = new ArrayList<>();
        final List<String> writtenIfMatch = new ArrayList<>();
        final Deque<Object> curationWrites = new ArrayDeque<>();
        final Deque<Object> nameWrites = new ArrayDeque<>();
        final Deque<Object> referencePages = new ArrayDeque<>();
        final List<String> referenceCursors = new ArrayList<>();
        final Deque<Object> geometries = new ArrayDeque<>();

        @Override
        public TaggedAccess getAccess(VersionableType type, String id) throws ApiException {
            calls.add("GET access " + id);
            return answer(accessReads, TaggedAccess.class);
        }

        @Override
        public TaggedAccess replaceAccess(VersionableType type, String id, DocumentAccess access, String ifMatch) throws ApiException {
            calls.add("PUT access " + id);
            writtenBodies.add(access);
            writtenIfMatch.add(ifMatch);
            return answer(accessWrites, TaggedAccess.class);
        }

        @Override
        public CurationStatus replaceCurationStatus(VersionableType type, String id, CurationStatus status) throws ApiException {
            calls.add("PUT curation-status " + id + " " + status.state().value());
            return answer(curationWrites, CurationStatus.class);
        }

        @Override
        public VersionName replaceVersionName(VersionableType type, String id, VersionName versionName) throws ApiException {
            calls.add("PUT version-name " + id + " " + versionName.name());
            return answer(nameWrites, VersionName.class);
        }

        @Override
        public ReferencingDocumentPage listGeometryReferencingDocuments(String geometryId, String cursor, Integer limit) throws ApiException {
            calls.add("GET geometry referencing-documents " + geometryId);
            referenceCursors.add(cursor);
            return answer(referencePages, ReferencingDocumentPage.class);
        }

        @Override
        public ReferencingDocumentPage listFieldDataReferencingDocuments(String fieldDataId, String cursor, Integer limit) throws ApiException {
            calls.add("GET field-data referencing-documents " + fieldDataId);
            referenceCursors.add(cursor);
            return answer(referencePages, ReferencingDocumentPage.class);
        }

        @Override
        public DocumentGeometries listBioModelGeometries(String bioModelId) throws ApiException {
            calls.add("GET biomodel geometries " + bioModelId);
            return answer(geometries, DocumentGeometries.class);
        }

        @Override
        public DocumentGeometries listMathModelGeometries(String mathModelId) throws ApiException {
            calls.add("GET mathmodel geometries " + mathModelId);
            return answer(geometries, DocumentGeometries.class);
        }

        private static <T> T answer(Deque<Object> answers, Class<T> type) throws ApiException {
            Object next = answers.poll();
            if (next instanceof ApiException e) {
                throw e;
            }
            if (next == null) {
                throw new AssertionError("no answer queued");
            }
            return type.cast(next);
        }

        /** The v2 calls (there is no capability check to leave out). */
        List<String> work() {
            return List.copyOf(calls);
        }
    }

    final FakeSummaries summaries = new FakeSummaries();
    final FakeV2 v2 = new FakeV2();

    DocumentFamiliesV2Facade facade() {
        return new DocumentFamiliesV2Facade(summaries, v2);
    }

    // ------------------------------------------------------------------ records

    static ApiException problem(int status, String slug, String detail) {
        return SimulationControllerV2FacadeTest.problem(status, slug, detail);
    }

    static ApiException transportFailure() {
        return new ApiException(new IOException("connection reset"));
    }

    static BioModelInfo bioModelInfo(KeyValue key, VersionFlag flag) {
        return new BioModelInfo(new Version(key, "Calcium wave", OWNER, null, null, null,
                Date.from(Instant.parse("2026-11-01T12:00:00Z")), flag, null), (String) null, null);
    }

    static MathModelInfo mathModelInfo(KeyValue key) {
        return new MathModelInfo(new Version(key, "Diffusion", OWNER, null, null, null,
                Date.from(Instant.parse("2026-11-02T12:00:00Z")), VersionFlag.Current, null), new KeyValue("302"), (String) null, null);
    }

    static DocumentsClient.TaggedAccess shared(String tag, String... names) {
        List<SharedUser> members = new ArrayList<>();
        for (String name : names) {
            members.add(new SharedUser("1" + name.length(), name));
        }
        return new DocumentsClient.TaggedAccess(new DocumentAccess(AccessVisibility.SHARED, members), tag);
    }

    static DocumentsClient.TaggedAccess privateAccess(String tag) {
        return new DocumentsClient.TaggedAccess(new DocumentAccess(AccessVisibility.PRIVATE, List.of()), tag);
    }

    // ------------------------------------------------------------------ always v2, never a fallback (2026-12-02)

    @Test
    public void everyCallGoesOverV2WithoutACapabilityCheck() throws Exception {
        DocumentFamiliesV2Facade f = facade();
        assertTrue(f.replacesDocumentAccess());
        v2.accessReads.add(shared(TAG, "bwong"));
        v2.accessWrites.add(shared("\"t2\"", "bwong", "asmith"));
        f.groupAddUser(VersionableType.BioModelMetaData, BM_KEY, "asmith", false);
        v2.curationWrites.add(new CurationStatus(CurationState.ARCHIVED));
        f.curate(new CurateSpec(bioModelInfo(BM_KEY, VersionFlag.Current), CurateSpec.ARCHIVE));
        v2.referencePages.add(new ReferencingDocumentPage(List.of(), null, false, 0));
        f.listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY));
        v2.geometries.add(new DocumentGeometries(List.of(new DocumentGeometry(null, "513", "g", 3))));
        f.doTestSuiteOP(new ModelGeometryOP(mathModelInfo(MM_KEY)));
        assertEquals(List.of("GET access 201", "PUT access 201", "PUT curation-status 201 archived",
                "GET geometry referencing-documents 500", "GET mathmodel geometries 301"), v2.calls,
                "no capabilities request, nothing else first");
        assertEquals(List.of("readSummary 201", "readSummary 201"), summaries.calls, "v1 summary reads after the writes, no RPC");
    }

    /** The failures the facade used to answer over RPC (reads): no answer, a server error, a refused token. */
    static List<ApiException> failuresThatUsedToFallBack() {
        return SimulationControllerV2FacadeTest.failuresThatUsedToFallBack();
    }

    @Test
    public void aFailedReferenceReadIsReportedAndNeverRetriedOverRpc() {
        for (ApiException failure : failuresThatUsedToFallBack()) {
            FakeV2 fresh = new FakeV2();
            fresh.referencePages.add(failure);
            assertThrows(Exception.class, () -> new DocumentFamiliesV2Facade(summaries, fresh)
                    .listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY)), failure.getMessage());
            // the second page fails: the first page's rows are not shown, nothing is read over RPC
            FakeV2 later = new FakeV2();
            later.referencePages.add(new ReferencingDocumentPage(List.of(), "c1", false, 0));
            later.referencePages.add(failure);
            assertThrows(Exception.class, () -> new DocumentFamiliesV2Facade(summaries, later)
                    .listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY)), failure.getMessage());
        }
        assertEquals(0, summaries.calls.size(), "zero RPC calls: " + summaries.calls);
    }

    @Test
    public void aFailedDocumentGeometryReadIsReportedAndNeverRetriedOverRpc() {
        for (ApiException failure : failuresThatUsedToFallBack()) {
            FakeV2 fresh = new FakeV2();
            fresh.geometries.add(failure);
            assertThrows(Exception.class, () -> new DocumentFamiliesV2Facade(summaries, fresh)
                    .doTestSuiteOP(new ModelGeometryOP(mathModelInfo(MM_KEY))), failure.getMessage());
        }
        assertEquals(0, summaries.calls.size(), "zero RPC calls: " + summaries.calls);
    }

    @Test
    public void aFailedSharingOrArchiveIsReportedAndNeverRetriedOverRpc() {
        for (ApiException failure : failuresThatUsedToFallBack()) {
            FakeV2 reads = new FakeV2();
            reads.accessReads.add(failure);
            assertThrows(Exception.class, () -> new DocumentFamiliesV2Facade(summaries, reads)
                    .groupAddUser(VersionableType.BioModelMetaData, BM_KEY, "asmith", false), failure.getMessage());
            FakeV2 writes = new FakeV2();
            writes.accessReads.add(privateAccess(TAG));
            writes.accessWrites.add(failure);
            assertThrows(Exception.class, () -> new DocumentFamiliesV2Facade(summaries, writes)
                    .groupSetPublic(VersionableType.BioModelMetaData, BM_KEY), failure.getMessage());
            FakeV2 archive = new FakeV2();
            archive.curationWrites.add(failure);
            assertThrows(Exception.class, () -> new DocumentFamiliesV2Facade(summaries, archive)
                    .curate(new CurateSpec(bioModelInfo(BM_KEY, VersionFlag.Current), CurateSpec.ARCHIVE)), failure.getMessage());
        }
        assertEquals(0, summaries.calls.size(), "zero RPC calls: " + summaries.calls);
    }

    @Test
    public void aRefusedTokenIsAPermissionException() {
        v2.referencePages.add(problem(401, "not-authenticated", "sign in again"));
        PermissionException e = assertThrows(PermissionException.class,
                () -> facade().listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY)));
        assertTrue(e.getMessage().contains("sign in again"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void aTestSuiteOperationWithoutAV2EndpointIsRefused() throws Exception {
        TestSuiteOP other = new cbit.vcell.numericstest.RemoveTestSuiteOP(new java.math.BigDecimal("1.0"));
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade().doTestSuiteOP(other));
        assertTrue(e.getMessage().contains("RemoveTestSuiteOP"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
        assertEquals(List.of(), v2.calls);
    }

    // ------------------------------------------------------------------ sharing

    @Test
    public void theReadCarriesItsETagAndTheMembersByName() throws Exception {
        v2.accessReads.add(shared(TAG, "asmith", "bwong"));
        DocumentAccessSetting read = facade().getDocumentAccess(VersionableType.BioModelMetaData, BM_KEY);
        assertEquals(new DocumentAccessSetting(Visibility.SHARED, List.of("asmith", "bwong"), TAG), read);
    }

    @Test
    public void aReplaceSendsIfMatchFromTheReadAndAnswersTheSummaryReadAgain() throws Exception {
        v2.accessWrites.add(shared("\"new\"", "asmith", "cdoe"));
        DocumentFamiliesV2Facade f = facade();
        VersionInfo answered = f.replaceDocumentAccess(VersionableType.BioModelMetaData, BM_KEY,
                DocumentAccessSetting.shared(List.of("asmith", "cdoe")).withETag(TAG));
        assertEquals(List.of(TAG), v2.writtenIfMatch);
        assertEquals(new DocumentAccess(AccessVisibility.SHARED, List.of(new SharedUser(null, "asmith"), new SharedUser(null, "cdoe"))),
                v2.writtenBodies.get(0), "members by name only; the server resolves them");
        assertSame(summaries.summary, answered);
        assertEquals(List.of("readSummary 201"), summaries.calls, "the summary is re-read over v1 (P4-23); no RPC write");
    }

    @Test
    public void aStaleTagIsRefusedAsChangedElsewhereAndNothingFallsBack() {
        v2.accessWrites.add(problem(412, "precondition-failed", "the access changed"));
        v2.accessReads.add(privateAccess("\"other\""));   // the re-read after the 412: not what was asked for
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> facade().replaceDocumentAccess(
                VersionableType.MathModelMetaData, MM_KEY, DocumentAccessSetting.publicAccess().withETag(TAG)));
        assertEquals(AccessChangeRefusedException.Reason.CHANGED_ELSEWHERE, e.reason());
        assertTrue(e.getMessage().contains("changed elsewhere"), e.getMessage());
        assertEquals(List.of(), summaries.calls, "never repeated over RPC");
    }

    @Test
    public void aReplaceIsNeverSentWithoutATag() {
        for (String tag : new String[]{null, " "}) {
            FakeV2 fresh = new FakeV2();
            FakeSummaries summaries = new FakeSummaries();
            DataAccessException e = assertThrows(DataAccessException.class, () -> new DocumentFamiliesV2Facade(summaries, fresh)
                    .replaceDocumentAccess(VersionableType.BioModelMetaData, BM_KEY, DocumentAccessSetting.publicAccess().withETag(tag)));
            assertTrue(e.getMessage().contains("not changed"), e.getMessage());
            assertEquals(List.of(), fresh.work(), "no PUT without If-Match");
            assertEquals(List.of(), summaries.calls);
        }
    }

    @Test
    public void aGroupChangeWhoseReadLostItsTagSendsNothing() {
        v2.accessReads.add(shared(null, "asmith"));   // e.g. a proxy stripped the ETag header
        assertThrows(DataAccessException.class, () -> facade().groupAddUser(VersionableType.BioModelMetaData, BM_KEY, "bwong", false));
        assertEquals(List.of("GET access 201"), v2.work());
    }

    @Test
    public void a412ForAVersionThatAlreadyHasTheRequestedAccessIsDone() throws Exception {
        // the JDK client resent the PUT; its first copy took effect, so the second finds the tag stale
        v2.accessWrites.add(problem(412, "precondition-failed", null));
        v2.accessReads.add(shared("\"t2\"", "cdoe", "asmith"));
        VersionInfo answered = facade().replaceDocumentAccess(VersionableType.BioModelMetaData, BM_KEY,
                DocumentAccessSetting.shared(List.of("asmith", "cdoe")).withETag(TAG));
        assertSame(summaries.summary, answered);
        assertEquals(List.of("PUT access 201", "GET access 201"), v2.work(), "one re-read, no second PUT");
        assertEquals(List.of("readSummary 201"), summaries.calls);
    }

    @Test
    public void aChangeWhoseSummaryCannotBeReadIsReportedAsMade() {
        v2.accessWrites.add(shared("\"t2\"", "asmith"));
        summaries.summaryFailure = new DataAccessException("summary read failed: HTTP 502");
        cbit.vcell.server.ChangedButNotRefreshedException e = assertThrows(cbit.vcell.server.ChangedButNotRefreshedException.class,
                () -> facade().replaceDocumentAccess(VersionableType.BioModelMetaData, BM_KEY,
                        DocumentAccessSetting.shared(List.of("asmith")).withETag(TAG)));
        assertTrue(e.getMessage().contains("was changed") && e.getMessage().contains("Reconnect"), e.getMessage());
        FakeV2 fresh = new FakeV2();
        fresh.curationWrites.add(new CurationStatus(CurationState.ARCHIVED));
        cbit.vcell.server.ChangedButNotRefreshedException archived = assertThrows(cbit.vcell.server.ChangedButNotRefreshedException.class,
                () -> new DocumentFamiliesV2Facade(summaries, fresh).curate(new CurateSpec(bioModelInfo(BM_KEY, VersionFlag.Current), CurateSpec.ARCHIVE)));
        assertTrue(archived.getMessage().contains("was archived"), archived.getMessage());
    }

    @Test
    public void aPublishedVersionIsRefusedWithAClearMessage() {
        v2.accessWrites.add(problem(409, "document-published", "published"));
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> facade().replaceDocumentAccess(
                VersionableType.BioModelMetaData, BM_KEY, DocumentAccessSetting.privateAccess().withETag(TAG)));
        assertEquals(AccessChangeRefusedException.Reason.PUBLISHED, e.reason());
        assertTrue(e.getMessage().contains("is published") && e.getMessage().contains("stay public"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void aBusyVersionAsksToTryAgainAndNothingFallsBack() {
        v2.accessWrites.add(problem(503, "service-unavailable", "lock timeout"));
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> facade().replaceDocumentAccess(
                VersionableType.Geometry, GEOM_KEY, DocumentAccessSetting.publicAccess().withETag(TAG)));
        assertEquals(AccessChangeRefusedException.Reason.BUSY, e.reason());
        assertTrue(e.getMessage().contains("try again"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
        assertEquals(List.of("PUT access 500"), v2.work(), "not retried by the facade");
    }

    @Test
    public void anAmbiguousWriteFailureIsReportedNeverRepeated() {
        for (ApiException failure : List.of(transportFailure(), problem(500, "internal-error", "boom"))) {
            FakeV2 fresh = new FakeV2();
            FakeSummaries summaries = new FakeSummaries();
            fresh.accessWrites.add(failure);
            DataAccessException e = assertThrows(DataAccessException.class, () -> new DocumentFamiliesV2Facade(summaries, fresh)
                    .replaceDocumentAccess(VersionableType.BioModelMetaData, BM_KEY, DocumentAccessSetting.publicAccess().withETag(TAG)));
            assertFalse(e instanceof AccessChangeRefusedException, "may have taken effect: not a refusal");
            assertTrue(e.getMessage().contains("may or may not"), e.getMessage());
            assertEquals(List.of(), summaries.calls);
            assertEquals(List.of("PUT access 201"), fresh.work());
        }
    }

    @Test
    public void unknownUserNamesAreListedOnePerLine() {
        String body = "{\"type\":\"/api/problems/validation-failed\",\"title\":\"t\",\"status\":400,\"errors\":["
                + "{\"field\":\"sharedWith[1].userName\",\"code\":\"unknown-user\",\"message\":\"no VCell user is named 'nobody'\"}]}";
        v2.accessWrites.add(new ApiException(400, "HTTP 400", null, body));
        AccessChangeRefusedException e = assertThrows(AccessChangeRefusedException.class, () -> facade().replaceDocumentAccess(
                VersionableType.BioModelMetaData, BM_KEY, DocumentAccessSetting.shared(List.of("asmith", "nobody")).withETag(TAG)));
        assertEquals(AccessChangeRefusedException.Reason.INVALID, e.reason());
        assertEquals("Error adding user 'nobody' : no VCell user is named 'nobody'", e.getMessage());
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void aForbiddenWriteIsAPermissionException() {
        v2.accessWrites.add(problem(403, "forbidden", "not the owner"));
        assertThrows(PermissionException.class, () -> facade().replaceDocumentAccess(
                VersionableType.BioModelMetaData, BM_KEY, DocumentAccessSetting.publicAccess().withETag(TAG)));
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void aFailedAccessReadIsReportedNotAnsweredFromRpc() {
        v2.accessReads.add(problem(503, "service-unavailable", null));
        assertThrows(DataAccessException.class, () -> facade().getDocumentAccess(VersionableType.BioModelMetaData, BM_KEY));
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void groupMethodsBecomeReadModifyReplaceWithIfMatch() throws Exception {
        v2.accessReads.add(shared(TAG, "asmith"));
        v2.accessWrites.add(shared("\"t2\"", "asmith", "bwong"));
        facade().groupAddUser(VersionableType.BioModelMetaData, BM_KEY, "bwong", false);
        assertEquals(List.of("GET access 201", "PUT access 201"), v2.work());
        assertEquals(List.of(TAG), v2.writtenIfMatch);
        assertEquals(List.of("asmith", "bwong"), v2.writtenBodies.get(0).sharedWith().stream().map(SharedUser::userName).toList());
        assertEquals(List.of("readSummary 201"), summaries.calls);
    }

    @Test
    public void removingTheLastMemberMakesTheVersionPrivateAsRpcDoes() throws Exception {
        v2.accessReads.add(shared(TAG, "asmith"));
        v2.accessWrites.add(privateAccess("\"t2\""));
        facade().groupRemoveUser(VersionableType.Geometry, GEOM_KEY, "asmith", false);
        assertEquals(AccessVisibility.PRIVATE, v2.writtenBodies.get(0).visibility());
        assertEquals(List.of(TAG), v2.writtenIfMatch);
    }

    @Test
    public void setPublicReadsForTheTagThenReplaces() throws Exception {
        v2.accessReads.add(privateAccess(TAG));
        v2.accessWrites.add(new DocumentsClient.TaggedAccess(new DocumentAccess(AccessVisibility.PUBLIC, List.of()), "\"t2\""));
        facade().groupSetPublic(VersionableType.VCImage, GEOM_KEY);
        assertEquals(AccessVisibility.PUBLIC, v2.writtenBodies.get(0).visibility());
        assertEquals(List.of(TAG), v2.writtenIfMatch);
        assertEquals(List.of("readSummary 500"), summaries.calls);
    }

    // ------------------------------------------------------------------ curation

    @Test
    public void publishIsNeverSent() {
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade()
                .curate(new CurateSpec(bioModelInfo(BM_KEY, VersionFlag.Archived), CurateSpec.PUBLISH)));
        assertEquals(DocumentFamiliesV2Facade.PUBLISH_BY_CURATOR_MESSAGE, e.getMessage());
        assertTrue(e.getMessage().contains("vcell_support@uchc.edu") && e.getMessage().contains("Help > Contact VCell Support"),
                "a channel the owner can use: " + e.getMessage());
        assertFalse(e.getMessage().contains("publications pages"), "not the curators' read-only pages");
        assertEquals(List.of(), summaries.calls, "no RPC curate(PUBLISH)");
        assertEquals(List.of(), v2.calls, "nothing over v2");
    }

    @Test
    public void archiveIsAPutOfTheStateThenTheSummary() throws Exception {
        v2.curationWrites.add(new CurationStatus(CurationState.ARCHIVED));
        summaries.summary = bioModelInfo(BM_KEY, VersionFlag.Archived);
        VCDocumentInfo answered = facade().curate(new CurateSpec(bioModelInfo(BM_KEY, VersionFlag.Current), CurateSpec.ARCHIVE));
        assertEquals(List.of("PUT curation-status 201 archived"), v2.work());
        assertEquals(List.of("readSummary 201"), summaries.calls);
        assertSame(summaries.summary, answered);
    }

    @Test
    public void aRefusedArchiveShowsTheProblemAndIsNotRepeatedOverRpc() {
        v2.curationWrites.add(problem(409, "curation-transition", "only an administrator can undo curation"));
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> facade().curate(new CurateSpec(mathModelInfo(MM_KEY), CurateSpec.ARCHIVE)));
        assertTrue(e.getMessage().contains("only an administrator can undo curation"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void anAmbiguousArchiveFailureIsReportedNeverRepeated() {
        v2.curationWrites.add(problem(502, "internal-error", null));
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> facade().curate(new CurateSpec(bioModelInfo(BM_KEY, VersionFlag.Current), CurateSpec.ARCHIVE)));
        assertTrue(e.getMessage().contains("may or may not"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
        assertEquals(List.of("PUT curation-status 201 archived"), v2.work());
    }

    // ------------------------------------------------------------------ version names

    @Test
    public void namingIsAPutOfTheNameThenTheSummary() throws Exception {
        v2.nameWrites.add(new VersionName("Figure 3"));
        VCDocumentInfo answered = this.facade().nameVersion(VersionableType.BioModelMetaData, BM_KEY, "Figure 3");
        assertEquals(List.of("PUT version-name 201 Figure 3"), v2.work());
        assertEquals(List.of("readSummary 201"), summaries.calls);
        assertSame(summaries.summary, answered);
    }

    @Test
    public void removingANameSendsNoName() throws Exception {
        v2.nameWrites.add(new VersionName(null));
        this.facade().nameVersion(VersionableType.MathModelMetaData, MM_KEY, null);
        assertEquals(List.of("PUT version-name 301 null"), v2.work());
    }

    @Test
    public void aRefusedNameShowsTheProblem() {
        v2.nameWrites.add(problem(409, "version-name-locked", "BioModel 201 is archived, so its name cannot change."));
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> this.facade().nameVersion(VersionableType.BioModelMetaData, BM_KEY, "Figure 3"));
        assertTrue(e.getMessage().contains("is archived"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void anAmbiguousNamingFailureIsReported() {
        v2.nameWrites.add(problem(502, "internal-error", null));
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> this.facade().nameVersion(VersionableType.BioModelMetaData, BM_KEY, "Figure 3"));
        assertTrue(e.getMessage().contains("may or may not"), e.getMessage());
        assertEquals(List.of(), summaries.calls);
    }

    // ------------------------------------------------------------------ references

    static VersionableTypeVersion vtv(VersionableType type, String key, String name, String date) {
        return new VersionableTypeVersion(type, new Version(new KeyValue(key), name, OWNER, null, null, null,
                date == null ? null : Date.from(Instant.parse(date)), VersionFlag.Current, null));
    }

    /** A geometry used by two applications of one BioModel version, one of an older version, and a MathModel. */
    static VersionableFamily geometryFamily() {
        VersionableTypeVersion geo = vtv(VersionableType.Geometry, "500", "cell3d", "2026-01-01T00:00:00Z");
        VersionableFamily f = new VersionableFamily(geo);
        VersionableTypeVersion b1 = vtv(VersionableType.BioModelMetaData, "210", "Calcium wave", "2026-03-01T12:00:00Z");
        VersionableTypeVersion b0 = vtv(VersionableType.BioModelMetaData, "200", "Calcium wave", "2026-02-01T12:00:00Z");
        VersionableTypeVersion app1 = vtv(VersionableType.SimulationContext, "211", "3D spatial", null);
        VersionableTypeVersion app2 = vtv(VersionableType.SimulationContext, "212", "2D slice", null);
        VersionableTypeVersion app0 = vtv(VersionableType.SimulationContext, "201", "old app", null);
        VersionableTypeVersion m1 = vtv(VersionableType.MathModelMetaData, "300", "Diffusion", "2026-04-01T08:30:00Z");
        VersionableTypeVersion mmath = vtv(VersionableType.MathDescription, "301", "mmath", null);
        f.addDependantRelationship(new VersionableRelationship(app1, geo));
        f.addDependantRelationship(new VersionableRelationship(app2, geo));
        f.addDependantRelationship(new VersionableRelationship(app0, geo));
        f.addDependantRelationship(new VersionableRelationship(mmath, geo));
        f.addDependantRelationship(new VersionableRelationship(b1, app1));
        f.addDependantRelationship(new VersionableRelationship(b1, app2));
        f.addDependantRelationship(new VersionableRelationship(b0, app0));
        f.addDependantRelationship(new VersionableRelationship(m1, mmath));
        return f;
    }

    @Test
    public void theV2PagesGiveTheSameFlatListAsTheRpcHelper() throws Exception {
        ReferenceQueryResult graph = new ReferenceQueryResult(geometryFamily());
        // RPC's graph flattened by the helper (what the desktop showed before v2)
        ReferencingDocuments overRpc = flattenedByTheRpcHelper(graph, false);
        // v2: the same rows as the server answers them, over three pages (one empty), with their cursors
        List<ReferencingDocument> rows = ReferencingDocumentMapper.toDto(graph.getVersionableFamily());
        assertEquals(4, rows.size());
        v2.referencePages.add(new ReferencingDocumentPage(rows.subList(0, 2), "c1", false, 0));
        v2.referencePages.add(new ReferencingDocumentPage(List.of(), "c2", false, 0));
        v2.referencePages.add(new ReferencingDocumentPage(rows.subList(2, 4), null, false, 0));
        ReferencingDocuments overV2 = facade().listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY));

        assertEquals(overRpc.rows(), overV2.rows());
        assertEquals(java.util.Arrays.asList(null, "c1", "c2"), v2.referenceCursors, "every page, each with the previous cursor");
        // newest first: the MathModel, then both applications of the newer BioModel version, then the older one
        assertEquals(new ReferencingDocuments.Row(VersionableType.MathModelMetaData, new KeyValue("300"), "Diffusion", "jdoe",
                Date.from(Instant.parse("2026-04-01T08:30:00Z")), null), overV2.rows().get(0));
        assertEquals(List.of("210", "210", "200"), overV2.rows().subList(1, 4).stream()
                .map(r -> r.documentKey().toString()).toList());
        assertEquals(java.util.Set.of("3D spatial", "2D slice"), java.util.Set.of(overV2.rows().get(1).applicationName(),
                overV2.rows().get(2).applicationName()));
        assertEquals(List.of(), summaries.calls);
    }

    /** The RPC graph flattened by the helper the server's rows are checked against (ReferencingDocumentMapper.toPage). */
    static ReferencingDocuments flattenedByTheRpcHelper(ReferenceQueryResult graph, boolean fieldData) {
        return DocumentFamiliesV2Facade.toDomain(List.of(ReferencingDocumentMapper.toPage(graph, fieldData)));
    }

    /**
     * Round 8, fix 3: a page cursor the server refuses ({@code 400 invalid-cursor}: another replica's key, a server
     * restarted with a new one) restarts the list from its first page once; the rows of the abandoned pass are not
     * kept. A second refusal fails as before.
     */
    @Test
    public void anInvalidPageCursorRestartsTheListOnceFromTheFirstPage() throws Exception {
        List<ReferencingDocument> rows = ReferencingDocumentMapper.toDto(geometryFamily());
        v2.referencePages.add(new ReferencingDocumentPage(rows.subList(0, 2), "c1", false, 0));
        v2.referencePages.add(V2EventFeedTest.invalidCursor());
        v2.referencePages.add(new ReferencingDocumentPage(rows.subList(0, 2), "d1", false, 0));
        v2.referencePages.add(new ReferencingDocumentPage(rows.subList(2, 4), null, false, 0));
        ReferencingDocuments refs = facade().listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY));
        assertEquals(java.util.Arrays.asList(null, "c1", null, "d1"), v2.referenceCursors, "restarted from the first page");
        assertEquals(4, refs.rows().size(), "each row once");
        assertEquals(List.of(), summaries.calls);

        v2.referenceCursors.clear();
        v2.referencePages.add(new ReferencingDocumentPage(rows.subList(0, 2), "c1", false, 0));
        v2.referencePages.add(V2EventFeedTest.invalidCursor());
        v2.referencePages.add(new ReferencingDocumentPage(rows.subList(0, 2), "d1", false, 0));
        v2.referencePages.add(V2EventFeedTest.invalidCursor());
        DocumentFamiliesV2Facade f = facade();
        assertThrows(DataAccessException.class, () -> f.listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY)),
                "refused again after the restart: reported, as before");
        assertEquals(java.util.Arrays.asList(null, "c1", null, "d1"), v2.referenceCursors, "one restart, not a loop");
        assertEquals(List.of(), summaries.calls, "not repeated over RPC");
    }

    /**
     * The server's rows written out by hand (not built with {@code ReferencingDocumentMapper.toDto}), as #13 answers
     * them for {@link #geometryFamily()}: the RPC graph's helper must give the same list, so a helper that
     * disagreed with the server (a row missing, another order, another application) would fail here.
     */
    @Test
    public void theServersRowsWrittenOutEqualWhatTheRpcHelperBuilds() throws Exception {
        java.time.OffsetDateTime newer = java.time.OffsetDateTime.parse("2026-03-01T07:00:00-05:00");
        v2.referencePages.add(new ReferencingDocumentPage(List.of(
                new ReferencingDocument(org.vcell.api.dto.documents.DocumentKind.MATHMODEL, "300", "Diffusion", "jdoe",
                        java.time.OffsetDateTime.parse("2026-04-01T04:30:00-04:00"), null),
                new ReferencingDocument(org.vcell.api.dto.documents.DocumentKind.BIOMODEL, "210", "Calcium wave", "jdoe", newer, "2D slice")),
                "c1", false, 0));
        v2.referencePages.add(new ReferencingDocumentPage(List.of(
                new ReferencingDocument(org.vcell.api.dto.documents.DocumentKind.BIOMODEL, "210", "Calcium wave", "jdoe", newer, "3D spatial"),
                new ReferencingDocument(org.vcell.api.dto.documents.DocumentKind.BIOMODEL, "200", "Calcium wave", "jdoe",
                        java.time.OffsetDateTime.parse("2026-02-01T07:00:00-05:00"), "old app")),
                null, false, 0));
        ReferencingDocuments overV2 = facade().listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY));

        ReferencingDocuments overRpc = flattenedByTheRpcHelper(new ReferenceQueryResult(geometryFamily()), false);

        assertEquals(text(overV2.rows()), text(overRpc.rows()), "the same rows, in the same order apart from one version's applications");
        assertEquals(overV2.rows().stream().map(r -> r.documentKey().toString()).toList(),
                overRpc.rows().stream().map(r -> r.documentKey().toString()).toList(), "newest version first, both ways");
        assertEquals(overV2.hasUnlinkedReferences(), overRpc.hasUnlinkedReferences());
    }

    /** Rows as text, sorted within one version: the server orders one version's applications by key, RPC by name. */
    private static List<String> text(List<ReferencingDocuments.Row> rows) {
        return rows.stream().map(r -> r.documentType().getTypeName() + "|" + r.documentKey() + "|" + r.name() + "|" + r.ownerName()
                + "|" + r.savedAt().toInstant() + "|" + r.applicationName()).sorted().toList();
    }

    @Test
    public void theUnreadableCountsOfThePagesAreSummedAndUnlinkedIsKept() throws Exception {
        v2.referencePages.add(new ReferencingDocumentPage(List.of(), "c1", false, 2));
        v2.referencePages.add(new ReferencingDocumentPage(List.of(), null, true, 3));
        ReferencingDocuments refs = facade().listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY));
        assertEquals(5, refs.unreadableCount());
        assertTrue(refs.hasUnlinkedReferences());
        v2.referencePages.add(new ReferencingDocumentPage(List.of(), null, null, null));
        assertNull(facade().listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY)).unreadableCount(),
                "not given to this caller");
    }

    @Test
    public void fieldDataReferencesUseTheFieldDataEndpoint() throws Exception {
        ExternalDataIdentifier fd = new ExternalDataIdentifier(new KeyValue("700"), OWNER, "image");
        v2.referencePages.add(new ReferencingDocumentPage(List.of(), null, true, 0));
        assertTrue(facade().listReferencingDocuments(new ReferenceQuerySpec(fd)).hasUnlinkedReferences());
        assertEquals(List.of("GET field-data referencing-documents 700"), v2.work());
        assertEquals(List.of(), summaries.calls);
        // the RPC graph's helper: a math description that uses it but no document links is unlinked, as the dialog
        // has always said
        VersionableTypeVersion md = vtv(VersionableType.MathDescription, "600", "m", null);
        ReferencingDocuments overRpc = flattenedByTheRpcHelper(new ReferenceQueryResult(new VersionableFamily(md)), true);
        assertTrue(overRpc.hasUnlinkedReferences());
        assertEquals(List.of(), overRpc.rows());
        assertFalse(flattenedByTheRpcHelper(null, true).hasUnlinkedReferences(), "no math description uses it at all");
    }

    @Test
    public void aRefusedReferenceReadIsFinal() {
        v2.referencePages.add(problem(404, "not-found", "no such geometry"));
        assertThrows(ObjectNotFoundException.class,
                () -> facade().listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY)));
        FakeV2 fresh = new FakeV2();
        fresh.referencePages.add(problem(403, "account-not-linked", null));
        assertThrows(PermissionException.class, () -> new DocumentFamiliesV2Facade(summaries, fresh)
                .listReferencingDocuments(new ReferenceQuerySpec(VersionableType.Geometry, GEOM_KEY)));
        assertEquals(List.of(), summaries.calls, "never repeated over RPC what v2 refused");
    }

    // ------------------------------------------------------------------ document geometries

    @Test
    public void aBioModelApplicationsGeometryComesFromTheV2List() throws Exception {
        v2.geometries.add(new DocumentGeometries(List.of(new DocumentGeometry("2D slice", "511", "slice", 2),
                new DocumentGeometry("3D spatial", "512", "cell3d", 3))));
        TestSuiteOPResults r = facade().doTestSuiteOP(new ModelGeometryOP(bioModelInfo(BM_KEY, VersionFlag.Current), "3D spatial"));
        assertEquals(new KeyValue("512"), assertInstanceOf(ModelGeometryOPResults.class, r).getGeometryKey());
        assertEquals(List.of("GET biomodel geometries 201"), v2.work());
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void aMathModelsGeometryComesFromTheV2List() throws Exception {
        v2.geometries.add(new DocumentGeometries(List.of(new DocumentGeometry(null, "513", "g", 3))));
        TestSuiteOPResults r = facade().doTestSuiteOP(new ModelGeometryOP(mathModelInfo(MM_KEY)));
        assertEquals(new KeyValue("513"), ((ModelGeometryOPResults) r).getGeometryKey());
        assertEquals(List.of("GET mathmodel geometries 301"), v2.work());
    }

    @Test
    public void aDocumentThatIsNotFoundIsReported() {
        v2.geometries.add(problem(404, "not-found", null));
        assertThrows(ObjectNotFoundException.class, () -> facade().doTestSuiteOP(new ModelGeometryOP(mathModelInfo(MM_KEY))));
        assertEquals(List.of(), summaries.calls);
    }

    @Test
    public void anApplicationWithoutASpatialGeometryIsNotFound() {
        v2.geometries.add(new DocumentGeometries(List.of()));
        assertThrows(ObjectNotFoundException.class,
                () -> facade().doTestSuiteOP(new ModelGeometryOP(bioModelInfo(BM_KEY, VersionFlag.Current), "compartmental")));
    }
}
