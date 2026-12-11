package ai.mindconnect.mcp.gateway.adapter.encryption;

import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.mcp.gateway.adapter.memory.InMemoryMcpServerRepository;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The values of env and headers are ciphertext in the store and plain to everyone above it. */
class EncryptingMcpServerRepositoryTest {

    private static final SecretCipher KEY = new SecretCipher("0123456789abcdef");

    private final InMemoryMcpServerRepository stored = new InMemoryMcpServerRepository(List.of());
    private final EncryptingMcpServerRepository repository = new EncryptingMcpServerRepository(stored, KEY);

    @Test
    void env_values_are_stored_encrypted_and_read_plain() {
        repository.save(docker("gmail", Map.of("GMAIL_TOKEN", "secret-token")));

        String atRest = env(stored, "gmail").get("GMAIL_TOKEN");
        assertThat(atRest).startsWith(SecretCipher.ENC).doesNotContain("secret-token");
        assertThat(env(repository, "gmail")).containsEntry("GMAIL_TOKEN", "secret-token");
        assertThat(repository.findAll()).singleElement()
                .satisfies(found -> assertThat(((McpTarget.Docker) found.target()).env())
                        .containsEntry("GMAIL_TOKEN", "secret-token"));
    }

    @Test
    void header_values_are_stored_encrypted() {
        repository.save(registration("api", new McpTarget.Http(URI.create("https://mcp.example.com/mcp"),
                Map.of("Authorization", "Bearer abc"))));

        McpTarget.Http atRest = (McpTarget.Http) stored.findById(McpServerId.of("api")).orElseThrow().target();
        assertThat(atRest.headers().get("Authorization")).startsWith(SecretCipher.ENC);
        McpTarget.Http read = (McpTarget.Http) repository.findByName("api").orElseThrow().target();
        assertThat(read.headers()).containsEntry("Authorization", "Bearer abc");
    }

    @Test
    void a_placeholder_stays_as_it_is() {
        repository.save(docker("gmail", Map.of("GMAIL_TOKEN", "${GMAIL_TOKEN}")));

        assertThat(env(stored, "gmail")).containsEntry("GMAIL_TOKEN", "${GMAIL_TOKEN}");
    }

    @Test
    void a_value_stored_in_plain_reads_and_is_encrypted_once() {
        stored.save(docker("gmail", Map.of("GMAIL_TOKEN", "plain-token")));

        assertThat(env(repository, "gmail")).containsEntry("GMAIL_TOKEN", "plain-token");
        assertThat(repository.encryptStoredValues()).isEqualTo(1);
        assertThat(env(stored, "gmail").get("GMAIL_TOKEN")).startsWith(SecretCipher.ENC);
        assertThat(env(repository, "gmail")).containsEntry("GMAIL_TOKEN", "plain-token");
        assertThat(repository.encryptStoredValues()).as("nothing left in plain").isZero();
    }

    @Test
    void a_value_another_key_wrote_is_left_out_and_the_rest_reads() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("OLD", new SecretCipher("fedcba9876543210").encryptTagged("rotated"));
        env.put("NEW", KEY.encryptTagged("current"));
        stored.save(docker("gmail", env));

        assertThat(env(repository, "gmail")).containsExactly(Map.entry("NEW", "current"));
        assertThat(repository.encryptStoredValues()).isZero();
    }

    private static Map<String, String> env(McpServerRepository from, String id) {
        return ((McpTarget.Docker) from.findById(McpServerId.of(id)).orElseThrow().target()).env();
    }

    private static McpServerRegistration docker(String id, Map<String, String> env) {
        return registration(id, new McpTarget.Docker("mcp/" + id, List.of(), env, List.of(), List.of()));
    }

    private static McpServerRegistration registration(String id, McpTarget target) {
        return new McpServerRegistration(McpServerId.of(id), id, null, true, id, target, null);
    }
}
