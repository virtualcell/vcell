package org.vcell.restq.v2.data;

import java.io.IOException;
import java.util.BitSet;

import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * The values of one variable at one saved time, read by {@link FieldReader} for one response
 * (docs/api-v2-field-values-mesh-design.md §2.2, §2.3, §4.3): already masked (FM-5's outside-the-domain values and
 * Chombo's sentinel are missing), with their {@code valuesVersion}, and holding the response's memory reservation.
 *
 * <p><b>The reservation must be released</b> when the response ends: {@link #toArrow}'s stream releases it when it has
 * been written, aborted or failed; a JSON response's endpoint {@linkplain #close closes} this read when the response
 * completes. The write deadline ({@code vcell.api.data.write-timeout}) releases what is forgotten.
 *
 * <p>The values may be the array the field cache holds, shared with other responses: nothing changes them.
 */
public final class FieldRead implements AutoCloseable {

    private final String variable;
    private final VariableKind kind;
    private final String domain;
    private final int timeIndex;
    private final double time;
    private final String meshId;
    private final String subdomain;
    private final String valuesVersion;
    private final ResultsFormat format;
    private final double[] values;
    private final BitSet missing;
    private final boolean fromCache;
    private final ByteReservations.Reservation reservation;
    private final int batchValues;

    FieldRead(String variable, VariableKind kind, String domain, int timeIndex, double time, String meshId,
              String subdomain, String valuesVersion, ResultsFormat format, double[] values, BitSet missing,
              boolean fromCache, ByteReservations.Reservation reservation, int batchValues) {
        this.variable = variable;
        this.kind = kind;
        this.domain = domain;
        this.timeIndex = timeIndex;
        this.time = time;
        this.meshId = meshId;
        this.subdomain = subdomain;
        this.valuesVersion = valuesVersion;
        this.format = format;
        this.values = values;
        this.missing = missing;
        this.fromCache = fromCache;
        this.reservation = reservation;
        this.batchValues = batchValues;
    }

    public String variable() {
        return variable;
    }

    public VariableKind kind() {
        return kind;
    }

    /** The variable's domain (a compartment or membrane), or null when it is defined everywhere. */
    public String domain() {
        return domain;
    }

    public int timeIndex() {
        return timeIndex;
    }

    public double time() {
        return time;
    }

    public String meshId() {
        return meshId;
    }

    /** The subdomain asked for, or null for the whole mesh. */
    public String subdomain() {
        return subdomain;
    }

    /** The {@code ETag} (design §5.2). */
    public String valuesVersion() {
        return valuesVersion;
    }

    public ResultsFormat format() {
        return format;
    }

    /** The number of values. */
    public int size() {
        return values.length;
    }

    /** Value {@code i}; meaningless where {@link #isMissing} is true. */
    public double value(int i) {
        return values[i];
    }

    /** Whether value {@code i} is missing (outside the variable's domain, or Chombo's sentinel). */
    public boolean isMissing(int i) {
        return missing.get(i);
    }

    /** A copy of the missing values' bits. */
    public BitSet missing() {
        return (BitSet) missing.clone();
    }

    /** Whether the values came from the field cache. */
    public boolean fromCache() {
        return fromCache;
    }

    /** The bytes this read holds of {@code vcell.api.data.inflight-bytes}; 0 once released. */
    public long reservedBytes() {
        return reservation.bytes();
    }

    /** True once the memory reservation is released. */
    public boolean released() {
        return reservation.isClosed();
    }

    /** Called with the response's connection-closing action: run if the write deadline passes first. */
    public void onWriteDeadline(Runnable closeConnection) {
        reservation.onExpiry(closeConnection);
    }

    /**
     * The JSON form (FM-2); the endpoint closes this read when the response completes. Building it counts as the
     * response's writing having started ({@code unwritten-timeout} no longer applies). Built once, as the Arrow form is
     * written once.
     *
     * @throws ServiceUnavailableException the reservation was released first (a deadline passed): nothing has been sent,
     *                                     so the client may retry
     * @throws IllegalStateException       this read's response was already built or written
     */
    public FieldValues toDto() {
        if (!reservation.start()) {
            if (reservation.isClosed()) {
                throw new ServiceUnavailableException("The server released this read's memory before answering. Try again.",
                        reservation.retryAfterSeconds(), null);
            }
            throw new IllegalStateException("this field's response was already built or written");
        }
        return FieldValuesMapper.toDto(variable, kind, domain, timeIndex, time, meshId, subdomain, valuesVersion,
                values, missing);
    }

    /**
     * The Arrow form (FM-1): writing it releases the reservation when the stream ends, however it ends, and aborts it
     * before the next batch once the reservation is released (a deadline passed). It can be written once: a second
     * {@code writeTo}, or one after the reservation was released, is refused with an {@code IOException}.
     */
    public ArrowStream toArrow() {
        return FieldValuesMapper.toArrow(variable, kind, domain, timeIndex, time, meshId, subdomain, valuesVersion,
                values, missing, batchValues).guardedBy(new ArrowStream.WriteGuard() {
            @Override
            public void started() throws IOException {
                if (!reservation.start()) {
                    throw new IOException("this field's response was already written, or its memory released");
                }
            }

            @Override
            public void beforeBatch() throws IOException {
                if (reservation.isClosed()) {
                    throw new IOException(reservation.expired() ? "the response passed its write deadline"
                            : "the response's memory was released");
                }
            }

            @Override
            public void finished(boolean complete) {
                reservation.close();
            }
        });
    }

    /** Releases the memory reservation; idempotent. */
    @Override
    public void close() {
        reservation.close();
    }
}
