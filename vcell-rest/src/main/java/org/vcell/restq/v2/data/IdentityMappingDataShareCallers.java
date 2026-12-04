package org.vcell.restq.v2.data;

import java.util.concurrent.atomic.AtomicLong;

import jakarta.enterprise.context.ApplicationScoped;
import org.vcell.util.document.User;

/**
 * {@link DataShareCallers} from what vcell-rest already knows, until D-20 step 1 is merged
 * (docs/api-v2-anonymous-limits-design.md §6.1 rows 1 and 2).
 *
 * <ul>
 *   <li><b>Anonymous</b> (D20-2): the linked caller the endpoint resolved is null, which {@code Callers.optionalLinkedUser}
 *       answers exactly for a request with no {@code SecurityIdentity} (no token) and for a token whose (issuer,
 *       subject) the identity mapping links to no VCell user. No lookup of its own: the endpoint has already made it,
 *       and the share then always agrees with the access decision made for the same caller.</li>
 *   <li><b>The size debit</b> (§3.2, D20-5) needs step 1's per-address token buckets. Until then it is a <b>no-op</b>
 *       that counts its calls and bytes, so tests can see that a read charged its size and how much.</li>
 * </ul>
 *
 * <p><b>When step 1 merges,</b> this class is replaced by one that asks step 1's caller resolution (its cached linked-account
 * lookup) and charges {@code bytes / vcell.api.anonymous.bytes-per-token} tokens to the request's client-address
 * buckets, bound when {@link #forCaller} runs (on the request's thread).
 */
@ApplicationScoped
public class IdentityMappingDataShareCallers implements DataShareCallers {

    private final AtomicLong debits = new AtomicLong();
    private final AtomicLong debitedBytes = new AtomicLong();

    private final DataShare anonymous = new DataShare() {
        @Override
        public boolean anonymous() {
            return true;
        }

        @Override
        public void debitReservedBytes(long bytes) {
            // step 1's buckets do not exist yet: counted only (§6.1 row 2)
            debits.incrementAndGet();
            debitedBytes.addAndGet(bytes);
        }

        @Override
        public String toString() {
            return "anonymous";
        }
    };

    @Override
    public DataShare forCaller(User linkedCaller) {
        return linkedCaller == null ? anonymous : DataShare.SIGNED_IN;
    }

    /** The number of size debits charged since the last {@link #resetDebitsForTesting}. */
    public long debitsForTesting() {
        return debits.get();
    }

    /** The bytes those debits charged. */
    public long debitedBytesForTesting() {
        return debitedBytes.get();
    }

    public void resetDebitsForTesting() {
        debits.set(0);
        debitedBytes.set(0);
    }
}
