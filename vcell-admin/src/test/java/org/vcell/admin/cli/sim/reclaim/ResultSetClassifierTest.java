package org.vcell.admin.cli.sim.reclaim;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.vcell.admin.cli.sim.reclaim.EntryClass.*;

/**
 * The claimed-set rule over the catalog's truth table, both styles, including the old-style collision cases.
 * Every safety rule of the classifier has a negative control: with the rule disabled, a kept entry becomes an orphan
 * candidate, so the truth-table assertion would fail.
 */
@Tag("Fast")
public class ResultSetClassifierTest {

    @TempDir
    Path tmp;

    private ReclaimFixture fixture;

    private Map<String, ResultSetClassifier.Classified> classify(ResultSetClassifier.Rules rules) throws Exception {
        fixture = new ReclaimFixture(tmp).buildTruthTable();
        ResultSetReclaim.Settings settings = new ResultSetReclaim.Settings();
        settings.clock = ReclaimFixture.CLOCK;
        settings.roots.put("primary", fixture.root);
        ResultSetReclaim reclaim = new ResultSetReclaim(ReclaimFixture.liveKeys(), settings, new PrintStream(new ByteArrayOutputStream()));
        reclaim.rules = rules;
        ResultSetReclaim.UserScan scan = reclaim.scanUser("primary", fixture.root, ReclaimFixture.USER, null);
        Map<String, ResultSetClassifier.Classified> byName = new LinkedHashMap<>();
        for (ResultSetClassifier.Classified c : scan.rows()) {
            byName.put(c.entry().name(), c);
        }
        Assertions.assertTrue(scan.unreadableLogs().isEmpty(), "every live log must parse: " + scan.unreadableLogs());
        return byName;
    }

    /** Names whose expected class differs from the actual one. */
    private List<String> mismatches(Map<String, ResultSetClassifier.Classified> actual) {
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, EntryClass> e : fixture.expected.entrySet()) {
            ResultSetClassifier.Classified c = actual.get(e.getKey());
            if (c == null) {
                wrong.add(e.getKey() + ": missing");
            } else if (c.entryClass() != e.getValue()) {
                wrong.add(e.getKey() + ": expected " + e.getValue().label() + ", got " + c.entryClass().label() + " (" + c.reason() + ")");
            }
        }
        return wrong;
    }

    @Test
    public void truthTable_everyEntryGetsItsCatalogClass() throws Exception {
        Map<String, ResultSetClassifier.Classified> actual = classify(ResultSetClassifier.Rules.ALL);
        Assertions.assertEquals(fixture.expected.size(), actual.size(), "every entry is classified exactly once");
        List<String> wrong = mismatches(actual);
        Assertions.assertTrue(wrong.isEmpty(), String.join("\n", wrong));
        Assertions.assertTrue(fixture.expected.size() > 150, "the truth table is the full catalog, not a sample");
    }

    @Test
    public void collisionCases_resolvedByTheLiveLog() throws Exception {
        Map<String, ResultSetClassifier.Classified> actual = classify(ResultSetClassifier.Rules.ALL);
        // the old-style zip 00 of live key 12345: a greedy parse reads it as key 1234500 and deletes it
        Assertions.assertEquals(CLAIMED, actual.get("SimID_1234500.zip").entryClass());
        Assertions.assertTrue(actual.get("SimID_1234500.zip").reason().contains("SimID_12345.log"), actual.get("SimID_1234500.zip").reason());
        Assertions.assertEquals(CLAIMED, actual.get("SimID_123450003.sim").entryClass());
        Assertions.assertEquals(CLAIMED, actual.get("SimID_123450003.sim.Z").entryClass());
        // orphan key 1234500: ambiguous in old style (live prefix 12345), a plain orphan in new style
        Assertions.assertEquals(AMBIGUOUS, actual.get("SimID_1234500.log").entryClass());
        Assertions.assertEquals(ORPHAN_CANDIDATE, actual.get("SimID_1234500_0_.log").entryClass());
        // the unlisted indexed names of a live old-style key are never orphans
        Assertions.assertEquals(AMBIGUOUS, actual.get("SimID_123451234.sim").entryClass());
        Assertions.assertEquals(AMBIGUOUS, actual.get("SimID_1234510.zip").entryClass());
    }

    @Test
    public void logListedFiles_kept_evenUnderAKeyWithNoRow() throws Exception {
        Map<String, ResultSetClassifier.Classified> actual = classify(ResultSetClassifier.Rules.ALL);
        Assertions.assertEquals(CLAIMED, actual.get("SimID_44444_3_00.zip").entryClass());
        Assertions.assertTrue(actual.get("SimID_44444_3_00.zip").reason().contains("SimID_55555_3_.log"));
        Assertions.assertEquals(CLAIMED, actual.get("SimID_234560000.sim").entryClass(), "format-1 log of old-style key 23456");
    }

    @Test
    public void unclassifiedAmbiguousAndSymlinks_neverOrphanCandidates() throws Exception {
        Map<String, ResultSetClassifier.Classified> actual = classify(ResultSetClassifier.Rules.ALL);
        for (Map.Entry<String, EntryClass> e : fixture.expected.entrySet()) {
            if (e.getValue() == UNCLASSIFIED || e.getValue() == AMBIGUOUS || e.getValue() == SYMLINK || e.getValue() == RECENT) {
                Assertions.assertNotEquals(ORPHAN_CANDIDATE, actual.get(e.getKey()).entryClass(), e.getKey());
            }
        }
    }

    // ---------------------------------------------------------------------------------------- negative controls

    /** Disabling a rule must turn at least one entry the truth table keeps into an orphan candidate. */
    private void assertRuleIsLoadBearing(ResultSetClassifier.Rules disabled, String... namesThatBecomeOrphans) throws Exception {
        Map<String, ResultSetClassifier.Classified> actual = classify(disabled);
        Assertions.assertFalse(mismatches(actual).isEmpty(), "with the rule disabled the truth table must fail");
        for (String name : namesThatBecomeOrphans) {
            Assertions.assertEquals(ORPHAN_CANDIDATE, actual.get(name).entryClass(), name);
        }
    }

    @Test
    public void negativeControl_liveKeyClaim() throws Exception {
        assertRuleIsLoadBearing(new ResultSetClassifier.Rules(false, true, true, true, true, true),
                "SimID_55555_0_.mesh", "SimID_88888_0_.log", "SimID_99999_2_.functions", "SimID_77777_0_00.zip");
    }

    @Test
    public void negativeControl_logClaim() throws Exception {
        assertRuleIsLoadBearing(new ResultSetClassifier.Rules(true, false, true, true, true, true),
                "SimID_44444_3_00.zip");
    }

    @Test
    public void negativeControl_ambiguityGuard() throws Exception {
        assertRuleIsLoadBearing(new ResultSetClassifier.Rules(true, true, false, true, true, true),
                "SimID_123451234.sim", "SimID_1234510.zip", "SimID_1234500.log");
    }

    @Test
    public void negativeControl_symlinkRule() throws Exception {
        // alone, the shape check still keeps a link (a link is not the file or directory a pattern expects) ...
        Map<String, ResultSetClassifier.Classified> actual = classify(new ResultSetClassifier.Rules(true, true, true, false, true, true));
        Assertions.assertFalse(mismatches(actual).isEmpty(), "with the rule disabled the truth table must fail");
        Assertions.assertEquals(UNCLASSIFIED, actual.get("SimID_44444_0_.log").entryClass());
    }

    @Test
    public void negativeControl_symlinkRuleAndShapeCheck() throws Exception {
        // ... so the two together are what keeps a symlink from being acted on
        assertRuleIsLoadBearing(new ResultSetClassifier.Rules(true, true, true, false, true, false),
                "SimID_44444_0_.log", "SimID_44444_0_.fenics", "SimID_44444_0_.mesh");
    }

    @Test
    public void negativeControl_ageGuard() throws Exception {
        assertRuleIsLoadBearing(new ResultSetClassifier.Rules(true, true, true, true, false, true),
                "SimID_66666_2_.log", "SimID_66666_2_.fenics");
    }

    @Test
    public void negativeControl_unclassifiedRule() throws Exception {
        assertRuleIsLoadBearing(new ResultSetClassifier.Rules(true, true, true, true, true, false),
                "SimID_66666_0_.weird", "SimID_66666_1_.log", "SimID_66666_1_.fenics");
    }
}
