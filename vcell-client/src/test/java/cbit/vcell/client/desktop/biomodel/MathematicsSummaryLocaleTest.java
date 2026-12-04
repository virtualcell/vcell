package cbit.vcell.client.desktop.biomodel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** formatValue formats a number and parses it back (the German locale writes "6,022E+23", which BigDecimal rejects); that must not depend on the JVM's default locale. */
@Tag("Fast")
@Isolated("sets the JVM's default locale")
public class MathematicsSummaryLocaleTest {

    @Test
    public void scientificValueIsFormattedUnderGermanDecimalComma() {
        Locale saved = Locale.getDefault();
        Locale savedFormat = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("6.02214179 × 10²³", MathematicsSummary.formatValue(6.02214179e23));
        } finally {
            Locale.setDefault(saved);
            Locale.setDefault(Locale.Category.FORMAT, savedFormat);
        }
    }
}
