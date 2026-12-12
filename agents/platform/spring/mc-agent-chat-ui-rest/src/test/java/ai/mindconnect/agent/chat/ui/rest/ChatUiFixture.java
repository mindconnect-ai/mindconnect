package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.api.service.ChatOpening;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import static org.mockito.Mockito.mock;

/** Chat UI tests: the chat's controller and its parts, wired as the auto-configuration wires them. */
final class ChatUiFixture {

    private ChatUiFixture() {
    }

    static ChatUiController controller(PluginRegistry registry, SessionTurns sessionTurns, ChatOpening chatOpener,
                                       SessionManagement sessionManagement, ObjectMapper json,
                                       SessionStreams sessionStreams, LlmConfigService llmConfigService) {
        ToolRegistry toolRegistry = mock(ToolRegistry.class);
        ActiveStreams activeStreams = new ActiveStreams();
        SessionFileService files = mock(SessionFileService.class);
        ChatSetup setup = new ChatSetup(llmConfigService, EnvVarResolver.system(), null,
                WorkingDirPolicy.unrestricted(), ChatHost.NONE,
                new ConnectionChipComponent(toolRegistry, ChatConnectionSource.NONE),
                new ToolOffer(toolRegistry, registry));
        ChatComposer composer = new ChatComposer(sessionManagement, registry.get(AgentManagement.class), files,
                activeStreams, setup);
        return new ChatUiController(sessionTurns, registry, chatOpener, sessionManagement, json, activeStreams,
                sessionStreams, files, composer, setup,
                new StaticListableBeanFactory().getBeanProvider(WorkingDirBrowser.class));
    }
}
