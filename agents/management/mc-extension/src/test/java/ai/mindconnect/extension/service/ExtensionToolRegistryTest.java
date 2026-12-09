package ai.mindconnect.extension.service;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.extension.adapter.memory.InMemoryExtensionActivationRepository;
import ai.mindconnect.extension.domain.Extension;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.domain.ExtensionRegistry;
import ai.mindconnect.extension.port.in.ExtensionService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ExtensionToolRegistryTest {

    private static final ExtensionId ACME = ExtensionId.of("acme-crm");

    /** A tool that is only there to be resolved. */
    private record Stub(String name) implements Tool {
        @Override public ToolDefinition definition() { return new ToolDefinition(name, name, Map.of()); }
        @Override public ToolOutput execute(ToolCall call) { return ToolOutput.ok(""); }
    }

    /** A registry that knows two tools of Acme and one of the host. */
    private static final class Delegate implements ToolRegistry {
        @Override public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> scope) {
            return Optional.of(new Stub(binding.name()));
        }
        @Override public Set<String> knownToolNames() { return Set.of("acme_contacts", "acme_leads", "bash"); }
        @Override public Map<String, Set<String>> toolNamesByGroup() {
            return Map.of("crm", Set.of("acme_contacts", "acme_leads"), "system", Set.of("bash"));
        }
    }

    private static final InMemoryExtensionActivationRepository DECISIONS = new InMemoryExtensionActivationRepository();

    private final ExtensionService extensions = new DefaultExtensionService(new ExtensionRegistry(List.of(
            new Extension(new ExtensionManifest(ACME, null, null, null, null, null, null, null, null,
                    new ExtensionManifest.Contributes(new ExtensionManifest.Tools(null, List.of("acme_*")),
                            null, null, null, null, null, null, null)), "acme.jar"))),
            new InMemoryExtensionActivationRepository());

    private final ExtensionToolRegistry registry = new ExtensionToolRegistry(new Delegate(), extensions);

    @Test
    void while_the_extension_is_on_nothing_changes() {
        assertThat(registry.knownToolNames()).containsExactlyInAnyOrder("acme_contacts", "acme_leads", "bash");
        assertThat(registry.resolve(ToolBinding.of("acme_contacts"), Optional.empty())).isPresent();
        assertThat(registry.toolNamesByGroup()).containsOnlyKeys("crm", "system");
        assertThat(registry.source()).as("the registry it decorates").isInstanceOf(Delegate.class);
    }

    @Test
    void a_switched_off_extension_s_tools_are_gone() {
        extensions.disable(ACME, null);

        assertThat(registry.knownToolNames()).containsExactly("bash");
        assertThat(registry.toolNamesByGroup()).containsOnlyKeys("system");
        assertThat(registry.resolve(ToolBinding.of("acme_contacts"), Optional.empty())).isEmpty();
        assertThat(registry.resolve(ToolBinding.of("bash"), Optional.empty())).isPresent();
    }

    @Test
    void without_a_scope_nothing_is_hidden() {
        ExtensionService unbound = new DefaultExtensionService(ExtensionRegistry.empty(), DECISIONS) {
            @Override public boolean hidesTool(String toolName) {
                throw new IllegalStateException("No scope is bound to thread");
            }
        };

        assertThat(new ExtensionToolRegistry(new Delegate(), unbound).knownToolNames()).hasSize(3);
        assertThat(new ExtensionToolRegistry(new Delegate(), unbound).resolve(ToolBinding.of("acme_leads"), Optional.empty()))
                .isPresent();
    }
}
