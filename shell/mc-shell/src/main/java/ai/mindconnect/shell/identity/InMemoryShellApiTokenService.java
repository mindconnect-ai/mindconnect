package ai.mindconnect.shell.identity;

import ai.mindconnect.shell.contribution.ShellViewer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** API tokens for the life of the process, kept by the hash of their secret only. */
public final class InMemoryShellApiTokenService implements ShellApiTokenService {

    public static final String PREFIX = "sht_";

    private static final int SECRET_BYTES = 32;
    private static final int HINT_LENGTH = PREFIX.length() + 6;

    private record Stored(ShellApiToken token, ShellViewer owner) {
    }

    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Stored> byHash = new ConcurrentHashMap<>();

    public InMemoryShellApiTokenService(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Issued issue(ShellViewer owner, String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A token needs a name");
        }
        byte[] bytes = new byte[SECRET_BYTES];
        random.nextBytes(bytes);
        String secret = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ShellApiToken token = new ShellApiToken(UUID.randomUUID().toString(), name.strip(),
                secret.substring(0, HINT_LENGTH), clock.instant());
        byHash.put(hash(secret), new Stored(token, owner));
        return new Issued(token, secret);
    }

    @Override
    public List<ShellApiToken> list(ShellViewer owner) {
        return byHash.values().stream().filter(stored -> stored.owner().id().equals(owner.id()))
                .map(Stored::token).sorted(Comparator.comparing(ShellApiToken::createdAt).reversed()).toList();
    }

    @Override
    public boolean revoke(ShellViewer owner, String tokenId) {
        return byHash.values().removeIf(stored -> stored.owner().id().equals(owner.id())
                && stored.token().id().equals(tokenId));
    }

    @Override
    public Optional<ShellViewer> authenticate(String secret) {
        if (secret == null) return Optional.empty();
        return Optional.ofNullable(byHash.get(hash(secret))).map(Stored::owner);
    }

    private static String hash(String secret) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every JVM has SHA-256", e);
        }
    }
}
