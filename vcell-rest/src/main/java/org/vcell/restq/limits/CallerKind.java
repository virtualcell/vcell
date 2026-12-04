package org.vcell.restq.limits;

/**
 * What kind of caller sent a request, for the anonymous limits (docs/api-v2-anonymous-limits-design.md §3.2, D20-2):
 * the limiter and the data area's anonymous shares apply to {@link #ANONYMOUS} and {@link #UNLINKED_LOGIN} alike;
 * only a {@link #LINKED_USER} is exempt. Resolved by {@link CallerKinds}.
 */
public enum CallerKind {

    /** No token. */
    ANONYMOUS,

    /** A valid token whose login has no linked VCell account (the data endpoints read it as anonymous, DM-15). */
    UNLINKED_LOGIN,

    /**
     * A valid token whose login is linked to a VCell user (or to several: not anonymous, the endpoint refuses it itself).
     * Also a token whose identity mapping could not be read: a database blip never turns a user into an anonymous
     * caller (design §3.2); the endpoint's own resolution then answers as it does today.
     */
    LINKED_USER;

    /** True for the callers the anonymous limits apply to: no token, or a login with no linked VCell account. */
    public boolean isAnonymous() {
        return this != LINKED_USER;
    }
}
