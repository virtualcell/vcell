package org.vcell.api.dto;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rules of docs/api-style-guide.md §2.1 for vcell-api-dto, as build checks. The Maven Enforcer
 * rules in this module's pom cover the same ground at the artifact level; these cover what an
 * artifact check cannot see (class shapes and names).
 */
@Tag("Fast")
public class DtoArchitectureTest {

    private static final String DTO_PACKAGES = "org.vcell.api.dto..";

    private static JavaClasses dtoClasses;

    @BeforeAll
    public static void importDtoClasses() {
        dtoClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("org.vcell.api.dto");
    }

    @Test
    public void moduleHasClassesToCheck() {
        // Guards every other test here: an empty import passes every rule.
        assertFalse(dtoClasses.isEmpty(), "no classes imported from org.vcell.api.dto");
    }

    /** §2.1: records only; enums carry stable wire values; sealed interfaces type a discriminated union (§1.3). */
    @Test
    public void dtosAreRecordsEnumsOrSealedInterfaces() {
        classes().that().resideInAPackage(DTO_PACKAGES)
                .and().doNotHaveSimpleName("package-info")
                // an enum constant with a body compiles to an anonymous subclass of the enum
                .and().areNotAnonymousClasses()
                // an annotation marks a record component for the spec, as @Schema does; it is not a wire type
                // (org.vcell.api.dto.Float64, style §2.3 rule 2)
                .and().areNotAnnotations()
                .should(beRecordEnumOrSealedInterface())
                .check(dtoClasses);
    }

    /** §2.1 rule 2: no domain type in a DTO, not even as a field. */
    @Test
    public void dtosDoNotDependOnVCellDomainClasses() {
        noClasses().that().resideInAPackage(DTO_PACKAGES)
                .should().dependOnClassesThat(
                        DescribedPredicate.describe("are VCell classes outside org.vcell.api.dto",
                                (JavaClass c) -> (c.getPackageName().startsWith("cbit.")
                                        || c.getPackageName().equals("cbit")
                                        || c.getPackageName().startsWith("org.vcell.")
                                        || c.getPackageName().equals("org.vcell"))
                                        && !(c.getPackageName().equals("org.vcell.api.dto")
                                        || c.getPackageName().startsWith("org.vcell.api.dto."))))
                .check(dtoClasses);
    }

    /** §2.1 table: Jackson and MicroProfile OpenAPI annotations only, besides the JDK. */
    @Test
    public void dtosDependOnlyOnTheJdkAndTheAllowedAnnotations() {
        classes().that().resideInAPackage(DTO_PACKAGES)
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..",
                        "com.fasterxml.jackson.annotation..",
                        "org.eclipse.microprofile.openapi.annotations..",
                        DTO_PACKAGES)
                .check(dtoClasses);
    }

    /** §2.1 DTO names: no Dto, Rep, Record or Representation suffixes; the package says they are DTOs. */
    @Test
    public void dtoNamesHaveNoTypeSuffix() {
        noClasses().that().resideInAPackage(DTO_PACKAGES)
                .should().haveSimpleNameEndingWith("Dto")
                .orShould().haveSimpleNameEndingWith("DTO")
                .orShould().haveSimpleNameEndingWith("Rep")
                .orShould().haveSimpleNameEndingWith("Record")
                .orShould().haveSimpleNameEndingWith("Representation")
                .check(dtoClasses);
    }

    /** §2.1: SmallRye names schemas by simple class name, so two {@code Status} records would collide in the spec. */
    @Test
    public void simpleNamesAreUniqueAcrossTheModule() {
        Map<String, List<String>> byName = dtoClasses.stream()
                .filter(c -> !c.getSimpleName().equals("package-info"))
                .filter(c -> !c.isAnonymousClass() && !c.isLocalClass())
                .collect(Collectors.groupingBy(JavaClass::getSimpleName, TreeMap::new,
                        Collectors.mapping(JavaClass::getName, Collectors.toList())));
        Map<String, List<String>> duplicates = byName.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, TreeMap::new));
        assertTrue(duplicates.isEmpty(),
                "simple class names must be unique across vcell-api-dto (OpenAPI schema names): " + duplicates);
    }

    /**
     * §2.2 rule 1: a DTO enum tolerates values it does not know, with an {@code UNKNOWN} constant and a static
     * {@code @JsonCreator} factory. {@code ProblemType} is the catalogue, not a wire value: clients read a
     * problem's {@code type} as a string and look it up with {@code fromType}.
     */
    @Test
    public void dtoEnumsTolerateUnknownValues() {
        classes().that().resideInAPackage(DTO_PACKAGES).and().areEnums()
                .and().doNotHaveFullyQualifiedName("org.vcell.api.dto.problem.ProblemType")
                .should(haveUnknownAndAJsonCreator())
                .check(dtoClasses);
    }

    private static ArchCondition<JavaClass> haveUnknownAndAJsonCreator() {
        return new ArchCondition<>("have an UNKNOWN constant and a static @JsonCreator factory") {
            @Override
            public void check(JavaClass c, ConditionEvents events) {
                boolean unknown = c.getEnumConstants().stream().anyMatch(k -> k.name().equals("UNKNOWN"));
                boolean creator = c.getMethods().stream().anyMatch(m ->
                        m.getModifiers().contains(com.tngtech.archunit.core.domain.JavaModifier.STATIC)
                                && m.isAnnotatedWith("com.fasterxml.jackson.annotation.JsonCreator"));
                boolean ok = unknown && creator;
                events.add(new SimpleConditionEvent(c, ok, c.getName() + (ok ? " has " : " lacks ")
                        + "an UNKNOWN constant and a static @JsonCreator factory"));
            }
        };
    }

    private static ArchCondition<JavaClass> beRecordEnumOrSealedInterface() {
        return new ArchCondition<>("be a record, an enum or a sealed interface") {
            @Override
            public void check(JavaClass c, ConditionEvents events) {
                boolean ok = c.isRecord() || c.isEnum() || (c.isInterface() && c.isSealed());
                events.add(new SimpleConditionEvent(c, ok,
                        c.getName() + (ok ? " is " : " is not ") + "a record, an enum or a sealed interface"));
            }
        };
    }
}
