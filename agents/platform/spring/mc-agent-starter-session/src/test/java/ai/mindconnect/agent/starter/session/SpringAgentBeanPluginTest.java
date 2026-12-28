package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.tool.annotation.MethodToolResolver;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Each kind of part an application declares as a bean reaches the runtime the starter builds, read when the
 * runtime asks for it: a bean that needs the runtime itself may offer tools.
 */
class SpringAgentBeanPluginTest {

    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    @TempDir
    Path dataDirectory;

    /** A read-only tool of the application, as a bean with a method. */
    static class Stock {
        @ToolMethod("How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular") String item) {
            return 3;
        }
    }

    static class Echo {
        @ToolMethod("Says the text back.")
        String echo(@ToolParameter("the text") String text) {
            return text;
        }
    }

    /** A tool of the application that works with the runtime it is a tool of. */
    static class AgentCount {

        private final LocalManagementRuntime runtime;

        AgentCount(LocalManagementRuntime runtime) {
            this.runtime = runtime;
        }

        @ToolMethod("How many agents are stored.")
        int agentCount() {
            return runtime.get(AgentManagement.class).getAgents().size();
        }
    }

    @Test
    void a_bean_that_needs_the_runtime_offers_its_tool_methods() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory")
                .withBean(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")))
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean(Plugin.class, SpringAgentBeanPluginTest::model)
                .withBean(AgentCount.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PluginRegistry.class).get(ToolRegistry.class).toolNames())
                            .contains("agent_count");
                    assertThat(context.getBean(AgentCount.class).agentCount()).isZero();
                });
    }

    @Test
    void tools_rules_skills_and_agents_declared_as_beans_reach_the_runtime() {
        PermissionRule rule = PermissionRule.allow("in_stock");
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory")
                .withBean(ScopeSupplier.class, () -> ScopeSupplier.withHome(new Namespace("test")))
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean(Plugin.class, SpringAgentBeanPluginTest::model)
                .withBean(Stock.class, Stock::new)
                .withBean(Tool.class, () -> MethodToolResolver.of(new Echo()).resolve("echo").orElseThrow())
                .withBean(PermissionRule.class, () -> rule)
                .withBean(SkillDefinition.class, () -> SkillDefinition.of("stocktaking", "Counts stock.", "Count."))
                .withBean(AgentDefinition.class, () -> AgentDefinition.of("counter", "any")
                        .withDescription("Counts.")
                        .withInstructions("You count."))
                .run(context -> {
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    Session session = context.getBean(PluginRegistry.class).get(SessionService.class).createSession(SessionSpec.of(UserId.of("ada"), HELPER));

                    assertThat(registry.get(ToolRegistry.class).toolNames()).contains("in_stock", "echo");
                    assertThat(registry.all(PermissionRuleSource.class).stream()
                            .flatMap(source -> source.rules(Optional.ofNullable(session.userId()), session.directories()).stream())).contains(rule);
                    assertThat(registry.all(SessionSkillResolver.class).stream()
                            .flatMap(resolver -> resolver.forSession(session).resolve("stocktaking").stream()))
                            .isNotEmpty();
                    assertThat(registry.all(SessionAgentResolver.class).stream()
                            .flatMap(resolver -> resolver.forSession(session).resolve("counter").stream()))
                            .isNotEmpty();
                    assertThat(context.getBean(PluginRegistry.class).get(AgentManagement.class).findAgentByName("counter"))
                            .as("a sub-agent, not a stored agent").isEmpty();
                });
    }

    private static Plugin model() {
        return new Plugin() {
            @Override
            public String name() {
                return "test-model";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) ->
                        handler.accept(new LlmChatStreamChunk.TextDelta("Hello.")));
            }
        };
    }
}
