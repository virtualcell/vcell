package cbit.vcell.message.server.htc.slurm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import cbit.vcell.resource.PropertyLoader;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** The sbatch time limit is ASCII digits whatever the JVM's default locale (Thai digits here). */
@Tag("Fast")
@Isolated("sets the JVM's default locale")
public class SlurmTimeLimitLocaleTest {

    @Test
    public void timeLimitIsAsciiUnderThaiDigits() {
        System.setProperty(PropertyLoader.vcellServerIDProperty, "REL"); // HtcProxy reads it when the class loads
        Locale saved = Locale.getDefault();
        Locale savedFormat = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.forLanguageTag("th-TH-u-nu-thai"));
            // 10 jobs, 2 slots, 600 s each: 5 batches * 10 min = 50 min, +20% = 60 min
            assertEquals("01:00:00", SlurmProxy.computeSlurmTimeLimit(10, 2, 600));
            // long form: far more work than the cap is clamped to 20-23:59:00
            assertEquals("20-23:59:00", SlurmProxy.computeSlurmTimeLimit(1000, 1, 3600 * 5));
            // a few days: 84 h of work + 20% cushion = 100 h 48 min
            assertEquals("4-04:48:00", SlurmProxy.computeSlurmTimeLimit(7, 1, 12 * 3600));
        } finally {
            Locale.setDefault(saved);
            Locale.setDefault(Locale.Category.FORMAT, savedFormat);
        }
    }
}
