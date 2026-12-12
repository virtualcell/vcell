package org.vcell.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The species searches' LIKE patterns ({@link BeanUtils#convertToSQLSearchString}), used with {@code ESCAPE '/'} by
 * the dictionary searches and the BioModel species filter, over RPC and over {@code /api/v2/dictionary}.
 */
@Tag("Fast")
public class BeanUtilsSqlSearchStringTest {

    @Test
    public void aTypedSlashIsEscapedSoItMatchesItself() {
        // without the escape, Oracle refuses '/C' (ORA-01424) and /api/v2 answers 400
        assertEquals("%Ca//CaM%", BeanUtils.convertToSQLSearchString("Ca/CaM"));
        assertEquals("%ATP//%", BeanUtils.convertToSQLSearchString("ATP/"));
    }

    @Test
    public void wildcardsAndTheOtherEscapesAreUnchanged() {
        assertEquals("%ATP%", BeanUtils.convertToSQLSearchString("ATP"));
        assertEquals("AT%", BeanUtils.convertToSQLSearchString("AT*"));
        assertEquals("Ran/_C", BeanUtils.convertToSQLSearchString("Ran_C"));
        assertEquals("5/%", BeanUtils.convertToSQLSearchString("5%"));
        assertEquals("a//%", BeanUtils.convertToSQLSearchString("a/*"));
    }
}
