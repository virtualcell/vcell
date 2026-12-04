package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Array;
import java.net.URL;
import java.net.URLClassLoader;
import java.text.DecimalFormat;
import java.util.Locale;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.vcell.util.BeanUtils;
import org.vcell.util.springsalad.IOHelp;

/**
 * Numbers written into solver input (the Langevin .lngv site lines) and generated names (BeanUtils date-time stamps)
 * do not follow the JVM's default locale. Thai digits and, for example, German decimal commas would otherwise leak
 * into text the solver parses. Isolated: it changes the JVM's default locale (restored in {@code finally}).
 */
@Tag("Fast")
@Isolated("sets the JVM's default locale")
public class LocaleIndependentSolverInputTest {

    private static final Locale THAI_DIGITS = Locale.forLanguageTag("th-TH-u-nu-thai");

    private interface Body {
        void run() throws Exception;
    }

    private static void inLocale(Locale locale, Body body) throws Exception {
        Locale saved = Locale.getDefault();
        Locale savedFormat = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(locale);
            body.run();
        } finally {
            Locale.setDefault(saved);
            Locale.setDefault(Locale.Category.FORMAT, savedFormat);
        }
    }

    /** IOHelp builds its formats when the class loads, so load a fresh copy of it while the locale is set. */
    private static String formatSite(double value) throws Exception {
        URL classes = IOHelp.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader = new URLClassLoader(new URL[]{classes}, ClassLoader.getPlatformClassLoader())) {
            Class<?> fresh = Class.forName(IOHelp.class.getName(), true, loader);
            assertTrue(fresh != IOHelp.class, "a freshly loaded copy");
            Object formats = fresh.getField("DF").get(null);
            return ((DecimalFormat) Array.get(formats, 5)).format(value);
        }
    }

    @Test
    public void ioHelpFormatsAreRootLocale() throws Exception {
        inLocale(THAI_DIGITS, () -> {
            assertFalse(String.format("%d", 7).matches("[0-9]+"), "negative control: default formatting is not ASCII");
            assertEquals("12.34500", formatSite(12.345));
        });
        inLocale(Locale.GERMANY, () -> assertEquals("12.34500", formatSite(12.345)));
    }

    @Test
    public void generatedDateTimeStampIsAscii() throws Exception {
        inLocale(THAI_DIGITS, () -> {
            String stamp = BeanUtils.generateDateTimeString();
            assertTrue(stamp.matches("[0-9]{8}_[0-9]{6}"), stamp);
        });
    }
}
