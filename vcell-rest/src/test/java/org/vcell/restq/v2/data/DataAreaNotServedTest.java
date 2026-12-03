package org.vcell.restq.v2.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.restq.v2.ApiAreas;

/** The data area's scheduled jobs run only on pods that serve the data area (D-22 stage B). */
@Tag("Fast")
public class DataAreaNotServedTest {

    @Test
    public void skipsOnACoreOnlyPod() {
        assertTrue(new DataAreaNotServed(new ApiAreas(List.of("core"))).test(null));
    }

    @Test
    public void runsOnPodsThatServeTheDataArea() {
        assertFalse(new DataAreaNotServed(new ApiAreas(List.of("data"))).test(null));
        assertFalse(new DataAreaNotServed(new ApiAreas(List.of("core", "data"))).test(null));
    }
}
