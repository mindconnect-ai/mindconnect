package ai.mindconnect.agent.starter.virtualenv;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.assertj.core.api.InstanceOfAssertFactories;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.CommandRunner;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;
import ai.mindconnect.agent.tools.virtualenv.VirtualEnvWorkspaceProvider;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * With the virtual environment on, the runtime itself has the workspace provider, so what asks the runtime
 * and not a tool's environment, the Files dialog, finds it: the starter's, or the application's own.
 */
class WorkspaceProviderInTheRuntimeTest {

    @TempDir
    Path dataDirectory;

    @Test
    void with_a_server_the_runtime_has_the_starters_workspace_provider() {
        runner().withPropertyValues("mindconnect.virtual-env.client.url=http://localhost:9120",
                        "mindconnect.virtual-env.client.token=fixed")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(LocalManagementRuntime.class).find(WorkspaceProvider.class))
                            .containsSame(context.getBean(VirtualEnvWorkspaceProvider.class));
                    VirtualEnvWorkspaceProvider workspaces = context.getBean(VirtualEnvWorkspaceProvider.class);
                    workspaces.files(ToolCallScope.ofSession(UserId.of("anna"), SessionId.of("chat")), null);
                    assertThat(workspaces).as("the chat's workspace is known").extracting("lastUsed")
                            .asInstanceOf(InstanceOfAssertFactories.MAP).hasSize(1);
                    Session chat = new Session(SessionId.of("chat"), UserId.of("anna"), Optional.empty(),
                            AgentDefinition.of("assistant", "any"), Map.of(), Instant.now());
                    context.getBean(LocalManagementRuntime.class).get(PluginRegistry.class)
                            .all(SessionCleanup.class).forEach(cleanup -> cleanup.onDeleted(chat));
                    assertThat(workspaces).as("a deleted chat frees its workspace").extracting("lastUsed")
                            .asInstanceOf(InstanceOfAssertFactories.MAP).isEmpty();
                });
    }

    @Test
    void the_applications_own_workspace_provider_is_the_one_the_runtime_has() {
        WorkspaceProvider own = new OwnWorkspaceProvider(dataDirectory);
        runner().withPropertyValues("mindconnect.virtual-env.client.url=http://localhost:9120")
                .withBean(WorkspaceProvider.class, () -> own)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(VirtualEnvWorkspaceProvider.class);
                    assertThat(context.getBean(LocalManagementRuntime.class).find(WorkspaceProvider.class))
                            .containsSame(own);
                });
    }

    @Test
    void without_a_server_the_runtime_has_none() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(LocalManagementRuntime.class).find(WorkspaceProvider.class)).isEmpty();
        });
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class,
                        VirtualEnvToolsAutoConfiguration.class))
                .withInitializer(context -> context.getEnvironment()
                        .setConversionService(new ApplicationConversionService()))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory, "mindconnect.persistence=memory",
                        "mindconnect.namespace=test", "mindconnect.migrations.enabled=false")
                .withBean("testModel", Plugin.class, () -> Plugin.of("test-model", registry ->
                        registry.provide(LlmChatGateway.class, () -> (request, handler, cancellation, listener) -> { })));
    }

    /** A provider of the application's own: the files of one directory, no commands. */
    record OwnWorkspaceProvider(Path directory) implements WorkspaceProvider {

        @Override
        public WorkspaceFiles files(ToolCallScope scope, ToolBinding tool) {
            return new LocalWorkspaceFiles(FileRoots.basedOn(directory));
        }

        @Override
        public Optional<CommandRunner> commands(ToolCallScope scope, ToolBinding tool) {
            return Optional.empty();
        }
    }
}
