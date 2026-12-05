package org.vcell.admin.cli.sim.reclaim;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Fast")
public class LiveKeysTest {

    @Test
    public void digitsMatchOnlyTheKeysOwnSpelling() {
        LiveKeys keys = LiveKeys.of(12345, 7);
        Assertions.assertTrue(keys.containsDigits("12345"));
        Assertions.assertFalse(keys.containsDigits("012345"), "KeyValue.toString() never writes a leading zero");
        Assertions.assertFalse(keys.containsDigits("1234500"));
        Assertions.assertFalse(keys.containsDigits("1234512345123451234512345"), "longer than a long: never live");
        Assertions.assertFalse(keys.containsDigits(""));
        Assertions.assertFalse(keys.containsDigits("12a45"));
    }

    @Test
    public void longestLiveProperPrefix_isTheOldStyleAmbiguityGuard() {
        LiveKeys keys = LiveKeys.of(12345, 123);
        Assertions.assertEquals("12345", keys.longestLiveProperPrefix("123450003"));
        Assertions.assertEquals("123", keys.longestLiveProperPrefix("1234"));
        Assertions.assertNull(LiveKeys.of(12345).longestLiveProperPrefix("12345"), "a proper prefix leaves at least one digit");
        Assertions.assertNull(keys.longestLiveProperPrefix("98765430000"));
    }

    @Test
    public void builderAndUnion() {
        LiveKeys built = new LiveKeys.Builder().add(5).add(3).add(5).add(9).build();
        Assertions.assertEquals(3, built.size());
        LiveKeys global = LiveKeys.of(1, 2, 3, 5, 9);
        Assertions.assertSame(global, LiveKeys.union(global, built), "a subset adds nothing");
        LiveKeys extra = LiveKeys.union(global, LiveKeys.of(4));
        Assertions.assertTrue(extra.contains(4) && extra.contains(9));
        Assertions.assertEquals(6, extra.size());
    }
}
