package org.vcell.api.dto.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The {@code errors[].code} catalogue (contract-defaults CD-106). */
@Tag("Fast")
public class FieldErrorTest {

    @Test
    public void catalogueDescriptionInTheSpecListsEveryCode() {
        // the group headings ("for simulation data:") are prose, not codes
        String codesOnly = FieldError.CODE_CATALOGUE.replaceAll("for [^:]*:", "");
        List<String> listed = Arrays.stream(codesOnly.split("[,;.]"))
                .map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        assertEquals(FieldError.codes(), listed, "update FieldError.CODE_CATALOGUE when the catalogue changes");
    }

    @Test
    public void codesAreUniqueAndKebabCase() {
        Set<String> seen = new HashSet<>();
        for (String code : FieldError.codes()) {
            assertTrue(seen.add(code), "duplicate code " + code);
            assertTrue(code.matches("[a-z]+(-[a-z]+)*"), "code " + code);
        }
        assertEquals(26, seen.size());
    }
}
