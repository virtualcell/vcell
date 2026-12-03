package org.vcell.api.mapping.users;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.users.Preference;
import org.vcell.api.dto.users.Preferences;

/** DB-free round-trip and validation tests for {@link PreferenceMapper} (docs/api-style-guide.md §2.1 rule 4, §3.1.5). */
@Tag("Fast")
public class PreferenceMapperTest {

    private static org.vcell.util.Preference[] domain(String... keyValues) {
        org.vcell.util.Preference[] prefs = new org.vcell.util.Preference[keyValues.length / 2];
        for (int i = 0; i < prefs.length; i++) {
            prefs[i] = new org.vcell.util.Preference(keyValues[2 * i], keyValues[2 * i + 1]);
        }
        return prefs;
    }

    private static List<String> asKeyValues(org.vcell.util.Preference[] prefs) {
        List<String> out = new ArrayList<>();
        Arrays.stream(prefs).sorted((a, b) -> a.getKey().compareTo(b.getKey()))
                .forEach(p -> { out.add(p.getKey()); out.add(p.getValue()); });
        return out;
    }

    @Test
    public void domainToDtoToDomainKeepsEveryPreference() {
        org.vcell.util.Preference[] original = domain("WARN3", "true", "GEN_PREF1", "it's \"quoted\" & <odd>", "WARN10", "false");
        org.vcell.util.Preference[] roundTripped = PreferenceMapper.toDomain(PreferenceMapper.toDto(original));
        assertEquals(asKeyValues(original), asKeyValues(roundTripped));
    }

    @Test
    public void dtoToDomainToDtoIsIdentityForSortedInput() {
        Preferences original = new Preferences(List.of(new Preference("GEN_PREF2", "x"), new Preference("WARN1", "true")));
        assertEquals(original, PreferenceMapper.toDto(PreferenceMapper.toDomain(original)));
    }

    @Test
    public void toDtoSortsByKey() {
        Preferences dto = PreferenceMapper.toDto(domain("b", "2", "a", "1", "c", "3"));
        assertEquals(List.of("a", "b", "c"), dto.preferences().stream().map(Preference::key).toList());
    }

    @Test
    public void noPreferencesIsAnEmptyListNeverNull() {
        assertEquals(List.of(), PreferenceMapper.toDto(null).preferences());
        assertEquals(List.of(), PreferenceMapper.toDto(new org.vcell.util.Preference[0]).preferences());
        assertArrayEquals(new org.vcell.util.Preference[0], PreferenceMapper.toDomain(new Preferences(List.of())));
    }

    @Test
    public void wireLimitsMatchTheDomain() {
        assertEquals(org.vcell.util.Preference.MAX_KEY_LENGTH, Preference.MAX_KEY_LENGTH);
        assertEquals(org.vcell.util.Preference.MAX_VALUE_LENGTH, Preference.MAX_VALUE_LENGTH);
    }

    @Test
    public void validPreferencesHaveNoErrors() {
        Preferences dto = new Preferences(List.of(new Preference("k".repeat(128), "v".repeat(4000))));
        assertEquals(List.of(), PreferenceMapper.validate(dto));
    }

    @Test
    public void aMissingListIsRequired() {
        assertEquals(List.of("preferences required"), codes(PreferenceMapper.validate(new Preferences(null))));
    }

    @Test
    public void aNullEntryIsRequired() {
        assertEquals(List.of("preferences[0] required"),
                codes(PreferenceMapper.validate(new Preferences(Collections.singletonList(null)))));
    }

    @Test
    public void nullOrEmptyKeysAndValuesAreRequired() {
        Preferences dto = new Preferences(List.of(new Preference(null, "v"), new Preference("k", ""), new Preference("", null)));
        assertEquals(List.of("preferences[0].key required", "preferences[1].value required",
                "preferences[2].key required", "preferences[2].value required"), codes(PreferenceMapper.validate(dto)));
    }

    @Test
    public void lengthsAreCountedAsStoredWithQuotesEscaped() {
        // 22 quotes are 132 characters once escaped (&apos;), over the 128 limit, though only 22 long
        Preferences dto = new Preferences(List.of(new Preference("'".repeat(22), "v"), new Preference("k", "v".repeat(4001))));
        assertEquals(List.of("preferences[0].key too-long", "preferences[1].value too-long"), codes(PreferenceMapper.validate(dto)));
    }

    @Test
    public void lengthsAreCountedInUtf8Bytes() {
        // 2000 'é' are 2000 characters but 4000 bytes: at the limit. One more is over it, though far under
        // 4000 characters. Oracle's varchar2(4000) holds 4000 bytes unless the database counts characters.
        Preferences atLimit = new Preferences(List.of(new Preference("k", "\u00e9".repeat(2000))));
        assertEquals(List.of(), codes(PreferenceMapper.validate(atLimit)));
        Preferences over = new Preferences(List.of(new Preference("k", "\u00e9".repeat(2001)),
                new Preference("\u4e2d".repeat(43), "v")));  // 43 CJK characters are 129 bytes
        assertEquals(List.of("preferences[0].value too-long", "preferences[1].key too-long"),
                codes(PreferenceMapper.validate(over)));
    }

    @Test
    public void duplicateKeysAreRefused() {
        Preferences dto = new Preferences(List.of(new Preference("a", "1"), new Preference("b", "2"), new Preference("a", "3")));
        assertEquals(List.of("preferences[2].key duplicate"), codes(PreferenceMapper.validate(dto)));
    }

    @Test
    public void toDomainRefusesInvalidPreferences() {
        assertThrows(IllegalArgumentException.class,
                () -> PreferenceMapper.toDomain(new Preferences(List.of(new Preference("a", "1"), new Preference("a", "2")))));
    }

    @Test
    public void theSizeLimitIsFiveHundredPreferences() {
        List<Preference> atLimit = new ArrayList<>();
        for (int i = 0; i < Preferences.MAX_PREFERENCES; i++) {
            atLimit.add(new Preference("k" + i, "v"));
        }
        assertFalse(PreferenceMapper.exceedsSizeLimit(new Preferences(atLimit)));
        atLimit.add(new Preference("one-more", "v"));
        assertTrue(PreferenceMapper.exceedsSizeLimit(new Preferences(atLimit)));
        assertFalse(PreferenceMapper.exceedsSizeLimit(new Preferences(null)));
    }

    private static List<String> codes(List<FieldError> errors) {
        return errors.stream().map(e -> e.field() + " " + e.code()).toList();
    }
}
