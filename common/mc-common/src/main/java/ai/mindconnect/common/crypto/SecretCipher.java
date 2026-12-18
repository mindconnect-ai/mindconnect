package ai.mindconnect.common.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts the secrets an installation stores — LLM keys, connection
 * credentials, namespace and user variables — with AES-GCM and a random nonce
 * per value: two equal secrets do not look equal at rest, and a stored value
 * that was changed is refused instead of decrypting to something else.
 *
 * <p>A stored value is {@code enc:v2:} plus Base64(nonce + ciphertext); the tag ends
 * in a colon, which Base64 never contains, so the untagged {@code enc:} values of the
 * earlier AES/ECB scheme are still told apart, read, and rewritten when next saved.
 */
public class SecretCipher {
    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);
    public static final String PLAIN = "plain:";
    public static final String ENC = "enc:";

    private final String secretKey;

    private static final String ALGORITHM = "AES";
    /** What {@code Cipher.getInstance("AES")} resolved to when the untagged values were written. */
    private static final String UNTAGGED_TRANSFORMATION = "AES/ECB/PKCS5Padding";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String V2 = "v2:";
    private static final int NONCE_BYTES = 12;
    private static final int AUTH_TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> UNREADABLE_TOLD = ConcurrentHashMap.newKeySet();

    /**
     * The key is the AES key itself, its UTF-8 bytes, without derivation, so only 16, 24 or 32 bytes
     * work; any other length is refused here, at start, rather than at the first secret stored.
     * {@code null} is {@link #noEncryption}.
     */
    public SecretCipher(String secretKey) {
        if (secretKey != null && !Set.of(16, 24, 32).contains(secretKey.getBytes(StandardCharsets.UTF_8).length)) {
            throw new IllegalArgumentException("The encryption key (mindconnect.encryption.secret-key, "
                    + "MINDCONNECT_ENCRYPTION_SECRET_KEY) has " + secretKey.getBytes(StandardCharsets.UTF_8).length
                    + " bytes; it must be 16, 24 or 32 characters (ASCII), as it is used directly as an AES key");
        }
        this.secretKey = secretKey;
    }

    /** Returns an instance that resolves {@code plain:} prefixes but cannot decrypt {@code enc:} values. */
    public static SecretCipher noEncryption() {
        return new SecretCipher(null);
    }


    /** Accepts {@code plain:…}, {@code enc:…} or a bare value, which is returned as is. */
    public String resolve(String value) {
        if (value == null) return null;
        if (value.startsWith(ENC)) {
            try {
                return decrypt(value.substring(ENC.length()));
            } catch (Exception e) {
                throw new RuntimeException("Error decrypting value", e);
            }
        }
        if (value.startsWith(PLAIN)) return value.substring(PLAIN.length());
        return value;
    }

    /** {@link #encrypt} with the {@code enc:} tag {@link #resolve} expects. */
    public String encryptTagged(String plain) {
        try {
            return ENC + encrypt(plain);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt a value", e);
        }
    }

    /** Every value {@link #encryptTagged encrypted}; the map's order is kept. */
    public Map<String, String> encryptValues(Map<String, String> plain) {
        Map<String, String> encrypted = new LinkedHashMap<>();
        plain.forEach((name, value) -> encrypted.put(name, encryptTagged(value)));
        return encrypted;
    }

    /**
     * {@code plain} encrypted for storage, keeping every entry of {@code stored}
     * that no longer decrypts and that {@code plain} does not name, so a rotated
     * key does not delete it on the next save: reading leaves such a value out
     * (see {@link #decryptValues}).
     */
    public Map<String, String> encryptValuesKeepingUnreadable(Map<String, String> plain, Map<String, String> stored) {
        Map<String, String> out = new LinkedHashMap<>();
        if (stored != null) {
            stored.forEach((name, value) -> {
                if (!plain.containsKey(name) && !decrypts(value)) out.put(name, value);
            });
        }
        out.putAll(encryptValues(plain));
        return out;
    }

    /** Whether {@code stored} reads back with this key — a plain value always does. */
    public boolean decrypts(String stored) {
        try {
            resolve(stored);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Every value {@link #resolve resolved} to plaintext. A value that no longer
     * decrypts — the key was rotated — is left out with a warning, once per process, naming
     * {@code owner} and the entry, rather than failing everything else the
     * owner stored. A repository that saves such a record back keeps the
     * unreadable value with {@link #encryptValuesKeepingUnreadable}.
     */
    public Map<String, String> decryptValues(Map<String, String> stored, String owner) {
        Map<String, String> plain = new LinkedHashMap<>();
        stored.forEach((name, value) -> {
            try {
                plain.put(name, resolve(value));
            } catch (RuntimeException e) {
                if (firstTimeUnreadable(owner, name)) {
                    log.warn("Cannot decrypt variable '{}' of {}: it was encrypted with another key than the current"
                            + " encryption key, so it is left out until it is saved again; said once per process",
                            name, owner);
                }
            }
        });
        return plain;
    }

    /**
     * Whether this is the first time in this process that the variable could not be decrypted: the
     * stores are read on every request, and one unreadable variable must not fill the log.
     */
    static boolean firstTimeUnreadable(String owner, String name) {
        return UNREADABLE_TOLD.add(owner + " / " + name);
    }

    /**
     * {@code stored} in the current scheme when it is an {@code enc:} value an
     * earlier scheme wrote and this key reads; anything else as it is. For a
     * repository that hands ciphertexts through unchanged, so such a value does
     * not stay in the store for good.
     */
    public String reencryptEarlierScheme(String stored) {
        if (stored == null || !stored.startsWith(ENC) || stored.startsWith(ENC + V2) || !decrypts(stored)) {
            return stored;
        }
        return encryptTagged(resolve(stored));
    }

    /** Every value {@link #reencryptEarlierScheme rewritten} where an earlier scheme wrote it; the map's order is kept. */
    public Map<String, String> reencryptValuesOfEarlierScheme(Map<String, String> stored) {
        Map<String, String> rewritten = new LinkedHashMap<>();
        stored.forEach((name, value) -> rewritten.put(name, reencryptEarlierScheme(value)));
        return rewritten;
    }

    /**
     * The ciphertext without the {@code enc:} prefix, already carrying the
     * scheme's tag: {@code ENC + encrypt(…)} is a complete stored value. A
     * fresh nonce per call, so encrypting the same input twice gives two
     * different results — compare plaintexts, never ciphertexts.
     */
    public String encrypt(String input) throws Exception {
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(AUTH_TAG_BITS, nonce));
        byte[] encrypted = cipher.doFinal(input.getBytes(StandardCharsets.UTF_8));
        byte[] stored = new byte[NONCE_BYTES + encrypted.length];
        System.arraycopy(nonce, 0, stored, 0, NONCE_BYTES);
        System.arraycopy(encrypted, 0, stored, NONCE_BYTES, encrypted.length);
        return V2 + Base64.getEncoder().encodeToString(stored);
    }

    /** Reads what {@link #encrypt} returns, and the untagged Base64 the earlier AES/ECB scheme wrote. */
    public String decrypt(String input) throws Exception {
        if (!input.startsWith(V2)) return decryptUntagged(input);
        byte[] stored = Base64.getDecoder().decode(input.substring(V2.length()));
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(AUTH_TAG_BITS, stored, 0, NONCE_BYTES));
        return new String(cipher.doFinal(stored, NONCE_BYTES, stored.length - NONCE_BYTES), StandardCharsets.UTF_8);
    }

    private String decryptUntagged(String input) throws Exception {
        Cipher cipher = Cipher.getInstance(UNTAGGED_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key());
        return new String(cipher.doFinal(Base64.getDecoder().decode(input)), StandardCharsets.UTF_8);
    }

    private SecretKeySpec key() {
        return new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }
}
