package ai.mindconnect.agent.responses.config;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.responses.ModelResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Who may steer {@code model} to what: everybody names an agent, only an admin
 * of the namespace names an llm-config — for anyone else a config's name is
 * answered like a name nothing carries.
 */
class ModelRuleTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId DAVID = UserId.of("david");
    private static final UserId ALICE = UserId.of("alice");

    @Test
    void onlyAnAdminOfTheNamespaceNamesAnLlmConfig_everybodyNamesAnAgent() {
        ModelResolver resolver = resolver(true);

        assertThatThrownBy(() -> resolver.resolve("mini", ALICE))
                .isInstanceOf(ModelResolver.UnknownModelException.class)
                .hasMessage(new ModelResolver.UnknownModelException("mini").getMessage());
        assertThat(resolver.resolve("web-researcher", ALICE).agentName()).isEqualTo("web-researcher");
        assertThat(resolver.resolve("mini", DAVID).llmConfigOverride()).isEqualTo("mini");
    }

    @Test
    void withoutNamespacesEverybodyNamesAnLlmConfigAsBefore() {
        assertThat(resolver(false).resolve("mini", ALICE).llmConfigOverride()).isEqualTo("mini");
    }

    private static ModelResolver resolver(boolean namespaces) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, () -> proxy(AgentManagement.class, "findAgentByName",
                name -> "web-researcher".equals(name) ? Optional.of(ManagedAgent.of(AgentDefinition.of("web-researcher", "any")
                        .withDescription("Researches.")
                        .withInstructions("You research.")
                        .withMaxRounds(5)))
                        : Optional.empty()));
        registry.provide(LlmConfigRepository.class, () -> InMemoryLlmConfigRepository.of(LlmConfig.of("mini", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini")));
        if (namespaces) {
            registry.provide(NamespaceService.class, () -> proxy(NamespaceService.class, "isAdmin",
                    user -> DAVID.equals(user)));
            registry.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(ACME));
        }
        registry.start();
        return new ResponsesApiAutoConfiguration().responsesModelResolver(runtimeOver(registry));
    }

    /** The management runtime as the resolver asks it: each service the registry's. */
    private static ManagementRuntime runtimeOver(PluginRegistry registry) {
        return (ManagementRuntime) Proxy.newProxyInstance(ModelRuleTest.class.getClassLoader(),
                new Class<?>[]{ManagementRuntime.class}, (self, called, args) -> switch (called.getName()) {
                    case "get" -> registry.get((Class<?>) args[0]);
                    case "find" -> registry.find((Class<?>) args[0]);
                    case "agentManagement" -> registry.get(AgentManagement.class);
                    default -> throw new UnsupportedOperationException(called.getName());
                });
    }

    /** An implementation that answers {@code method} from its first argument and fails on everything else. */
    private static <T> T proxy(Class<T> type, String method, java.util.function.Function<Object, Object> answer) {
        return type.cast(Proxy.newProxyInstance(ModelRuleTest.class.getClassLoader(), new Class<?>[]{type},
                (self, called, args) -> {
                    if (called.getName().equals(method)) return answer.apply(args[0]);
                    throw new UnsupportedOperationException(called.getName());
                }));
    }
}
