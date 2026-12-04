package org.vcell.restq.v2.arrow;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.apache.arrow.vector.Float8Vector;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.restq.v2.ApiV2;

/**
 * Test-only endpoint exercising the Arrow plumbing (docs/api-v2-field-values-mesh-design.md §9 step 2: "a spike endpoint
 * in tests only"). It is in test sources, so it is never in the built application; and the test profile stores its
 * generated spec in {@code target/generated-test}, so a test run never puts it into {@code target/generated/openapi.yaml},
 * the file {@code tools/validate-openapi-spec.sh} and {@code tools/openapi-clients.sh} copy into {@code tools/openapi.yaml}.
 * Its OpenAPI annotations are the pattern a bulk-array endpoint follows: one {@code 200} with both media types, Arrow
 * as {@code type: string, format: binary}, and {@code 413 too-large}.
 *
 * <p>{@code GET ?values=n&batch=b}: n float64 values {@code 0, 1, …}, b per record batch. {@code hold=true} makes the
 * producer wait after the first batch until the test {@linkplain #release() releases} it, so a test can read that
 * batch while the server is still producing; {@code failAfter=k} throws after k batches; {@code constant=true} makes
 * every value 0.25 (a repetitive field, for compression).
 */
@Path(ApiV2.PATH + "/data/arrow-spike")
@Tag(name = ApiV2.TAG_SIMULATION_DATA)
@PermitAll
public class ArrowSpikeResource {

    static volatile CountDownLatch held = new CountDownLatch(1);
    static volatile CountDownLatch firstBatchWritten = new CountDownLatch(1);

    /** Resets the hold before a test that uses it. */
    static void resetHold() {
        held = new CountDownLatch(1);
        firstBatchWritten = new CountDownLatch(1);
    }

    static void release() {
        held.countDown();
    }

    @Inject
    BulkRepresentations representations;

    @GET
    @Produces({MediaType.APPLICATION_JSON, ArrowStream.MEDIA_TYPE})
    @Operation(operationId = "getArrowSpike", summary = "Test-only bulk array",
            description = "A bulk float64 array as an Arrow IPC stream, or as JSON under the JSON cap.")
    @APIResponse(responseCode = "200", description = "The values", content = {
            @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(type = SchemaType.OBJECT)),
            @Content(mediaType = ArrowStream.MEDIA_TYPE, schema = @Schema(type = SchemaType.STRING, format = "binary"))})
    @APIResponse(responseCode = "413", description = "The JSON form would exceed its cap; ask for Arrow",
            content = @Content(mediaType = Problem.MEDIA_TYPE, schema = @Schema(implementation = Problem.class)))
    public Response get(@QueryParam("values") @DefaultValue("10") int values,
                        @QueryParam("batch") @DefaultValue("1048576") int batch,
                        @QueryParam("hold") @DefaultValue("false") boolean hold,
                        @QueryParam("failAfter") @DefaultValue("-1") int failAfter,
                        @QueryParam("constant") @DefaultValue("false") boolean constant,
                        @Context HttpHeaders headers) {
        if (representations.negotiate(headers) == BulkRepresentations.Form.JSON) {
            representations.requireWithinJsonCap(values);
            double[] array = new double[values];
            for (int i = 0; i < values; i++) {
                array[i] = i;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("values", array);
            return Response.ok(body, MediaType.APPLICATION_JSON_TYPE).build();
        }
        org.apache.arrow.vector.types.pojo.Schema schema =
                new org.apache.arrow.vector.types.pojo.Schema(List.of(ArrowStream.float64Field("value")), Map.of("vcell.spike", "true"));
        ArrowStream stream = new ArrowStream(schema, values, (root, sink) -> {
            Float8Vector vector = (Float8Vector) root.getVector(0);
            vector.allocateNew(Math.min(batch, values));
            int written = 0;
            int batches = 0;
            do {
                if (batches == failAfter) {
                    throw new IOException("spike failure after " + batches + " batches");
                }
                int n = Math.min(batch, values - written);
                for (int i = 0; i < n; i++) {
                    vector.set(i, constant ? 0.25 : written + i);
                }
                vector.setValueCount(n);
                sink.writeBatch(n);
                written += n;
                batches++;
                if (hold && batches == 1) {
                    firstBatchWritten.countDown();
                    try {
                        if (!held.await(30, TimeUnit.SECONDS)) {
                            throw new IOException("the test never released the stream");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException(e);
                    }
                }
            } while (written < values);
        });
        return Response.ok(stream, BulkRepresentations.ARROW).build();
    }
}
