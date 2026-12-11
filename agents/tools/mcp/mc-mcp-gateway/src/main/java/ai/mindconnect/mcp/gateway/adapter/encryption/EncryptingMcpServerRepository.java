package ai.mindconnect.mcp.gateway.adapter.encryption;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Decorator that keeps the values of a registration's {@code env} and {@code headers} — where its
 * tokens and passwords are — encrypted at rest, {@code enc:} prefixed as a connection's credentials
 * are, and plain in memory, so nothing above this sees a ciphertext. A {@code ${VAR}} placeholder
 * is no secret and stays as it is; so do the names.
 *
 * <p>A value written before there was encryption reads as it is; {@link #encryptStoredValues}
 * stores it encrypted. A value that no longer decrypts — a rotated key — is left out with a
 * warning rather than taking the server down; the admin enters it again.
 */
public final class EncryptingMcpServerRepository implements McpServerRepository {

    private final McpServerRepository delegate;
    private final SecretCipher encryption;

    public EncryptingMcpServerRepository(McpServerRepository delegate, SecretCipher encryption) {
        this.delegate = delegate;
        this.encryption = encryption;
    }

    @Override
    public Optional<McpServerRegistration> findById(McpServerId id) {
        return delegate.findById(id).map(this::decrypted);
    }

    @Override
    public List<McpServerRegistration> findAll() {
        return delegate.findAll().stream().map(this::decrypted).toList();
    }

    @Override
    public Optional<McpServerRegistration> findByName(String name) {
        return delegate.findByName(name).map(this::decrypted);
    }

    @Override
    public void save(McpServerRegistration registration) {
        delegate.save(encrypted(registration));
    }

    @Override
    public void deleteById(McpServerId id) {
        delegate.deleteById(id);
    }

    @Override
    public long version() {
        return delegate.version();
    }

    /**
     * Stores every registration of the current namespace whose values were written in plain or in
     * an earlier encryption scheme encrypted, and says how many that changed. Once at start: a
     * registration nobody saves would otherwise keep its values in plain for good.
     */
    public int encryptStoredValues() {
        int rewritten = 0;
        for (McpServerRegistration stored : delegate.findAll()) {
            McpServerRegistration encrypted = encrypted(stored);
            if (!encrypted.target().equals(stored.target())) {
                delegate.save(encrypted);
                rewritten++;
            }
        }
        return rewritten;
    }

    private McpServerRegistration encrypted(McpServerRegistration registration) {
        return withValues(registration, values -> {
            Map<String, String> encrypted = new LinkedHashMap<>();
            values.forEach((name, value) -> encrypted.put(name, encrypted(value)));
            return encrypted;
        });
    }

    /** A value already {@code enc:} is stored again only where an earlier scheme wrote it. */
    private String encrypted(String value) {
        if (value == null || EnvVarResolver.containsPlaceholder(value)) return value;
        return value.startsWith(SecretCipher.ENC) ? encryption.reencryptEarlierScheme(value)
                : encryption.encryptTagged(value);
    }

    private McpServerRegistration decrypted(McpServerRegistration registration) {
        return withValues(registration,
                values -> encryption.decryptValues(values, "MCP server '" + registration.id().value() + "'"));
    }

    private static McpServerRegistration withValues(McpServerRegistration registration,
                                                    UnaryOperator<Map<String, String>> values) {
        return registration.withTarget(switch (registration.target()) {
            case McpTarget.Docker docker -> new McpTarget.Docker(docker.image(), docker.mounts(),
                    values.apply(docker.env()), docker.runFlags(), docker.command());
            case McpTarget.Process process -> new McpTarget.Process(process.command(), values.apply(process.env()));
            case McpTarget.Http http -> new McpTarget.Http(http.url(), values.apply(http.headers()));
        });
    }
}
