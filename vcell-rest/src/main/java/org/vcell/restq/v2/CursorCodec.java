package org.vcell.restq.v2;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import io.quarkus.runtime.Startup;
import io.quarkus.runtime.configuration.ConfigUtils;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Opaque, integrity-protected paging cursors for {@code /api/v2} collections (docs/api-style-guide.md §1.2): the
 * position text an endpoint builds is sealed with AES-256-GCM under the server's cursor key, bound to a context (the
 * endpoint and the object it lists), and base64url-encoded. Only cursors this deployment issued for the same context
 * open; anything else, altered or not, is refused, and the endpoint answers {@code 400 invalid-cursor}.
 *
 * <h2>The key</h2>
 * {@code vcell.api.cursor.key} (environment {@code VCELL_API_CURSOR_KEY}): base64 of at least 32 random bytes, the same
 * on every replica so a cursor issued by one pod opens on another; the AES key is its SHA-256. Changing it invalidates
 * the cursors in flight (clients restart the listing).
 *
 * <p><b>The key is mandatory</b> (review round 8, fix 2): outside the {@code dev} and {@code test} profiles vcell-rest
 * refuses to start without it ({@link Startup}, so the check runs at boot, not at the first cursor). A random
 * per-process key would make a cursor work only on the pod that issued it, and the desktop's event feed would take
 * every poll on another replica as an expired cursor. In {@code dev} and {@code test} (which configure fixed, non-secret
 * keys) an unset key still falls back to a random key for this process, logged as an ERROR.
 */
@ApplicationScoped
@Startup
public class CursorCodec {

    private static final Logger lg = LogManager.getLogger(CursorCodec.class);

    static final String KEY_PROPERTY = "vcell.api.cursor.key";
    /** The environment variable deployments set {@value #KEY_PROPERTY} with. */
    static final String KEY_ENVIRONMENT = "VCELL_API_CURSOR_KEY";
    /** Profiles in which an unset key falls back to a random per-process key instead of failing startup. */
    static final List<String> PROFILES_WITHOUT_KEY = List.of("dev", "test");
    static final int MIN_KEY_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    /** Longer input is never a cursor this server issued. */
    public static final int MAX_CURSOR_LENGTH = 400;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    @Inject
    public CursorCodec(@ConfigProperty(name = KEY_PROPERTY) Optional<String> configured) {
        // the profiles are read only when no key is configured: a codec built with a key outside Quarkus (tests) needs none
        this.key = new SecretKeySpec(keyBytes(configured, ConfigUtils::getProfiles), "AES");
    }

    /** A codec under {@code configured}, in a server whose active profiles are {@code profiles}. */
    CursorCodec(Optional<String> configured, List<String> profiles) {
        this.key = new SecretKeySpec(keyBytes(configured, () -> profiles), "AES");
    }

    static byte[] keyBytes(Optional<String> configured, Supplier<List<String>> activeProfiles) {
        if (configured.isPresent() && !configured.get().isBlank()) {
            byte[] secret;
            try {
                secret = Base64.getDecoder().decode(configured.get().trim());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException(KEY_PROPERTY + " is not base64", e);
            }
            if (secret.length < MIN_KEY_BYTES) {
                throw new IllegalStateException(KEY_PROPERTY + " must hold at least " + MIN_KEY_BYTES + " bytes");
            }
            return sha256(secret);
        }
        List<String> profiles = activeProfiles.get();
        if (profiles.stream().noneMatch(PROFILES_WITHOUT_KEY::contains)) {
            throw new IllegalStateException(KEY_ENVIRONMENT + " is not set: vcell-rest does not start without the /api/v2 "
                    + "paging-cursor key (" + KEY_PROPERTY + ") outside the dev and test profiles (active: " + profiles
                    + "). Set " + KEY_ENVIRONMENT + " to base64 of at least " + MIN_KEY_BYTES + " random bytes "
                    + "(openssl rand -base64 32), the same on every replica.");
        }
        lg.error(KEY_PROPERTY + " (" + KEY_ENVIRONMENT + ") is not set: paging cursors use a random key for this process "
                + "only, so a cursor works only on the pod that issued it, until it restarts. Set it to base64 of 32 "
                + "random bytes, the same on every replica. Outside the dev and test profiles vcell-rest does not start "
                + "without it.");
        byte[] random = new byte[MIN_KEY_BYTES];
        new SecureRandom().nextBytes(random);
        return random;
    }

    /** The cursor for {@code plain}, usable only with the same {@code context}. */
    public String seal(String plain, String context) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    ByteBuffer.allocate(NONCE_BYTES + sealed.length).put(nonce).put(sealed).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("sealing a cursor failed", e);
        }
    }

    /**
     * Whether {@code cursor} has a cursor's form: 1 to {@value #MAX_CURSOR_LENGTH} characters of base64url without
     * padding, written the way this server writes it. Says nothing about whether it opens: a cursor sealed under another
     * key, for another listing, or before cursors were sealed has this form too. An endpoint that treats an unopenable
     * cursor differently from malformed input (the event poll, {@code 410}) uses this to tell them apart.
     */
    public static boolean wellFormed(String cursor) {
        if (cursor == null || cursor.isEmpty() || cursor.length() > MAX_CURSOR_LENGTH) {
            return false;
        }
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(cursor);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(cursor);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * The text sealed in {@code cursor}.
     *
     * @throws IllegalArgumentException if this server did not issue it for {@code context}
     */
    public String open(String cursor, String context) {
        if (cursor == null || cursor.isEmpty() || cursor.length() > MAX_CURSOR_LENGTH) {
            throw new IllegalArgumentException("bad cursor length");
        }
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(cursor);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("not base64url", e);
        }
        if (!Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(cursor)) {
            throw new IllegalArgumentException("not the form this server writes"); // e.g. changed unused trailing bits
        }
        if (bytes.length < NONCE_BYTES + TAG_BITS / 8) {
            throw new IllegalArgumentException("too short");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, bytes, 0, NONCE_BYTES));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(bytes, NONCE_BYTES, bytes.length - NONCE_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("not a cursor this server issued", e);
        }
    }

    private static byte[] sha256(byte[] secret) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(secret);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
