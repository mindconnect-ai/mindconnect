package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.plugin.toolregistry.ToolSettingSource;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceId;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowPartition;

/**
 * What a representative set of properties makes of the runtime, read off its behaviour: the
 * namespace it works in, where it keeps its files, how many traces a session keeps, how deep
 * sub-agents may go, that credentials are encrypted and which file store holds the uploads.
 * Written before the plugins took their values from settings, and kept green after. A Postgres
 * installation is told in {@code mc-agent-starter-postgres}, which brings its stores.
 */
class EffectiveConfigurationTest {

    private static final AgentDefinition HELPER = AgentDefinition.of("helper", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withMaxRounds(5);

    @TempDir
    Path dataDirectory;

    @Test
    void the_properties_of_an_installation_take_effect_as_before() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues(
                        "mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.namespace=acme",
                        "mindconnect.persistence=file",
                        "mindconnect.agent.trace.max-per-session=3",
                        "mindconnect.agent.sub-agents.max-depth=2",
                        "mindconnect.encryption.secret-key=0123456789abcdef")
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-model";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { });
                    }
                })
                .run(context -> {
                    PluginRegistry registry = context.getBean(PluginRegistry.class);
                    assertThat(registry.get(ScopeSupplier.class).namespace().value()).isEqualTo("acme");

                    SessionService sessions = context.getBean(PluginRegistry.class).get(SessionService.class);
                    Session root = sessions.createSession(SessionSpec.of(UserId.of("ada"), HELPER));
                    assertThat(dataDirectory.resolve("acme/sessions/" + root.id().value() + "/runtime-session.json"))
                            .exists();

                    LlmCallTraceRepository traces = registry.get(LlmCallTraceRepository.class);
                    for (int i = 0; i < 5; i++) {
                        traces.save(new LlmCallTrace(TraceId.random(),
                                new TraceContext(root.id(), TurnId.of("turn-" + i), null, 0, "helper"),
                                Instant.now(), 1, "any", "any", 0, 0, 0, 0, "stop", "{}", List.of(), null, null, null));
                    }
                    assertThat(traces.findBySession(root.id())).hasSize(3);

                    context.getBean(PluginRegistry.class).get(AgentManagement.class).create(ManagedAgent.of(HELPER));
                    AgentDefinition caller = HELPER.withSubAgents(List.of("helper"));
                    Session child = sessions.createSession(SessionSpec.of(UserId.of("ada"), HELPER).childOf(root.id()));
                    Session grandchild = sessions.createSession(SessionSpec.of(UserId.of("ada"), HELPER).childOf(child.id()));
                    ChildSessionFactory children = registry.get(ChildSessionFactory.class);
                    assertThat(children.open(List.of(new AgentTask("helper", "Look.", null, false, false)), caller, child, "c1")).isNotNull();
                    assertThatThrownBy(() -> children.open(List.of(new AgentTask("helper", "Look.", null, false, false)), caller, grandchild, "c2"))
                            .hasMessageContaining("(2)");

                    assertThat(registry.find(SecretCipher.class)).isPresent();
                    assertThat(registry.get(FileStore.class).getClass().getSimpleName()).isEqualTo(FILE_STORE);
                    assertThat(registry.get(ToolSettingSource.class).get("fileStoreBackend")).contains("file");
                    assertThat(registry.get(ToolSettingSource.class).get("dataBaseDir"))
                            .contains(dataDirectory.toString());
                    assertThat(registry.get(TenantScope.class).tenant().namespace()).isEqualTo("acme");
                    assertThat(registry.get(WorkflowPartition.class).partition()).isEqualTo("acme");
                });
    }

    /** The file store as the access plugin hands it out; its backend is the setting {@code fileStoreBackend}. */
    private static final String FILE_STORE = "AccessCheckedFileStore";
}
