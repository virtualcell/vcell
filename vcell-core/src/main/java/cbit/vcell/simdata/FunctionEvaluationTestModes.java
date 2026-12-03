package cbit.vcell.simdata;

/**
 * Test-only switches that put back the unsafe behaviour of function evaluation, so that its concurrency tests can show,
 * as committed negative controls, that they catch it ({@code ConcurrentFunctionEvaluationTest}). Both are off in every
 * real run; only tests in this package set them, and only inside a test that runs isolated from all others.
 */
final class FunctionEvaluationTestModes {

    /** On: expressions are bound to the dataset's shared identifiers, not to private copies (the race fixed in #2386). */
    static volatile boolean sharedIdentifierBindings = false;

    /**
     * On: a function is looked up and simplified under two separate lock acquisitions, so another output context can
     * rebuild the function list in between (the race fixed in #2386).
     */
    static volatile boolean separateLookupAndSimplify = false;

    private FunctionEvaluationTestModes() {
    }
}
