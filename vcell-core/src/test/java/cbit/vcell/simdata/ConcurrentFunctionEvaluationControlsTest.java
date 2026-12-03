package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/**
 * The negative controls of {@link ConcurrentFunctionEvaluationTest}: the same concurrent reads with the old, unsafe
 * behaviour switched back on ({@link FunctionEvaluationTestModes}) must produce wrong values or failures, so the tests
 * can catch the races they guard against. Isolated: the switches are static, and no other test may run while one is on.
 */
@Tag("Fast")
@Isolated
public class ConcurrentFunctionEvaluationControlsTest {

    @AfterEach
    public void switchesOff() {
        FunctionEvaluationTestModes.sharedIdentifierBindings = false;
        FunctionEvaluationTestModes.separateLookupAndSimplify = false;
    }

    /** Functions bound to the dataset's shared identifiers number each other's arguments. */
    @Test
    public void sharedIdentifierBindingsGiveWrongValues() throws Exception {
        FunctionEvaluationTestModes.sharedIdentifierBindings = true;
        ConcurrentFunctionEvaluationTest.Outcome outcome =
                ConcurrentFunctionEvaluationTest.sharedVariableReads(ConcurrentFunctionEvaluationTest.controller());
        assertTrue(!outcome.clean(), "the unsafe bindings must be caught: " + outcome);
    }

    /**
     * A function looked up in one context and simplified after another context rebuilt the list takes the other's
     * definitions. The window is short, so the reads repeat (at most 20 rounds) until it is seen.
     */
    @Test
    public void separateLookupAndSimplificationMixesContexts() throws Exception {
        FunctionEvaluationTestModes.separateLookupAndSimplify = true;
        ConcurrentFunctionEvaluationTest.Outcome outcome = null;
        for (int round = 0; round < 20 && (outcome == null || outcome.clean()); round++) {
            outcome = ConcurrentFunctionEvaluationTest.twoContextReads(ConcurrentFunctionEvaluationTest.controller(), 250);
        }
        assertTrue(!outcome.clean(), "the separate lookup must be caught: " + outcome);
    }
}
