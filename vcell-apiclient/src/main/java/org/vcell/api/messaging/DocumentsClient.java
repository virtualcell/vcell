package org.vcell.api.messaging;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.vcell.api.client.VCellApiClient;
import org.vcell.api.dto.documents.CurationStatus;
import org.vcell.api.dto.documents.DocumentAccess;
import org.vcell.api.dto.documents.DocumentGeometries;
import org.vcell.api.dto.documents.ReferencingDocumentPage;
import org.vcell.api.dto.documents.VersionName;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.ApiResponse;
import org.vcell.restclient.api.BioModelsApi;
import org.vcell.restclient.api.FieldDataApi;
import org.vcell.restclient.api.GeometriesApi;
import org.vcell.restclient.api.ImagesApi;
import org.vcell.restclient.api.MathModelsApi;
import org.vcell.util.document.VersionableType;

/**
 * The {@code /api/v2} calls the desktop's database-families facade makes (docs/api-v2-database-families-design.md
 * §2.1 #1-#16, #23 and #25 as the desktop uses them), as one seam: production uses the generated client ({@link #of}); tests use
 * a fake, or the generated client signed in as a test user ({@link #over}). The desktop does not read
 * {@code GET /api/v2/capabilities} (decision of 2026-12-02), so it is not here. Every method
 * throws the generated client's {@link ApiException}: code 0 for a transport failure or a timeout, otherwise the HTTP
 * status with the RFC 9457 problem as the response body.
 *
 * <p>Access is addressed by the document type the desktop has ({@link VersionableType#BioModelMetaData},
 * {@link VersionableType#MathModelMetaData}, {@link VersionableType#Geometry}, {@link VersionableType#VCImage}).
 */
public interface DocumentsClient {

    /** Read timeout of the reads (access, references, geometries). */
    Duration READ_TIMEOUT = Duration.ofSeconds(15);

    /**
     * Read timeout of the writes (access, curation state, version name). Longer than the server's wait for the version row's lock
     * ({@code vcell.api.sharing.lock-timeout-seconds}, 10 s by default), so a busy row answers {@code 503} before the
     * desktop gives up.
     */
    Duration WRITE_TIMEOUT = Duration.ofSeconds(30);

    /** A document version's access and the {@code ETag} of the answer that carried it (null if the server sent none). */
    record TaggedAccess(DocumentAccess access, String eTag) {
    }

    /** #1, #3, #5, #7 {@code GET …/access}. */
    TaggedAccess getAccess(VersionableType type, String id) throws ApiException;

    /** #2, #4, #6, #8 {@code PUT …/access}, with {@code If-Match} when {@code ifMatch} is not null. */
    TaggedAccess replaceAccess(VersionableType type, String id, DocumentAccess access, String ifMatch) throws ApiException;

    /** #10, #12 {@code PUT …/curation-status} (BioModels and MathModels only). */
    CurationStatus replaceCurationStatus(VersionableType type, String id, CurationStatus status) throws ApiException;

    /** #23, #25 {@code PUT …/version-name} (BioModels and MathModels only). */
    VersionName replaceVersionName(VersionableType type, String id, VersionName versionName) throws ApiException;

    /** #13 {@code GET /api/v2/geometries/{geometryId}/referencing-documents}: one page. */
    ReferencingDocumentPage listGeometryReferencingDocuments(String geometryId, String cursor, Integer limit) throws ApiException;

    /** #14 {@code GET /api/v2/field-data/{fieldDataId}/referencing-documents}: one page. */
    ReferencingDocumentPage listFieldDataReferencingDocuments(String fieldDataId, String cursor, Integer limit) throws ApiException;

    /** #15 {@code GET /api/v2/biomodels/{bioModelId}/geometries}. */
    DocumentGeometries listBioModelGeometries(String bioModelId) throws ApiException;

    /** #16 {@code GET /api/v2/mathmodels/{mathModelId}/geometries}. */
    DocumentGeometries listMathModelGeometries(String mathModelId) throws ApiException;

    /** The {@code ETag} header of an answer, by any case of its name; null if absent. */
    static String eTagOf(Map<String, List<String>> headers) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> header : headers.entrySet()) {
            if (header.getKey() != null && header.getKey().equalsIgnoreCase("ETag")
                    && header.getValue() != null && !header.getValue().isEmpty()) {
                return header.getValue().get(0);
            }
        }
        return null;
    }

    /**
     * The generated client of this connection, with {@link #READ_TIMEOUT} on the reads and {@link #WRITE_TIMEOUT} on
     * the writes. The timeouts apply to these calls only ({@link VCellApiClient#getApiClient(Duration)}).
     */
    static DocumentsClient of(VCellApiClient apiClient) {
        return over(apiClient::getApiClient);
    }

    /**
     * These calls over the generated API classes, each built from the client {@code clients} gives for its read
     * timeout (production: the connection's shared client with that timeout; tests: a client signed in as a test
     * user).
     */
    static DocumentsClient over(Function<Duration, ApiClient> clients) {
        return new DocumentsClient() {
            @Override
            public TaggedAccess getAccess(VersionableType type, String id) throws ApiException {
                ApiClient c = clients.apply(READ_TIMEOUT);
                ApiResponse<DocumentAccess> r;
                if (VersionableType.BioModelMetaData.equals(type)) {
                    r = new BioModelsApi(c).getBioModelAccessWithHttpInfo(id);
                } else if (VersionableType.MathModelMetaData.equals(type)) {
                    r = new MathModelsApi(c).getMathModelAccessWithHttpInfo(id);
                } else if (VersionableType.Geometry.equals(type)) {
                    r = new GeometriesApi(c).getGeometryAccessWithHttpInfo(id);
                } else if (VersionableType.VCImage.equals(type)) {
                    r = new ImagesApi(c).getImageAccessWithHttpInfo(id);
                } else {
                    throw new IllegalArgumentException("no access setting for " + type);
                }
                return new TaggedAccess(r.getData(), eTagOf(r.getHeaders()));
            }

            @Override
            public TaggedAccess replaceAccess(VersionableType type, String id, DocumentAccess access, String ifMatch)
                    throws ApiException {
                ApiClient c = clients.apply(WRITE_TIMEOUT);
                ApiResponse<DocumentAccess> r;
                if (VersionableType.BioModelMetaData.equals(type)) {
                    r = new BioModelsApi(c).replaceBioModelAccessWithHttpInfo(id, access, ifMatch);
                } else if (VersionableType.MathModelMetaData.equals(type)) {
                    r = new MathModelsApi(c).replaceMathModelAccessWithHttpInfo(id, access, ifMatch);
                } else if (VersionableType.Geometry.equals(type)) {
                    r = new GeometriesApi(c).replaceGeometryAccessWithHttpInfo(id, access, ifMatch);
                } else if (VersionableType.VCImage.equals(type)) {
                    r = new ImagesApi(c).replaceImageAccessWithHttpInfo(id, access, ifMatch);
                } else {
                    throw new IllegalArgumentException("no access setting for " + type);
                }
                return new TaggedAccess(r.getData(), eTagOf(r.getHeaders()));
            }

            @Override
            public CurationStatus replaceCurationStatus(VersionableType type, String id, CurationStatus status)
                    throws ApiException {
                if (VersionableType.BioModelMetaData.equals(type)) {
                    return new BioModelsApi(clients.apply(WRITE_TIMEOUT)).replaceBioModelCurationStatus(id, status);
                }
                if (VersionableType.MathModelMetaData.equals(type)) {
                    return new MathModelsApi(clients.apply(WRITE_TIMEOUT)).replaceMathModelCurationStatus(id, status);
                }
                throw new IllegalArgumentException("no curation state for " + type);
            }

            @Override
            public VersionName replaceVersionName(VersionableType type, String id, VersionName versionName)
                    throws ApiException {
                if (VersionableType.BioModelMetaData.equals(type)) {
                    return new BioModelsApi(clients.apply(WRITE_TIMEOUT)).replaceBioModelVersionName(id, versionName);
                }
                if (VersionableType.MathModelMetaData.equals(type)) {
                    return new MathModelsApi(clients.apply(WRITE_TIMEOUT)).replaceMathModelVersionName(id, versionName);
                }
                throw new IllegalArgumentException("no version name for " + type);
            }

            @Override
            public ReferencingDocumentPage listGeometryReferencingDocuments(String geometryId, String cursor, Integer limit)
                    throws ApiException {
                return new GeometriesApi(clients.apply(READ_TIMEOUT)).listGeometryReferencingDocuments(geometryId, cursor, limit);
            }

            @Override
            public ReferencingDocumentPage listFieldDataReferencingDocuments(String fieldDataId, String cursor, Integer limit)
                    throws ApiException {
                return new FieldDataApi(clients.apply(READ_TIMEOUT)).listFieldDataReferencingDocuments(fieldDataId, cursor, limit);
            }

            @Override
            public DocumentGeometries listBioModelGeometries(String bioModelId) throws ApiException {
                return new BioModelsApi(clients.apply(READ_TIMEOUT)).listBioModelGeometries(bioModelId);
            }

            @Override
            public DocumentGeometries listMathModelGeometries(String mathModelId) throws ApiException {
                return new MathModelsApi(clients.apply(READ_TIMEOUT)).listMathModelGeometries(mathModelId);
            }
        };
    }
}
