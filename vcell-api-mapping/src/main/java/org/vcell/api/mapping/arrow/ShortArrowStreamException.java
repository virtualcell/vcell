package org.vcell.api.mapping.arrow;

import java.io.IOException;

/**
 * An Arrow stream carried a different number of rows than its schema declared ({@link ArrowStream#ROW_COUNT_KEY}):
 * usually a response cut short, which Arrow's own reader would have taken for a complete, shorter result.
 */
public class ShortArrowStreamException extends IOException {

    private final long declaredRows;
    private final long readRows;

    public ShortArrowStreamException(long declaredRows, long readRows) {
        super("the Arrow stream declared " + declaredRows + " rows but " + (readRows < declaredRows ? "ended after " : "carried ")
                + readRows + "; the response was cut short or is corrupt");
        this.declaredRows = declaredRows;
        this.readRows = readRows;
    }

    public long declaredRows() {
        return declaredRows;
    }

    public long readRows() {
        return readRows;
    }
}
