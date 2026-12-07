package org.vcell.restq.v2;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Set;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaParameter;
import com.tngtech.archunit.core.domain.JavaParameterizedType;
import com.tngtech.archunit.core.domain.JavaType;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import io.quarkus.arc.profile.IfBuildProfile;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.jboss.resteasy.reactive.RestResponse;
import org.vcell.api.dto.users.Preference;
import org.vcell.restq.archfixture.V2ResourceOutsideTheV2Package;
import org.vcell.restq.errors.exceptions.DataAccessWebException;

/**
 * The rules of docs/api-style-guide.md §2.1 and §10.1 for the /api/v2 code in vcell-rest, as build checks
 * (§4.1), deferred by the scaffolding until a v2 resource existed:
 * <ol>
 *   <li>every /api/v2 resource lives in {@code org.vcell.restq.v2}, so the other rules see it;</li>
 *   <li>v2 endpoints take and return only {@code vcell-api-dto} types (§2.1 rule 1);</li>
 *   <li>no records in v2 code: wire types are declared in vcell-api-dto (§2.1 rule 1);</li>
 *   <li>nothing in vcell-rest constructs a DTO: mapping lives in vcell-api-mapping (§2.1 rule 3);</li>
 *   <li>every v2 endpoint declares who may call it (§10.1);</li>
 *   <li>no v2 endpoint declares a v1 error type, which would document v1's JSON error body on it (§9);</li>
 *   <li>vcell-rest does not encode Arrow streams itself: the encoder is vcell-api-mapping's, shared with the desktop's
 *   local viewer server so both write identical bytes (§2.1; docs/api-v2-hosted-viewer-design.md §6.1).</li>
 * </ol>
 * Each rule also runs against deliberately broken fixtures (below, and {@link V2ResourceOutsideTheV2Package}),
 * which it must reject: a negative control that keeps a rule from passing vacuously.
 */
@Tag("Fast")
public class ApiV2ArchitectureTest {

    static final String V2_PACKAGE = "org.vcell.restq.v2..";
    static final String DTO_PACKAGE = "org.vcell.api.dto..";
    static final List<Class<? extends Annotation>> HTTP_METHODS = List.of(GET.class, PUT.class, POST.class, DELETE.class, PATCH.class);
    static final List<Class<? extends Annotation>> ACCESS_DECLARATIONS = List.of(Authenticated.class, RolesAllowed.class, PermitAll.class, DenyAll.class);
    /** Parameters JAX-RS fills from the request line, headers or context; any other parameter is the body. */
    static final Set<String> NON_BODY_PARAMETER_ANNOTATIONS = Set.of(
            "jakarta.ws.rs.PathParam", "jakarta.ws.rs.QueryParam", "jakarta.ws.rs.HeaderParam", "jakarta.ws.rs.CookieParam",
            "jakarta.ws.rs.MatrixParam", "jakarta.ws.rs.FormParam", "jakarta.ws.rs.BeanParam", "jakarta.ws.rs.core.Context",
            "org.jboss.resteasy.reactive.RestPath", "org.jboss.resteasy.reactive.RestQuery", "org.jboss.resteasy.reactive.RestHeader",
            "org.jboss.resteasy.reactive.RestCookie", "org.jboss.resteasy.reactive.RestMatrix", "org.jboss.resteasy.reactive.RestForm");

    static final DescribedPredicate<JavaMethod> AN_ENDPOINT = DescribedPredicate.describe("are endpoints (have an HTTP method annotation)",
            m -> HTTP_METHODS.stream().anyMatch(m::isAnnotatedWith));

    // 1
    static final ArchRule V2_RESOURCES_LIVE_IN_THE_V2_PACKAGE = classes()
            .that(DescribedPredicate.describe("serve /api/v2", ApiV2ArchitectureTest::servesV2))
            .should().resideInAPackage(V2_PACKAGE);

    // 2
    static final ArchRule V2_ENDPOINTS_USE_ONLY_DTOS = methods()
            .that().areDeclaredInClassesThat().resideInAPackage(V2_PACKAGE)
            .and(AN_ENDPOINT)
            .should(takeAndReturnOnlyDtos());

    // 3
    static final ArchRule NO_RECORDS_IN_V2_CODE = noClasses()
            .that().resideInAPackage(V2_PACKAGE)
            .should(beARecord());

    // 4
    static final ArchRule NO_DTO_CONSTRUCTION_IN_VCELL_REST = noClasses()
            .that().resideInAPackage("org.vcell.restq..")
            .should().callConstructorWhere(DescribedPredicate.describe("the constructed class is a vcell-api-dto type",
                    call -> call.getTargetOwner().getPackageName().startsWith("org.vcell.api.dto")));

    // 5
    static final ArchRule V2_ENDPOINTS_DECLARE_WHO_MAY_CALL_THEM = methods()
            .that().areDeclaredInClassesThat().resideInAPackage(V2_PACKAGE)
            .and(AN_ENDPOINT)
            .should(declareWhoMayCallIt());

    // 6
    static final ArchRule V2_ENDPOINTS_DECLARE_NO_V1_ERRORS = methods()
            .that().areDeclaredInClassesThat().resideInAPackage(V2_PACKAGE)
            .and(AN_ENDPOINT)
            .should(declareNoV1ErrorTypes());

    // 7
    static final ArchRule ARROW_IS_ENCODED_IN_VCELL_API_MAPPING = noClasses()
            .that().resideInAPackage("org.vcell.restq..")
            .should().dependOnClassesThat().resideInAPackage("org.apache.arrow.vector.ipc..")
            .because("the Arrow encoder is vcell-api-mapping's ArrowStream, shared by both servers (style guide §2.1)");

    // 8
    static final ArchRule ARROW_ENDPOINTS_PRODUCE_JSON_THEN_ARROW = methods()
            .that().areDeclaredInClassesThat().resideInAPackage(V2_PACKAGE)
            .and(AN_ENDPOINT)
            .should(produceJsonThenArrowIfArrowAtAll())
            .because("BulkRepresentations reproduces RESTEasy Reactive's negotiation over exactly that order (#2407 review)");

    private static JavaClasses production;

    @BeforeAll
    public static void importProductionClasses() {
        production = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("org.vcell.restq");
    }

    @Test
    public void thereAreV2EndpointsToCheck() {
        // guards the method rules: with no v2 endpoint they all pass
        assertFalse(production.stream().filter(ApiV2ArchitectureTest::servesV2).toList().isEmpty(), "no /api/v2 resource found");
    }

    @Test
    public void v2ResourcesLiveInTheV2Package() {
        V2_RESOURCES_LIVE_IN_THE_V2_PACKAGE.check(production);
        assertRejects(V2_RESOURCES_LIVE_IN_THE_V2_PACKAGE, V2ResourceOutsideTheV2Package.class);
    }

    @Test
    public void v2EndpointsTakeAndReturnOnlyDtos() {
        V2_ENDPOINTS_USE_ONLY_DTOS.check(production);
        assertRejects(V2_ENDPOINTS_USE_ONLY_DTOS, ReturnsADomainType.class);
        assertRejects(V2_ENDPOINTS_USE_ONLY_DTOS, TakesADomainBody.class);
        assertRejects(V2_ENDPOINTS_USE_ONLY_DTOS, ReturnsARestResponseOfADomainType.class);
        assertRejects(V2_ENDPOINTS_USE_ONLY_DTOS, ReturnsARawRestResponse.class);
        assertRejects(V2_ENDPOINTS_USE_ONLY_DTOS, StreamsAJsonBody.class);
    }

    @Test
    public void noRecordsInV2Code() {
        NO_RECORDS_IN_V2_CODE.check(production);
        assertRejects(NO_RECORDS_IN_V2_CODE, DeclaresARecord.Body.class);
    }

    @Test
    public void vcellRestNeverConstructsADto() {
        NO_DTO_CONSTRUCTION_IN_VCELL_REST.check(production);
        assertRejects(NO_DTO_CONSTRUCTION_IN_VCELL_REST, MapsInTheResource.class);
    }

    @Test
    public void v2EndpointsDeclareWhoMayCallThem() {
        V2_ENDPOINTS_DECLARE_WHO_MAY_CALL_THEM.check(production);
        assertRejects(V2_ENDPOINTS_DECLARE_WHO_MAY_CALL_THEM, DeclaresNoAccess.class);
    }

    @Test
    public void v2EndpointsDeclareNoV1ErrorTypes() {
        V2_ENDPOINTS_DECLARE_NO_V1_ERRORS.check(production);
        assertRejects(V2_ENDPOINTS_DECLARE_NO_V1_ERRORS, DeclaresAV1Error.class);
    }

    @Test
    public void arrowIsEncodedInVcellApiMapping() {
        ARROW_IS_ENCODED_IN_VCELL_API_MAPPING.check(production);
        assertRejects(ARROW_IS_ENCODED_IN_VCELL_API_MAPPING, EncodesArrowItself.class);
    }

    @Test
    public void arrowEndpointsProduceJsonThenArrow() {
        ARROW_ENDPOINTS_PRODUCE_JSON_THEN_ARROW.check(production);
        assertRejects(ARROW_ENDPOINTS_PRODUCE_JSON_THEN_ARROW, ProducesArrowFirst.class);
    }

    /** The rule must fail on the fixture because of the fixture itself, not because it matched nothing. */
    private static void assertRejects(ArchRule rule, Class<?> fixture) {
        AssertionError e = assertThrows(AssertionError.class, () -> rule.check(new ClassFileImporter().importClasses(fixture)));
        assertTrue(e.getMessage().contains(fixture.getName()) && !e.getMessage().contains("failed to check any classes"),
                "rejected for the wrong reason: " + e.getMessage());
    }

    // ------------------------------------------------------------------ rule helpers

    static boolean servesV2(JavaClass c) {
        if (!c.isAnnotatedWith(Path.class)) {
            return false;
        }
        String path = c.getAnnotationOfType(Path.class).value();
        return ApiV2.isV2Path(path.startsWith("/") ? path : "/" + path);
    }

    private static boolean isDto(JavaClass c) {
        return c.getPackageName().startsWith("org.vcell.api.dto");
    }

    /**
     * {@code RestResponse<D>} with {@code D} a DTO: the typed response of an endpoint that sets its status or headers
     * (202 with {@code Location}, 200 or 202); SmallRye documents it as {@code D}.
     */
    private static boolean isRestResponseOfADto(JavaType type) {
        if (!(type instanceof JavaParameterizedType p) || !p.toErasure().getName().equals(RestResponse.class.getName())) {
            return false;
        }
        List<JavaType> args = p.getActualTypeArguments();
        return args.size() == 1 && args.get(0) instanceof JavaClass c && isDto(c);
    }

    /**
     * A raw {@code Response}: a stored file streamed as it is, documented {@code type: string, format: binary}
     * (docs/api-v2-3d-viewer-data-design.md: "plain byte streams for files"; a FEniCSx bundle file, a Chombo mesh
     * file). Its body is never a Java structure, so there is no DTO to declare; and the writer must be chosen per
     * response (the file's stream, or a problem), which a typed {@code RestResponse<byte[]>} does not allow. Only
     * endpoints that declare every 200 content as binary may.
     */
    private static boolean isFileStream(JavaMethod m) {
        if (!m.getRawReturnType().getName().equals(jakarta.ws.rs.core.Response.class.getName())) {
            return false;
        }
        List<JavaAnnotation<?>> responses = new java.util.ArrayList<>();
        for (JavaAnnotation<JavaMethod> a : m.getAnnotations()) {
            String type = a.getRawType().getName();
            if (type.equals(org.eclipse.microprofile.openapi.annotations.responses.APIResponse.class.getName())) {
                responses.add(a);
            } else if (type.equals(org.eclipse.microprofile.openapi.annotations.responses.APIResponses.class.getName())) {
                for (Object r : (Object[]) a.get("value").orElse(new Object[0])) {
                    responses.add((JavaAnnotation<?>) r);
                }
            }
        }
        for (JavaAnnotation<?> a : responses) {
            if ("200".equals(a.get("responseCode").orElse(null))) {
                Object[] contents = (Object[]) a.get("content").orElse(new Object[0]);
                if (contents.length == 0) {
                    return false;
                }
                for (Object content : contents) {
                    Object schema = ((JavaAnnotation<?>) content).get("schema").orElse(null);
                    if (!(schema instanceof JavaAnnotation<?> s) || !"binary".equals(s.get("format").orElse(null))) {
                        return false;
                    }
                }
                return true;
            }
        }
        return false;
    }

    /**
     * {@code RestResponse<StreamingOutput>} of an endpoint that produces only a file's media type (no JSON, no Arrow):
     * a file served as stored, thin v2's "plain byte streams for files" (docs/api-v2-nonspatial-results-design.md §3.2,
     * NS-3: a SpringSaLaD trajectory and its site names). A JSON or Arrow endpoint still returns a DTO.
     */
    private static boolean isAFileStream(JavaMethod m) {
        if (!(m.getReturnType() instanceof JavaParameterizedType p) || !p.toErasure().getName().equals(RestResponse.class.getName())
                || p.getActualTypeArguments().size() != 1 || !(p.getActualTypeArguments().get(0) instanceof JavaClass c)
                || !c.getName().equals(jakarta.ws.rs.core.StreamingOutput.class.getName())) {
            return false;
        }
        if (!m.isAnnotatedWith(jakarta.ws.rs.Produces.class)) {
            return false;
        }
        String[] produces = m.getAnnotationOfType(jakarta.ws.rs.Produces.class).value();
        for (String type : produces) {
            String t = type.toLowerCase(java.util.Locale.ROOT);
            if (t.contains("json") || t.contains("arrow") || t.contains("*")) {
                return false;
            }
        }
        return produces.length > 0;
    }

    private static boolean isBody(JavaParameter p) {
        for (JavaAnnotation<JavaParameter> a : p.getAnnotations()) {
            if (NON_BODY_PARAMETER_ANNOTATIONS.contains(a.getRawType().getName())) {
                return false;
            }
        }
        return true;
    }

    private static ArchCondition<JavaMethod> takeAndReturnOnlyDtos() {
        return new ArchCondition<>("take and return only vcell-api-dto types") {
            @Override
            public void check(JavaMethod m, ConditionEvents events) {
                JavaClass ret = m.getRawReturnType();
                boolean returnOk = ret.getName().equals("void") || isDto(ret) || isRestResponseOfADto(m.getReturnType())
                        || isFileStream(m)
                        || isAFileStream(m);
                events.add(new SimpleConditionEvent(m, returnOk, m.getFullName() + " returns " + m.getReturnType().getName()));
                for (JavaParameter p : m.getParameters()) {
                    if (isBody(p)) {
                        boolean ok = isDto(p.getRawType());
                        events.add(new SimpleConditionEvent(m, ok, m.getFullName() + " takes a body of type " + p.getRawType().getName()));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaClass> beARecord() {
        return new ArchCondition<>("be a record") {
            @Override
            public void check(JavaClass c, ConditionEvents events) {
                events.add(new SimpleConditionEvent(c, c.isRecord(), c.getName() + (c.isRecord() ? " is" : " is not") + " a record"));
            }
        };
    }

    private static ArchCondition<JavaMethod> declareWhoMayCallIt() {
        return new ArchCondition<>("declare who may call it (@Authenticated, @RolesAllowed, @PermitAll or @DenyAll, on it or its class)") {
            @Override
            public void check(JavaMethod m, ConditionEvents events) {
                boolean ok = ACCESS_DECLARATIONS.stream().anyMatch(a -> m.isAnnotatedWith(a) || m.getOwner().isAnnotatedWith(a));
                events.add(new SimpleConditionEvent(m, ok, m.getFullName() + (ok ? " declares" : " does not declare") + " who may call it"));
            }
        };
    }

    /** An endpoint offering Arrow declares exactly {@code @Produces({application/json, Arrow})}, in that order. */
    private static ArchCondition<JavaMethod> produceJsonThenArrowIfArrowAtAll() {
        return new ArchCondition<>("produce exactly [application/json, " + org.vcell.api.mapping.arrow.ArrowStream.MEDIA_TYPE
                + "] if it produces Arrow") {
            @Override
            public void check(JavaMethod m, ConditionEvents events) {
                if (!m.isAnnotatedWith(jakarta.ws.rs.Produces.class)) {
                    return;
                }
                List<String> produces = List.of(m.getAnnotationOfType(jakarta.ws.rs.Produces.class).value());
                if (!produces.contains(org.vcell.api.mapping.arrow.ArrowStream.MEDIA_TYPE)) {
                    return;
                }
                boolean ok = produces.equals(List.of(org.vcell.restq.v2.arrow.BulkRepresentations.PRODUCES));
                events.add(new SimpleConditionEvent(m, ok, m.getFullName() + " produces " + produces));
            }
        };
    }

    private static ArchCondition<JavaMethod> declareNoV1ErrorTypes() {
        return new ArchCondition<>("declare no v1 error type (org.vcell.restq.errors) in its throws clause") {
            @Override
            public void check(JavaMethod m, ConditionEvents events) {
                for (JavaClass thrown : m.getThrowsClause().getTypes()) {
                    boolean ok = !thrown.getPackageName().startsWith("org.vcell.restq.errors");
                    events.add(new SimpleConditionEvent(m, ok, m.getFullName() + " throws " + thrown.getName()));
                }
            }
        };
    }

    // ------------------------------------------------------------------ fixtures each rule must reject
    // @IfBuildProfile with a profile that never exists keeps Quarkus from registering them as endpoints.

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/domain-return")
    @Authenticated
    public static class ReturnsADomainType {
        @GET
        public org.vcell.util.Preference get() { return null; }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/rest-response-domain")
    @Authenticated
    public static class ReturnsARestResponseOfADomainType {
        @GET
        public RestResponse<org.vcell.util.Preference> get() { return null; }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/rest-response-raw")
    @Authenticated
    @SuppressWarnings("rawtypes")
    public static class ReturnsARawRestResponse {
        @GET
        public RestResponse get() { return null; }
    }

    /** A file stream is only for a file's media type: a JSON endpoint returns a DTO. */
    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/json-stream")
    @Authenticated
    public static class StreamsAJsonBody {
        @GET
        @jakarta.ws.rs.Produces("application/json")
        public RestResponse<jakarta.ws.rs.core.StreamingOutput> get() { return null; }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/domain-body")
    @Authenticated
    public static class TakesADomainBody {
        @PUT
        public Preference put(org.vcell.util.Preference body) { return null; }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/record")
    @Authenticated
    public static class DeclaresARecord {
        public record Body(String key) { }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/mapping")
    @Authenticated
    public static class MapsInTheResource {
        @GET
        public Preference get() { return new Preference("k", "v"); }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/no-access")
    public static class DeclaresNoAccess {
        @GET
        public Preference get() { return null; }
    }

    public static class EncodesArrowItself {
        public void write(org.apache.arrow.vector.VectorSchemaRoot root, java.io.OutputStream out) throws java.io.IOException {
            new org.apache.arrow.vector.ipc.ArrowStreamWriter(root, null, out).start();
        }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/v1-error")
    @Authenticated
    public static class DeclaresAV1Error {
        @GET
        public Preference get() throws DataAccessWebException { return null; }
    }

    @IfBuildProfile("archunit-fixture-never-active")
    @Path("/api/v2/archunit-fixtures/arrow-first")
    @Authenticated
    public static class ProducesArrowFirst {
        @GET
        @jakarta.ws.rs.Produces({org.vcell.api.mapping.arrow.ArrowStream.MEDIA_TYPE, jakarta.ws.rs.core.MediaType.APPLICATION_JSON})
        public Preference get() { return null; }
    }
}
