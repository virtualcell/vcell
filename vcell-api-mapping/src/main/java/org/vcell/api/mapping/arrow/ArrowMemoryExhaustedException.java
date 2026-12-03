package org.vcell.api.mapping.arrow;

import java.io.IOException;

/**
 * An Arrow stream needed more off-heap memory than {@link ArrowStream#maxBytes()} allows. Transient: other streams
 * release theirs when they end. {@link #nothingFlushed()} tells a server whether the response is still unsent, so it can
 * answer {@code 503} with {@code Retry-After} instead of aborting a response already under way.
 */
public class ArrowMemoryExhaustedException extends IOException {

    private final boolean nothingFlushed;

    public ArrowMemoryExhaustedException(long maxBytes, boolean flushed, Throwable cause) {
        super("Arrow memory is exhausted (limit " + maxBytes + " bytes)", cause);
        this.nothingFlushed = !flushed;
    }

    /** True when the stream had flushed nothing to its output before the allocation failed. */
    public boolean nothingFlushed() {
        return nothingFlushed;
    }
}
