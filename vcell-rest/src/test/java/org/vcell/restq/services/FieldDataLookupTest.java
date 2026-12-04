package org.vcell.restq.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;

/**
 * {@link FieldDataLookup#read}: the query's own error is the one reported, with an error releasing the connection
 * after it added as suppressed (#2434 review: a {@code finally} that threw replaced it); the connection is released
 * once whatever happens.
 */
@Tag("Fast")
public class FieldDataLookupTest {

    static final KeyValue KEY = new KeyValue("123");

    @Test
    public void theQuerysErrorIsKeptAndTheReleaseErrorSuppressed() {
        SQLException query = new SQLException("ORA-00942: table or view does not exist");
        SQLException release = new SQLException("connection already closed");
        AtomicInteger releases = new AtomicInteger();
        DataAccessException e = assertThrows(DataAccessException.class, () -> FieldDataLookup.read(KEY,
                () -> { throw query; }, () -> { releases.incrementAndGet(); throw release; }));
        assertSame(query, e.getCause(), "the query's error is the cause");
        assertEquals(1, query.getSuppressed().length);
        assertSame(release, query.getSuppressed()[0], "the release error is suppressed beside it");
        assertEquals(1, releases.get());
    }

    @Test
    public void aRuntimeErrorOfTheQueryIsKeptToo() {
        IllegalStateException query = new IllegalStateException("bad row");
        SQLException release = new SQLException("connection already closed");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> FieldDataLookup.read(KEY,
                () -> { throw query; }, () -> { throw release; }));
        assertSame(query, e);
        assertSame(release, e.getSuppressed()[0]);
    }

    @Test
    public void aReleaseErrorAfterASuccessfulQueryIsReported() {
        SQLException release = new SQLException("connection already closed");
        DataAccessException e = assertThrows(DataAccessException.class, () -> FieldDataLookup.read(KEY,
                () -> "row", () -> { throw release; }));
        assertSame(release, e.getCause());
    }

    @Test
    public void aSuccessfulReadReleasesOnce() throws Exception {
        AtomicInteger releases = new AtomicInteger();
        assertEquals("row", FieldDataLookup.read(KEY, () -> "row", releases::incrementAndGet));
        assertEquals(1, releases.get());
    }

    /**
     * Negative control: the shape this replaced (release in a {@code finally}) loses the query's error, so the test
     * above would catch a return to it.
     */
    @Test
    public void aFinallyThatThrowsWouldHaveHiddenTheQuerysError() {
        SQLException query = new SQLException("ORA-00942");
        SQLException release = new SQLException("connection already closed");
        SQLException seen = assertThrows(SQLException.class, () -> {
            try {
                throw query;
            } finally {
                throw release;
            }
        });
        assertSame(release, seen);
        assertEquals(0, release.getSuppressed().length);
    }
}
