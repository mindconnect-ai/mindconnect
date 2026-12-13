package ai.mindconnect.agent.chat.ui;

import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.chat.ChatUiFixture;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** The chat builds by hand exactly the UI services its package declares as endpoints, each once, so none is forgotten. */
class ChatUiTest {

    @TempDir
    Path dir;

    @Test
    void the_hand_built_ui_services_are_the_endpoint_services_of_the_chat_ui_package_each_once() throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(FileStore.class, () -> mock(FileStore.class));
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(mock(ModelGateway.class))
                .registry(registry).dataDirectory(dir).without(SessionTitleGeneratorPlugin.class).build()) {
            ChatUiFixture fixture = new ChatUiFixture(runtime, registry, mock(SessionStarter.class),
                    mock(LlmConfigService.class));
            try (ChatUi chatUi = fixture.chatUi) {
                List<Class<?>> built = chatUi.uiServices().stream().<Class<?>>map(Object::getClass).toList();

                assertThat(ChatUi.uiServiceTypes()).isNotEmpty().doesNotHaveDuplicates();
                assertThat(built).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(ChatUi.uiServiceTypes());
            }
        }
    }
}
